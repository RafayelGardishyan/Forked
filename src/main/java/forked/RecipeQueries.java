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

package forked;

import forked.models.Ingredient;
import forked.models.Recipe;
import jakarta.persistence.EntityManager;
import org.hibernate.annotations.processing.HQL;

import java.util.List;

public interface RecipeQueries {

    @HQL("from Recipe order by lower(name), id")
    List<Recipe> getAllRecipes(EntityManager session);

    @HQL("from Recipe where slug = :slug")
    List<Recipe> findBySlug(EntityManager session, String slug);

    @HQL("""
            from Recipe r
            where lower(r.name) like lower(:pattern)
               or exists (
                   select 1 from Recipe r2 join r2.ingredientItems i
                   where r2 = r and i.sectionHeader = false and lower(i.name) like lower(:pattern)
               )
            order by lower(r.name), r.id
            """)
    List<Recipe> searchRecipes(EntityManager session, String pattern);

    @HQL("from Ingredient order by lower(name), id")
    List<Ingredient> getAllIngredients(EntityManager session);
}
