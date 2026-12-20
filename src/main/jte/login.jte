<%--
SPDX-License-Identifier: AGPL-3.0-or-later
Copyright (C) 2026 Rafayel Gardishyan

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU Affero General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU Affero General Public License for more details.

You should have received a copy of the GNU Affero General Public License
along with this program.  If not, see <https://www.gnu.org/licenses/>.
--%>
@import forked.handlers.AuthHandler.LoginPageModel
@import forked.models.PasskeyCredential
@param LoginPageModel auth

<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>${!auth.hasAccount() ? "Initial Setup | Recipes" : (auth.signedIn() ? "Account | Recipes" : "Sign In | Recipes")}</title>
    <link rel="preconnect" href="https://fonts.googleapis.com">
    <link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
    <link href="https://fonts.googleapis.com/css2?family=PT+Serif:ital,wght@0,400;0,700;1,400&family=Roboto:wght@400;500;600;700&display=swap" rel="stylesheet">
    <link rel="stylesheet" href="/styles.css?v=13">
    <script src="/passkey-auth.js?v=1" defer></script>
</head>
<body>
<main class="desk auth-desk">
    <section class="notebook-sheet auth-sheet">
        @if(auth.hasAccount())
            <div class="sheet-topbar">
                <a class="back-link" href="/">&larr; To all recipes</a>
            </div>
        @endif

        <div id="auth-error" class="alert-error" role="alert" hidden></div>
        <div id="auth-status" class="auth-status" role="status" hidden></div>

        @if(!auth.hasAccount())
            <header class="sheet-header">
                <h1 class="sheet-title">Initial Setup</h1>
            </header>
            <p class="auth-lead">
                Create the owner passkey to enable editing. After setup, recipes are publicly readable
                and this sign-in page stays hidden at <code>${auth.loginPath()}</code>.
            </p>
            <form id="passkey-register-form" class="auth-form">
                <div class="field">
                    <label for="setup-username">Owner name</label>
                    <input class="input" id="setup-username" name="username" type="text" required value="owner" autocomplete="username">
                </div>
                <div class="field">
                    <label for="setup-label">Passkey label</label>
                    <input class="input" id="setup-label" name="label" type="text" placeholder="e.g. Laptop or Phone" value="Primary Passkey">
                </div>
                <div class="auth-actions">
                    <button type="submit" class="btn btn-primary" id="register-submit-btn">Register Passkey</button>
                </div>
            </form>
        @elseif(!auth.signedIn())
            <header class="sheet-header">
                <h1 class="sheet-title">Sign In</h1>
            </header>
            <p class="auth-lead">
                Sign in with your registered passkey to add, edit, fork, or delete recipes.
            </p>
            <div class="auth-actions">
                <button type="button" class="btn btn-primary" id="passkey-login-btn">Sign in with Passkey</button>
            </div>
        @else
            <header class="sheet-header">
                <h1 class="sheet-title">Account</h1>
            </header>
            <p class="auth-lead">
                Signed in as <strong>${auth.account().getDisplayName()}</strong>. Editing is enabled in this browser.
            </p>

            <h2 class="section-heading">Registered Passkeys</h2>
            <ul class="ingredient-list auth-cred-list">
                @for(PasskeyCredential cred : auth.credentials())
                    <li class="ingredient-item">
                        <span>${cred.getLabel()}</span>
                        <span class="muted-note">Active</span>
                    </li>
                @endfor
            </ul>

            <form id="passkey-register-form" class="auth-form auth-add-passkey">
                <div class="field">
                    <label for="add-label">Add another device passkey</label>
                    <input class="input" id="add-label" name="label" type="text" placeholder="e.g. Phone or Security Key">
                </div>
                <div class="auth-actions">
                    <button type="submit" class="btn" id="register-submit-btn">+ Register Passkey</button>
                </div>
            </form>

            <div class="auth-account-footer">
                <div class="auth-support">
                    <script type='text/javascript' src='https://storage.ko-fi.com/cdn/widget/Widget_2.js'></script><script type='text/javascript'>kofiwidget2.init('Support me on Ko-fi', '#72a4f2', 'E4L62CSVI1');kofiwidget2.draw();</script>
                </div>
                <form method="post" action="/auth/logout" class="auth-logout-form">
                    <button type="submit" class="btn btn-danger">Sign Out</button>
                </form>
            </div>
        @endif
    </section>
    <footer class="site-footer"><span>Created with ❤️ by <a href="https://rafayel.dev/">Rafayel Gardishyan</a></span></footer>
</main>
</body>
</html>
