/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import forked.DemoMode;
import forked.RecipeRepository;
import forked.handlers.ApiDocsHandler;
import forked.handlers.ApiDtos;
import forked.handlers.ApiDtos.ErrorResponse;
import forked.handlers.ApiDtos.RecipeDetailDto;
import forked.handlers.ApiDtos.RecipeIngredientsResponse;
import forked.handlers.ApiDtos.RecipeListResponse;
import forked.handlers.ApiDtos.RecipeSummaryDto;
import forked.handlers.ApiDtos.RecipeWriteRequest;
import forked.handlers.ApiDtos.ValidationResult;
import forked.models.Ingredient;
import forked.models.IngredientMatcher;
import forked.models.IngredientMatcher.IngredientHint;
import forked.models.Recipe;
import forked.security.AccessControl;
import forked.views.RecipeViewModels;
import io.javalin.http.Context;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Defines and executes the MCP tools and resources exposed by Forked's optional MCP server.
 * Delegates persistence, scaling, and validation to {@link RecipeRepository} and {@link ApiDtos}
 * so MCP behavior matches {@code /api/v1} identically.
 */
final class McpTools {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final List<Map<String, Object>> TOOL_DEFINITIONS = buildToolDefinitions();
    private static final List<Map<String, Object>> RESOURCE_DEFINITIONS = buildResourceDefinitions();
    private static final List<Map<String, Object>> RESOURCE_TEMPLATES = buildResourceTemplates();

    private McpTools() {}

    static List<Map<String, Object>> toolDefinitions() {
        return TOOL_DEFINITIONS;
    }

    static List<Map<String, Object>> resourceDefinitions() {
        return RESOURCE_DEFINITIONS;
    }

    static List<Map<String, Object>> resourceTemplates() {
        return RESOURCE_TEMPLATES;
    }

    static boolean isWriteTool(String name) {
        return "create_recipe".equals(name)
                || "update_recipe".equals(name)
                || "delete_recipe".equals(name);
    }

    static boolean hasTool(String name) {
        return "list_recipes".equals(name)
                || "get_recipe".equals(name)
                || "get_recipe_ingredients".equals(name)
                || isWriteTool(name);
    }

    static Map<String, Object> callTool(
            String name,
            JsonNode args,
            AccessControl accessControl,
            Context ctx
    ) {
        return switch (name) {
            case "list_recipes" -> listRecipes(args);
            case "get_recipe" -> getRecipe(args);
            case "get_recipe_ingredients" -> getRecipeIngredients(args);
            case "create_recipe" -> createRecipe(args, accessControl);
            case "update_recipe" -> updateRecipe(args);
            case "delete_recipe" -> deleteRecipe(args);
            default -> errorResult("Unknown tool: " + name);
        };
    }

    static Optional<Map<String, Object>> readResource(String uri) {
        if ("forked://guide".equals(uri)) {
            return Optional.of(Map.of(
                    "contents", List.of(Map.of(
                            "uri", uri,
                            "mimeType", "text/markdown",
                            "text", ApiDocsHandler.agentGuideMarkdown()
                    ))
            ));
        }
        if ("forked://recipes".equals(uri)) {
            List<RecipeSummaryDto> summaries = RecipeRepository.findAll(null).stream()
                    .map(RecipeSummaryDto::from)
                    .toList();
            return Optional.of(Map.of(
                    "contents", List.of(Map.of(
                            "uri", uri,
                            "mimeType", "application/json",
                            "text", toJson(new RecipeListResponse(summaries, summaries.size()))
                    ))
            ));
        }
        if (uri != null && uri.startsWith("forked://recipes/")) {
            String slug = uri.substring("forked://recipes/".length()).trim();
            Optional<Recipe> found = RecipeRepository.findBySlugOrId(slug);
            if (found.isEmpty()) {
                return Optional.empty();
            }
            return Optional.of(Map.of(
                    "contents", List.of(Map.of(
                            "uri", uri,
                            "mimeType", "application/json",
                            "text", toJson(RecipeDetailDto.from(found.get(), null))
                    ))
            ));
        }
        return Optional.empty();
    }

    private static Map<String, Object> listRecipes(JsonNode args) {
        String q = textArg(args, "q");
        String letterRaw = textArg(args, "letter");
        boolean full = args != null && args.path("full").asBoolean(false);

        List<Recipe> recipes = RecipeRepository.findAll(q);
        if (letterRaw != null && !letterRaw.isBlank()) {
            char target = Character.toUpperCase(letterRaw.trim().charAt(0));
            if (target >= 'A' && target <= 'Z') {
                recipes = recipes.stream()
                        .filter(r -> RecipeViewModels.letterFor(r.getName()) == target)
                        .toList();
            }
        }
        List<?> items = full
                ? recipes.stream().map(r -> RecipeDetailDto.from(r, null)).toList()
                : recipes.stream().map(RecipeSummaryDto::from).toList();
        return okJsonResult(new RecipeListResponse(items, items.size()));
    }

