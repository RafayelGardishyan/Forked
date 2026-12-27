/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import forked.security.AccessControl;
import forked.security.ApiCors;
import forked.security.PasskeyService;
import io.javalin.http.Context;
import io.javalin.http.ForbiddenResponse;
import io.javalin.http.HttpStatus;
import io.javalin.http.NotFoundResponse;
import io.javalin.http.UnauthorizedResponse;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Optional built-in stateless Streamable HTTP MCP server mounted at {@code /mcp}.
 *
 * <p>Disabled by default (returns {@code 404}). When enabled via Account &rarr; API (Passkey mode)
 * or {@code MCP_ENABLED=true}, accepts JSON-RPC 2.0 requests over {@code POST /mcp} authenticated
 * with either a personal {@code fk_...} Bearer token (including tokens obtained via the Passkey
 * OAuth 2.1 flow), an active Passkey session cookie, {@code EDITOR_PORT}, or {@code DEMO_MODE=true}.
 */
public final class McpHandler {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final String DEFAULT_PROTOCOL_VERSION = "2025-06-18";
    private static final Set<String> SUPPORTED_PROTOCOL_VERSIONS = Set.of(
            "2025-11-25",
            "2025-06-18",
            "2025-03-26",
            "2024-11-05"
    );
    private static final String SERVER_INSTRUCTIONS =
            "Forked is a personal recipe book. Read forked://guide (or /llms.txt) for authoring conventions: "
                    + "use @Ingredient Name in steps for live scaled tooltips, reuse the exact parent name with 'variant' "
                    + "for recipe variants, fetch before update_recipe (full replacement), and confirm before delete_recipe.";

    private final AccessControl accessControl;
    private final ApiCors apiCors;

    public McpHandler(AccessControl accessControl, ApiCors apiCors) {
        this.accessControl = accessControl;
        this.apiCors = apiCors;
    }

    /**
     * {@code POST /mcp} &mdash; Handles MCP Streamable HTTP JSON-RPC 2.0 requests and notifications.
     */
    public void handlePost(Context ctx) {
        requireMcpEnabled();
        enforceOrigin(ctx);
        requireMcpReadAuth(ctx);

        JsonNode message = parseJsonRpc(ctx);
        if (message == null) {
            return;
        }
        if (!message.isObject() || !"2.0".equals(message.path("jsonrpc").asText())) {
            writeJsonRpcError(ctx, null, -32600, "Invalid Request: expected JSON-RPC 2.0 object.");
            return;
        }

        String method = message.path("method").asText("");
        if (method.isBlank()) {
            writeJsonRpcError(ctx, idValue(message), -32600, "Invalid Request: missing method.");
            return;
        }

        boolean isNotification = !message.has("id") || message.get("id").isNull();
        if (isNotification) {
            ctx.status(HttpStatus.ACCEPTED);
            return;
        }

        Object id = idValue(message);
        JsonNode params = message.path("params");

        switch (method) {
            case "initialize" -> handleInitialize(ctx, id, params);
            case "ping" -> writeJsonRpcResult(ctx, id, Map.of());
            case "tools/list" -> writeJsonRpcResult(ctx, id, Map.of("tools", McpTools.toolDefinitions()));
            case "tools/call" -> handleToolCall(ctx, id, params);
            case "resources/list" -> writeJsonRpcResult(ctx, id, Map.of("resources", McpTools.resourceDefinitions()));
            case "resources/templates/list" -> writeJsonRpcResult(ctx, id, Map.of("resourceTemplates", McpTools.resourceTemplates()));
            case "resources/read" -> handleResourceRead(ctx, id, params);
            default -> writeJsonRpcError(ctx, id, -32601, "Method not found: " + method);
        }
    }

    /**
     * {@code GET /mcp} and {@code DELETE /mcp} &mdash; Stateless server returns {@code 405 Method Not Allowed}
     * (per MCP Streamable HTTP spec when server-initiated SSE streams and stateful sessions are not used).
     */
    public void handleMethodNotAllowed(Context ctx) {
        requireMcpEnabled();
        enforceOrigin(ctx);
        ctx.header("Allow", "POST, OPTIONS");
        ctx.status(HttpStatus.METHOD_NOT_ALLOWED).json(Map.of(
                "error", "This MCP endpoint is stateless and accepts POST JSON-RPC requests only.",
                "code", "METHOD_NOT_ALLOWED"
        ));
    }

