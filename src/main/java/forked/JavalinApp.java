/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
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
import io.javalin.http.NotFoundResponse;
import io.javalin.http.staticfiles.Location;
import io.javalin.rendering.template.JavalinJte;
import lombok.extern.slf4j.Slf4j;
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
@Slf4j
public final class JavalinApp {

    private JavalinApp() {}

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
                    editorConfig.addCustomizer((request, responseHeaders) -> {
                        request.setAttribute(AccessControl.EDITOR_CONNECTOR_ATTR, Boolean.TRUE);
                        return request;
                    });
                    ServerConnector editorConnector = new ServerConnector(server, new HttpConnectionFactory(editorConfig));
                    editorConnector.setName(EDITOR_CONNECTOR_NAME);
                    editorConnector.setPort(editorPort);
                    return editorConnector;
                });
            }

            config.routes.apiBuilder(() -> {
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

            // First-load setup gate: open the hidden login/setup page automatically until an owner passkey exists
            config.routes.before(ctx -> {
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
            config.routes.after(ctx -> {
                ctx.header("X-Content-Type-Options", "nosniff");
                ctx.header("X-Frame-Options", "DENY");
                ctx.header("Referrer-Policy", "same-origin");
            });

            config.routes.exception(ForbiddenResponse.class, (err, ctx) -> {
                ctx.status(HttpStatus.FORBIDDEN);
                if ("true".equalsIgnoreCase(ctx.header("HX-Request"))) {
                    ctx.html("<div class=\"alert-error\" role=\"alert\">" + err.getMessage() + "</div>");
                } else if (ctx.path().startsWith("/auth/") || (ctx.header("Accept") != null && ctx.header("Accept").contains("application/json"))) {
                    ctx.json(Map.of("error", err.getMessage()));
                } else {
                    ctx.result(err.getMessage());
                }
            });

            config.routes.exception(BadRequestResponse.class, (err, ctx) -> {
                ctx.status(HttpStatus.BAD_REQUEST);
                if (ctx.path().startsWith("/auth/") || (ctx.header("Accept") != null && ctx.header("Accept").contains("application/json"))) {
                    ctx.json(Map.of("error", err.getMessage()));
                } else {
                    ctx.result(err.getMessage());
                }
            });

            config.routes.exception(NotFoundResponse.class, (err, ctx) -> renderNotFound(ctx, err.getMessage()));
            config.routes.exception(Exception.class, (err, ctx) -> renderServerError(ctx, err));
            config.routes.error(404, ctx -> renderNotFound(ctx, "Not found"));
        });

        return app;
    }

    private static void renderServerError(io.javalin.http.Context ctx, Exception err) {
        log.error("Unhandled server error on {} {}", ctx.method(), ctx.path(), err);
        ctx.status(HttpStatus.INTERNAL_SERVER_ERROR);
        String message = friendlyServerErrorMessage(err);
        String accept = ctx.header("Accept");
        if (ctx.path().startsWith("/api/")
                || ctx.path().startsWith("/auth/")
                || (accept != null && accept.contains("application/json"))) {
            ctx.json(Map.of("error", message));
            return;
        }
        ctx.result(message);
    }

    static String friendlyServerErrorMessage(Throwable err) {
        Throwable cursor = err;
        while (cursor != null) {
            String className = cursor.getClass().getName();
            if (className.contains("ConstraintViolationException") || className.contains("PSQLException")) {
                return "Database constraint error while saving changes. Please check the server logs.";
            }
            if (className.contains("PersistenceException") || className.contains("JDBCConnectionException")) {
                return "Database error while processing your request. Please try again or check the server logs.";
            }
            cursor = cursor.getCause();
        }
        return "Unexpected server error. Please try again or check the server logs.";
    }

    private static void renderNotFound(io.javalin.http.Context ctx, String message) {
        ctx.status(HttpStatus.NOT_FOUND);
        String accept = ctx.header("Accept");
        if (ctx.path().startsWith("/api/")
                || ctx.path().startsWith("/auth/")
                || (accept != null && accept.contains("application/json"))) {
            ctx.json(Map.of("error", message != null ? message : "Not found"));
            return;
        }
        String siteTitle = envOrDefault("SITE_TITLE", "Recipes");
        String footerText = envOrDefault("SITE_FOOTER_TEXT", "");
        String footerUrl = envOrDefault("SITE_FOOTER_URL", "");
        ctx.render("notFound.jte", Map.of(
                "siteTitle", siteTitle,
                "footerText", footerText,
                "footerUrl", footerUrl
        ));
    }

    private static String envOrDefault(String name, String fallback) {
        String raw = System.getenv(name);
        return (raw == null || raw.isBlank()) ? fallback : raw.trim();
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
        return parsePort(System.getenv(envName), fallback);
    }

    static int parsePort(String raw, int fallback) {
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
