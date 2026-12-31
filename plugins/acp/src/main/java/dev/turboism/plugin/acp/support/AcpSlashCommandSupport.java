package dev.turboism.plugin.acp.support;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Pure normalization, metadata, and fuzzy matching helpers for ACP session slash commands. */
public final class AcpSlashCommandSupport {

    private static final String PREFIX = "/";
    private static final Pattern NAME = Pattern.compile("/?[\\p{L}\\p{N}_.:-][\\p{L}\\p{N}_.:/-]{0,127}");
    private static final Pattern ARGUMENT = Pattern.compile("(?U)\\s");
    private static final Pattern PLACEHOLDER = Pattern.compile("<[^<>\\r\\n]+>");
    private static final int MAX_COMMANDS = 512;
    private static final int FIRST = 0;
    /** Multiplier separating match tiers from field priority indices in computed ranks. */
    public static final int RANK_FIELD_MULTIPLIER = 16;

    private static final int TIER_PREFIX = 0;
    private static final int TIER_SUBSTRING = 1;
    private static final int TIER_SUBSEQUENCE = 2;
    private static final int NO_MATCH = -1;

    private AcpSlashCommandSupport() {}

    /**
     * Structured metadata for an ACP slash command.
     *
     * @param name command name (normalized with a leading slash when passed through {@link #normalizeDescriptors})
     * @param description optional human-readable command description, never null
     * @param inputHint optional argument/input hint advertised by the agent, never null
     */
    public record CommandDescriptor(String name, String description, String inputHint) {
        /**
         * Normalizes nullable metadata fields to trimmed non-null strings.
         *
         * @param name raw command name
         * @param description optional command description
         * @param inputHint optional argument/input hint
         */
        public CommandDescriptor {
            name = name == null ? "" : name.strip();
            description = description == null ? "" : description.strip();
            inputHint = inputHint == null ? "" : inputHint.strip();
        }
    }

    /**
     * Inline slash token span identified immediately before the caret.
     *
     * @param start inclusive index of the leading {@code '/'} character
     * @param end exclusive end index (caret position)
     * @param query text following the leading {@code '/'} up to {@code end}
     */
    public record SlashToken(int start, int end, String query) {}

    /**
     * Half-open character range inside a text string.
     *
     * @param start inclusive start index
     * @param end exclusive end index
     */
    public record TextRange(int start, int end) {}

    /**
     * Filters, normalizes leading slashes, deduplicates, and bounds a command catalog.
     *
     * @param names raw slash command names
     * @return normalized command list
     */
    public static List<String> normalize(final List<String> names) {
        return names.stream()
                .filter(name -> name != null && NAME.matcher(name).matches())
                .map(name -> name.startsWith(PREFIX) ? name : PREFIX + name)
                .distinct()
                .limit(MAX_COMMANDS)
                .toList();
    }

    /**
     * Filters, normalizes leading slashes, deduplicates, and bounds structured command descriptors.
     *
     * @param descriptors raw slash command descriptors
     * @return normalized command descriptor list
     */
    public static List<CommandDescriptor> normalizeDescriptors(final List<CommandDescriptor> descriptors) {
        if (descriptors == null || descriptors.isEmpty()) return List.of();
        final Map<String, CommandDescriptor> unique = new LinkedHashMap<>();
        for (final CommandDescriptor descriptor : descriptors) {
            if (descriptor == null || !NAME.matcher(descriptor.name()).matches()) continue;
            final String normalizedName =
                    descriptor.name().startsWith(PREFIX) ? descriptor.name() : PREFIX + descriptor.name();
            final CommandDescriptor normalized =
                    new CommandDescriptor(normalizedName, descriptor.description(), descriptor.inputHint());
            final CommandDescriptor existing = unique.get(normalizedName);
            if (existing == null) {
                if (unique.size() >= MAX_COMMANDS) break;
                unique.put(normalizedName, normalized);
            } else if ((existing.description().isEmpty()
                            && !normalized.description().isEmpty())
                    || (existing.inputHint().isEmpty()
                            && !normalized.inputHint().isEmpty())) {
                unique.put(
                        normalizedName,
                        new CommandDescriptor(
                                normalizedName,
                                existing.description().isEmpty() ? normalized.description() : existing.description(),
                                existing.inputHint().isEmpty() ? normalized.inputHint() : existing.inputHint()));
            }
        }
        return List.copyOf(unique.values());
    }

    /**
     * Wraps plain command names into {@link CommandDescriptor} instances with empty metadata.
     *
     * @param names raw slash command names
     * @return normalized command descriptors
     */
    public static List<CommandDescriptor> descriptorsFromNames(final List<String> names) {
        if (names == null || names.isEmpty()) return List.of();
        return normalize(names).stream()
                .map(name -> new CommandDescriptor(name, "", ""))
                .toList();
    }

