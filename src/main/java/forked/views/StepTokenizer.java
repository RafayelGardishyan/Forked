/*
 * SPDX-License-Identifier: MIT
 * Copyright (c) 2026 Rafayel Gardishyan
 *
 * Licensed under the MIT License. See LICENSE in the project root for details.
 */

package forked.views;

import forked.models.IngredientItem;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Splits recipe step text into plain runs, metric temperature/duration measures,
 * and interactive {@code @ingredient} mentions (supporting exact and partial matches,
 * section-scoped tooltips, and sentence-position capitalization).
 */
public final class StepTokenizer {

    private StepTokenizer() {}

    public record StepSegment(String text, String amountTooltip, boolean measure) {
        public StepSegment(String text, String amountTooltip) {
            this(text, amountTooltip, false);
        }

        public boolean isIngredient() {
            return amountTooltip != null;
        }

        public boolean isMeasure() {
            return measure;
        }
    }

    private record ScopedIngredient(String canonicalName, String sectionTitle, IngredientItem item) {}

    private record MatchCandidate(String phrase, boolean exact, List<List<ScopedIngredient>> groups) {}

    public static List<StepSegment> tokenize(
            String step,
            List<IngredientItem> ingredientItems,
            int basePortions,
            int targetPortions
    ) {
        if (step == null || step.isEmpty()) {
            return List.of();
        }
        if (ingredientItems == null || ingredientItems.isEmpty() || step.indexOf('@') < 0) {
            return plainList(step);
        }

        Map<String, List<ScopedIngredient>> grouped = new LinkedHashMap<>();
        String currentSection = null;
        for (IngredientItem item : ingredientItems) {
            if (item == null || item.getName() == null || item.getName().isBlank()) {
                continue;
            }
            if (item.isSectionHeader()) {
                currentSection = item.getName().trim();
            } else {
                String canonical = item.getName().trim();
                String key = canonical.toLowerCase(Locale.ROOT);
                grouped.computeIfAbsent(key, k -> new ArrayList<>())
                        .add(new ScopedIngredient(canonical, currentSection, item));
            }
        }

        if (grouped.isEmpty()) {
            return plainList(step);
        }

        List<MatchCandidate> candidates = buildCandidates(grouped);

        List<StepSegment> segments = new ArrayList<>();
        int plainStart = 0;
        int i = 0;
        int len = step.length();

        while (i < len) {
            if (step.charAt(i) == '@' && (i == 0 || !Character.isLetterOrDigit(step.charAt(i - 1)))) {
                MatchCandidate matched = null;
                for (MatchCandidate candidate : candidates) {
                    String phrase = candidate.phrase();
                    int pLen = phrase.length();
                    if (i + 1 + pLen <= len && step.regionMatches(true, i + 1, phrase, 0, pLen)) {
                        int afterIdx = i + 1 + pLen;
                        if (afterIdx == len || !Character.isLetterOrDigit(step.charAt(afterIdx))) {
                            matched = candidate;
                            break;
                        }
                    }
                }

                if (matched != null) {
                    if (i > plainStart) {
                        addPlain(segments, step.substring(plainStart, i));
                    }
                    boolean sentenceStart = TextFormat.isSentenceStart(step, i);
                    String rawMatchedText = step.substring(i + 1, i + 1 + matched.phrase().length());
                    String formattedDisplay = TextFormat.formatMentionForPosition(rawMatchedText, sentenceStart);
                    String tooltip = formatCandidateTooltip(matched.groups(), basePortions, targetPortions);
                    segments.add(new StepSegment(formattedDisplay, tooltip));
                    i += 1 + matched.phrase().length();
                    plainStart = i;
                    continue;
                }
            }
            i++;
        }

        if (plainStart < len) {
            addPlain(segments, step.substring(plainStart));
        }

        return segments;
    }

