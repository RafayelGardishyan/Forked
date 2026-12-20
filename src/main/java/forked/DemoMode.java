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
                IngredientItem.section("For the dough"),
                IngredientItem.ingredient("All-Purpose Flour", new BigDecimal("180"), Unit.GRAMS),
                IngredientItem.ingredient("Cold Butter", new BigDecimal("115"), Unit.GRAMS),
                IngredientItem.ingredient("Sugar", new BigDecimal("15"), Unit.GRAMS),
                IngredientItem.ingredient("Salt", new BigDecimal("1"), Unit.PINCHES),
                IngredientItem.ingredient("Ice Water", new BigDecimal("45"), Unit.MILLILITERS),
                IngredientItem.section("For the filling"),
                IngredientItem.ingredient("Tart Apples", new BigDecimal("4"), Unit.PIECES),
                IngredientItem.ingredient("Brown Sugar", new BigDecimal("45"), Unit.GRAMS),
                IngredientItem.ingredient("Cinnamon", new BigDecimal("1"), Unit.TEASPOONS),
                IngredientItem.ingredient("Lemon Juice", new BigDecimal("1"), Unit.TABLESPOONS),
                IngredientItem.ingredient("Cornstarch", new BigDecimal("1"), Unit.TABLESPOONS)
        ));
        apple.setStepItems(List.of(
                StepItem.section("The dough"),
                StepItem.step("Mix the @All-Purpose Flour, @Sugar, and @Salt in a large bowl."),
                StepItem.step("Cut the @Cold Butter into small cubes and rub it into the flour with your fingertips until most pieces are the size of peas."),
                StepItem.step("Add the @Ice Water a spoonful at a time and bring the dough together without overworking it. Flatten into a disc, wrap, and chill in the fridge for 30 minutes."),
                StepItem.section("The filling"),
                StepItem.step("Preheat the oven to 190°C and line a baking tray with parchment paper."),
                StepItem.step("Core and thinly slice the @Apples (about 3 mm thick, peeling is optional)."),
                StepItem.step("Toss the @Apples with the @Brown Sugar, @Cinnamon, @Lemon Juice, and @Cornstarch until evenly coated."),
                StepItem.section("Assembly and baking"),
                StepItem.step("Roll the chilled dough out on a lightly floured surface into a rough 30 cm circle and transfer it to the baking tray."),
                StepItem.step("Arrange the @Apples in the center, leaving a 4 cm border all the way around. Fold the border up and over the edges of the fruit, pleating as you go."),
                StepItem.step("Bake for 35 to 40 minutes until the crust is deeply golden and the juices bubble."),
                StepItem.step("Let the galette rest on the tray for 10 minutes before slicing so the filling sets."),
                StepItem.section("Storage"),
                StepItem.paragraph("Best eaten warm on the day it is baked. Leftovers keep for 2 days covered at room temperature and crisp back up in a 170°C oven for 8 minutes.")
        ));

        Recipe brioche = Recipe.newRecipe("Cinnamon Brioche");
        brioche.setBasePortions(8);
        brioche.setPortionType(Recipe.PortionType.PIECE);
        brioche.setIngredientItems(List.of(
                IngredientItem.section("For the dough"),
                IngredientItem.ingredient("Bread Flour", new BigDecimal("350"), Unit.GRAMS),
                IngredientItem.ingredient("Whole Milk", new BigDecimal("160"), Unit.MILLILITERS),
                IngredientItem.ingredient("Instant Yeast", new BigDecimal("7"), Unit.GRAMS),
                IngredientItem.ingredient("Sugar", new BigDecimal("45"), Unit.GRAMS),
                IngredientItem.ingredient("Eggs", new BigDecimal("1"), Unit.PIECES),
                IngredientItem.ingredient("Butter", new BigDecimal("70"), Unit.GRAMS),
                IngredientItem.ingredient("Salt", new BigDecimal("1"), Unit.TEASPOONS),
                IngredientItem.section("For the filling"),
                IngredientItem.ingredient("Butter", new BigDecimal("50"), Unit.GRAMS),
                IngredientItem.ingredient("Brown Sugar", new BigDecimal("80"), Unit.GRAMS),
                IngredientItem.ingredient("Cinnamon", new BigDecimal("2"), Unit.TEASPOONS)
        ));
        brioche.setStepItems(List.of(
                StepItem.section("The dough"),
                StepItem.step("Warm the @Whole Milk until lukewarm (not hot, or it will kill the yeast) and stir in the @Instant Yeast and a pinch of @Sugar."),
                StepItem.step("Add the @Bread Flour, remaining @Sugar, @Eggs, and @Salt. Knead for 5 minutes until a smooth dough forms."),
                StepItem.step("Add the softened @Butter a few cubes at a time, kneading for another 6 to 8 minutes until the dough is elastic and pulls away from the sides of the bowl."),
                StepItem.step("Cover the bowl and let the dough rise in a warm spot for 1 to 2 hours until doubled in size."),
                StepItem.section("Shaping and proofing"),
                StepItem.step("Mix the @Brown Sugar and @Cinnamon in a small bowl."),
                StepItem.step("Roll the dough out on a lightly floured surface into a rectangle of roughly 35 x 25 cm."),
                StepItem.step("Spread the soft @Butter evenly over the dough, leaving a 1 cm strip bare along one long edge, then scatter the @Brown Sugar and @Cinnamon mix over top."),
                StepItem.step("Roll tightly into a log starting from the filled long edge and slice into 8 even rolls (unflavored dental floss works cleanly without squishing them)."),
                StepItem.step("Place the rolls in a lined 22 x 22 cm baking dish, cover, and proof for 45 minutes until puffy."),
                StepItem.section("Baking"),
                StepItem.step("Preheat the oven to 180°C."),
                StepItem.step("Bake for 22 to 25 minutes until golden brown on top. If they brown too fast after 15 minutes, lay a loose sheet of foil over the dish."),
                StepItem.step("Let them cool in the dish for 10 minutes before serving."),
                StepItem.section("Storage"),
                StepItem.paragraph("Store in an airtight container for 2 to 3 days at room temperature. Reheat individual rolls for 20 seconds in the microwave or 5 minutes in a warm oven.")
        ));

        Recipe granolaOrig = Recipe.newRecipe("Granola Bars");
        granolaOrig.setBasePortions(16);
        granolaOrig.setPortionType(Recipe.PortionType.PIECE);
        granolaOrig.setIngredientItems(List.of(
                IngredientItem.ingredient("Rolled Oats", new BigDecimal("200"), Unit.GRAMS),
                IngredientItem.ingredient("Honey", new BigDecimal("100"), Unit.GRAMS),
                IngredientItem.ingredient("Peanut Butter", new BigDecimal("100"), Unit.GRAMS),
                IngredientItem.ingredient("Almonds", new BigDecimal("60"), Unit.GRAMS),
                IngredientItem.ingredient("Pumpkin Seeds", new BigDecimal("40"), Unit.GRAMS),
                IngredientItem.ingredient("Salt", new BigDecimal("1"), Unit.PINCHES)
        ));
        granolaOrig.setStepItems(List.of(
                StepItem.section("Preparation"),
                StepItem.step("Preheat the oven to 170°C and line a 20 x 20 cm oven dish with parchment paper."),
                StepItem.step("Roughly chop the @Almonds so there are no huge pieces that make slicing difficult."),
                StepItem.step("Spread the @Rolled Oats, @Almonds, and @Pumpkin Seeds on a tray and toast for 8 minutes until lightly fragrant, then transfer to a large bowl."),
                StepItem.section("The mix"),
                StepItem.step("Gently warm the @Honey, @Peanut Butter, and @Salt in a small saucepan over low heat for 2 minutes, stirring until smooth and pourable."),
                StepItem.step("Pour the warm mixture over the toasted @Oats and stir thoroughly until every flake is coated."),
                StepItem.section("Baking"),
                StepItem.step("Press the mixture firmly and evenly into the lined dish (use the flat bottom of a glass over parchment paper to compact it well so the bars hold together)."),
                StepItem.step("Bake for 18 to 20 minutes until the edges turn golden brown."),
                StepItem.step("Let cool completely in the dish for at least 45 minutes before lifting out and slicing into 16 bars."),
                StepItem.section("Storage"),
                StepItem.paragraph("Keeps well in an airtight container at room temperature for up to 7 days, or in the fridge for 2 weeks for a firmer bite.")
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
                IngredientItem.ingredient("Eggs", new BigDecimal("3"), Unit.PIECES),
                IngredientItem.ingredient("Sugar", new BigDecimal("180"), Unit.GRAMS),
                IngredientItem.ingredient("Olive Oil", new BigDecimal("150"), Unit.MILLILITERS),
                IngredientItem.ingredient("Whole Milk", new BigDecimal("120"), Unit.MILLILITERS),
                IngredientItem.ingredient("Lemons", new BigDecimal("2"), Unit.PIECES),
                IngredientItem.ingredient("All-Purpose Flour", new BigDecimal("220"), Unit.GRAMS),
                IngredientItem.ingredient("Baking Powder", new BigDecimal("2"), Unit.TEASPOONS),
                IngredientItem.ingredient("Salt", new BigDecimal("1"), Unit.PINCHES)
        ));
        lemon.setStepItems(List.of(
                StepItem.section("Preparation"),
                StepItem.step("Preheat the oven to 175°C. Grease a 20 cm round cake tin and line the bottom with parchment paper."),
                StepItem.step("Finely grate the zest of the @Lemons and squeeze out the juice (you want roughly 50 ml of juice)."),
                StepItem.section("The batter"),
                StepItem.step("Whisk the @Eggs and @Sugar together in a large bowl for 2 to 3 minutes until pale and slightly thickened."),
                StepItem.step("Slowly whisk in the @Olive Oil, then add the @Whole Milk, lemon zest, and lemon juice."),
                StepItem.step("Sift in the @All-Purpose Flour, @Baking Powder, and @Salt and fold gently with a spatula just until no dry pockets remain."),
                StepItem.section("Baking"),
                StepItem.step("Pour the batter into the prepared tin and tap it gently on the counter once to release large air bubbles."),
                StepItem.step("Bake for 38 to 42 minutes until the top is golden and a skewer inserted in the center comes out clean."),
                StepItem.step("Let the cake cool in the tin for 15 minutes, then turn it out onto a wire rack to cool completely."),
                StepItem.section("Storage"),
                StepItem.paragraph("Olive oil cakes stay moist for a long time. Keep covered at room temperature for 3 to 4 days (it actually tastes even better on day two).")
        ));

        Recipe pancakes = Recipe.newRecipe("Sourdough Pancakes");
        pancakes.setBasePortions(2);
        pancakes.setIngredientItems(List.of(
                IngredientItem.ingredient("Sourdough Discard", new BigDecimal("150"), Unit.GRAMS),
                IngredientItem.ingredient("All-Purpose Flour", new BigDecimal("180"), Unit.GRAMS),
                IngredientItem.ingredient("Whole Milk", new BigDecimal("240"), Unit.MILLILITERS),
                IngredientItem.ingredient("Eggs", new BigDecimal("2"), Unit.PIECES),
                IngredientItem.ingredient("Melted Butter", new BigDecimal("30"), Unit.GRAMS),
                IngredientItem.ingredient("Sugar", new BigDecimal("1"), Unit.TABLESPOONS),
                IngredientItem.ingredient("Baking Powder", new BigDecimal("2"), Unit.TEASPOONS),
                IngredientItem.ingredient("Salt", new BigDecimal("1"), Unit.PINCHES)
        ));
        pancakes.setStepItems(List.of(
                StepItem.section("The batter"),
                StepItem.step("Whisk the @Sourdough Discard, @Whole Milk, @Eggs, and @Melted Butter together in a bowl until smooth."),
                StepItem.step("Add the @All-Purpose Flour, @Sugar, @Baking Powder, and @Salt. Stir gently until just combined (a few small lumps are fine; overmixing makes tough pancakes)."),
                StepItem.step("Let the batter rest for 10 minutes so the flour hydrates and the baking powder starts working."),
                StepItem.section("Cooking"),
                StepItem.step("Heat a non-stick skillet or cast-iron pan over medium heat and brush lightly with a bit of butter or oil."),
                StepItem.step("Pour about 60 ml of batter per pancake into the pan and cook for 2 to 3 minutes until bubbles appear across the surface and the edges look set."),
                StepItem.step("Flip and cook for another 1 to 2 minutes until golden brown on the underside."),
                StepItem.paragraph("Keep cooked pancakes warm in a 90°C oven on a wire rack while finishing the rest of the batch.")
        ));

        return List.of(apple, brioche, granolaOrig, granolaBanana, lemon, pancakes);
    }
}
