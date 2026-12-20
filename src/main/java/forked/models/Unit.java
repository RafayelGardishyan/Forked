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

package forked.models;

public enum Unit {
    // Metric mass
    GRAMS("g", "g", "Grams (g)"),
    KILOGRAMS("kg", "kg", "Kilograms (kg)"),

    // Metric volume
    MILLILITERS("ml", "ml", "Milliliters (ml)"),
    CENTILITERS("cl", "cl", "Centiliters (cl)"),
    DECILITERS("dl", "dl", "Deciliters (dl)"),
    LITERS("L", "L", "Liters (L)"),

    // Imperial mass & volume
    OUNCES("oz", "oz", "Ounces (oz)"),
    POUNDS("lb", "lb", "Pounds (lb)"),
    FLUID_OUNCES("fl oz", "fl oz", "Fluid ounces (fl oz)"),
    CUPS("cup", "cups", "Cups"),
    PINTS("pt", "pt", "Pints (pt)"),
    QUARTS("qt", "qt", "Quarts (qt)"),
    GALLONS("gal", "gal", "Gallons (gal)"),

    // Kitchen spoons & pinches
    TEASPOONS("tsp", "tsp", "Teaspoons (tsp)"),
    TABLESPOONS("tbsp", "tbsp", "Tablespoons (tbsp)"),
    PINCHES("pinch", "pinches", "Pinch"),

    // Culinary counts
    PIECES("pc", "pcs", "Pieces (pcs)"),
    CLOVES("clove", "cloves", "Cloves"),
    SLICES("slice", "slices", "Slices"),
    SPRIGS("sprig", "sprigs", "Sprigs"),
    BUNCHES("bunch", "bunches", "Bunch"),
    LEAVES("leaf", "leaves", "Leaves"),
    CANS("can", "cans", "Cans"),
    PACKETS("packet", "packets", "Packets"),
    DROPS("drop", "drops", "Drops");

    private final String singularSymbol;
    private final String pluralSymbol;
    private final String displayName;

    Unit(String singularSymbol, String pluralSymbol, String displayName) {
        this.singularSymbol = singularSymbol;
        this.pluralSymbol = pluralSymbol;
        this.displayName = displayName;
    }

    public String symbol() {
        return pluralSymbol;
    }

    public String singularSymbol() {
        return singularSymbol;
    }

    public String symbolFor(String formattedAmount) {
        return "1".equals(formattedAmount) ? singularSymbol : pluralSymbol;
    }

    public String displayName() {
        return displayName;
    }
}
