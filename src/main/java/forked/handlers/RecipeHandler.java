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

package forked.handlers;

import forked.DemoMode;
import forked.RecipeRepository;
import forked.models.IngredientItem;
import forked.models.Recipe;
import forked.models.StepItem;
import forked.models.Unit;
import forked.security.AccessControl;
import forked.views.RecipeViewModels;
import forked.views.RecipeViewModels.GlobalIngredientDto;
import forked.views.RecipeViewModels.IndexViewModel;
import forked.views.RecipeViewModels.IngredientFormRow;
import forked.views.RecipeViewModels.NotebookShellModel;
import forked.views.RecipeViewModels.RecipeDetailModel;
import forked.views.RecipeViewModels.RecipeFormModel;
import forked.views.RecipeViewModels.StepFormRow;
import forked.views.RecipeViewModels.ViewKind;
import forked.views.TextFormat;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.http.NotFoundResponse;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * HTTP and HTMX handlers for browsing, scaling, creating, editing, forking,
 * and deleting recipes in the notebook UI and JSON API.
 */
public class RecipeHandler {

    public record RecipeListResponse(List<Recipe> recipes) {}
    public record HealthStatus(String status, boolean canEdit) {}

    private final AccessControl accessControl;

    public RecipeHandler(AccessControl accessControl) {
        this.accessControl = accessControl;
    }

    public void health(Context ctx) {
        ctx.json(new HealthStatus("ok", accessControl.canEdit(ctx)));
    }

    public void listGlobalIngredientsJson(Context ctx) {
        List<GlobalIngredientDto> items = RecipeRepository.findAllGlobalIngredients().stream()
                .map(GlobalIngredientDto::fromEntity)
                .toList();
        ctx.json(items);
    }

    public void indexPage(Context ctx) {
        List<Recipe> allRecipes = RecipeRepository.findAll(null);
        Set<Character> populatedLetters = RecipeViewModels.computePopulatedLetters(allRecipes);

        Character selectedLetter = parseLetterParam(ctx.queryParam("letter"));
        List<Recipe> visibleRecipes = allRecipes;
        if (selectedLetter != null) {
            char target = selectedLetter;
            visibleRecipes = allRecipes.stream()
                    .filter(r -> RecipeViewModels.letterFor(r.getName()) == target)
                    .toList();
        }

        IndexViewModel indexView = new IndexViewModel(
                visibleRecipes,
                RecipeViewModels.groupRecipesByLetter(visibleRecipes),
                selectedLetter,
                allRecipes.size()
        );

        NotebookShellModel shell = new NotebookShellModel(
                ViewKind.INDEX,
                selectedLetter,
                populatedLetters,
                accessControl.canEdit(ctx),
                effectiveLoginPath(),
                accessControl.isDemoMode(),
                indexView,
                null,
                null
        );
        renderShellOrPage(ctx, shell);
    }

    public void listRecipesOrIndex(Context ctx) {
        if (prefersJson(ctx)) {
            listRecipesJson(ctx);
            return;
        }
        indexPage(ctx);
    }

    public void listRecipesJson(Context ctx) {
        List<Recipe> recipes = RecipeRepository.findAll(ctx.queryParam("q"));
        ctx.json(new RecipeListResponse(recipes));
    }

    public void showRecipe(Context ctx) {
        Recipe recipe = RecipeRepository.findBySlugOrId(ctx.pathParam("slug"))
                .orElseThrow(() -> new NotFoundResponse("Recipe not found"));
        int portions = parsePositiveInt(ctx.queryParam("portions"), recipe.effectiveBasePortions());

        List<Recipe> allRecipes = RecipeRepository.findAll(null);
        Set<Character> populatedLetters = RecipeViewModels.computePopulatedLetters(allRecipes);
        char recipeLetter = RecipeViewModels.letterFor(recipe.getName());
        Character activeLetter = (recipeLetter >= 'A' && recipeLetter <= 'Z') ? recipeLetter : null;

        NotebookShellModel shell = new NotebookShellModel(
                ViewKind.DETAIL,
                activeLetter,
                populatedLetters,
                accessControl.canEdit(ctx),
                effectiveLoginPath(),
                accessControl.isDemoMode(),
                null,
                new RecipeDetailModel(recipe, portions),
                null
        );
        renderShellOrPage(ctx, shell);
    }

    public void scaledIngredients(Context ctx) {
        Recipe recipe = RecipeRepository.findBySlugOrId(ctx.pathParam("slug"))
                .orElseThrow(() -> new NotFoundResponse("Recipe not found"));
        int portions = parsePositiveInt(ctx.queryParam("portions"), recipe.effectiveBasePortions());
        ctx.render("scaledRecipeSections.jte", Map.of(
                "recipe", recipe,
                "targetPortions", portions
        ));
    }

