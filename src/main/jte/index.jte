<%--
SPDX-License-Identifier: MIT
Copyright (c) 2026 Rafayel Gardishyan

Licensed under the MIT License. See LICENSE in the project root for details.
--%>
@import forked.views.RecipeViewModels.NotebookShellModel
@param NotebookShellModel shell

<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <meta name="htmx-config" content='{"responseHandling":[{"code":"204","swap":false},{"code":"[23]..","swap":true},{"code":"422","swap":true},{"code":"[45]..","swap":false,"error":true}]}'>
    <title>${shell.pageTitle()}</title>
    <link rel="icon" type="image/svg+xml" href="/favicon.svg">
    <link rel="icon" href="/favicon.ico" sizes="any">
    <link rel="apple-touch-icon" href="/apple-touch-icon.png">
    <link rel="preconnect" href="https://fonts.googleapis.com">
    <link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
    <link href="https://fonts.googleapis.com/css2?family=PT+Serif:ital,wght@0,400;0,700;1,400&family=Roboto:wght@400;500;600;700&display=swap" rel="stylesheet">
    <link rel="stylesheet" href="/styles.css?v=23">
    <script src="https://unpkg.com/htmx.org@2.0.4" defer></script>
    <script src="/app-ui.js?v=1" defer></script>
    <script src="/unit-converter.js?v=3" defer></script>
    <script src="/editor-mentions.js?v=15" defer></script>
</head>
<body>
<div id="app-error-banner" class="app-error-banner" role="alert" aria-live="assertive" hidden>
    <div class="app-error-banner-body">
        <strong class="app-error-banner-title">Something went wrong</strong>
        <span class="app-error-banner-message"></span>
    </div>
    <button type="button" class="app-error-banner-close" aria-label="Dismiss error">&times;</button>
</div>
<div id="confirm-modal" class="confirm-modal-backdrop" role="dialog" aria-modal="true" aria-labelledby="confirm-modal-title" aria-describedby="confirm-modal-message" hidden>
    <div class="confirm-modal">
        <h2 id="confirm-modal-title" class="confirm-modal-title">Confirm</h2>
        <p id="confirm-modal-message" class="confirm-modal-message"></p>
        <div class="confirm-modal-actions">
            <button type="button" class="btn btn-ghost" data-confirm-cancel>Cancel</button>
            <button type="button" class="btn btn-danger-solid" data-confirm-ok>Delete</button>
        </div>
    </div>
</div>
<main class="desk">
    @template.notebookShell(shell = shell)
    <footer class="site-footer">
        <span>
            @if(!shell.footerText().isEmpty())
                @if(!shell.footerUrl().isEmpty())
                    &copy; <a href="${shell.footerUrl()}">${shell.footerText()}</a> ${java.time.Year.now().getValue()}
                @else
                    &copy; ${shell.footerText()} ${java.time.Year.now().getValue()}
                @endif
            @else
                Created with ❤️ by <a href="https://rafayel.dev/">Rafayel Gardishyan</a>
            @endif
        </span>
        <span class="unit-toggle" role="group" aria-label="Measurement units">
            <button type="button" class="unit-toggle-btn is-active" data-unit-system="metric" aria-pressed="true">Metric (&deg;C)</button>
            <span class="unit-toggle-slash" aria-hidden="true">/</span>
            <button type="button" class="unit-toggle-btn" data-unit-system="imperial" aria-pressed="false">Imperial (&deg;F)</button>
        </span>
    </footer>
    @if(shell.demoMode())
        <footer class="site-footer-demo">Demo site, data resets every ${shell.demoResetMinutes()} minutes</footer>
    @endif
</main>
</body>
</html>
