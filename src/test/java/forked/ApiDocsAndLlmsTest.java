/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import forked.handlers.ApiDocsHandler;
import forked.models.Unit;
import forked.security.AccessControl;
import forked.security.ApiCors;
import forked.security.PasskeyService;
import io.javalin.Javalin;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.AvailableSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiDocsAndLlmsTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    private SessionFactory sessionFactory;
    private Javalin app;
    private int port;
    private HttpClient client;

    @BeforeEach
    void setUp() {
        Properties h2Props = new Properties();
        h2Props.put(AvailableSettings.JAKARTA_JDBC_DRIVER, "org.h2.Driver");
        h2Props.put(AvailableSettings.JAKARTA_JDBC_URL,
                "jdbc:h2:mem:api_docs_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        h2Props.put(AvailableSettings.JAKARTA_JDBC_USER, "sa");
        h2Props.put(AvailableSettings.JAKARTA_JDBC_PASSWORD, "");
        h2Props.put(AvailableSettings.HBM2DDL_AUTO, "create-drop");
        h2Props.put(AvailableSettings.HIGHLIGHT_SQL, "false");

        sessionFactory = AppHibernateSessionFactory.buildSessionFactory(
                AppHibernateConfig.configuration(h2Props)
        );
        AppHibernateSessionFactory.setSessionFactory(sessionFactory);

        client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @AfterEach
    void tearDown() {
        if (app != null) {
            app.stop();
            app = null;
        }
        AppHibernateSessionFactory.setSessionFactory(null);
        if (sessionFactory != null && sessionFactory.isOpen()) {
            sessionFactory.close();
        }
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    @Test
    void openApiSpecSwaggerUiWebjarsAndLlmsTxtWorkEvenBeforeInitialSetup() throws Exception {
        app = JavalinApp.create(new AccessControl("/login"), new PasskeyService(), null, null, ApiCors.parse("*"), true)
                .start(0);
        port = app.port();

        // /api/v1/openapi.json returns valid OpenAPI 3.1 covering all endpoints and Unit enum values
        HttpResponse<String> specResp = client.send(
                HttpRequest.newBuilder(uri("/api/v1/openapi.json"))
                        .header("Origin", "https://example.com")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, specResp.statusCode());
        assertTrue(specResp.headers().firstValue("Content-Type").orElse("").contains("application/json"));
        assertEquals("*", specResp.headers().firstValue("Access-Control-Allow-Origin").orElse(""));

        JsonNode spec = JSON.readTree(specResp.body());
        assertEquals("3.1.0", spec.path("openapi").asText());
        JsonNode paths = spec.path("paths");
        assertTrue(paths.has("/api/v1/health"));
        assertTrue(paths.has("/api/v1/recipes"));
        assertTrue(paths.has("/api/v1/recipes/{slug}"));
        assertTrue(paths.has("/api/v1/recipes/{slug}/ingredients"));
        assertFalse(paths.has("/api/v1/ingredients"), "Global ingredients must not be exposed");

        Set<String> specUnits = new HashSet<>();
        spec.path("components").path("schemas").path("Unit").path("enum")
                .forEach(n -> specUnits.add(n.asText()));
        for (Unit unit : Unit.values()) {
            assertTrue(specUnits.contains(unit.name()), "Missing unit in OpenAPI spec: " + unit.name());
        }

        // /api/v1/docs renders self-hosted Swagger UI referencing WebJar assets
        HttpResponse<String> docsResp = client.send(
                HttpRequest.newBuilder(uri("/api/v1/docs")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, docsResp.statusCode());
        assertTrue(docsResp.headers().firstValue("Content-Type").orElse("").contains("text/html"));
        assertTrue(docsResp.body().contains("SwaggerUIBundle"));
        assertTrue(docsResp.body().contains("/api/v1/openapi.json"));

        Matcher cssMatch = Pattern.compile("href=\"(/webjars/swagger-ui/[^\"]+swagger-ui\\.css)\"").matcher(docsResp.body());
        assertTrue(cssMatch.find(), "Expected WebJar swagger-ui.css link");
        HttpResponse<String> cssResp = client.send(
                HttpRequest.newBuilder(uri(cssMatch.group(1))).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, cssResp.statusCode());

        Matcher jsMatch = Pattern.compile("src=\"(/webjars/swagger-ui/[^\"]+swagger-ui-bundle\\.js)\"").matcher(docsResp.body());
        assertTrue(jsMatch.find(), "Expected WebJar swagger-ui-bundle.js script");
        HttpResponse<String> jsResp = client.send(
                HttpRequest.newBuilder(uri(jsMatch.group(1))).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, jsResp.statusCode());

        // /llms.txt and /llm.txt both serve the agent guide without redirecting to /login before initial setup
        HttpResponse<String> llmsResp = client.send(
                HttpRequest.newBuilder(uri("/llms.txt")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, llmsResp.statusCode());
        assertTrue(llmsResp.headers().firstValue("Content-Type").orElse("").contains("text/markdown"));
        assertTrue(llmsResp.body().contains("Forked"));
        assertTrue(llmsResp.body().contains("/api/v1/openapi.json"));
        assertTrue(llmsResp.body().contains("/mcp"));

        HttpResponse<String> llmSingularResp = client.send(
                HttpRequest.newBuilder(uri("/llm.txt")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, llmSingularResp.statusCode());
        assertEquals(llmsResp.body(), llmSingularResp.body());
    }

    @Test
    void apiDocsCanBeDisabledWhileLlmsTxtRemainsAvailable() throws Exception {
        app = JavalinApp.create(new AccessControl("/login"), new PasskeyService(), null, null, ApiCors.parse("none"), false)
                .start(0);
        port = app.port();

        HttpResponse<String> docsResp = client.send(
                HttpRequest.newBuilder(uri("/api/v1/docs")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(404, docsResp.statusCode());

        HttpResponse<String> specResp = client.send(
                HttpRequest.newBuilder(uri("/api/v1/openapi.json")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(404, specResp.statusCode());

        HttpResponse<String> llmsResp = client.send(
                HttpRequest.newBuilder(uri("/llms.txt")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, llmsResp.statusCode());

        ApiDocsHandler defaultHandler = new ApiDocsHandler();
        assertTrue(defaultHandler.isDocsEnabled());
        assertFalse(new ApiDocsHandler(false).isDocsEnabled());
    }
}