    public void newForm(Context ctx) {
        accessControl.requireWriteAccess(ctx);
        Set<Character> populatedLetters = RecipeViewModels.computePopulatedLetters(RecipeRepository.findAll(null));
        NotebookShellModel shell = new NotebookShellModel(
                ViewKind.FORM,
                null,
                populatedLetters,
                true,
                effectiveLoginPath(),
                accessControl.isDemoMode(),
                null,
                null,
                RecipeFormModel.emptyNew()
        );
        renderShellOrPage(ctx, shell);
    }

    public void editForm(Context ctx) {
        accessControl.requireWriteAccess(ctx);
        Recipe recipe = RecipeRepository.findBySlugOrId(ctx.pathParam("slug"))
                .orElseThrow(() -> new NotFoundResponse("Recipe not found"));

        Set<Character> populatedLetters = RecipeViewModels.computePopulatedLetters(RecipeRepository.findAll(null));
        char recipeLetter = RecipeViewModels.letterFor(recipe.getName());
        Character activeLetter = (recipeLetter >= 'A' && recipeLetter <= 'Z') ? recipeLetter : null;

        NotebookShellModel shell = new NotebookShellModel(
                ViewKind.FORM,
                activeLetter,
                populatedLetters,
                true,
                effectiveLoginPath(),
                accessControl.isDemoMode(),
                null,
                null,
                RecipeFormModel.fromRecipe(recipe)
        );
        renderShellOrPage(ctx, shell);
    }

    public void forkForm(Context ctx) {
        accessControl.requireWriteAccess(ctx);
        Recipe source = RecipeRepository.findBySlugOrId(ctx.pathParam("slug"))
                .orElseThrow(() -> new NotFoundResponse("Recipe not found"));

        Set<Character> populatedLetters = RecipeViewModels.computePopulatedLetters(RecipeRepository.findAll(null));
        char recipeLetter = RecipeViewModels.letterFor(source.getName());
        Character activeLetter = (recipeLetter >= 'A' && recipeLetter <= 'Z') ? recipeLetter : null;

        NotebookShellModel shell = new NotebookShellModel(
                ViewKind.FORM,
                activeLetter,
                populatedLetters,
                true,
                effectiveLoginPath(),
                accessControl.isDemoMode(),
                null,
                null,
                RecipeFormModel.forkFrom(source)
        );
        renderShellOrPage(ctx, shell);
    }

    public void addIngredientRow(Context ctx) {
        accessControl.requireWriteAccess(ctx);
        ctx.render("ingredientRow.jte", Map.of("row", IngredientFormRow.emptyItem()));
    }

    public void addIngredientSectionRow(Context ctx) {
        accessControl.requireWriteAccess(ctx);
        ctx.render("ingredientRow.jte", Map.of("row", IngredientFormRow.emptySection()));
    }

    public void addStepRow(Context ctx) {
        accessControl.requireWriteAccess(ctx);
        ctx.render("stepRow.jte", Map.of("row", StepFormRow.emptyStep()));
    }

    public void addStepSectionRow(Context ctx) {
        accessControl.requireWriteAccess(ctx);
        ctx.render("stepRow.jte", Map.of("row", StepFormRow.emptySection()));
    }

