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
@import forked.views.RecipeViewModels
@import forked.views.RecipeViewModels.NotebookShellModel
@import forked.views.RecipeViewModels.ViewKind
@param NotebookShellModel shell

<div class="notebook notebook--${shell.kind().name().toLowerCase()}" id="notebook-shell">
    <div class="notebook-spread">
        <section class="notebook-sheet">
            @if(shell.kind() == ViewKind.INDEX)
                @template.notebookIndex(index = shell.indexView(), canEdit = shell.canEdit(), loginPath = shell.loginPath())
            @elseif(shell.kind() == ViewKind.DETAIL)
                @template.recipeDetail(detail = shell.detailView(), canEdit = shell.canEdit())
            @elseif(shell.kind() == ViewKind.FORM)
                @template.recipeForm(form = shell.formView())
            @endif
        </section>

        <nav class="tab-rail" aria-label="Alphabetical index tabs">
            @for(char letter : RecipeViewModels.ALPHABET)
                !{boolean isActive = shell.activeLetter() != null && shell.activeLetter() == letter;}
                !{boolean hasEntries = shell.populatedLetters().contains(letter);}
                !{boolean toggleOff = shell.kind() == ViewKind.INDEX && isActive;}
                !{String targetHref = toggleOff ? "/" : "/?letter=" + letter;}
                !{String tabClasses = "index-tab" + (isActive ? " is-active" : "") + (hasEntries ? " has-entries" : " is-empty");}
                <a class="${tabClasses}"
                   href="${targetHref}"
                   hx-get="${targetHref}"
                   hx-target="#notebook-shell"
                   hx-swap="outerHTML"
                   hx-push-url="true"
                   title="${toggleOff ? "Show all recipes" : "Letter " + letter}">${letter}</a>
            @endfor
        </nav>
    </div>

    <style>$unsafe{shell.printPageStyle()}</style>
    <footer class="print-footer">
        @if(!shell.footerText().isEmpty())
            @if(!shell.footerUrl().isEmpty())
                <span>&copy; <a href="${shell.footerUrl()}">${shell.footerText()}</a> ${java.time.Year.now().getValue()}</span>
            @else
                <span>&copy; ${shell.footerText()} ${java.time.Year.now().getValue()}</span>
            @endif
        @else
            <span>Created with ❤️ by <a href="https://rafayel.dev/">Rafayel Gardishyan</a></span>
        @endif
        @if(!shell.publicBaseUrl().isEmpty())
            <a href="${shell.publicPageUrl()}">${shell.publicPageDisplayUrl()}</a>
        @endif
    </footer>
</div>
