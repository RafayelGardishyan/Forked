<%--
SPDX-License-Identifier: MIT
Copyright (c) 2026 Rafayel Gardishyan

Licensed under the MIT License. See LICENSE in the project root for details.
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
                        @if(item.hasAmountText())
                            <span class="ingredient-qty ingredient-qty--text">${item.getAmountText()}</span>
                        @elseif(item.getAmount() != null)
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