    public void create(Context ctx) {
        accessControl.requireWriteAccess(ctx);

        if (isJsonBody(ctx)) {
            createJson(ctx);
            return;
        }

        if (accessControl.isDemoMode() && RecipeRepository.findAll(null).size() >= DemoMode.MAX_RECIPES) {
            Set<Character> populatedLetters = RecipeViewModels.computePopulatedLetters(RecipeRepository.findAll(null));
            RecipeFormModel limitForm = new RecipeFormModel(
                    null, null, false, null,
                    ctx.formParam("name"), ctx.formParam("variant"),
                    2, Recipe.PortionType.PORTION,
                    List.of(IngredientFormRow.emptyItem()), List.of(StepFormRow.emptyStep()),
                    "Demo limit reached (" + DemoMode.MAX_RECIPES + " recipes). Delete a recipe or wait for the next reset."
            );
            NotebookShellModel shell = new NotebookShellModel(
                    ViewKind.FORM, null, populatedLetters, true, effectiveLoginPath(), accessControl.isDemoMode(), null, null, limitForm
            );
            ctx.status(HttpStatus.UNPROCESSABLE_CONTENT);
            renderShellOrPage(ctx, shell);
            return;
        }

        ParsedForm parsed = parseForm(ctx, null, null);
        if (parsed.errorForm() != null) {
            Set<Character> populatedLetters = RecipeViewModels.computePopulatedLetters(RecipeRepository.findAll(null));
            NotebookShellModel shell = new NotebookShellModel(
                    ViewKind.FORM,
                    null,
                    populatedLetters,
                    true,
                    effectiveLoginPath(),
                accessControl.isDemoMode(),
                    null,
                    null,
                    parsed.errorForm()
            );
            ctx.status(HttpStatus.UNPROCESSABLE_CONTENT);
            renderShellOrPage(ctx, shell);
            return;
        }

        Recipe created = RecipeRepository.create(parsed.recipe());
        if (isHtmx(ctx)) {
            ctx.header("HX-Push-Url", "/recipes/" + created.routeKey());
            List<Recipe> allRecipes = RecipeRepository.findAll(null);
            Set<Character> populatedLetters = RecipeViewModels.computePopulatedLetters(allRecipes);
            char recipeLetter = RecipeViewModels.letterFor(created.getName());
            Character activeLetter = (recipeLetter >= 'A' && recipeLetter <= 'Z') ? recipeLetter : null;

            NotebookShellModel shell = new NotebookShellModel(
                    ViewKind.DETAIL,
                    activeLetter,
                    populatedLetters,
                    true,
                    effectiveLoginPath(),
                accessControl.isDemoMode(),
                    null,
                    new RecipeDetailModel(created, created.effectiveBasePortions()),
                    null
            );
            ctx.status(HttpStatus.CREATED).render("notebookShell.jte", Map.of("shell", shell));
        } else {
            ctx.redirect("/recipes/" + created.routeKey());
        }
    }

    public void createJson(Context ctx) {
        accessControl.requireWriteAccess(ctx);
        if (accessControl.isDemoMode() && RecipeRepository.findAll(null).size() >= DemoMode.MAX_RECIPES) {
            ctx.status(HttpStatus.BAD_REQUEST).json(Map.of(
                    "error", "Demo limit reached (" + DemoMode.MAX_RECIPES + " recipes)."
            ));
            return;
        }
        Recipe incoming = ctx.bodyAsClass(Recipe.class);
        if (incoming.getName() == null || incoming.getName().isBlank()) {
            ctx.status(HttpStatus.BAD_REQUEST).json(Map.of("error", "Recipe name is required"));
            return;
        }
        var toCreate = Recipe.newRecipe(incoming.getName().trim());
        if (incoming.getVariant() != null && !incoming.getVariant().isBlank()) {
            toCreate.setVariant(incoming.getVariant().trim());
        }
        if (incoming.getPortionType() != null) {
            toCreate.setPortionType(incoming.getPortionType());
        }
        if (incoming.getBasePortions() != null && incoming.getBasePortions() > 0) {
            toCreate.setBasePortions(incoming.getBasePortions());
        }
        if (incoming.getIngredientItems() != null) {
            toCreate.getIngredientItems().addAll(incoming.getIngredientItems());
        }
        if (incoming.getStepItems() != null) {
            toCreate.getStepItems().addAll(incoming.getStepItems());
        }
        Recipe created = RecipeRepository.create(toCreate);
        ctx.status(HttpStatus.CREATED).json(created);
    }

    public void update(Context ctx) {
        accessControl.requireWriteAccess(ctx);
        String key = ctx.pathParam("slug");
        Recipe existing = RecipeRepository.findBySlugOrId(key)
                .orElseThrow(() -> new NotFoundResponse("Recipe not found"));

        ParsedForm parsed = parseForm(ctx, existing.getId(), existing.routeKey());
        if (parsed.errorForm() != null) {
            Set<Character> populatedLetters = RecipeViewModels.computePopulatedLetters(RecipeRepository.findAll(null));
            NotebookShellModel shell = new NotebookShellModel(
                    ViewKind.FORM,
                    null,
                    populatedLetters,
                    true,
                    effectiveLoginPath(),
                accessControl.isDemoMode(),
                    null,
                    null,
                    parsed.errorForm()
            );
            ctx.status(HttpStatus.UNPROCESSABLE_CONTENT);
            renderShellOrPage(ctx, shell);
            return;
        }

        Recipe updated = RecipeRepository.updateByKey(key, parsed.recipe())
                .orElseThrow(() -> new NotFoundResponse("Recipe not found"));

        if (isHtmx(ctx)) {
            ctx.header("HX-Push-Url", "/recipes/" + updated.routeKey());
            List<Recipe> allRecipes = RecipeRepository.findAll(null);
            Set<Character> populatedLetters = RecipeViewModels.computePopulatedLetters(allRecipes);
            char recipeLetter = RecipeViewModels.letterFor(updated.getName());
            Character activeLetter = (recipeLetter >= 'A' && recipeLetter <= 'Z') ? recipeLetter : null;

            NotebookShellModel shell = new NotebookShellModel(
                    ViewKind.DETAIL,
                    activeLetter,
                    populatedLetters,
                    true,
                    effectiveLoginPath(),
                accessControl.isDemoMode(),
                    null,
                    new RecipeDetailModel(updated, updated.effectiveBasePortions()),
                    null
            );
            ctx.render("notebookShell.jte", Map.of("shell", shell));
        } else {
            ctx.redirect("/recipes/" + updated.routeKey());
        }
    }

