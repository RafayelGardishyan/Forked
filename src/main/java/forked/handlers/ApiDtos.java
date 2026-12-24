/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked.handlers;

import com.fasterxml.jackson.annotation.JsonInclude;
import forked.models.IngredientItem;
import forked.models.Recipe;
import forked.models.StepItem;
import forked.models.Unit;
import forked.views.TextFormat;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Request and response DTOs plus validation/mapping helpers for the {@code /api/v1} REST API.
 *
 * <p>Decouples the JSON wire contract from JPA entities and uses explicit {@code type}
 * discriminators ({@code "item"} / {@code "section"} for ingredients;
 * {@code "step"} / {@code "paragraph"} / {@code "section"} for preparation steps).
 */
public final class ApiDtos {

    private static final Map<String, Unit> UNIT_LOOKUP = buildUnitLookup();

    private ApiDtos() {}

    /** Response payload for {@code GET /api/v1/health}. */
    public record HealthResponse(String status, boolean canEdit) {}

    /** Compact recipe listing item returned by {@code GET /api/v1/recipes}. */
    public record RecipeSummaryDto(
            Integer id,
            String slug,
            String name,
            String variant,
            int basePortions,
            String portionType,
            String url
    ) {
        public static RecipeSummaryDto from(Recipe recipe) {
            return new RecipeSummaryDto(
                    recipe.getId(),
                    recipe.routeKey(),
                    recipe.getName(),
                    recipe.hasVariant() ? recipe.getVariant().trim() : null,
                    recipe.effectiveBasePortions(),
                    recipe.effectivePortionType().name(),
                    "/recipes/" + recipe.routeKey()
            );
        }
    }

    /** Envelope returned by {@code GET /api/v1/recipes}. */
    public record RecipeListResponse(List<?> recipes, int total) {}

    /**
     * Discriminated ingredient entry in API responses:
     * <ul>
     *   <li>{@code type = "section"}: carries {@code title}.</li>
     *   <li>{@code type = "item"} with {@code unit = "TEXT"}: carries {@code name} and {@code amountText}.</li>
     *   <li>{@code type = "item"} with a numeric unit: carries {@code name}, {@code amount}, {@code unit},
     *       {@code unitSymbol}, and optional {@code scaledAmount} when {@code ?portions=} was requested.</li>
     * </ul>
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record IngredientDto(
            String type,
            String title,
            String name,
            BigDecimal amount,
            BigDecimal scaledAmount,
            String unit,
            String unitSymbol,
            String amountText
    ) {
        public static IngredientDto from(IngredientItem item, int basePortions, Integer requestedPortions) {
            if (item.isSectionHeader()) {
                return new IngredientDto("section", item.getName(), null, null, null, null, null, null);
            }
            Unit unit = item.getUnit() != null ? item.getUnit() : Unit.GRAMS;
            if (unit.isText()) {
                String text = item.getAmountText() == null ? "" : item.getAmountText().trim();
                return new IngredientDto("item", null, item.getName(), null, null, Unit.TEXT.name(), null, text);
            }
            BigDecimal baseAmt = normalizeDecimal(item.getAmount());
            BigDecimal scaled = requestedPortions != null
                    ? scaleDecimal(baseAmt, basePortions, requestedPortions)
                    : null;
            String formattedForSymbol = (scaled != null ? scaled : baseAmt) != null
                    ? (scaled != null ? scaled : baseAmt).toPlainString()
                    : "";
            return new IngredientDto(
                    "item",
                    null,
                    item.getName(),
                    baseAmt,
                    scaled,
                    unit.name(),
                    unit.symbolFor(formattedForSymbol),
                    null
            );
        }
    }

    /**
     * Discriminated preparation entry: {@code "section"} heading, numbered {@code "step"},
     * or unnumbered {@code "paragraph"} (intro/outro/storage note).
     */
    public record StepDto(String type, String text) {
        public static StepDto from(StepItem item) {
            if (item.isSectionHeader()) {
                return new StepDto("section", item.getText());
            }
            return new StepDto(item.isUnnumbered() ? "paragraph" : "step", item.getText());
        }
    }

    /** Full recipe payload returned by {@code GET /api/v1/recipes/{slug}}, {@code POST}, and {@code PUT}. */
    public record RecipeDetailDto(
            Integer id,
            String slug,
            String name,
            String variant,
            int basePortions,
            int portions,
            String portionType,
            String url,
            List<IngredientDto> ingredients,
            List<StepDto> steps
    ) {
        public static RecipeDetailDto from(Recipe recipe, Integer requestedPortions) {
            int base = recipe.effectiveBasePortions();
            int effectivePortions = requestedPortions != null ? requestedPortions : base;
            List<IngredientDto> ingredients = recipe.getIngredientItems().stream()
                    .map(item -> IngredientDto.from(item, base, requestedPortions))
                    .toList();
            List<StepDto> steps = recipe.getStepItems().stream()
                    .map(StepDto::from)
                    .toList();
            return new RecipeDetailDto(
                    recipe.getId(),
                    recipe.routeKey(),
                    recipe.getName(),
                    recipe.hasVariant() ? recipe.getVariant().trim() : null,
                    base,
                    effectivePortions,
                    recipe.effectivePortionType().name(),
                    "/recipes/" + recipe.routeKey(),
                    ingredients,
                    steps
            );
        }
    }

