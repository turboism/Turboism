package dev.turboism.plugin.acp.support;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Splits inline reasoning tags ({@code <think>}, {@code <thinking>}, {@code <thought>}) out of
 * streamed assistant text chunks so custom models that inline reasoning into regular message text
 * render in the collapsible Thinking block instead of the visible reply.
 */
public final class AcpThoughtStreamSplitter {

    private static final List<String> OPEN_TAGS = List.of("<think>", "<thinking>", "<thought>");
    private static final List<String> CLOSE_TAGS = List.of("</think>", "</thinking>", "</thought>");
    private static final String FENCE_MARKER = "```";

    private final StringBuilder pending = new StringBuilder();
    private boolean inThought;
    private String activeCloseTag = "";
    private boolean inCodeFence;
    private boolean atLineStart = true;
    private boolean trimLeadingNewlinesAfterThought;

    /**
     * Feeds one streamed text chunk and emits separated reply text and thought segments.
     *
     * @param chunk streamed text chunk
     * @param onText consumer for visible assistant reply text
     * @param onThought consumer for extracted reasoning text
     */
    public synchronized void accept(
            final String chunk, final Consumer<String> onText, final Consumer<String> onThought) {
        Objects.requireNonNull(onText, "onText");
        Objects.requireNonNull(onThought, "onThought");
        if (chunk == null || chunk.isEmpty()) return;
        pending.append(chunk);
        drain(onText, onThought, false);
    }

    /**
     * Flushes any buffered partial-tag prefix at turn or tool-call boundaries.
     *
     * @param onText consumer for visible assistant reply text
     * @param onThought consumer for extracted reasoning text
     */
    public synchronized void flush(final Consumer<String> onText, final Consumer<String> onThought) {
        Objects.requireNonNull(onText, "onText");
        Objects.requireNonNull(onThought, "onThought");
        drain(onText, onThought, true);
    }

    /** Resets all streaming state between turns or sessions. */
    public synchronized void reset() {
        pending.setLength(0);
        inThought = false;
        activeCloseTag = "";
        inCodeFence = false;
        atLineStart = true;
        trimLeadingNewlinesAfterThought = false;
    }

    private void drain(final Consumer<String> onText, final Consumer<String> onThought, final boolean forceFlush) {
        final StringBuilder textOut = new StringBuilder();
        final StringBuilder thoughtOut = new StringBuilder();
        while (pending.length() > 0) {
            final String buffer = pending.toString();
            final String lower = buffer.toLowerCase(Locale.ROOT);
            if (inThought) {
                final int closeIdx = lower.indexOf(activeCloseTag);
                if (closeIdx >= 0) {
                    if (closeIdx > 0) thoughtOut.append(buffer, 0, closeIdx);
                    pending.delete(0, closeIdx + activeCloseTag.length());
                    inThought = false;
                    activeCloseTag = "";
                    trimLeadingNewlinesAfterThought = true;
                    continue;
                }
                final int keep = forceFlush ? 0 : longestSuffixPrefix(lower, List.of(activeCloseTag));
                final int emitLen = buffer.length() - keep;
                if (emitLen > 0) {
                    thoughtOut.append(buffer, 0, emitLen);
                    pending.delete(0, emitLen);
                }
                break;
            }
            if (trimLeadingNewlinesAfterThought) {
                int skip = 0;
                while (skip < buffer.length() && (buffer.charAt(skip) == '\r' || buffer.charAt(skip) == '\n')) {
                    skip++;
                }
                if (skip > 0) {
                    pending.delete(0, skip);
                    if (pending.length() == 0) break;
                    continue;
                }
                trimLeadingNewlinesAfterThought = false;
            }
            final int matchIndex = findNextOpenTagOutsideFence(buffer, lower);
            if (matchIndex >= 0) {
                final int tagIndex = matchedOpenTagIndex(lower, matchIndex);
                if (matchIndex > 0) {
                    final String before = buffer.substring(0, matchIndex);
                    updateFenceState(before);
                    textOut.append(before);
                }
                pending.delete(0, matchIndex + OPEN_TAGS.get(tagIndex).length());
                inThought = true;
                activeCloseTag = CLOSE_TAGS.get(tagIndex);
                continue;
            }
            final int keep = forceFlush || inCodeFence ? 0 : longestSuffixPrefix(lower, OPEN_TAGS);
            final int emitLen = buffer.length() - keep;
            if (emitLen > 0) {
                final String emit = buffer.substring(0, emitLen);
                updateFenceState(emit);
                textOut.append(emit);
                pending.delete(0, emitLen);
            }
            break;
        }
        if (thoughtOut.length() > 0) onThought.accept(thoughtOut.toString());
        if (textOut.length() > 0) onText.accept(textOut.toString());
    }

    private int findNextOpenTagOutsideFence(final String buffer, final String lower) {
        boolean fence = inCodeFence;
        boolean lineStart = atLineStart;
        final int length = buffer.length();
        for (int index = 0; index < length; index++) {
            if (lineStart && buffer.startsWith(FENCE_MARKER, index)) {
                fence = !fence;
                lineStart = false;
                index += FENCE_MARKER.length() - 1;
                continue;
            }
            if (!fence && matchedOpenTagIndex(lower, index) >= 0) {
                return index;
            }
            final char ch = buffer.charAt(index);
            lineStart = ch == '\n' || ch == '\r';
        }
        return -1;
    }

    private void updateFenceState(final String emitted) {
        final int length = emitted.length();
        for (int index = 0; index < length; index++) {
            if (atLineStart && emitted.startsWith(FENCE_MARKER, index)) {
                inCodeFence = !inCodeFence;
                atLineStart = false;
                index += FENCE_MARKER.length() - 1;
                continue;
            }
            final char ch = emitted.charAt(index);
            atLineStart = ch == '\n' || ch == '\r';
        }
    }

    private static int matchedOpenTagIndex(final String lower, final int offset) {
        for (int i = 0; i < OPEN_TAGS.size(); i++) {
            if (lower.startsWith(OPEN_TAGS.get(i), offset)) return i;
        }
        return -1;
    }

    private static int longestSuffixPrefix(final String lower, final List<String> targets) {
        int longest = 0;
        for (String target : targets) {
            final int max = Math.min(lower.length(), target.length() - 1);
            for (int len = max; len > longest; len--) {
                if (lower.regionMatches(lower.length() - len, target, 0, len)) {
                    longest = len;
                    break;
                }
            }
        }
        return longest;
    }
}
