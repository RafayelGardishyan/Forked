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

import forked.models.IngredientItem;
import forked.models.Recipe;
import forked.models.StepItem;
import forked.models.Unit;
import lombok.extern.slf4j.Slf4j;

import java.math.BigDecimal;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Manages the optional public demo mode ({@code DEMO_MODE=true}):
 * seeds curated sample recipes on startup and resets the database on a fixed interval.
 */
@Slf4j
public final class DemoMode {

    public static final int MAX_RECIPES = 50;
    private static volatile ScheduledExecutorService scheduler;

    private DemoMode() {}

    public static boolean isEnabled() {
        return "true".equalsIgnoreCase(System.getenv("DEMO_MODE"));
    }

    public static int resetIntervalMinutes() {
        String raw = System.getenv("DEMO_RESET_MINUTES");
        if (raw == null || raw.isBlank()) {
            return 5;
        }
        try {
            return Math.max(1, Integer.parseInt(raw.trim()));
        } catch (NumberFormatException e) {
            return 5;
        }
    }

    public static synchronized void seedAndScheduleReset() {
        resetAndSeedNow();
        if (scheduler != null && !scheduler.isShutdown()) {
            scheduler.shutdownNow();
        }
        int interval = resetIntervalMinutes();
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "demo-reset-scheduler");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleAtFixedRate(() -> {
            try {
                resetAndSeedNow();
                log.info("Demo database reset complete.");
            } catch (Exception e) {
                log.warn("Failed to reset demo database: {}", e.getMessage());
            }
        }, interval, interval, TimeUnit.MINUTES);
        log.info("Demo mode enabled: open editing active, resetting data every {} minute(s).", interval);
    }

    public static synchronized void shutdown() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }

    public static void resetAndSeedNow() {
        AppHibernate.inTransaction(session -> {
            List<Recipe> existing = session.createQuery("from Recipe", Recipe.class).getResultList();
            for (Recipe r : existing) {
                session.remove(r);
            }
            session.createMutationQuery("delete from Ingredient").executeUpdate();
            session.flush();
        });

        for (Recipe sample : sampleRecipes()) {
            RecipeRepository.create(sample);
        }
    }

    private static List<Recipe> sampleRecipes() {
        Recipe apple = Recipe.newRecipe("Apple Galette");
        apple.setBasePortions(6);
        apple.setIngredientItems(List.of(
                IngredientItem.ingredient("Apples", new BigDecimal("4"), Unit.PIECES),
                IngredientItem.ingredient("All-purpose flour", new BigDecimal("180"), Unit.GRAMS),
                IngredientItem.ingredient("Cold butter", new BigDecimal("115"), Unit.GRAMS),
                IngredientItem.ingredient("Cinnamon", new BigDecimal("1"), Unit.TEASPOONS)
        ));
        apple.setStepItems(List.of(
                StepItem.step("Preheat the oven to 190C and chill the dough for 30 minutes."),
                StepItem.step("Arrange thinly sliced @Apples over the pastry and dust with @Cinnamon."),
                StepItem.step("Bake for 35 to 40 minutes until golden.")
        ));

        Recipe brioche = Recipe.newRecipe("Cinnamon Brioche");
        brioche.setBasePortions(8);
        brioche.setPortionType(Recipe.PortionType.PIECE);
        brioche.setIngredientItems(List.of(
                IngredientItem.section("For the dough"),
                IngredientItem.ingredient("Bread flour", new BigDecimal("350"), Unit.GRAMS),
                IngredientItem.ingredient("Whole milk", new BigDecimal("160"), Unit.MILLILITERS),
                IngredientItem.ingredient("Butter", new BigDecimal("70"), Unit.GRAMS),
                IngredientItem.section("For the filling"),
                IngredientItem.ingredient("Butter", new BigDecimal("50"), Unit.GRAMS),
                IngredientItem.ingredient("Brown sugar", new BigDecimal("80"), Unit.GRAMS)
        ));
        brioche.setStepItems(List.of(
                StepItem.step("Knead @Bread flour, warm @Whole milk, and @Butter for 10 minutes."),
                StepItem.step("Proof for 1 to 2 hours, roll with @Brown sugar, and bake at 180C for 25 minutes.")
        ));

        Recipe granolaOrig = Recipe.newRecipe("Granola Bars");
        granolaOrig.setBasePortions(16);
        granolaOrig.setPortionType(Recipe.PortionType.PIECE);
        granolaOrig.setIngredientItems(List.of(
                IngredientItem.ingredient("Rolled oats", new BigDecimal("160"), Unit.GRAMS),
                IngredientItem.ingredient("Honey", new BigDecimal("90"), Unit.GRAMS),
                IngredientItem.ingredient("Peanut butter", new BigDecimal("110"), Unit.GRAMS)
        ));
        granolaOrig.setStepItems(List.of(
                StepItem.step("Mix @Rolled oats, @Honey, and @Peanut butter, then bake at 175C for 20 minutes.")
        ));

        Recipe granolaBanana = Recipe.newRecipe("Granola Bars");
        granolaBanana.setVariant("Sugarfree, with banana");
        granolaBanana.setBasePortions(16);
        granolaBanana.setPortionType(Recipe.PortionType.PIECE);
        granolaBanana.setIngredientItems(List.of(
                IngredientItem.ingredient("Ripe Bananas", new BigDecimal("3"), Unit.PIECES),
                IngredientItem.ingredient("Peanut Butter", new BigDecimal("120"), Unit.GRAMS),
                IngredientItem.ingredient("Rolled Oats", new BigDecimal("140"), Unit.GRAMS),
                IngredientItem.ingredient("Puffed Rice", new BigDecimal("30"), Unit.GRAMS),
                IngredientItem.ingredient("Dried Fruit", new BigDecimal("100"), Unit.GRAMS)
        ));
        granolaBanana.setStepItems(List.of(
                StepItem.section("Preparation"),
                StepItem.step("Preheat the oven to 180°C."),
                StepItem.step("Line a small oven dish (20 x 20cm) with parchment paper."),
                StepItem.section("The mix"),
                StepItem.step("Mash the @Bananas in a bowl until smooth, then stir in the @Peanut Butter until combined."),
                StepItem.step("Finely chop the @Dried Fruit (large chunks can create weak spots where the bar easily breaks)."),
                StepItem.step("Add the @Oats, @Puffed Rice, and the chopped @fruit to the wet mixture and stir until everything is evenly coated."),
                StepItem.step("Let the mixture rest for 5 minutes such that the oats can soak up the moisture from the bananas."),
                StepItem.section("The baking"),
                StepItem.step("Distribute the mixture on the oven dish and pack tightly (you can use parchment paper and a glass with a flat bottom or another (smaller) oven dish to help)"),
                StepItem.step("Bake for 25 minutes (until the edges become golden)."),
                StepItem.step("Once out of the oven, cut the big piece into 16 smaller bars and lay them out on the wire rack. Make sure to leave enough room between the bars so the steam can escape."),
                StepItem.step("Turn down the oven to 130°C and let the bars dry out for another 15 to 20 minutes."),
                StepItem.step("Let the bars cool down and enjoy!"),
                StepItem.section("Storage"),
                StepItem.paragraph("Because the banana contains a lot of moisture, you can store the bars 1 to 2 days in a dry place or 4 to 5 days in the fridge in an airtight container")
        ));

        Recipe lemon = Recipe.newRecipe("Lemon Olive Oil Cake");
        lemon.setBasePortions(8);
        lemon.setIngredientItems(List.of(
                IngredientItem.ingredient("Olive oil", new BigDecimal("150"), Unit.MILLILITERS),
                IngredientItem.ingredient("Lemons", new BigDecimal("2"), Unit.PIECES),
                IngredientItem.ingredient("Eggs", new BigDecimal("3"), Unit.PIECES)
        ));
        lemon.setStepItems(List.of(
                StepItem.step("Whisk @Eggs, @Olive oil, and zest from @Lemons, then bake at 175C for 40 minutes.")
        ));

        Recipe pancakes = Recipe.newRecipe("Sourdough Pancakes");
        pancakes.setBasePortions(2);
        pancakes.setIngredientItems(List.of(
                IngredientItem.ingredient("Flour", new BigDecimal("250"), Unit.GRAMS),
                IngredientItem.ingredient("Whole milk", new BigDecimal("300"), Unit.MILLILITERS),
                IngredientItem.ingredient("Eggs", new BigDecimal("2"), Unit.PIECES)
        ));
        pancakes.setStepItems(List.of(
                StepItem.step("Whisk @Whole milk and @Eggs together, fold in @Flour, and cook on a griddle.")
        ));

        return List.of(apple, brioche, granolaOrig, granolaBanana, lemon, pancakes);
    }
}