    /** Response payload for {@code GET /api/v1/recipes/{slug}/ingredients}. */
    public record RecipeIngredientsResponse(
            Integer id,
            String slug,
            String name,
            String variant,
            int basePortions,
            int portions,
            String portionType,
            List<IngredientDto> ingredients
    ) {
        public static RecipeIngredientsResponse from(Recipe recipe, Integer requestedPortions) {
            int base = recipe.effectiveBasePortions();
            int effectivePortions = requestedPortions != null ? requestedPortions : base;
            List<IngredientDto> ingredients = recipe.getIngredientItems().stream()
                    .map(item -> IngredientDto.from(item, base, requestedPortions))
                    .toList();
            return new RecipeIngredientsResponse(
                    recipe.getId(),
                    recipe.routeKey(),
                    recipe.getName(),
                    recipe.hasVariant() ? recipe.getVariant().trim() : null,
                    base,
                    effectivePortions,
                    recipe.effectivePortionType().name(),
                    ingredients
            );
        }
    }

    /**
     * Request payload accepted by {@code POST /api/v1/recipes} and {@code PUT /api/v1/recipes/{slug}}.
     * Defaults: {@code basePortions = 2}, {@code portionType = "PORTION"}, ingredient {@code type = "item"},
     * step {@code type = "step"}.
     */
    public record RecipeWriteRequest(
            String name,
            String variant,
            Integer basePortions,
            String portionType,
            List<IngredientInput> ingredients,
            List<StepInput> steps
    ) {}

    public record IngredientInput(
            String type,
            String title,
            String name,
            BigDecimal amount,
            String unit,
            String amountText
    ) {}

    public record StepInput(
            String type,
            String text
    ) {}

    public record FieldError(String field, String message) {}

    /** Structured error envelope returned for all {@code 4xx}/{@code 5xx} responses under {@code /api/v1/*}. */
    @JsonInclude(JsonInclude.Include.NON_EMPTY)
    public record ErrorResponse(String error, String code, List<FieldError> details) {
        public static ErrorResponse simple(String error, String code) {
            return new ErrorResponse(error, code, null);
        }
    }

    public record ValidationResult(Recipe recipe, List<FieldError> errors) {
        public boolean isValid() {
            return errors.isEmpty();
        }
    }

