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
@import forked.views.RecipeViewModels.RecipeDetailModel
@param RecipeDetailModel detail
@param boolean canEdit

!{Recipe recipe = detail.recipe();}

<div class="sheet-topbar">
    <a class="back-link"
       href="/"
       hx-get="/"
       hx-target="#notebook-shell"
       hx-swap="outerHTML"
       hx-push-url="true">&larr; To all recipes</a>

    <div class="sheet-actions">
        <button type="button"
                class="btn btn-sm"
                onclick="window.print()">Print</button>
        @if(canEdit)
            <a class="btn btn-sm"
               href="/recipes/${recipe.routeKey()}/fork"
               hx-get="/recipes/${recipe.routeKey()}/fork"
               hx-target="#notebook-shell"
               hx-swap="outerHTML"
               hx-push-url="true">Fork</a>
            <a class="btn btn-sm"
               href="/recipes/${recipe.routeKey()}/edit"
               hx-get="/recipes/${recipe.routeKey()}/edit"
               hx-target="#notebook-shell"
               hx-swap="outerHTML"
               hx-push-url="true">Edit</a>
            <button type="button"
                    class="btn btn-sm btn-danger"
                    hx-delete="/recipes/${recipe.routeKey()}"
                    hx-target="#notebook-shell"
                    hx-swap="outerHTML"
                    hx-confirm="Delete '${recipe.getName()}'?">Delete</button>
        @endif
    </div>
</div>

<header class="sheet-header">
    <div class="sheet-title-row recipe-title-row">
        <h1 class="sheet-title">${recipe.getName()}</h1>
        @if(recipe.hasVariant())
            <div class="recipe-variant-tag">${recipe.getVariant()}</div>
        @endif
    </div>
</header>

<div class="recipe-flap-layout">
    <aside class="ingredients-flap" aria-label="Ingredients">
        <div class="ingredients-flap-body">
            @template.ingredientsSection(recipe = recipe, targetPortions = detail.targetPortions())
        </div>
    </aside>

    <div class="recipe-main-col">
        @template.preparationSection(recipe = recipe, targetPortions = detail.targetPortions(), oob = false)
    </div>
</div>
