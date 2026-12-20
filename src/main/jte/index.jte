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
@import forked.views.RecipeViewModels.NotebookShellModel
@param NotebookShellModel shell

<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>${shell.pageTitle()}</title>
    <link rel="preconnect" href="https://fonts.googleapis.com">
    <link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
    <link href="https://fonts.googleapis.com/css2?family=PT+Serif:ital,wght@0,400;0,700;1,400&family=Roboto:wght@400;500;600;700&display=swap" rel="stylesheet">
    <link rel="stylesheet" href="/styles.css?v=14">
    <script src="https://unpkg.com/htmx.org@2.0.4" defer></script>
    <script src="/unit-converter.js?v=1" defer></script>
    <script src="/editor-mentions.js?v=11" defer></script>
</head>
<body>
<main class="desk">
    @if(shell.demoMode())
        <div class="demo-banner" role="status">
            <strong>Live Demo</strong> &middot; Feel free to add, edit, fork, or delete recipes. Data resets every ${shell.demoResetMinutes()} minutes.
        </div>
    @endif
    @template.notebookShell(shell = shell)
    <footer class="site-footer">
        <span>
            @if(!shell.footerText().isEmpty())
                @if(!shell.footerUrl().isEmpty())
                    &copy; <a href="${shell.footerUrl()}">${shell.footerText()}</a> ${java.time.Year.now().getValue()} &middot;
                @else
                    &copy; ${shell.footerText()} ${java.time.Year.now().getValue()} &middot;
                @endif
            @endif
            Created with ❤️ by <a href="https://rafayel.dev/">Rafayel Gardishyan</a>
        </span>
        <span class="unit-toggle" role="group" aria-label="Measurement units">
            <button type="button" class="unit-toggle-btn is-active" data-unit-system="metric" aria-pressed="true">Metric (&deg;C)</button>
            <span class="unit-toggle-slash" aria-hidden="true">/</span>
            <button type="button" class="unit-toggle-btn" data-unit-system="imperial" aria-pressed="false">Imperial (&deg;F)</button>
        </span>
    </footer>
</main>
</body>
</html>
