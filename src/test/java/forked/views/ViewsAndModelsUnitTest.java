/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked.views;

import forked.models.Ingredient;
import forked.models.IngredientItem;
import forked.models.Recipe;
import forked.models.StepItem;
import forked.models.Unit;
import forked.models.UnitConverter;
import forked.views.RecipeViewModels.GlobalIngredientDto;
import forked.views.RecipeViewModels.IndexEntryGroup;
import forked.views.RecipeViewModels.IngredientFormRow;
import forked.views.RecipeViewModels.NotebookShellModel;
import forked.views.RecipeViewModels.RecipeDetailModel;
import forked.views.RecipeViewModels.RecipeFormModel;
import forked.views.RecipeViewModels.StepFormRow;
import forked.views.RecipeViewModels.ViewKind;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ViewsAndModelsUnitTest {

    @Test
    void recipeModelSlugAndDefaultsCoverCornerCases() {
        assertEquals("recipe", Recipe.baseSlugFor(null, null));
        assertEquals("recipe", Recipe.baseSlugFor("   ", "!!!"));
        assertEquals("creme-brulee-vanilla", Recipe.baseSlugFor("Crème Brûlée", "Vanilla"));
        assertEquals("spicy", Recipe.baseSlugFor("", "Spicy"));
        assertEquals("new-recipe", Recipe.baseSlugFor("new", null));
        assertEquals("form-recipe", Recipe.baseSlugFor("Form", ""));
        assertEquals("editor-recipe", Recipe.baseSlugFor("EDITOR", null));
        assertEquals("api-recipe", Recipe.baseSlugFor("api", null));

        Recipe r = new Recipe();
        r.setId(42);
        r.setBasePortions(null);
        r.setPortionType(null);
        assertEquals(1, r.effectiveBasePortions());
        assertEquals(Recipe.PortionType.PORTION, r.effectivePortionType());
        assertEquals("42", r.routeKey());
        assertFalse(r.hasVariant());
        assertEquals("Original", r.displayVariant());

        r.setBasePortions(0);
        assertEquals(1, r.effectiveBasePortions());
        r.setSlug("pasta");
        r.setVariant("  Spicy ");
        assertEquals("pasta", r.routeKey());
        assertTrue(r.hasVariant());
        assertEquals("Spicy", r.displayVariant());
    }

    @Test
    void ingredientItemAndUnitConverterCoverNullAndScalingEdgeCases() {
        IngredientItem section = IngredientItem.section("For the sauce");
        assertTrue(section.isSectionHeader());
        assertFalse(section.hasAmountText());
        assertEquals("", section.formattedAmount());
        assertEquals("", section.formattedScaledAmount(2, 4));

        IngredientItem numeric = IngredientItem.ingredient("Flour", new BigDecimal("100.00"), null);
        assertEquals(Unit.GRAMS, numeric.getUnit());
        assertEquals("100", numeric.formattedAmount());
        assertEquals("100", numeric.formattedScaledAmount(0, 4));
        assertEquals("100", numeric.formattedScaledAmount(2, 0));
        assertEquals("100", numeric.formattedScaledAmount(2, 2));
        assertEquals("150", numeric.formattedScaledAmount(2, 3));
        assertEquals("33.33", numeric.formattedScaledAmount(3, 1));

        IngredientItem textBlank = IngredientItem.textIngredient("Water", "   ");
        assertFalse(textBlank.hasAmountText());
        assertEquals("", textBlank.formattedAmount());
        assertEquals("", textBlank.formattedScaledAmount(2, 4));

        IngredientItem textVal = IngredientItem.textIngredient("Salt", "  to taste  ");
        assertTrue(textVal.hasAmountText());
        assertEquals("to taste", textVal.formattedAmount());
        assertEquals("to taste", textVal.formattedScaledAmount(2, 8));

        assertEquals("Text", Unit.TEXT.inputLabel());
        assertEquals("Grams (g)", Unit.GRAMS.inputLabel());

        UnitConverter converter = new UnitConverter();
        assertNull(converter.convertToDatabaseColumn(null));
        assertEquals("TEXT", converter.convertToDatabaseColumn(Unit.TEXT));
        assertEquals(Unit.GRAMS, converter.convertToEntityAttribute(null));
        assertEquals(Unit.GRAMS, converter.convertToEntityAttribute("   "));
        assertEquals(Unit.GRAMS, converter.convertToEntityAttribute("UNKNOWN_LEGACY_UNIT"));
        assertEquals(Unit.TABLESPOONS, converter.convertToEntityAttribute(" TABLESPOONS "));
    }

    @Test
    void textFormatCoversNullsTitleCaseAndSentenceBoundaries() {
        assertNull(TextFormat.temperatures(null));
        assertEquals("", TextFormat.temperatures(""));
        assertEquals("180°C and 350°F", TextFormat.temperatures("180C and 350 F"));

        assertEquals("", TextFormat.titleCase(null));
        assertEquals("   ", TextFormat.titleCase("   "));
        assertEquals("All-Purpose Flour (Unbleached)/Whole-Wheat",
                TextFormat.titleCase("all-purpose flour (unbleached)/whole-wheat"));
        assertEquals("2% Milk", TextFormat.titleCase("2% milk"));

        assertEquals("", TextFormat.formatMentionForPosition(null, true));
        assertEquals("", TextFormat.formatMentionForPosition("", false));
        assertEquals("Ripe bananas", TextFormat.formatMentionForPosition("RIPE BANANAS", true));
        assertEquals("ripe bananas", TextFormat.formatMentionForPosition("RIPE BANANAS", false));
        assertEquals("100% Cocoa", TextFormat.formatMentionForPosition("100% COCOA", true));

        assertTrue(TextFormat.isSentenceStart("@flour", 0));
        assertTrue(TextFormat.isSentenceStart("Mix well. \"@flour\"", 11));
        assertTrue(TextFormat.isSentenceStart("Done!\n(@flour)", 7));
        assertTrue(TextFormat.isSentenceStart("Ready? [@flour]", 8));
        assertFalse(TextFormat.isSentenceStart("Add @flour", 4));
    }

    @Test
    void stepTokenizerCoversPartialInflectionsMultiGroupsSectionsAndEdgeCases() {
        assertTrue(StepTokenizer.tokenize(null, List.of(), 2, 2).isEmpty());
        assertTrue(StepTokenizer.tokenize("", List.of(), 2, 2).isEmpty());

        // Only blank/section items -> grouped is empty -> plain text with measures
        List<IngredientItem> sectionOnly = List.of(
                IngredientItem.section("Dough"),
                IngredientItem.ingredient("   ", new BigDecimal("10"), Unit.GRAMS)
        );
        var plainSegs = StepTokenizer.tokenize("Bake @dough for 10 min.", sectionOnly, 2, 2);
        assertTrue(plainSegs.stream().noneMatch(StepTokenizer.StepSegment::isIngredient));
        assertTrue(plainSegs.stream().anyMatch(s -> s.isMeasure() && "10 min".equals(s.text())));

        // Same ingredient in two sections + multi-group partial match + inflections (-ies, -oes, -ches, -ss)
        List<IngredientItem> items = List.of(
                IngredientItem.section("For the dough"),
                IngredientItem.ingredient("Butter", new BigDecimal("70"), Unit.GRAMS),
                IngredientItem.ingredient("Brown Sugar", new BigDecimal("50"), Unit.GRAMS),
                IngredientItem.section("For the filling"),
                IngredientItem.ingredient("Butter", new BigDecimal("50"), Unit.GRAMS),
                IngredientItem.ingredient("White Sugar", new BigDecimal("80"), Unit.GRAMS),
                IngredientItem.ingredient("Potatoes", new BigDecimal("4"), Unit.PIECES),
                IngredientItem.ingredient("Cherries", new BigDecimal("200"), Unit.GRAMS),
                IngredientItem.ingredient("Peaches", new BigDecimal("2"), Unit.PIECES),
                IngredientItem.ingredient("Lemongrass", new BigDecimal("1"), Unit.PIECES),
                IngredientItem.textIngredient("Water", "")
        );

        var segs = StepTokenizer.tokenize(
                "Add @butter, @sugar, @potato, @cherry, @peach, @lemongrass, @water, email@butter.com, and @butterscotch.",
                items, 2, 2
        );
        List<StepTokenizer.StepSegment> mentions = segs.stream().filter(StepTokenizer.StepSegment::isIngredient).toList();
        assertEquals(7, mentions.size());
        assertEquals("70 g (For the dough) · 50 g (For the filling)", mentions.get(0).amountTooltip());
        assertEquals("50 g (Brown Sugar) · 80 g (White Sugar)", mentions.get(1).amountTooltip());
        assertEquals("4 pcs", mentions.get(2).amountTooltip());
        assertEquals("200 g", mentions.get(3).amountTooltip());
        assertEquals("2 pcs", mentions.get(4).amountTooltip());
        assertEquals("1 pc", mentions.get(5).amountTooltip());
        assertEquals("", mentions.get(6).amountTooltip());

        // Duplicate ingredient without section headers
        List<IngredientItem> unsectionedDupes = List.of(
                IngredientItem.ingredient("Salt", new BigDecimal("5"), Unit.GRAMS),
                IngredientItem.ingredient("Salt", new BigDecimal("3"), Unit.GRAMS)
        );
        var dupSegs = StepTokenizer.tokenize("Season with @salt.", unsectionedDupes, 2, 2);
        var saltMention = dupSegs.stream().filter(StepTokenizer.StepSegment::isIngredient).findFirst().orElseThrow();
        assertEquals("5 g · 3 g", saltMention.amountTooltip());

        // 3+ word ingredient subphrases and exact-vs-partial disambiguation
        List<IngredientItem> multiWord = List.of(
                IngredientItem.ingredient("Olive Oil", new BigDecimal("15"), Unit.MILLILITERS),
                IngredientItem.ingredient("Extra Virgin Olive Oil", new BigDecimal("30"), Unit.MILLILITERS)
        );
        var mwSegs = StepTokenizer.tokenize("Cook in @olive oil, finish with @virgin olive.", multiWord, 2, 2);
        var mwMentions = mwSegs.stream().filter(StepTokenizer.StepSegment::isIngredient).toList();
        assertEquals(2, mwMentions.size());
        assertEquals("15 ml", mwMentions.get(0).amountTooltip());
        assertEquals("30 ml", mwMentions.get(1).amountTooltip());
    }

    @Test
    void recipeViewModelsCoverAllShellFormAndGroupingBranches() {
        Ingredient nullUnitIng = new Ingredient("Mystery", null);
        GlobalIngredientDto dtoNull = GlobalIngredientDto.fromEntity(nullUnitIng);
        assertEquals("GRAMS", dtoNull.unit());
        assertEquals("g", dtoNull.unitSymbol());

        Ingredient textIng = new Ingredient("Salt", Unit.TEXT);
        GlobalIngredientDto dtoText = GlobalIngredientDto.fromEntity(textIng);
        assertEquals("TEXT", dtoText.unit());
        assertEquals("text", dtoText.unitSymbol());

        assertEquals("", NotebookShellModel.normalizePublicBaseUrl(null));
        assertEquals("", NotebookShellModel.normalizePublicBaseUrl("   "));
        assertEquals("https://recipes.example.com",
                NotebookShellModel.normalizePublicBaseUrl("https://recipes.example.com///"));

        assertEquals("Created by Rafayel Gardishyan", NotebookShellModel.printFooterLeftText(""));
        assertTrue(NotebookShellModel.printFooterLeftText("My Kitchen").startsWith("\u00A9 My Kitchen "));

        assertEquals("", NotebookShellModel.escapeCssString(null));
        assertEquals("a\\\\b\\\"cb d e", NotebookShellModel.escapeCssString("a\\b\"c<b>\rd\ne"));

        Recipe detailed = Recipe.newRecipe("Granola");
        detailed.setId(7);
        detailed.setSlug("granola-honey");
        detailed.setVariant("With honey");

        NotebookShellModel detailShell = new NotebookShellModel(
                ViewKind.DETAIL, 'G', Set.of('G'), true, "/login", true,
                null, new RecipeDetailModel(detailed, 4), null
        );
        assertEquals("Granola (With honey) | Recipes", detailShell.pageTitle());
        assertEquals("https://r.dev/recipes/granola-honey", detailShell.publicPageUrl("https://r.dev"));
        assertEquals("/recipes/granola-honey", detailShell.publicPageDisplayUrl());
        assertEquals(5, detailShell.demoResetMinutes());
        assertEquals("", detailShell.footerUrl());
        assertTrue(detailShell.printPageStyle().contains("@page"));

        NotebookShellModel detailNullShell = new NotebookShellModel(
                ViewKind.DETAIL, null, Set.of(), false, "/login", null, null, null
        );
        assertEquals("Recipes", detailNullShell.pageTitle());
        assertEquals("/", detailNullShell.publicPageUrl(""));
        assertEquals("https://r.dev", detailNullShell.publicPageUrl("https://r.dev"));

        NotebookShellModel indexLetterShell = new NotebookShellModel(
                ViewKind.INDEX, 'G', Set.of('G'), false, "/login", null, null, null
        );
        assertEquals("Recipes (G)", indexLetterShell.pageTitle());

        NotebookShellModel formNullShell = new NotebookShellModel(
                ViewKind.FORM, null, Set.of(), true, "/login", null, null, null
        );
        assertEquals("New Recipe | Recipes", formNullShell.pageTitle());

        Recipe emptyRecipe = new Recipe();
        emptyRecipe.setId(9);
        RecipeFormModel editModel = RecipeFormModel.fromRecipe(emptyRecipe);
        assertTrue(editModel.isEdit());
        assertEquals("9", editModel.editKey());
        assertEquals("9", editModel.returnSlug());
        assertEquals("Edit Recipe", editModel.formHeading());
        assertEquals(1, editModel.ingredients().size());
        assertEquals(1, editModel.steps().size());

        NotebookShellModel editShell = new NotebookShellModel(
                ViewKind.FORM, null, Set.of(), true, "/login", null, null, editModel
        );
        assertEquals("Edit Recipe | Recipes", editShell.pageTitle());

        Recipe withSection = Recipe.newRecipe("Tart");
        withSection.setId(11);
        withSection.setSlug("tart");
        withSection.setIngredientItems(List.of(
                IngredientItem.section("Crust"),
                IngredientItem.ingredient("Flour", new BigDecimal("100"), Unit.GRAMS)
        ));
        withSection.setStepItems(List.of(StepItem.section("Prep"), StepItem.paragraph("Note"), StepItem.step("Bake")));
        RecipeFormModel forkModel = RecipeFormModel.forkFrom(withSection);
        assertFalse(forkModel.isEdit());
        assertEquals("", forkModel.editKey());
        assertEquals("tart", forkModel.returnSlug());
        assertEquals("Fork Recipe", forkModel.formHeading());
        assertEquals("SECTION", forkModel.steps().get(0).rowType());
        assertEquals("PARAGRAPH", forkModel.steps().get(1).rowType());
        assertEquals("STEP", forkModel.steps().get(2).rowType());

        RecipeFormModel newModel = RecipeFormModel.emptyNew();
        assertNull(newModel.returnSlug());
        assertEquals("New Recipe", newModel.formHeading());
        assertTrue(IngredientFormRow.emptySection().sectionHeader());
        assertTrue(StepFormRow.emptySection().sectionHeader());

        assertEquals('#', RecipeViewModels.letterFor(null));
        assertEquals('#', RecipeViewModels.letterFor("   "));
        assertEquals('#', RecipeViewModels.letterFor("123 Cake"));
        assertEquals('#', RecipeViewModels.letterFor("***"));
        assertEquals('E', RecipeViewModels.letterFor("Éclair"));

        Recipe numRecipe = Recipe.newRecipe("123 Pie");
        numRecipe.setId(1);
        Recipe blankName = new Recipe();
        blankName.setId(2);
        assertTrue(RecipeViewModels.computePopulatedLetters(List.of(numRecipe, blankName)).isEmpty());

        Recipe v1 = Recipe.newRecipe("Pasta");
        v1.setId(10);
        v1.setVariant("Spicy");
        Recipe v2 = Recipe.newRecipe("Pasta");
        v2.setId(11);
        Map<Character, List<IndexEntryGroup>> grouped = RecipeViewModels.groupRecipesByLetter(List.of(v1, v2, blankName));
        IndexEntryGroup pastaGroup = grouped.get('P').getFirst();
        assertTrue(pastaGroup.isNested());
        assertEquals(v2, pastaGroup.singleRecipe());
    }
}
