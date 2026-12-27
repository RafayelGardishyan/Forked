/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked;

import forked.models.Ingredient;
import forked.models.IngredientItem;
import forked.models.IngredientMatcher;
import forked.models.Recipe;
import org.hibernate.Session;
import org.hibernate.SessionFactory;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Persistence operations for recipes, unique URL slugs, and the global ingredient dictionary.
 */
public final class RecipeRepository {

    private RecipeRepository() {}

    public static List<Recipe> findAll(String searchQuery) {
        return AppHibernate.fromTransaction(session -> {
            if (searchQuery == null || searchQuery.isBlank()) {
                return RecipeQueries_.getAllRecipes(session);
            }
            String trimmed = searchQuery.trim();
            List<Recipe> directMatches = RecipeQueries_.searchRecipes(session, "%" + trimmed + "%");
            String canonicalQuery = IngredientMatcher.canonicalKey(trimmed);
            if (canonicalQuery.isEmpty()) {
                return directMatches;
            }
            Set<Integer> matchedIds = new HashSet<>();
            for (Recipe r : directMatches) {
                matchedIds.add(r.getId());
            }
            List<Recipe> all = RecipeQueries_.getAllRecipes(session);
            return all.stream()
                    .filter(r -> matchedIds.contains(r.getId()) || matchesRecipeNormalized(r, trimmed))
                    .toList();
        });
    }

    private static boolean matchesRecipeNormalized(Recipe recipe, String query) {
        if (IngredientMatcher.matchesSearch(recipe.getName(), query)) {
            return true;
        }
        for (IngredientItem item : recipe.getIngredientItems()) {
            if (!item.isSectionHeader() && IngredientMatcher.matchesSearch(item.getName(), query)) {
                return true;
            }
        }
        return false;
    }

    public static List<Ingredient> findAllGlobalIngredients() {
        return AppHibernate.fromTransaction(RecipeQueries_::getAllIngredients);
    }

    public static Optional<Recipe> findBySlugOrId(String key) {
        if (key == null || key.isBlank()) {
            return Optional.empty();
        }
        String trimmed = key.trim();
        return AppHibernate.fromTransaction(session -> {
            List<Recipe> bySlug = RecipeQueries_.findBySlug(session, trimmed);
            if (!bySlug.isEmpty()) {
                return Optional.of(bySlug.getFirst());
            }
            if (trimmed.chars().allMatch(Character::isDigit)) {
                try {
                    return Optional.ofNullable(session.get(Recipe.class, Integer.parseInt(trimmed)));
                } catch (NumberFormatException ignored) {
                    return Optional.empty();
                }
            }
            return Optional.empty();
        });
    }

    public static Recipe create(Recipe recipe) {
        return AppHibernate.fromTransaction(session -> {
            recipe.setSlug(generateUniqueSlug(session, recipe.getName(), recipe.getVariant(), null));
            session.persist(recipe);
            syncGlobalIngredients(session, recipe.getIngredientItems());
            session.flush();
            return recipe;
        });
    }

    public static Optional<Recipe> updateByKey(String key, Recipe incoming) {
        return AppHibernate.fromTransaction(session -> {
            Recipe existing = resolveInSession(session, key);
            if (existing == null) {
                return Optional.empty();
            }
            existing.setName(incoming.getName());
            existing.setVariant(incoming.getVariant());
            existing.setSlug(generateUniqueSlug(session, incoming.getName(), incoming.getVariant(), existing.getId()));
            existing.setPortionType(incoming.effectivePortionType());
            existing.setBasePortions(incoming.effectiveBasePortions());

            existing.getIngredientItems().clear();
            existing.getStepItems().clear();
            session.flush();

            existing.getIngredientItems().addAll(incoming.getIngredientItems());
            existing.getStepItems().addAll(incoming.getStepItems());
            syncGlobalIngredients(session, incoming.getIngredientItems());
            session.flush();
            return Optional.of(existing);
        });
    }