    private static List<MatchCandidate> buildCandidates(Map<String, List<ScopedIngredient>> grouped) {
        // 1. Exact full ingredient names (highest priority)
        Map<String, MatchCandidate> exactMap = new LinkedHashMap<>();
        for (List<ScopedIngredient> group : grouped.values()) {
            String fullName = group.getFirst().canonicalName();
            exactMap.put(fullName.toLowerCase(Locale.ROOT), new MatchCandidate(fullName, true, List.of(group)));
        }

        // 2. Partial whole-word / contiguous-subphrase matches (e.g. "Bananas" -> "Ripe Bananas")
        Map<String, List<List<ScopedIngredient>>> partialMap = new LinkedHashMap<>();
        for (List<ScopedIngredient> group : grouped.values()) {
            String fullName = group.getFirst().canonicalName();
            String[] words = fullName.split("\\s+");
            Set<String> phrases = new LinkedHashSet<>();

            if (words.length > 1) {
                for (int start = 0; start < words.length; start++) {
                    StringBuilder sub = new StringBuilder();
                    for (int end = start; end < words.length; end++) {
                        if (start == 0 && end == words.length - 1) {
                            continue; // full name already in exactMap
                        }
                        if (sub.length() > 0) {
                            sub.append(' ');
                        }
                        sub.append(words[end]);
                        String phrase = sub.toString();
                        if (phrase.length() >= 2) {
                            phrases.add(phrase);
                        }
                    }
                }
            }

            // Also include singular/plural variants for single words (e.g. "Banana" <-> "Bananas", "Potatoes" -> "Potato", "Berries" -> "Berry")
            Set<String> withInflections = new LinkedHashSet<>(phrases);
            for (String w : words) {
                if (w.length() >= 3) {
                    String lw = w.toLowerCase(Locale.ROOT);
                    if (lw.endsWith("ies") && w.length() >= 4) {
                        withInflections.add(w.substring(0, w.length() - 3) + "y");
                    } else if ((lw.endsWith("oes") || lw.endsWith("ches") || lw.endsWith("shes") || lw.endsWith("xes")) && w.length() >= 4) {
                        withInflections.add(w.substring(0, w.length() - 2));
                    } else if (lw.endsWith("s") && !lw.endsWith("ss")) {
                        withInflections.add(w.substring(0, w.length() - 1));
                    } else {
                        withInflections.add(w + "s");
                    }
                }
            }

            for (String p : withInflections) {
                String key = p.toLowerCase(Locale.ROOT);
                if (exactMap.containsKey(key)) {
                    continue;
                }
                List<List<ScopedIngredient>> list = partialMap.computeIfAbsent(key, k -> new ArrayList<>());
                if (!list.contains(group)) {
                    list.add(group);
                }
            }
        }

        List<MatchCandidate> all = new ArrayList<>(exactMap.values());
        for (Map.Entry<String, List<List<ScopedIngredient>>> entry : partialMap.entrySet()) {
            all.add(new MatchCandidate(entry.getKey(), false, entry.getValue()));
        }

        // Longest phrase first; ties go to exact match
        all.sort(Comparator
                .comparingInt((MatchCandidate c) -> c.phrase().length()).reversed()
                .thenComparing((MatchCandidate c) -> c.exact() ? 0 : 1));
        return all;
    }

    private static void addPlain(List<StepSegment> out, String raw) {
        String text = TextFormat.temperatures(raw);
        var m = TextFormat.MEASURE.matcher(text);
        int last = 0;
        while (m.find()) {
            if (m.start() > last) {
                out.add(new StepSegment(text.substring(last, m.start()), null, false));
            }
            out.add(new StepSegment(m.group(), null, true));
            last = m.end();
        }
        if (last < text.length()) {
            out.add(new StepSegment(text.substring(last), null, false));
        }
    }

    private static List<StepSegment> plainList(String raw) {
        List<StepSegment> out = new ArrayList<>();
        addPlain(out, raw);
        return out;
    }

    private static String formatCandidateTooltip(
            List<List<ScopedIngredient>> matchedGroups,
            int basePortions,
            int targetPortions
    ) {
        if (matchedGroups.size() == 1) {
            return formatGroupTooltip(matchedGroups.getFirst(), basePortions, targetPortions);
        }
        List<String> parts = new ArrayList<>();
        for (List<ScopedIngredient> group : matchedGroups) {
            String name = TextFormat.titleCase(group.getFirst().canonicalName());
            String amt = formatGroupTooltip(group, basePortions, targetPortions);
            if (!amt.isEmpty()) {
                parts.add(amt + " (" + name + ")");
            }
        }
        return String.join(" · ", parts);
    }

    private static String formatGroupTooltip(List<ScopedIngredient> group, int basePortions, int targetPortions) {
        if (group.size() == 1) {
            return formatSingleAmount(group.getFirst().item(), basePortions, targetPortions);
        }
        List<String> parts = new ArrayList<>();
        for (ScopedIngredient scoped : group) {
            String amt = formatSingleAmount(scoped.item(), basePortions, targetPortions);
            if (!amt.isEmpty()) {
                if (scoped.sectionTitle() != null && !scoped.sectionTitle().isEmpty()) {
                    parts.add(amt + " (" + scoped.sectionTitle() + ")");
                } else {
                    parts.add(amt);
                }
            }
        }
        return String.join(" · ", parts);
    }

    private static String formatSingleAmount(IngredientItem item, int basePortions, int targetPortions) {
        if (item == null) {
            return "";
        }
        if (item.hasAmountText()) {
            return item.getAmountText().trim();
        }
        if (item.getAmount() == null) {
            return "";
        }
        String amount = item.formattedScaledAmount(basePortions, targetPortions);
        String unit = item.getUnit() != null ? item.getUnit().symbolFor(amount) : "";
        return unit.isEmpty() ? amount : (amount + " " + unit);
    }
}
