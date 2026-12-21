/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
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
