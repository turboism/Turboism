package dev.turboism.plugin.commandpalette;

import dev.turboism.sdk.cubism.command.EditorCommand;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Fuzzy query matching for the command palette.
 *
 * <p>The query and each candidate are normalized before comparison: case is folded with
 * {@link Locale#ROOT}, separator characters ({@code . _ -} and whitespace) are dropped, and
 * full-width ASCII letters are folded to their ASCII form, so {@code "newmodel"},
 * {@code "New Model"} and {@code "new.model"} all resolve to the same normalized text.
 * A candidate matches when the normalized query is a subsequence of the normalized field;
 * hits are reported as indices into the original (un-normalized) field text so the renderer
 * can highlight the characters the user actually sees.
 */
public final class CommandMatcher {

    private CommandMatcher() {}

    /** The execution path a palette row dispatches to. */
    public enum Kind {
        /** A parameterless host menu command executed via {@code EditorCommandService}. */
        COMMAND,
        /** A plugin-registered action invoked via {@code ActionCatalogService}. */
        ACTION
    }

    /**
     * One palette row: its stable identifier and display name, plus the dispatch payload
     * implied by {@link #kind()} — {@link #command()} for a {@link Kind#COMMAND} row,
     * {@link #pluginId()} for the owner of a {@link Kind#ACTION} row (whose {@link #id()}
     * is the action id). The unused payload slot is {@code null}.
     */
    public record Entry(Kind kind, String id, String name, EditorCommand command, String pluginId) {
        public Entry {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            if (kind == Kind.COMMAND) {
                Objects.requireNonNull(command, "command");
            } else {
                Objects.requireNonNull(pluginId, "pluginId");
            }
        }

        /** A host-command row. */
        public static Entry command(final EditorCommand command, final String id, final String name) {
            return new Entry(Kind.COMMAND, id, name, command, null);
        }

        /** A plugin-action row owned by {@code pluginId}; {@code id} is the action id. */
        public static Entry action(final String pluginId, final String actionId, final String name) {
            return new Entry(Kind.ACTION, actionId, name, null, pluginId);
        }
    }

    /**
     * A matched row. {@code nameHits} / {@code idHits} hold ascending indices into
     * {@code entry.name()} / {@code entry.id()} for the characters the query matched;
     * the array is empty when that field did not match.
     */
    public record Match(Entry entry, int score, int[] nameHits, int[] idHits) {

        /** Returns the matched indices for the field the row is best described by. */
        public int[] hits() {
            return nameHits.length > 0 ? nameHits : idHits;
        }
    }

    /**
     * Returns a stable, locale-independent key identifying {@code entry} across catalog
     * refreshes within a session.
     */
    public static String entryKey(final Entry entry) {
        Objects.requireNonNull(entry, "entry");
        return entry.kind().name() + ":" + (entry.pluginId() == null ? "" : entry.pluginId()) + ":" + entry.id();
    }

    /**
     * Returns initial rows for a blank query: recently executed entries first (in
     * most-recent-first order, skipping keys no longer in {@code entries}), followed by
     * the remaining entries in their existing catalog order. Returned rows carry empty
     * hit arrays so no characters are highlighted.
     */
    public static List<Match> initialMatches(final List<Entry> entries, final List<String> recentKeys) {
        Objects.requireNonNull(entries, "entries");
        if (entries.isEmpty()) {
            return List.of();
        }
        final List<Match> ordered = new ArrayList<>(entries.size());
        final Set<String> included = new HashSet<>(entries.size());
        if (recentKeys != null && !recentKeys.isEmpty()) {
            final Map<String, Entry> byKey = new HashMap<>(entries.size());
            final Map<String, Entry> byId = new HashMap<>(entries.size());
            for (final Entry entry : entries) {
                byKey.putIfAbsent(entryKey(entry), entry);
                byId.putIfAbsent(entry.id(), entry);
            }
            for (final String recentKey : recentKeys) {
                if (recentKey == null || recentKey.isBlank()) {
                    continue;
                }
                Entry entry = byKey.get(recentKey);
                if (entry == null) {
                    entry = byId.get(recentKey);
                }
                if (entry != null && included.add(entryKey(entry))) {
                    ordered.add(new Match(entry, ordered.size(), new int[0], new int[0]));
                }
            }
        }
        for (final Entry entry : entries) {
            if (included.add(entryKey(entry))) {
                ordered.add(new Match(entry, ordered.size(), new int[0], new int[0]));
            }
        }
        return List.copyOf(ordered);
    }

    /**
     * Returns the entries matching {@code query}, best first. A blank query matches
     * nothing — the dropdown only opens on real input.
     */
    public static List<Match> match(final String query, final List<Entry> entries) {
        Objects.requireNonNull(entries, "entries");
        final String normalizedQuery = normalize(query);
        if (normalizedQuery.isEmpty()) {
            return List.of();
        }
        final List<Match> matches = new ArrayList<>();
        for (final Entry entry : entries) {
            final int[] nameHits = hits(normalizedQuery, entry.name());
            final int[] idHits = hits(normalizedQuery, entry.id());
            if (nameHits == null && idHits == null) {
                continue;
            }
            final int score = Math.min(fieldScore(nameHits, entry.name()), fieldScore(idHits, entry.id()));
            matches.add(new Match(
                    entry, score, nameHits == null ? new int[0] : nameHits, idHits == null ? new int[0] : idHits));
        }
        matches.sort(Comparator.comparingInt(Match::score)
                .thenComparing(match -> match.entry().name(), String.CASE_INSENSITIVE_ORDER));
        return List.copyOf(matches);
    }

    /**
     * Returns the best completion text for the current input: the field (name preferred,
     * then id) of {@code match} whose raw text starts with {@code query} ignoring case,
     * or {@code null} when neither field prefix-matches.
     */
    public static String completion(final String query, final Match match) {
        if (match == null || query == null || query.isEmpty()) {
            return null;
        }
        if (startsWithIgnoreCase(match.entry().name(), query)) {
            return match.entry().name();
        }
        if (startsWithIgnoreCase(match.entry().id(), query)) {
            return match.entry().id();
        }
        return null;
    }

    private static boolean startsWithIgnoreCase(final String text, final String prefix) {
        return text.regionMatches(true, 0, prefix, 0, prefix.length());
    }

    /**
     * Greedy subsequence scan of the normalized query over the normalized candidate.
     * Earliest-possible indices keep contiguous runs contiguous; returns {@code null}
     * when the query is not a subsequence.
     */
    static int[] hits(final String normalizedQuery, final String text) {
        final int[] origin = originMap(text);
        final int[] result = new int[normalizedQuery.length()];
        int queryIndex = 0;
        for (int textIndex = 0; textIndex < origin.length && queryIndex < normalizedQuery.length(); textIndex++) {
            final char normalized = normalizeChar(text.charAt(origin[textIndex]));
            if (normalized == normalizedQuery.charAt(queryIndex)) {
                result[queryIndex++] = origin[textIndex];
            }
        }
        return queryIndex == normalizedQuery.length() ? result : null;
    }

    /**
     * Maps each kept (normalized) character index back to its index in {@code text}.
     * Dropped separator characters never appear in the map, so hit indices always point
     * at visible characters.
     */
    private static int[] originMap(final String text) {
        final int[] origin = new int[text.length()];
        int kept = 0;
        for (int index = 0; index < text.length(); index++) {
            if (!isSeparator(text.charAt(index))) {
                origin[kept++] = index;
            }
        }
        return java.util.Arrays.copyOf(origin, kept);
    }

    /**
     * Field ranking: contiguous substring hits score ahead of scattered subsequences;
     * earlier first hit, tighter span and shorter fields win inside a tier.
     */
    private static int fieldScore(final int[] hits, final String text) {
        if (hits == null || hits.length == 0) {
            return Integer.MAX_VALUE;
        }
        final int span = hits[hits.length - 1] - hits[0] + 1;
        final int scatter = span - hits.length;
        return scatter * 8 + hits[0] * 4 + text.length();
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

    private static boolean isSeparator(final char character) {
        return character == '.'
                || character == '_'
                || character == '-'
                || character == '　'
                || Character.isWhitespace(character);
    }

    private static char normalizeChar(final char character) {
        // Full-width ASCII (Ａ-Ｚａ-ｚ０-９) folds onto ASCII before case folding.
        final char ascii = character >= 'Ａ' && character <= 'ｚ' ? (char) (character - ('Ａ' - 'A')) : character;
        return Character.toLowerCase(ascii);
    }
}
