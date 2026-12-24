/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.cbor.databind.CBORMapper;
import forked.models.Unit;
import forked.security.AccessControl;
import forked.security.PasskeyService;
import io.javalin.Javalin;
import org.hibernate.SessionFactory;
import org.hibernate.cfg.AvailableSettings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.spec.ECGenParameterSpec;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RecipeAppTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final CBORMapper CBOR = new CBORMapper();

    private SessionFactory testSessionFactory;
    private Javalin app;
    private int port;
    private HttpClient client;

    @BeforeEach
    void setUp() {
        Properties h2Props = new Properties();
        h2Props.put(AvailableSettings.JAKARTA_JDBC_DRIVER, "org.h2.Driver");
        h2Props.put(AvailableSettings.JAKARTA_JDBC_URL,
                "jdbc:h2:mem:recipes_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
        h2Props.put(AvailableSettings.JAKARTA_JDBC_USER, "sa");
        h2Props.put(AvailableSettings.JAKARTA_JDBC_PASSWORD, "");
        h2Props.put(AvailableSettings.HBM2DDL_AUTO, "create-drop");
        h2Props.put(AvailableSettings.HIGHLIGHT_SQL, "false");

        testSessionFactory = AppHibernateSessionFactory.buildSessionFactory(
                AppHibernateConfig.configuration(h2Props)
        );
        AppHibernateSessionFactory.setSessionFactory(testSessionFactory);

        AccessControl accessControl = new AccessControl("/login");
        app = JavalinApp.create(accessControl, new PasskeyService()).start(0);
        port = app.port();
        client = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @AfterEach
    void tearDown() {
        if (app != null) {
            app.stop();
        }
        AppHibernateSessionFactory.setSessionFactory(null);
        if (testSessionFactory != null && testSessionFactory.isOpen()) {
            testSessionFactory.close();
        }
    }

    @Test
    void firstLoadRedirectsToHiddenLoginUntilPasskeySetupAndFullPasskeyAuthFlowWorks() throws Exception {
        // 1. Before any account exists, GET / and GET /recipes/anything redirect to /login
        HttpResponse<String> firstHome = client.send(
                HttpRequest.newBuilder(uri("/")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(302, firstHome.statusCode());
        assertEquals("/login", firstHome.headers().firstValue("Location").orElse(""));

        HttpResponse<String> firstRecipe = client.send(
                HttpRequest.newBuilder(uri("/recipes/anything")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(302, firstRecipe.statusCode());
        assertEquals("/login", firstRecipe.headers().firstValue("Location").orElse(""));

        // Health endpoint stays accessible before setup
        HttpResponse<String> healthBefore = client.send(
                HttpRequest.newBuilder(uri("/api/v1/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, healthBefore.statusCode());
        assertTrue(healthBefore.body().contains("\"status\":\"ok\""));
        assertTrue(healthBefore.body().contains("\"canEdit\":false"));

        // 2. Hidden login page renders Initial Setup state when no account exists
        HttpResponse<String> setupPage = client.send(
                HttpRequest.newBuilder(uri("/login")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, setupPage.statusCode());
        assertTrue(setupPage.body().contains("Initial Setup"));
        assertTrue(setupPage.body().contains("Register Passkey"));

        // 3. Complete real cryptographic WebAuthn registration with an EC P-256 keypair
        VirtualPasskey passkey = VirtualPasskey.generate();
        String sessionCookie = registerPasskey(passkey, "chef", "Laptop Key", null);
        assertNotNull(sessionCookie);

        // 4. After setup, unauthenticated GET / no longer redirects, shows public read-only notebook,
        //    and does NOT leak any link to /login or edit buttons
        HttpResponse<String> publicHome = client.send(
                HttpRequest.newBuilder(uri("/")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, publicHome.statusCode());
        assertEquals("nosniff", publicHome.headers().firstValue("X-Content-Type-Options").orElse(""));
        assertEquals("DENY", publicHome.headers().firstValue("X-Frame-Options").orElse(""));
        assertEquals("same-origin", publicHome.headers().firstValue("Referrer-Policy").orElse(""));
        assertTrue(publicHome.body().contains("notebook--index"));
        assertFalse(publicHome.body().contains("+ New Recipe"));
        assertFalse(publicHome.body().contains("href=\"/login\""));
        assertTrue(publicHome.body().contains("PT+Serif"));
        assertTrue(publicHome.body().contains("Roboto"));

        // Unauthenticated writes and unauthenticated re-registration are strictly forbidden (403)
        HttpResponse<String> blockedCreate = client.send(
                HttpRequest.newBuilder(uri("/recipes"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("name=Unauthorized&basePortions=2&portionType=PORTION"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(403, blockedCreate.statusCode());

        HttpResponse<String> blockedSecondSetup = client.send(
                HttpRequest.newBuilder(uri("/auth/register/options"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"attacker\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(403, blockedSecondSetup.statusCode());

        // 5. Authenticated GET / shows "+ New Recipe" and Account link
        HttpResponse<String> authHome = client.send(
                HttpRequest.newBuilder(uri("/"))
                        .header("Cookie", sessionCookie)
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, authHome.statusCode());
        assertTrue(authHome.body().contains("+ New Recipe"));
        assertTrue(authHome.body().contains("href=\"/login\""));

        // 6. Sign out invalidates the session cookie
        HttpResponse<String> logoutResp = client.send(
                HttpRequest.newBuilder(uri("/auth/logout"))
                        .header("Cookie", sessionCookie)
                        .POST(HttpRequest.BodyPublishers.noBody())
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(302, logoutResp.statusCode());

        HttpResponse<String> afterLogout = client.send(
                HttpRequest.newBuilder(uri("/recipes/new"))
                        .header("Cookie", sessionCookie)
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(403, afterLogout.statusCode());

        // 7. Hidden login page now renders Sign In state, and real WebAuthn assertion signs back in
        HttpResponse<String> loginPage = client.send(
                HttpRequest.newBuilder(uri("/login")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, loginPage.statusCode());
        assertTrue(loginPage.body().contains("Sign in with Passkey"));

        String newSessionCookie = loginWithPasskey(passkey);
        assertNotNull(newSessionCookie);

        HttpResponse<String> authHealth = client.send(
                HttpRequest.newBuilder(uri("/api/v1/health"))
                        .header("Cookie", newSessionCookie)
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, authHealth.statusCode());
        assertTrue(authHealth.body().contains("\"canEdit\":true"));

        // 8. Authenticated owner can register a second passkey
        VirtualPasskey secondKey = VirtualPasskey.generate();
        registerPasskey(secondKey, null, "Phone Key", newSessionCookie);
        HttpResponse<String> accountPage = client.send(
                HttpRequest.newBuilder(uri("/login"))
                        .header("Cookie", newSessionCookie)
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, accountPage.statusCode());
        assertTrue(accountPage.body().contains("Laptop Key"));
        assertTrue(accountPage.body().contains("Phone Key"));
    }

    @Test
    void notebookIndexLetterTabsAndDedicatedRecipePagesWorkForAuthenticatedAndPublicUsers() throws Exception {
        String sessionCookie = registerPasskey(VirtualPasskey.generate(), "owner", "Primary", null);

        // 1. Create two recipes under different letters (S and A)
        String sourdoughForm = formBody(List.of(
                Map.entry("name", "Sourdough Pancakes"),
                Map.entry("basePortions", "2"),
                Map.entry("portionType", "PORTION"),
                Map.entry("ingredientName", "Flour"),
                Map.entry("ingredientAmount", "250"),
                Map.entry("ingredientUnit", "GRAMS"),
                Map.entry("ingredientName", "Eggs"),
                Map.entry("ingredientAmount", "1,5"),
                Map.entry("ingredientUnit", "PIECES"),
                Map.entry("ingredientName", "Whole milk"),
                Map.entry("ingredientAmount", "300"),
                Map.entry("ingredientUnit", "MILLILITERS"),
                Map.entry("stepInstruction", "Whisk @Whole milk and @eggs together."),
                Map.entry("stepInstruction", "Fold in @Flour, then cook on griddle.")
        ));

        HttpResponse<String> createResp = client.send(
                HttpRequest.newBuilder(uri("/recipes"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("HX-Request", "true")
                        .POST(HttpRequest.BodyPublishers.ofString(sourdoughForm))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(201, createResp.statusCode());
        assertEquals("/recipes/sourdough-pancakes", createResp.headers().firstValue("HX-Push-Url").orElse(""));
        assertTrue(createResp.body().contains("Sourdough Pancakes"));
        assertTrue(createResp.body().contains("notebook--detail"));
        assertTrue(createResp.body().contains("&larr; To all recipes"));
        assertTrue(createResp.body().contains("<span class=\"ingredient-mention\" tabindex=\"0\" data-amount=\"300 ml\">whole milk</span>"));
        assertTrue(createResp.body().contains("<span class=\"ingredient-mention\" tabindex=\"0\" data-amount=\"1.5 pcs\">eggs</span>"));
        assertTrue(createResp.body().contains("<span class=\"ingredient-mention\" tabindex=\"0\" data-amount=\"250 g\">flour</span>, then cook on griddle."));

        String appleForm = formBody(List.of(
                Map.entry("name", "Apple Galette"),
                Map.entry("basePortions", "4"),
                Map.entry("portionType", "PORTION"),
                Map.entry("ingredientName", "Apples"),
                Map.entry("ingredientAmount", "4"),
                Map.entry("ingredientUnit", "PIECES"),
                Map.entry("stepInstruction", "Slice apples thinly and bake on pastry.")
        ));
        assertEquals(201, client.send(
                HttpRequest.newBuilder(uri("/recipes"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("HX-Request", "true")
                        .POST(HttpRequest.BodyPublishers.ofString(appleForm))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        ).statusCode());

        int sourdoughId = RecipeRepository.findAll("Sourdough").getFirst().getId();

        // 2. Public index shows ONLY recipe titles linking to /recipes/{slug}
        HttpResponse<String> publicIndex = client.send(
                HttpRequest.newBuilder(uri("/")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, publicIndex.statusCode());
        assertTrue(publicIndex.body().contains("Apple Galette"));
        assertTrue(publicIndex.body().contains("Sourdough Pancakes"));
        assertTrue(publicIndex.body().contains("href=\"/recipes/sourdough-pancakes\""));
        assertFalse(publicIndex.body().contains("cook on griddle."));
        assertFalse(publicIndex.body().contains("+ New Recipe"));

        // 3. Letter tab filtering works publicly
        HttpResponse<String> letterS = client.send(
                HttpRequest.newBuilder(uri("/?letter=S"))
                        .header("HX-Request", "true")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, letterS.statusCode());
        assertTrue(letterS.body().contains("Sourdough Pancakes"));
        assertFalse(letterS.body().contains("Apple Galette"));

        // 4. Public detail page shows ingredients, drag scrub attribute, print footer, and no Edit/Delete
        HttpResponse<String> publicDetail = client.send(
                HttpRequest.newBuilder(uri("/recipes/sourdough-pancakes")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, publicDetail.statusCode());
        assertTrue(publicDetail.body().contains("data-amount=\"250 g\">flour</span>"));
        assertTrue(publicDetail.body().contains("class=\"print-footer\""));
        assertTrue(publicDetail.body().contains("onclick=\"window.print()\""));
        assertTrue(publicDetail.body().contains("data-unit-system=\"imperial\""));
        assertTrue(publicDetail.body().contains("data-yield-scrub"));
        assertFalse(publicDetail.body().contains("hx-delete=\"/recipes/"));
        assertFalse(publicDetail.body().contains("/edit\""));

        HttpResponse<String> converterJs = client.send(
                HttpRequest.newBuilder(uri("/unit-converter.js")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, converterJs.statusCode());
        assertTrue(converterJs.body().contains("ForkedUnits"));

        for (String assetPath : List.of("/favicon.ico", "/favicon.svg", "/apple-touch-icon.png", "/logo.svg")) {
            HttpResponse<byte[]> assetResp = client.send(
                    HttpRequest.newBuilder(uri(assetPath)).GET().build(),
                    HttpResponse.BodyHandlers.ofByteArray()
            );
            assertEquals(200, assetResp.statusCode(), "Expected 200 for " + assetPath);
            assertTrue(assetResp.body().length > 0, "Expected non-empty body for " + assetPath);
        }

        for (String missingPath : List.of("/no-such-page", "/recipes/does-not-exist")) {
            HttpResponse<String> notFoundResp = client.send(
                    HttpRequest.newBuilder(uri(missingPath)).GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(404, notFoundResp.statusCode(), "Expected 404 for " + missingPath);
            assertTrue(notFoundResp.body().contains("Oops, someone ate this page"));
            assertTrue(notFoundResp.body().contains("/logo.svg"));
        }

        // Public HTMX portion scaling works and updates mention tooltips
        HttpResponse<String> scaledResp = client.send(
                HttpRequest.newBuilder(uri("/recipes/sourdough-pancakes/ingredients?portions=4"))
                        .header("HX-Request", "true")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, scaledResp.statusCode());
        assertTrue(scaledResp.body().contains("4 portions"));
        assertTrue(scaledResp.body().contains("data-amount=\"500 g\">flour</span>"));

        // 5. Authenticated PUT and DELETE work
        String updateForm = formBody(List.of(
                Map.entry("name", "Sourdough Waffles"),
                Map.entry("basePortions", "4"),
                Map.entry("portionType", "PIECE"),
                Map.entry("ingredientName", "Flour"),
                Map.entry("ingredientAmount", "320"),
                Map.entry("ingredientUnit", "GRAMS"),
                Map.entry("stepInstruction", "Bake in waffle iron until crisp.")
        ));

        HttpResponse<String> updateResp = client.send(
                HttpRequest.newBuilder(uri("/recipes/" + sourdoughId))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("HX-Request", "true")
                        .PUT(HttpRequest.BodyPublishers.ofString(updateForm))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, updateResp.statusCode());
        assertTrue(updateResp.body().contains("Sourdough Waffles"));
        assertTrue(updateResp.body().contains("4 pieces"));

        HttpResponse<String> deleteResp = client.send(
                HttpRequest.newBuilder(uri("/recipes/" + sourdoughId))
                        .header("Cookie", sessionCookie)
                        .header("HX-Request", "true")
                        .DELETE()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, deleteResp.statusCode());
        assertEquals("/", deleteResp.headers().firstValue("HX-Push-Url").orElse(""));
        assertFalse(deleteResp.body().contains("Sourdough Waffles"));
        assertTrue(deleteResp.body().contains("Apple Galette"));
    }

    @Test
    void temperatureAndDurationTokensAndTitlesHaveNoEmDash() {
        assertEquals("Bake at 180°C for 20 min", forked.views.TextFormat.temperatures("Bake at 180C for 20 min"));
        assertEquals("Bake at 180°C", forked.views.TextFormat.temperatures("Bake at 180 C"));
        assertEquals("200.5°C", forked.views.TextFormat.temperatures("200.5C"));
        assertEquals("Bake at 350°F for 20 min", forked.views.TextFormat.temperatures("Bake at 350F for 20 min"));
        assertEquals("Bake at 350°F", forked.views.TextFormat.temperatures("Bake at 350 F"));
        assertEquals("5 Cups of Flour", forked.views.TextFormat.temperatures("5 Cups of Flour"));
        var ranges = forked.views.StepTokenizer.tokenize(
                "Cook 10-15 min, then 5 to 10 minutes at 180-200C or 350-375F or 350F to 375F, chill 1 to 2 days, rest 2 hours, sear 30 seconds (not 5 c)",
                List.of(), 2, 2);
        assertEquals(List.of("10-15 min", "5 to 10 minutes", "180-200°C", "350-375°F", "350°F to 375°F", "1 to 2 days", "2 hours", "30 seconds"),
                ranges.stream().filter(x -> x.isMeasure()).map(x -> x.text()).toList());
        assertFalse(new forked.views.RecipeViewModels.NotebookShellModel(
                forked.views.RecipeViewModels.ViewKind.INDEX, null, java.util.Set.of(),
                false, "/login", null, null, null).pageTitle().contains("\u2014"));
    }

    @Test
    void unitsIncludeMetricImperialAndCulinaryUnits() {
        assertEquals("tbsp", Unit.TABLESPOONS.symbol());
        assertEquals("tsp", Unit.TEASPOONS.symbol());
        assertEquals("dl", Unit.DECILITERS.symbol());
        assertEquals("kg", Unit.KILOGRAMS.symbol());
        assertEquals("L", Unit.LITERS.symbol());
        assertEquals("oz", Unit.OUNCES.symbol());
        assertEquals("lb", Unit.POUNDS.symbol());
        assertEquals("fl oz", Unit.FLUID_OUNCES.symbol());
        assertEquals("cup", Unit.CUPS.symbolFor("1"));
        assertEquals("cups", Unit.CUPS.symbolFor("2"));
        assertEquals("pt", Unit.PINTS.symbol());
        assertEquals("qt", Unit.QUARTS.symbol());
        assertEquals("gal", Unit.GALLONS.symbol());
        assertTrue(Unit.TEXT.isText());
        assertEquals("", Unit.TEXT.symbol());
        assertEquals("Text (e.g. to taste)", Unit.TEXT.displayName());
    }

    @Test
    void textUnitIngredientsPersistRenderInTooltipsAndDoNotScale() throws Exception {
        String sessionCookie = registerPasskey(VirtualPasskey.generate(), "owner", "Primary", null);

        String createForm = formBody(List.of(
                Map.entry("name", "Roast Potatoes"),
                Map.entry("basePortions", "2"),
                Map.entry("portionType", "PORTION"),
                Map.entry("ingredientRowType", "ITEM"),
                Map.entry("ingredientName", "Potatoes"),
                Map.entry("ingredientAmount", "500"),
                Map.entry("ingredientUnit", "GRAMS"),
                Map.entry("ingredientRowType", "ITEM"),
                Map.entry("ingredientName", "Sea Salt"),
                Map.entry("ingredientAmount", "to taste"),
                Map.entry("ingredientUnit", "TEXT"),
                Map.entry("ingredientRowType", "ITEM"),
                Map.entry("ingredientName", "Olive Oil"),
                Map.entry("ingredientAmount", "enough to coat"),
                Map.entry("ingredientUnit", "TEXT"),
                Map.entry("stepRowType", "STEP"),
                Map.entry("stepInstruction", "Toss @Potatoes with @Olive Oil and season with @Sea Salt.")
        ));

        HttpResponse<String> createResp = client.send(
                HttpRequest.newBuilder(uri("/recipes"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("HX-Request", "true")
                        .POST(HttpRequest.BodyPublishers.ofString(createForm))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(201, createResp.statusCode(), createResp.body());
        assertTrue(createResp.body().contains("ingredient-qty--text\">to taste</span>"));
        assertTrue(createResp.body().contains("ingredient-qty--text\">enough to coat</span>"));
        assertTrue(createResp.body().contains("data-amount=\"to taste\">sea salt</span>"));
        assertTrue(createResp.body().contains("data-amount=\"enough to coat\">olive oil</span>"));

        // Scaling portions scales numeric ingredients but leaves text amounts unchanged
        HttpResponse<String> scaledResp = client.send(
                HttpRequest.newBuilder(uri("/recipes/roast-potatoes/ingredients?portions=4"))
                        .header("HX-Request", "true")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, scaledResp.statusCode());
        assertTrue(scaledResp.body().contains("1000"));
        assertTrue(scaledResp.body().contains("ingredient-qty--text\">to taste</span>"));
        assertTrue(scaledResp.body().contains("data-amount=\"to taste\">sea salt</span>"));

        // Edit form renders text amount input with type="text"
        HttpResponse<String> editResp = client.send(
                HttpRequest.newBuilder(uri("/recipes/roast-potatoes/edit"))
                        .header("Cookie", sessionCookie)
                        .header("HX-Request", "true")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, editResp.statusCode());
        assertTrue(editResp.body().contains("ingredient-qty-group"));
        assertTrue(editResp.body().contains("value=\"to taste\""));
        assertTrue(editResp.body().contains("value=\"TEXT\""));
        assertTrue(editResp.body().contains("value=\"Text\""));
        assertTrue(editResp.body().contains("placeholder=\"e.g. to taste\""));

        // Global ingredient dictionary remembers TEXT default unit
        HttpResponse<String> ingJson = client.send(
                HttpRequest.newBuilder(uri("/internal/ingredients"))
                        .header("Accept", "application/json")
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, ingJson.statusCode());
        assertTrue(ingJson.body().contains("\"Sea Salt\""));
        assertTrue(ingJson.body().contains("\"unit\":\"TEXT\""));

        // Blank text amount is allowed without returning 422
        String blankTextForm = formBody(List.of(
                Map.entry("name", "Simple Soup"),
                Map.entry("basePortions", "2"),
                Map.entry("portionType", "SERVING"),
                Map.entry("ingredientRowType", "ITEM"),
                Map.entry("ingredientName", "Water"),
                Map.entry("ingredientAmount", ""),
                Map.entry("ingredientUnit", "TEXT"),
                Map.entry("stepRowType", "STEP"),
                Map.entry("stepInstruction", "Boil @Water.")
        ));
        HttpResponse<String> blankTextResp = client.send(
                HttpRequest.newBuilder(uri("/recipes"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("HX-Request", "true")
                        .POST(HttpRequest.BodyPublishers.ofString(blankTextForm))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(201, blankTextResp.statusCode(), blankTextResp.body());

        // Zero numeric amount returns 422 with alert-error, and page configures HTMX to swap 422
        HttpResponse<String> homeResp = client.send(
                HttpRequest.newBuilder(uri("/")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, homeResp.statusCode());
        assertTrue(homeResp.body().contains("{\"code\":\"422\",\"swap\":true}"));
        assertTrue(homeResp.body().contains("id=\"app-error-banner\""));
        assertTrue(homeResp.body().contains("id=\"confirm-modal\""));
        assertTrue(homeResp.body().contains("/app-ui.js"));

        String zeroNumericForm = formBody(List.of(
                Map.entry("name", "Invalid Stew"),
                Map.entry("basePortions", "4"),
                Map.entry("portionType", "SERVING"),
                Map.entry("ingredientRowType", "ITEM"),
                Map.entry("ingredientName", "Water"),
                Map.entry("ingredientAmount", "0"),
                Map.entry("ingredientUnit", "GRAMS")
        ));
        HttpResponse<String> zeroResp = client.send(
                HttpRequest.newBuilder(uri("/recipes"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("HX-Request", "true")
                        .POST(HttpRequest.BodyPublishers.ofString(zeroNumericForm))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(422, zeroResp.statusCode());
        assertTrue(zeroResp.body().contains("alert-error"));
        assertTrue(zeroResp.body().contains("must be greater than zero"));
    }

    @Test
    void sectionDividersReorderingVariantsAndGlobalIngredientHistoryWork() throws Exception {
        String sessionCookie = registerPasskey(VirtualPasskey.generate(), "owner", "Primary", null);

        String baseForm = formBody(List.of(
                Map.entry("name", "Granola Bars"),
                Map.entry("variant", ""),
                Map.entry("basePortions", "16"),
                Map.entry("portionType", "PIECE"),
                Map.entry("ingredientRowType", "ITEM"),
                Map.entry("ingredientName", "Rolled Oats"),
                Map.entry("ingredientAmount", "140"),
                Map.entry("ingredientUnit", "GRAMS"),
                Map.entry("stepRowType", "PARAGRAPH"),
                Map.entry("stepInstruction", "Preheat oven to 180C and prep @Oats."),
                Map.entry("stepRowType", "STEP"),
                Map.entry("stepInstruction", "Bake for 20 to 25 minutes.")
        ));

        HttpResponse<String> baseCreate = client.send(
                HttpRequest.newBuilder(uri("/recipes"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("HX-Request", "true")
                        .POST(HttpRequest.BodyPublishers.ofString(baseForm))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(201, baseCreate.statusCode());
        assertTrue(baseCreate.body().contains("<p class=\"prep-paragraph\">"));
        assertTrue(baseCreate.body().contains("180°C"));
        assertTrue(baseCreate.body().contains("data-amount=\"140 g\">oats</span>"));
        assertTrue(baseCreate.body().contains("<h2 class=\"section-heading\">Preparation</h2>"));

        int originalId = RecipeRepository.findAll("Granola Bars").getFirst().getId();

        // Fork blocked when unauthenticated, allowed when signed in
        assertEquals(403, client.send(
                HttpRequest.newBuilder(uri("/recipes/" + originalId + "/fork")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        ).statusCode());

        HttpResponse<String> forkForm = client.send(
                HttpRequest.newBuilder(uri("/recipes/" + originalId + "/fork"))
                        .header("Cookie", sessionCookie)
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, forkForm.statusCode());
        assertTrue(forkForm.body().contains("Fork Recipe"));

        String forkSubmit = formBody(List.of(
                Map.entry("isFork", "true"),
                Map.entry("forkedFromId", String.valueOf(originalId)),
                Map.entry("name", "Granola Bars"),
                Map.entry("variant", "With honey"),
                Map.entry("basePortions", "16"),
                Map.entry("portionType", "PIECE"),
                Map.entry("ingredientRowType", "ITEM"),
                Map.entry("ingredientName", "Rolled Oats"),
                Map.entry("ingredientAmount", "140"),
                Map.entry("ingredientUnit", "GRAMS"),
                Map.entry("stepRowType", "STEP"),
                Map.entry("stepInstruction", "Mix @Rolled Oats with honey.")
        ));

        HttpResponse<String> forkCreated = client.send(
                HttpRequest.newBuilder(uri("/recipes"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .header("HX-Request", "true")
                        .POST(HttpRequest.BodyPublishers.ofString(forkSubmit))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(201, forkCreated.statusCode());
        assertEquals("/recipes/granola-bars-with-honey", forkCreated.headers().firstValue("HX-Push-Url").orElse(""));

        HttpResponse<String> indexResp = client.send(
                HttpRequest.newBuilder(uri("/")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, indexResp.statusCode());
        assertTrue(indexResp.body().contains("<div class=\"index-group-title\">Granola Bars</div>"));
        assertTrue(indexResp.body().contains(">Original</a>"));
        assertTrue(indexResp.body().contains(">With honey</a>"));

        HttpResponse<String> globalIngs = client.send(
                HttpRequest.newBuilder(uri("/internal/ingredients")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, globalIngs.statusCode());
        assertTrue(globalIngs.body().contains("\"name\":\"Rolled Oats\""));
    }

    @Test
    void partialMatchingAndSentenceCapitalizationWorkForIngredients() {
        var items = List.of(
                forked.models.IngredientItem.ingredient("ripe bananas", new java.math.BigDecimal("3"), Unit.PIECES),
                forked.models.IngredientItem.ingredient("rolled oats", new java.math.BigDecimal("140"), Unit.GRAMS)
        );
        assertEquals("Ripe Bananas", forked.views.TextFormat.titleCase("ripe bananas"));

        var segs = forked.views.StepTokenizer.tokenize(
                "@Ripe Bananas go first. @Bananas mash well with @Oats and @Ripe Bananas.",
                items, 2, 2);
        var mentions = segs.stream().filter(s -> s.isIngredient()).toList();
        assertEquals(4, mentions.size());
        assertEquals("Ripe bananas", mentions.get(0).text());
        assertEquals("Bananas", mentions.get(1).text());
        assertEquals("oats", mentions.get(2).text());
        assertEquals("ripe bananas", mentions.get(3).text());
    }

    @Test
    void demoModeEnablesOpenEditingSeedsGranolaBarsAndResetsData() throws Exception {
        Javalin demoApp = JavalinApp.create(new AccessControl("/login", true), new PasskeyService()).start(0);
        try {
            DemoMode.resetAndSeedNow();
            int demoPort = demoApp.port();

            // Home page opens directly (no /login redirect), shows demo banner + "+ New Recipe", no Account link
            HttpResponse<String> home = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + demoPort + "/")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, home.statusCode());
            assertTrue(home.body().contains("Demo site, data resets every 5 minutes"));
            assertTrue(home.body().contains("+ New Recipe"));
            assertTrue(home.body().contains("Granola Bars"));
            assertTrue(home.body().contains("Sugarfree, with banana"));
            assertFalse(home.body().contains("href=\"/login\""));

            // /login redirects to / and /auth/* is disabled in demo mode
            HttpResponse<String> loginResp = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + demoPort + "/login")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(302, loginResp.statusCode());
            assertEquals(403, client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + demoPort + "/auth/register/options"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("{}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            ).statusCode());

            // Unauthenticated visitor can create a recipe, and DemoMode.resetAndSeedNow() restores clean state
            String createForm = formBody(List.of(
                    Map.entry("name", "Visitor Test Soup"),
                    Map.entry("basePortions", "2"),
                    Map.entry("portionType", "PORTION"),
                    Map.entry("ingredientName", "Water"),
                    Map.entry("ingredientAmount", "500"),
                    Map.entry("ingredientUnit", "MILLILITERS"),
                    Map.entry("stepInstruction", "Boil @Water.")
            ));
            assertEquals(201, client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + demoPort + "/recipes"))
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            .header("HX-Request", "true")
                            .POST(HttpRequest.BodyPublishers.ofString(createForm))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            ).statusCode());
            assertFalse(RecipeRepository.findAll("Visitor Test Soup").isEmpty());

            DemoMode.resetAndSeedNow();
            assertTrue(RecipeRepository.findAll("Visitor Test Soup").isEmpty());
            assertFalse(RecipeRepository.findAll("Granola Bars").isEmpty());
        } finally {
            demoApp.stop();
        }
    }

    @Test
    void splitPortModeServesReadOnlyOnPublicPortAndEditableOnEditorPort() throws Exception {
        AccessControl splitAc = new AccessControl("/login", false, true);
        Javalin splitApp = JavalinApp.create(splitAc, new PasskeyService(), 0, 0).start();
        try {
            int pubPort = splitApp.port();
            int edPort = JavalinApp.getEditorLocalPort(splitApp);
            assertTrue(edPort > 0 && edPort != pubPort);

            // Public port opens directly (no /login redirect), is read-only, has no "+ New Recipe", no Account link, no Demo footer
            HttpResponse<String> pubHome = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + pubPort + "/")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, pubHome.statusCode());
            assertFalse(pubHome.body().contains("+ New Recipe"));
            assertFalse(pubHome.body().contains("href=\"/login\""));
            assertFalse(pubHome.body().contains("Demo site"));

            // Spoofed forwarded headers on public port cannot unlock writes
            HttpResponse<String> blockedCreate = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + pubPort + "/recipes"))
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            .header("X-Forwarded-For", "127.0.0.1")
                            .POST(HttpRequest.BodyPublishers.ofString("name=Blocked&basePortions=2&portionType=PORTION"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(403, blockedCreate.statusCode());

            // /login redirects to / and /auth/* is disabled in split-port mode
            assertEquals(302, client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + pubPort + "/login")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            ).statusCode());
            assertEquals(403, client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + edPort + "/auth/register/options"))
                            .header("Content-Type", "application/json")
                            .POST(HttpRequest.BodyPublishers.ofString("{}"))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            ).statusCode());

            // Editor port renders "+ New Recipe" without Account link or Demo footer and allows creating recipes
            HttpResponse<String> edHome = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + edPort + "/")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, edHome.statusCode());
            assertTrue(edHome.body().contains("+ New Recipe"));
            assertFalse(edHome.body().contains("href=\"/login\""));
            assertFalse(edHome.body().contains("Demo site"));

            String createForm = formBody(List.of(
                    Map.entry("name", "Split Port Pasta"),
                    Map.entry("basePortions", "2"),
                    Map.entry("portionType", "PORTION"),
                    Map.entry("ingredientName", "Pasta"),
                    Map.entry("ingredientAmount", "8"),
                    Map.entry("ingredientUnit", "OUNCES"),
                    Map.entry("stepInstruction", "Boil @Pasta and finish at 350F.")
            ));
            HttpResponse<String> created = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + edPort + "/recipes"))
                            .header("Content-Type", "application/x-www-form-urlencoded")
                            .header("HX-Request", "true")
                            .POST(HttpRequest.BodyPublishers.ofString(createForm))
                            .build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(201, created.statusCode());
            assertTrue(created.body().contains("data-amount=\"8 oz\""));
            assertTrue(created.body().contains("350°F"));

            // Created recipe is visible read-only on public port
            HttpResponse<String> pubDetail = client.send(
                    HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + pubPort + "/recipes/split-port-pasta")).GET().build(),
                    HttpResponse.BodyHandlers.ofString()
            );
            assertEquals(200, pubDetail.statusCode());
            assertTrue(pubDetail.body().contains("Split Port Pasta"));
            assertFalse(pubDetail.body().contains("/edit\""));
        } finally {
            splitApp.stop();
        }
    }

    private String registerPasskey(VirtualPasskey key, String username, String label, String existingCookie) throws Exception {
        Map<String, Object> optBody = new LinkedHashMap<>();
        if (username != null) {
            optBody.put("username", username);
        }
        if (label != null) {
            optBody.put("label", label);
        }

        HttpRequest.Builder optReq = HttpRequest.newBuilder(uri("/auth/register/options"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(optBody)));
        if (existingCookie != null) {
            optReq.header("Cookie", existingCookie);
        }

        HttpResponse<String> optResp = client.send(optReq.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(200, optResp.statusCode(), optResp.body());
        JsonNode opts = JSON.readTree(optResp.body());
        String challengeId = opts.get("challengeId").asText();
        String challenge = opts.get("publicKey").get("challenge").asText();
        String rpId = opts.get("publicKey").get("rp").get("id").asText();
        String origin = "http://127.0.0.1:" + port;

        byte[] clientDataJson = JSON.writeValueAsBytes(Map.of(
                "type", "webauthn.create",
                "challenge", challenge,
                "origin", origin,
                "crossOrigin", false
        ));
        byte[] attestationObject = key.createAttestationObject(rpId);

        Map<String, Object> verifyBody = Map.of(
                "challengeId", challengeId,
                "clientDataJSON", PasskeyService.b64UrlEncode(clientDataJson),
                "attestationObject", PasskeyService.b64UrlEncode(attestationObject),
                "label", label != null ? label : "Primary"
        );
        HttpRequest.Builder verifyReq = HttpRequest.newBuilder(uri("/auth/register/verify"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(verifyBody)));
        if (existingCookie != null) {
            verifyReq.header("Cookie", existingCookie);
        }

        HttpResponse<String> verifyResp = client.send(verifyReq.build(), HttpResponse.BodyHandlers.ofString());
        assertEquals(201, verifyResp.statusCode(), verifyResp.body());
        return extractSessionCookie(verifyResp);
    }

    private String loginWithPasskey(VirtualPasskey key) throws Exception {
        HttpResponse<String> optResp = client.send(
                HttpRequest.newBuilder(uri("/auth/login/options"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, optResp.statusCode(), optResp.body());
        JsonNode opts = JSON.readTree(optResp.body());
        String challengeId = opts.get("challengeId").asText();
        String challenge = opts.get("publicKey").get("challenge").asText();
        String rpId = opts.get("publicKey").get("rpId").asText();
        String origin = "http://127.0.0.1:" + port;

        byte[] clientDataJson = JSON.writeValueAsBytes(Map.of(
                "type", "webauthn.get",
                "challenge", challenge,
                "origin", origin,
                "crossOrigin", false
        ));
        byte[] authData = key.createAssertionAuthData(rpId);
        byte[] signature = key.sign(authData, clientDataJson);

        Map<String, Object> verifyBody = Map.of(
                "challengeId", challengeId,
                "credentialId", PasskeyService.b64UrlEncode(key.credentialId),
                "clientDataJSON", PasskeyService.b64UrlEncode(clientDataJson),
                "authenticatorData", PasskeyService.b64UrlEncode(authData),
                "signature", PasskeyService.b64UrlEncode(signature),
                "userHandle", ""
        );
        HttpResponse<String> verifyResp = client.send(
                HttpRequest.newBuilder(uri("/auth/login/verify"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(verifyBody)))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, verifyResp.statusCode(), verifyResp.body());
        return extractSessionCookie(verifyResp);
    }

    private static String extractSessionCookie(HttpResponse<String> resp) {
        return resp.headers().allValues("Set-Cookie").stream()
                .filter(v -> v.startsWith(AccessControl.SESSION_COOKIE_NAME + "="))
                .map(v -> v.split(";", 2)[0])
                .findFirst()
                .orElse(null);
    }

    private URI uri(String path) {
        return URI.create("http://127.0.0.1:" + port + path);
    }

    private static String formBody(List<Map.Entry<String, String>> fields) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : fields) {
            if (!sb.isEmpty()) {
                sb.append('&');
            }
            sb.append(URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8));
            sb.append('=');
            sb.append(URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8));
        }
        return sb.toString();
    }

    private static final class VirtualPasskey {
        private final KeyPair keyPair;
        private final byte[] credentialId;
        private int signCount = 1;

        private VirtualPasskey(KeyPair keyPair, byte[] credentialId) {
            this.keyPair = keyPair;
            this.credentialId = credentialId;
        }

        static VirtualPasskey generate() throws Exception {
            KeyPairGenerator kpg = KeyPairGenerator.getInstance("EC");
            kpg.initialize(new ECGenParameterSpec("secp256r1"));
            KeyPair kp = kpg.generateKeyPair();
            byte[] credId = UUID.randomUUID().toString().getBytes(StandardCharsets.UTF_8);
            return new VirtualPasskey(kp, credId);
        }

        byte[] createAttestationObject(String rpId) throws Exception {
            byte[] rpIdHash = sha256(rpId.getBytes(StandardCharsets.UTF_8));
            ECPublicKey pub = (ECPublicKey) keyPair.getPublic();
            Map<Integer, Object> coseKey = new LinkedHashMap<>();
            coseKey.put(1, 2);   // kty: EC2
            coseKey.put(3, -7);  // alg: ES256
            coseKey.put(-1, 1);  // crv: P-256
            coseKey.put(-2, toFixed32(pub.getW().getAffineX()));
            coseKey.put(-3, toFixed32(pub.getW().getAffineY()));
            byte[] coseBytes = CBOR.writeValueAsBytes(coseKey);

            ByteArrayOutputStream authData = new ByteArrayOutputStream();
            authData.write(rpIdHash);
            authData.write(0x41); // UP | AT
            authData.write(ByteBuffer.allocate(4).putInt(signCount).array());
            authData.write(new byte[16]); // AAGUID
            authData.write(ByteBuffer.allocate(2).putShort((short) credentialId.length).array());
            authData.write(credentialId);
            authData.write(coseBytes);

            Map<String, Object> attObj = new LinkedHashMap<>();
            attObj.put("fmt", "none");
            attObj.put("attStmt", Map.of());
            attObj.put("authData", authData.toByteArray());
            return CBOR.writeValueAsBytes(attObj);
        }

        byte[] createAssertionAuthData(String rpId) throws Exception {
            signCount++;
            ByteArrayOutputStream authData = new ByteArrayOutputStream();
            authData.write(sha256(rpId.getBytes(StandardCharsets.UTF_8)));
            authData.write(0x01); // UP
            authData.write(ByteBuffer.allocate(4).putInt(signCount).array());
            return authData.toByteArray();
        }

        byte[] sign(byte[] authData, byte[] clientDataJson) throws Exception {
            byte[] clientDataHash = sha256(clientDataJson);
            Signature sig = Signature.getInstance("SHA256withECDSA");
            sig.initSign(keyPair.getPrivate());
            sig.update(authData);
            sig.update(clientDataHash);
            return sig.sign();
        }

        private static byte[] sha256(byte[] input) throws Exception {
            return MessageDigest.getInstance("SHA-256").digest(input);
        }

        private static byte[] toFixed32(BigInteger value) {
            byte[] raw = value.toByteArray();
            byte[] out = new byte[32];
            if (raw.length == 32) {
                return raw;
            }
            if (raw.length > 32) {
                System.arraycopy(raw, raw.length - 32, out, 0, 32);
            } else {
                System.arraycopy(raw, 0, out, 32 - raw.length, raw.length);
            }
            return out;
        }
    }
}
