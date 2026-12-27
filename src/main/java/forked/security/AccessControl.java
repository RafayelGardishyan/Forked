/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked.security;

import forked.AuthRepository;
import forked.models.OwnerAccount;
import io.javalin.http.Context;
import io.javalin.http.Cookie;
import io.javalin.http.ForbiddenResponse;
import io.javalin.http.SameSite;
import io.javalin.http.UnauthorizedResponse;

import java.util.Optional;

/**
 * Resolves owner edit permissions across all supported authentication modes:
 * passkey session cookies (default), personal API bearer tokens on {@code /api/v1/*},
 * split-port editor listener ({@code EDITOR_PORT}), or open-access demo mode ({@code DEMO_MODE=true}).
 */
public final class AccessControl {

    public static final String SESSION_COOKIE_NAME = "recipe_session";
    public static final String EDITOR_CONNECTOR_ATTR = "forked.editorConnector";
    private static final String REQUEST_ACCOUNT_ATTR = "forked.authenticatedAccount";
    private static final String REQUEST_CHECKED_ATTR = "forked.authenticatedChecked";
    private static final String REQUEST_API_TOKEN_ACCOUNT_ATTR = "forked.apiTokenAccount";
    private static final String REQUEST_API_TOKEN_CHECKED_ATTR = "forked.apiTokenChecked";
    private static final int SESSION_MAX_AGE_SECONDS = 60 * 60 * 24 * 30;

    private final String loginPath;
    private final boolean demoMode;
    private final boolean splitPortMode;
    private final boolean splitPortApiPublicRead;
    private final boolean mcpEnabledEnv;

    public AccessControl(String loginPath) {
        this(loginPath, false, false, false, false);
    }

    public AccessControl(String loginPath, boolean demoMode) {
        this(loginPath, demoMode, false, false, false);
    }

    public AccessControl(String loginPath, boolean demoMode, boolean splitPortMode) {
        this(loginPath, demoMode, splitPortMode, false, false);
    }

    public AccessControl(String loginPath, boolean demoMode, boolean splitPortMode, boolean splitPortApiPublicRead) {
        this(loginPath, demoMode, splitPortMode, splitPortApiPublicRead, false);
    }

    public AccessControl(
            String loginPath,
            boolean demoMode,
            boolean splitPortMode,
            boolean splitPortApiPublicRead,
            boolean mcpEnabledEnv
    ) {
        this.loginPath = normalizeLoginPath(loginPath);
        this.demoMode = demoMode;
        this.splitPortMode = !demoMode && splitPortMode;
        this.splitPortApiPublicRead = this.splitPortMode && splitPortApiPublicRead;
        this.mcpEnabledEnv = mcpEnabledEnv;
    }

    public static AccessControl fromEnv() {
        boolean demo = forked.DemoMode.isEnabled();
        boolean splitPort = !demo && parseOptionalEditorPort() != null;
        boolean apiPublicRead = "true".equalsIgnoreCase(System.getenv("API_PUBLIC_READ"));
        boolean mcpEnabled = "true".equalsIgnoreCase(System.getenv("MCP_ENABLED"));
        return new AccessControl(System.getenv("LOGIN_PATH"), demo, splitPort, apiPublicRead, mcpEnabled);
    }

    public static Integer parseOptionalEditorPort() {
        return parseOptionalEditorPort(System.getenv("EDITOR_PORT"));
    }

