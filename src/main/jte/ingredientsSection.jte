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
@import forked.models.IngredientItem
@import forked.models.Recipe
@import forked.views.TextFormat
@param Recipe recipe
@param int targetPortions

!{int basePortions = recipe.effectiveBasePortions();}
!{Recipe.PortionType portionType = recipe.effectivePortionType();}

<div id="ingredients-${recipe.getId()}" data-base-portions="${basePortions}">
    <div class="ingredients-header">
        <h2 class="section-heading">Ingredients</h2>

        <div class="portion-control">
            <div class="portion-bar">
                <button type="button"
                        class="portion-btn"
                        aria-label="Decrease portions"
                        disabled="${targetPortions <= 1}"
                        hx-get="/recipes/${recipe.routeKey()}/ingredients?portions=${Math.max(1, targetPortions - 1)}"
                        hx-target="#ingredients-${recipe.getId()}"
                        hx-swap="outerHTML">&minus;</button>
                <span class="portion-count"
                      data-yield-scrub
                      data-recipe-key="${recipe.routeKey()}"
                      data-recipe-id="${recipe.getId()}"
                      data-portions="${targetPortions}"
                      data-singular="${portionType.labelFor(1)}"
                      data-plural="${portionType.labelFor(2)}"
                      title="Drag left or right to adjust yield">${targetPortions} ${portionType.labelFor(targetPortions)}</span>
                <button type="button"
                        class="portion-btn"
                        aria-label="Increase portions"
                        hx-get="/recipes/${recipe.routeKey()}/ingredients?portions=${targetPortions + 1}"
                        hx-target="#ingredients-${recipe.getId()}"
                        hx-swap="outerHTML">+</button>
            </div>
            @if(targetPortions != basePortions)
                <button type="button"
                        class="portion-reset"
                        hx-get="/recipes/${recipe.routeKey()}/ingredients?portions=${basePortions}"
                        hx-target="#ingredients-${recipe.getId()}"
                        hx-swap="outerHTML">reset to ${basePortions}</button>
            @endif
        </div>
    </div>

    @if(recipe.getIngredientItems().isEmpty())
        <p class="muted-note">No ingredients listed.</p>
    @else
        <ul class="ingredient-list">
            @for(IngredientItem item : recipe.getIngredientItems())
                @if(item.isSectionHeader())
                    <li class="ingredient-section-heading">${item.getName()}</li>
                @else
                    !{String amt = item.formattedScaledAmount(basePortions, targetPortions);}
                    <li class="ingredient-item">
                        <span>${TextFormat.titleCase(item.getName())}</span>
                        @if(item.getAmount() != null)
                            <span class="ingredient-qty"
                                  data-base-amount="${item.formattedAmount()}"
                                  data-unit-singular="${item.getUnit() != null ? item.getUnit().singularSymbol() : ""}"
                                  data-unit-plural="${item.getUnit() != null ? item.getUnit().symbol() : ""}">
                                ${amt}
                                ${item.getUnit() != null ? item.getUnit().symbolFor(amt) : ""}
                            </span>
                        @endif
                    </li>
                @endif
            @endfor
        </ul>
    @endif
</div>
