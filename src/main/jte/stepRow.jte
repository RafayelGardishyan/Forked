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
@import forked.views.RecipeViewModels.StepFormRow
@param StepFormRow row

@if(row.sectionHeader())
    <div class="form-row section-divider-row step-section-row" data-sortable-row>
        <button type="button" class="drag-handle" title="Drag to reorder" aria-label="Drag to reorder">&#8942;&#8942;</button>
        <input type="hidden" name="stepRowType" value="SECTION">
        <input class="section-title-input"
               type="text"
               name="stepInstruction"
               placeholder="Section title (e.g. Make the batter)"
               value="${row.text()}">
        <button type="button" class="icon-remove" title="Remove section" aria-label="Remove section" data-remove-row>&times;</button>
    </div>
@else
    <div class="form-row step-row step-item-row${row.unnumbered() ? " is-paragraph" : ""}" data-sortable-row>
        <button type="button" class="drag-handle" title="Drag to reorder" aria-label="Drag to reorder">&#8942;&#8942;</button>
        <button type="button"
                class="step-number-toggle"
                data-toggle-step-number
                title="${row.unnumbered() ? "Unnumbered paragraph (click to number as step)" : "Numbered step (click to toggle unnumbered paragraph)"}"
                aria-label="Toggle step numbering"></button>
        <input type="hidden" name="stepRowType" value="${row.rowType()}">
        <input type="hidden" name="stepInstruction" value="${row.text()}">
        <div class="step-rich-editor"
             contenteditable="true"
             role="textbox"
             aria-multiline="true"
             data-placeholder="${row.unnumbered() ? "Write a note or paragraph (type @ to insert an ingredient)..." : "Write this step (type @ to insert an ingredient)..."}">${row.text()}</div>
        <button type="button" class="icon-remove" title="Remove step" aria-label="Remove step" data-remove-row>&times;</button>
    </div>
@endif
