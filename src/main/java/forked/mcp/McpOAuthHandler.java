/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import forked.AuthRepository;
import forked.models.OwnerAccount;
import forked.security.AccessControl;
import forked.security.PasskeyService;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;
import io.javalin.http.ForbiddenResponse;
import io.javalin.http.HttpStatus;
import io.javalin.http.NotFoundResponse;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * OAuth 2.1 Authorization Code + PKCE (S256) with Dynamic Client Registration (RFC 7591),
 * Protected Resource Metadata (RFC 9728), and Authorization Server Metadata (RFC 8414)
 * for authenticating remote MCP clients via the owner's WebAuthn Passkey.
 *
 * <p>All endpoints are inactive ({@code 404}) unless the optional MCP server is enabled
 * and Forked is running in Passkey mode. Issued access tokens are standard personal
 * {@code fk_...} API tokens stored as SHA-256 hashes in {@code api_tokens}, visible and
 * revocable under Account &rarr; API.
 */
public final class McpOAuthHandler {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Duration CLIENT_TTL = Duration.ofHours(24);
    private static final Duration AUTH_REQUEST_TTL = Duration.ofMinutes(10);
    private static final Duration AUTH_CODE_TTL = Duration.ofMinutes(5);
    private static final int MAX_ENTRIES = 512;
    private static final Pattern PKCE_PATTERN = Pattern.compile("^[A-Za-z0-9._~-]{43,128}$");
    private static final Set<String> BLOCKED_SCHEMES = Set.of("javascript", "data", "vbscript", "file", "blob");

    private final AccessControl accessControl;
    private final Map<String, RegisteredClient> clients = new ConcurrentHashMap<>();
    private final Map<String, PendingAuthorization> pendingAuthorizations = new ConcurrentHashMap<>();
    private final Map<String, PendingAuthCode> pendingCodes = new ConcurrentHashMap<>();

    public record AuthorizePageModel(
            String requestId,
            String clientName,
            String redirectUri,
            boolean signedIn,
            String ownerDisplayName,
            String returnToUrl
    ) {}

    private record RegisteredClient(
            String clientId,
            String clientName,
            List<String> redirectUris,
            Instant expiresAt
    ) {}

    private record PendingAuthorization(
            String clientId,
            String clientName,
            String redirectUri,
            String codeChallenge,
            String state,
            Instant expiresAt
    ) {}

    private record PendingAuthCode(
            int ownerAccountId,
            String clientId,
            String clientName,
            String redirectUri,
            String codeChallenge,
            Instant expiresAt
    ) {}

    public McpOAuthHandler(AccessControl accessControl) {
        this.accessControl = accessControl;
    }

    /**
     * {@code GET /.well-known/oauth-protected-resource} (and {@code /mcp} suffix) &mdash; RFC 9728 metadata.
     */
    public void protectedResourceMetadata(Context ctx) {
        requireMcpOAuthEnabled();
        String origin = PasskeyService.resolveOrigin(ctx);
        ctx.json(Map.of(
                "resource", origin + "/mcp",
                "authorization_servers", List.of(origin),
                "bearer_methods_supported", List.of("header"),
                "scopes_supported", List.of("recipes")
        ));
    }

    /**
     * {@code GET /.well-known/oauth-authorization-server} &mdash; RFC 8414 metadata.
     */
    public void authorizationServerMetadata(Context ctx) {
        requireMcpOAuthEnabled();
        String origin = PasskeyService.resolveOrigin(ctx);
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("issuer", origin);
        meta.put("authorization_endpoint", origin + "/oauth/authorize");
        meta.put("token_endpoint", origin + "/oauth/token");
        meta.put("registration_endpoint", origin + "/oauth/register");
        meta.put("response_types_supported", List.of("code"));
        meta.put("grant_types_supported", List.of("authorization_code"));
        meta.put("token_endpoint_auth_methods_supported", List.of("none"));
        meta.put("code_challenge_methods_supported", List.of("S256"));
        meta.put("scopes_supported", List.of("recipes"));
        ctx.json(meta);
    }

