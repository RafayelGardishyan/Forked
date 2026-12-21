/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 * Copyright (C) 2026 Rafayel Gardishyan
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package forked;

import forked.handlers.AuthHandler;
import forked.handlers.RecipeHandler;
import forked.security.AccessControl;
import forked.security.PasskeyService;
import gg.jte.ContentType;
import gg.jte.TemplateEngine;
import gg.jte.resolve.DirectoryCodeResolver;
import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.ForbiddenResponse;
import io.javalin.http.HttpStatus;
import io.javalin.http.staticfiles.Location;
import io.javalin.rendering.template.JavalinJte;
import org.eclipse.jetty.server.Connector;
import org.eclipse.jetty.server.HttpConfiguration;
import org.eclipse.jetty.server.HttpConnectionFactory;
import org.eclipse.jetty.server.ServerConnector;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static io.javalin.apibuilder.ApiBuilder.delete;
import static io.javalin.apibuilder.ApiBuilder.get;
import static io.javalin.apibuilder.ApiBuilder.path;
import static io.javalin.apibuilder.ApiBuilder.post;
import static io.javalin.apibuilder.ApiBuilder.put;

/**
 * Configures Javalin routes, JTE rendering, baseline HTTP security headers,
 * and the first-load passkey setup redirect.
 */
public class JavalinApp {

    public static final String PUBLIC_CONNECTOR_NAME = "public";
    public static final String EDITOR_CONNECTOR_NAME = "editor";

    public static Javalin create() {
        return create(AccessControl.fromEnv(), new PasskeyService());
    }

    public static Javalin create(AccessControl accessControl, PasskeyService passkeyService) {
        return create(accessControl, passkeyService, null, null);
    }

