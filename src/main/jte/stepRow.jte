<%--
SPDX-License-Identifier: MIT
Copyright (c) 2026 Rafayel Gardishyan

Licensed under the MIT License. See LICENSE in the project root for details.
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
