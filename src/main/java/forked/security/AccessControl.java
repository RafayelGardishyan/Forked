/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 * Copyright (C) 2026 Rafayel Gardishyan
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

package forked.security;

import forked.AuthRepository;
import forked.models.OwnerAccount;
import io.javalin.http.Context;
import io.javalin.http.Cookie;
import io.javalin.http.ForbiddenResponse;
import io.javalin.http.SameSite;

import java.util.Optional;

/**
 * Resolves owner edit permissions across all supported authentication modes:
 * passkey session cookies (default), split-port editor listener ({@code EDITOR_PORT}),
 * or open-access demo mode ({@code DEMO_MODE=true}).
 */
public final class AccessControl {

    public static final String SESSION_COOKIE_NAME = "recipe_session";
    public static final String EDITOR_CONNECTOR_ATTR = "forked.editorConnector";
    private static final String REQUEST_ACCOUNT_ATTR = "forked.authenticatedAccount";
    private static final String REQUEST_CHECKED_ATTR = "forked.authenticatedChecked";
    private static final int SESSION_MAX_AGE_SECONDS = 60 * 60 * 24 * 30;

    private final String loginPath;
    private final boolean demoMode;
    private final boolean splitPortMode;

    public AccessControl(String loginPath) {
        this(loginPath, false, false);
    }

    public AccessControl(String loginPath, boolean demoMode) {
        this(loginPath, demoMode, false);
    }

    public AccessControl(String loginPath, boolean demoMode, boolean splitPortMode) {
        this.loginPath = normalizeLoginPath(loginPath);
        this.demoMode = demoMode;
        this.splitPortMode = !demoMode && splitPortMode;
    }

    public static AccessControl fromEnv() {
        boolean demo = forked.DemoMode.isEnabled();
        boolean splitPort = !demo && parseOptionalEditorPort() != null;
        return new AccessControl(System.getenv("LOGIN_PATH"), demo, splitPort);
    }

    public static Integer parseOptionalEditorPort() {
        String raw = System.getenv("EDITOR_PORT");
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
        return cleaned;
    }
}
