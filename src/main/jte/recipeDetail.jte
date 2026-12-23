<%--
SPDX-License-Identifier: MIT
Copyright (c) 2026 Rafayel Gardishyan

Licensed under the MIT License. See LICENSE in the project root for details.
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
                    hx-confirm="Delete '${recipe.getName()}'? This cannot be undone."
                    data-confirm-title="Delete recipe"
                    data-confirm-label="Delete">Delete</button>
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
