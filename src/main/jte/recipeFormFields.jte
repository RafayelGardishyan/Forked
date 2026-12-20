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
@import forked.views.RecipeViewModels.IngredientFormRow
@import forked.views.RecipeViewModels.RecipeFormModel
@import forked.views.RecipeViewModels.StepFormRow
@param RecipeFormModel form

!{String formKey = form.id() != null ? String.valueOf(form.id()) : "new";}

@if(form.isFork())
    <input type="hidden" name="isFork" value="true">
    @if(form.forkedFromSlug() != null)
        <input type="hidden" name="forkedFromSlug" value="${form.forkedFromSlug()}">
    @endif
@endif

@if(form.errorMessage() != null && !form.errorMessage().isBlank())
    <div class="alert-error" role="alert">${form.errorMessage()}</div>
@endif

<div class="field-rows">
    <div class="field-row-main">
        <div class="field">
            <label for="recipe-name-${formKey}">Recipe name</label>
            <input class="input"
                   id="recipe-name-${formKey}"
                   type="text"
                   name="name"
                   required
                   placeholder="e.g. Granola Bars"
                   value="${form.name()}">
        </div>
        <div class="field">
            <label for="recipe-variant-${formKey}">Variant</label>
            <input class="input"
                   id="recipe-variant-${formKey}"
                   type="text"
                   name="variant"
                   autofocus="${form.isFork()}"
                   placeholder="e.g. Sugarfree, with banana"
                   value="${form.variant() != null ? form.variant() : ""}">
        </div>
    </div>

    <div class="field-row-yield">
        <div class="field">
            <label for="base-portions-${formKey}">Base yield</label>
            <input class="input"
                   id="base-portions-${formKey}"
                   type="number"
                   name="basePortions"
                   min="1"
                   required
                   value="${form.basePortions()}">
        </div>
        <div class="field">
            <label for="portion-type-${formKey}">Yield unit</label>
            <select class="select"
                    id="portion-type-${formKey}"
                    name="portionType">
                @for(Recipe.PortionType pt : Recipe.PortionType.values())
                    @if(pt == form.portionType())
                        <option value="${pt.name()}" selected>${pt.labelFor(2)}</option>
                    @else
                        <option value="${pt.name()}">${pt.labelFor(2)}</option>
                    @endif
                @endfor
            </select>
        </div>
    </div>
</div>

<div class="form-section">
    <div class="form-section-header">
        <span class="section-label" style="margin:0;">Ingredients</span>
        <div class="section-btn-group">
            <button type="button"
                    class="btn btn-sm"
                    hx-get="/recipes/form/ingredient-section-row"
                    hx-target="#ingredients-rows-${formKey}"
                    hx-swap="beforeend">+ Section</button>
            <button type="button"
                    class="btn btn-sm"
                    hx-get="/recipes/form/ingredient-row"
                    hx-target="#ingredients-rows-${formKey}"
                    hx-swap="beforeend">+ Ingredient</button>
        </div>
    </div>
    <div class="rows-stack" id="ingredients-rows-${formKey}" data-sortable-list>
        @for(IngredientFormRow row : form.ingredients())
            @template.ingredientRow(row = row)
        @endfor
    </div>
</div>

<div class="form-section">
    <div class="form-section-header">
        <span class="section-label" style="margin:0;">Preparation <span class="field-hint">(click a step number to toggle plain paragraph)</span></span>
        <div class="section-btn-group">
            <button type="button"
                    class="btn btn-sm"
                    hx-get="/recipes/form/step-section-row"
                    hx-target="#steps-rows-${formKey}"
                    hx-swap="beforeend">+ Section</button>
            <button type="button"
                    class="btn btn-sm"
                    hx-get="/recipes/form/step-row"
                    hx-target="#steps-rows-${formKey}"
                    hx-swap="beforeend">+ Step</button>
        </div>
    </div>
    <div class="rows-stack steps-editor-stack" id="steps-rows-${formKey}" data-sortable-list>
        @for(StepFormRow step : form.steps())
            @template.stepRow(row = step)
        @endfor
    </div>
</div>
