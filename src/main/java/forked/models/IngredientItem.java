/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked.models;

import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Embeddable;
import lombok.EqualsAndHashCode;
import lombok.Getter;

import java.math.BigDecimal;
import java.math.RoundingMode;

@Getter
@EqualsAndHashCode
@Embeddable
public class IngredientItem {

    @Column(name = "section_header", nullable = false)
    private boolean sectionHeader;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "amount")
    private BigDecimal amount;

    @Convert(converter = UnitConverter.class)
    @Column(name = "unit")
    private Unit unit;

    @Column(name = "amount_text")
    private String amountText;

    protected IngredientItem() {} // required by Hibernate

    private IngredientItem(boolean sectionHeader, String name, BigDecimal amount, Unit unit, String amountText) {
        this.sectionHeader = sectionHeader;
        this.name = name;
        this.amount = amount;
        this.unit = unit;
        this.amountText = amountText;
    }

    public static IngredientItem ingredient(String name, BigDecimal amount, Unit unit) {
        return new IngredientItem(false, name, amount, unit == null ? Unit.GRAMS : unit, null);
    }

    public static IngredientItem textIngredient(String name, String amountText) {
        return new IngredientItem(false, name, null, Unit.TEXT, amountText);
    }

    public static IngredientItem section(String title) {
        return new IngredientItem(true, title, null, null, null);
    }

    public boolean hasAmountText() {
        return !sectionHeader && unit == Unit.TEXT && amountText != null && !amountText.isBlank();
    }

    public String formattedAmount() {
        if (hasAmountText()) {
            return amountText.trim();
        }
        return formatDecimal(amount);
    }

    public String formattedScaledAmount(int basePortions, int targetPortions) {
        if (sectionHeader) {
            return "";
        }
        if (hasAmountText()) {
            return amountText.trim();
        }
        if (amount == null) {
            return "";
        }
        if (basePortions <= 0 || targetPortions <= 0 || basePortions == targetPortions) {
            return formatDecimal(amount);
        }
        BigDecimal scaled = amount
                .multiply(BigDecimal.valueOf(targetPortions))
                .divide(BigDecimal.valueOf(basePortions), 2, RoundingMode.HALF_UP);
        return formatDecimal(scaled);
    }

    private static String formatDecimal(BigDecimal value) {
        if (value == null) {
            return "";
        }
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() < 0) {
            stripped = stripped.setScale(0);
        }
        return stripped.toPlainString();
    }
}
