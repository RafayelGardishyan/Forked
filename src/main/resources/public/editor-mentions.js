/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

/**
 * Interactive notebook behaviors:
 * - Rich contenteditable step editor with live @ingredient highlight and autocomplete
 * - Global ingredient autocomplete with automatic default-unit selection
 * - Drag-and-drop row/section reordering and numbered-step / paragraph toggling
 * - Horizontal pointer-drag yield scrubbing on recipe pages
 */
(function () {
    "use strict";

    let menuEl = null;
    let menuMode = null; // "step-mention" | "global-ingredient"
    let activeTarget = null;
    let activeTrigger = null;
    let activeItems = [];
    let selectedIndex = 0;

    let globalIngredientsCache = [];
    let globalFetchInFlight = false;

    function ensureMenu() {
        if (!menuEl) {
            menuEl = document.createElement("div");
            menuEl.className = "mention-menu";
            menuEl.setAttribute("role", "listbox");
            menuEl.hidden = true;
            document.body.appendChild(menuEl);
        }
        return menuEl;
    }

    function closeMenu() {
        if (menuEl) {
            menuEl.hidden = true;
            menuEl.innerHTML = "";
        }
        menuMode = null;
        activeTarget = null;
        activeTrigger = null;
        activeItems = [];
        selectedIndex = 0;
    }

    function loadGlobalIngredients(force) {
        if (globalFetchInFlight) {
            return;
        }
        if (!force && globalIngredientsCache.length > 0) {
            return;
        }
        globalFetchInFlight = true;
        fetch("/internal/ingredients", { headers: { Accept: "application/json" } })
            .then((r) => (r.ok ? r.json() : []))
            .then((data) => {
                if (Array.isArray(data)) {
                    globalIngredientsCache = data;
                }
            })
            .catch(() => {})
            .finally(() => {
                globalFetchInFlight = false;
            });
    }

    const UNIT_CATALOG = [
        { value: "GRAMS", symbol: "g", label: "Grams (g)", aliases: ["g", "gr", "gram", "grams"] },
        { value: "KILOGRAMS", symbol: "kg", label: "Kilograms (kg)", aliases: ["kg", "kilo", "kilogram", "kilograms"] },
        { value: "MILLILITERS", symbol: "ml", label: "Milliliters (ml)", aliases: ["ml", "milliliter", "milliliters", "millilitre", "millilitres"] },
        { value: "CENTILITERS", symbol: "cl", label: "Centiliters (cl)", aliases: ["cl", "centiliter", "centiliters"] },
        { value: "DECILITERS", symbol: "dl", label: "Deciliters (dl)", aliases: ["dl", "deciliter", "deciliters"] },
        { value: "LITERS", symbol: "L", label: "Liters (L)", aliases: ["l", "liter", "liters", "litre", "litres"] },
        { value: "OUNCES", symbol: "oz", label: "Ounces (oz)", aliases: ["oz", "ounce", "ounces"] },
        { value: "POUNDS", symbol: "lb", label: "Pounds (lb)", aliases: ["lb", "lbs", "pound", "pounds"] },
        { value: "FLUID_OUNCES", symbol: "fl oz", label: "Fluid ounces (fl oz)", aliases: ["fl oz", "floz", "fluid ounce", "fluid ounces"] },
        { value: "CUPS", symbol: "cups", label: "Cups", aliases: ["cup", "cups", "c"] },
        { value: "PINTS", symbol: "pt", label: "Pints (pt)", aliases: ["pt", "pint", "pints"] },
        { value: "QUARTS", symbol: "qt", label: "Quarts (qt)", aliases: ["qt", "quart", "quarts"] },
        { value: "GALLONS", symbol: "gal", label: "Gallons (gal)", aliases: ["gal", "gallon", "gallons"] },
        { value: "TEASPOONS", symbol: "tsp", label: "Teaspoons (tsp)", aliases: ["tsp", "teaspoon", "teaspoons"] },
        { value: "TABLESPOONS", symbol: "tbsp", label: "Tablespoons (tbsp)", aliases: ["tbsp", "tbs", "tablespoon", "tablespoons"] },
        { value: "PINCHES", symbol: "pinches", label: "Pinch", aliases: ["pinch", "pinches"] },
        { value: "PIECES", symbol: "pcs", label: "Pieces (pcs)", aliases: ["pc", "pcs", "piece", "pieces"] },
        { value: "CLOVES", symbol: "cloves", label: "Cloves", aliases: ["clove", "cloves"] },
        { value: "SLICES", symbol: "slices", label: "Slices", aliases: ["slice", "slices"] },
        { value: "SPRIGS", symbol: "sprigs", label: "Sprigs", aliases: ["sprig", "sprigs"] },
        { value: "BUNCHES", symbol: "bunches", label: "Bunch", aliases: ["bunch", "bunches"] },
        { value: "LEAVES", symbol: "leaves", label: "Leaves", aliases: ["leaf", "leaves"] },
        { value: "CANS", symbol: "cans", label: "Cans", aliases: ["can", "cans"] },
        { value: "PACKETS", symbol: "packets", label: "Packets", aliases: ["packet", "packets", "pack", "packs"] },
        { value: "DROPS", symbol: "drops", label: "Drops", aliases: ["drop", "drops"] },
        { value: "TEXT", symbol: "", label: "Text (e.g. to taste)", inputLabel: "Text", aliases: ["text", "custom", "note", "to taste", "taste", "as needed", "free", "none", "qb"] }
    ];

    let measureCanvas = null;

    function syncUnitInputWidth(input) {
        if (!input) {
            return;
        }
        const text = (input.value || input.placeholder || "Unit").trim() || "Unit";
        if (!measureCanvas) {
            measureCanvas = document.createElement("canvas");
        }
        const ctx = measureCanvas.getContext("2d");
        let textWidth = text.length * 7;
        if (ctx) {
            const style = window.getComputedStyle(input);
            const font = style.font || (style.fontSize + " " + style.fontFamily);
            ctx.font = font;
            textWidth = ctx.measureText(text).width;
        }
        // Account for left padding (6px), right padding + chevron (24px), and subtle breathing room
        const target = Math.max(54, Math.min(152, Math.ceil(textWidth + 32)));
        input.style.width = target + "px";
    }

    function findUnitByEnum(enumName) {
        return UNIT_CATALOG.find((u) => u.value === enumName) || null;
    }

    function syncAmountInputMode(row, enumName) {
        if (!row) {
            return;
        }
        const amtInput = row.querySelector('input[name="ingredientAmount"]');
        if (!amtInput) {
            return;
        }
        const isText = enumName === "TEXT";
        if (isText) {
            if (amtInput.type !== "text") {
                amtInput.type = "text";
            }
            amtInput.removeAttribute("step");
            amtInput.removeAttribute("min");
            amtInput.placeholder = "e.g. to taste";
        } else {
            const currentVal = (amtInput.value || "").trim();
            if (currentVal && Number.isNaN(Number(currentVal.replace(",", ".")))) {
                amtInput.value = "";
            }
            if (amtInput.type !== "number") {
                amtInput.type = "number";
            }
            amtInput.setAttribute("step", "any");
            amtInput.setAttribute("min", "0");
            amtInput.placeholder = "Amount";
        }
    }

    function setRowUnit(row, enumName) {
        if (!row || !enumName) {
            return;
        }
        const unitObj = findUnitByEnum(enumName);
        const resolvedEnum = unitObj ? unitObj.value : enumName;
        const hiddenInput = row.querySelector('input[name="ingredientUnit"]');
        const searchInput = row.querySelector(".unit-search-input");
        const selectEl = row.querySelector('select[name="ingredientUnit"]');
        if (hiddenInput) {
            hiddenInput.value = resolvedEnum;
        }
        if (searchInput && unitObj) {
            searchInput.value = unitObj.inputLabel || unitObj.label;
            searchInput.dataset.unitSymbol = unitObj.symbol;
            syncUnitInputWidth(searchInput);
        }
        if (selectEl) {
            selectEl.value = resolvedEnum;
        }
        syncAmountInputMode(row, resolvedEnum);
    }

    function getUnitSymbolForRow(row) {
        if (!row) {
            return "";
        }
        const hiddenInput = row.querySelector('input[name="ingredientUnit"]');
        if (hiddenInput && hiddenInput.value === "TEXT") {
            return "";
        }
        const searchInput = row.querySelector(".unit-search-input");
        if (searchInput && searchInput.dataset && "unitSymbol" in searchInput.dataset) {
            return searchInput.dataset.unitSymbol;
        }
        if (hiddenInput) {
            const unitObj = findUnitByEnum(hiddenInput.value);
            if (unitObj) {
                return unitObj.symbol;
            }
        }
        const unitSelect = row.querySelector('select[name="ingredientUnit"]');
        if (unitSelect) {
            const selectedOpt = unitSelect.options[unitSelect.selectedIndex];
            if (selectedOpt && selectedOpt.dataset && selectedOpt.dataset.symbol) {
                return selectedOpt.dataset.symbol;
            }
        }
        return "";
    }

    function collectFormIngredients(el) {
        const form = el.closest("form");
        if (!form) {
            return [];
        }
        const grouped = new Map();
        let currentSection = null;
        const rows = form.querySelectorAll(".ingredient-row, .ingredient-section-row");
        rows.forEach((row) => {
            if (row.classList.contains("ingredient-section-row")) {
                const secInput = row.querySelector('input[name="ingredientName"]');
                const title = secInput ? secInput.value.trim() : "";
                if (title) {
                    currentSection = title;
                }
                return;
            }
            const nameInput = row.querySelector('input[name="ingredientName"]');
            if (!nameInput) {
                return;
            }
            const name = nameInput.value.trim();
            if (!name) {
                return;
            }
            const amtInput = row.querySelector('input[name="ingredientAmount"]');
            const amt = amtInput ? amtInput.value.trim() : "";
            const unit = getUnitSymbolForRow(row);
            const singleMeta = amt ? (unit ? amt + " " + unit : amt) : "";

            const key = name.toLowerCase();
            if (!grouped.has(key)) {
                grouped.set(key, { name, entries: [] });
            }
            grouped.get(key).entries.push({ meta: singleMeta, section: currentSection });
        });

        const result = [];
        grouped.forEach((group) => {
            let meta = "";
            if (group.entries.length === 1) {
                meta = group.entries[0].meta;
            } else {
                meta = group.entries
                    .filter((e) => e.meta)
                    .map((e) => (e.section ? e.meta + " (" + e.section + ")" : e.meta))
                    .join(" · ");
            }
            result.push({ name: group.name, meta });
        });
        return result;
    }

    /* ---------------- Rich Step Editor (contenteditable) ---------------- */

    function readEditorPlainText(editor) {
        let out = "";
        function walk(node) {
            if (node.nodeType === Node.TEXT_NODE) {
                out += node.nodeValue;
            } else if (node.nodeType === Node.ELEMENT_NODE) {
                if (node.tagName === "BR") {
                    if (!node.dataset.sentinel) {
                        out += "\n";
                    }
                } else {
                    for (let c = node.firstChild; c; c = c.nextSibling) {
                        walk(c);
                    }
                }
            }
        }
        walk(editor);
        return out.replace(/\u00A0/g, " ");
    }

    function getSelectionOffsets(editor) {
        const sel = window.getSelection();
        if (!sel || sel.rangeCount === 0) {
            return null;
        }
        const range = sel.getRangeAt(0);
        if (!editor.contains(range.startContainer) || !editor.contains(range.endContainer)) {
            return null;
        }
        return {
            start: measureOffsetTo(editor, range.startContainer, range.startOffset),
            end: measureOffsetTo(editor, range.endContainer, range.endOffset)
        };
    }

    function measureOffsetTo(root, targetContainer, targetOffset) {
        const probe = document.createRange();
        probe.selectNodeContents(root);
        probe.setEnd(targetContainer, targetOffset);
        const frag = probe.cloneContents();
        let len = 0;
        function walk(node) {
            if (node.nodeType === Node.TEXT_NODE) {
                len += node.nodeValue.length;
            } else if (node.nodeType === Node.ELEMENT_NODE) {
                if (node.tagName === "BR") {
                    if (!node.dataset || !node.dataset.sentinel) {
                        len += 1;
                    }
                } else {
                    for (let c = node.firstChild; c; c = c.nextSibling) {
                        walk(c);
                    }
                }
            }
        }
        for (let c = frag.firstChild; c; c = c.nextSibling) {
            walk(c);
        }
        return len;
    }

    function setSelectionOffsets(editor, start, end) {
        const sel = window.getSelection();
        if (!sel) {
            return;
        }
        const range = document.createRange();
        const startPos = locateTextPosition(editor, start);
        const endPos = start === end ? startPos : locateTextPosition(editor, end);
        range.setStart(startPos.node, startPos.offset);
        range.setEnd(endPos.node, endPos.offset);
        sel.removeAllRanges();
        sel.addRange(range);
    }

    function locateTextPosition(editor, targetOffset) {
        const walker = document.createTreeWalker(editor, NodeFilter.SHOW_TEXT);
        let remaining = Math.max(0, targetOffset);
        let lastText = null;
        let current;
        while ((current = walker.nextNode())) {
            lastText = current;
            const len = current.nodeValue.length;
            if (remaining <= len) {
                return { node: current, offset: remaining };
            }
            remaining -= len;
        }
        if (lastText) {
            return { node: lastText, offset: lastText.nodeValue.length };
        }
        return { node: editor, offset: 0 };
    }

    function escapeHtml(str) {
        return str
            .replace(/&/g, "&amp;")
            .replace(/</g, "&lt;")
            .replace(/>/g, "&gt;")
            .replace(/"/g, "&quot;");
    }

    const MEASURE_RE = /(^|[^\w@.,])(\d+(?:[.,]\d+)?(?:\s?°?[CF])?(?:\s?[-\u2013]\s?|\s+to\s+)\d+(?:[.,]\d+)?\s?°?[CF]\b|\d+(?:[.,]\d+)?\s?°?[CF]\b|\d+(?:[.,]\d+)?(?:(?:\s?[-\u2013]\s?|\s+to\s+)\d+(?:[.,]\d+)?)?\s?(?:[Ss][Ee][Cc](?:[Oo][Nn][Dd])?[Ss]?|[Mm][Ii][Nn](?:[Uu][Tt][Ee])?[Ss]?|[Hh](?:[Oo][Uu])?[Rr][Ss]?|[Dd][Aa][Yy][Ss]?)\b)/g;

    function escapeWithMeasures(str) {
        let out = "";
        let last = 0;
        let m;
        MEASURE_RE.lastIndex = 0;
        while ((m = MEASURE_RE.exec(str)) !== null) {
            const start = m.index + m[1].length;
            out += escapeHtml(str.slice(last, start));
            out += '<span class="measure-token">' + escapeHtml(m[2]) + "</span>";
            last = start + m[2].length;
        }
        return out + escapeHtml(str.slice(last));
    }

    function buildStepCandidates(ingredients) {
        const exactMap = new Map();
        ingredients.forEach((ing) => {
            exactMap.set(ing.name.toLowerCase(), { phrase: ing.name, exact: true, items: [ing] });
        });

        const partialMap = new Map();
        ingredients.forEach((ing) => {
            const words = ing.name.trim().split(/\s+/);
            const phrases = new Set();
            if (words.length > 1) {
                for (let s = 0; s < words.length; s++) {
                    let sub = "";
                    for (let e = s; e < words.length; e++) {
                        if (s === 0 && e === words.length - 1) {
                            continue;
                        }
                        sub = sub ? sub + " " + words[e] : words[e];
                        if (sub.length >= 2) {
                            phrases.add(sub);
                        }
                    }
                }
            }
            const withInflections = new Set(phrases);
            words.forEach((w) => {
                if (w.length >= 3) {
                    if (w.endsWith("s") && !w.endsWith("ss")) {
                        withInflections.add(w.slice(0, -1));
                    } else {
                        withInflections.add(w + "s");
                    }
                }
            });
            withInflections.forEach((p) => {
                const key = p.toLowerCase();
                if (exactMap.has(key)) {
                    return;
                }
                if (!partialMap.has(key)) {
                    partialMap.set(key, []);
                }
                const list = partialMap.get(key);
                if (!list.includes(ing)) {
                    list.push(ing);
                }
            });
        });

        const all = Array.from(exactMap.values());
        partialMap.forEach((items, phrase) => {
            all.push({ phrase, exact: false, items });
        });
        all.sort((a, b) => (b.phrase.length - a.phrase.length) || ((a.exact ? 0 : 1) - (b.exact ? 0 : 1)));
        return all;
    }

    function formatCandidateMeta(items) {
        if (items.length === 1) {
            return items[0].meta || "";
        }
        return items
            .filter((it) => it.meta)
            .map((it) => it.meta + " (" + it.name + ")")
            .join(" · ");
    }

    function buildHighlightedStepHtml(text, ingredients) {
        if (!text) {
            return "";
        }
        const candidates = buildStepCandidates(ingredients);

        let html = "";
        let plainStart = 0;
        let i = 0;
        const len = text.length;

        while (i < len) {
            if (text[i] === "@" && (i === 0 || !/[0-9A-Za-z]/.test(text[i - 1])) && candidates.length > 0) {
                let matched = null;
                for (let k = 0; k < candidates.length; k++) {
                    const candidate = candidates[k];
                    const cLen = candidate.phrase.length;
                    if (
                        i + 1 + cLen <= len &&
                        text.slice(i + 1, i + 1 + cLen).toLowerCase() === candidate.phrase.toLowerCase()
                    ) {
                        const afterIdx = i + 1 + cLen;
                        if (afterIdx === len || !/[0-9A-Za-z]/.test(text[afterIdx])) {
                            matched = candidate;
                            break;
                        }
                    }
                }
                if (matched) {
                    if (i > plainStart) {
                        html += escapeWithMeasures(text.slice(plainStart, i));
                    }
                    const rawToken = text.slice(i, i + 1 + matched.phrase.length);
                    const tooltipAttr = escapeHtml(formatCandidateMeta(matched.items));
                    html += '<span class="ingredient-mention" data-amount="' + tooltipAttr + '">' +
                        escapeHtml(rawToken) + "</span>";
                    i += 1 + matched.phrase.length;
                    plainStart = i;
                    continue;
                }
            }
            i++;
        }

        if (plainStart < len) {
            html += escapeWithMeasures(text.slice(plainStart));
        }
        if (text.endsWith("\n")) {
            html += '<br data-sentinel="1">';
        }
        return html;
    }

    function syncAndHighlightStepEditor(editor, preserveCaret) {
        const row = editor.closest(".step-item-row");
        const hiddenInput = row ? row.querySelector('input[name="stepInstruction"]') : null;
        const text = readEditorPlainText(editor);
        if (hiddenInput) {
            hiddenInput.value = text;
        }
        editor.classList.toggle("is-empty", text.length === 0);

        const offsets = preserveCaret ? getSelectionOffsets(editor) : null;
        const ingredients = collectFormIngredients(editor);
        const targetHtml = buildHighlightedStepHtml(text, ingredients);

        if (editor.innerHTML !== targetHtml) {
            editor.innerHTML = targetHtml;
            if (offsets && document.activeElement === editor) {
                setSelectionOffsets(editor, offsets.start, offsets.end);
            }
        }
    }

    function hydrateAllEditors(root) {
        const scope = root || document;
        const forms = scope.tagName === "FORM" ? [scope] : scope.querySelectorAll("form");
        if (forms.length > 0) {
            loadGlobalIngredients(true);
        }
        const editors = scope.querySelectorAll
            ? scope.querySelectorAll(".step-rich-editor")
            : [];
        if (scope.querySelectorAll) {
            scope.querySelectorAll(".unit-search-input").forEach(syncUnitInputWidth);
        }
        editors.forEach((editor) => {
            if (!editor.dataset.hydrated) {
                editor.dataset.hydrated = "1";
                const row = editor.closest(".step-item-row");
                const hiddenInput = row ? row.querySelector('input[name="stepInstruction"]') : null;
                if (hiddenInput && editor.textContent !== hiddenInput.value) {
                    editor.textContent = hiddenInput.value;
                }
            }
            syncAndHighlightStepEditor(editor, false);
        });
        const ingRows = scope.querySelectorAll
            ? scope.querySelectorAll(".ingredient-row")
            : [];
        ingRows.forEach((row) => {
            const hiddenInput = row.querySelector('input[name="ingredientUnit"]');
            if (hiddenInput) {
                syncAmountInputMode(row, hiddenInput.value);
            }
        });
    }

    function refreshFormStepEditors(el) {
        const form = el ? el.closest("form") : null;
        if (!form) {
            return;
        }
        form.querySelectorAll(".step-rich-editor").forEach((editor) => {
            syncAndHighlightStepEditor(editor, document.activeElement === editor);
        });
    }

    function insertPlainTextAtSelection(editor, insertStr) {
        const offsets = getSelectionOffsets(editor);
        const current = readEditorPlainText(editor);
        const start = offsets ? offsets.start : current.length;
        const end = offsets ? offsets.end : current.length;
        const updated = current.slice(0, start) + insertStr + current.slice(end);
        editor.textContent = updated;
        syncAndHighlightStepEditor(editor, false);
        const nextPos = start + insertStr.length;
        setSelectionOffsets(editor, nextPos, nextPos);
    }

    /* ---------------- Step @mention Autocomplete ---------------- */

    function findStepTrigger(editor) {
        const offsets = getSelectionOffsets(editor);
        if (!offsets || offsets.start !== offsets.end) {
            return null;
        }
        const caret = offsets.start;
        const text = readEditorPlainText(editor);

        let lineStart = caret;
        while (lineStart > 0 && text[lineStart - 1] !== "\n" && text[lineStart - 1] !== "\r") {
            lineStart--;
        }

        for (let i = caret - 1; i >= lineStart; i--) {
            if (text[i] === "@") {
                if (i > 0 && /[0-9A-Za-z]/.test(text[i - 1])) {
                    return null;
                }
                const query = text.slice(i + 1, caret);
                if (query.length > 40 || /\s{2,}/.test(query)) {
                    return null;
                }
                return { atIndex: i, caret, query };
            }
        }
        return null;
    }

    function getSelectionPageCoords(fallbackEl) {
        const sel = window.getSelection();
        if (sel && sel.rangeCount > 0) {
            const rect = sel.getRangeAt(0).getBoundingClientRect();
            if (rect && (rect.width > 0 || rect.height > 0)) {
                return {
                    top: rect.bottom + window.scrollY + 4,
                    left: rect.left + window.scrollX
                };
            }
        }
        const box = fallbackEl.getBoundingClientRect();
        return {
            top: box.bottom + window.scrollY + 4,
            left: box.left + window.scrollX
        };
    }

    function evaluateStepEditorMenu(editor) {
        const trigger = findStepTrigger(editor);
        if (!trigger) {
            if (menuMode === "step-mention") {
                closeMenu();
            }
            return;
        }

        const allIngredients = collectFormIngredients(editor);
        if (allIngredients.length === 0) {
            if (trigger.query === "") {
                menuMode = "step-mention";
                activeTarget = editor;
                activeTrigger = trigger;
                showDropdownMenu([], "Add ingredients above first", getSelectionPageCoords(editor));
            } else if (menuMode === "step-mention") {
                closeMenu();
            }
            return;
        }

        const q = trigger.query.toLowerCase();
        const filtered = allIngredients
            .filter((item) => item.name.toLowerCase().includes(q))
            .map((item) => ({
                label: "@" + item.name,
                meta: item.meta,
                value: item.name
            }));

        if (filtered.length === 0) {
            if (menuMode === "step-mention") {
                closeMenu();
            }
            return;
        }

        if (activeTarget !== editor || !activeTrigger || activeTrigger.atIndex !== trigger.atIndex) {
            selectedIndex = 0;
        }
        menuMode = "step-mention";
        activeTarget = editor;
        activeTrigger = trigger;
        showDropdownMenu(filtered, null, getSelectionPageCoords(editor));
    }

    /* ---------------- Global Ingredient Input Autocomplete ---------------- */

    function evaluateGlobalIngredientMenu(input) {
        if (globalIngredientsCache.length === 0) {
            loadGlobalIngredients(false);
            return;
        }
        const query = input.value.trim().toLowerCase();
        const filtered = globalIngredientsCache
            .filter((item) => {
                if (!query) {
                    return true;
                }
                return item.name.toLowerCase().includes(query);
            })
            .slice(0, 10)
            .map((item) => ({
                label: item.name,
                meta: item.unitSymbol || "",
                value: item.name,
                unit: item.unit
            }));

        if (filtered.length === 0 || (filtered.length === 1 && filtered[0].value.toLowerCase() === query)) {
            if (menuMode === "global-ingredient") {
                closeMenu();
            }
            return;
        }

        if (activeTarget !== input) {
            selectedIndex = 0;
        }
        menuMode = "global-ingredient";
        activeTarget = input;
        activeTrigger = null;

        const rect = input.getBoundingClientRect();
        showDropdownMenu(filtered, null, {
            top: rect.bottom + window.scrollY + 2,
            left: rect.left + window.scrollX,
            minWidth: rect.width
        });
    }

    function applyGlobalIngredientUnitIfExactMatch(input) {
        const row = input.closest(".ingredient-row");
        if (!row || row.dataset.unitTouched) {
            return;
        }
        const val = input.value.trim().toLowerCase();
        if (!val) {
            return;
        }
        const match = globalIngredientsCache.find((g) => g.name.toLowerCase() === val);
        if (match && match.unit) {
            setRowUnit(row, match.unit);
        }
    }

    /* ---------------- Type-and-Select Unit Combobox ---------------- */

    function filterUnits(query) {
        const q = (query || "").trim().toLowerCase();
        if (!q) {
            return UNIT_CATALOG.slice();
        }
        const scored = [];
        for (const u of UNIT_CATALOG) {
            const sym = u.symbol.toLowerCase();
            const lbl = u.label.toLowerCase();
            const exactAlias = u.aliases.some((a) => a === q) || sym === q || lbl === q;
            const prefixAlias = u.aliases.some((a) => a.startsWith(q)) || sym.startsWith(q) || lbl.startsWith(q);
            const containsMatch = lbl.includes(q) || sym.includes(q) || u.aliases.some((a) => a.includes(q));
            if (exactAlias) {
                scored.push({ u, rank: 0 });
            } else if (prefixAlias) {
                scored.push({ u, rank: 1 });
            } else if (containsMatch) {
                scored.push({ u, rank: 2 });
            }
        }
        scored.sort((a, b) => a.rank - b.rank);
        return scored.map((s) => s.u);
    }

    function evaluateUnitMenu(input, showAll) {
        const row = input.closest(".ingredient-row");
        const hiddenInput = row ? row.querySelector('input[name="ingredientUnit"]') : null;
        const currentEnum = hiddenInput ? hiddenInput.value : "GRAMS";
        const matches = showAll ? UNIT_CATALOG.slice() : filterUnits(input.value);

        const items = matches.map((u) => ({
            label: u.label,
            meta: u.value === "TEXT" ? "text" : u.symbol,
            value: u.value
        }));

        const anchor = input.closest(".ingredient-qty-group") || input;
        const rect = anchor.getBoundingClientRect();

        if (items.length === 0) {
            menuMode = "unit-select";
            activeTarget = input;
            activeTrigger = null;
            showDropdownMenu([], "No matching unit", {
                top: rect.bottom + window.scrollY + 2,
                left: rect.left + window.scrollX,
                minWidth: Math.max(210, rect.width)
            });
            return;
        }

        if (showAll) {
            const curIdx = items.findIndex((i) => i.value === currentEnum);
            selectedIndex = curIdx >= 0 ? curIdx : 0;
        } else if (activeTarget !== input || selectedIndex >= items.length) {
            selectedIndex = 0;
        }

        menuMode = "unit-select";
        activeTarget = input;
        activeTrigger = null;

        showDropdownMenu(items, null, {
            top: rect.bottom + window.scrollY + 2,
            left: rect.left + window.scrollX,
            minWidth: Math.max(210, rect.width)
        });
    }

    function resolveUnitInputOnBlur(input) {
        const row = input.closest(".ingredient-row");
        if (!row) {
            return;
        }
        const hiddenInput = row.querySelector('input[name="ingredientUnit"]');
        const q = input.value.trim();
        if (q) {
            const matches = filterUnits(q);
            if (matches.length > 0) {
                setRowUnit(row, matches[0].value);
                row.dataset.unitTouched = "1";
                refreshFormStepEditors(input);
                return;
            }
        }
        // Revert to last valid unit if input is empty or unrecognized
        setRowUnit(row, hiddenInput ? hiddenInput.value : "GRAMS");
    }

    /* ---------------- Shared Dropdown Rendering & Selection ---------------- */

    function showDropdownMenu(items, emptyMessage, coords) {
        const menu = ensureMenu();
        menu.innerHTML = "";
        activeItems = items;

        if (emptyMessage) {
            const emptyEl = document.createElement("div");
            emptyEl.className = "mention-empty";
            emptyEl.textContent = emptyMessage;
            menu.appendChild(emptyEl);
        } else {
            if (selectedIndex >= activeItems.length) {
                selectedIndex = 0;
            }
            activeItems.forEach((item, idx) => {
                const option = document.createElement("button");
                option.type = "button";
                option.className = "mention-item" + (idx === selectedIndex ? " is-selected" : "");
                option.setAttribute("role", "option");
                option.setAttribute("aria-selected", idx === selectedIndex ? "true" : "false");

                const nameSpan = document.createElement("span");
                nameSpan.className = "mention-item-name";
                nameSpan.textContent = item.label;
                option.appendChild(nameSpan);

                if (item.meta) {
                    const metaSpan = document.createElement("span");
                    metaSpan.className = "mention-item-meta";
                    metaSpan.textContent = item.meta;
                    option.appendChild(metaSpan);
                }

                option.addEventListener("mousedown", (e) => {
                    e.preventDefault();
                    commitMenuSelection(idx);
                });
                option.addEventListener("mouseenter", () => {
                    selectedIndex = idx;
                    updateSelectedHighlight();
                });

                menu.appendChild(option);
            });
        }

        menu.style.minWidth = (coords.minWidth ? Math.max(180, coords.minWidth) : 210) + "px";
        menu.hidden = false;
        const menuWidth = menu.offsetWidth || 220;
        const maxLeft = window.scrollX + document.documentElement.clientWidth - menuWidth - 10;
        menu.style.top = coords.top + "px";
        menu.style.left = Math.max(8, Math.min(coords.left, maxLeft)) + "px";
        menu.scrollTop = 0;
        const activeOption = menu.querySelector(".mention-item.is-selected");
        if (activeOption && typeof activeOption.scrollIntoView === "function") {
            activeOption.scrollIntoView({ block: "nearest" });
        }
    }

    function commitMenuSelection(index) {
        if (!activeTarget || index < 0 || index >= activeItems.length) {
            return;
        }
        const item = activeItems[index];

        if (menuMode === "step-mention" && activeTrigger) {
            const editor = activeTarget;
            const text = readEditorPlainText(editor);
            const before = text.slice(0, activeTrigger.atIndex);
            const after = text.slice(activeTrigger.caret);
            const needsSpace = after.length === 0;
            const inserted = "@" + item.value + (needsSpace ? " " : "");
            const updated = before + inserted + after;

            editor.textContent = updated;
            const caretPos = before.length + inserted.length;
            closeMenu();
            editor.focus();
            syncAndHighlightStepEditor(editor, false);
            setSelectionOffsets(editor, caretPos, caretPos);
            return;
        }

        if (menuMode === "global-ingredient") {
            const input = activeTarget;
            const row = input.closest(".ingredient-row");
            input.value = item.value;
            if (row && item.unit) {
                setRowUnit(row, item.unit);
            }
            closeMenu();
            refreshFormStepEditors(input);
            const amtInput = row ? row.querySelector('input[name="ingredientAmount"]') : null;
            if (amtInput && !amtInput.value) {
                amtInput.focus();
            } else {
                input.focus();
            }
            return;
        }

        if (menuMode === "unit-select") {
            const input = activeTarget;
            const row = input.closest(".ingredient-row");
            if (row) {
                setRowUnit(row, item.value);
                row.dataset.unitTouched = "1";
            }
            closeMenu();
            refreshFormStepEditors(input);
            if (item.value === "TEXT" && row) {
                const amtInput = row.querySelector('input[name="ingredientAmount"]');
                if (amtInput && !amtInput.value) {
                    amtInput.focus();
                }
            }
        }
    }

    function updateSelectedHighlight() {
        if (!menuEl) {
            return;
        }
        const buttons = menuEl.querySelectorAll(".mention-item");
        buttons.forEach((btn, idx) => {
            const isSel = idx === selectedIndex;
            btn.classList.toggle("is-selected", isSel);
            btn.setAttribute("aria-selected", isSel ? "true" : "false");
            if (isSel && btn.scrollIntoView) {
                btn.scrollIntoView({ block: "nearest" });
            }
        });
    }

    /* ---------------- Horizontal Drag Scrubbing on Yield ---------------- */

    let scrubState = null;

    function formatScaledJs(baseAmount, basePortions, targetPortions) {
        const num = parseFloat(baseAmount);
        if (Number.isNaN(num) || basePortions <= 0) {
            return baseAmount;
        }
        const scaled = Math.round(((num * targetPortions) / basePortions) * 100) / 100;
        return String(scaled);
    }

    function updateScrubPreview(state, nextPortions) {
        state.currentPortions = nextPortions;
        state.el.textContent = nextPortions + " " + (nextPortions === 1 ? state.singular : state.plural);
        if (!state.sectionEl) {
            return;
        }
        state.sectionEl.querySelectorAll(".ingredient-qty[data-base-amount]").forEach((qtyEl) => {
            const baseAmt = qtyEl.dataset.baseAmount;
            if (!baseAmt) {
                return;
            }
            const formatted = formatScaledJs(baseAmt, state.basePortions, nextPortions);
            const unit = formatted === "1" ? (qtyEl.dataset.unitSingular || "") : (qtyEl.dataset.unitPlural || "");
            const originalText = unit ? formatted + " " + unit : formatted;
            qtyEl.dataset.originalText = originalText;
            qtyEl.textContent = originalText;
        });
        if (window.ForkedUnits) {
            window.ForkedUnits.applyToRoot(state.sectionEl);
        }
    }

    document.addEventListener("pointerdown", (e) => {
        const scrubEl = e.target.closest("[data-yield-scrub]");
        if (!scrubEl || e.button !== 0) {
            return;
        }
        const startPortions = parseInt(scrubEl.dataset.portions || "1", 10);
        if (Number.isNaN(startPortions)) {
            return;
        }
        const sectionEl = scrubEl.closest("[data-base-portions]");
        const basePortions = sectionEl ? parseInt(sectionEl.dataset.basePortions || String(startPortions), 10) : startPortions;

        e.preventDefault();
        scrubEl.setPointerCapture(e.pointerId);
        scrubEl.classList.add("is-scrubbing");
        scrubState = {
            pointerId: e.pointerId,
            el: scrubEl,
            sectionEl,
            basePortions: Number.isNaN(basePortions) || basePortions < 1 ? 1 : basePortions,
            startX: e.clientX,
            startPortions,
            currentPortions: startPortions,
            recipeKey: scrubEl.dataset.recipeKey,
            recipeId: scrubEl.dataset.recipeId,
            singular: scrubEl.dataset.singular || "portion",
            plural: scrubEl.dataset.plural || "portions"
        };
    });

    document.addEventListener("pointermove", (e) => {
        if (!scrubState || e.pointerId !== scrubState.pointerId) {
            return;
        }
        e.preventDefault();
        const stepPx = 14;
        const delta = Math.trunc((e.clientX - scrubState.startX) / stepPx);
        const next = Math.max(1, Math.min(500, scrubState.startPortions + delta));
        if (next !== scrubState.currentPortions) {
            updateScrubPreview(scrubState, next);
        }
    });

    function finishYieldScrub(e) {
        if (!scrubState || (e && e.pointerId !== scrubState.pointerId)) {
            return;
        }
        const state = scrubState;
        scrubState = null;
        state.el.classList.remove("is-scrubbing");
        if (state.currentPortions !== state.startPortions && state.recipeKey && state.recipeId) {
            const url = "/recipes/" + encodeURIComponent(state.recipeKey) + "/ingredients?portions=" + state.currentPortions;
            if (window.htmx) {
                window.htmx.ajax("GET", url, {
                    target: "#ingredients-" + state.recipeId,
                    swap: "outerHTML"
                });
            }
        }
    }

    document.addEventListener("pointerup", finishYieldScrub);
    document.addEventListener("pointercancel", finishYieldScrub);

    /* ---------------- Pointer Drag-and-Drop Row Reordering ---------------- */

    let dragState = null;

    document.addEventListener("pointerdown", (e) => {
        const handle = e.target.closest(".drag-handle");
        if (!handle) {
            return;
        }
        const row = handle.closest("[data-sortable-row]");
        const container = row ? row.closest("[data-sortable-list]") : null;
        if (!row || !container) {
            return;
        }
        e.preventDefault();
        closeMenu();
        handle.setPointerCapture(e.pointerId);
        row.classList.add("is-dragging");
        dragState = {
            pointerId: e.pointerId,
            handle,
            row,
            container
        };
    });

    document.addEventListener("pointermove", (e) => {
        if (!dragState || e.pointerId !== dragState.pointerId) {
            return;
        }
        e.preventDefault();
        const { row, container } = dragState;
        const siblings = Array.from(container.querySelectorAll(":scope > [data-sortable-row]"));
        for (let i = 0; i < siblings.length; i++) {
            const sib = siblings[i];
            if (sib === row) {
                continue;
            }
            const box = sib.getBoundingClientRect();
            const midY = box.top + box.height / 2;
            if (e.clientY < midY) {
                if (sib.previousElementSibling !== row) {
                    container.insertBefore(row, sib);
                }
                return;
            }
        }
        if (container.lastElementChild !== row) {
            container.appendChild(row);
        }
    });

    function finishDrag(e) {
        if (!dragState || (e && e.pointerId !== dragState.pointerId)) {
            return;
        }
        const { row } = dragState;
        row.classList.remove("is-dragging");
        dragState = null;
        refreshFormStepEditors(row);
    }

    document.addEventListener("pointerup", finishDrag);
    document.addEventListener("pointercancel", finishDrag);

    /* ---------------- Event Delegation ---------------- */

    function isRichStepEditor(el) {
        return el && el.classList && el.classList.contains("step-rich-editor");
    }

    function isGlobalIngInput(el) {
        return el && el.tagName === "INPUT" && el.classList.contains("ingredient-name-input");
    }

    function isUnitSearchInput(el) {
        return el && el.tagName === "INPUT" && el.classList.contains("unit-search-input");
    }

    document.addEventListener("input", (e) => {
        const target = e.target;
        if (isRichStepEditor(target)) {
            if (e.isComposing) {
                return;
            }
            syncAndHighlightStepEditor(target, true);
            evaluateStepEditorMenu(target);
            return;
        }
        if (isGlobalIngInput(target)) {
            evaluateGlobalIngredientMenu(target);
            refreshFormStepEditors(target);
            return;
        }
        if (isUnitSearchInput(target)) {
            syncUnitInputWidth(target);
            evaluateUnitMenu(target, false);
            return;
        }
        if (
            target &&
            (target.name === "ingredientAmount" ||
                target.name === "ingredientUnit" ||
                target.name === "ingredientName")
        ) {
            refreshFormStepEditors(target);
        }
    });

    document.addEventListener("compositionend", (e) => {
        if (isRichStepEditor(e.target)) {
            syncAndHighlightStepEditor(e.target, true);
            evaluateStepEditorMenu(e.target);
        }
    });

    document.addEventListener("change", (e) => {
        const target = e.target;
        if (!target) {
            return;
        }
        if (target.name === "ingredientUnit") {
            const row = target.closest(".ingredient-row");
            if (row) {
                row.dataset.unitTouched = "1";
            }
            refreshFormStepEditors(target);
        } else if (isGlobalIngInput(target)) {
            applyGlobalIngredientUnitIfExactMatch(target);
            refreshFormStepEditors(target);
        }
    });

    document.addEventListener("paste", (e) => {
        const editor = e.target && e.target.closest ? e.target.closest(".step-rich-editor") : null;
        if (!editor) {
            return;
        }
        e.preventDefault();
        const plain = (e.clipboardData || window.clipboardData).getData("text/plain") || "";
        insertPlainTextAtSelection(editor, plain);
        evaluateStepEditorMenu(editor);
    });

    document.addEventListener("click", (e) => {
        const stepNumToggle = e.target.closest("[data-toggle-step-number]");
        if (stepNumToggle) {
            const row = stepNumToggle.closest(".step-item-row");
            if (row) {
                const isParagraph = row.classList.toggle("is-paragraph");
                const typeInput = row.querySelector('input[name="stepRowType"]');
                if (typeInput) {
                    typeInput.value = isParagraph ? "PARAGRAPH" : "STEP";
                }
                stepNumToggle.title = isParagraph
                    ? "Unnumbered paragraph (click to number as step)"
                    : "Numbered step (click to toggle unnumbered paragraph)";
                const editor = row.querySelector(".step-rich-editor");
                if (editor) {
                    editor.dataset.placeholder = isParagraph
                        ? "Write a note or paragraph (type @ to insert an ingredient)..."
                        : "Write this step (type @ to insert an ingredient)...";
                }
            }
            return;
        }

        const removeBtn = e.target.closest("[data-remove-row]");
        if (removeBtn) {
            const row = removeBtn.closest(".form-row");
            const form = removeBtn.closest("form");
            if (row) {
                row.remove();
            }
            closeMenu();
            if (form) {
                refreshFormStepEditors(form);
            }
            return;
        }

        const stepEditor = e.target.closest(".step-rich-editor");
        if (stepEditor) {
            evaluateStepEditorMenu(stepEditor);
            return;
        }

        if (isGlobalIngInput(e.target)) {
            evaluateGlobalIngredientMenu(e.target);
            return;
        }

        if (isUnitSearchInput(e.target)) {
            e.target.select();
            evaluateUnitMenu(e.target, true);
            return;
        }

        if (!menuEl || !menuEl.contains(e.target)) {
            closeMenu();
        }
    });

    document.addEventListener("focusin", (e) => {
        if (isGlobalIngInput(e.target)) {
            loadGlobalIngredients(false);
        } else if (isUnitSearchInput(e.target)) {
            e.target.select();
            evaluateUnitMenu(e.target, true);
        }
    });

    document.addEventListener("keydown", (e) => {
        const stepEditor = e.target && e.target.closest ? e.target.closest(".step-rich-editor") : null;
        const ingInput = isGlobalIngInput(e.target) ? e.target : null;
        const unitInput = isUnitSearchInput(e.target) ? e.target : null;

        if (menuEl && !menuEl.hidden && (stepEditor || ingInput || unitInput)) {
            if (e.key === "ArrowDown" && activeItems.length > 0) {
                e.preventDefault();
                selectedIndex = (selectedIndex + 1) % activeItems.length;
                updateSelectedHighlight();
                return;
            }
            if (e.key === "ArrowUp" && activeItems.length > 0) {
                e.preventDefault();
                selectedIndex = (selectedIndex - 1 + activeItems.length) % activeItems.length;
                updateSelectedHighlight();
                return;
            }
            if ((e.key === "Enter" || (e.key === "Tab" && (menuMode === "step-mention" || menuMode === "unit-select"))) && activeItems.length > 0) {
                if (e.key === "Enter") {
                    e.preventDefault();
                } else if (menuMode === "step-mention") {
                    e.preventDefault();
                }
                commitMenuSelection(selectedIndex);
                return;
            }
            if (e.key === "Escape") {
                e.preventDefault();
                closeMenu();
                return;
            }
        }

        if (stepEditor) {
            if (e.key === "Enter" && !e.shiftKey) {
                e.preventDefault();
                insertPlainTextAtSelection(stepEditor, "\n");
                return;
            }
            if (e.key === "Enter" && e.shiftKey) {
                e.preventDefault();
                insertPlainTextAtSelection(stepEditor, "\n");
                return;
            }
            if (e.key === "ArrowLeft" || e.key === "ArrowRight") {
                requestAnimationFrame(() => evaluateStepEditorMenu(stepEditor));
            }
        }
    });

    document.addEventListener("focusout", (e) => {
        if (isUnitSearchInput(e.target)) {
            const unitEl = e.target;
            setTimeout(() => {
                if (activeTarget === unitEl && document.activeElement !== unitEl) {
                    resolveUnitInputOnBlur(unitEl);
                    closeMenu();
                }
            }, 140);
            return;
        }
        if (isRichStepEditor(e.target) || isGlobalIngInput(e.target)) {
            if (isGlobalIngInput(e.target)) {
                applyGlobalIngredientUnitIfExactMatch(e.target);
            }
            setTimeout(() => {
                if (document.activeElement !== activeTarget) {
                    closeMenu();
                }
            }, 120);
        }
    });

    document.addEventListener("DOMContentLoaded", () => hydrateAllEditors(document));
    if (document.fonts && document.fonts.ready) {
        document.fonts.ready.then(() => {
            document.querySelectorAll(".unit-search-input").forEach(syncUnitInputWidth);
        });
    }
    document.addEventListener("htmx:beforeSwap", closeMenu);
    document.addEventListener("htmx:afterSettle", () => hydrateAllEditors(document));
    document.addEventListener("htmx:load", () => hydrateAllEditors(document));
    window.addEventListener("resize", closeMenu);
})();
