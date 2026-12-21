<%--
SPDX-License-Identifier: MIT
Copyright (c) 2026 Rafayel Gardishyan

Licensed under the MIT License. See LICENSE in the project root for details.
--%>
@param String siteTitle
@param String footerText
@param String footerUrl

<!DOCTYPE html>
<html lang="en">
<head>
    <meta charset="UTF-8">
    <meta name="viewport" content="width=device-width, initial-scale=1.0">
    <title>404 | ${siteTitle}</title>
    <link rel="icon" type="image/svg+xml" href="/favicon.svg">
    <link rel="icon" href="/favicon.ico" sizes="any">
    <link rel="apple-touch-icon" href="/apple-touch-icon.png">
    <link rel="preconnect" href="https://fonts.googleapis.com">
    <link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
    <link href="https://fonts.googleapis.com/css2?family=PT+Serif:ital,wght@0,400;0,700;1,400&family=Roboto:wght@400;500;600;700&display=swap" rel="stylesheet">
    <link rel="stylesheet" href="/styles.css?v=21">
</head>
<body>
<main class="desk auth-desk">
    <section class="notebook-sheet auth-sheet not-found-sheet">
        <img class="not-found-logo" src="/logo.svg" alt="Forked">
        <h1 class="sheet-title not-found-title">404</h1>
        <div class="not-found-rule"></div>
        <p class="not-found-message">Oops, someone ate this page</p>
        <div class="not-found-actions">
            <a class="btn btn-primary" href="/">&larr; To all recipes</a>
        </div>
    </section>
    <footer class="site-footer">
        <span>
            @if(footerText != null && !footerText.isEmpty())
                @if(footerUrl != null && !footerUrl.isEmpty())
                    &copy; <a href="${footerUrl}">${footerText}</a> ${java.time.Year.now().getValue()}
                @else
                    &copy; ${footerText} ${java.time.Year.now().getValue()}
                @endif
            @else
                Created with ❤️ by <a href="https://rafayel.dev/">Rafayel Gardishyan</a>
            @endif
        </span>
    </footer>
</main>
</body>
</html>