    /**
     * {@code POST /oauth/register} &mdash; RFC 7591 Dynamic Client Registration for public PKCE MCP clients.
     */
    public void registerClient(Context ctx) {
        requireMcpOAuthEnabled();
        purgeExpired();
        if (clients.size() >= MAX_ENTRIES) {
            throw new BadRequestResponse("Too many registered OAuth clients. Try again later.");
        }
        JsonNode body = parseJsonObject(ctx.body());
        String clientName = cleanClientName(body.path("client_name").asText(""));
        JsonNode urisNode = body.get("redirect_uris");
        if (urisNode == null || !urisNode.isArray() || urisNode.isEmpty()) {
            throw new BadRequestResponse("redirect_uris must be a non-empty array.");
        }
        List<String> redirectUris = new ArrayList<>();
        for (JsonNode item : urisNode) {
            if (!item.isTextual() || !isValidRedirectUri(item.asText())) {
                throw new BadRequestResponse("Invalid redirect_uri: " + item.asText());
            }
            redirectUris.add(item.asText().trim());
        }

        String clientId = "mcp_" + randomBase64Url(18);
        RegisteredClient registered = new RegisteredClient(
                clientId,
                clientName,
                List.copyOf(redirectUris),
                Instant.now().plus(CLIENT_TTL)
        );
        clients.put(clientId, registered);

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("client_id", registered.clientId());
        response.put("client_name", registered.clientName());
        response.put("redirect_uris", registered.redirectUris());
        response.put("grant_types", List.of("authorization_code"));
        response.put("response_types", List.of("code"));
        response.put("token_endpoint_auth_method", "none");
        ctx.status(HttpStatus.CREATED).json(response);
    }

    /**
     * {@code GET /oauth/authorize} &mdash; Renders the Passkey sign-in and MCP consent page.
     */
    public void authorizePage(Context ctx) {
        requireMcpOAuthEnabled();
        if (!AuthRepository.hasAnyAccount()) {
            throw new ForbiddenResponse("No owner passkey has been configured yet.");
        }
        purgeExpired();
        if (pendingAuthorizations.size() >= MAX_ENTRIES) {
            throw new BadRequestResponse("Too many pending authorization requests. Try again shortly.");
        }

        String responseType = ctx.queryParam("response_type");
        if (!"code".equals(responseType)) {
            throw new BadRequestResponse("Unsupported response_type; expected 'code'.");
        }
        String clientId = ctx.queryParam("client_id");
        RegisteredClient client = clientId == null ? null : clients.get(clientId.trim());
        if (client == null || client.expiresAt().isBefore(Instant.now())) {
            throw new BadRequestResponse("Unknown or expired client_id.");
        }
        String redirectUri = ctx.queryParam("redirect_uri");
        if (redirectUri == null || !client.redirectUris().contains(redirectUri.trim())) {
            throw new BadRequestResponse("Invalid or unregistered redirect_uri.");
        }
        String codeChallengeMethod = ctx.queryParam("code_challenge_method");
        if (!"S256".equals(codeChallengeMethod)) {
            throw new BadRequestResponse("PKCE code_challenge_method must be 'S256'.");
        }
        String codeChallenge = ctx.queryParam("code_challenge");
        if (codeChallenge == null || !PKCE_PATTERN.matcher(codeChallenge.trim()).matches()) {
            throw new BadRequestResponse("Invalid or missing PKCE code_challenge.");
        }
        String state = ctx.queryParam("state");

        String requestId = randomBase64Url(24);
        pendingAuthorizations.put(requestId, new PendingAuthorization(
                client.clientId(),
                client.clientName(),
                redirectUri.trim(),
                codeChallenge.trim(),
                state,
                Instant.now().plus(AUTH_REQUEST_TTL)
        ));

        Optional<OwnerAccount> owner = accessControl.authenticatedOwner(ctx);
        String queryString = ctx.queryString();
        String returnToUrl = (queryString == null || queryString.isBlank())
                ? "/oauth/authorize"
                : "/oauth/authorize?" + queryString;

        AuthorizePageModel model = new AuthorizePageModel(
                requestId,
                client.clientName(),
                redirectUri.trim(),
                owner.isPresent(),
                owner.map(OwnerAccount::getDisplayName).orElse(""),
                returnToUrl
        );
        ctx.header("Cache-Control", "no-store");
        ctx.render("oauthAuthorize.jte", Map.of("oauth", model));
    }

