/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked.security;

import io.javalin.http.Context;
import io.javalin.http.HttpStatus;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Minimal CORS policy for {@code /api/v1/*} endpoints configured via {@code API_CORS_ORIGINS}.
 * Defaults to {@code none} (same-origin only). Supports {@code *} (any origin, without credentials)
 * or a comma-separated allowlist of exact origins (e.g. {@code https://app.example.com}).
 */
public final class ApiCors {

    public static final String ENV_VAR = "API_CORS_ORIGINS";
    public static final String DEFAULT_VALUE = "none";

    private static final String ALLOWED_METHODS = "GET, POST, PUT, DELETE, OPTIONS";
    private static final String ALLOWED_HEADERS = "Authorization, Content-Type, Accept, MCP-Protocol-Version";

    private final boolean allowAll;
    private final Set<String> allowedOrigins;

    private ApiCors(boolean allowAll, Set<String> allowedOrigins) {
        this.allowAll = allowAll;
        this.allowedOrigins = allowedOrigins;
    }

    public static ApiCors fromEnv() {
        return parse(System.getenv(ENV_VAR));
    }

    public static ApiCors parse(String raw) {
        if (raw == null || raw.isBlank()) {
            return new ApiCors(false, Set.of());
        }
        String trimmed = raw.trim();
        if ("none".equalsIgnoreCase(trimmed)) {
            return new ApiCors(false, Set.of());
        }
        if ("*".equals(trimmed)) {
            return new ApiCors(true, Set.of());
        }
        Set<String> origins = new LinkedHashSet<>();
        for (String part : trimmed.split(",")) {
            String candidate = normalizeOrigin(part);
            if (!candidate.isEmpty()) {
                origins.add(candidate);
            }
        }
        return new ApiCors(false, Set.copyOf(origins));
    }

    public boolean isEnabled() {
        return allowAll || !allowedOrigins.isEmpty();
    }

    public String resolveAllowedOrigin(String requestOrigin) {
        if (!isEnabled() || requestOrigin == null || requestOrigin.isBlank()) {
            return null;
        }
        if (allowAll) {
            return "*";
        }
        String normalized = normalizeOrigin(requestOrigin);
        return allowedOrigins.contains(normalized) ? normalized : null;
    }

    public void applyHeaders(Context ctx) {
        String allowed = resolveAllowedOrigin(ctx.header("Origin"));
        if (allowed == null) {
            return;
        }
        ctx.header("Access-Control-Allow-Origin", allowed);
        ctx.header("Access-Control-Allow-Methods", ALLOWED_METHODS);
        ctx.header("Access-Control-Allow-Headers", ALLOWED_HEADERS);
        ctx.header("Access-Control-Max-Age", "86400");
        if (!"*".equals(allowed)) {
            ctx.header("Vary", "Origin");
        }
    }

    public void handlePreflight(Context ctx) {
        applyHeaders(ctx);
        ctx.status(HttpStatus.NO_CONTENT);
    }

    /**
     * Enforces MCP Streamable HTTP origin checks to mitigate DNS-rebinding attacks from browsers.
     * Requests without an {@code Origin} header (native/CLI MCP clients) are permitted; browser requests
     * must either match the server's own origin or be explicitly permitted by {@code API_CORS_ORIGINS}.
     */
    public boolean isAllowedMcpOrigin(Context ctx) {
        String requestOrigin = ctx.header("Origin");
        if (requestOrigin == null || requestOrigin.isBlank()) {
            return true;
        }
        String normalized = normalizeOrigin(requestOrigin);
        if (normalized.equalsIgnoreCase(normalizeOrigin(PasskeyService.resolveOrigin(ctx)))) {
            return true;
        }
        String host = ctx.host();
        if (host != null && !host.isBlank()) {
            String requestSelfOrigin = (AccessControl.isHttpsRequest(ctx) ? "https://" : "http://") + host.trim();
            if (normalized.equalsIgnoreCase(normalizeOrigin(requestSelfOrigin))) {
                return true;
            }
        }
        return resolveAllowedOrigin(requestOrigin) != null;
    }

    private static String normalizeOrigin(String origin) {
        if (origin == null) {
            return "";
        }
        String cleaned = origin.trim();
        while (cleaned.endsWith("/")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }
        return cleaned;
    }
}
