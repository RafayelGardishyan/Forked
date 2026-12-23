/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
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
    DROPS("drop", "drops", "Drops"),

    // Free-form text amount (e.g. "to taste", "enough to cover")
    TEXT("", "", "Text (e.g. to taste)");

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

    public String inputLabel() {
        return this == TEXT ? "Text" : displayName;
    }

    public boolean isText() {
        return this == TEXT;
    }
}
