/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked.handlers;

import forked.AuthRepository;
import forked.models.ApiToken;
import forked.models.OwnerAccount;
import forked.models.PasskeyCredential;
import forked.security.AccessControl;
import forked.security.PasskeyService;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;
import io.javalin.http.ForbiddenResponse;
import io.javalin.http.HttpStatus;
import io.javalin.http.NotFoundResponse;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * HTTP endpoints for the hidden setup/login/account page, WebAuthn registration
 * and assertion verification, session logout, and passkey-guarded API token/access settings.
 */
public class AuthHandler {

    public record LoginPageModel(
            boolean hasAccount,
            boolean signedIn,
            OwnerAccount account,
            List<PasskeyCredential> credentials,
            String loginPath,
            String activeTab,
            boolean apiPublicRead,
            boolean mcpEnabled,
            List<ApiToken> apiTokens
    ) {}

    public record RegisterOptionsRequest(String username, String displayName, String label) {}
    public record ApiSettingsRequest(Boolean publicRead, Boolean mcpEnabled) {}
    public record CreateApiTokenRequest(String label) {}
    public record CreatedApiTokenResponse(Integer id, String label, String prefix, String token, String createdAt) {}

    private final AccessControl accessControl;
    private final PasskeyService passkeyService;

    public AuthHandler(AccessControl accessControl, PasskeyService passkeyService) {
        this.accessControl = accessControl;
        this.passkeyService = passkeyService;
    }

    public void loginPage(Context ctx) {
        if (!accessControl.isPasskeyMode()) {
            ctx.redirect("/");
            return;
        }
        boolean hasAccount = AuthRepository.hasAnyAccount();
        Optional<OwnerAccount> owner = accessControl.authenticatedOwner(ctx);
        boolean signedIn = owner.isPresent();
        List<PasskeyCredential> creds = signedIn
                ? AuthRepository.findAllCredentials()
                : List.of();
        String requestedTab = ctx.queryParam("tab");
        String activeTab = signedIn && "api".equalsIgnoreCase(requestedTab) ? "api" : "account";
        boolean apiPublicRead = signedIn && AuthRepository.isApiPublicReadEnabled();
        boolean mcpEnabled = signedIn && accessControl.isMcpEnabled();
        List<ApiToken> apiTokens = signedIn ? AuthRepository.findAllApiTokens() : List.of();
        var model = new LoginPageModel(
                hasAccount,
                signedIn,
                owner.orElse(null),
                creds,
                accessControl.loginPath(),
                activeTab,
                apiPublicRead,
                mcpEnabled,
                apiTokens
        );
        ctx.render("login.jte", Map.of("auth", model));
    }

    public void registerOptions(Context ctx) {
        rejectInDemoMode();
        RegisterOptionsRequest req = new RegisterOptionsRequest(null, null, null);
        if (ctx.body() != null && !ctx.body().isBlank()) {
            req = ctx.bodyAsClass(RegisterOptionsRequest.class);
        }
        Optional<OwnerAccount> owner = accessControl.authenticatedOwner(ctx);
        Map<String, Object> options = passkeyService.beginRegistration(
                ctx,
                owner,
                req.username(),
                req.displayName(),
                req.label()
        );
        ctx.json(options);
    }

    public void registerVerify(Context ctx) {
        rejectInDemoMode();
        var payload = ctx.bodyAsClass(PasskeyService.RegistrationVerifyPayload.class);
        Optional<OwnerAccount> currentOwner = accessControl.authenticatedOwner(ctx);
        OwnerAccount account = passkeyService.finishRegistration(currentOwner, payload);

        if (currentOwner.isEmpty()) {
            String token = AuthRepository.createSession(account.getId());
            accessControl.setSessionCookie(ctx, token);
        }

        ctx.status(HttpStatus.CREATED).json(Map.of(
                "ok", true,
                "redirect", "/"
        ));
    }

    public void loginOptions(Context ctx) {
        rejectInDemoMode();
        ctx.json(passkeyService.beginLogin(ctx));
    }