    public void delete(Context ctx) {
        accessControl.requireWriteAccess(ctx);
        boolean deleted = RecipeRepository.deleteByKey(ctx.pathParam("slug"));
        if (!deleted) {
            throw new NotFoundResponse("Recipe not found");
        }
        if (isHtmx(ctx)) {
            ctx.header("HX-Push-Url", "/");
            indexPage(ctx);
        } else {
            ctx.status(HttpStatus.NO_CONTENT);
        }
    }

    private static void renderShellOrPage(Context ctx, NotebookShellModel shell) {
        if (isHtmx(ctx)) {
            ctx.render("notebookShell.jte", Map.of("shell", shell));
        } else {
            ctx.render("index.jte", Map.of("shell", shell));
        }
    }

    private static Character parseLetterParam(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        char c = Character.toUpperCase(raw.trim().charAt(0));
        return (c >= 'A' && c <= 'Z') ? c : null;
    }

    private record ParsedForm(Recipe recipe, RecipeFormModel errorForm) {}

    private static String cleanWhitespace(String raw) {
        return raw == null ? "" : raw.replace('\u00A0', ' ').trim();
    }

    private static ParsedForm parseForm(Context ctx, Integer id, String slug) {
        String name = cleanWhitespace(ctx.formParam("name"));
        String variant = cleanWhitespace(ctx.formParam("variant"));
        boolean isFork = "true".equalsIgnoreCase(ctx.formParam("isFork"));
        String forkedFromSlug = cleanWhitespace(ctx.formParam("forkedFromSlug"));
        if (forkedFromSlug.isEmpty()) {
            forkedFromSlug = null;
        }

        String rawPortions = ctx.formParam("basePortions");
        int basePortions = 2;
        String error = null;
        if (rawPortions != null && !rawPortions.isBlank()) {
            try {
                basePortions = Integer.parseInt(rawPortions.trim());
                if (basePortions < 1) {
                    error = "Base yield must be at least 1.";
                    basePortions = 1;
                }
            } catch (NumberFormatException e) {
                error = "Base yield must be a whole number.";
            }
        }

        Recipe.PortionType portionType = Recipe.PortionType.PORTION;
        String rawPortionType = ctx.formParam("portionType");
        if (rawPortionType != null && !rawPortionType.isBlank()) {
            try {
                portionType = Recipe.PortionType.valueOf(rawPortionType.trim());
            } catch (IllegalArgumentException ignored) {
                portionType = Recipe.PortionType.PORTION;
            }
        }

        List<String> ingTypes = ctx.formParams("ingredientRowType");
        List<String> ingNames = ctx.formParams("ingredientName");
        List<String> ingAmounts = ctx.formParams("ingredientAmount");
        List<String> ingUnits = ctx.formParams("ingredientUnit");

        int rowCount = Math.max(Math.max(ingNames.size(), ingTypes.size()), Math.max(ingAmounts.size(), ingUnits.size()));
        List<IngredientFormRow> preservedIngRows = new ArrayList<>();
        List<IngredientItem> parsedIngredients = new ArrayList<>();

        for (int i = 0; i < rowCount; i++) {
            String rowType = i < ingTypes.size() && ingTypes.get(i) != null ? ingTypes.get(i).trim() : "ITEM";
            boolean isSection = "SECTION".equalsIgnoreCase(rowType);
            String iName = i < ingNames.size() ? cleanWhitespace(ingNames.get(i)) : "";
            String iAmt = i < ingAmounts.size() ? cleanWhitespace(ingAmounts.get(i)) : "";
            String iUnitRaw = i < ingUnits.size() ? cleanWhitespace(ingUnits.get(i)) : "";

            Unit unit = Unit.GRAMS;
            if (!iUnitRaw.isEmpty()) {
                try {
                    unit = Unit.valueOf(iUnitRaw);
                } catch (IllegalArgumentException ignored) {
                    unit = Unit.GRAMS;
                }
            }

            preservedIngRows.add(new IngredientFormRow(isSection, iName, iAmt, unit));

            if (isSection) {
                if (!iName.isEmpty()) {
                    parsedIngredients.add(IngredientItem.section(iName));
                }
                continue;
            }

            if (iName.isEmpty() && iAmt.isEmpty()) {
                continue;
            }
            if (iName.isEmpty()) {
                if (error == null) {
                    error = "Every ingredient with an amount needs a name.";
                }
                continue;
            }
            if (iAmt.isEmpty()) {
                if (error == null) {
                    error = "Please enter an amount for '" + iName + "'.";
                }
                continue;
            }
            try {
                BigDecimal amount = new BigDecimal(iAmt.replace(',', '.'));
                if (amount.compareTo(BigDecimal.ZERO) <= 0) {
                    if (error == null) {
                        error = "Amount for '" + iName + "' must be greater than zero.";
                    }
                    continue;
                }
                parsedIngredients.add(IngredientItem.ingredient(iName, amount, unit));
            } catch (NumberFormatException e) {
                if (error == null) {
                    error = "Invalid numeric amount for '" + iName + "'.";
                }
            }
        }

        if (preservedIngRows.isEmpty()) {
            preservedIngRows.add(IngredientFormRow.emptyItem());
        }

        List<String> rawStepTypes = ctx.formParams("stepRowType");
        List<String> rawSteps = ctx.formParams("stepInstruction");
        int stepCount = Math.max(rawStepTypes.size(), rawSteps.size());

        List<StepFormRow> preservedSteps = new ArrayList<>();
        List<StepItem> parsedSteps = new ArrayList<>();
        for (int i = 0; i < stepCount; i++) {
            String rowType = i < rawStepTypes.size() && rawStepTypes.get(i) != null ? rawStepTypes.get(i).trim() : "STEP";
            boolean isSection = "SECTION".equalsIgnoreCase(rowType);
            boolean isParagraph = "PARAGRAPH".equalsIgnoreCase(rowType);
            String trimmed = TextFormat.temperatures(i < rawSteps.size() ? cleanWhitespace(rawSteps.get(i)) : "");

            preservedSteps.add(new StepFormRow(isSection, isParagraph, trimmed));
            if (!trimmed.isEmpty()) {
                if (isSection) {
                    parsedSteps.add(StepItem.section(trimmed));
                } else if (isParagraph) {
                    parsedSteps.add(StepItem.paragraph(trimmed));
                } else {
                    parsedSteps.add(StepItem.step(trimmed));
                }
            }
        }
        if (preservedSteps.isEmpty()) {
            preservedSteps.add(StepFormRow.emptyStep());
        }

        if (name.isEmpty() && error == null) {
            error = "Recipe name is required.";
        }

        if (error != null) {
            return new ParsedForm(null, new RecipeFormModel(
                    id,
                    slug,
                    isFork,
                    forkedFromSlug,
                    name,
                    variant,
                    basePortions,
                    portionType,
                    preservedIngRows,
                    preservedSteps,
                    error
            ));
        }

        Recipe recipe = Recipe.newRecipe(name);
        recipe.setVariant(variant.isEmpty() ? null : variant);
        recipe.setBasePortions(basePortions);
        recipe.setPortionType(portionType);
        recipe.getIngredientItems().addAll(parsedIngredients);
        recipe.getStepItems().addAll(parsedSteps);
        return new ParsedForm(recipe, null);
    }

    private static Integer parseOptionalInt(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static int parseId(Context ctx) {
        try {
            return Integer.parseInt(ctx.pathParam("id"));
        } catch (NumberFormatException e) {
            throw new NotFoundResponse("Invalid recipe id");
        }
    }

    private static int parsePositiveInt(String raw, int fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            int val = Integer.parseInt(raw.trim());
            return Math.max(1, Math.min(val, 500));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private String effectiveLoginPath() {
        return accessControl.isPasskeyMode() ? accessControl.loginPath() : "";
    }

    private static boolean isHtmx(Context ctx) {
        return "true".equalsIgnoreCase(ctx.header("HX-Request"));
    }

    private static boolean isJsonBody(Context ctx) {
        String contentType = ctx.contentType();
        return contentType != null && contentType.toLowerCase().contains("application/json");
    }

    private static boolean prefersJson(Context ctx) {
        String accept = ctx.header("Accept");
        return accept != null
                && accept.contains("application/json")
                && !accept.contains("text/html");
    }
}