    /**
     * {@code POST /oauth/authorize} &mdash; Handles the authenticated owner's Approve/Deny decision.
     */
    public void authorizeDecision(Context ctx) {
        requireMcpOAuthEnabled();
        purgeExpired();
        OwnerAccount owner = accessControl.requirePasskeySession(ctx);

        String requestId = ctx.formParam("request_id");
        String decision = ctx.formParam("decision");
        if (requestId == null || requestId.isBlank()) {
            throw new BadRequestResponse("Missing authorization request_id.");
        }
        PendingAuthorization pending = pendingAuthorizations.remove(requestId.trim());
        if (pending == null || pending.expiresAt().isBefore(Instant.now())) {
            throw new BadRequestResponse("Authorization request expired or invalid.");
        }

        if (!"approve".equalsIgnoreCase(decision)) {
            ctx.redirect(buildRedirectUrl(pending.redirectUri(), "error", "access_denied", pending.state()));
            return;
        }

        String code = randomBase64Url(32);
        pendingCodes.put(code, new PendingAuthCode(
                owner.getId(),
                pending.clientId(),
                pending.clientName(),
                pending.redirectUri(),
                pending.codeChallenge(),
                Instant.now().plus(AUTH_CODE_TTL)
        ));
        ctx.redirect(buildRedirectUrl(pending.redirectUri(), "code", code, pending.state()));
    }

    /**
     * {@code POST /oauth/token} &mdash; Exchanges a single-use authorization code + PKCE verifier
     * for a revocable personal {@code fk_...} Bearer API token.
     */
    public void exchangeToken(Context ctx) {
        requireMcpOAuthEnabled();
        purgeExpired();
        ctx.header("Cache-Control", "no-store");
        ctx.header("Pragma", "no-cache");

        Map<String, String> params = readTokenParams(ctx);
        String grantType = params.get("grant_type");
        if (!"authorization_code".equals(grantType)) {
            oauthError(ctx, "unsupported_grant_type", "Only authorization_code grant is supported.");
            return;
        }
        String code = params.get("code");
        String clientId = params.get("client_id");
        String redirectUri = params.get("redirect_uri");
        String codeVerifier = params.get("code_verifier");
        if (isBlank(code) || isBlank(clientId) || isBlank(redirectUri) || isBlank(codeVerifier)) {
            oauthError(ctx, "invalid_request", "Missing required token exchange parameters.");
            return;
        }

        PendingAuthCode pending = pendingCodes.remove(code.trim());
        if (pending == null || pending.expiresAt().isBefore(Instant.now())) {
            oauthError(ctx, "invalid_grant", "Authorization code is invalid or expired.");
            return;
        }
        if (!pending.clientId().equals(clientId.trim()) || !pending.redirectUri().equals(redirectUri.trim())) {
            oauthError(ctx, "invalid_grant", "client_id or redirect_uri does not match authorization request.");
            return;
        }
        if (!verifyPkceS256(codeVerifier.trim(), pending.codeChallenge())) {
            oauthError(ctx, "invalid_grant", "PKCE code_verifier verification failed.");
            return;
        }

        String tokenLabel = "MCP: " + pending.clientName();
        AuthRepository.CreatedApiToken created = AuthRepository.createApiToken(pending.ownerAccountId(), tokenLabel);

        Map<String, Object> tokenResponse = new LinkedHashMap<>();
        tokenResponse.put("access_token", created.rawToken());
        tokenResponse.put("token_type", "Bearer");
        tokenResponse.put("scope", "recipes");
        ctx.json(tokenResponse);
    }

