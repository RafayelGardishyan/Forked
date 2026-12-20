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
@import forked.views.RecipeViewModels.RecipeFormModel
@param RecipeFormModel form

!{String returnSlug = form.returnSlug();}

<div class="sheet-topbar">
    @if(returnSlug != null)
        <a class="back-link"
           href="/recipes/${returnSlug}"
           hx-get="/recipes/${returnSlug}"
           hx-target="#notebook-shell"
           hx-swap="outerHTML"
           hx-push-url="true">&larr; Back to recipe</a>
    @else
        <a class="back-link"
           href="/"
           hx-get="/"
           hx-target="#notebook-shell"
           hx-swap="outerHTML"
           hx-push-url="true">&larr; To all recipes</a>
    @endif
</div>

<header class="sheet-header">
    <h1 class="sheet-title">${form.formHeading()}</h1>
</header>

@if(form.isEdit())
    <form hx-put="/recipes/${form.editKey()}"
          hx-target="#notebook-shell"
          hx-swap="outerHTML">
        @template.recipeFormFields(form = form)
        <div class="form-footer">
            <a class="btn btn-ghost"
               href="/recipes/${form.editKey()}"
               hx-get="/recipes/${form.editKey()}"
               hx-target="#notebook-shell"
               hx-swap="outerHTML"
               hx-push-url="true">Cancel</a>
            <button type="submit" class="btn btn-primary">Save Recipe</button>
        </div>
    </form>
@else
    <form hx-post="/recipes"
          hx-target="#notebook-shell"
          hx-swap="outerHTML">
        @template.recipeFormFields(form = form)
        <div class="form-footer">
            @if(returnSlug != null)
                <a class="btn btn-ghost"
                   href="/recipes/${returnSlug}"
                   hx-get="/recipes/${returnSlug}"
                   hx-target="#notebook-shell"
                   hx-swap="outerHTML"
                   hx-push-url="true">Cancel</a>
            @else
                <a class="btn btn-ghost"
                   href="/"
                   hx-get="/"
                   hx-target="#notebook-shell"
                   hx-swap="outerHTML"
                   hx-push-url="true">Cancel</a>
            @endif
            <button type="submit" class="btn btn-primary">${form.isFork() ? "Save Fork" : "Create Recipe"}</button>
        </div>
    </form>
@endif
