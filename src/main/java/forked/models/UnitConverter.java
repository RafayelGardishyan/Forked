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

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * Persists {@link Unit} enum names as plain strings without database CHECK constraints
 * so new metric or culinary units can be added without schema migrations.
 */
@Converter
public class UnitConverter implements AttributeConverter<Unit, String> {

    @Override
    public String convertToDatabaseColumn(Unit attribute) {
        return attribute == null ? null : attribute.name();
    }

    @Override
    public Unit convertToEntityAttribute(String dbData) {
        if (dbData == null || dbData.isBlank()) {
            return Unit.GRAMS;
        }
        try {
            return Unit.valueOf(dbData.trim());
        } catch (IllegalArgumentException e) {
            return Unit.GRAMS;
        }
    }
}
