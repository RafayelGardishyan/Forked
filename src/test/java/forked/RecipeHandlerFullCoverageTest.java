/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked;

import forked.models.Recipe;
import forked.security.AccessControl;
import forked.security.PasskeyService;
import io.javalin.Javalin;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.AvailableSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecipeHandlerFullCoverageTest {

    private Javalin app;
    private int port;
    private HttpClient client;

    @BeforeEach
    void setUp() {
        Properties props = new Properties();
        props.put(AvailableSettings.JAKARTA_JDBC_DRIVER, "org.h2.Driver");
        props.put(AvailableSettings.JAKARTA_JDBC_URL,
                "jdbc:h2:mem:handler_cov_" + System.nanoTime() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        props.put(AvailableSettings.JAKARTA_JDBC_USER, "sa");
        props.put(AvailableSettings.JAKARTA_JDBC_PASSWORD, "");
        props.put(AvailableSettings.HBM2DDL_AUTO, "create-drop");

        SessionFactory factory = AppHibernateSessionFactory.buildSessionFactory(AppHibernateConfig.configuration(props));
        AppHibernateSessionFactory.setSessionFactory(factory);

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
    }

    private void startApp(AccessControl accessControl) {
        if (app != null) {
            app.stop();
        }
        app = JavalinApp.create(accessControl, new PasskeyService()).start(0);
        port = app.port();
    }

    private URI uri(String path) {
        return URI.create("http://localhost:" + port + path);
    }

    private static String formBody(List<Map.Entry<String, String>> fields) {
        return fields.stream()
                .map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)
                        + "=" + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(Collectors.joining("&"));
    }

    @Test
    void formEndpointsValidationNonHtmxRedirectsAndJsonApiWork() throws Exception {
        startApp(new AccessControl("/login", true, false)); // demo mode (open editing)

        // Form fragment endpoints & newForm
        assertEquals(200, client.send(HttpRequest.newBuilder(uri("/recipes/new")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200, client.send(HttpRequest.newBuilder(uri("/recipes/form/ingredient-row")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200, client.send(HttpRequest.newBuilder(uri("/recipes/form/ingredient-section-row")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200, client.send(HttpRequest.newBuilder(uri("/recipes/form/step-row")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200, client.send(HttpRequest.newBuilder(uri("/recipes/form/step-section-row")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());

        // Create via JSON API on POST /api/v1/recipes
        HttpResponse<String> badJsonName = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"   \"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(422, badJsonName.statusCode());

        String fullJson = """
                {
                  "name": "123 Soup",
                  "variant": "Quick",
                  "portionType": "PIECE",
                  "basePortions": 4,
                  "ingredients": [
                    {"type": "item", "name": "Broth", "amount": 500, "unit": "MILLILITERS"}
                  ],
                  "steps": [
                    {"type": "step", "text": "Heat @Broth."}
                  ]
                }
                """;
        HttpResponse<String> jsonCreate = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(fullJson))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(201, jsonCreate.statusCode(), jsonCreate.body());
        assertTrue(jsonCreate.body().contains("123-soup-quick"));

        // GET /api/v1/recipes and GET /recipes HTML index
        HttpResponse<String> jsonList = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes?q=Soup"))
                        .header("Accept", "application/json")
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, jsonList.statusCode());
        assertTrue(jsonList.body().contains("123 Soup"));

        HttpResponse<String> htmlIndex = client.send(
                HttpRequest.newBuilder(uri("/recipes?letter=9"))
                        .header("Accept", "text/html")
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, htmlIndex.statusCode());

        // Non-letter recipe detail, edit, fork, and scaled ingredients edge cases
        assertEquals(200, client.send(HttpRequest.newBuilder(uri("/recipes/123-soup-quick?portions=abc")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200, client.send(HttpRequest.newBuilder(uri("/recipes/123-soup-quick/edit")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200, client.send(HttpRequest.newBuilder(uri("/recipes/123-soup-quick/fork")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(200, client.send(HttpRequest.newBuilder(uri("/recipes/123-soup-quick/ingredients?portions=999")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(404, client.send(HttpRequest.newBuilder(uri("/recipes/nope/ingredients")).GET().build(),
                HttpResponse.BodyHandlers.ofString()).statusCode());

        // Non-HTMX form POST -> 302 redirect
        String nonHtmxCreate = formBody(List.of(
                Map.entry("name", "Tomato Salad"),
                Map.entry("basePortions", "2"),
                Map.entry("portionType", "INVALID_TYPE"),
                Map.entry("ingredientRowType", "SECTION"),
                Map.entry("ingredientName", "Base"),
                Map.entry("ingredientAmount", ""),
                Map.entry("ingredientUnit", "INVALID_UNIT"),
                Map.entry("ingredientRowType", "ITEM"),
                Map.entry("ingredientName", ""),
                Map.entry("ingredientAmount", ""),
                Map.entry("ingredientUnit", "GRAMS"),
                Map.entry("ingredientRowType", "ITEM"),
                Map.entry("ingredientName", "Tomatoes"),
                Map.entry("ingredientAmount", "3"),
                Map.entry("ingredientUnit", "PIECES"),
                Map.entry("stepRowType", "SECTION"),
                Map.entry("stepInstruction", "Assembly"),
                Map.entry("stepRowType", "STEP"),
                Map.entry("stepInstruction", "Slice @Tomatoes.")
        ));
        HttpResponse<String> redirectCreate = client.send(
                HttpRequest.newBuilder(uri("/recipes"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(nonHtmxCreate))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(302, redirectCreate.statusCode());
        assertEquals("/recipes/tomato-salad", redirectCreate.headers().firstValue("Location").orElse(""));

        // Non-HTMX PUT update -> 302 redirect, plus 422 validation error on PUT, plus 404 on missing PUT
        HttpResponse<String> redirectUpdate = client.send(
                HttpRequest.newBuilder(uri("/recipes/tomato-salad"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .PUT(HttpRequest.BodyPublishers.ofString(nonHtmxCreate))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(302, redirectUpdate.statusCode());

        HttpResponse<String> invalidUpdate = client.send(
                HttpRequest.newBuilder(uri("/recipes/tomato-salad"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .PUT(HttpRequest.BodyPublishers.ofString(formBody(List.of(
                                Map.entry("name", ""),
                                Map.entry("basePortions", "2")
                        ))))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(422, invalidUpdate.statusCode());
        assertTrue(invalidUpdate.body().contains("Recipe name is required."));

        assertEquals(404, client.send(
                HttpRequest.newBuilder(uri("/recipes/missing"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .PUT(HttpRequest.BodyPublishers.ofString(nonHtmxCreate))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        ).statusCode());

        // All form validation error branches on POST /recipes
        assertValidationError(List.of(Map.entry("name", "A"), Map.entry("basePortions", "0")),
                "Base yield must be at least 1.");
        assertValidationError(List.of(Map.entry("name", "A"), Map.entry("basePortions", "abc")),
                "Base yield must be a whole number.");
        assertValidationError(List.of(
                Map.entry("name", "A"),
                Map.entry("ingredientRowType", "ITEM"),
                Map.entry("ingredientName", ""),
                Map.entry("ingredientAmount", "50"),
                Map.entry("ingredientUnit", "GRAMS")
        ), "Every ingredient with an amount needs a name.");
        assertValidationError(List.of(
                Map.entry("name", "A"),
                Map.entry("ingredientRowType", "ITEM"),
                Map.entry("ingredientName", "Flour"),
                Map.entry("ingredientAmount", ""),
                Map.entry("ingredientUnit", "GRAMS")
        ), "Please enter an amount for 'Flour'.");
        assertValidationError(List.of(
                Map.entry("name", "A"),
                Map.entry("ingredientRowType", "ITEM"),
                Map.entry("ingredientName", "Flour"),
                Map.entry("ingredientAmount", "not-a-number"),
                Map.entry("ingredientUnit", "GRAMS")
        ), "Invalid numeric amount for 'Flour'.");

        // Non-HTMX DELETE -> 204, missing DELETE -> 404
        HttpResponse<String> delOk = client.send(
                HttpRequest.newBuilder(uri("/recipes/tomato-salad")).DELETE().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(204, delOk.statusCode());
        assertEquals(404, client.send(
                HttpRequest.newBuilder(uri("/recipes/tomato-salad")).DELETE().build(),
                HttpResponse.BodyHandlers.ofString()
        ).statusCode());

        // Corner cases: comma decimals, non-breaking spaces, and HTML escaping (XSS defense)
        String edgeForm = formBody(List.of(
                Map.entry("name", "\u00A0Spiced <b>Tea</b>\u00A0"),
                Map.entry("variant", "<script>alert(1)</script>"),
                Map.entry("basePortions", "2"),
                Map.entry("portionType", "PORTION"),
                Map.entry("ingredientRowType", "ITEM"),
                Map.entry("ingredientName", "Cardamom\u00A0Pods"),
                Map.entry("ingredientAmount", "1,5"),
                Map.entry("ingredientUnit", "TEASPOONS"),
                Map.entry("stepRowType", "STEP"),
                Map.entry("stepInstruction", "Steep @Cardamom Pods at 95,5C for 3.5 to 4 minutes.")
        ));
        HttpResponse<String> edgeResp = client.send(
                HttpRequest.newBuilder(uri("/recipes"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("HX-Request", "true")
                        .POST(HttpRequest.BodyPublishers.ofString(edgeForm))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(201, edgeResp.statusCode(), edgeResp.body());
        assertFalse(edgeResp.body().contains("<script>alert(1)</script>"));
        assertTrue(edgeResp.body().contains("&lt;script&gt;alert(1)&lt;/script&gt;"));
        assertTrue(edgeResp.body().contains("1.5"));
        assertTrue(edgeResp.body().contains("95,5°C"));
    }

    private void assertValidationError(List<Map.Entry<String, String>> fields, String expectedFragment) throws Exception {
        HttpResponse<String> resp = client.send(
                HttpRequest.newBuilder(uri("/recipes"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("HX-Request", "true")
                        .POST(HttpRequest.BodyPublishers.ofString(formBody(fields)))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(422, resp.statusCode(), resp.body());
        assertTrue(resp.body().contains(expectedFragment),
                "Expected [" + expectedFragment + "] in: " + resp.body());
    }

    @Test
    void demoLimitEnforcedForBothFormAndJson() throws Exception {
        startApp(new AccessControl("/login", true, false));
        for (int i = 0; i < DemoMode.MAX_RECIPES; i++) {
            RecipeRepository.create(Recipe.newRecipe("Sample " + i));
        }

        HttpResponse<String> formBlocked = client.send(
                HttpRequest.newBuilder(uri("/recipes"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("HX-Request", "true")
                        .POST(HttpRequest.BodyPublishers.ofString(formBody(List.of(
                                Map.entry("name", "One Too Many"),
                                Map.entry("basePortions", "2")
                        ))))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(422, formBlocked.statusCode());
        assertTrue(formBlocked.body().contains("Demo limit reached"));

        HttpResponse<String> formBlockedInvalid = client.send(
                HttpRequest.newBuilder(uri("/recipes"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("HX-Request", "true")
                        .POST(HttpRequest.BodyPublishers.ofString(formBody(List.of(
                                Map.entry("name", ""),
                                Map.entry("basePortions", "0")
                        ))))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(422, formBlockedInvalid.statusCode());
        assertTrue(formBlockedInvalid.body().contains("Demo limit reached"));

        HttpResponse<String> jsonBlocked = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"One Too Many\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(409, jsonBlocked.statusCode());
        assertTrue(jsonBlocked.body().contains("Demo limit reached"));
    }

    @Test
    void javalinAppErrorHandlersHtmxFirstLoadGateAndLogoutWork() throws Exception {
        startApp(new AccessControl("/login", false, false));

        // First-load HTMX redirect vs regular GET redirect, and static asset bypass
        HttpResponse<String> htmxGate = client.send(
                HttpRequest.newBuilder(uri("/"))
                        .header("HX-Request", "true")
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(302, htmxGate.statusCode());
        assertEquals("/login", htmxGate.headers().firstValue("HX-Redirect").orElse(""));

        HttpResponse<String> staticBypass = client.send(
                HttpRequest.newBuilder(uri("/styles.css")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, staticBypass.statusCode());

        // Forbidden responses: HTMX (POST bypasses GET first-load gate), JSON, plain text
        HttpResponse<String> forbHtmx = client.send(
                HttpRequest.newBuilder(uri("/recipes"))
                        .header("HX-Request", "true")
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("name=Blocked"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(403, forbHtmx.statusCode());
        assertTrue(forbHtmx.body().contains("alert-error"));

        HttpResponse<String> unauthJson = client.send(
                HttpRequest.newBuilder(uri("/api/v1/recipes"))
                        .header("Accept", "application/json")
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"name\":\"X\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(401, unauthJson.statusCode());
        assertTrue(unauthJson.body().contains("\"error\""));

        HttpResponse<String> forbJson = client.send(
                HttpRequest.newBuilder(uri("/recipes"))
                        .header("Accept", "application/json")
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("name=Blocked"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(403, forbJson.statusCode());
        assertTrue(forbJson.body().contains("\"error\""));

        // BadRequest responses: JSON (/auth/login/options before any account)
        HttpResponse<String> badReqJson = client.send(
                HttpRequest.newBuilder(uri("/auth/login/options"))
                        .header("Accept", "application/json")
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(400, badReqJson.statusCode());
        assertTrue(badReqJson.body().contains("\"error\""));

        // HTMX logout returns 204 + HX-Redirect
        HttpResponse<String> htmxLogout = client.send(
                HttpRequest.newBuilder(uri("/auth/logout"))
                        .header("HX-Request", "true")
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(204, htmxLogout.statusCode());
        assertEquals("/", htmxLogout.headers().firstValue("HX-Redirect").orElse(""));

        // Create an owner so first-load gate passes, then test 404 (HTML + JSON) and 500 error handler
        AuthRepository.createOwnerWithCredential("owner", "Owner", "uh", "Primary", "c1", "acd", 0);

        HttpResponse<String> notFoundHtml = client.send(
                HttpRequest.newBuilder(uri("/recipes/does-not-exist")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(404, notFoundHtml.statusCode());
        assertTrue(notFoundHtml.body().contains("Oops, someone ate this page"));

        HttpResponse<String> notFoundApi = client.send(
                HttpRequest.newBuilder(uri("/api/does-not-exist")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(404, notFoundApi.statusCode());
        assertTrue(notFoundApi.body().contains("\"error\""));

        HttpResponse<String> notFoundJsonAccept = client.send(
                HttpRequest.newBuilder(uri("/recipes/does-not-exist"))
                        .header("Accept", "application/json")
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(404, notFoundJsonAccept.statusCode());
        assertTrue(notFoundJsonAccept.body().contains("\"error\""));

        // Plain-text 403 and XSS/comma-decimal/NBSP corner cases
        HttpResponse<String> forbPlain = client.send(
                HttpRequest.newBuilder(uri("/recipes"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("name=Blocked"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(403, forbPlain.statusCode());

        // Trigger genuine 500 by closing the SessionFactory while handling requests (HTML + JSON)
        AppHibernateSessionFactory.getSessionFactory().close();
        HttpResponse<String> errText = client.send(
                HttpRequest.newBuilder(uri("/")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(500, errText.statusCode());
        assertFalse(errText.body().isBlank());

        HttpResponse<String> errJson = client.send(
                HttpRequest.newBuilder(uri("/internal/ingredients"))
                        .header("Accept", "application/json")
                        .GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(500, errJson.statusCode());
        assertTrue(errJson.body().contains("\"error\""));
    }
}
