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

package forked.views;

import forked.models.Ingredient;
import forked.models.IngredientItem;
import forked.models.Recipe;
import forked.models.StepItem;
import forked.models.Unit;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class RecipeViewModels {

    public static final List<Character> ALPHABET = List.of(
            'A', 'B', 'C', 'D', 'E', 'F', 'G', 'H', 'I', 'J', 'K', 'L', 'M',
            'N', 'O', 'P', 'Q', 'R', 'S', 'T', 'U', 'V', 'W', 'X', 'Y', 'Z'
    );

    private RecipeViewModels() {}

    public enum ViewKind {
        INDEX,
        DETAIL,
        FORM
    }

    public record GlobalIngredientDto(
            String name,
            String unit,
            String unitSymbol
    ) {
        public static GlobalIngredientDto fromEntity(Ingredient ing) {
            Unit u = ing.getDefaultUnit() != null ? ing.getDefaultUnit() : Unit.GRAMS;
            return new GlobalIngredientDto(ing.getName(), u.name(), u.symbol());
        }
    }

    public record NotebookShellModel(
            ViewKind kind,
            Character activeLetter,
            Set<Character> populatedLetters,
            boolean canEdit,
            String loginPath,
            boolean demoMode,
            IndexViewModel indexView,
            RecipeDetailModel detailView,
            RecipeFormModel formView
    ) {
        public NotebookShellModel(
                ViewKind kind,
                Character activeLetter,
                Set<Character> populatedLetters,
                boolean canEdit,
                String loginPath,
                IndexViewModel indexView,
                RecipeDetailModel detailView,
                RecipeFormModel formView
        ) {
            this(kind, activeLetter, populatedLetters, canEdit, loginPath, false, indexView, detailView, formView);
        }

        public int demoResetMinutes() {
            return forked.DemoMode.resetIntervalMinutes();
        }

        public String siteTitle() {
            String env = System.getenv("SITE_TITLE");
            return (env == null || env.isBlank()) ? "Recipes" : env.trim();
        }

        public String footerText() {
            String env = System.getenv("SITE_FOOTER_TEXT");
            return (env == null || env.isBlank()) ? "" : env.trim();
        }

        public String footerUrl() {
            String env = System.getenv("SITE_FOOTER_URL");
            return (env == null || env.isBlank()) ? "" : env.trim();
        }

        public String publicBaseUrl() {
            String env = System.getenv("PUBLIC_BASE_URL");
            if (env == null || env.isBlank()) {
                return "";
            }
            String base = env.trim();
            while (base.endsWith("/")) {
                base = base.substring(0, base.length() - 1);
            }
            return base;
        }

        public String publicPageUrl() {
            String base = publicBaseUrl();
            if (kind == ViewKind.DETAIL && detailView != null && detailView.recipe().getId() != null) {
                return base + "/recipes/" + detailView.recipe().routeKey();
            }
            return base.isEmpty() ? "/" : base;
        }

        public String publicPageDisplayUrl() {
            String url = publicPageUrl();
            return url.replaceFirst("^https?://", "");
        }

        public String printFooterLeftText() {
            int year = java.time.Year.now().getValue();
            if (!footerText().isEmpty()) {
                return "\u00A9 " + footerText() + " " + year;
            }
            return "Created by Rafayel Gardishyan";
        }

        public String printPageStyle() {
            String left = escapeCssString(printFooterLeftText());
            String right = publicBaseUrl().isEmpty() ? "" : escapeCssString(publicPageDisplayUrl());
            return """
                    @page {
                      margin: 14mm 14mm 20mm 14mm;
                      @bottom-left {
                        content: "%s";
                        font-family: "Roboto", -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
                        font-size: 8pt;
                        color: #6b655c;
                        vertical-align: top;
                        padding-top: 3mm;
                        border-top: 0.5pt solid #d8d0be;
                        margin-bottom: 6mm;
                      }
                      @bottom-center {
                        content: "";
                        vertical-align: top;
                        padding-top: 3mm;
                        border-top: 0.5pt solid #d8d0be;
                        margin-bottom: 6mm;
                      }
                      @bottom-right {
                        content: "%s";
                        font-family: "Roboto", -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
                        font-size: 8pt;
                        color: #6b655c;
                        vertical-align: top;
                        padding-top: 3mm;
                        border-top: 0.5pt solid #d8d0be;
                        margin-bottom: 6mm;
                      }
                    }""".formatted(left, right);
        }

        private static String escapeCssString(String raw) {
            if (raw == null) {
                return "";
            }
            return raw
                    .replace("\\", "\\\\")
                    .replace("\"", "\\\"")
                    .replace("<", "")
                    .replace(">", "")
                    .replace("\r", " ")
                    .replace("\n", " ");
        }

        public String pageTitle() {
            String title = siteTitle();
            return switch (kind) {
                case DETAIL -> {
                    if (detailView != null && detailView.recipe().getName() != null) {
                        Recipe r = detailView.recipe();
                        yield r.hasVariant()
                                ? r.getName() + " (" + r.getVariant().trim() + ") | " + title
                                : r.getName() + " | " + title;
                    }
                    yield title;
                }
                case FORM -> {
                    if (formView == null) {
                        yield "New Recipe | " + title;
                    }
                    if (formView.isEdit()) {
                        yield "Edit Recipe | " + title;
                    }
                    yield formView.isFork() ? "Fork Recipe | " + title : "New Recipe | " + title;
                }
                case INDEX -> activeLetter != null
                        ? title + " (" + activeLetter + ")"
                        : title;
            };
        }
    }

    public record IndexEntryGroup(
            String title,
            List<Recipe> variants
    ) {
        public boolean isNested() {
            return variants.size() > 1 || (variants.size() == 1 && variants.getFirst().hasVariant());
        }

        public Recipe singleRecipe() {
            return variants.getFirst();
        }
    }

    public record IndexViewModel(
            List<Recipe> recipes,
            Map<Character, List<IndexEntryGroup>> groupedByLetter,
            Character selectedLetter,
            int totalRecipeCount
    ) {}

    public record RecipeDetailModel(
            Recipe recipe,
            int targetPortions
    ) {}

    public record IngredientFormRow(
            boolean sectionHeader,
            String name,
            String amount,
            Unit unit
    ) {
        public static IngredientFormRow emptyItem() {
            return new IngredientFormRow(false, "", "", Unit.GRAMS);
        }

        public static IngredientFormRow emptySection() {
            return new IngredientFormRow(true, "", "", Unit.GRAMS);
        }
    }

    public record StepFormRow(
            boolean sectionHeader,
            boolean unnumbered,
            String text
    ) {
        public static StepFormRow emptyStep() {
            return new StepFormRow(false, false, "");
        }

        public static StepFormRow emptySection() {
            return new StepFormRow(true, false, "");
        }

        public String rowType() {
            if (sectionHeader) {
                return "SECTION";
            }
            return unnumbered ? "PARAGRAPH" : "STEP";
        }
    }

    public record RecipeFormModel(
            Integer id,
            String slug,
            boolean isFork,
            String forkedFromSlug,
            String name,
            String variant,
            int basePortions,
            Recipe.PortionType portionType,
            List<IngredientFormRow> ingredients,
            List<StepFormRow> steps,
            String errorMessage
    ) {
        public boolean isEdit() {
            return id != null;
        }

        public String editKey() {
            return (slug != null && !slug.isBlank()) ? slug : (id != null ? String.valueOf(id) : "");
        }

        public String returnSlug() {
            if (isEdit()) {
                return editKey();
            }
            return (forkedFromSlug != null && !forkedFromSlug.isBlank()) ? forkedFromSlug : null;
        }

        public String formHeading() {
            if (isEdit()) {
                return "Edit Recipe";
            }
            return isFork ? "Fork Recipe" : "New Recipe";
        }

        public static RecipeFormModel emptyNew() {
            return new RecipeFormModel(
                    null,
                    null,
                    false,
                    null,
                    "",
                    "",
                    2,
                    Recipe.PortionType.PORTION,
                    List.of(IngredientFormRow.emptyItem(), IngredientFormRow.emptyItem()),
                    List.of(StepFormRow.emptyStep(), StepFormRow.emptyStep()),
                    null
            );
        }

        public static RecipeFormModel fromRecipe(Recipe recipe) {
            return buildFromRecipe(recipe, recipe.getId(), recipe.routeKey(), false, null,
                    recipe.getVariant() != null ? recipe.getVariant() : "");
        }

        public static RecipeFormModel forkFrom(Recipe source) {
            return buildFromRecipe(source, null, null, true, source.routeKey(), "");
        }

        private static RecipeFormModel buildFromRecipe(
                Recipe recipe,
                Integer targetId,
                String targetSlug,
                boolean fork,
                String sourceSlug,
                String variantValue
        ) {
            List<IngredientFormRow> ingRows = new ArrayList<>();
            for (IngredientItem item : recipe.getIngredientItems()) {
                if (item.isSectionHeader()) {
                    ingRows.add(new IngredientFormRow(true, item.getName(), "", Unit.GRAMS));
                } else {
                    ingRows.add(new IngredientFormRow(
                            false,
                            item.getName(),
                            item.formattedAmount(),
                            item.getUnit() != null ? item.getUnit() : Unit.GRAMS
                    ));
                }
            }
            if (ingRows.isEmpty()) {
                ingRows.add(IngredientFormRow.emptyItem());
            }

            List<StepFormRow> stepRows = new ArrayList<>();
            for (StepItem step : recipe.getStepItems()) {
                stepRows.add(new StepFormRow(step.isSectionHeader(), step.isUnnumbered(), step.getText()));
            }
            if (stepRows.isEmpty()) {
                stepRows.add(StepFormRow.emptyStep());
            }

            return new RecipeFormModel(
                    targetId,
                    targetSlug,
                    fork,
                    sourceSlug,
                    recipe.getName() != null ? recipe.getName() : "",
                    variantValue,
                    recipe.effectiveBasePortions(),
                    recipe.effectivePortionType(),
                    ingRows,
                    stepRows,
                    null
            );
        }
    }

    public static char letterFor(String name) {
        if (name == null || name.isBlank()) {
            return '#';
        }
        String normalized = Normalizer.normalize(name.trim(), Normalizer.Form.NFD);
        for (int i = 0; i < normalized.length(); i++) {
            char c = Character.toUpperCase(normalized.charAt(i));
            if (c >= 'A' && c <= 'Z') {
                return c;
            }
            if (Character.isDigit(c)) {
                return '#';
            }
        }
        return '#';
    }

    public static Set<Character> computePopulatedLetters(List<Recipe> allRecipes) {
        Set<Character> letters = new LinkedHashSet<>();
        for (Recipe r : allRecipes) {
            char c = letterFor(r.getName());
            if (c >= 'A' && c <= 'Z') {
                letters.add(c);
            }
        }
        return letters;
    }

    public static Map<Character, List<IndexEntryGroup>> groupRecipesByLetter(List<Recipe> recipes) {
        Map<Character, Map<String, List<Recipe>>> byLetterAndName = new LinkedHashMap<>();
        for (Recipe recipe : recipes) {
            char letter = letterFor(recipe.getName());
            String nameKey = recipe.getName() == null ? "" : recipe.getName().trim().toLowerCase(Locale.ROOT);
            byLetterAndName
                    .computeIfAbsent(letter, k -> new LinkedHashMap<>())
                    .computeIfAbsent(nameKey, k -> new ArrayList<>())
                    .add(recipe);
        }

        Comparator<Recipe> variantOrder = Comparator
                .comparing((Recipe r) -> r.hasVariant() ? 1 : 0)
                .thenComparing(r -> r.displayVariant().toLowerCase(Locale.ROOT))
                .thenComparingInt(r -> r.getId() != null ? r.getId() : 0);

        Map<Character, List<IndexEntryGroup>> result = new LinkedHashMap<>();
        for (Map.Entry<Character, Map<String, List<Recipe>>> letterEntry : byLetterAndName.entrySet()) {
            List<IndexEntryGroup> groups = new ArrayList<>();
            for (List<Recipe> groupRecipes : letterEntry.getValue().values()) {
                List<Recipe> sorted = groupRecipes.stream().sorted(variantOrder).toList();
                String displayTitle = sorted.getFirst().getName();
                groups.add(new IndexEntryGroup(displayTitle, sorted));
            }
            result.put(letterEntry.getKey(), groups);
        }
        return result;
    }
}
