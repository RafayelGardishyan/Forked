/*
 * SPDX-License-Identifier: AGPL-3.0-or-later
 * Copyright (C) 2026 Rafayel Gardishyan
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Affero General Public License for more details.
 *
 * You should have received a copy of the GNU Affero General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

/**
 * Client-side Metric (°C) / Imperial (°F) display converter.
 * Recipes remain stored in metric units; toggling converts displayed weights (g, kg),
 * volumes (ml, cl, dl, L), inline @ingredient tooltips, and Celsius temperatures.
 */
(function () {
    "use strict";

    const STORAGE_KEY = "forked.unitSystem";
    let currentSystem = loadSystem();

    function loadSystem() {
        try {
            return localStorage.getItem(STORAGE_KEY) === "imperial" ? "imperial" : "metric";
        } catch (_) {
            return "metric";
        }
    }

    function saveSystem(system) {
        currentSystem = system === "imperial" ? "imperial" : "metric";
        try {
            localStorage.setItem(STORAGE_KEY, currentSystem);
        } catch (_) {
            // Ignore storage errors in restricted browsing contexts
        }
    }

    function formatNumber(val, decimals) {
        const factor = Math.pow(10, decimals);
        const rounded = Math.round(val * factor) / factor;
        return Number(rounded.toFixed(decimals)).toString();
    }

    function formatWeightImperial(grams) {
        if (grams >= 453.59237) {
            return formatNumber(grams / 453.59237, 1) + " lb";
        }
        const oz = grams / 28.349523125;
        return formatNumber(oz, oz < 0.25 ? 2 : 1) + " oz";
    }

    const CUP_FRACTIONS = [
        { val: 0.25, sym: "\u00BC" },
        { val: 1 / 3, sym: "\u2153" },
        { val: 0.5, sym: "\u00BD" },
        { val: 2 / 3, sym: "\u2154" },
        { val: 0.75, sym: "\u00BE" }
    ];

    function formatCups(cups) {
        const whole = Math.floor(cups);
        const frac = cups - whole;
        const unitLabel = cups <= 1.04 ? "cup" : "cups";

        if (frac < 0.04) {
            return Math.max(1, whole) + " " + (Math.max(1, whole) === 1 ? "cup" : "cups");
        }
        if (frac > 0.96) {
            const next = whole + 1;
            return next + " " + (next === 1 ? "cup" : "cups");
        }
        for (const f of CUP_FRACTIONS) {
            if (Math.abs(frac - f.val) <= 0.04) {
                const text = whole > 0 ? whole + f.sym : f.sym;
                return text + " " + (whole > 0 ? "cups" : "cup");
            }
        }
        return formatNumber(cups, 1) + " " + unitLabel;
    }

    function formatVolumeImperial(ml) {
        if (ml < 15) {
            const tsp = ml / 4.92892;
            return formatNumber(tsp, tsp < 0.5 ? 2 : 1) + " tsp";
        }
        if (ml < 60) {
            return formatNumber(ml / 14.7868, 1) + " tbsp";
        }
        if (ml < 946) {
            return formatCups(ml / 236.588);
        }
        return formatNumber(ml / 946.353, 1) + " qt";
    }

    const METRIC_AMOUNT_RE = /(\d+(?:[.,]\d+)?)\s*(kg|g|L|dl|cl|ml)\b/g;

    function convertAmountString(metricStr) {
        if (!metricStr) {
            return metricStr;
        }
        return metricStr.replace(METRIC_AMOUNT_RE, (match, rawNum, unit) => {
            const value = parseFloat(rawNum.replace(",", "."));
            if (Number.isNaN(value) || value <= 0) {
                return match;
            }
            switch (unit) {
                case "g":
                    return formatWeightImperial(value);
                case "kg":
                    return formatWeightImperial(value * 1000);
                case "ml":
                    return formatVolumeImperial(value);
                case "cl":
                    return formatVolumeImperial(value * 10);
                case "dl":
                    return formatVolumeImperial(value * 100);
                case "L":
                    return formatVolumeImperial(value * 1000);
                default:
                    return match;
            }
        });
    }

    function cToF(rawCelsius) {
        const c = parseFloat(rawCelsius.replace(",", "."));
        return Math.round((c * 9) / 5 + 32);
    }

    const TEMP_RANGE_RE = /^(\d+(?:[.,]\d+)?)(?:\s?\u00B0C)?(\s?[-\u2013]\s?|\s+to\s+)(\d+(?:[.,]\d+)?)\s?\u00B0C$/;
    const TEMP_SINGLE_RE = /^(\d+(?:[.,]\d+)?)\s?\u00B0C$/;

    function convertMeasureToken(metricText) {
        if (!metricText || metricText.indexOf("\u00B0C") < 0) {
            return metricText;
        }
        const trimmed = metricText.trim();
        const rangeMatch = TEMP_RANGE_RE.exec(trimmed);
        if (rangeMatch) {
            const firstF = cToF(rangeMatch[1]);
            const sep = rangeMatch[2];
            const secondF = cToF(rangeMatch[3]);
            if (sep.indexOf("to") >= 0) {
                return firstF + "\u00B0F" + sep + secondF + "\u00B0F";
            }
            return firstF + sep + secondF + "\u00B0F";
        }
        const singleMatch = TEMP_SINGLE_RE.exec(trimmed);
        if (singleMatch) {
            return cToF(singleMatch[1]) + "\u00B0F";
        }
        return metricText;
    }

    function applyToRoot(root) {
        const scope = root && root.querySelectorAll ? root : document;
        const imperial = currentSystem === "imperial";

        scope.querySelectorAll(".ingredient-qty").forEach((el) => {
            if (!el.dataset.metricText) {
                el.dataset.metricText = el.textContent.replace(/\s+/g, " ").trim();
            }
            const metric = el.dataset.metricText;
            el.textContent = imperial ? convertAmountString(metric) : metric;
        });

        scope.querySelectorAll(".ingredient-mention[data-amount]").forEach((el) => {
            if (!el.dataset.metricAmount) {
                el.dataset.metricAmount = el.getAttribute("data-amount") || "";
            }
            const metric = el.dataset.metricAmount;
            el.setAttribute("data-amount", imperial ? convertAmountString(metric) : metric);
        });

        scope.querySelectorAll(".measure-token").forEach((el) => {
            if (!el.dataset.metricText) {
                el.dataset.metricText = el.textContent;
            }
            const metric = el.dataset.metricText;
            el.textContent = imperial ? convertMeasureToken(metric) : metric;
        });
    }

    function syncToggleButtons() {
        document.querySelectorAll("[data-unit-system]").forEach((btn) => {
            const active = btn.dataset.unitSystem === currentSystem;
            btn.classList.toggle("is-active", active);
            btn.setAttribute("aria-pressed", active ? "true" : "false");
        });
    }

    function setSystem(system) {
        saveSystem(system);
        syncToggleButtons();
        applyToRoot(document);
    }

    document.addEventListener("click", (e) => {
        const btn = e.target.closest("[data-unit-system]");
        if (!btn) {
            return;
        }
        setSystem(btn.dataset.unitSystem);
    });

    document.addEventListener("DOMContentLoaded", () => {
        syncToggleButtons();
        applyToRoot(document);
    });

    document.addEventListener("htmx:afterSettle", (e) => {
        applyToRoot(e.detail && e.detail.target ? e.detail.target : document);
    });

    document.addEventListener("htmx:load", (e) => {
        applyToRoot(e.detail && e.detail.elt ? e.detail.elt : document);
    });

    window.ForkedUnits = {
        getSystem: () => currentSystem,
        setSystem,
        applyToRoot,
        convertAmountString,
        convertMeasureToken
    };
})();
