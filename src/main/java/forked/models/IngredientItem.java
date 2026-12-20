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

    protected IngredientItem() {} // required by Hibernate

    private IngredientItem(boolean sectionHeader, String name, BigDecimal amount, Unit unit) {
        this.sectionHeader = sectionHeader;
        this.name = name;
        this.amount = amount;
        this.unit = unit;
    }

    public static IngredientItem ingredient(String name, BigDecimal amount, Unit unit) {
        return new IngredientItem(false, name, amount, unit == null ? Unit.GRAMS : unit);
    }

    public static IngredientItem section(String title) {
        return new IngredientItem(true, title, null, null);
    }

    public String formattedAmount() {
        return formatDecimal(amount);
    }

    public String formattedScaledAmount(int basePortions, int targetPortions) {
        if (sectionHeader || amount == null) {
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
