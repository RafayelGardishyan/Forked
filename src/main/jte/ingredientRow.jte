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
        <input class="input ingredient-name-input"
               type="text"
               name="ingredientName"
               autocomplete="off"
               placeholder="Ingredient (e.g. Flour)"
               value="${row.name()}">
        <input class="input"
               type="number"
               name="ingredientAmount"
               placeholder="Amount"
               step="any"
               min="0"
               value="${row.amount()}">
        !{Unit selectedUnit = row.unit() != null ? row.unit() : Unit.GRAMS;}
        <div class="unit-combobox">
            <input type="hidden" name="ingredientUnit" value="${selectedUnit.name()}">
            <input class="input unit-search-input"
                   type="text"
                   autocomplete="off"
                   placeholder="Unit"
                   value="${selectedUnit.displayName()}"
                   data-unit-symbol="${selectedUnit.symbol()}"
                   aria-label="Unit">
        </div>
        <button type="button" class="icon-remove" title="Remove ingredient" aria-label="Remove ingredient" data-remove-row>&times;</button>
    </div>
@endif