    /**
     * Extracts command names from a list of {@link CommandDescriptor}s.
     *
     * @param descriptors command descriptors
     * @return command names in order
     */
    public static List<String> names(final List<CommandDescriptor> descriptors) {
        if (descriptors == null || descriptors.isEmpty()) return List.of();
        return descriptors.stream().map(CommandDescriptor::name).toList();
    }

    /**
     * Parses raw ACP {@code availableCommands} entries into normalized {@link CommandDescriptor} instances.
     *
     * @param rawEntries raw protocol value (expected to be a list of command maps)
     * @param sanitizer optional metadata sanitizer applied to non-empty descriptions and input hints
     * @return normalized command descriptors
     */
    public static List<CommandDescriptor> parseRawDescriptors(
            final Object rawEntries, final UnaryOperator<String> sanitizer) {
        if (!(rawEntries instanceof List<?> entries) || entries.isEmpty()) return List.of();
        final UnaryOperator<String> clean = sanitizer == null ? UnaryOperator.identity() : sanitizer;
        final ArrayList<CommandDescriptor> descriptors = new ArrayList<>();
        for (final Object entry : entries) {
            if (!(entry instanceof Map<?, ?> command)) continue;
            final Object rawName = command.get("name");
            if (!(rawName instanceof String name) || name.isBlank()) continue;
            final String description = sanitizeField(command.get("description"), clean);
            String inputHint = "";
            if (command.get("input") instanceof Map<?, ?> input) {
                inputHint = sanitizeField(input.get("hint"), clean);
            }
            descriptors.add(new CommandDescriptor(name, description, inputHint));
        }
        return normalizeDescriptors(descriptors);
    }

    private static String sanitizeField(final Object raw, final UnaryOperator<String> clean) {
        if (!(raw instanceof String text)) return "";
        final String trimmed = text.strip();
        return trimmed.isEmpty() ? "" : clean.apply(trimmed);
    }

    /**
     * Returns whether the leading token of {@code text} matches a command in {@code commands}.
     *
     * @param text user input text
     * @param commands normalized slash commands
     * @return {@code true} if the leading token matches a known command
     */
    public static boolean matches(final String text, final List<String> commands) {
        if (!text.startsWith(PREFIX)) return false;
        final var boundary = ARGUMENT.matcher(text);
        return commands.contains(boundary.find() ? text.substring(FIRST, boundary.start()) : text);
    }

    /**
     * Identifies an inline {@code /token} immediately preceding {@code caret} when the slash starts
     * at index 0 or immediately after any whitespace character.
     *
     * @param text full composer text
     * @param caret current caret offset
     * @return the active slash token if present
     */
    public static Optional<SlashToken> findSlashToken(final String text, final int caret) {
        if (text == null || caret <= FIRST || caret > text.length()) return Optional.empty();
        int tokenStart = caret;
        while (tokenStart > FIRST && !Character.isWhitespace(text.charAt(tokenStart - 1))) {
            tokenStart--;
        }
        if (tokenStart >= caret || text.charAt(tokenStart) != '/') return Optional.empty();
        return Optional.of(new SlashToken(tokenStart, caret, text.substring(tokenStart + 1, caret)));
    }

    /**
     * Normalizes a query or searchable field string to lowercase using {@link Locale#ROOT}.
     *
     * @param text raw query or candidate text
     * @return lowercase string, or {@code ""} when {@code text} is {@code null} or empty
     */
    public static String normalizeQuery(final String text) {
        if (text == null || text.isEmpty()) return "";
        return text.toLowerCase(Locale.ROOT);
    }

    /**
     * Computes a case-insensitive fuzzy match rank across candidate fields. Lower non-negative
     * ranks sort earlier: prefix matches precede substring matches, which precede ordered
     * subsequence matches. Within the same tier, earlier fields in {@code fields} sort first.
     *
     * @param query user query text without leading slash
     * @param fields candidate searchable texts ordered by priority (e.g., command name, title, description)
     * @return non-negative rank on match, or {@code -1} when no field matches
     */
    public static int matchRank(final String query, final String... fields) {
        if (query == null || query.isEmpty()) return FIRST;
        if (fields == null || fields.length == 0) return NO_MATCH;
        final String needle = query.toLowerCase(Locale.ROOT);
        int bestRank = Integer.MAX_VALUE;
        for (int fieldIndex = 0; fieldIndex < fields.length; fieldIndex++) {
            final String field = fields[fieldIndex];
            if (field == null || field.isEmpty()) continue;
            final int tier = matchTier(field.toLowerCase(Locale.ROOT), needle);
            if (tier != NO_MATCH) {
                final int rank = tier * RANK_FIELD_MULTIPLIER + Math.min(fieldIndex, RANK_FIELD_MULTIPLIER - 1);
                if (rank < bestRank) {
                    bestRank = rank;
                    if (bestRank == FIRST) return FIRST;
                }
            }
        }
        return bestRank == Integer.MAX_VALUE ? NO_MATCH : bestRank;
    }

