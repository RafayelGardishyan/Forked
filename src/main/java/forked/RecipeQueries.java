/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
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
