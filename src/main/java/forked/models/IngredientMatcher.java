/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked.models;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Normalizes and compares ingredient names to transparently merge trivially equivalent
 * spellings (case, accents, hyphens/punctuation, simple singular/plural) in the background
 * and produce targeted rename hints for MCP write operations without exposing the full
 * global ingredient dictionary.
 */
public final class IngredientMatcher {

    private static final Pattern COMBINING_MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern NON_ALNUM = Pattern.compile("[^a-z0-9]+");
    private static final int MAX_HINTS_PER_INGREDIENT = 3;

    private IngredientMatcher() {}

    public record IngredientHint(String submitted, List<String> matches) {}

    private record ScoredMatch(String name, int rank, int distance) {}

    /**
     * Produces a canonical normalized key for an ingredient name:
     * strips diacritics, lowercases, normalizes punctuation/hyphens to spaces,
     * and singularizes regular English plural tokens.
     */
    public static String canonicalKey(String raw) {
        List<String> tokens = canonicalTokens(raw);
        return String.join(" ", tokens);
    }

    static List<String> canonicalTokens(String raw) {
        if (raw == null || raw.isBlank()) {
            return List.of();
        }
        String decomposed = Normalizer.normalize(raw, Normalizer.Form.NFKD);
        String ascii = COMBINING_MARKS.matcher(decomposed).replaceAll("").toLowerCase(Locale.ROOT);
        String cleaned = NON_ALNUM.matcher(ascii).replaceAll(" ").trim();
        if (cleaned.isEmpty()) {
            return List.of();
        }
        String[] parts = cleaned.split("\\s+");
        List<String> tokens = new ArrayList<>(parts.length);
        for (String part : parts) {
            if (!part.isEmpty()) {
                tokens.add(singularize(part));
            }
        }
        return tokens;
    }

    static String singularize(String word) {
        int len = word.length();
        if (len > 4 && word.endsWith("ies")) {
            return word.substring(0, len - 3) + "y";
        }
        if (len > 4 && (word.endsWith("ches") || word.endsWith("shes")
                || word.endsWith("xes") || word.endsWith("oes"))) {
            return word.substring(0, len - 2);
        }
        if (len > 3 && word.endsWith("s")
                && !word.endsWith("ss")
                && !word.endsWith("us")
                && !word.endsWith("is")
                && !word.endsWith("ses")) {
            return word.substring(0, len - 1);
        }
        return word;
    }

    /**
     * Returns whether {@code candidateText} matches {@code query} either directly (case-insensitive)
     * or via normalized canonical form (ignoring hyphens, accents, and simple singular/plural).
     */
    public static boolean matchesSearch(String candidateText, String query) {
        if (candidateText == null || candidateText.isBlank() || query == null || query.isBlank()) {
            return false;
        }
        String trimmedQuery = query.trim();
        if (candidateText.toLowerCase(Locale.ROOT).contains(trimmedQuery.toLowerCase(Locale.ROOT))) {
            return true;
        }
        String queryKey = canonicalKey(trimmedQuery);
        if (queryKey.isEmpty()) {
            return false;
        }
        return canonicalKey(candidateText).contains(queryKey);
    }

    /**
     * Compares submitted recipe ingredients against existing global ingredient names and returns
     * rename hints only for submitted names that closely resemble an existing ingredient without
     * already matching it verbatim (case-insensitively).
     */
    public static List<IngredientHint> findHints(
            List<IngredientItem> submittedItems,
            List<Ingredient> existingIngredients
    ) {
        if (submittedItems == null || submittedItems.isEmpty()
                || existingIngredients == null || existingIngredients.isEmpty()) {
            return List.of();
        }

        Set<String> exactExistingLower = new LinkedHashSet<>();
        Map<String, String> existingByLower = new LinkedHashMap<>();
        for (Ingredient ing : existingIngredients) {
            if (ing == null || ing.getName() == null || ing.getName().isBlank()) {
                continue;
            }
            String trimmed = ing.getName().trim();
            String lower = trimmed.toLowerCase(Locale.ROOT);
            exactExistingLower.add(lower);
            existingByLower.putIfAbsent(lower, trimmed);
        }

        List<IngredientHint> hints = new ArrayList<>();
        Set<String> seenSubmittedLower = new LinkedHashSet<>();

        for (IngredientItem item : submittedItems) {
            if (item == null || item.isSectionHeader()
                    || item.getName() == null || item.getName().isBlank()) {
                continue;
            }
            String submitted = item.getName().trim();
            String submittedLower = submitted.toLowerCase(Locale.ROOT);
            if (!seenSubmittedLower.add(submittedLower) || exactExistingLower.contains(submittedLower)) {
                continue;
            }

            List<String> matches = findCloseMatches(submitted, existingByLower.values());
            if (!matches.isEmpty()) {
                hints.add(new IngredientHint(submitted, matches));
            }
        }
        return hints;
    }

    static List<String> findCloseMatches(String submitted, Iterable<String> existingNames) {
        List<String> subTokens = canonicalTokens(submitted);
        String subKey = String.join(" ", subTokens);
        if (subKey.isEmpty()) {
            return List.of();
        }
        Set<String> subTokenSet = Set.copyOf(subTokens);

        List<ScoredMatch> scored = new ArrayList<>();
        for (String existing : existingNames) {
            List<String> exTokens = canonicalTokens(existing);
            String exKey = String.join(" ", exTokens);
            if (exKey.isEmpty()) {
                continue;
            }
            if (subKey.equals(exKey)) {
                scored.add(new ScoredMatch(existing, 1, 0));
                continue;
            }
            int dist = levenshtein(subKey, exKey);
            int maxTypoDist = Math.min(subKey.length(), exKey.length()) >= 7 ? 2 : 1;
            if (Math.min(subKey.length(), exKey.length()) >= 4 && dist <= maxTypoDist) {
                scored.add(new ScoredMatch(existing, 2, dist));
                continue;
            }
            Set<String> exTokenSet = Set.copyOf(exTokens);
            if (isTokenSubsetMatch(subTokenSet, exTokenSet)) {
                int tokenDiff = Math.abs(subTokenSet.size() - exTokenSet.size());
                scored.add(new ScoredMatch(existing, 3, tokenDiff));
            }
        }

        scored.sort(Comparator.comparingInt(ScoredMatch::rank)
                .thenComparingInt(ScoredMatch::distance)
                .thenComparing(ScoredMatch::name, String.CASE_INSENSITIVE_ORDER));

        List<String> result = new ArrayList<>(Math.min(MAX_HINTS_PER_INGREDIENT, scored.size()));
        for (int i = 0; i < scored.size() && i < MAX_HINTS_PER_INGREDIENT; i++) {
            result.add(scored.get(i).name());
        }
        return result;
    }

    private static boolean isTokenSubsetMatch(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) {
            return false;
        }
        Set<String> smaller = a.size() <= b.size() ? a : b;
        Set<String> larger = a.size() <= b.size() ? b : a;
        if (smaller.size() == 1 && smaller.iterator().next().length() < 3) {
            return false;
        }
        return larger.containsAll(smaller);
    }

    static int levenshtein(String a, String b) {
        int m = a.length();
        int n = b.length();
        int[] prev = new int[n + 1];
        int[] curr = new int[n + 1];
        for (int j = 0; j <= n; j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= m; i++) {
            curr[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= n; j++) {
                int cost = ca == b.charAt(j - 1) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] tmp = prev;
            prev = curr;
            curr = tmp;
        }
        return prev[n];
    }
}
