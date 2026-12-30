package dev.turboism.plugin.acp.support;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Pure parsing, fuzzy matching, and structured prompt-context formatting helpers for ACP
 * {@code @} model-entity mentions and active editor selection context.
 */
public final class AcpMentionSupport {

    /** Maximum number of selected objects serialized into a single turn's context suffix. */
    public static final int MAX_SELECTION_OBJECTS = 20;

    /** Maximum number of resolved {@code @} entities serialized into a single turn's context suffix. */
    public static final int MAX_MENTIONED_ENTITIES = 20;

    private static final char MENTION_PREFIX = '@';
    private static final String SPACE = " ";
    private static final String TRUNCATION_ELLIPSIS = "...";
    private static final String SEPARATORS = ",;:([{<，、：；（）【】「」『』+=\"'`|";

    private AcpMentionSupport() {}

    /**
     * Inline {@code @token} span identified immediately before the caret.
     *
     * @param start inclusive index of the leading {@code '@'} character
     * @param end exclusive end index (caret position)
     * @param query text following the leading {@code '@'} up to {@code end}
     */
    public record MentionToken(int start, int end, String query) {}

    /**
     * Identifies an inline {@code @token} immediately preceding {@code caret} when {@code '@'}
     * starts at index 0 or immediately after whitespace or a common separator. Strictly mutually
     * exclusive with {@link AcpSlashCommandSupport#findSlashToken(String, int)}.
     *
     * @param text full composer text
     * @param caret current caret offset
     * @return the active mention token if present
     */
    public static Optional<MentionToken> findMentionToken(final String text, final int caret) {
        if (text == null || caret <= 0 || caret > text.length()) {
            return Optional.empty();
        }
        if (AcpSlashCommandSupport.findSlashToken(text, caret).isPresent()) {
            return Optional.empty();
        }
        int cursor = caret;
        while (cursor > 0) {
            final char ch = text.charAt(cursor - 1);
            if (ch == MENTION_PREFIX) {
                final int tokenStart = cursor - 1;
                if (isValidTriggerBoundary(text, tokenStart)) {
                    return Optional.of(new MentionToken(tokenStart, caret, text.substring(cursor, caret)));
                }
                return Optional.empty();
            }
            if (Character.isWhitespace(ch) || isSeparator(ch)) {
                return Optional.empty();
            }
            cursor--;
        }
        return Optional.empty();
    }

    /**
     * Computes a fuzzy match rank for one model entity against {@code query}, delegating to
     * {@link AcpSlashCommandSupport#matchRank(String, String...)} across display name, exact ID,
     * and parent/group summary.
     *
     * @param query user query text without leading {@code '@'}
     * @param entity candidate model entity
     * @return non-negative rank on match, or {@code -1} when no field matches
     */
    public static int matchRank(final String query, final AcpModelEntityIndex.ModelEntity entity) {
        if (entity == null) {
            return -1;
        }
        return AcpSlashCommandSupport.matchRank(query, entity.name(), entity.id(), entity.parentSummary());
    }

    /**
     * Formats the canonical inline text inserted into the composer when accepting a mention item.
     *
     * @param entity accepted model entity
     * @return canonical {@code @<id> } text
     */
    public static String formatInsertText(final AcpModelEntityIndex.ModelEntity entity) {
        return MENTION_PREFIX + entity.id() + SPACE;
    }

    /**
     * Extracts and resolves all {@code @<token>} entity references in {@code text} against
     * {@code snapshot} in encounter order, deduplicated by entity kind and identifier.
     *
     * @param text user prompt text
     * @param snapshot indexed model entity snapshot
     * @return immutable list of resolved entities in encounter order
     */
    public static List<AcpModelEntityIndex.ModelEntity> extractMentionedEntities(
            final String text, final AcpModelEntityIndex.ModelEntitySnapshot snapshot) {
        if (text == null
                || text.isEmpty()
                || snapshot == null
                || snapshot.entities().isEmpty()) {
            return List.of();
        }
        final List<AcpModelEntityIndex.ModelEntity> entities = snapshot.entities();
        final Map<String, AcpModelEntityIndex.ModelEntity> exactById = new LinkedHashMap<>(entities.size());
        final Map<String, AcpModelEntityIndex.ModelEntity> lowerById = new LinkedHashMap<>(entities.size());
        final Map<String, AcpModelEntityIndex.ModelEntity> lowerByName = new LinkedHashMap<>(entities.size());
        for (final AcpModelEntityIndex.ModelEntity entity : entities) {
            exactById.putIfAbsent(entity.id(), entity);
            lowerById.putIfAbsent(entity.id().toLowerCase(Locale.ROOT), entity);
            lowerByName.putIfAbsent(entity.name().toLowerCase(Locale.ROOT), entity);
        }

        final Map<String, AcpModelEntityIndex.ModelEntity> resolved = new LinkedHashMap<>();
        final int length = text.length();
        int index = 0;
        while (index < length) {
            if (text.charAt(index) == MENTION_PREFIX && isValidTriggerBoundary(text, index)) {
                int end = index + 1;
                while (end < length && !isMentionTerminator(text.charAt(end))) {
                    end++;
                }
                if (end > index + 1) {
                    final String token = text.substring(index + 1, end);
                    final AcpModelEntityIndex.ModelEntity match =
                            resolveToken(token, exactById, lowerById, lowerByName);
                    if (match != null) {
                        resolved.putIfAbsent(match.kind().name() + ":" + match.id(), match);
                    }
                }
                index = end;
            } else {
                index++;
            }
        }
        return List.copyOf(resolved.values());
    }