    static boolean verifyPkceS256(String codeVerifier, String expectedChallenge) {
        if (codeVerifier == null || expectedChallenge == null
                || !PKCE_PATTERN.matcher(codeVerifier).matches()) {
            return false;
        }
        String computed = computeS256Challenge(codeVerifier);
        return MessageDigest.isEqual(
                computed.getBytes(StandardCharsets.US_ASCII),
                expectedChallenge.getBytes(StandardCharsets.US_ASCII)
        );
    }

    public static String computeS256Challenge(String codeVerifier) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(codeVerifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    static boolean isValidRedirectUri(String raw) {
        if (raw == null || raw.isBlank()) {
            return false;
        }
        try {
            URI uri = URI.create(raw.trim());
            String scheme = uri.getScheme();
            if (scheme == null || scheme.isBlank()) {
                return false;
            }
            String lowerScheme = scheme.toLowerCase(Locale.ROOT);
            if (BLOCKED_SCHEMES.contains(lowerScheme)) {
                return false;
            }
            if ("http".equals(lowerScheme)) {
                String host = uri.getHost();
                if (host == null) {
                    return false;
                }
                String lowerHost = host.toLowerCase(Locale.ROOT);
                return "localhost".equals(lowerHost)
                        || "127.0.0.1".equals(lowerHost)
                        || "[::1]".equals(lowerHost)
                        || "::1".equals(lowerHost);
            }
            if ("https".equals(lowerScheme)) {
                return uri.getHost() != null && !uri.getHost().isBlank();
            }
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private void requireMcpOAuthEnabled() {
        if (!accessControl.isMcpEnabled() || !accessControl.isPasskeyMode()) {
            throw new NotFoundResponse("Not found");
        }
    }

    private Map<String, String> readTokenParams(Context ctx) {
        String contentType = ctx.contentType();
        if (contentType != null && contentType.toLowerCase(Locale.ROOT).contains("application/json")) {
            JsonNode node = parseJsonObject(ctx.body());
            Map<String, String> map = new LinkedHashMap<>();
            for (var entry : node.properties()) {
                if (entry.getValue().isTextual()) {
                    map.put(entry.getKey(), entry.getValue().asText());
                }
            }
            return map;
        }
        Map<String, String> map = new LinkedHashMap<>();
        ctx.formParamMap().forEach((k, v) -> {
            if (v != null && !v.isEmpty()) {
                map.put(k, v.getFirst());
            }
        });
        return map;
    }

    private static JsonNode parseJsonObject(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BadRequestResponse("JSON request body is required.");
        }
        try {
            JsonNode node = JSON.readTree(raw);
            if (node == null || !node.isObject()) {
                throw new BadRequestResponse("JSON object body is required.");
            }
            return node;
        } catch (BadRequestResponse e) {
            throw e;
        } catch (Exception e) {
            throw new BadRequestResponse("Invalid JSON request body.");
        }
    }

    private static void oauthError(Context ctx, String error, String description) {
        ctx.status(HttpStatus.BAD_REQUEST).json(Map.of(
                "error", error,
                "error_description", description
        ));
    }

    private static String buildRedirectUrl(String baseUri, String key, String value, String state) {
        StringBuilder sb = new StringBuilder(baseUri);
        sb.append(baseUri.contains("?") ? '&' : '?');
        sb.append(key).append('=').append(urlEncode(value));
        if (state != null && !state.isBlank()) {
            sb.append("&state=").append(urlEncode(state));
        }
        return sb.toString();
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String cleanClientName(String raw) {
        if (raw == null || raw.isBlank()) {
            return "MCP Client";
        }
        String cleaned = raw.trim().replaceAll("[\\r\\n\\t]+", " ");
        return cleaned.length() > 80 ? cleaned.substring(0, 80) : cleaned;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    private static String randomBase64Url(int numBytes) {
        byte[] bytes = new byte[numBytes];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private void purgeExpired() {
        Instant now = Instant.now();
        clients.entrySet().removeIf(e -> e.getValue().expiresAt().isBefore(now));
        pendingAuthorizations.entrySet().removeIf(e -> e.getValue().expiresAt().isBefore(now));
        pendingCodes.entrySet().removeIf(e -> e.getValue().expiresAt().isBefore(now));
    }
}
