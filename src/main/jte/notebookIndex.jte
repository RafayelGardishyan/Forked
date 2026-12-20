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
@import forked.models.Recipe
@import forked.views.RecipeViewModels.IndexEntryGroup
@import forked.views.RecipeViewModels.IndexViewModel
@import java.util.List
@import java.util.Map
@param IndexViewModel index
@param boolean canEdit
@param String loginPath

<header class="sheet-header">
    <div class="sheet-title-row">
        @if(index.selectedLetter() != null)
            <h1 class="sheet-title">
                <a href="/"
                   hx-get="/"
                   hx-target="#notebook-shell"
                   hx-swap="outerHTML"
                   hx-push-url="true">Recipes</a>
                <span class="letter-crumb">/ ${index.selectedLetter()}</span>
            </h1>
        @else
            <h1 class="sheet-title">Recipes</h1>
        @endif

        @if(canEdit)
            <div class="title-actions">
                @if(loginPath != null && !loginPath.isBlank())
                    <a class="btn btn-ghost" href="${loginPath}">Account</a>
                @endif
                <a class="btn"
                   href="/recipes/new"
                   hx-get="/recipes/new"
                   hx-target="#notebook-shell"
                   hx-swap="outerHTML"
                   hx-push-url="true">+ New Recipe</a>
            </div>
        @endif
    </div>
</header>

@if(index.recipes().isEmpty())
    <div class="empty-index">
        @if(index.selectedLetter() != null)
            <p>No recipes filed under <strong>${index.selectedLetter()}</strong>.</p>
            <p>
                <a class="text-link"
                   href="/"
                   hx-get="/"
                   hx-target="#notebook-shell"
                   hx-swap="outerHTML"
                   hx-push-url="true">View full index</a>
            </p>
        @else
            <p>This recipe notebook is empty.</p>
        @endif
    </div>
@else
    <div class="index-directory">
        @for(Map.Entry<Character, List<IndexEntryGroup>> letterGroup : index.groupedByLetter().entrySet())
            <section class="index-group" id="letter-${letterGroup.getKey()}">
                <h2 class="index-letter">${letterGroup.getKey()}</h2>
                <ul class="index-list">
                    @for(IndexEntryGroup entry : letterGroup.getValue())
                        @if(entry.isNested())
                            <li class="index-item index-item-group">
                                <div class="index-group-title">${entry.title()}</div>
                                <ul class="index-sublist">
                                    @for(Recipe variant : entry.variants())
                                        <li class="index-subitem">
                                            <a class="index-sublink"
                                               href="/recipes/${variant.routeKey()}"
                                               hx-get="/recipes/${variant.routeKey()}"
                                               hx-target="#notebook-shell"
                                               hx-swap="outerHTML"
                                               hx-push-url="true">${variant.displayVariant()}</a>
                                        </li>
                                    @endfor
                                </ul>
                            </li>
                        @else
                            !{Recipe recipe = entry.singleRecipe();}
                            <li class="index-item">
                                <a class="index-link"
                                   href="/recipes/${recipe.routeKey()}"
                                   hx-get="/recipes/${recipe.routeKey()}"
                                   hx-target="#notebook-shell"
                                   hx-swap="outerHTML"
                                   hx-push-url="true">${recipe.getName()}</a>
                            </li>
                        @endif
                    @endfor
                </ul>
            </section>
        @endfor
    </div>
@endif
