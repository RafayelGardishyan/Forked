<%--
SPDX-License-Identifier: MIT
Copyright (c) 2026 Rafayel Gardishyan

Licensed under the MIT License. See LICENSE in the project root for details.
--%>
@import forked.mcp.McpOAuthHandler.AuthorizePageModel
@param AuthorizePageModel oauth

<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>Authorize ${oauth.clientName()} | Recipes</title>
    <link rel="icon" type="image/svg+xml" href="/favicon.svg">
    <link rel="icon" href="/favicon.ico" sizes="any">
    <link rel="apple-touch-icon" href="/apple-touch-icon.png">
    <link rel="preconnect" href="https://fonts.googleapis.com">
    <link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
    <link href="https://fonts.googleapis.com/css2?family=PT+Serif:ital,wght@0,400;0,700;1,400&family=Roboto:wght@400;500;600;700&display=swap" rel="stylesheet">
    <link rel="stylesheet" href="/styles.css?v=28">
    <script src="/passkey-auth.js?v=5" defer></script>
</head>
<body>
<main class="desk auth-desk">
    <div class="auth-single">
        <section class="notebook-sheet auth-sheet">
            <header class="sheet-header auth-header">
                <h1 class="sheet-title">Connect ${oauth.clientName()}</h1>
                <img class="auth-logo" src="/logo.svg" alt="Forked">
            </header>

            <div id="auth-error" class="alert-error" role="alert" hidden></div>
            <div id="auth-status" class="auth-status" role="status" hidden></div>

            <p class="auth-lead">
                <strong>${oauth.clientName()}</strong> wants to read and edit your recipes.
            </p>

            <ul class="ingredient-list auth-cred-list">
                <li class="ingredient-item">
                    <span>Scope</span>
                    <span class="muted-note">Recipes only</span>
                </li>
                <li class="ingredient-item">
                    <span>Redirect</span>
                    <span class="muted-note"><code>${oauth.redirectUri()}</code></span>
                </li>
            </ul>

            @if(!oauth.signedIn())
                <div class="auth-actions">
                    <button type="button"
                            class="btn btn-primary"
                            id="passkey-login-btn"
                            data-redirect-after-login="${oauth.returnToUrl()}">Sign in with Passkey</button>
                </div>
            @else
                <p class="auth-lead">
                    Signed in as <strong>${oauth.ownerDisplayName()}</strong>.
                </p>
                <form method="post" action="/oauth/authorize" class="auth-actions">
                    <input type="hidden" name="request_id" value="${oauth.requestId()}">
                    <button type="submit" name="decision" value="approve" class="btn btn-primary">Approve</button>
                    <button type="submit" name="decision" value="deny" class="btn">Deny</button>
                </form>
            @endif
        </section>
    </div>
</main>
</body>
</html>