    public static boolean deleteByKey(String key) {
        return AppHibernate.fromTransaction(session -> {
            Recipe existing = resolveInSession(session, key);
            if (existing == null) {
                return false;
            }
            session.remove(existing);
            return true;
        });
    }

    public static void backfillSlugsAndIngredients(SessionFactory factory) {
        factory.inTransaction(session -> {
            List<Recipe> recipes = RecipeQueries_.getAllRecipes(session);
            Set<String> usedSlugs = new HashSet<>();
            for (Recipe r : recipes) {
                if (r.getSlug() != null && !r.getSlug().isBlank()) {
                    usedSlugs.add(r.getSlug());
                }
            }
            for (Recipe r : recipes) {
                if (r.getSlug() == null || r.getSlug().isBlank()) {
                    String candidate = nextUniqueSlug(Recipe.baseSlugFor(r.getName(), r.getVariant()), usedSlugs);
                    r.setSlug(candidate);
                    usedSlugs.add(candidate);
                }
                syncGlobalIngredients(session, r.getIngredientItems());
            }
        });
    }

    private static Recipe resolveInSession(Session session, String key) {
        if (key == null || key.isBlank()) {
            return null;
        }
        String trimmed = key.trim();
        List<Recipe> bySlug = RecipeQueries_.findBySlug(session, trimmed);
        if (!bySlug.isEmpty()) {
            return bySlug.getFirst();
        }
        if (trimmed.chars().allMatch(Character::isDigit)) {
            try {
                return session.get(Recipe.class, Integer.parseInt(trimmed));
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String generateUniqueSlug(Session session, String name, String variant, Integer excludeId) {
        String base = Recipe.baseSlugFor(name, variant);
        List<Recipe> all = RecipeQueries_.getAllRecipes(session);
        Set<String> used = new HashSet<>();
        for (Recipe r : all) {
            if (excludeId != null && excludeId.equals(r.getId())) {
                continue;
            }
            if (r.getSlug() != null && !r.getSlug().isBlank()) {
                used.add(r.getSlug());
            }
        }
        return nextUniqueSlug(base, used);
    }

    private static String nextUniqueSlug(String base, Set<String> used) {
        if (!used.contains(base)) {
            return base;
        }
        int suffix = 2;
        while (used.contains(base + "-" + suffix)) {
            suffix++;
        }
        return base + "-" + suffix;
    }

    private static void syncGlobalIngredients(Session session, List<IngredientItem> items) {
        if (items == null || items.isEmpty()) {
            return;
        }
        List<Ingredient> existingAll = RecipeQueries_.getAllIngredients(session);
        Map<String, Ingredient> byLowerName = new HashMap<>();
        Map<String, Ingredient> byCanonicalKey = new HashMap<>();
        for (Ingredient ing : existingAll) {
            byLowerName.put(ing.getName().toLowerCase(Locale.ROOT), ing);
            String canonical = IngredientMatcher.canonicalKey(ing.getName());
            if (!canonical.isEmpty()) {
                byCanonicalKey.putIfAbsent(canonical, ing);
            }
        }

        for (IngredientItem item : items) {
            if (item == null || item.isSectionHeader() || item.getName() == null || item.getName().isBlank()) {
                continue;
            }
            String trimmed = item.getName().trim();
            String key = trimmed.toLowerCase(Locale.ROOT);
            String canonical = IngredientMatcher.canonicalKey(trimmed);
            Ingredient existing = byLowerName.get(key);
            if (existing == null && !canonical.isEmpty()) {
                existing = byCanonicalKey.get(canonical);
            }
            if (existing != null) {
                if (item.getUnit() != null) {
                    existing.setDefaultUnit(item.getUnit());
                }
            } else {
                Ingredient created = new Ingredient(trimmed, item.getUnit());
                session.persist(created);
                byLowerName.put(key, created);
                if (!canonical.isEmpty()) {
                    byCanonicalKey.putIfAbsent(canonical, created);
                }
            }
        }
    }
}
