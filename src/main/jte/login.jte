<%--
SPDX-License-Identifier: MIT
Copyright (c) 2026 Rafayel Gardishyan

Licensed under the MIT License. See LICENSE in the project root for details.
--%>
@import forked.handlers.AuthHandler.LoginPageModel
@import forked.models.ApiToken
@import forked.models.PasskeyCredential
@import java.time.ZoneOffset
@import java.time.format.DateTimeFormatter
@param LoginPageModel auth

!{boolean isApiTab = auth.signedIn() && "api".equals(auth.activeTab());}
!{DateTimeFormatter tokenDateFmt = DateTimeFormatter.ofPattern("yyyy-MM-dd").withZone(ZoneOffset.UTC);}

<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>${!auth.hasAccount() ? "Initial Setup | Recipes" : (auth.signedIn() ? (isApiTab ? "API | Recipes" : "Account | Recipes") : "Sign In | Recipes")}</title>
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
<div id="auth-banner" class="app-error-banner" role="status" aria-live="polite" hidden>
    <div class="app-error-banner-body">
        <strong id="auth-banner-title" class="app-error-banner-title">Notice</strong>
        <span id="auth-banner-message" class="app-error-banner-message"></span>
    </div>
    <button type="button" id="auth-banner-close" class="app-error-banner-close" aria-label="Dismiss notice">&times;</button>
</div>
@if(isApiTab)
    <div id="api-token-modal" class="confirm-modal-backdrop" role="dialog" aria-modal="true" aria-labelledby="api-token-modal-title" aria-describedby="api-token-modal-message" hidden>
        <div class="confirm-modal api-token-modal">
            <h2 id="api-token-modal-title" class="confirm-modal-title">API Token Created</h2>
            <p id="api-token-modal-message" class="confirm-modal-message">Copy this token now! It will not be shown again.</p>
            <div class="api-token-field">
                <code id="api-token-value" class="api-token-value"></code>
                <button type="button" class="api-token-copy-icon" id="api-token-copy-btn" aria-label="Copy token" title="Copy token">
                    <svg class="icon-copy" viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="square" stroke-linejoin="miter" aria-hidden="true">
                        <rect x="9" y="9" width="11" height="11"></rect>
                        <path d="M5 15H4V4h11v1"></path>
                    </svg>
                    <svg class="icon-check" viewBox="0 0 24 24" width="16" height="16" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="square" stroke-linejoin="miter" aria-hidden="true" hidden>
                        <polyline points="20 6 9 17 4 12"></polyline>
                    </svg>
                </button>
            </div>
            <div class="confirm-modal-actions">
                <button type="button" class="btn btn-primary" id="api-token-modal-close">Done</button>
            </div>
        </div>
    </div>
