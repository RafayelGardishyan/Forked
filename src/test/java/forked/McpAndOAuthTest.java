/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import forked.mcp.McpOAuthHandler;
import forked.models.ApiToken;
import forked.models.Ingredient;
import forked.models.IngredientItem;
import forked.models.IngredientMatcher;
import forked.models.OwnerAccount;
import forked.models.Recipe;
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
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class McpAndOAuthTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String PKCE_VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk_verifier123";

    private SessionFactory sessionFactory;
    private Javalin app;
    private int port;
    private HttpClient client;

    @BeforeEach
    void setUp() {
        Properties h2Props = new Properties();
        h2Props.put(AvailableSettings.JAKARTA_JDBC_DRIVER, "org.h2.Driver");
        h2Props.put(AvailableSettings.JAKARTA_JDBC_URL,
                "jdbc:h2:mem:mcp_oauth_" + UUID.randomUUID() + ";MODE=PostgreSQL;DB_CLOSE_DELAY=-1");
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

    private URI uri(int targetPort, String path) {
        return URI.create("http://localhost:" + targetPort + path);
    }

    private String seedOwnerSession() {
        OwnerAccount owner = AuthRepository.createOwnerWithCredential(
                "chef", "Chef", "uh-1", "Laptop", "cred-1", "acd-1", 0
        );
        String rawSession = AuthRepository.createSession(owner.getId());
        return AccessControl.SESSION_COOKIE_NAME + "=" + rawSession;
    }

    private HttpResponse<String> postMcp(int targetPort, String body, String bearerToken, String origin) throws Exception {
        HttpRequest.Builder req = HttpRequest.newBuilder(uri(targetPort, "/mcp"))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (bearerToken != null) {
            req.header("Authorization", "Bearer " + bearerToken);
        }
        if (origin != null) {
            req.header("Origin", origin);
        }
        return client.send(req.build(), HttpResponse.BodyHandlers.ofString());
    }

    @Test
    void mcpAndOAuthAreDisabledByDefaultAndEnabledViaPasskeySettings() throws Exception {
        app = JavalinApp.create(new AccessControl("/login"), new PasskeyService(), null, null, ApiCors.parse("none"))
                .start(0);
        port = app.port();
        String sessionCookie = seedOwnerSession();

        // Off by default -> all MCP and OAuth endpoints return 404
        assertEquals(404, postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}", null, null).statusCode());
        assertEquals(404, client.send(HttpRequest.newBuilder(uri("/mcp")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(404, client.send(HttpRequest.newBuilder(uri("/mcp")).DELETE().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(404, client.send(HttpRequest.newBuilder(uri("/.well-known/oauth-protected-resource")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(404, client.send(HttpRequest.newBuilder(uri("/.well-known/oauth-authorization-server")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(404, client.send(HttpRequest.newBuilder(uri("/oauth/register")).POST(HttpRequest.BodyPublishers.ofString("{}")).build(), HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(404, client.send(HttpRequest.newBuilder(uri("/oauth/authorize")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(404, client.send(HttpRequest.newBuilder(uri("/oauth/token")).POST(HttpRequest.BodyPublishers.ofString("")).build(), HttpResponse.BodyHandlers.ofString()).statusCode());

        // Account -> API page shows MCP toggle unchecked initially
        HttpResponse<String> apiTabBefore = client.send(
                HttpRequest.newBuilder(uri("/login?tab=api")).header("Cookie", sessionCookie).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, apiTabBefore.statusCode());
        assertTrue(apiTabBefore.body().contains("api-mcp-enabled-toggle"));
        assertTrue(apiTabBefore.body().contains("/api/v1/docs"));
        assertTrue(apiTabBefore.body().contains("/llms.txt"));

        // Enable MCP via Passkey session cookie without flipping publicRead
        HttpResponse<String> enableResp = client.send(
                HttpRequest.newBuilder(uri("/auth/api/settings"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/json")
                        .PUT(HttpRequest.BodyPublishers.ofString("{\"mcpEnabled\":true}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, enableResp.statusCode());
        JsonNode settingsJson = JSON.readTree(enableResp.body());
        assertFalse(settingsJson.path("publicRead").asBoolean());
        assertTrue(settingsJson.path("mcpEnabled").asBoolean());

        // Now /mcp returns 401 with OAuth resource_metadata discovery header when unauthenticated
        HttpResponse<String> unauthMcp = postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}", null, null);
        assertEquals(401, unauthMcp.statusCode());
        String wwwAuth = unauthMcp.headers().firstValue("WWW-Authenticate").orElse("");
        assertTrue(wwwAuth.contains("resource_metadata=\"http://localhost:" + port + "/.well-known/oauth-protected-resource\""));

        // GET and DELETE on /mcp return 405 Method Not Allowed when enabled
        HttpResponse<String> getMcp = client.send(
                HttpRequest.newBuilder(uri("/mcp")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(405, getMcp.statusCode());
        assertEquals("POST, OPTIONS", getMcp.headers().firstValue("Allow").orElse(""));

        HttpResponse<String> delMcp = client.send(
                HttpRequest.newBuilder(uri("/mcp")).DELETE().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(405, delMcp.statusCode());

        // Account -> API tab now reflects MCP enabled
        HttpResponse<String> apiTabAfter = client.send(
                HttpRequest.newBuilder(uri("/login?tab=api")).header("Cookie", sessionCookie).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, apiTabAfter.statusCode());
        assertTrue(apiTabAfter.body().contains("Enabled at /mcp"));
    }

    @Test
    void fullPasskeyOAuthFlowAndMcpToolsAndResources() throws Exception {
        app = JavalinApp.create(
                new AccessControl("/login", false, false, false, true),
                new PasskeyService(),
                null,
                null,
                ApiCors.parse("https://inspector.example.com")
        ).start(0);
        port = app.port();

        // OAuth authorize rejects before any owner passkey account exists
        HttpResponse<String> noOwnerAuth = client.send(
                HttpRequest.newBuilder(uri("/oauth/authorize")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(403, noOwnerAuth.statusCode());

        String sessionCookie = seedOwnerSession();

        // 1. OAuth discovery metadata (RFC 9728 & RFC 8414)
        HttpResponse<String> prm = client.send(
                HttpRequest.newBuilder(uri("/.well-known/oauth-protected-resource")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, prm.statusCode());
        JsonNode prmJson = JSON.readTree(prm.body());
        assertEquals("http://localhost:" + port + "/mcp", prmJson.path("resource").asText());

        HttpResponse<String> prmMcp = client.send(
                HttpRequest.newBuilder(uri("/.well-known/oauth-protected-resource/mcp")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, prmMcp.statusCode());

        HttpResponse<String> asm = client.send(
                HttpRequest.newBuilder(uri("/.well-known/oauth-authorization-server")).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, asm.statusCode());
        JsonNode asmJson = JSON.readTree(asm.body());
        assertEquals("http://localhost:" + port + "/oauth/authorize", asmJson.path("authorization_endpoint").asText());
        assertEquals("http://localhost:" + port + "/oauth/token", asmJson.path("token_endpoint").asText());
        assertEquals("http://localhost:" + port + "/oauth/register", asmJson.path("registration_endpoint").asText());

        // 2. Dynamic Client Registration validation & success
        assertEquals(400, client.send(
                HttpRequest.newBuilder(uri("/oauth/register"))
                        .POST(HttpRequest.BodyPublishers.ofString("{\"client_name\":\"Bad\",\"redirect_uris\":[\"javascript:alert(1)\"]}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        ).statusCode());
        assertEquals(400, client.send(
                HttpRequest.newBuilder(uri("/oauth/register"))
                        .POST(HttpRequest.BodyPublishers.ofString("{\"client_name\":\"Bad\",\"redirect_uris\":[\"http://evil.example.com/cb\"]}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        ).statusCode());
        assertEquals(400, client.send(
                HttpRequest.newBuilder(uri("/oauth/register"))
                        .POST(HttpRequest.BodyPublishers.ofString("{\"client_name\":\"Bad\",\"redirect_uris\":[]}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        ).statusCode());
        assertEquals(400, client.send(
                HttpRequest.newBuilder(uri("/oauth/register"))
                        .POST(HttpRequest.BodyPublishers.ofString("not-json"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        ).statusCode());

        String callbackUri = "http://127.0.0.1:43210/callback";
        HttpResponse<String> regResp = client.send(
                HttpRequest.newBuilder(uri("/oauth/register"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("""
                                {
                                  "client_name": "Claude Desktop",
                                  "redirect_uris": ["http://127.0.0.1:43210/callback", "https://claude.ai/api/mcp/auth_callback", "cursor://mcp/callback"]
                                }
                                """))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(201, regResp.statusCode(), regResp.body());
        String clientId = JSON.readTree(regResp.body()).path("client_id").asText();
        assertTrue(clientId.startsWith("mcp_"));

        // 3. Authorization page: invalid params rejected
        String challenge = McpOAuthHandler.computeS256Challenge(PKCE_VERIFIER);
        String validQuery = "response_type=code&client_id=" + enc(clientId)
                + "&redirect_uri=" + enc(callbackUri)
                + "&code_challenge=" + enc(challenge)
                + "&code_challenge_method=S256&state=xyz-state";
        assertEquals(400, client.send(HttpRequest.newBuilder(uri("/oauth/authorize?response_type=token")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(400, client.send(HttpRequest.newBuilder(uri("/oauth/authorize?response_type=code&client_id=unknown")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(400, client.send(HttpRequest.newBuilder(uri("/oauth/authorize?response_type=code&client_id=" + enc(clientId) + "&redirect_uri=http://localhost/other")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(400, client.send(HttpRequest.newBuilder(uri("/oauth/authorize?response_type=code&client_id=" + enc(clientId) + "&redirect_uri=" + enc(callbackUri) + "&code_challenge_method=plain&code_challenge=" + enc(challenge))).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
        assertEquals(400, client.send(HttpRequest.newBuilder(uri("/oauth/authorize?response_type=code&client_id=" + enc(clientId) + "&redirect_uri=" + enc(callbackUri) + "&code_challenge_method=S256&code_challenge=short")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());

        // Unauthenticated browser sees Passkey sign-in button wired to return to /oauth/authorize
        HttpResponse<String> unauthAuthPage = client.send(
                HttpRequest.newBuilder(uri("/oauth/authorize?" + validQuery)).GET().build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, unauthAuthPage.statusCode());
        assertTrue(unauthAuthPage.body().contains("Connect Claude Desktop"));
        assertTrue(unauthAuthPage.body().contains("Sign in with Passkey"));
        assertTrue(unauthAuthPage.body().contains("data-redirect-after-login=\"/oauth/authorize?"));

        // Signed-in owner sees Approve/Deny consent form -> test Deny first
        HttpResponse<String> signedInDenyPage = client.send(
                HttpRequest.newBuilder(uri("/oauth/authorize?" + validQuery))
                        .header("Cookie", sessionCookie)
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, signedInDenyPage.statusCode());
        assertTrue(signedInDenyPage.body().contains("value=\"approve\""));
        String denyReqId = extractRequestId(signedInDenyPage.body());
        HttpResponse<String> denyResp = client.send(
                HttpRequest.newBuilder(uri("/oauth/authorize"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("request_id=" + enc(denyReqId) + "&decision=deny"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(302, denyResp.statusCode());
        assertTrue(denyResp.headers().firstValue("Location").orElse("").contains("error=access_denied"));

        // Approve flow -> redirects to callback with code & state
        HttpResponse<String> signedInApprovePage = client.send(
                HttpRequest.newBuilder(uri("/oauth/authorize?" + validQuery))
                        .header("Cookie", sessionCookie)
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        String approveReqId = extractRequestId(signedInApprovePage.body());
        HttpResponse<String> approveResp = client.send(
                HttpRequest.newBuilder(uri("/oauth/authorize"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("request_id=" + enc(approveReqId) + "&decision=approve"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(302, approveResp.statusCode());
        URI redirectLocation = URI.create(approveResp.headers().firstValue("Location").orElse(""));
        Map<String, String> cbParams = parseQuery(redirectLocation.getRawQuery());
        assertEquals("xyz-state", cbParams.get("state"));
        String authCode = cbParams.get("code");
        assertNotNull(authCode);

        // Missing/invalid request_id on POST /oauth/authorize rejected
        assertEquals(400, client.send(
                HttpRequest.newBuilder(uri("/oauth/authorize"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("request_id=expired&decision=approve"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        ).statusCode());

        // 4. Token exchange validation errors
        assertEquals(400, client.send(
                HttpRequest.newBuilder(uri("/oauth/token"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("grant_type=client_credentials"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        ).statusCode());
        assertEquals(400, client.send(
                HttpRequest.newBuilder(uri("/oauth/token"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("grant_type=authorization_code&code=only"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        ).statusCode());

        // Successful token exchange (form-urlencoded)
        String tokenForm = "grant_type=authorization_code&code=" + enc(authCode)
                + "&client_id=" + enc(clientId)
                + "&redirect_uri=" + enc(callbackUri)
                + "&code_verifier=" + enc(PKCE_VERIFIER);
        HttpResponse<String> tokenResp = client.send(
                HttpRequest.newBuilder(uri("/oauth/token"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(tokenForm))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(200, tokenResp.statusCode(), tokenResp.body());
        assertEquals("no-store", tokenResp.headers().firstValue("Cache-Control").orElse(""));
        JsonNode tokenJson = JSON.readTree(tokenResp.body());
        String mcpBearer = tokenJson.path("access_token").asText();
        assertTrue(mcpBearer.startsWith("fk_"));
        assertEquals("Bearer", tokenJson.path("token_type").asText());

        // Replaying the consumed authorization code fails
        assertEquals(400, client.send(
                HttpRequest.newBuilder(uri("/oauth/token"))
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString(tokenForm))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        ).statusCode());

        // Issued token is listed in Personal API Tokens under "MCP: Claude Desktop"
        List<ApiToken> tokens = AuthRepository.findAllApiTokens();
        assertEquals(1, tokens.size());
        assertEquals("MCP: Claude Desktop", tokens.getFirst().getLabel());

        // 5. Origin protection on /mcp
        assertEquals(403, postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}", mcpBearer, "https://evil.example.com").statusCode());
        assertEquals(200, postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}", mcpBearer, "https://inspector.example.com").statusCode());
        assertEquals(200, postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}", mcpBearer, "http://localhost:" + port).statusCode());

        // 6. MCP JSON-RPC lifecycle: initialize, notifications/initialized, ping, tools/list
        HttpResponse<String> initResp = postMcp(port, """
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"test","version":"1.0"}}}
                """, mcpBearer, null);
        assertEquals(200, initResp.statusCode());
        assertEquals("2025-06-18", initResp.headers().firstValue("MCP-Protocol-Version").orElse(""));
        JsonNode initJson = JSON.readTree(initResp.body());
        assertEquals("forked", initJson.path("result").path("serverInfo").path("name").asText());

        HttpResponse<String> initFallback = postMcp(port, """
                {"jsonrpc":"2.0","id":"init-2","method":"initialize","params":{"protocolVersion":"1999-01-01"}}
                """, mcpBearer, null);
        assertEquals("2025-06-18", JSON.readTree(initFallback.body()).path("result").path("protocolVersion").asText());

        HttpResponse<String> notifResp = postMcp(port, """
                {"jsonrpc":"2.0","method":"notifications/initialized"}
                """, mcpBearer, null);
        assertEquals(202, notifResp.statusCode());

        HttpResponse<String> toolsListResp = postMcp(port, """
                {"jsonrpc":"2.0","id":2,"method":"tools/list"}
                """, mcpBearer, null);
        assertEquals(200, toolsListResp.statusCode());
        JsonNode tools = JSON.readTree(toolsListResp.body()).path("result").path("tools");
        assertEquals(6, tools.size());
        assertFalse(toolsListResp.body().contains("list_known_ingredients"), "Global ingredients must not be exposed in MCP");

        // 7. MCP CRUD & scaling tools
        HttpResponse<String> createResp = postMcp(port, """
                {
                  "jsonrpc":"2.0","id":3,"method":"tools/call",
                  "params":{
                    "name":"create_recipe",
                    "arguments":{
                      "name":"Berry Crisp",
                      "basePortions":4,
                      "portionType":"PORTION",
                      "ingredients":[
                        {"type":"section","title":"Filling"},
                        {"type":"item","name":"Blueberries","amount":400,"unit":"g"},
                        {"type":"item","name":"Cinnamon","unit":"TEXT","amountText":"a pinch"}
                      ],
                      "steps":[
                        {"type":"step","text":"Bake @Blueberries at 190C for 30 minutes."}
                      ]
                    }
                  }
                }
                """, mcpBearer, null);
        assertEquals(200, createResp.statusCode());
        JsonNode createResult = JSON.readTree(createResp.body()).path("result");
        assertFalse(createResult.path("isError").asBoolean());
        JsonNode createdRecipe = JSON.readTree(createResult.path("content").get(0).path("text").asText());
        assertEquals("berry-crisp", createdRecipe.path("slug").asText());
        assertEquals("Bake @Blueberries at 190°C for 30 minutes.", createdRecipe.path("steps").get(0).path("text").asText());

        // Validation error via create_recipe
        HttpResponse<String> badCreate = postMcp(port, """
                {"jsonrpc":"2.0","id":4,"method":"tools/call","params":{"name":"create_recipe","arguments":{"name":""}}}
                """, mcpBearer, null);
        assertTrue(JSON.readTree(badCreate.body()).path("result").path("isError").asBoolean());

        // list_recipes (search + letter + full)
        HttpResponse<String> listResp = postMcp(port, """
                {"jsonrpc":"2.0","id":5,"method":"tools/call","params":{"name":"list_recipes","arguments":{"q":"blueberries","letter":"B","full":true}}}
                """, mcpBearer, null);
        JsonNode listPayload = JSON.readTree(JSON.readTree(listResp.body()).path("result").path("content").get(0).path("text").asText());
        assertEquals(1, listPayload.path("total").asInt());
        assertEquals("Berry Crisp", listPayload.path("recipes").get(0).path("name").asText());

        // get_recipe with portions scaling
        HttpResponse<String> getResp = postMcp(port, """
                {"jsonrpc":"2.0","id":6,"method":"tools/call","params":{"name":"get_recipe","arguments":{"slug":"berry-crisp","portions":8}}}
                """, mcpBearer, null);
        JsonNode getPayload = JSON.readTree(JSON.readTree(getResp.body()).path("result").path("content").get(0).path("text").asText());
        assertEquals(8, getPayload.path("portions").asInt());
        assertEquals(800, getPayload.path("ingredients").get(1).path("scaledAmount").asInt());

        // get_recipe_ingredients with portions scaling + error branches
        HttpResponse<String> ingResp = postMcp(port, """
                {"jsonrpc":"2.0","id":7,"method":"tools/call","params":{"name":"get_recipe_ingredients","arguments":{"slug":"berry-crisp","portions":2}}}
                """, mcpBearer, null);
        JsonNode ingPayload = JSON.readTree(JSON.readTree(ingResp.body()).path("result").path("content").get(0).path("text").asText());
        assertEquals(200, ingPayload.path("ingredients").get(1).path("scaledAmount").asInt());

        assertTrue(JSON.readTree(postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":8,\"method\":\"tools/call\",\"params\":{\"name\":\"get_recipe\",\"arguments\":{\"slug\":\"berry-crisp\",\"portions\":999}}}", mcpBearer, null).body()).path("result").path("isError").asBoolean());
        assertTrue(JSON.readTree(postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":9,\"method\":\"tools/call\",\"params\":{\"name\":\"get_recipe\",\"arguments\":{\"slug\":\"missing\"}}}", mcpBearer, null).body()).path("result").path("isError").asBoolean());
        assertTrue(JSON.readTree(postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":10,\"method\":\"tools/call\",\"params\":{\"name\":\"get_recipe_ingredients\",\"arguments\":{\"slug\":\"missing\"}}}", mcpBearer, null).body()).path("result").path("isError").asBoolean());

        // 8. MCP Resources (guide, recipes index, recipe detail template, missing)
        HttpResponse<String> resList = postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":11,\"method\":\"resources/list\"}", mcpBearer, null);
        assertEquals(2, JSON.readTree(resList.body()).path("result").path("resources").size());

        HttpResponse<String> resTpl = postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":12,\"method\":\"resources/templates/list\"}", mcpBearer, null);
        assertEquals(1, JSON.readTree(resTpl.body()).path("result").path("resourceTemplates").size());

        HttpResponse<String> guideRes = postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":13,\"method\":\"resources/read\",\"params\":{\"uri\":\"forked://guide\"}}", mcpBearer, null);
        assertTrue(JSON.readTree(guideRes.body()).path("result").path("contents").get(0).path("text").asText().contains("Forked"));

        HttpResponse<String> indexRes = postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":14,\"method\":\"resources/read\",\"params\":{\"uri\":\"forked://recipes\"}}", mcpBearer, null);
        assertTrue(JSON.readTree(indexRes.body()).path("result").path("contents").get(0).path("text").asText().contains("berry-crisp"));

        HttpResponse<String> detailRes = postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":15,\"method\":\"resources/read\",\"params\":{\"uri\":\"forked://recipes/berry-crisp\"}}", mcpBearer, null);
        assertTrue(JSON.readTree(detailRes.body()).path("result").path("contents").get(0).path("text").asText().contains("Blueberries"));

        HttpResponse<String> missingRes = postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":16,\"method\":\"resources/read\",\"params\":{\"uri\":\"forked://recipes/nope\"}}", mcpBearer, null);
        assertEquals(-32002, JSON.readTree(missingRes.body()).path("error").path("code").asInt());

        HttpResponse<String> missingUriRes = postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":17,\"method\":\"resources/read\",\"params\":{}}", mcpBearer, null);
        assertEquals(-32602, JSON.readTree(missingUriRes.body()).path("error").path("code").asInt());

        // 9. update_recipe and delete_recipe
        HttpResponse<String> updateResp = postMcp(port, """
                {
                  "jsonrpc":"2.0","id":18,"method":"tools/call",
                  "params":{
                    "name":"update_recipe",
                    "arguments":{"slug":"berry-crisp","name":"Spiced Berry Crisp","basePortions":6}
                  }
                }
                """, mcpBearer, null);
        JsonNode updatedRecipe = JSON.readTree(JSON.readTree(updateResp.body()).path("result").path("content").get(0).path("text").asText());
        assertEquals("spiced-berry-crisp", updatedRecipe.path("slug").asText());

        assertTrue(JSON.readTree(postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":19,\"method\":\"tools/call\",\"params\":{\"name\":\"update_recipe\",\"arguments\":{\"slug\":\"missing\",\"name\":\"X\"}}}", mcpBearer, null).body()).path("result").path("isError").asBoolean());

        HttpResponse<String> deleteResp = postMcp(port, """
                {"jsonrpc":"2.0","id":20,"method":"tools/call","params":{"name":"delete_recipe","arguments":{"slug":"spiced-berry-crisp"}}}
                """, mcpBearer, null);
        assertFalse(JSON.readTree(deleteResp.body()).path("result").path("isError").asBoolean());
        assertTrue(JSON.readTree(postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":21,\"method\":\"tools/call\",\"params\":{\"name\":\"delete_recipe\",\"arguments\":{\"slug\":\"spiced-berry-crisp\"}}}", mcpBearer, null).body()).path("result").path("isError").asBoolean());

        // 10. JSON-RPC error codes
        assertEquals(-32700, JSON.readTree(postMcp(port, "", mcpBearer, null).body()).path("error").path("code").asInt());
        assertEquals(-32700, JSON.readTree(postMcp(port, "{broken", mcpBearer, null).body()).path("error").path("code").asInt());
        assertEquals(-32600, JSON.readTree(postMcp(port, "{\"jsonrpc\":\"1.0\",\"id\":1,\"method\":\"ping\"}", mcpBearer, null).body()).path("error").path("code").asInt());
        assertEquals(-32600, JSON.readTree(postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":1}", mcpBearer, null).body()).path("error").path("code").asInt());
        assertEquals(-32601, JSON.readTree(postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"unknown/method\"}", mcpBearer, null).body()).path("error").path("code").asInt());
        assertEquals(-32602, JSON.readTree(postMcp(port, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"nope\"}}", mcpBearer, null).body()).path("error").path("code").asInt());
    }

    @Test
    void mcpPublicReadSplitPortAndDemoLimitModes() throws Exception {
        // Public read in Passkey mode: read tools work unauthenticated, write tools trigger 401 OAuth challenge
        app = JavalinApp.create(new AccessControl("/login", false, false, false, true), new PasskeyService()).start(0);
        port = app.port();
        seedOwnerSession();
        AuthRepository.setApiPublicReadEnabled(true);

        HttpResponse<String> pubList = postMcp(port, """
                {"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"list_recipes","arguments":{}}}
                """, null, null);
        assertEquals(200, pubList.statusCode());

        HttpResponse<String> pubWrite = postMcp(port, """
                {"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"create_recipe","arguments":{"name":"Unauthorized"}}}
                """, null, null);
        assertEquals(401, pubWrite.statusCode());
        assertTrue(pubWrite.headers().firstValue("WWW-Authenticate").orElse("").contains("resource_metadata="));
        app.stop();

        // Split-port mode with MCP_ENABLED=true & API_PUBLIC_READ=true
        app = JavalinApp.create(
                new AccessControl("/login", false, true, true, true),
                new PasskeyService(),
                0,
                0
        ).start();
        int publicPort = app.port();
        int editorPort = JavalinApp.getEditorLocalPort(app);

        // OAuth endpoints disabled in split-port mode
        assertEquals(404, client.send(HttpRequest.newBuilder(uri(publicPort, "/.well-known/oauth-protected-resource")).GET().build(), HttpResponse.BodyHandlers.ofString()).statusCode());
        // Public port allows read tool, forbids write tool
        assertEquals(200, postMcp(publicPort, "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"list_recipes\",\"arguments\":{}}}", null, null).statusCode());
        assertEquals(403, postMcp(publicPort, "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\",\"params\":{\"name\":\"create_recipe\",\"arguments\":{\"name\":\"Blocked\"}}}", null, null).statusCode());
        // Editor port allows write tool
        assertEquals(200, postMcp(editorPort, "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"tools/call\",\"params\":{\"name\":\"create_recipe\",\"arguments\":{\"name\":\"Editor Recipe\"}}}", null, null).statusCode());
        app.stop();

        // Split-port mode with API_PUBLIC_READ=false -> public port forbids MCP reads
        app = JavalinApp.create(
                new AccessControl("/login", false, true, false, true),
                new PasskeyService(),
                0,
                0
        ).start();
        assertEquals(403, postMcp(app.port(), "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"ping\"}", null, null).statusCode());
        app.stop();

        // Demo mode with MCP_ENABLED=true enforces 50-recipe limit
        app = JavalinApp.create(new AccessControl("/login", true, false, false, true), new PasskeyService()).start(0);
        port = app.port();
        for (int i = 0; i < DemoMode.MAX_RECIPES; i++) {
            RecipeRepository.create(Recipe.newRecipe("Demo Dish " + i));
        }
        HttpResponse<String> capResp = postMcp(port, """
                {"jsonrpc":"2.0","id":1,"method":"tools/call","params":{"name":"create_recipe","arguments":{"name":"Overflow"}}}
                """, null, null);
        assertEquals(200, capResp.statusCode());
        JsonNode capResult = JSON.readTree(capResp.body()).path("result");
        assertTrue(capResult.path("isError").asBoolean());
        assertTrue(capResult.path("content").get(0).path("text").asText().contains("DEMO_LIMIT_REACHED"));
    }

    @Test
    void oauthTokenJsonBodyAndPkceFailurePaths() throws Exception {
        app = JavalinApp.create(new AccessControl("/login", false, false, false, true), new PasskeyService()).start(0);
        port = app.port();
        String sessionCookie = seedOwnerSession();

        HttpResponse<String> regResp = client.send(
                HttpRequest.newBuilder(uri("/oauth/register"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString("{\"redirect_uris\":[\"http://localhost:9999/cb\"]}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        String clientId = JSON.readTree(regResp.body()).path("client_id").asText();
        String challenge = McpOAuthHandler.computeS256Challenge(PKCE_VERIFIER);

        // Approve once and send wrong PKCE verifier via JSON body -> 400 invalid_grant
        String code1 = approveAndGetCode(sessionCookie, clientId, "http://localhost:9999/cb", challenge);
        HttpResponse<String> wrongPkce = client.send(
                HttpRequest.newBuilder(uri("/oauth/token"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of(
                                "grant_type", "authorization_code",
                                "code", code1,
                                "client_id", clientId,
                                "redirect_uri", "http://localhost:9999/cb",
                                "code_verifier", "wrong-verifier-value-that-is-at-least-43-characters-long"
                        ))))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(400, wrongPkce.statusCode());
        assertEquals("invalid_grant", JSON.readTree(wrongPkce.body()).path("error").asText());

        // Approve again and send mismatched client_id -> 400 invalid_grant
        String code2 = approveAndGetCode(sessionCookie, clientId, "http://localhost:9999/cb", challenge);
        HttpResponse<String> wrongClient = client.send(
                HttpRequest.newBuilder(uri("/oauth/token"))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(Map.of(
                                "grant_type", "authorization_code",
                                "code", code2,
                                "client_id", "mcp_other",
                                "redirect_uri", "http://localhost:9999/cb",
                                "code_verifier", PKCE_VERIFIER
                        ))))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertEquals(400, wrongClient.statusCode());
        assertEquals("invalid_grant", JSON.readTree(wrongClient.body()).path("error").asText());
    }

    @Test
    void ingredientHintsAndBackgroundSimilarNameMerging() throws Exception {
        // Unit assertions for IngredientMatcher normalization and matching
        assertEquals("all purpose flour", IngredientMatcher.canonicalKey("All-Purpose Flour"));
        assertEquals("creme fraiche", IngredientMatcher.canonicalKey("Crème fraîche"));
        assertEquals("tomato", IngredientMatcher.canonicalKey("Tomatoes"));
        assertEquals("blueberry", IngredientMatcher.canonicalKey("Blueberries"));
        assertEquals("peach", IngredientMatcher.canonicalKey("Peaches"));
        assertEquals("hummus", IngredientMatcher.canonicalKey("Hummus"));
        assertEquals("", IngredientMatcher.canonicalKey("   "));
        assertTrue(IngredientMatcher.matchesSearch("All-Purpose Flour", "all purpose"));
        assertTrue(IngredientMatcher.matchesSearch("Tomatoes", "tomato"));
        assertFalse(IngredientMatcher.matchesSearch("Salt", ""));
        assertFalse(IngredientMatcher.matchesSearch("", "salt"));
        assertTrue(IngredientMatcher.findHints(List.of(), List.of()).isEmpty());
        assertTrue(IngredientMatcher.findHints(
                List.of(IngredientItem.section("Base"), IngredientItem.ingredient("X", java.math.BigDecimal.ONE, Unit.GRAMS)),
                List.of(new Ingredient("All-Purpose Flour", Unit.GRAMS))
        ).isEmpty());

        app = JavalinApp.create(new AccessControl("/login", false, false, false, true), new PasskeyService()).start(0);
        port = app.port();
        OwnerAccount owner = AuthRepository.createOwnerWithCredential(
                "chef", "Chef", "uh-2", "Laptop", "cred-2", "acd-2", 0
        );
        String token = AuthRepository.createApiToken(owner.getId(), "Hints Test").rawToken();

        // Seed first recipe establishing canonical spellings
        HttpResponse<String> first = postMcp(port, """
                {
                  "jsonrpc":"2.0","id":1,"method":"tools/call",
                  "params":{
                    "name":"create_recipe",
                    "arguments":{
                      "name":"Classic Crepes",
                      "ingredients":[
                        {"type":"item","name":"All-Purpose Flour","amount":200,"unit":"g"},
                        {"type":"item","name":"Ripe Bananas","amount":2,"unit":"pcs"},
                        {"type":"item","name":"Mozzarella","amount":100,"unit":"g"},
                        {"type":"item","name":"Eggs","amount":3,"unit":"pcs"}
                      ]
                    }
                  }
                }
                """, token, null);
        JsonNode firstPayload = JSON.readTree(JSON.readTree(first.body()).path("result").path("content").get(0).path("text").asText());
        assertFalse(firstPayload.has("ingredientHints"), "First recipe should have no hints");
        assertEquals(4, RecipeRepository.findAllGlobalIngredients().size());

        // Second recipe uses near-duplicates: punctuation/plural, token subset, and typo
        HttpResponse<String> second = postMcp(port, """
                {
                  "jsonrpc":"2.0","id":2,"method":"tools/call",
                  "params":{
                    "name":"create_recipe",
                    "arguments":{
                      "name":"Banana Bake",
                      "ingredients":[
                        {"type":"item","name":"All purpose flour","amount":150,"unit":"g"},
                        {"type":"item","name":"Banana","amount":1,"unit":"pcs"},
                        {"type":"item","name":"Mozarella","amount":50,"unit":"g"},
                        {"type":"item","name":"Egg","amount":2,"unit":"pcs"},
                        {"type":"item","name":"Eggs","amount":1,"unit":"pcs"}
                      ]
                    }
                  }
                }
                """, token, null);
        JsonNode secondPayload = JSON.readTree(JSON.readTree(second.body()).path("result").path("content").get(0).path("text").asText());
        JsonNode hints = secondPayload.path("ingredientHints");
        assertTrue(hints.isArray());
        assertEquals(4, hints.size(), secondPayload.toPrettyString());
        assertEquals("All purpose flour", hints.get(0).path("submitted").asText());
        assertEquals("All-Purpose Flour", hints.get(0).path("matches").get(0).asText());
        assertEquals("Banana", hints.get(1).path("submitted").asText());
        assertEquals("Ripe Bananas", hints.get(1).path("matches").get(0).asText());
        assertEquals("Mozarella", hints.get(2).path("submitted").asText());
        assertEquals("Mozzarella", hints.get(2).path("matches").get(0).asText());
        assertEquals("Egg", hints.get(3).path("submitted").asText());
        assertEquals("Eggs", hints.get(3).path("matches").get(0).asText());

        // Background merging: 'All purpose flour' merged into 'All-Purpose Flour' and 'Egg' merged into 'Eggs'
        List<String> globalNames = RecipeRepository.findAllGlobalIngredients().stream()
                .map(Ingredient::getName)
                .toList();
        assertTrue(globalNames.contains("All-Purpose Flour"));
        assertFalse(globalNames.contains("All purpose flour"));
        assertTrue(globalNames.contains("Eggs"));
        assertFalse(globalNames.contains("Egg"));

        // Normalized search finds 'All-Purpose Flour' via 'all purpose' and 'Eggs' via 'egg'
        assertEquals(2, RecipeRepository.findAll("all purpose").size());
        assertEquals(2, RecipeRepository.findAll("egg").size());

        // update_recipe also returns ingredientHints when applicable
        HttpResponse<String> updated = postMcp(port, """
                {
                  "jsonrpc":"2.0","id":3,"method":"tools/call",
                  "params":{
                    "name":"update_recipe",
                    "arguments":{
                      "slug":"banana-bake",
                      "name":"Banana Bake",
                      "ingredients":[
                        {"type":"item","name":"All purpose flour","amount":160,"unit":"g"}
                      ]
                    }
                  }
                }
                """, token, null);
        JsonNode updatedPayload = JSON.readTree(JSON.readTree(updated.body()).path("result").path("content").get(0).path("text").asText());
        assertEquals("All-Purpose Flour", updatedPayload.path("ingredientHints").get(0).path("matches").get(0).asText());
    }

    private String approveAndGetCode(String sessionCookie, String clientId, String redirectUri, String challenge) throws Exception {
        String query = "response_type=code&client_id=" + enc(clientId)
                + "&redirect_uri=" + enc(redirectUri)
                + "&code_challenge=" + enc(challenge)
                + "&code_challenge_method=S256";
        HttpResponse<String> page = client.send(
                HttpRequest.newBuilder(uri("/oauth/authorize?" + query))
                        .header("Cookie", sessionCookie)
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        String reqId = extractRequestId(page.body());
        HttpResponse<String> approve = client.send(
                HttpRequest.newBuilder(uri("/oauth/authorize"))
                        .header("Cookie", sessionCookie)
                        .header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("request_id=" + enc(reqId) + "&decision=approve"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        URI loc = URI.create(approve.headers().firstValue("Location").orElse(""));
        return parseQuery(loc.getRawQuery()).get("code");
    }

    private static String extractRequestId(String html) {
        String marker = "name=\"request_id\" value=\"";
        int start = html.indexOf(marker);
        assertTrue(start >= 0, "Expected hidden request_id input in HTML");
        int valueStart = start + marker.length();
        int valueEnd = html.indexOf('"', valueStart);
        return html.substring(valueStart, valueEnd);
    }

    private static Map<String, String> parseQuery(String rawQuery) {
        Map<String, String> map = new HashMap<>();
        if (rawQuery == null || rawQuery.isBlank()) {
            return map;
        }
        for (String pair : rawQuery.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                map.put(
                        URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8),
                        URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8)
                );
            }
        }
        return map;
    }

    private static String enc(String raw) {
        return URLEncoder.encode(raw, StandardCharsets.UTF_8);
    }
}
