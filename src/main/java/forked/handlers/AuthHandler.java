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

package forked.handlers;

import forked.AuthRepository;
import forked.models.OwnerAccount;
import forked.models.PasskeyCredential;
import forked.security.AccessControl;
import forked.security.PasskeyService;
import io.javalin.http.Context;
import io.javalin.http.ForbiddenResponse;
import io.javalin.http.HttpStatus;

import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * HTTP endpoints for the hidden setup/login/account page, WebAuthn registration
 * and assertion verification, and session logout.
 */
public class AuthHandler {

    public record LoginPageModel(
            boolean hasAccount,
            boolean signedIn,
            OwnerAccount account,
            List<PasskeyCredential> credentials,
            String loginPath
    ) {}

    public record RegisterOptionsRequest(String username, String displayName, String label) {}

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
        List<PasskeyCredential> creds = owner.isPresent()
                ? AuthRepository.findAllCredentials()
                : List.of();
        var model = new LoginPageModel(
                hasAccount,
                owner.isPresent(),
                owner.orElse(null),
                creds,
                accessControl.loginPath()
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

    private void rejectInDemoMode() {
        if (!accessControl.isPasskeyMode()) {
            throw new ForbiddenResponse("Passkey authentication is disabled in this mode.");
        }
    }
}