    private static Map<String, Object> getRecipe(JsonNode args) {
        String slug = textArg(args, "slug");
        if (slug == null || slug.isBlank()) {
            return errorResult("Argument 'slug' is required.");
        }
        Integer portions = parsePortionsArg(args);
        if (portions != null && (portions < 1 || portions > 500)) {
            return errorResult("Argument 'portions' must be between 1 and 500.");
        }
        Optional<Recipe> found = RecipeRepository.findBySlugOrId(slug);
        if (found.isEmpty()) {
            return errorResult("Recipe not found: " + slug);
        }
        return okJsonResult(RecipeDetailDto.from(found.get(), portions));
    }

    private static Map<String, Object> getRecipeIngredients(JsonNode args) {
        String slug = textArg(args, "slug");
        if (slug == null || slug.isBlank()) {
            return errorResult("Argument 'slug' is required.");
        }
        Integer portions = parsePortionsArg(args);
        if (portions != null && (portions < 1 || portions > 500)) {
            return errorResult("Argument 'portions' must be between 1 and 500.");
        }
        Optional<Recipe> found = RecipeRepository.findBySlugOrId(slug);
        if (found.isEmpty()) {
            return errorResult("Recipe not found: " + slug);
        }
        return okJsonResult(RecipeIngredientsResponse.from(found.get(), portions));
    }

    private static Map<String, Object> createRecipe(JsonNode args, AccessControl accessControl) {
        if (accessControl.isDemoMode() && RecipeRepository.findAll(null).size() >= DemoMode.MAX_RECIPES) {
            return errorJsonResult(ErrorResponse.simple(
                    "Demo limit reached (" + DemoMode.MAX_RECIPES + " recipes).",
                    "DEMO_LIMIT_REACHED"
            ));
        }
        RecipeWriteRequest writeReq = parseWriteRequest(args);
        if (writeReq == null) {
            return errorResult("Invalid recipe arguments.");
        }
        ValidationResult validation = ApiDtos.validateAndConvert(writeReq);
        if (!validation.isValid()) {
            return errorJsonResult(new ErrorResponse("Validation failed", "VALIDATION_ERROR", validation.errors()));
        }
        List<Ingredient> existingIngredients = RecipeRepository.findAllGlobalIngredients();
        List<IngredientHint> hints = IngredientMatcher.findHints(
                validation.recipe().getIngredientItems(),
                existingIngredients
        );
        Recipe created = RecipeRepository.create(validation.recipe());
        return okJsonResult(writeResponseWithHints(RecipeDetailDto.from(created, null), hints));
    }

    private static Map<String, Object> updateRecipe(JsonNode args) {
        String slug = textArg(args, "slug");
        if (slug == null || slug.isBlank()) {
            return errorResult("Argument 'slug' is required.");
        }
        if (RecipeRepository.findBySlugOrId(slug).isEmpty()) {
            return errorResult("Recipe not found: " + slug);
        }
        RecipeWriteRequest writeReq = parseWriteRequest(args);
        if (writeReq == null) {
            return errorResult("Invalid recipe arguments.");
        }
        ValidationResult validation = ApiDtos.validateAndConvert(writeReq);
        if (!validation.isValid()) {
            return errorJsonResult(new ErrorResponse("Validation failed", "VALIDATION_ERROR", validation.errors()));
        }
        List<Ingredient> existingIngredients = RecipeRepository.findAllGlobalIngredients();
        List<IngredientHint> hints = IngredientMatcher.findHints(
                validation.recipe().getIngredientItems(),
                existingIngredients
        );
        Recipe updated = RecipeRepository.updateByKey(slug, validation.recipe()).orElse(null);
        if (updated == null) {
            return errorResult("Recipe not found: " + slug);
        }
        return okJsonResult(writeResponseWithHints(RecipeDetailDto.from(updated, null), hints));
    }

