/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked.handlers;

import forked.DemoMode;
import forked.RecipeRepository;
import forked.handlers.ApiDtos.ErrorResponse;
import forked.handlers.ApiDtos.HealthResponse;
import forked.handlers.ApiDtos.RecipeDetailDto;
import forked.handlers.ApiDtos.RecipeIngredientsResponse;
import forked.handlers.ApiDtos.RecipeListResponse;
import forked.handlers.ApiDtos.RecipeSummaryDto;
import forked.handlers.ApiDtos.RecipeWriteRequest;
import forked.handlers.ApiDtos.ValidationResult;
import forked.models.Recipe;
import forked.security.AccessControl;
import forked.views.RecipeViewModels;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;
import io.javalin.http.HttpStatus;
import io.javalin.http.NotFoundResponse;

import java.util.List;

/**
 * REST JSON API handlers mounted under {@code /api/v1}.
 *
 * <h2>Access Control</h2>
 * <ul>
 *   <li>{@code GET /api/v1/health} is always publicly accessible for container and reverse-proxy health checks.</li>
 *   <li>All {@code /api/v1/recipes*} endpoints are <strong>private by default</strong> and require either
 *       a personal Bearer token ({@code Authorization: Bearer fk_...}), an authenticated Passkey session cookie,
 *       the trusted {@code EDITOR_PORT} listener (split-port mode), or {@code DEMO_MODE=true}.</li>
 *   <li>When the owner enables public read access (via the Account &rarr; API toggle in Passkey mode or
 *       {@code API_PUBLIC_READ=true} in split-port mode), {@code GET} requests on {@code /api/v1/recipes*}
 *       become publicly readable while writes ({@code POST}, {@code PUT}, {@code DELETE}) remain protected.</li>
 * </ul>
 *
 * <h2>Error Contract</h2>
 * All {@code 4xx}/{@code 5xx} responses serialize {@link ErrorResponse} with a human-readable {@code error},
 * machine-readable {@code code}, and optional per-field {@code details} list on {@code 422} validation failures.
 */
public class ApiV1Handler {

    private final AccessControl accessControl;

    public ApiV1Handler(AccessControl accessControl) {
        this.accessControl = accessControl;
    }

    /**
     * {@code GET /api/v1/health} &mdash; Always-public liveness probe returning {@code 200 OK}
     * with {@code {"status":"ok","canEdit":boolean}}.
     */
    public void health(Context ctx) {
        ctx.json(new HealthResponse("ok", accessControl.canEdit(ctx)));
    }

    /**
     * {@code GET /api/v1/recipes} &mdash; Lists recipes ordered alphabetically by name.
     *
     * <p>Supported query parameters:
     * <ul>
     *   <li>{@code q} &mdash; case-insensitive substring match against recipe name or ingredient names.</li>
     *   <li>{@code letter} &mdash; single A&ndash;Z filter matching the recipe index letter.</li>
     *   <li>{@code full=true} &mdash; returns full {@link RecipeDetailDto} objects instead of {@link RecipeSummaryDto}.</li>
     * </ul>
     */
    public void listRecipes(Context ctx) {
        accessControl.requireApiReadAccess(ctx);
        List<Recipe> recipes = RecipeRepository.findAll(ctx.queryParam("q"));
        Character letter = parseLetterParam(ctx.queryParam("letter"));
        if (letter != null) {
            char target = letter;
            recipes = recipes.stream()
                    .filter(r -> RecipeViewModels.letterFor(r.getName()) == target)
                    .toList();
        }
        boolean full = "true".equalsIgnoreCase(ctx.queryParam("full"));
        List<?> items = full
                ? recipes.stream().map(r -> RecipeDetailDto.from(r, null)).toList()
                : recipes.stream().map(RecipeSummaryDto::from).toList();
        ctx.json(new RecipeListResponse(items, items.size()));
    }

    /**
     * {@code GET /api/v1/recipes/{slug}} &mdash; Fetches a single recipe by its URL slug or numeric ID.
     *
     * <p>Optional query parameter {@code portions} ({@code 1..500}) scales all numeric ingredient quantities
     * relative to {@code basePortions} and populates {@code scaledAmount} on each numeric ingredient.
     * Returns {@code 404} if not found or {@code 400} if {@code portions} is invalid.
     */
    public void getRecipe(Context ctx) {
        accessControl.requireApiReadAccess(ctx);
        Recipe recipe = RecipeRepository.findBySlugOrId(ctx.pathParam("slug"))
                .orElseThrow(() -> new NotFoundResponse("Recipe not found"));
        Integer requestedPortions = parseOptionalPortions(ctx.queryParam("portions"));
        ctx.json(RecipeDetailDto.from(recipe, requestedPortions));
    }