    /**
     * Computes a fuzzy match rank across pre-lowercased candidate fields without allocating
     * temporary lowercase strings.
     *
     * @param lowerQuery query already normalized with {@link #normalizeQuery(String)}
     * @param lowerFields candidate fields already normalized with {@link #normalizeQuery(String)}
     * @return non-negative rank on match, or {@code -1} when no field matches
     */
    public static int matchRankPrelowered(final String lowerQuery, final String... lowerFields) {
        if (lowerQuery == null || lowerQuery.isEmpty()) return FIRST;
        if (lowerFields == null || lowerFields.length == 0) return NO_MATCH;
        int bestRank = Integer.MAX_VALUE;
        for (int fieldIndex = 0; fieldIndex < lowerFields.length; fieldIndex++) {
            final String field = lowerFields[fieldIndex];
            if (field == null || field.isEmpty()) continue;
            final int tier = matchTier(field, lowerQuery);
            if (tier != NO_MATCH) {
                final int rank = tier * RANK_FIELD_MULTIPLIER + Math.min(fieldIndex, RANK_FIELD_MULTIPLIER - 1);
                if (rank < bestRank) {
                    bestRank = rank;
                    if (bestRank == FIRST) return FIRST;
                }
            }
        }
        return bestRank == Integer.MAX_VALUE ? NO_MATCH : bestRank;
    }

    /**
     * Zero-varargs-allocation overload of {@link #matchRankPrelowered(String, String...)} for
     * three pre-lowercased candidate fields.
     *
     * @param lowerQuery query already normalized with {@link #normalizeQuery(String)}
     * @param lowerField0 highest-priority pre-lowercased field
     * @param lowerField1 second-priority pre-lowercased field
     * @param lowerField2 third-priority pre-lowercased field
     * @return non-negative rank on match, or {@code -1} when no field matches
     */
    public static int matchRankPrelowered(
            final String lowerQuery, final String lowerField0, final String lowerField1, final String lowerField2) {
        if (lowerQuery == null || lowerQuery.isEmpty()) return FIRST;
        int bestRank = Integer.MAX_VALUE;
        if (lowerField0 != null && !lowerField0.isEmpty()) {
            final int tier = matchTier(lowerField0, lowerQuery);
            if (tier != NO_MATCH) {
                bestRank = tier * RANK_FIELD_MULTIPLIER;
                if (bestRank == FIRST) return FIRST;
            }
        }
        if (lowerField1 != null && !lowerField1.isEmpty()) {
            final int tier = matchTier(lowerField1, lowerQuery);
            if (tier != NO_MATCH) {
                final int rank = tier * RANK_FIELD_MULTIPLIER + 1;
                if (rank < bestRank) bestRank = rank;
            }
        }
        if (lowerField2 != null && !lowerField2.isEmpty()) {
            final int tier = matchTier(lowerField2, lowerQuery);
            if (tier != NO_MATCH) {
                final int rank = tier * RANK_FIELD_MULTIPLIER + 2;
                if (rank < bestRank) bestRank = rank;
            }
        }
        return bestRank == Integer.MAX_VALUE ? NO_MATCH : bestRank;
    }

    private static int matchTier(final String candidate, final String needle) {
        if (candidate.startsWith(needle)) return TIER_PREFIX;
        if (candidate.contains(needle)) return TIER_SUBSTRING;
        if (isSubsequence(candidate, needle)) return TIER_SUBSEQUENCE;
        return NO_MATCH;
    }

    private static boolean isSubsequence(final String candidate, final String needle) {
        int needleIndex = 0;
        final int needleLength = needle.length();
        for (int i = 0; i < candidate.length() && needleIndex < needleLength; i++) {
            if (candidate.charAt(i) == needle.charAt(needleIndex)) needleIndex++;
        }
        return needleIndex == needleLength;
    }

    /**
     * Finds the first {@code <...>} placeholder span within a template string.
     *
     * @param text template text
     * @return range of the first placeholder, if any
     */
    public static Optional<TextRange> firstPlaceholder(final String text) {
        if (text == null || text.isEmpty()) return Optional.empty();
        final Matcher matcher = PLACEHOLDER.matcher(text);
        return matcher.find() ? Optional.of(new TextRange(matcher.start(), matcher.end())) : Optional.empty();
    }
}