    static Integer parseOptionalEditorPort(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            int parsed = Integer.parseInt(raw.trim());
            return parsed > 0 ? parsed : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    public String loginPath() {
        return loginPath;
    }

    public boolean isDemoMode() {
        return demoMode;
    }

    public boolean isSplitPortMode() {
        return splitPortMode;
    }

    public boolean isPasskeyMode() {
        return !demoMode && !splitPortMode;
    }

    public Optional<OwnerAccount> authenticatedOwner(Context ctx) {
        if (!isPasskeyMode()) {
            return Optional.empty();
        }
        if (Boolean.TRUE.equals(ctx.attribute(REQUEST_CHECKED_ATTR))) {
            return Optional.ofNullable(ctx.attribute(REQUEST_ACCOUNT_ATTR));
        }
        String token = ctx.cookie(SESSION_COOKIE_NAME);
        Optional<OwnerAccount> owner = AuthRepository.findAccountBySessionToken(token);
        ctx.attribute(REQUEST_CHECKED_ATTR, Boolean.TRUE);
        owner.ifPresent(acc -> ctx.attribute(REQUEST_ACCOUNT_ATTR, acc));
        return owner;
    }

    /**
     * Resolves the owner account from an {@code Authorization: Bearer <token>} header in Passkey mode.
     * Result is cached per request to avoid duplicate database lookups and {@code lastUsedAt} updates.
     */
    public Optional<OwnerAccount> authenticatedApiTokenOwner(Context ctx) {
        if (!isPasskeyMode()) {
            return Optional.empty();
        }
        if (Boolean.TRUE.equals(ctx.attribute(REQUEST_API_TOKEN_CHECKED_ATTR))) {
            return Optional.ofNullable(ctx.attribute(REQUEST_API_TOKEN_ACCOUNT_ATTR));
        }
        String rawToken = extractBearerToken(ctx.header("Authorization"));
        Optional<OwnerAccount> owner = rawToken == null
                ? Optional.empty()
                : AuthRepository.findAccountByApiToken(rawToken);
        ctx.attribute(REQUEST_API_TOKEN_CHECKED_ATTR, Boolean.TRUE);
        owner.ifPresent(acc -> ctx.attribute(REQUEST_API_TOKEN_ACCOUNT_ATTR, acc));
        return owner;
    }

    /**
     * Parses a raw bearer token from an HTTP {@code Authorization} header (case-insensitive {@code Bearer} scheme).
     * Returns {@code null} when missing or malformed.
     */
    public static String extractBearerToken(String authorizationHeader) {
        if (authorizationHeader == null || authorizationHeader.isBlank()) {
            return null;
        }
        String trimmed = authorizationHeader.trim();
        if (trimmed.length() <= 7 || !trimmed.regionMatches(true, 0, "Bearer ", 0, 7)) {
            return null;
        }
        String token = trimmed.substring(7).trim();
        return token.isEmpty() ? null : token;
    }

    /**
     * Returns whether unauthenticated read requests to {@code /api/v1/recipes*} are currently allowed.
     * Private ({@code false}) by default in Passkey and split-port modes; always {@code true} in Demo mode.
     */
    public boolean isApiPublicReadEnabled() {
        if (demoMode) {
            return true;
        }
        if (splitPortMode) {
            return splitPortApiPublicRead;
        }
        return AuthRepository.isApiPublicReadEnabled();
    }

    /**
     * Returns whether the optional built-in MCP server ({@code /mcp}) is currently enabled.
     * Disabled ({@code false}) by default in all deployment modes.
     */
    public boolean isMcpEnabled() {
        if (mcpEnabledEnv) {
            return true;
        }
        if (isPasskeyMode()) {
            return AuthRepository.isMcpEnabled();
        }
        return false;
    }

    public boolean canAccessApiRead(Context ctx) {
        if (canAccessApiWrite(ctx)) {
            return true;
        }
        return isApiPublicReadEnabled();
    }

    public boolean canAccessApiWrite(Context ctx) {
        if (canEdit(ctx)) {
            return true;
        }
        return authenticatedApiTokenOwner(ctx).isPresent();
    }

    /**
     * Enforces read authorization on {@code /api/v1/recipes*} endpoints.
     * Throws {@code 401 Unauthorized} (with {@code WWW-Authenticate: Bearer}) in Passkey mode
     * or {@code 403 Forbidden} on the public port in split-port mode.
     */
    public void requireApiReadAccess(Context ctx) {
        if (!canAccessApiRead(ctx)) {
            if (splitPortMode) {
                throw new ForbiddenResponse("API read access is disabled on the public port.");
            }
            ctx.header("WWW-Authenticate", "Bearer");
            throw new UnauthorizedResponse("API authentication required. Provide an Authorization: Bearer token.");
        }
    }

    /**
     * Enforces write authorization on {@code /api/v1/recipes*} endpoints.
     * Accepts a personal API Bearer token, an authenticated Passkey session cookie,
     * the trusted {@code EDITOR_PORT} connector, or {@code DEMO_MODE=true}.
     */
    public void requireApiWriteAccess(Context ctx) {
        if (!canAccessApiWrite(ctx)) {
            if (splitPortMode) {
                throw new ForbiddenResponse("Read-only mode: editing is only enabled on the editor port.");
            }
            ctx.header("WWW-Authenticate", "Bearer");
            throw new UnauthorizedResponse("API authentication required. Provide an Authorization: Bearer token.");
        }
    }

    /**
     * Requires an interactive Passkey session cookie (never satisfied by a Bearer API token).
     * Guards account-level operations such as creating/revoking API tokens and toggling public read access.
     */
    public OwnerAccount requirePasskeySession(Context ctx) {
        if (!isPasskeyMode()) {
            throw new ForbiddenResponse("API token management is only available in Passkey mode.");
        }
        return authenticatedOwner(ctx)
                .orElseThrow(() -> new ForbiddenResponse("Sign in with your passkey to manage API access."));
    }

    public boolean canEdit(Context ctx) {
        if (demoMode) {
            return true;
        }
        if (splitPortMode) {
            return Boolean.TRUE.equals(ctx.req().getAttribute(EDITOR_CONNECTOR_ATTR));
        }
        return authenticatedOwner(ctx).isPresent();
    }

    public void requireWriteAccess(Context ctx) {
        if (!canEdit(ctx)) {
            if (splitPortMode) {
                throw new ForbiddenResponse("Read-only mode: editing is only enabled on the editor port.");
            }
            throw new ForbiddenResponse("Sign in with your passkey to edit recipes.");
        }
    }

    public void setSessionCookie(Context ctx, String rawToken) {
        Cookie cookie = new Cookie(SESSION_COOKIE_NAME, rawToken);
        cookie.setPath("/");
        cookie.setHttpOnly(true);
        cookie.setSameSite(SameSite.LAX);
        cookie.setMaxAge(SESSION_MAX_AGE_SECONDS);
        cookie.setSecure(isHttpsRequest(ctx));
        ctx.cookie(cookie);
    }

    public void clearSessionCookie(Context ctx) {
        Cookie cookie = new Cookie(SESSION_COOKIE_NAME, "");
        cookie.setPath("/");
        cookie.setHttpOnly(true);
        cookie.setSameSite(SameSite.LAX);
        cookie.setMaxAge(0);
        cookie.setSecure(isHttpsRequest(ctx));
        ctx.cookie(cookie);
    }

    public static boolean isHttpsRequest(Context ctx) {
        String forwardedProto = ctx.header("X-Forwarded-Proto");
        if (forwardedProto != null && !forwardedProto.isBlank()) {
            return "https".equalsIgnoreCase(forwardedProto.split(",")[0].trim());
        }
        return "https".equalsIgnoreCase(ctx.scheme());
    }

    private static String normalizeLoginPath(String raw) {
        if (raw == null || raw.isBlank()) {
            return "/login";
        }
        String cleaned = raw.trim();
        if (!cleaned.startsWith("/")) {
            cleaned = "/" + cleaned;
        }
        while (cleaned.length() > 1 && cleaned.endsWith("/")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1);
        }
        return "/".equals(cleaned) ? "/login" : cleaned;
    }
}