    /**
     * Formats the dynamic turn context block containing the active editor selection (when enabled)
     * and resolved {@code @} mentioned model entities, enforcing item caps and the caller's
     * remaining character budget.
     *
     * @param selection current editor selection context
     * @param includeSelection whether the user enabled attaching selection context for this turn
     * @param mentionedEntities resolved {@code @} mentioned entities from the prompt
     * @param snapshot optional model entity snapshot used to enrich selection IDs with display names
     * @param maxChars maximum characters permitted for the returned block
     * @return formatted context block starting with a blank line separator, or {@code ""} when
     *     nothing applies or {@code maxChars <= 0}
     */
    public static String formatTurnContextBlock(
            final AcpSelectionContext selection,
            final boolean includeSelection,
            final List<AcpModelEntityIndex.ModelEntity> mentionedEntities,
            final AcpModelEntityIndex.ModelEntitySnapshot snapshot,
            final int maxChars) {
        if (maxChars <= 0) {
            return "";
        }
        final boolean hasSelection = includeSelection && selection != null && selection.hasSelection();
        final boolean hasMentions = mentionedEntities != null && !mentionedEntities.isEmpty();
        if (!hasSelection && !hasMentions) {
            return "";
        }
        final StringBuilder block = new StringBuilder();
        if (hasSelection) {
            block.append("\n\nActive editor selection:\n");
            final List<String> selectedIds = selection.selectedObjectIds();
            if (!selectedIds.isEmpty()) {
                block.append("- Selected objects (").append(selectedIds.size()).append("): ");
                final int shown = Math.min(selectedIds.size(), MAX_SELECTION_OBJECTS);
                for (int i = 0; i < shown; i++) {
                    if (i > 0) block.append(", ");
                    block.append(describeId(selectedIds.get(i), snapshot));
                }
                if (selectedIds.size() > shown) {
                    block.append(" ... (+").append(selectedIds.size() - shown).append(" more)");
                }
                block.append('\n');
            }
            if (selection.activeArtMeshId().isPresent()) {
                block.append("- Active ArtMesh: ")
                        .append(describeId(selection.activeArtMeshId().get(), snapshot))
                        .append('\n');
            }
            if (selection.activeDeformerId().isPresent()) {
                block.append("- Active Deformer: ")
                        .append(describeId(selection.activeDeformerId().get(), snapshot))
                        .append('\n');
            }
            if (selection.activeParameterId().isPresent()) {
                block.append("- Active Parameter: ")
                        .append(describeId(selection.activeParameterId().get(), snapshot))
                        .append('\n');
            }
        }
        if (hasMentions) {
            block.append("\n\nReferenced model entities (@mentions):\n");
            final int shown = Math.min(mentionedEntities.size(), MAX_MENTIONED_ENTITIES);
            for (int i = 0; i < shown; i++) {
                final AcpModelEntityIndex.ModelEntity entity = mentionedEntities.get(i);
                block.append("- @")
                        .append(entity.id())
                        .append(" | name=")
                        .append(entity.name())
                        .append(" | kind=")
                        .append(entity.kind().defaultLabel());
                if (!entity.parentSummary().isEmpty()) {
                    block.append(" | parent=").append(entity.parentSummary());
                }
                block.append('\n');
            }
            if (mentionedEntities.size() > shown) {
                block.append("- ... (+")
                        .append(mentionedEntities.size() - shown)
                        .append(" more)\n");
            }
        }
        final String result = block.toString().stripTrailing();
        return truncateToBudget(result, maxChars);
    }

    private static String describeId(final String id, final AcpModelEntityIndex.ModelEntitySnapshot snapshot) {
        if (snapshot == null) {
            return id;
        }
        return snapshot.findById(id)
                .map(entity -> entity.name().equals(entity.id())
                        ? entity.id() + " [" + entity.kind().defaultLabel() + "]"
                        : entity.id() + " (" + entity.name() + ", "
                                + entity.kind().defaultLabel() + ")")
                .orElse(id);
    }

    private static AcpModelEntityIndex.ModelEntity resolveToken(
            final String token,
            final Map<String, AcpModelEntityIndex.ModelEntity> exactById,
            final Map<String, AcpModelEntityIndex.ModelEntity> lowerById,
            final Map<String, AcpModelEntityIndex.ModelEntity> lowerByName) {
        final AcpModelEntityIndex.ModelEntity exact = exactById.get(token);
        if (exact != null) return exact;
        final String lower = token.toLowerCase(Locale.ROOT);
        final AcpModelEntityIndex.ModelEntity byId = lowerById.get(lower);
        if (byId != null) return byId;
        return lowerByName.get(lower);
    }

    private static boolean isValidTriggerBoundary(final String text, final int atIndex) {
        if (atIndex <= 0) {
            return true;
        }
        final char before = text.charAt(atIndex - 1);
        return Character.isWhitespace(before) || isSeparator(before);
    }

    private static boolean isSeparator(final char ch) {
        return SEPARATORS.indexOf(ch) >= 0;
    }

    private static boolean isMentionTerminator(final char ch) {
        return Character.isWhitespace(ch)
                || isSeparator(ch)
                || ch == ')'
                || ch == ']'
                || ch == '}'
                || ch == '>'
                || ch == '。'
                || ch == '！'
                || ch == '？'
                || ch == '!'
                || ch == '?';
    }

    private static String truncateToBudget(final String text, final int maxChars) {
        if (text.length() <= maxChars) {
            return text;
        }
        if (maxChars <= TRUNCATION_ELLIPSIS.length()) {
            return "";
        }
        int end = maxChars - TRUNCATION_ELLIPSIS.length();
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + TRUNCATION_ELLIPSIS;
    }
}
