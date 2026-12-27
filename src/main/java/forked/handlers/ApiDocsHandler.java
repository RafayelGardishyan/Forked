/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked.handlers;

import io.javalin.http.Context;
import io.javalin.http.NotFoundResponse;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Properties;

/**
 * Serves OpenAPI 3.1 JSON ({@code /api/v1/openapi.json}), self-hosted Swagger UI
 * ({@code /api/v1/docs}), and the agent-friendly usage guide ({@code /llms.txt} and {@code /llm.txt}).
 */
public final class ApiDocsHandler {

    public static final String ENV_API_DOCS_ENABLED = "API_DOCS_ENABLED";
    private static final String OPENAPI_RESOURCE = "/openapi/v1.json";
    private static final String AGENT_GUIDE_RESOURCE = "/docs/agent-guide.md";
    private static final String SWAGGER_POM_PROPERTIES = "/META-INF/maven/org.webjars/swagger-ui/pom.properties";

    private static final String OPENAPI_JSON = loadRequiredResource(OPENAPI_RESOURCE);
    private static final String AGENT_GUIDE_MD = loadRequiredResource(AGENT_GUIDE_RESOURCE);
    private static final String SWAGGER_UI_VERSION = resolveSwaggerUiVersion();
    private static final String SWAGGER_HTML = buildSwaggerHtml(SWAGGER_UI_VERSION);

    private final boolean docsEnabled;

    public ApiDocsHandler() {
        this(isDocsEnabledFromEnv());
    }

    public ApiDocsHandler(boolean docsEnabled) {
        this.docsEnabled = docsEnabled;
    }

    public static boolean isDocsEnabledFromEnv() {
        return parseDocsEnabled(System.getenv(ENV_API_DOCS_ENABLED));
    }

    static boolean parseDocsEnabled(String raw) {
        if (raw == null || raw.isBlank()) {
            return true;
        }
        return !"false".equalsIgnoreCase(raw.trim());
    }

    public boolean isDocsEnabled() {
        return docsEnabled;
    }

    /**
     * Returns the canonical Markdown usage guide bundled from {@code docs/agent-guide.md}.
     */
    public static String agentGuideMarkdown() {
        return AGENT_GUIDE_MD;
    }

    /**
     * {@code GET /api/v1/openapi.json} &mdash; Serves the OpenAPI 3.1 specification.
     */
    public void openApiSpec(Context ctx) {
        requireDocsEnabled();
        ctx.contentType("application/json; charset=utf-8");
        ctx.result(OPENAPI_JSON);
    }

    /**
     * {@code GET /api/v1/docs} &mdash; Serves the self-hosted Swagger UI HTML page.
     */
    public void swaggerUi(Context ctx) {
        requireDocsEnabled();
        ctx.contentType("text/html; charset=utf-8");
        ctx.result(SWAGGER_HTML);
    }

    /**
     * {@code GET /llms.txt} and {@code GET /llm.txt} &mdash; Serves the agent-friendly usage guide.
     */
    public void llmsTxt(Context ctx) {
        ctx.contentType("text/markdown; charset=utf-8");
        ctx.result(AGENT_GUIDE_MD);
    }

    private void requireDocsEnabled() {
        if (!docsEnabled) {
            throw new NotFoundResponse("API documentation is disabled.");
        }
    }

    static String resolveSwaggerUiVersion() {
        try (InputStream in = ApiDocsHandler.class.getResourceAsStream(SWAGGER_POM_PROPERTIES)) {
            if (in != null) {
                Properties props = new Properties();
                props.load(in);
                String version = props.getProperty("version");
                if (version != null && !version.isBlank()) {
                    return version.trim();
                }
            }
        } catch (IOException ignored) {
            // Fall through to fallback version
        }
        return "5.36.0";
    }

    private static String buildSwaggerHtml(String swaggerVersion) {
        String basePath = "/webjars/swagger-ui/" + swaggerVersion;
        return """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                    <meta charset="UTF-8">
                    <meta name="viewport" content="width=device-width, initial-scale=1.0">
                    <title>Forked API Docs</title>
                    <link rel="icon" type="image/svg+xml" href="/favicon.svg">
                    <link rel="stylesheet" href="%s/swagger-ui.css">
                    <style>
                        html { box-sizing: border-box; overflow-y: scroll; }
                        *, *::before, *::after { box-sizing: inherit; }
                        body { margin: 0; background: #fafafa; }
                    </style>
                </head>
                <body>
                <div id="swagger-ui"></div>
                <script src="%s/swagger-ui-bundle.js"></script>
                <script src="%s/swagger-ui-standalone-preset.js"></script>
                <script>
                    window.addEventListener("load", function () {
                        window.ui = SwaggerUIBundle({
                            url: "/api/v1/openapi.json",
                            dom_id: "#swagger-ui",
                            deepLinking: true,
                            persistAuthorization: true,
                            presets: [
                                SwaggerUIBundle.presets.apis,
                                SwaggerUIStandalonePreset
                            ],
                            layout: "BaseLayout"
                        });
                    });
                </script>
                </body>
                </html>
                """.formatted(basePath, basePath, basePath);
    }

    private static String loadRequiredResource(String path) {
        try (InputStream in = ApiDocsHandler.class.getResourceAsStream(path)) {
            if (in == null) {
                throw new IllegalStateException("Missing required classpath resource: " + path);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to read classpath resource: " + path, e);
        }
    }
}