@endif
<main class="desk auth-desk${auth.signedIn() ? " auth-desk--tabbed" : ""}">
    <div class="${auth.signedIn() ? "auth-spread" : "auth-single"}">
        <section class="notebook-sheet auth-sheet">
            @if(auth.hasAccount())
                <div class="sheet-topbar">
                    <a class="back-link" href="/">&larr; To all recipes</a>
                </div>
            @endif

            <div id="auth-error" class="alert-error" role="alert" hidden></div>
            <div id="auth-status" class="auth-status" role="status" hidden></div>

            @if(!auth.hasAccount())
                <header class="sheet-header auth-header">
                    <h1 class="sheet-title">Initial Setup</h1>
                    <img class="auth-logo" src="/logo.svg" alt="Forked">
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
                <header class="sheet-header auth-header">
                    <h1 class="sheet-title">Sign In</h1>
                    <img class="auth-logo" src="/logo.svg" alt="Forked">
                </header>
                <p class="auth-lead">
                    Sign in with your registered passkey to add, edit, fork, or delete recipes.
                </p>
                <div class="auth-actions">
                    <button type="button" class="btn btn-primary" id="passkey-login-btn">Sign in with Passkey</button>
                </div>
            @elseif(!isApiTab)
                <header class="sheet-header auth-header">
                    <h1 class="sheet-title">Account</h1>
                    <img class="auth-logo" src="/logo.svg" alt="Forked">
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
            @else
                <header class="sheet-header auth-header">
                    <h1 class="sheet-title">API</h1>
                    <img class="auth-logo" src="/logo.svg" alt="Forked">
                </header>

                <h2 class="section-heading">Access</h2>
                <div class="api-settings-group">
                    <div class="api-setting-row">
                        <div class="api-toggle-heading">
                            <label class="api-toggle-name" for="api-public-read-toggle">Allow public read access</label>
                            <span class="api-info-wrap">
                                <button type="button"
                                        class="api-info-btn"
                                        aria-label="About API access"
                                        aria-describedby="api-public-read-desc">i</button>
                                <span class="api-info-tooltip" id="api-public-read-desc" role="tooltip">
                                    @if(auth.apiPublicRead())
                                        Public read: anyone can read recipes; writes require a token.
                                    @else
                                        Private (default): a Bearer token is required for all recipe API requests.
                                    @endif
                                </span>
                            </span>
                        </div>
                        <label class="api-switch" for="api-public-read-toggle">
                            <input type="checkbox"
                                   id="api-public-read-toggle"
                                   class="api-switch-input"
                                   checked="${auth.apiPublicRead()}">
                            <span class="api-switch-track" aria-hidden="true"></span>
                        </label>
                    </div>

                    <div class="api-setting-row">
                        <div class="api-toggle-heading">
                            <label class="api-toggle-name" for="api-mcp-enabled-toggle">Enable built-in MCP server</label>
                            <span class="api-info-wrap">
                                <button type="button"
                                        class="api-info-btn"
                                        aria-label="About MCP server"
                                        aria-describedby="api-mcp-enabled-desc">i</button>
                                <span class="api-info-tooltip" id="api-mcp-enabled-desc" role="tooltip">
                                    @if(auth.mcpEnabled())
                                        Enabled at /mcp. Uses Passkey login or a Bearer token.
                                    @else
                                        Off (default): /mcp is disabled.
                                    @endif
                                </span>
                            </span>
                        </div>
                        <label class="api-switch" for="api-mcp-enabled-toggle">
                            <input type="checkbox"
                                   id="api-mcp-enabled-toggle"
                                   class="api-switch-input"
                                   checked="${auth.mcpEnabled()}">
                            <span class="api-switch-track" aria-hidden="true"></span>
                        </label>
                    </div>
                </div>

                <h2 class="section-heading">Personal API Tokens</h2>

                <ul class="ingredient-list auth-cred-list" id="api-token-list">
                    @if(auth.apiTokens().isEmpty())
                        <li class="ingredient-item api-token-empty" id="api-token-empty">
                            <span class="muted-note">No API tokens created yet.</span>
                        </li>
                    @else
                        @for(ApiToken token : auth.apiTokens())
                            <li class="ingredient-item api-token-item" data-token-row="${token.getId()}">
                                <div class="api-token-meta">
                                    <span class="api-token-label">${token.getLabel()}</span>
                                    <span class="api-token-sub">
                                        <code>${token.getTokenPrefix()}&hellip;</code>
                                        <span>Created ${tokenDateFmt.format(token.getCreatedAt())}</span>
                                        @if(token.getLastUsedAt() != null)
                                            <span>Used ${tokenDateFmt.format(token.getLastUsedAt())}</span>
                                        @endif
                                    </span>
                                </div>
                                <button type="button"
                                        class="btn btn-sm btn-danger"
                                        data-revoke-token-id="${token.getId()}">Revoke</button>
                            </li>
                        @endfor
                    @endif
                </ul>

                <form id="api-token-create-form" class="auth-form auth-add-passkey">
                    <div class="field">
                        <label for="api-token-label">Create a personal API token</label>
                        <input class="input" id="api-token-label" name="label" type="text" maxlength="120" placeholder="e.g. iOS Shortcut or Meal Planner">
                    </div>
                    <div class="auth-actions">
                        <button type="submit" class="btn btn-primary" id="api-token-create-btn">+ Generate Token</button>
                    </div>
                </form>

                <div class="api-endpoints-note muted-note">
                    <p class="api-base-url-note">Base URL: <code>/api/v1/recipes</code></p>
                    <p class="api-base-url-note" id="api-mcp-endpoint-note" hidden="${!auth.mcpEnabled()}">MCP URL: <code>/mcp</code></p>
                    <p class="api-doc-links">
                        <a href="/api/v1/docs" target="_blank" rel="noopener">Swagger Docs</a>
                        <a href="/llms.txt" target="_blank" rel="noopener">llms.txt</a>
                    </p>
                </div>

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

        @if(auth.signedIn())
            <nav class="auth-tab-rail" aria-label="Account sections">
                <a class="auth-tab${!isApiTab ? " is-active" : ""}"
                   href="${auth.loginPath()}"
                   aria-current="${!isApiTab ? "page" : null}">Account</a>
                <a class="auth-tab${isApiTab ? " is-active" : ""}"
                   href="${auth.loginPath()}?tab=api"
                   aria-current="${isApiTab ? "page" : null}">API</a>
            </nav>
        @endif
    </div>
    <footer class="site-footer"><span>Created with ❤️ by <a href="https://rafayel.dev/">Rafayel Gardishyan</a></span></footer>
</main>
</body>
</html>