    private static Object writeResponseWithHints(RecipeDetailDto recipe, List<IngredientHint> hints) {
        if (hints == null || hints.isEmpty()) {
            return recipe;
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> map = JSON.convertValue(recipe, LinkedHashMap.class);
        map.put("ingredientHints", hints);
        return map;
    }

    private static Map<String, Object> deleteRecipe(JsonNode args) {
        String slug = textArg(args, "slug");
        if (slug == null || slug.isBlank()) {
            return errorResult("Argument 'slug' is required.");
        }
        boolean deleted = RecipeRepository.deleteByKey(slug);
        if (!deleted) {
            return errorResult("Recipe not found: " + slug);
        }
        return okJsonResult(Map.of("deleted", true, "slug", slug.trim()));
    }

    private static RecipeWriteRequest parseWriteRequest(JsonNode args) {
        if (args == null || !args.isObject()) {
            return null;
        }
        try {
            // Copy only the fields belonging to RecipeWriteRequest (ignoring e.g. 'slug' on update_recipe)
            Map<String, Object> filtered = new LinkedHashMap<>();
            for (String field : List.of("name", "variant", "basePortions", "portionType", "ingredients", "steps")) {
                if (args.has(field)) {
                    filtered.put(field, JSON.treeToValue(args.get(field), Object.class));
                }
            }
            return JSON.convertValue(filtered, RecipeWriteRequest.class);
        } catch (Exception e) {
            return null;
        }
    }

    private static Integer parsePortionsArg(JsonNode args) {
        if (args == null || !args.has("portions") || args.get("portions").isNull()) {
            return null;
        }
        JsonNode node = args.get("portions");
        if (!node.isIntegralNumber()) {
            return 0;
        }
        return node.asInt();
    }

    private static String textArg(JsonNode args, String key) {
        if (args == null || !args.has(key) || args.get(key).isNull()) {
            return null;
        }
        return args.get(key).asText();
    }

    private static Map<String, Object> okJsonResult(Object payload) {
        return Map.of(
                "content", List.of(Map.of("type", "text", "text", toJson(payload))),
                "isError", false
        );
    }

    private static Map<String, Object> errorJsonResult(Object payload) {
        return Map.of(
                "content", List.of(Map.of("type", "text", "text", toJson(payload))),
                "isError", true
        );
    }

    private static Map<String, Object> errorResult(String message) {
        return Map.of(
                "content", List.of(Map.of("type", "text", "text", message)),
                "isError", true
        );
    }

    private static String toJson(Object value) {
        try {
            return JSON.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize MCP payload", e);
        }
    }

    private static List<Map<String, Object>> buildToolDefinitions() {
        Map<String, Object> ingredientInputSchema = Map.of(
                "type", "object",
                "properties", Map.of(
                        "type", Map.of("type", "string", "enum", List.of("item", "section"), "description", "Defaults to 'item'. Use 'section' for ingredient group headings."),
                        "title", Map.of("type", "string", "description", "Section heading title (required when type is 'section')."),
                        "name", Map.of("type", "string", "description", "Ingredient name (required when type is 'item')."),
                        "amount", Map.of("type", "number", "description", "Positive numeric quantity (required for non-TEXT units)."),
                        "unit", Map.of("type", "string", "description", "Unit enum code or symbol (e.g. g, kg, ml, L, oz, lb, cup, tsp, tbsp, pinch, pcs, cloves, slices, cans, TEXT). Defaults to GRAMS."),
                        "amountText", Map.of("type", "string", "description", "Free-form quantity text when unit is TEXT (e.g. 'to taste').")
                )
        );

        Map<String, Object> stepInputSchema = Map.of(
                "type", "object",
                "required", List.of("text"),
                "properties", Map.of(
                        "type", Map.of("type", "string", "enum", List.of("step", "paragraph", "section"), "description", "'step' (numbered, default), 'paragraph' (unnumbered intro/outro note), or 'section' (subheading)."),
                        "text", Map.of("type", "string", "description", "Text up to 1000 chars. Supports @Ingredient Name mentions and 190C/350F temperature shorthand.")
                )
        );

        Map<String, Object> writeProps = new LinkedHashMap<>();
        writeProps.put("name", Map.of("type", "string", "description", "Recipe title. Reuse an existing recipe name with a 'variant' to create a variant."));
        writeProps.put("variant", Map.of("type", "string", "description", "Optional variant label (e.g. 'Sugarfree', 'Vegan')."));
        writeProps.put("basePortions", Map.of("type", "integer", "minimum", 1, "maximum", 500, "description", "Base yield (1-500, defaults to 2)."));
        writeProps.put("portionType", Map.of("type", "string", "enum", List.of("PORTION", "PIECE"), "description", "Yield unit: PORTION (default) or PIECE."));
        writeProps.put("ingredients", Map.of("type", "array", "items", ingredientInputSchema, "description", "Ordered list of ingredients and optional section headings."));
        writeProps.put("steps", Map.of("type", "array", "items", stepInputSchema, "description", "Ordered list of preparation steps, paragraphs, and section headings."));

        Map<String, Object> updateProps = new LinkedHashMap<>();
        updateProps.put("slug", Map.of("type", "string", "description", "Target recipe slug or numeric ID to replace."));
        updateProps.putAll(writeProps);

        return List.of(
                tool(
                        "list_recipes",
                        "List or search recipes alphabetically. Use q for substring search across names and ingredients, letter for A-Z filtering, and full=true to include ingredients and steps.",
                        Map.of(
                                "type", "object",
                                "properties", Map.of(
                                        "q", Map.of("type", "string", "description", "Case-insensitive search query across recipe names and ingredient names."),
                                        "letter", Map.of("type", "string", "description", "Single A-Z letter filter."),
                                        "full", Map.of("type", "boolean", "description", "If true, returns full recipes instead of compact summaries.")
                                )
                        ),
                        Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true)
                ),
                tool(
                        "get_recipe",
                        "Fetch a single recipe by its URL slug or numeric ID. Optionally scale numeric ingredients to target portions (1-500).",
                        Map.of(
                                "type", "object",
                                "required", List.of("slug"),
                                "properties", Map.of(
                                        "slug", Map.of("type", "string", "description", "Recipe URL slug or numeric ID."),
                                        "portions", Map.of("type", "integer", "minimum", 1, "maximum", 500, "description", "Optional target portions to compute scaledAmount.")
                                )
                        ),
                        Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true)
                ),
                tool(
                        "get_recipe_ingredients",
                        "Fetch only the ingredient list and yield metadata for a recipe, optionally scaled to target portions (1-500). Ideal for grocery lists.",
                        Map.of(
                                "type", "object",
                                "required", List.of("slug"),
                                "properties", Map.of(
                                        "slug", Map.of("type", "string", "description", "Recipe URL slug or numeric ID."),
                                        "portions", Map.of("type", "integer", "minimum", 1, "maximum", 500, "description", "Optional target portions to compute scaledAmount.")
                                )
                        ),
                        Map.of("readOnlyHint", true, "destructiveHint", false, "idempotentHint", true)
                ),
                tool(
                        "create_recipe",
                        "Create a new recipe or a variant under an existing recipe name. Reference ingredients in steps with @Ingredient Name so the UI renders live scaled tooltips. If a submitted ingredient closely resembles an existing one, the response includes ingredientHints so you can ask whether to rename it.",
                        Map.of(
                                "type", "object",
                                "required", List.of("name"),
                                "properties", writeProps
                        ),
                        Map.of("readOnlyHint", false, "destructiveHint", false, "idempotentHint", false)
                ),
                tool(
                        "update_recipe",
                        "Replace an existing recipe in full by slug or numeric ID. Fetch the existing recipe first so untouched ingredients and steps are preserved. Returns ingredientHints if any submitted ingredient closely matches an existing name.",
                        Map.of(
                                "type", "object",
                                "required", List.of("slug", "name"),
                                "properties", updateProps
                        ),
                        Map.of("readOnlyHint", false, "destructiveHint", false, "idempotentHint", true)
                ),
                tool(
                        "delete_recipe",
                        "Permanently delete a recipe by slug or numeric ID. Confirm with the user before invoking.",
                        Map.of(
                                "type", "object",
                                "required", List.of("slug"),
                                "properties", Map.of(
                                        "slug", Map.of("type", "string", "description", "Recipe URL slug or numeric ID to delete.")
                                )
                        ),
                        Map.of("readOnlyHint", false, "destructiveHint", true, "idempotentHint", true)
                )
        );
    }

    private static Map<String, Object> tool(
            String name,
            String description,
            Map<String, Object> inputSchema,
            Map<String, Object> annotations
    ) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("name", name);
        map.put("description", description);
        map.put("inputSchema", inputSchema);
        map.put("annotations", annotations);
        return map;
    }

    private static List<Map<String, Object>> buildResourceDefinitions() {
        return List.of(
                Map.of(
                        "uri", "forked://guide",
                        "name", "Forked Agent Guide",
                        "description", "Usage guide, authoring conventions (@ingredient mentions, variants, units), and workflows for Forked.",
                        "mimeType", "text/markdown"
                ),
                Map.of(
                        "uri", "forked://recipes",
                        "name", "All Recipes Index",
                        "description", "Alphabetical JSON summary of all recipes in this Forked notebook.",
                        "mimeType", "application/json"
                )
        );
    }

    private static List<Map<String, Object>> buildResourceTemplates() {
        return List.of(
                Map.of(
                        "uriTemplate", "forked://recipes/{slug}",
                        "name", "Recipe Detail",
                        "description", "Full JSON representation of a single recipe by slug or numeric ID.",
                        "mimeType", "application/json"
                )
        );
    }
}
