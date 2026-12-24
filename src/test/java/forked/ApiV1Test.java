/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import forked.handlers.ApiDtos;
import forked.models.OwnerAccount;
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
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiV1Test {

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
                "jdbc:h2:mem:api_v1_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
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

    private void startPasskeyApp(ApiCors cors) {
        app = JavalinApp.create(new AccessControl("/login"), new PasskeyService(), null, null, cors).start(0);
        port = app.port();
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private String seedOwnerSession() {
        OwnerAccount owner = AuthRepository.createOwnerWithCredential(
                "chef", "Chef", "uh-1", "Laptop", "cred-1", "acd-1", 0
        );
        String rawSession = AuthRepository.createSession(owner.getId());
        return AccessControl.SESSION_COOKIE_NAME + "=" + rawSession;
    }

    @Test
    void privateByDefaultBearerAuthCrudScalingIngredientsAndPublicReadToggle() throws Exception {
        startPasskeyApp(ApiCors.parse("none"));
        String sessionCookie = seedOwnerSession();

        // Health is always public
        HttpResponse<String> health = client.send(
                HttpRequest.newBuilder(uri("/api/v1/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, health.statusCode());
        assertTrue(health.body().contains("\"status\":\"ok\""));

        // Global ingredients moved to /internal/ingredients and NOT exposed under /api/v1/ingredients
        HttpResponse<String> noGlobalApi = client.send(
                HttpRequest.newBuilder(uri("/api/v1/ingredients")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(404, noGlobalApi.statusCode());
        assertTrue(noGlobalApi.body().contains("\"NOT_FOUND\""));

        // Private by default: unauthenticated reads & writes return 401 with WWW-Authenticate: Bearer
        HttpResponse<String> unauthList = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(401, unauthList.statusCode());
        assertEquals("Bearer", unauthList.headers().firstValue("WWW-Authenticate").orElse(""));
        assertTrue(unauthList.body().contains("\"UNAUTHORIZED\""));

        // Account page tabs render Account (default) and API (?tab=api)
        HttpResponse<String> accountTab = client.send(
                HttpRequest.newBuilder(uri("/login")).header("Cookie", sessionCookie).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, accountTab.statusCode());
        assertTrue(accountTab.body().contains("auth-tab-rail"));
        assertTrue(accountTab.body().contains("href=\"/login?tab=api\""));
        assertTrue(accountTab.body().contains("Registered Passkeys"));
        assertFalse(accountTab.body().contains("Personal API Tokens"));

        HttpResponse<String> apiTab = client.send(
                HttpRequest.newBuilder(uri("/login?tab=api")).header("Cookie", sessionCookie).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, apiTab.statusCode());
        assertTrue(apiTab.body().contains("Personal API Tokens"));
        assertTrue(apiTab.body().contains("Allow public read access"));
        assertTrue(apiTab.body().contains("No API tokens created yet."));

        // Mint a personal API token via passkey session cookie
        HttpResponse<String> createdTokenResp = client.send(
                HttpRequest.newBuilder(uri("/auth/api/tokens"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"label\":\"iOS Shortcut\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(201, createdTokenResp.statusCode(), createdTokenResp.body());
        JsonNode tokenJson = JSON.readTree(createdTokenResp.body());
        int tokenId = tokenJson.get("id").asInt();
        String rawToken = tokenJson.get("token").asText();
        assertTrue(rawToken.startsWith("fk_"));
        assertEquals("iOS Shortcut", tokenJson.get("label").asText());

        // Bearer token CANNOT manage tokens or API settings (cookie-only privilege boundary)
        HttpResponse<String> tokenBlockedSettings = client.send(
                HttpRequest.newBuilder(uri("/auth/api/settings"))
                        .header("Authorization", "Bearer " + rawToken)
                        .header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofString("{\"publicRead\":true}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(403, tokenBlockedSettings.statusCode());

        HttpResponse<String> tokenBlockedMint = client.send(
                HttpRequest.newBuilder(uri("/auth/api/tokens"))
                        .header("Authorization", "Bearer " + rawToken)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"label\":\"Escalated\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(403, tokenBlockedMint.statusCode());

        // POST /api/v1/recipes with Bearer token (testing unit aliases, section headers, text ingredients, temperature formatting)
        String createPayload = """
                {
                  "name": "Apple Galette",
                  "variant": "Spiced",
                  "basePortions": 6,
                  "portionType": "PORTION",
                  "ingredients": [
                    { "type": "section", "title": "For the dough" },
                    { "type": "item", "name": "Flour", "amount": 180, "unit": "g" },
                    { "name": "Apples", "amount": 4, "unit": "pcs" },
                    { "type": "item", "name": "Salt", "amountText": "to taste" }
                  ],
                  "steps": [
                    { "type": "section", "text": "Baking" },
                    { "type": "step", "text": "Bake at 190C until golden." },
                    { "type": "paragraph", "text": "Best served warm." }
                  ]
                }
                """;
        HttpResponse<String> createResp = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes"))
                        .header("Authorization", "Bearer " + rawToken)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(createPayload))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(201, createResp.statusCode(), createResp.body());
        assertEquals("/api/v1/recipes/apple-galette-spiced", createResp.headers().firstValue("Location").orElse(""));
        JsonNode created = JSON.readTree(createResp.body());
        assertEquals("apple-galette-spiced", created.get("slug").asText());
        assertEquals("Spiced", created.get("variant").asText());
        assertEquals("Bake at 190°C until golden.", created.get("steps").get(1).get("text").asText());
        assertEquals("GRAMS", created.get("ingredients").get(1).get("unit").asText());
        assertEquals("TEXT", created.get("ingredients").get(3).get("unit").asText());
        assertEquals("to taste", created.get("ingredients").get(3).get("amountText").asText());

        // GET /api/v1/recipes (summary, ?q=, ?letter=, ?full=true)
        HttpResponse<String> listSummary = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes?letter=A&q=Flour"))
                        .header("Authorization", "Bearer " + rawToken)
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, listSummary.statusCode());
        JsonNode listJson = JSON.readTree(listSummary.body());
        assertEquals(1, listJson.get("total").asInt());
        assertNull(listJson.get("recipes").get(0).get("steps"));

        HttpResponse<String> listFull = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes?full=true"))
                        .header("Authorization", "Bearer " + rawToken)
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, listFull.statusCode());
        assertNotNull(JSON.readTree(listFull.body()).get("recipes").get(0).get("steps"));

        // GET /api/v1/recipes/{slug}?portions=9 scales numeric ingredients
        HttpResponse<String> scaledDetail = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes/apple-galette-spiced?portions=9"))
                        .header("Authorization", "Bearer " + rawToken)
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, scaledDetail.statusCode());
        JsonNode detailJson = JSON.readTree(scaledDetail.body());
        assertEquals(6, detailJson.get("basePortions").asInt());
        assertEquals(9, detailJson.get("portions").asInt());
        assertEquals(270, detailJson.get("ingredients").get(1).get("scaledAmount").asInt());
        assertNull(detailJson.get("ingredients").get(3).get("scaledAmount"));

        // GET /api/v1/recipes/{slug}/ingredients?portions=12
        HttpResponse<String> ingredientsOnly = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes/apple-galette-spiced/ingredients?portions=12"))
                        .header("Authorization", "Bearer " + rawToken)
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, ingredientsOnly.statusCode());
        JsonNode ingRespJson = JSON.readTree(ingredientsOnly.body());
        assertEquals(12, ingRespJson.get("portions").asInt());
        assertEquals(360, ingRespJson.get("ingredients").get(1).get("scaledAmount").asInt());
        assertNull(ingRespJson.get("steps"));

        // PUT /api/v1/recipes/{slug} updates recipe & regenerates slug
        String updatePayload = """
                {
                  "name": "Pear Galette",
                  "basePortions": 4,
                  "ingredients": [
                    { "type": "item", "name": "Pears", "amount": 3, "unit": "PIECES" }
                  ],
                  "steps": [
                    { "type": "step", "text": "Slice @Pears and bake at 350F." }
                  ]
                }
                """;
        HttpResponse<String> updateResp = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes/apple-galette-spiced"))
                        .header("Authorization", "Bearer " + rawToken)
                        .header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofString(updatePayload))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, updateResp.statusCode(), updateResp.body());
        JsonNode updatedJson = JSON.readTree(updateResp.body());
        assertEquals("pear-galette", updatedJson.get("slug").asText());
        assertEquals("Slice @Pears and bake at 350°F.", updatedJson.get("steps").get(0).get("text").asText());

        // Enable public read access via Account -> API settings endpoint
        HttpResponse<String> toggleOn = client.send(
                HttpRequest.newBuilder(uri("/auth/api/settings"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofString("{\"publicRead\":true}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, toggleOn.statusCode());
        assertTrue(toggleOn.body().contains("\"publicRead\":true"));

        // API tab now reflects token in list (with last-used date) and publicRead enabled
        HttpResponse<String> apiTabAfter = client.send(
                HttpRequest.newBuilder(uri("/login?tab=api")).header("Cookie", sessionCookie).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, apiTabAfter.statusCode());
        assertTrue(apiTabAfter.body().contains("iOS Shortcut"));
        assertTrue(apiTabAfter.body().contains("Used "));
        assertTrue(apiTabAfter.body().contains("Public read"));

        // Unauthenticated GET works now on list, detail, and /ingredients; writes still require auth (401)
        assertEquals(200, client.send(HttpRequest.newBuilder(uri("/api/v1/recipes")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200, client.send(HttpRequest.newBuilder(uri("/api/v1/recipes/pear-galette")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200, client.send(HttpRequest.newBuilder(uri("/api/v1/recipes/pear-galette/ingredients")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(401, client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes/pear-galette")).DELETE().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());

        // DELETE /api/v1/recipes/{slug} with Bearer token succeeds
        HttpResponse<String> deleteResp = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes/pear-galette"))
                        .header("Authorization", "Bearer " + rawToken)
                        .DELETE().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(204, deleteResp.statusCode());

        // Revoke token -> subsequent Bearer writes fail with 401
        HttpResponse<String> revokeResp = client.send(
                HttpRequest.newBuilder(uri("/auth/api/tokens/" + tokenId))
                        .header("Cookie", sessionCookie)
                        .DELETE().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(204, revokeResp.statusCode());

        HttpResponse<String> afterRevoke = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes"))
                        .header("Authorization", "Bearer " + rawToken)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"Blocked\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(401, afterRevoke.statusCode());

        // Turn public read back off -> reads become private again
        assertEquals(200, client.send(
                HttpRequest.newBuilder(uri("/auth/api/settings"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofString("{\"publicRead\":false}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(401, client.send(HttpRequest.newBuilder(uri("/api/v1/recipes")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
    }

    @Test
    void validationErrorsBadJsonAndNotFoundEdgeCases() throws Exception {
        startPasskeyApp(ApiCors.parse("none"));
        String sessionCookie = seedOwnerSession();

        // Malformed JSON and blank body -> 400
        assertEquals(400, client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{not-json"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(400, client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("   "))
                        .build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());

        // Rich 422 validation across fields
        String invalidPayload = """
                {
                  "name": " ",
                  "basePortions": 0,
                  "portionType": "BUCKET",
                  "ingredients": [
                    null,
                    { "type": "section", "title": "  " },
                    { "type": "weird", "name": "X" },
                    { "type": "item", "name": "" },
                    { "type": "item", "name": "Milk", "amount": 100, "unit": "BARRELS" },
                    { "type": "item", "name": "Sugar", "unit": "GRAMS" },
                    { "type": "item", "name": "Butter", "amount": -5, "unit": "GRAMS" }
                  ],
                  "steps": [
                    null,
                    { "type": "step", "text": "  " },
                    { "type": "unknown", "text": "Do something" }
                  ]
                }
                """;
        HttpResponse<String> invalidResp = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(invalidPayload))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(422, invalidResp.statusCode());
        JsonNode errJson = JSON.readTree(invalidResp.body());
        assertEquals("VALIDATION_ERROR", errJson.get("code").asText());
        assertTrue(errJson.get("details").size() >= 10);

        // Create valid recipe, then test invalid portions query params and PUT validation
        HttpResponse<String> okCreate = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"Toast\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(201, okCreate.statusCode());

        assertEquals(400, client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes/toast?portions=0"))
                        .header("Cookie", sessionCookie).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(400, client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes/toast/ingredients?portions=abc"))
                        .header("Cookie", sessionCookie).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(422, client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes/toast"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofString("{\"name\":\"\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());

        // 404 cases
        assertEquals(404, client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes/missing"))
                        .header("Cookie", sessionCookie).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(404, client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes/missing/ingredients"))
                        .header("Cookie", sessionCookie).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(404, client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes/missing"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofString("{\"name\":\"X\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(404, client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes/missing"))
                        .header("Cookie", sessionCookie).DELETE().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());

        // Auth API endpoint error paths
        assertEquals(400, client.send(
                HttpRequest.newBuilder(uri("/auth/api/settings"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofString("{bad"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(400, client.send(
                HttpRequest.newBuilder(uri("/auth/api/tokens"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{bad"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(400, client.send(
                HttpRequest.newBuilder(uri("/auth/api/tokens/not-a-number"))
                        .header("Cookie", sessionCookie).DELETE().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(404, client.send(
                HttpRequest.newBuilder(uri("/auth/api/tokens/99999"))
                        .header("Cookie", sessionCookie).DELETE().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());

        // Direct unit helper checks
        assertNull(ApiDtos.parseUnit("  "));
        assertEquals(Unit.TABLESPOONS, ApiDtos.parseUnit("tbsp"));
        assertEquals(Unit.GRAMS, ApiDtos.parseUnit("GRAMS"));
        assertFalse(ApiDtos.validateAndConvert(null).isValid());
    }

    @Test
    void corsPolicyAndSplitPortApiAccessControlWork() throws Exception {
        // 1. Explicit allowlist CORS + preflight
        startPasskeyApp(ApiCors.parse("https://planner.example.com/, http://localhost:3000"));
        HttpResponse<String> preflightAllowed = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes"))
                        .header("Origin", "https://planner.example.com")
                        .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(204, preflightAllowed.statusCode());
        assertEquals("https://planner.example.com", preflightAllowed.headers().firstValue("Access-Control-Allow-Origin").orElse(""));
        assertEquals("Origin", preflightAllowed.headers().firstValue("Vary").orElse(""));
        assertTrue(preflightAllowed.headers().firstValue("Access-Control-Allow-Credentials").isEmpty());

        HttpResponse<String> preflightDenied = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes"))
                        .header("Origin", "https://evil.example.com")
                        .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(204, preflightDenied.statusCode());
        assertTrue(preflightDenied.headers().firstValue("Access-Control-Allow-Origin").isEmpty());

        // Wildcard CORS unit check
        ApiCors wildcard = ApiCors.parse("*");
        assertEquals("*", wildcard.resolveAllowedOrigin("https://anything.example"));
        assertNull(wildcard.resolveAllowedOrigin(" "));
        assertFalse(ApiCors.parse("none").isEnabled());
        assertFalse(ApiCors.parse("").isEnabled());

        app.stop();

        // 2. Split-port mode: public port private by default, editor port full read/write
        AccessControl splitPrivate = new AccessControl("/login", false, true, false);
        app = JavalinApp.create(splitPrivate, new PasskeyService(), 0, 0, ApiCors.parse("*")).start();
        int pubPort = app.port();
        int edPort = JavalinApp.getEditorLocalPort(app);

        assertEquals(403, client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + pubPort + "/api/v1/recipes")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(403, client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + pubPort + "/api/v1/recipes"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"Denied\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(201, client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + edPort + "/api/v1/recipes"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"Allowed On Editor\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200, client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + edPort + "/api/v1/recipes")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        // Token management is disabled in split-port mode
        assertEquals(403, client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + edPort + "/auth/api/tokens"))
                        .POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());

        app.stop();

        // 3. Split-port mode with API_PUBLIC_READ=true: public port allows GET, rejects writes
        AccessControl splitPublicRead = new AccessControl("/login", false, true, true);
        app = JavalinApp.create(splitPublicRead, new PasskeyService(), 0, 0, ApiCors.parse("none")).start();
        int pubPort2 = app.port();
        assertEquals(200, client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + pubPort2 + "/api/v1/recipes")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(403, client.send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + pubPort2 + "/api/v1/recipes"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"Blocked\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
    }
}