    /**
     * {@code GET /api/v1/recipes/{slug}/ingredients} &mdash; Fetches only the ingredient list and yield
     * metadata for a single recipe (by slug or numeric ID).
     *
     * <p>Supports the same optional {@code portions} ({@code 1..500}) scaling query parameter as
     * {@link #getRecipe(Context)}.
     */
    public void getRecipeIngredients(Context ctx) {
        accessControl.requireApiReadAccess(ctx);
        Recipe recipe = RecipeRepository.findBySlugOrId(ctx.pathParam("slug"))
                .orElseThrow(() -> new NotFoundResponse("Recipe not found"));
        Integer requestedPortions = parseOptionalPortions(ctx.queryParam("portions"));
        ctx.json(RecipeIngredientsResponse.from(recipe, requestedPortions));
    }

    /**
     * {@code POST /api/v1/recipes} &mdash; Creates a new recipe (or a new variant of an existing recipe
     * when {@code name} matches an existing title and {@code variant} is provided).
     *
     * <p>Returns {@code 201 Created} with a {@code Location} header pointing to {@code /api/v1/recipes/{slug}},
     * {@code 400} for malformed JSON, {@code 422} for validation errors, or {@code 409} if the demo recipe cap is reached.
     */
    public void createRecipe(Context ctx) {
        accessControl.requireApiWriteAccess(ctx);
        if (accessControl.isDemoMode() && RecipeRepository.findAll(null).size() >= DemoMode.MAX_RECIPES) {
            ctx.status(HttpStatus.CONFLICT).json(ErrorResponse.simple(
                    "Demo limit reached (" + DemoMode.MAX_RECIPES + " recipes).",
                    "DEMO_LIMIT_REACHED"
            ));
            return;
        }
        RecipeWriteRequest request = readWriteRequest(ctx);
        ValidationResult validation = ApiDtos.validateAndConvert(request);
        if (!validation.isValid()) {
            ctx.status(HttpStatus.UNPROCESSABLE_CONTENT).json(new ErrorResponse(
                    "Validation failed",
                    "VALIDATION_ERROR",
                    validation.errors()
            ));
            return;
        }
        Recipe created = RecipeRepository.create(validation.recipe());
        ctx.header("Location", "/api/v1/recipes/" + created.routeKey());
        ctx.status(HttpStatus.CREATED).json(RecipeDetailDto.from(created, null));
    }

    /**
     * {@code PUT /api/v1/recipes/{slug}} &mdash; Replaces an existing recipe (resolved by slug or numeric ID).
     *
     * <p>If {@code name} or {@code variant} changes, the recipe's {@code slug} is regenerated uniquely and
     * returned in the {@code 200 OK} response body. Returns {@code 404} if not found, {@code 400} for
     * malformed JSON, or {@code 422} for validation errors.
     */
    public void updateRecipe(Context ctx) {
        accessControl.requireApiWriteAccess(ctx);
        String key = ctx.pathParam("slug");
        if (RecipeRepository.findBySlugOrId(key).isEmpty()) {
            throw new NotFoundResponse("Recipe not found");
        }
        RecipeWriteRequest request = readWriteRequest(ctx);
        ValidationResult validation = ApiDtos.validateAndConvert(request);
        if (!validation.isValid()) {
            ctx.status(HttpStatus.UNPROCESSABLE_CONTENT).json(new ErrorResponse(
                    "Validation failed",
                    "VALIDATION_ERROR",
                    validation.errors()
            ));
            return;
        }
        Recipe updated = RecipeRepository.updateByKey(key, validation.recipe())
                .orElseThrow(() -> new NotFoundResponse("Recipe not found"));
        ctx.json(RecipeDetailDto.from(updated, null));
    }

    /**
     * {@code DELETE /api/v1/recipes/{slug}} &mdash; Deletes a recipe by slug or numeric ID.
     * Returns {@code 204 No Content} on success or {@code 404 Not Found} if absent.
     */
    public void deleteRecipe(Context ctx) {
        accessControl.requireApiWriteAccess(ctx);
        boolean deleted = RecipeRepository.deleteByKey(ctx.pathParam("slug"));
        if (!deleted) {
            throw new NotFoundResponse("Recipe not found");
        }
        ctx.status(HttpStatus.NO_CONTENT);
    }

    private static RecipeWriteRequest readWriteRequest(Context ctx) {
        if (ctx.body() == null || ctx.body().isBlank()) {
            throw new BadRequestResponse("JSON request body is required.");
        }
        try {
            return ctx.bodyAsClass(RecipeWriteRequest.class);
        } catch (Exception e) {
            throw new BadRequestResponse("Invalid JSON request body.");
        }
    }

    private static Integer parseOptionalPortions(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            int parsed = Integer.parseInt(raw.trim());
            if (parsed < 1 || parsed > 500) {
                throw new BadRequestResponse("Query parameter 'portions' must be between 1 and 500.");
            }
            return parsed;
        } catch (NumberFormatException e) {
            throw new BadRequestResponse("Query parameter 'portions' must be a whole number.");
        }
    }

    private static Character parseLetterParam(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        char c = Character.toUpperCase(raw.trim().charAt(0));
        return (c >= 'A' && c <= 'Z') ? c : null;
    }
}
