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
@import forked.models.StepItem
@import forked.views.StepTokenizer
@import forked.views.StepTokenizer.StepSegment
@param Recipe recipe
@param int targetPortions
@param boolean oob

!{int basePortions = recipe.effectiveBasePortions();}
!{boolean startsWithSection = !recipe.getStepItems().isEmpty() && recipe.getStepItems().getFirst().isSectionHeader();}

@if(oob)
    <div id="preparation-${recipe.getId()}" hx-swap-oob="outerHTML">
        @if(!startsWithSection)
            <h2 class="section-heading">Preparation</h2>
        @endif
        @if(recipe.getStepItems().isEmpty())
            <p class="muted-note">No steps recorded.</p>
        @else
            <div class="preparation-flow">
                @for(StepItem step : recipe.getStepItems())
                    @if(step.isSectionHeader())
                        <h3 class="prep-section-heading">${step.getText()}</h3>
                    @elseif(step.isUnnumbered())
                        <p class="prep-paragraph">@for(StepSegment seg : StepTokenizer.tokenize(step.getText(), recipe.getIngredientItems(), basePortions, targetPortions))@if(seg.isIngredient())<span class="ingredient-mention" tabindex="0" data-amount="${seg.amountTooltip()}">${seg.text()}</span>@elseif(seg.isMeasure())<span class="measure-token">${seg.text()}</span>@else${seg.text()}@endif@endfor</p>
                    @else
                        <div class="prep-step">
                            <span class="prep-step-num" aria-hidden="true"></span>
                            <div class="prep-step-body">@for(StepSegment seg : StepTokenizer.tokenize(step.getText(), recipe.getIngredientItems(), basePortions, targetPortions))@if(seg.isIngredient())<span class="ingredient-mention" tabindex="0" data-amount="${seg.amountTooltip()}">${seg.text()}</span>@elseif(seg.isMeasure())<span class="measure-token">${seg.text()}</span>@else${seg.text()}@endif@endfor</div>
                        </div>
                    @endif
                @endfor
            </div>
        @endif
    </div>
@else
    <div id="preparation-${recipe.getId()}">
        @if(!startsWithSection)
            <h2 class="section-heading">Preparation</h2>
        @endif
        @if(recipe.getStepItems().isEmpty())
            <p class="muted-note">No steps recorded.</p>
        @else
            <div class="preparation-flow">
                @for(StepItem step : recipe.getStepItems())
                    @if(step.isSectionHeader())
                        <h3 class="prep-section-heading">${step.getText()}</h3>
                    @elseif(step.isUnnumbered())
                        <p class="prep-paragraph">@for(StepSegment seg : StepTokenizer.tokenize(step.getText(), recipe.getIngredientItems(), basePortions, targetPortions))@if(seg.isIngredient())<span class="ingredient-mention" tabindex="0" data-amount="${seg.amountTooltip()}">${seg.text()}</span>@elseif(seg.isMeasure())<span class="measure-token">${seg.text()}</span>@else${seg.text()}@endif@endfor</p>
                    @else
                        <div class="prep-step">
                            <span class="prep-step-num" aria-hidden="true"></span>
                            <div class="prep-step-body">@for(StepSegment seg : StepTokenizer.tokenize(step.getText(), recipe.getIngredientItems(), basePortions, targetPortions))@if(seg.isIngredient())<span class="ingredient-mention" tabindex="0" data-amount="${seg.amountTooltip()}">${seg.text()}</span>@elseif(seg.isMeasure())<span class="measure-token">${seg.text()}</span>@else${seg.text()}@endif@endfor</div>
                        </div>
                    @endif
                @endfor
            </div>
        @endif
    </div>
@endif
