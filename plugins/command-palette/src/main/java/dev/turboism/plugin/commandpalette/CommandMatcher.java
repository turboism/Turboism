package dev.turboism.plugin.commandpalette;

import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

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
        ACTION,
        /** A recently opened Cubism project opened via {@code RecentFileService}. */
        PROJECT
    }

    /** Prefix used for {@link Kind#PROJECT} entry identifiers to prevent collisions with commands and actions. */
    public static final String PROJECT_ID_PREFIX = "project:";

    /**
     * One palette row: its stable identifier and display name, plus the dispatch payload
     * implied by {@link #kind()} — {@link #command()} for a {@link Kind#COMMAND} row,
     * {@link #pluginId()} for the owner of a {@link Kind#ACTION} row (whose {@link #id()}
     * is the action id), or {@link #recentFileId()} and optional {@link #path()} for a
     * {@link Kind#PROJECT} row — and an optional declared keyboard {@link #shortcut()} or badge.
     * Unused payload slots are {@code null}.
     *
     * @param kind the kind
     * @param id the id
     * @param name the name
     * @param command the command
     * @param pluginId the plugin id
     * @param shortcut the shortcut
     * @param recentFileId the recent file id
     * @param path the path
     */
    public record Entry(
            Kind kind,
            String id,
            String name,
            EditorCommand command,
            String pluginId,
            String shortcut,
            RecentFileId recentFileId,
            String path) {
        /**
         * Creates a new {@code Entry} instance.
         *
         * @param kind the kind
         * @param id the id
         * @param name the name
         * @param command the command
         * @param pluginId the plugin id
         * @param shortcut the shortcut
         * @param recentFileId the recent file id
         * @param path the path
         */
        public Entry {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            switch (kind) {
                case COMMAND -> Objects.requireNonNull(command, "command");
                case ACTION -> Objects.requireNonNull(pluginId, "pluginId");
                case PROJECT -> Objects.requireNonNull(recentFileId, "recentFileId");
            }
            shortcut = shortcut == null || shortcut.isBlank() ? null : shortcut.trim();
            path = path == null || path.isBlank() ? null : path.trim();
        }

        /**
         * Backwards-compatible constructor for command and action entries.
         *
         * @param kind row kind
         * @param id stable row identifier
         * @param name localized display name
         * @param command host command when {@code kind == Kind.COMMAND}
         * @param pluginId owner plugin id when {@code kind == Kind.ACTION}
         * @param shortcut optional keyboard shortcut or badge label
         */
        public Entry(
                final Kind kind,
                final String id,
                final String name,
                final EditorCommand command,
                final String pluginId,
                final String shortcut) {
            this(kind, id, name, command, pluginId, shortcut, null, null);
        }

        /**
         * Secondary text searched and rendered alongside {@link #name()}: file path for projects, id otherwise.
         *
         * @return the secondary display and search text
         */
        public String secondaryText() {
            return kind == Kind.PROJECT && path != null ? path : id;
        }

        /**
         * A host-command row without a declared shortcut.
         *
         * @param command the command
         * @param id the id
         * @param name the name
         * @return the command
         */
        public static Entry command(final EditorCommand command, final String id, final String name) {
            return command(command, id, name, null);
        }

        /**
         * A host-command row with an optional keyboard shortcut.
         *
         * @param command the command
         * @param id the id
         * @param name the name
         * @param shortcut the shortcut
         * @return the command
         */
        public static Entry command(
                final EditorCommand command, final String id, final String name, final String shortcut) {
            return new Entry(Kind.COMMAND, id, name, command, null, shortcut, null, null);
        }

        /**
         * A plugin-action row owned by {@code pluginId}; {@code id} is the action id.
         *
         * @param pluginId the plugin id
         * @param actionId the action id
         * @param name the name
         * @return the action
         */
        public static Entry action(final String pluginId, final String actionId, final String name) {
            return action(pluginId, actionId, name, null);
        }

        /**
         * A plugin-action row owned by {@code pluginId} with an optional keyboard shortcut.
         *
         * @param pluginId the plugin id
         * @param actionId the action id
         * @param name the name
         * @param shortcut the shortcut
         * @return the action
         */
        public static Entry action(
                final String pluginId, final String actionId, final String name, final String shortcut) {
            return new Entry(Kind.ACTION, actionId, name, null, pluginId, shortcut, null, null);
        }

        /**
         * A recent Cubism project row with optional absolute path and type badge.
         *
         * @param recentFileId host recent-file identifier
         * @param name project display name
         * @param path optional absolute file path
         * @param typeBadge file type badge such as {@code .cmo3} or {@code .can3}
         * @return a project palette entry
         */
        public static Entry project(
                final RecentFileId recentFileId, final String name, final String path, final String typeBadge) {
            Objects.requireNonNull(recentFileId, "recentFileId");
            return new Entry(
                    Kind.PROJECT,
                    PROJECT_ID_PREFIX + recentFileId.value(),
                    name,
                    null,
                    null,
                    typeBadge,
                    recentFileId,
                    path);
        }
    }

    /**
     * A matched row. {@code nameHits} / {@code idHits} hold ascending indices into
     * {@code entry.name()} / {@code entry.id()} for the characters the query matched;
     * the array is empty when that field did not match.
     *
     * @param entry the entry
     * @param score the score
     * @param nameHits the name hits
     * @param idHits the id hits
     */
    public record Match(Entry entry, int score, int[] nameHits, int[] idHits) {

        /**
         * Returns the matched indices for the field the row is best described by.
         *
         * @return the hits
         */
        public int[] hits() {
            return nameHits.length > 0 ? nameHits : idHits;
        }
    }

    /**
     * Returns the entries matching {@code query}, best first. A blank query matches
     * nothing — the dropdown only opens on real input.
     *
     * @param query the query
     * @param entries the entries
     * @return the match
     */
    public static List<Match> match(final String query, final List<Entry> entries) {
        Objects.requireNonNull(entries, "entries");
        final String normalizedQuery = normalize(query);
        if (normalizedQuery.isEmpty()) {
            return List.of();
        }
        final List<Match> matches = new ArrayList<>();
        for (final Entry entry : entries) {
            final String secondary = entry.secondaryText();
            final int[] nameHits = hits(normalizedQuery, entry.name());
            final int[] idHits = hits(normalizedQuery, secondary);
            if (nameHits == null && idHits == null) {
                continue;
            }
            final int score = Math.min(fieldScore(nameHits, entry.name()), fieldScore(idHits, secondary));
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
     *
     * @param query the query
     * @param match the match
     * @return the completion
     */
    public static String completion(final String query, final Match match) {
        if (match == null || query == null || query.isEmpty()) {
            return null;
        }
        if (startsWithIgnoreCase(match.entry().name(), query)) {
            return match.entry().name();
        }
        final String secondary = match.entry().secondaryText();
        if (startsWithIgnoreCase(secondary, query)) {
            return secondary;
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
                || character == '/'
                || character == '\\'
                || character == '　'
                || Character.isWhitespace(character);
    }

    private static char normalizeChar(final char character) {
        // Full-width ASCII (Ａ-Ｚａ-ｚ０-９) folds onto ASCII before case folding.
        final char ascii = character >= 'Ａ' && character <= 'ｚ' ? (char) (character - ('Ａ' - 'A')) : character;
        return Character.toLowerCase(ascii);
    }
}
