<%--
SPDX-License-Identifier: MIT
Copyright (c) 2026 Rafayel Gardishyan

Licensed under the MIT License. See LICENSE in the project root for details.
--%>
@import forked.models.Recipe
@param Recipe recipe
@param int targetPortions

@template.ingredientsSection(recipe = recipe, targetPortions = targetPortions)
@template.preparationSection(recipe = recipe, targetPortions = targetPortions, oob = true)
