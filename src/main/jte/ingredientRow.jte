<%--
SPDX-License-Identifier: MIT
Copyright (c) 2026 Rafayel Gardishyan

Licensed under the MIT License. See LICENSE in the project root for details.
--%>
@import forked.models.Unit
@import forked.views.RecipeViewModels.IngredientFormRow
@param IngredientFormRow row

@if(row.sectionHeader())
    <div class="form-row section-divider-row ingredient-section-row" data-sortable-row>
        <button type="button" class="drag-handle" title="Drag to reorder" aria-label="Drag to reorder">&#8942;&#8942;</button>
        <input type="hidden" name="ingredientRowType" value="SECTION">
        <input class="section-title-input"
               type="text"
               name="ingredientName"
               placeholder="Section title (e.g. For the dough)"
               value="${row.name()}">
        <input type="hidden" name="ingredientAmount" value="">
        <input type="hidden" name="ingredientUnit" value="GRAMS">
        <button type="button" class="icon-remove" title="Remove section" aria-label="Remove section" data-remove-row>&times;</button>
    </div>
@else
    <div class="form-row ingredient-row" data-sortable-row>
        <button type="button" class="drag-handle" title="Drag to reorder" aria-label="Drag to reorder">&#8942;&#8942;</button>
        <input type="hidden" name="ingredientRowType" value="ITEM">
        !{Unit selectedUnit = row.unit() != null ? row.unit() : Unit.GRAMS;}
        !{boolean isTextUnit = selectedUnit.isText();}
        <input class="input ingredient-name-input"
               type="text"
               name="ingredientName"
               autocomplete="off"
               placeholder="Ingredient (e.g. Flour)"
               value="${row.name()}">
        <div class="ingredient-qty-group">
            @if(isTextUnit)
                <input class="ingredient-amount-input"
                       type="text"
                       name="ingredientAmount"
                       placeholder="e.g. to taste"
                       value="${row.amount()}">
            @else
                <input class="ingredient-amount-input"
                       type="number"
                       name="ingredientAmount"
                       placeholder="Amount"
                       step="any"
                       min="0"
                       value="${row.amount()}">
            @endif
            <div class="unit-combobox">
                <input type="hidden" name="ingredientUnit" value="${selectedUnit.name()}">
                <input class="unit-search-input"
                       type="text"
                       autocomplete="off"
                       placeholder="Unit"
                       value="${selectedUnit.inputLabel()}"
                       data-unit-symbol="${selectedUnit.symbol()}"
                       aria-label="Unit">
            </div>
        </div>
        <button type="button" class="icon-remove" title="Remove ingredient" aria-label="Remove ingredient" data-remove-row>&times;</button>
    </div>
@endif