    public static Javalin create(
            AccessControl accessControl,
            PasskeyService passkeyService,
            Integer publicPort,
            Integer editorPort
    ) {
        RecipeHandler recipeHandler = new RecipeHandler(accessControl);
        AuthHandler authHandler = new AuthHandler(accessControl, passkeyService);
        TemplateEngine templateEngine = createTemplateEngine();
        String loginPath = accessControl.loginPath();

        Javalin app = Javalin.create(config -> {
            config.staticFiles.add("/public", Location.CLASSPATH);
            config.fileRenderer(new JavalinJte(templateEngine));

            if (editorPort != null) {
                int resolvedPublicPort = publicPort != null ? publicPort : parseEnvPort("PORT", 8080);
                config.jetty.addConnector((server, httpConfiguration) -> {
                    ServerConnector publicConnector = new ServerConnector(server, new HttpConnectionFactory(httpConfiguration));
                    publicConnector.setName(PUBLIC_CONNECTOR_NAME);
                    publicConnector.setPort(resolvedPublicPort);
                    return publicConnector;
                });
                config.jetty.addConnector((server, httpConfiguration) -> {
                    HttpConfiguration editorConfig = new HttpConfiguration(httpConfiguration);
                    editorConfig.addCustomizer((connector, channelConfig, request) ->
                            request.setAttribute(AccessControl.EDITOR_CONNECTOR_ATTR, Boolean.TRUE));
                    ServerConnector editorConnector = new ServerConnector(server, new HttpConnectionFactory(editorConfig));
                    editorConnector.setName(EDITOR_CONNECTOR_NAME);
                    editorConnector.setPort(editorPort);
                    return editorConnector;
                });
            }

            config.router.apiBuilder(() -> {
                get("/", recipeHandler::indexPage);
                get(loginPath, authHandler::loginPage);

                path("/auth", () -> {
                    post("/register/options", authHandler::registerOptions);
                    post("/register/verify", authHandler::registerVerify);
                    post("/login/options", authHandler::loginOptions);
                    post("/login/verify", authHandler::loginVerify);
                    post("/logout", authHandler::logout);
                });

                path("/api", () -> {
                    get("/health", recipeHandler::health);
                    get("/ingredients", recipeHandler::listGlobalIngredientsJson);
                    path("/recipes", () -> {
                        get(recipeHandler::listRecipesJson);
                        post(recipeHandler::createJson);
                    });
                });

                path("/recipes", () -> {
                    get(recipeHandler::listRecipesOrIndex);
                    post(recipeHandler::create);

                    get("/new", recipeHandler::newForm);
                    get("/form/ingredient-row", recipeHandler::addIngredientRow);
                    get("/form/ingredient-section-row", recipeHandler::addIngredientSectionRow);
                    get("/form/step-row", recipeHandler::addStepRow);
                    get("/form/step-section-row", recipeHandler::addStepSectionRow);

                    path("/{slug}", () -> {
                        get(recipeHandler::showRecipe);
                        put(recipeHandler::update);
                        post(recipeHandler::update);
                        delete(recipeHandler::delete);
                        get("/edit", recipeHandler::editForm);
                        get("/fork", recipeHandler::forkForm);
                        get("/ingredients", recipeHandler::scaledIngredients);
                    });
                });
            });
        });

        // First-load setup gate: open the hidden login/setup page automatically until an owner passkey exists
        app.before(ctx -> {
            if (!accessControl.isPasskeyMode() || !"GET".equalsIgnoreCase(ctx.method().name())) {
                return;
            }
            String reqPath = ctx.path();
            if (reqPath.equals(loginPath)
                    || reqPath.startsWith("/auth/")
                    || reqPath.startsWith("/api/")
                    || isStaticAssetPath(reqPath)) {
                return;
            }
            if (!AuthRepository.hasAnyAccount()) {
                if ("true".equalsIgnoreCase(ctx.header("HX-Request"))) {
                    ctx.header("HX-Redirect", loginPath);
                    ctx.status(HttpStatus.FOUND).skipRemainingHandlers();
                } else {
                    ctx.redirect(loginPath);
                    ctx.skipRemainingHandlers();
                }
            }
        });

        // Baseline browser hardening headers on every response
        app.after(ctx -> {
            ctx.header("X-Content-Type-Options", "nosniff");
            ctx.header("X-Frame-Options", "DENY");
            ctx.header("Referrer-Policy", "same-origin");
        });

        app.exception(ForbiddenResponse.class, (err, ctx) -> {
            ctx.status(HttpStatus.FORBIDDEN);
            if ("true".equalsIgnoreCase(ctx.header("HX-Request"))) {
                ctx.html("<div class=\"alert-error\" role=\"alert\">" + err.getMessage() + "</div>");
            } else if (ctx.path().startsWith("/auth/") || (ctx.header("Accept") != null && ctx.header("Accept").contains("application/json"))) {
                ctx.json(Map.of("error", err.getMessage()));
            } else {
                ctx.result(err.getMessage());
            }
        });

        app.exception(BadRequestResponse.class, (err, ctx) -> {
            ctx.status(HttpStatus.BAD_REQUEST);
            if (ctx.path().startsWith("/auth/") || (ctx.header("Accept") != null && ctx.header("Accept").contains("application/json"))) {
                ctx.json(Map.of("error", err.getMessage()));
            } else {
                ctx.result(err.getMessage());
            }
        });

        return app;
    }

    public static int getEditorLocalPort(Javalin app) {
        if (app.jettyServer() == null || app.jettyServer().server() == null) {
            return -1;
        }
        for (Connector connector : app.jettyServer().server().getConnectors()) {
            if (connector instanceof ServerConnector sc && EDITOR_CONNECTOR_NAME.equals(sc.getName())) {
                return sc.getLocalPort();
            }
        }
        return -1;
    }

    private static boolean isStaticAssetPath(String reqPath) {
        return reqPath.endsWith(".css")
                || reqPath.endsWith(".js")
                || reqPath.endsWith(".ico")
                || reqPath.endsWith(".svg")
                || reqPath.endsWith(".png")
                || reqPath.endsWith(".woff2");
    }

    private static TemplateEngine createTemplateEngine() {
        if ("true".equalsIgnoreCase(System.getenv("JTE_DEV")) && Files.isDirectory(Path.of("src/main/jte"))) {
            TemplateEngine devEngine = TemplateEngine.create(
                    new DirectoryCodeResolver(Path.of("src/main/jte")),
                    ContentType.Html
            );
            devEngine.setTrimControlStructures(true);
            return devEngine;
        }
        return TemplateEngine.createPrecompiled(ContentType.Html);
    }

    static int parseEnvPort(String envName, int fallback) {
        String raw = System.getenv(envName);
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }
}