    public void loginVerify(Context ctx) {
        rejectInDemoMode();
        var payload = ctx.bodyAsClass(PasskeyService.LoginVerifyPayload.class);
        OwnerAccount account = passkeyService.finishLogin(payload);
        String token = AuthRepository.createSession(account.getId());
        accessControl.setSessionCookie(ctx, token);
        ctx.json(Map.of(
                "ok", true,
                "redirect", "/"
        ));
    }

    public void logout(Context ctx) {
        String token = ctx.cookie(AccessControl.SESSION_COOKIE_NAME);
        AuthRepository.deleteSession(token);
        accessControl.clearSessionCookie(ctx);
        if ("true".equalsIgnoreCase(ctx.header("HX-Request"))) {
            ctx.header("HX-Redirect", "/");
            ctx.status(HttpStatus.NO_CONTENT);
        } else {
            ctx.redirect("/");
        }
    }

    /**
     * {@code PUT /auth/api/settings} &mdash; Updates API access toggles ({@code publicRead}, {@code mcpEnabled}).
     * Requires an active Passkey session cookie (Bearer tokens are rejected).
     */
    public void updateApiSettings(Context ctx) {
        accessControl.requirePasskeySession(ctx);
        ApiSettingsRequest req;
        try {
            req = ctx.bodyAsClass(ApiSettingsRequest.class);
        } catch (Exception e) {
            throw new BadRequestResponse("Invalid JSON request body.");
        }
        boolean publicRead = req.publicRead() != null
                ? AuthRepository.setApiPublicReadEnabled(req.publicRead())
                : AuthRepository.isApiPublicReadEnabled();
        boolean mcpEnabled = req.mcpEnabled() != null
                ? AuthRepository.setMcpEnabled(req.mcpEnabled())
                : accessControl.isMcpEnabled();
        ctx.json(Map.of(
                "publicRead", publicRead,
                "mcpEnabled", mcpEnabled
        ));
    }

    /**
     * {@code POST /auth/api/tokens} &mdash; Generates a new personal API Bearer token ({@code fk_...}).
     * The raw secret is returned once in the {@code 201 Created} response and never stored in plaintext.
     * Requires an active Passkey session cookie.
     */
    public void createApiToken(Context ctx) {
        OwnerAccount owner = accessControl.requirePasskeySession(ctx);
        CreateApiTokenRequest req = new CreateApiTokenRequest(null);
        if (ctx.body() != null && !ctx.body().isBlank()) {
            try {
                req = ctx.bodyAsClass(CreateApiTokenRequest.class);
            } catch (Exception e) {
                throw new BadRequestResponse("Invalid JSON request body.");
            }
        }
        AuthRepository.CreatedApiToken created = AuthRepository.createApiToken(owner.getId(), req.label());
        ApiToken token = created.token();
        ctx.status(HttpStatus.CREATED).json(new CreatedApiTokenResponse(
                token.getId(),
                token.getLabel(),
                token.getTokenPrefix(),
                created.rawToken(),
                token.getCreatedAt().toString()
        ));
    }

    /**
     * {@code DELETE /auth/api/tokens/{id}} &mdash; Permanently revokes a personal API token by ID.
     * Returns {@code 204 No Content} or {@code 404 Not Found}. Requires an active Passkey session cookie.
     */
    public void revokeApiToken(Context ctx) {
        accessControl.requirePasskeySession(ctx);
        int tokenId;
        try {
            tokenId = Integer.parseInt(ctx.pathParam("id").trim());
        } catch (NumberFormatException e) {
            throw new BadRequestResponse("Invalid token ID.");
        }
        if (!AuthRepository.revokeApiToken(tokenId)) {
            throw new NotFoundResponse("API token not found.");
        }
        ctx.status(HttpStatus.NO_CONTENT);
    }

    private void rejectInDemoMode() {
        if (!accessControl.isPasskeyMode()) {
            throw new ForbiddenResponse("Passkey authentication is disabled in this mode.");
        }
    }
}
