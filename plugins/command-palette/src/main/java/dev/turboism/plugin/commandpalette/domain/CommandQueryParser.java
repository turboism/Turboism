package dev.turboism.plugin.commandpalette.domain;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Package-private query parsing, prefix completion, normalization, and subsequence scoring
 * collaborator for {@link CommandMatcher}.
 */
final class CommandQueryParser {

    private static final int[] NO_HITS = new int[0];

    private static final List<String> ENTITY_PREFIX_COMPLETIONS =
            List.of("mesh", "def", "part", "param", "artmesh", "deformer", "parameter");

    private record PrefixSpec(String keyword, Set<CommandMatcher.EntityKind> kinds) {}

    private static final List<PrefixSpec> PREFIX_SPECS = List.of(
            new PrefixSpec("artmesh", Set.of(CommandMatcher.EntityKind.ART_MESH)),
            new PrefixSpec("mesh", Set.of(CommandMatcher.EntityKind.ART_MESH)),
            new PrefixSpec(
                    "deformer",
                    Set.of(CommandMatcher.EntityKind.WARP_DEFORMER, CommandMatcher.EntityKind.ROTATION_DEFORMER)),
            new PrefixSpec(
                    "def",
                    Set.of(CommandMatcher.EntityKind.WARP_DEFORMER, CommandMatcher.EntityKind.ROTATION_DEFORMER)),
            new PrefixSpec("part", Set.of(CommandMatcher.EntityKind.PART)),
            new PrefixSpec("parameter", Set.of(CommandMatcher.EntityKind.PARAMETER)),
            new PrefixSpec("param", Set.of(CommandMatcher.EntityKind.PARAMETER)));

    private CommandQueryParser() {}

    static CommandMatcher.ParsedQuery parseQuery(
            final String query, final Set<CommandMatcher.EntityKind> allEntityKinds) {
        if (query == null || query.isEmpty()) {
            return new CommandMatcher.ParsedQuery(false, allEntityKinds, "", "");
        }
        int start = 0;
        while (start < query.length() && Character.isWhitespace(query.charAt(start))) {
            start++;
        }
        if (start >= query.length() || query.charAt(start) != '@') {
            return new CommandMatcher.ParsedQuery(false, allEntityKinds, "", query);
        }
        final String afterAt = query.substring(start + 1);
        final String lower = afterAt.toLowerCase(Locale.ROOT);
        final CommandMatcher.ParsedQuery keywordMatch = matchPrefixKeyword(query, start, lower);
        if (keywordMatch != null) {
            return keywordMatch;
        }
        int remStart = start + 1;
        while (remStart < query.length() && Character.isWhitespace(query.charAt(remStart))) {
            remStart++;
        }
        return new CommandMatcher.ParsedQuery(
                true, allEntityKinds, query.substring(0, remStart), query.substring(remStart));
    }

    private static CommandMatcher.ParsedQuery matchPrefixKeyword(
            final String query, final int atIndex, final String lowerAfterAt) {
        for (final PrefixSpec spec : PREFIX_SPECS) {
            final String keyword = spec.keyword();
            if (!lowerAfterAt.startsWith(keyword)) {
                continue;
            }
            final int afterKeyword = atIndex + 1 + keyword.length();
            if (afterKeyword == query.length() || Character.isWhitespace(query.charAt(afterKeyword))) {
                int remStart = afterKeyword;
                while (remStart < query.length() && Character.isWhitespace(query.charAt(remStart))) {
                    remStart++;
                }
                return new CommandMatcher.ParsedQuery(
                        true, spec.kinds(), query.substring(0, remStart), query.substring(remStart));
            }
        }
        return null;
    }

    static String entityPrefixCompletion(final String query) {
        if (query == null || query.isEmpty()) {
            return null;
        }
        int start = 0;
        while (start < query.length() && Character.isWhitespace(query.charAt(start))) {
            start++;
        }
        if (start >= query.length() || query.charAt(start) != '@') {
            return null;
        }
        final String afterAt = query.substring(start + 1);
        for (int index = 0; index < afterAt.length(); index++) {
            if (Character.isWhitespace(afterAt.charAt(index))) {
                return null;
            }
        }
        final String lower = afterAt.toLowerCase(Locale.ROOT);
        final String leading = query.substring(0, start);
        for (final String keyword : ENTITY_PREFIX_COMPLETIONS) {
            if (keyword.startsWith(lower)) {
                return leading + "@" + keyword + " ";
            }
        }
        return null;
    }

    /**
     * Zero-allocation subsequence check over a precomputed {@link CommandMatcher.NormalizedText},
     * allocating the hit-index array only when all characters of {@code normalizedQuery} match.
     */
    static int[] matchIndexed(final String normalizedQuery, final CommandMatcher.NormalizedText field) {
        final int queryLength = normalizedQuery.length();
        final char[] chars = field.chars();
        final int candidateLength = chars.length;
        if (queryLength == 0) {
            return NO_HITS;
        }
        if (queryLength > candidateLength) {
            return null;
        }
        int queryIndex = 0;
        int firstMatchIndex = -1;
        char target = normalizedQuery.charAt(0);
        for (int candidateIndex = 0;
                candidateIndex < candidateLength && (candidateLength - candidateIndex) >= (queryLength - queryIndex);
                candidateIndex++) {
            if (chars[candidateIndex] == target) {
                if (queryIndex == 0) {
                    firstMatchIndex = candidateIndex;
                }
                queryIndex++;
                if (queryIndex == queryLength) {
                    break;
                }
                target = normalizedQuery.charAt(queryIndex);
            }
        }
        if (queryIndex < queryLength) {
            return null;
        }
        final int[] result = new int[queryLength];
        final int[] originMap = field.originMap();
        result[0] = originMap[firstMatchIndex];
        queryIndex = 1;
        for (int candidateIndex = firstMatchIndex + 1;
                candidateIndex < candidateLength && queryIndex < queryLength;
                candidateIndex++) {
            if (chars[candidateIndex] == normalizedQuery.charAt(queryIndex)) {
                result[queryIndex++] = originMap[candidateIndex];
            }
        }
        return result;
    }

    /**
     * Field ranking: contiguous substring hits score ahead of scattered subsequences;
     * earlier first hit, tighter span and shorter fields win inside a tier.
     */
    static int fieldScore(final int[] hits, final int textLength) {
        if (hits == null || hits.length == 0) {
            return Integer.MAX_VALUE;
        }
        final int span = hits[hits.length - 1] - hits[0] + 1;
        final int scatter = span - hits.length;
        return scatter * 8 + hits[0] * 4 + textLength;
    }

    /** Normalizes {@code text} for comparison; never {@code null}. */
    static String normalize(final String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        final StringBuilder normalized = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            final char character = text.charAt(index);
            if (isSeparator(character)) {
                continue;
            }
            normalized.append(normalizeChar(character));
        }
        return normalized.toString();
    }

    static boolean isSeparator(final char character) {
        return character == '.'
                || character == '_'
                || character == '-'
                || character == '/'
                || character == '\\'
                || character == '　'
                || Character.isWhitespace(character);
    }

    static char normalizeChar(final char character) {
        // Full-width ASCII (Ａ-Ｚａ-ｚ０-９) folds onto ASCII before case folding.
        final char ascii = character >= 'Ａ' && character <= 'ｚ' ? (char) (character - ('Ａ' - 'A')) : character;
        return Character.toLowerCase(ascii);
    }
}
