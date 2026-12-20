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

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Text formatting and regex matchers for Celsius temperatures, cooking durations,
 * title-cased ingredient lists, and sentence-aware mention capitalization.
 */
public final class TextFormat {

    // 180C, 180 C, 180°C, 350F, 350 F, 350°F -> 180°C / 350°F
    private static final Pattern TEMPERATURE =
            Pattern.compile("(?<![\\w@.,])(\\d+(?:[.,]\\d+)?)\\s?°?([CF])\\b");

    // Temperatures (°C / °F) & durations, including ranges:
    // 180°C, 350°F, 180-200°C, 350°F to 375°F, 30 sec, 20 min, 10-15 minutes, 2 hours, 1 to 2 days
    public static final Pattern MEASURE = Pattern.compile(
            "(?<![\\w@.,])(?:"
                    + "\\d+(?:[.,]\\d+)?(?:\\s?°?[CF])?(?:\\s?[-\\u2013]\\s?|\\s+to\\s+)\\d+(?:[.,]\\d+)?\\s?°?[CF]"
                    + "|\\d+(?:[.,]\\d+)?\\s?°?[CF]"
                    + "|\\d+(?:[.,]\\d+)?(?:(?:\\s?[-\\u2013]\\s?|\\s+to\\s+)\\d+(?:[.,]\\d+)?)?\\s?(?i:sec(?:ond)?s?|min(?:ute)?s?|h(?:ou)?rs?|days?)"
                    + ")\\b");

    private TextFormat() {}

    public static String temperatures(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        return TEMPERATURE.matcher(text).replaceAll("$1°$2");
    }

    /**
     * Capitalise each word for the ingredients view (e.g. "ripe bananas" -> "Ripe Bananas",
     * "all-purpose flour" -> "All-Purpose Flour").
     */
    public static String titleCase(String text) {
        if (text == null || text.isBlank()) {
            return text == null ? "" : text;
        }
        StringBuilder sb = new StringBuilder(text.length());
        boolean capNext = true;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isWhitespace(c) || c == '-' || c == '/' || c == '(') {
                sb.append(c);
                capNext = true;
            } else if (capNext && Character.isLetter(c)) {
                sb.append(Character.toUpperCase(c));
                capNext = false;
            } else {
                sb.append(Character.toLowerCase(c));
                if (Character.isLetterOrDigit(c)) {
                    capNext = false;
                }
            }
        }
        return sb.toString();
    }

    /**
     * Sentence-case when at the start of a sentence (first letter uppercase, rest lowercase);
     * full lowercase when in the middle of a sentence.
     */
    public static String formatMentionForPosition(String matchedText, boolean sentenceStart) {
        if (matchedText == null || matchedText.isEmpty()) {
            return "";
        }
        String lower = matchedText.toLowerCase(Locale.ROOT);
        if (!sentenceStart) {
            return lower;
        }
        StringBuilder sb = new StringBuilder(lower.length());
        boolean capped = false;
        for (int i = 0; i < lower.length(); i++) {
            char c = lower.charAt(i);
            if (!capped && Character.isLetter(c)) {
                sb.append(Character.toUpperCase(c));
                capped = true;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    public static boolean isSentenceStart(String text, int index) {
        int j = index - 1;
        while (j >= 0) {
            char c = text.charAt(j);
            if (c == ' ' || c == '\t' || c == '"' || c == '\'' || c == '(' || c == '[' || c == '\u201C' || c == '\u2018') {
                j--;
                continue;
            }
            return c == '\n' || c == '\r' || c == '.' || c == '!' || c == '?';
        }
        return true;
    }
}
