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

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OrderColumn;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.Setter;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

@Setter
@Getter
@Entity
@Table(name = "recipes")
public class Recipe {

    public enum PortionType {
        PORTION("portion", "portions"),
        PIECE("piece", "pieces");

        private final String singular;
        private final String plural;

        PortionType(String singular, String plural) {
            this.singular = singular;
            this.plural = plural;
        }

        public String labelFor(int count) {
            return count == 1 ? singular : plural;
        }
    }

    private static final Set<String> RESERVED_SLUGS = Set.of("new", "form", "editor", "api");

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false)
    private String name;

    @Column(name = "variant")
    private String variant;

    @Column(name = "slug", unique = true)
    private String slug;

    @Enumerated(EnumType.STRING)
    private PortionType portionType = PortionType.PORTION;

    private Integer basePortions = 2;

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
            name = "recipe_ingredient_items",
            joinColumns = @JoinColumn(name = "recipe_id")
    )
    @OrderColumn(name = "item_order")
    private List<IngredientItem> ingredientItems = new ArrayList<>();

    @ElementCollection(fetch = FetchType.EAGER)
    @CollectionTable(
            name = "recipe_step_items",
            joinColumns = @JoinColumn(name = "recipe_id")
    )
    @OrderColumn(name = "item_order")
    private List<StepItem> stepItems = new ArrayList<>();

    public int effectiveBasePortions() {
        return (basePortions == null || basePortions < 1) ? 1 : basePortions;
    }

    public PortionType effectivePortionType() {
        return portionType == null ? PortionType.PORTION : portionType;
    }

    public boolean hasVariant() {
        return variant != null && !variant.isBlank();
    }

    public String displayVariant() {
        return hasVariant() ? variant.trim() : "Original";
    }

    public String routeKey() {
        return (slug != null && !slug.isBlank()) ? slug : String.valueOf(id);
    }

    public static String baseSlugFor(String name, String variant) {
        String combined = (name == null ? "" : name.trim());
        if (variant != null && !variant.isBlank()) {
            combined = combined.isEmpty() ? variant.trim() : (combined + "-" + variant.trim());
        }
        String normalized = Normalizer.normalize(combined, Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "-")
                .replaceAll("^-+|-+$", "");
        if (normalized.isEmpty()) {
            normalized = "recipe";
        }
        if (RESERVED_SLUGS.contains(normalized)) {
            normalized = normalized + "-recipe";
        }
        return normalized;
    }

    public static Recipe newRecipe(String name) {
        var recipe = new Recipe();
        recipe.setName(name);
        recipe.setPortionType(PortionType.PORTION);
        recipe.setBasePortions(2);
        return recipe;
    }
}