    private void handleInitialize(Context ctx, Object id, JsonNode params) {
        String requested = params.path("protocolVersion").asText("");
        String negotiated = SUPPORTED_PROTOCOL_VERSIONS.contains(requested)
                ? requested
                : DEFAULT_PROTOCOL_VERSION;
        ctx.header("MCP-Protocol-Version", negotiated);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("protocolVersion", negotiated);
        result.put("capabilities", Map.of(
                "tools", Map.of("listChanged", false),
                "resources", Map.of("subscribe", false, "listChanged", false)
        ));
        result.put("serverInfo", Map.of(
                "name", "forked",
                "version", "1.0.0"
        ));
        result.put("instructions", SERVER_INSTRUCTIONS);
        writeJsonRpcResult(ctx, id, result);
    }

    private void handleToolCall(Context ctx, Object id, JsonNode params) {
        String toolName = params.path("name").asText("");
        if (toolName.isBlank() || !McpTools.hasTool(toolName)) {
            writeJsonRpcError(ctx, id, -32602, "Unknown tool: " + toolName);
            return;
        }
        if (McpTools.isWriteTool(toolName)) {
            requireMcpWriteAuth(ctx);
        }
        JsonNode arguments = params.path("arguments");
        Map<String, Object> toolResult = McpTools.callTool(toolName, arguments, accessControl, ctx);
        writeJsonRpcResult(ctx, id, toolResult);
    }

    private void handleResourceRead(Context ctx, Object id, JsonNode params) {
        String uri = params.path("uri").asText("");
        if (uri.isBlank()) {
            writeJsonRpcError(ctx, id, -32602, "Missing required parameter 'uri'.");
            return;
        }
        Optional<Map<String, Object>> resource = McpTools.readResource(uri);
        if (resource.isEmpty()) {
            writeJsonRpcError(ctx, id, -32002, "Resource not found: " + uri);
            return;
        }
        writeJsonRpcResult(ctx, id, resource.get());
    }

    private void requireMcpEnabled() {
        if (!accessControl.isMcpEnabled()) {
            throw new NotFoundResponse("Not found");
        }
    }

    private void enforceOrigin(Context ctx) {
        if (!apiCors.isAllowedMcpOrigin(ctx)) {
            throw new ForbiddenResponse("Cross-origin MCP request blocked by Origin policy.");
        }
    }

    private void requireMcpReadAuth(Context ctx) {
        if (accessControl.canAccessApiRead(ctx)) {
            return;
        }
        throwMcpAuthError(ctx, "MCP read access is disabled on the public port.");
    }

    private void requireMcpWriteAuth(Context ctx) {
        if (accessControl.canAccessApiWrite(ctx)) {
            return;
        }
        throwMcpAuthError(ctx, "Read-only mode: editing is only enabled on the editor port.");
    }

    private void throwMcpAuthError(Context ctx, String splitPortMessage) {
        if (accessControl.isSplitPortMode()) {
            throw new ForbiddenResponse(splitPortMessage);
        }
        String metadataUrl = PasskeyService.resolveOrigin(ctx) + "/.well-known/oauth-protected-resource";
        ctx.header("WWW-Authenticate", "Bearer resource_metadata=\"" + metadataUrl + "\"");
        throw new UnauthorizedResponse("MCP authentication required. Sign in via OAuth or provide a Bearer token.");
    }

    private JsonNode parseJsonRpc(Context ctx) {
        String body = ctx.body();
        if (body == null || body.isBlank()) {
            writeJsonRpcError(ctx, null, -32700, "Parse error: empty request body.");
            return null;
        }
        try {
            return JSON.readTree(body);
        } catch (Exception e) {
            writeJsonRpcError(ctx, null, -32700, "Parse error: invalid JSON.");
            return null;
        }
    }

    private static Object idValue(JsonNode message) {
        JsonNode idNode = message.get("id");
        if (idNode == null || idNode.isNull()) {
            return null;
        }
        if (idNode.isIntegralNumber()) {
            return idNode.asLong();
        }
        return idNode.asText();
    }

    private static void writeJsonRpcResult(Context ctx, Object id, Object result) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("jsonrpc", "2.0");
        envelope.put("id", id);
        envelope.put("result", result);
        ctx.contentType("application/json; charset=utf-8");
        ctx.json(envelope);
    }

    private static void writeJsonRpcError(Context ctx, Object id, int code, String message) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("jsonrpc", "2.0");
        envelope.put("id", id);
        envelope.put("error", Map.of("code", code, "message", message));
        ctx.contentType("application/json; charset=utf-8");
        ctx.json(envelope);
    }
}