    /**
     * Validates a {@link RecipeWriteRequest} and converts it into a domain {@link Recipe}.
     * Collects all field-level errors in a single pass so callers receive complete {@code 422} diagnostics.
     * Temperature shorthand in step text (e.g. {@code 180C}) is normalized via {@link TextFormat#temperatures(String)}.
     */
    public static ValidationResult validateAndConvert(RecipeWriteRequest request) {
        List<FieldError> errors = new ArrayList<>();
        if (request == null) {
            errors.add(new FieldError("body", "Request body is required."));
            return new ValidationResult(null, errors);
        }

        String name = clean(request.name());
        if (name.isEmpty()) {
            errors.add(new FieldError("name", "Recipe name is required."));
        }

        String variant = clean(request.variant());
        int basePortions = 2;
        if (request.basePortions() != null) {
            if (request.basePortions() < 1 || request.basePortions() > 500) {
                errors.add(new FieldError("basePortions", "Base portions must be between 1 and 500."));
            } else {
                basePortions = request.basePortions();
            }
        }

        Recipe.PortionType portionType = Recipe.PortionType.PORTION;
        if (request.portionType() != null && !request.portionType().isBlank()) {
            try {
                portionType = Recipe.PortionType.valueOf(request.portionType().trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                errors.add(new FieldError("portionType", "Must be PORTION or PIECE."));
            }
        }

        List<IngredientItem> parsedIngredients = new ArrayList<>();
        if (request.ingredients() != null) {
            for (int i = 0; i < request.ingredients().size(); i++) {
                IngredientInput input = request.ingredients().get(i);
                String prefix = "ingredients[" + i + "]";
                if (input == null) {
                    errors.add(new FieldError(prefix, "Ingredient entry must not be null."));
                    continue;
                }
                String type = clean(input.type()).toLowerCase(Locale.ROOT);
                if (type.isEmpty()) {
                    type = "item";
                }
                if ("section".equals(type)) {
                    String title = !clean(input.title()).isEmpty() ? clean(input.title()) : clean(input.name());
                    if (title.isEmpty()) {
                        errors.add(new FieldError(prefix + ".title", "Section title is required."));
                    } else {
                        parsedIngredients.add(IngredientItem.section(title));
                    }
                    continue;
                }
                if (!"item".equals(type)) {
                    errors.add(new FieldError(prefix + ".type", "Must be 'item' or 'section'."));
                    continue;
                }

                String ingName = clean(input.name());
                if (ingName.isEmpty()) {
                    errors.add(new FieldError(prefix + ".name", "Ingredient name is required."));
                    continue;
                }

                Unit unit = Unit.GRAMS;
                if (input.unit() != null && !input.unit().isBlank()) {
                    unit = parseUnit(input.unit());
                    if (unit == null) {
                        errors.add(new FieldError(prefix + ".unit", "Unsupported unit '" + input.unit().trim() + "'."));
                        continue;
                    }
                } else if (input.amount() == null && input.amountText() != null && !input.amountText().isBlank()) {
                    unit = Unit.TEXT;
                }

                if (unit.isText()) {
                    parsedIngredients.add(IngredientItem.textIngredient(ingName, clean(input.amountText())));
                } else {
                    if (input.amount() == null) {
                        errors.add(new FieldError(prefix + ".amount", "Amount is required for unit " + unit.name() + "."));
                    } else if (input.amount().compareTo(BigDecimal.ZERO) <= 0) {
                        errors.add(new FieldError(prefix + ".amount", "Amount must be greater than zero."));
                    } else {
                        parsedIngredients.add(IngredientItem.ingredient(ingName, input.amount(), unit));
                    }
                }
            }
        }

        List<StepItem> parsedSteps = new ArrayList<>();
        if (request.steps() != null) {
            for (int i = 0; i < request.steps().size(); i++) {
                StepInput input = request.steps().get(i);
                String prefix = "steps[" + i + "]";
                if (input == null) {
                    errors.add(new FieldError(prefix, "Step entry must not be null."));
                    continue;
                }
                String type = clean(input.type()).toLowerCase(Locale.ROOT);
                if (type.isEmpty()) {
                    type = "step";
                }
                String text = TextFormat.temperatures(clean(input.text()));
                if (text.isEmpty()) {
                    errors.add(new FieldError(prefix + ".text", "Step text is required."));
                    continue;
                }
                if (text.length() > 1000) {
                    errors.add(new FieldError(prefix + ".text", "Step text must be at most 1000 characters."));
                    continue;
                }
                switch (type) {
                    case "section" -> parsedSteps.add(StepItem.section(text));
                    case "paragraph" -> parsedSteps.add(StepItem.paragraph(text));
                    case "step" -> parsedSteps.add(StepItem.step(text));
                    default -> errors.add(new FieldError(prefix + ".type", "Must be 'step', 'paragraph', or 'section'."));
                }
            }
        }

        if (!errors.isEmpty()) {
            return new ValidationResult(null, errors);
        }

        Recipe recipe = Recipe.newRecipe(name);
        recipe.setVariant(variant.isEmpty() ? null : variant);
        recipe.setBasePortions(basePortions);
        recipe.setPortionType(portionType);
        recipe.getIngredientItems().addAll(parsedIngredients);
        recipe.getStepItems().addAll(parsedSteps);
        return new ValidationResult(recipe, List.of());
    }

    /**
     * Resolves a {@link Unit} from either its enum constant name (e.g. {@code "GRAMS"}, {@code "FLUID_OUNCES"})
     * or its singular/plural symbol (e.g. {@code "g"}, {@code "tbsp"}, {@code "cup"}, {@code "cups"}), case-insensitively.
     */
    public static Unit parseUnit(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return UNIT_LOOKUP.get(raw.trim().toLowerCase(Locale.ROOT));
    }

    private static Map<String, Unit> buildUnitLookup() {
        Map<String, Unit> map = new HashMap<>();
        for (Unit unit : Unit.values()) {
            map.put(unit.name().toLowerCase(Locale.ROOT), unit);
            if (!unit.singularSymbol().isEmpty()) {
                map.put(unit.singularSymbol().toLowerCase(Locale.ROOT), unit);
            }
            if (!unit.symbol().isEmpty()) {
                map.put(unit.symbol().toLowerCase(Locale.ROOT), unit);
            }
        }
        return Map.copyOf(map);
    }

    private static BigDecimal scaleDecimal(BigDecimal amount, int basePortions, int targetPortions) {
        if (amount == null) {
            return null;
        }
        if (basePortions <= 0 || targetPortions <= 0 || basePortions == targetPortions) {
            return normalizeDecimal(amount);
        }
        BigDecimal scaled = amount
                .multiply(BigDecimal.valueOf(targetPortions))
                .divide(BigDecimal.valueOf(basePortions), 2, RoundingMode.HALF_UP);
        return normalizeDecimal(scaled);
    }

    private static BigDecimal normalizeDecimal(BigDecimal value) {
        if (value == null) {
            return null;
        }
        BigDecimal stripped = value.stripTrailingZeros();
        if (stripped.scale() < 0) {
            stripped = stripped.setScale(0);
        }
        return stripped;
    }

    private static String clean(String raw) {
        return raw == null ? "" : raw.replace('\u00A0', ' ').trim();
    }
}
