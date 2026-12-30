package dev.turboism.plugin.acp.ui;

import static dev.turboism.plugin.acp.ui.AcpChatWindow.*;
import static dev.turboism.plugin.acp.ui.AcpChatWindowConstants.*;

import dev.turboism.plugin.acp.session.TurnCheckpointState;
import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpToolImageLabel;
import dev.turboism.plugin.acp.support.CustomModelOptionMerger;
import java.awt.Color;
import java.awt.Font;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import javax.swing.SwingUtilities;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

final class AcpTranscriptRenderer {

    final AcpChatWindow window;

    AcpTranscriptRenderer(final AcpChatWindow window) {
        this.window = Objects.requireNonNull(window, "window");
    }

    void clearTranscript() {
        if (!window.acceptingEvents.get()) return;
        window.sessionPresenter.restoreFollowUps();
        if (window.recalledPrompt != null) {
            if (window.prompt.getText().contentEquals(window.recalledPrompt.content))
                window.prompt.setText(window.promptDraft);
            window.composerInput.resetPromptHistory();
        }
        cancelAutoScroll();
        window.runningToolCount = 0;
        window.activitySpinnerStep = 0;
        window.readingHistory = false;
        window.transcriptEntries.clear();
        window.attachmentStartsTurn = false;
        window.messageRail.resetHover();
        window.tools.clear();
        window.transcriptChars = 0;
        window.transcript.setText("");
        window.transcriptScroll.repaint();
        window.planTracker.clear();
        window.turnMeter.reset();
        window.composerOptionsPresenter.refreshTodoPill();
        window.composerOptionsPresenter.refreshTpsPill();
        window.sessionPresenter.updateExportButtonEnabled();
    }

    void appendUser(final String text) {
        window.readingHistory = false;
        window.attachmentStartsTurn = text == null || text.isEmpty();
        appendEntry(Sender.USER, null, null, null, text, false);
        scheduleScrollToBottom(true, true);
    }

    void appendAgent(final String text) {
        if (!window.acceptingEvents.get() || text == null || text.isEmpty()) return;
        window.turnMeter.recordOutputChars(text.length());
        window.sessionPresenter.refreshTaskStatus();
        appendEntry(Sender.AGENT, null, null, null, text, true);
        if (window.transcriptEntries.isEmpty()) return;
        window.interactions.loadMarkdownImages(window.transcriptEntries.get(window.transcriptEntries.size() - 1));
    }

    void appendThinking(final String text) {
        if (text != null && !text.isEmpty()) {
            window.turnMeter.recordOutputChars(text.length());
            window.sessionPresenter.refreshTaskStatus();
        }
        appendEntry(Sender.THINKING, null, null, null, text, true);
    }

    void appendTool(final String toolCallId, final String title, final String kind, final String status) {
        if (!window.acceptingEvents.get()) return;
        final String id = Objects.requireNonNullElse(toolCallId, "");
        final boolean stickToBottom = isNearBottom();
        final TranscriptEntry started = window.tools.get(id);
        if (started != null) {
            // Every call owns exactly one transcript row, so a later announcement refreshes it.
            window.transcriptChars -= started.weight();
            started.title =
                    preferToolTitle(started.title, AcpActivityGroupRenderer.boundedToolMetadata(title), started.id);
            started.kind = preferToolKind(started.kind, AcpActivityGroupRenderer.boundedToolMetadata(kind));
            if (status != null && !status.isBlank()) window.activityRenderer.updateToolStatus(started, status);
            if (AcpActivityGroupRenderer.isToolRunningStatus(started.toolStatus))
                window.activityRenderer.advanceActivitySpinnerPhase();
            window.transcriptChars += started.weight();
            refreshToolEntry(started, stickToBottom);
            window.sessionPresenter.refreshTaskStatus();
            return;
        }
        final TranscriptEntry entry = new TranscriptEntry(
                Sender.TOOL,
                id,
                AcpActivityGroupRenderer.boundedToolMetadata(title),
                AcpActivityGroupRenderer.boundedToolMetadata(kind),
                new StringBuilder());
        window.activityRenderer.updateToolStatus(entry, status);
        if (AcpActivityGroupRenderer.isToolRunningStatus(entry.toolStatus))
            window.activityRenderer.advanceActivitySpinnerPhase();
        window.transcriptEntries.add(entry);
        window.transcriptChars += entry.weight();
        if (!id.isBlank()) window.tools.put(id, entry);
        refreshToolEntry(entry, stickToBottom);
        window.sessionPresenter.refreshTaskStatus();
    }

    void updateTool(final String toolCallId, final String status, final String content) {
        if (!window.acceptingEvents.get()) return;
        final String exactToolCallId = Objects.requireNonNullElse(toolCallId, "");
        TranscriptEntry entry = window.tools.get(exactToolCallId);
        boolean created = false;
        if (entry == null) {
            appendTool(exactToolCallId, exactToolCallId, UNKNOWN_TOOL_KIND, status);
            entry = window.transcriptEntries.get(window.transcriptEntries.size() - 1);
            created = true;
        }
        final boolean stickToBottom = isNearBottom();
        window.transcriptChars -= entry.weight();
        if (!created && status != null && !status.isBlank()) window.activityRenderer.updateToolStatus(entry, status);
        // ACP tool updates are partial: status-only updates must retain the existing output.
        if (content != null && !content.isEmpty()) {
            entry.content.setLength(0);
            entry.content.append(AcpActivityGroupRenderer.boundedDetailPreview(content));
        }
        if (!created && AcpActivityGroupRenderer.isToolRunningStatus(entry.toolStatus))
            window.activityRenderer.advanceActivitySpinnerPhase();
        window.transcriptChars += entry.weight();
        refreshToolEntry(entry, stickToBottom);
        window.sessionPresenter.refreshTaskStatus();
    }

    void updateToolInput(final String toolCallId, final String input) {
        if (!window.acceptingEvents.get()) return;
        final TranscriptEntry entry = window.tools.get(toolCallId);
        if (entry == null) return;
        final boolean stickToBottom = isNearBottom();
        window.transcriptChars -= entry.weight();
        entry.input = AcpActivityGroupRenderer.boundedDetailPreview(input);
        if (AcpActivityGroupRenderer.isToolRunningStatus(entry.toolStatus))
            window.activityRenderer.advanceActivitySpinnerPhase();
        window.transcriptChars += entry.weight();
        if (!entry.input.isEmpty()) {
            window.turnMeter.recordOutputChars(input.length());
            window.sessionPresenter.refreshTaskStatus();
            if (window.planTracker.observeToolInput(entry.title, input)) {
                window.composerOptionsPresenter.refreshTodoPill();
            }
        }
        refreshToolEntry(entry, stickToBottom);
    }

    void refreshToolEntry(final TranscriptEntry entry, final boolean stickToBottom) {
        if (window.replayingHistory) return;
        final int entryIndex = window.transcriptEntries.lastIndexOf(entry);
        if (trimTranscript() || entryIndex < 0) {
            renderTranscript();
        } else {
            updateActivityGroupAt(entryIndex);
        }
        scheduleScrollToBottom(stickToBottom);
    }

    /** Keeps the row label of an announced call while replacing an identifier-only placeholder. */
    static String preferToolTitle(final String current, final String incoming, final String id) {
        if (incoming.isBlank()) return current;
        if (current.isBlank() || current.equals(id)) return incoming;
        return current;
    }

    /** Keeps the first ACP kind because the summary counts commands by it and never revises counts. */
    static String preferToolKind(final String current, final String incoming) {
        if (current.isBlank() || current.equals(UNKNOWN_TOOL_KIND)) return incoming;
        return current;
    }

    void showTurnCheckpoint(final TurnCheckpointState checkpoint) {
        if (!window.acceptingEvents.get() || checkpoint == null) return;
        for (int index = window.transcriptEntries.size() - 1; index >= 0; index--) {
            final TranscriptEntry entry = window.transcriptEntries.get(index);
            if (entry.sender == Sender.USER) break;
            if (entry.sender == Sender.AGENT && !entry.attachment) {
                entry.checkpoint = checkpoint;
                replaceRenderedEntry(entry, entry.renderedLength);
                return;
            }
        }
        final TranscriptEntry entry = new TranscriptEntry(Sender.SYSTEM, "", "", "", new StringBuilder());
        entry.checkpoint = checkpoint;
        window.transcriptEntries.add(entry);
        window.transcriptChars += entry.weight();
        final StyledDocument document = window.transcript.getStyledDocument();
        try {
            renderEntry(document, entry, document.getLength());
        } catch (javax.swing.text.BadLocationException failure) {
            renderTranscript();
        }
    }

    void updateTurnCheckpoints(final List<TurnCheckpointState> checkpoints) {
        if (!window.acceptingEvents.get() || checkpoints == null || checkpoints.isEmpty()) return;
        final Map<String, TurnCheckpointState> byId = new LinkedHashMap<>();
        for (TurnCheckpointState state : checkpoints) {
            if (state != null && !state.id().isEmpty()) {
                byId.put(state.id(), state);
            }
        }
        if (byId.isEmpty()) return;
        final javax.swing.JScrollBar vBar = window.transcriptScroll.getVerticalScrollBar();
        final int scrollValue = vBar != null ? vBar.getValue() : 0;
        for (TranscriptEntry entry : window.transcriptEntries) {
            if (entry.checkpoint == null || entry.checkpoint.id().isEmpty()) continue;
            final TurnCheckpointState updated = byId.get(entry.checkpoint.id());
            if (updated != null && !updated.equals(entry.checkpoint)) {
                entry.checkpoint = updated;
                replaceRenderedEntry(entry, entry.renderedLength);
            }
        }
        if (vBar != null) {
            vBar.setValue(Math.min(scrollValue, vBar.getMaximum()));
        }
    }

    void showCheckpointFeedback(final String localizationKey, final boolean error) {
        if (!window.acceptingEvents.get() || localizationKey == null || localizationKey.isBlank()) return;
        final String message = window.localization.text(localizationKey);
        window.agentStatus.setText(message);
        window.agentStatus.setToolTipText(message);
        if (error) {
            appendSystem(message);
        }
    }

    void appendSystem(final String text) {
        appendEntry(Sender.SYSTEM, null, null, null, text, false);
    }

    void appendError(final String text) {
        appendEntry(Sender.ERROR, null, null, null, text, false);
    }

    void appendEntry(
            final Sender sender,
            final String id,
            final String title,
            final String kind,
            final String text,
            final boolean coalesce) {
        if (!window.acceptingEvents.get() || text == null || text.isEmpty()) return;
        final boolean stickToBottom = isNearBottom();
        final TranscriptEntry previous = window.transcriptEntries.isEmpty()
                ? null
                : window.transcriptEntries.get(window.transcriptEntries.size() - 1);
        if (coalesce && previous != null && previous.sender == sender && !previous.attachment) {
            previous.content.append(text);
            window.transcriptChars += text.length();
            if (trimTranscript()) {
                renderTranscript();
            } else if (isActivity(sender)) {
                updateActivityGroupAt(window.transcriptEntries.size() - 1);
            } else {
                appendRenderedText(previous);
            }
            scheduleScrollToBottom(stickToBottom);
            return;
        }
        final TranscriptEntry entry = new TranscriptEntry(
                sender,
                Objects.requireNonNullElse(id, ""),
                Objects.requireNonNullElse(title, ""),
                Objects.requireNonNullElse(kind, ""),
                new StringBuilder(text),
                sender == Sender.USER || sender == Sender.AGENT ? currentMessageTimestamp(sender) : "");
        window.transcriptEntries.add(entry);
        window.transcriptChars += entry.weight();
        window.sessionPresenter.updateExportButtonEnabled();
        if (trimTranscript()) {
            renderTranscript();
        } else if (isActivity(sender)) {
            updateActivityGroupAt(window.transcriptEntries.size() - 1);
        } else {
            appendRenderedEntry(entry);
        }
        scheduleScrollToBottom(stickToBottom);
    }

    static boolean isActivity(final Sender sender) {
        return sender == Sender.THINKING || sender == Sender.TOOL;
    }

    boolean isNearBottom() {
        final javax.swing.JScrollBar bar = window.transcriptScroll.getVerticalScrollBar();
        if (bar == null) return true;
        if (window.readingHistory || bar.getValueIsAdjusting()) return false;
        return bar.getMaximum() - (bar.getValue() + bar.getVisibleAmount()) <= STICKY_SCROLL_THRESHOLD_PX;
    }

    void cancelAutoScroll() {
        window.scrollGeneration++;
        window.scrollToBottomScheduled = false;
        window.scrollTrack.stop();
    }

    void scheduleScrollToBottom(final boolean shouldScroll) {
        scheduleScrollToBottom(shouldScroll, false);
    }

    void scheduleScrollToBottom(final boolean shouldScroll, final boolean smooth) {
        if (!shouldScroll || window.scrollToBottomScheduled) return;
        window.scrollToBottomScheduled = true;
        final long generation = window.scrollGeneration;
        SwingUtilities.invokeLater(() -> {
            if (generation != window.scrollGeneration) return;
            window.scrollToBottomScheduled = false;
            if (!window.acceptingEvents.get()) return;
            final javax.swing.JScrollBar bar = window.transcriptScroll.getVerticalScrollBar();
            if (bar == null || bar.getValueIsAdjusting()) return;
            final int target = Math.max(0, bar.getMaximum() - bar.getVisibleAmount());
            if (!smooth
                    || AcpMotion.isReduceMotion()
                    || !window.transcriptScroll.isShowing()
                    || Math.abs(target - bar.getValue()) <= SMOOTH_SCROLL_MIN_DELTA_PX) {
                window.scrollTrack.stop();
                bar.setValue(bar.getMaximum());
                return;
            }
            window.scrollTrack.snapTo(bar.getValue());
            window.scrollTrack.animateTo(
                    target,
                    AcpMotion.SCROLL_TO_BOTTOM_MS,
                    AcpMotion.EMPHASIZED,
                    () -> {
                        if (!window.acceptingEvents.get() || bar.getValueIsAdjusting()) {
                            window.scrollTrack.stop();
                            return;
                        }
                        bar.setValue((int) Math.round(window.scrollTrack.value()));
                    },
                    () -> {
                        if (window.acceptingEvents.get() && !bar.getValueIsAdjusting()) {
                            bar.setValue(bar.getMaximum());
                        }
                    });
        });
    }

    boolean trimTranscript() {
        boolean changed = false;
        while ((window.transcriptChars > MAX_TRANSCRIPT_CHARS
                        || window.transcriptEntries.size() > MAX_TRANSCRIPT_ENTRIES)
                && window.transcriptEntries.size() > 1) {
            final int removalIndex = transcriptRemovalIndex();
            final boolean wasGroupStart =
                    removalIndex == 0 || !isActivity(window.transcriptEntries.get(removalIndex - 1).sender);
            final TranscriptEntry removed = window.transcriptEntries.remove(removalIndex);
            if (wasGroupStart
                    && isActivity(removed.sender)
                    && removalIndex < window.transcriptEntries.size()
                    && isActivity(window.transcriptEntries.get(removalIndex).sender)) {
                window.transcriptEntries.get(removalIndex).expanded = removed.expanded;
            }
            window.transcriptChars -= removed.weight();
            removeToolEntry(removed);
            changed = true;
        }
        if (window.transcriptChars > MAX_TRANSCRIPT_CHARS && !window.transcriptEntries.isEmpty()) {
            final TranscriptEntry first = window.transcriptEntries.get(0);
            final int excess = window.transcriptChars - MAX_TRANSCRIPT_CHARS;
            final int removed = safePrefixLength(first.content, excess);
            first.content.delete(0, removed);
            first.imageScanOffset = Math.max(0, first.imageScanOffset - removed);
            window.transcriptChars -= removed;
            changed |= removed > 0;
        }
        return changed;
    }

    void removeToolEntry(final TranscriptEntry entry) {
        if (entry.sender == Sender.TOOL && AcpActivityGroupRenderer.isToolRunningStatus(entry.toolStatus)) {
            window.runningToolCount = Math.max(0, window.runningToolCount - 1);
            if (window.runningToolCount == 0) window.activitySpinnerStep = 0;
        }
        if (entry.id.isBlank()) return;
        window.tools.remove(entry.id, entry);
    }

    int transcriptRemovalIndex() {
        int oldestOutput = -1;
        for (int index = 0; index < window.transcriptEntries.size() - 1; index++) {
            final var entry = window.transcriptEntries.get(index);
            if (isActivity(entry.sender) && !entry.expanded) return index;
            if (!entry.startsUserTurn && oldestOutput < 0) oldestOutput = index;
        }
        return Math.max(0, oldestOutput);
    }

    static int safePrefixLength(final CharSequence text, final int requested) {
        if (requested <= 0 || text.length() == 0) return 0;
        if (requested >= text.length()) return text.length();
        final Matcher graphemes = GRAPHEME.matcher(text);
        while (graphemes.find()) {
            if (graphemes.end() >= requested) return graphemes.end();
        }
        return text.length();
    }

    void appendRenderedEntry(final TranscriptEntry entry) {
        if (entry.sender == Sender.USER) window.transcriptScroll.repaint();
        final StyledDocument document = window.transcript.getStyledDocument();
        try {
            renderEntry(document, entry, document.getLength());
        } catch (javax.swing.text.BadLocationException failure) {
            renderTranscript();
        }
    }

    void appendRenderedText(final TranscriptEntry entry) {
        // Only the trailing line of the current message is re-rendered, so a stream chunk
        // costs its own length instead of the whole message.
        if (appendIncrementalEntry(entry)) {
            return;
        }
        replaceRenderedEntry(entry, entry.renderedLength);
    }

    boolean appendIncrementalEntry(final TranscriptEntry entry) {
        final AcpMessageRenderer.StreamRender stream = entry.stream;
        if (stream == null || entry.renderedStart < 0 || entry.image != null) {
            return false;
        }
        final StyledDocument document = window.transcript.getStyledDocument();
        try {
            if (entry.renderedStart + entry.renderedLength > document.getLength()) {
                return false;
            }
            final int tailStart = stream.tailDocumentStart();
            final int previousLength = entry.renderedLength;
            final int contentEndBefore = entry.renderedStart + previousLength - entry.renderedFooterLength;
            if (contentEndBefore < tailStart || contentEndBefore > document.getLength()) {
                return false;
            }
            if (entry.renderedFooterLength > 0) {
                document.remove(contentEndBefore, entry.renderedFooterLength);
                entry.renderedFooterLength = 0;
            }
            if (!AcpMessageRenderer.append(
                    document,
                    stream,
                    entry.content,
                    contentAttributes(entry.sender),
                    entry.sender == Sender.AGENT,
                    entry.inlineImages)) {
                return false;
            }
            final int tailEnd = stream.tailDocumentStart() + stream.tailLength();
            applyEntryParagraphs(entry, document, tailStart, tailEnd - tailStart, tailEnd - entry.renderedStart);
            final int footerLen = insertEntryTimestamp(document, entry, tailEnd);
            entry.renderedFooterLength = footerLen;
            entry.renderedLength = (tailEnd - entry.renderedStart) + footerLen;
            document.setParagraphAttributes(document.getLength(), 0, new SimpleAttributeSet(), true);
            shiftRenderedEntriesAfter(entry, entry.renderedLength - previousLength);
            return true;
        } catch (javax.swing.text.BadLocationException failure) {
            return false;
        }
    }

    void replaceRenderedEntry(final TranscriptEntry entry, final int previousRenderedLength) {
        final StyledDocument document = window.transcript.getStyledDocument();
        try {
            if (entry.renderedStart < 0
                    || entry.renderedLength != previousRenderedLength
                    || entry.renderedStart + entry.renderedLength > document.getLength()) {
                renderTranscript();
                return;
            }
            final int previousLength = entry.renderedLength;
            document.remove(entry.renderedStart, previousLength);
            renderEntry(document, entry, entry.renderedStart);
            shiftRenderedEntriesAfter(entry, entry.renderedLength - previousLength);
        } catch (javax.swing.text.BadLocationException failure) {
            renderTranscript();
        }
    }

    void shiftRenderedEntriesAfter(final TranscriptEntry changed, final int delta) {
        final int idx = window.transcriptEntries.indexOf(changed);
        if (idx >= 0) shiftRenderedEntriesFromIndex(idx + 1, delta);
    }

    void shiftRenderedEntriesFromIndex(final int startIndex, final int delta) {
        if (delta == 0) return;
        for (int index = Math.max(0, startIndex); index < window.transcriptEntries.size(); index++) {
            final TranscriptEntry entry = window.transcriptEntries.get(index);
            if (entry.renderedStart >= 0) {
                entry.renderedStart += delta;
                if (entry.stream != null) entry.stream.shift(delta);
            }
        }
    }

    /**
     * Updates one unified activity group (consecutive thinking and tool entries) in-place inside
     * the document, skipping document edits completely when a collapsed group's summary is
     * unchanged.
     */
    void updateActivityGroupAt(final int memberIndex) {
        if (memberIndex < 0 || memberIndex >= window.transcriptEntries.size()) return;
        int groupStart = memberIndex;
        while (groupStart > 0 && isActivity(window.transcriptEntries.get(groupStart - 1).sender)) {
            groupStart--;
        }
        int groupEnd = memberIndex + 1;
        while (groupEnd < window.transcriptEntries.size()
                && isActivity(window.transcriptEntries.get(groupEnd).sender)) {
            groupEnd++;
        }
        final List<TranscriptEntry> group = window.transcriptEntries.subList(groupStart, groupEnd);
        final TranscriptEntry first = group.get(0);
        final StyledDocument document = window.transcript.getStyledDocument();
        final javax.swing.text.DefaultCaret defaultCaret =
                window.transcript.getCaret() instanceof javax.swing.text.DefaultCaret dc ? dc : null;
        final int previousCaretPolicy = defaultCaret == null ? -1 : defaultCaret.getUpdatePolicy();
        if (defaultCaret != null) {
            defaultCaret.setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
        }
        try {
            if (first.renderedStart < 0) {
                if (groupEnd == window.transcriptEntries.size()) {
                    window.activityRenderer.renderActivityGroup(document, group, document.getLength());
                    return;
                }
                renderTranscript();
                return;
            }
            if (!first.expanded) {
                final String nextSummary = window.activityRenderer.activitySummaryText(group);
                final boolean nextFailed = AcpActivityGroupRenderer.activityHasFailure(group);
                if (!first.cachedExpanded
                        && nextSummary.equals(first.cachedSummary)
                        && nextFailed == first.cachedFailed) {
                    if (!AcpMotion.isReduceMotion() && AcpActivityGroupRenderer.activityHasRunning(group)) {
                        window.activityRenderer.repaintActivityRange(first.renderedStart, first.renderedLength);
                    }
                    return;
                }
            }
            if (first.renderedStart + first.renderedLength > document.getLength()) {
                renderTranscript();
                return;
            }
            final int oldLength = first.renderedLength;
            document.remove(first.renderedStart, oldLength);
            window.activityRenderer.renderActivityGroup(document, group, first.renderedStart);
            shiftRenderedEntriesFromIndex(groupEnd, first.renderedLength - oldLength);
        } catch (javax.swing.text.BadLocationException failure) {
            renderTranscript();
        } finally {
            if (defaultCaret != null) {
                defaultCaret.setUpdatePolicy(previousCaretPolicy);
            }
        }
    }

    void renderTranscript() {
        window.sessionPresenter.updateExportButtonEnabled();
        window.transcriptScroll.repaint();
        final StyledDocument document = window.transcript.getStyledDocument();
        try {
            document.remove(0, document.getLength());
            for (TranscriptEntry entry : window.transcriptEntries) {
                entry.renderedStart = -1;
                entry.renderedLength = 0;
                entry.renderedFooterLength = 0;
                entry.stream = null;
                entry.cachedSummary = "";
                entry.cachedFailed = false;
                entry.cachedExpanded = false;
            }
            for (int index = 0; index < window.transcriptEntries.size(); ) {
                final TranscriptEntry entry = window.transcriptEntries.get(index++);
                if (isActivity(entry.sender)) {
                    final List<TranscriptEntry> group = new ArrayList<>();
                    group.add(entry);
                    while (index < window.transcriptEntries.size()) {
                        final TranscriptEntry next = window.transcriptEntries.get(index);
                        if (isActivity(next.sender)) group.add(next);
                        else break;
                        index++;
                    }
                    window.activityRenderer.renderActivityGroup(document, group, document.getLength());
                } else {
                    renderEntry(document, entry, document.getLength());
                }
            }
        } catch (javax.swing.text.BadLocationException failure) {
            window.transcript.setText("");
        }
    }

    void renderEntry(final StyledDocument document, final TranscriptEntry entry, final int start)
            throws javax.swing.text.BadLocationException {
        final int before = document.getLength();
        if (entry.image != null) {
            final SimpleAttributeSet imageStyle = new SimpleAttributeSet();
            StyleConstants.setIcon(imageStyle, entry.image);
            imageStyle.addAttribute(IMAGE_SOURCE, new ImageSource(entry.attachmentData, entry.image));
            document.insertString(start, " ", imageStyle);
            document.insertString(start + 1, "\n", contentAttributes(entry.sender));
        }
        AcpMessageRenderer.StreamRender stream = null;
        final boolean standaloneCheckpoint =
                entry.sender == Sender.SYSTEM && entry.checkpoint != null && entry.content.isEmpty();
        if (!suppressAttachmentCaption(entry) && !standaloneCheckpoint) {
            stream = AcpMessageRenderer.insert(
                    document,
                    document.getLength() == before ? start : start + 2,
                    renderedEntry(entry),
                    contentAttributes(entry.sender),
                    entry.sender == Sender.AGENT,
                    entry.inlineImages);
        }
        final int contentLength = document.getLength() - before;
        entry.renderedStart = start;
        entry.stream = entry.image == null ? stream : null;
        applyEntryParagraphs(entry, document, start, contentLength, contentLength);
        final int footerLen = insertEntryTimestamp(document, entry, start + contentLength);
        final int checkpointLen = insertEntryCheckpoint(document, entry, start + contentLength + footerLen);
        entry.renderedFooterLength = footerLen + checkpointLen;
        entry.renderedLength = contentLength + entry.renderedFooterLength;
        document.setParagraphAttributes(document.getLength(), 0, new SimpleAttributeSet(), true);
    }

    static boolean suppressAttachmentCaption(final TranscriptEntry entry) {
        return entry.attachment
                && (entry.image != null || entry.loadingImage)
                && AcpToolImageLabel.isToolImageLabel(entry.content.toString());
    }

    int insertEntryTimestamp(final StyledDocument document, final TranscriptEntry entry, final int offset)
            throws javax.swing.text.BadLocationException {
        if ((entry.sender != Sender.USER && entry.sender != Sender.AGENT)
                || entry.attachment
                || entry.timestampText.isEmpty()) {
            return 0;
        }
        final String line = entry.timestampText + "\n";
        final SimpleAttributeSet charStyle = new SimpleAttributeSet();
        final Font baseFont = window.transcript.getFont();
        StyleConstants.setFontFamily(charStyle, baseFont.getFamily());
        StyleConstants.setFontSize(
                charStyle, Math.round(Math.max(TIMESTAMP_MIN_FONT_SIZE, baseFont.getSize2D() - TIMESTAMP_FONT_DELTA)));
        StyleConstants.setForeground(charStyle, AcpWindowThemeSupport.secondaryForeground());
        StyleConstants.setBold(charStyle, false);
        StyleConstants.setItalic(charStyle, false);
        document.insertString(offset, line, charStyle);

        final SimpleAttributeSet paraStyle = new SimpleAttributeSet();
        paraStyle.addAttribute(AcpTranscriptEditorKit.USER_BACKGROUND, Boolean.FALSE);
        paraStyle.addAttribute(AcpTranscriptEditorKit.USER_CARD_FIRST, Boolean.FALSE);
        paraStyle.addAttribute(AcpTranscriptEditorKit.USER_CARD_LAST, Boolean.FALSE);
        if (entry.sender == Sender.USER) {
            StyleConstants.setAlignment(paraStyle, StyleConstants.ALIGN_RIGHT);
            StyleConstants.setLeftIndent(paraStyle, 12F);
            StyleConstants.setRightIndent(paraStyle, 4F);
            StyleConstants.setSpaceAbove(paraStyle, 0F);
            StyleConstants.setSpaceBelow(paraStyle, 6F);
        } else {
            StyleConstants.setAlignment(paraStyle, StyleConstants.ALIGN_LEFT);
            StyleConstants.setLeftIndent(paraStyle, 4F);
            StyleConstants.setRightIndent(paraStyle, 12F);
            StyleConstants.setSpaceAbove(paraStyle, 2F);
            StyleConstants.setSpaceBelow(paraStyle, entry.checkpoint == null ? 8F : 2F);
        }
        document.setParagraphAttributes(offset, line.length(), paraStyle, true);
        return line.length();
    }

    int insertEntryCheckpoint(final StyledDocument document, final TranscriptEntry entry, final int offset)
            throws javax.swing.text.BadLocationException {
        final TurnCheckpointState checkpoint = entry.checkpoint;
        if (checkpoint == null) {
            return 0;
        }
        final int before = document.getLength();
        final Font baseFont = window.transcript.getFont();
        final int metaFontSize =
                Math.round(Math.max(TIMESTAMP_MIN_FONT_SIZE, baseFont.getSize2D() - TIMESTAMP_FONT_DELTA));
        final SimpleAttributeSet metaStyle = new SimpleAttributeSet();
        StyleConstants.setFontFamily(metaStyle, baseFont.getFamily());
        StyleConstants.setFontSize(metaStyle, metaFontSize);
        StyleConstants.setForeground(metaStyle, AcpWindowThemeSupport.secondaryForeground());
        StyleConstants.setBold(metaStyle, false);
        StyleConstants.setItalic(metaStyle, false);

        final String summaryText = checkpoint.labelsSummary().isEmpty()
                ? window.localization.format("checkpoint.summary.steps-only", checkpoint.stepCount())
                : window.localization.format(
                        "checkpoint.summary.steps-with-labels", checkpoint.stepCount(), checkpoint.labelsSummary());
        final String statusTag = checkpointStatusTag(checkpoint);
        final String prefix = statusTag.isEmpty() ? summaryText : summaryText + AGENT_SEPARATOR + statusTag;
        document.insertString(offset, prefix, metaStyle);

        final String actionLabel = checkpointActionLabel(checkpoint);
        if (!actionLabel.isEmpty()) {
            document.insertString(document.getLength(), AGENT_SEPARATOR, metaStyle);
            final SimpleAttributeSet actionStyle = new SimpleAttributeSet(metaStyle);
            final boolean clickable = checkpoint.actionable() && !window.prompting;
            if (clickable) {
                StyleConstants.setForeground(actionStyle, AcpChatTheme.highlight());
                StyleConstants.setBold(actionStyle, true);
                StyleConstants.setUnderline(actionStyle, true);
                actionStyle.addAttribute(CHECKPOINT_ACTION, checkpoint.id());
            }
            document.insertString(document.getLength(), actionLabel, actionStyle);
        }
        document.insertString(document.getLength(), "\n", metaStyle);

        final int inserted = document.getLength() - before;
        final SimpleAttributeSet paraStyle = new SimpleAttributeSet();
        paraStyle.addAttribute(AcpTranscriptEditorKit.USER_BACKGROUND, Boolean.FALSE);
        paraStyle.addAttribute(AcpTranscriptEditorKit.USER_CARD_FIRST, Boolean.FALSE);
        paraStyle.addAttribute(AcpTranscriptEditorKit.USER_CARD_LAST, Boolean.FALSE);
        StyleConstants.setAlignment(paraStyle, StyleConstants.ALIGN_LEFT);
        StyleConstants.setLeftIndent(paraStyle, 4F);
        StyleConstants.setRightIndent(paraStyle, 12F);
        StyleConstants.setSpaceAbove(paraStyle, 1F);
        StyleConstants.setSpaceBelow(paraStyle, 8F);
        document.setParagraphAttributes(offset, inserted, paraStyle, true);
        return inserted;
    }

    String checkpointStatusTag(final TurnCheckpointState checkpoint) {
        return switch (checkpoint.status()) {
            case READY, HISTORICAL -> "";
            case ROLLED_BACK -> window.localization.text("checkpoint.status.undone-tag");
            case SUBSEQUENT_EDITS ->
                window.localization.format("checkpoint.status.subsequent-edits", checkpoint.subsequentSteps());
            case INVALIDATED ->
                switch (checkpoint.invalidationReason()) {
                    case DOCUMENT_CHANGED -> window.localization.text("checkpoint.invalid.document-changed");
                    case UNAVAILABLE -> window.localization.text("checkpoint.invalid.unavailable");
                    case HISTORY_CHANGED, DIVERGED, CURSOR_BEFORE_TURN, NONE ->
                        window.localization.text("checkpoint.invalid.stale");
                };
        };
    }

    String checkpointActionLabel(final TurnCheckpointState checkpoint) {
        return switch (checkpoint.status()) {
            case READY -> window.localization.text("checkpoint.action.undo");
            case ROLLED_BACK -> window.localization.text("checkpoint.action.redo");
            case SUBSEQUENT_EDITS -> window.localization.text("checkpoint.action.undo-with-confirm");
            case INVALIDATED, HISTORICAL -> "";
        };
    }

    void stampLatestAgentTimestamp(final long elapsedMillis) {
        for (int index = window.transcriptEntries.size() - 1; index >= 0; index--) {
            final TranscriptEntry entry = window.transcriptEntries.get(index);
            if (entry.sender == Sender.USER) return;
            if (entry.sender == Sender.AGENT && !entry.attachment) {
                final String base = currentMessageTimestamp(Sender.AGENT);
                final String refreshed = elapsedMillis >= 0L
                        ? base + AGENT_SEPARATOR + AcpTurnMeter.formatDurationMillis(elapsedMillis)
                        : base;
                if (!refreshed.equals(entry.timestampText)) {
                    entry.timestampText = refreshed;
                    replaceRenderedEntry(entry, entry.renderedLength);
                }
                return;
            }
        }
    }

    String currentMessageTimestamp(Sender sender) {
        final String time = formatMessageTimestamp(Instant.now(), ZoneId.systemDefault(), window.localization.locale());
        if (sender != Sender.AGENT) return time;
        final String agent = window.replyAgent == null ? "" : window.replyAgent.strip();
        final String model = activeModelDisplayName();
        if (!agent.isEmpty() && !model.isEmpty()) {
            return agent + AGENT_SEPARATOR + model + AGENT_SEPARATOR + time;
        }
        if (!agent.isEmpty()) return agent + AGENT_SEPARATOR + time;
        if (!model.isEmpty()) return model + AGENT_SEPARATOR + time;
        return time;
    }

    private String activeModelDisplayName() {
        for (var option : window.currentConfigOptions) {
            if (!CustomModelOptionMerger.isModelOption(option)) continue;
            final String currentValue = option.currentValue();
            for (var choice : option.choices()) {
                if (currentValue.equals(choice.value()) && !choice.name().isBlank()) {
                    return choice.name().strip();
                }
            }
            return CustomModelOptionMerger.displayModelId(currentValue).strip();
        }
        return "";
    }

    static String formatMessageTimestamp(final Instant instant, final ZoneId zone, final java.util.Locale locale) {
        final java.util.Locale effective = locale == null ? java.util.Locale.getDefault() : locale;
        return DateTimeFormatter.ofPattern(MESSAGE_TIMESTAMP_PATTERN, effective)
                .withZone(zone)
                .format(instant);
    }

    /** Applies the entry-level paragraph attributes over a rendered content range. */
    void applyEntryParagraphs(
            final TranscriptEntry entry,
            final StyledDocument document,
            final int start,
            final int length,
            final int contentLength)
            throws javax.swing.text.BadLocationException {
        if (length <= 0 && contentLength <= 0) {
            return;
        }
        if (entry.sender == Sender.USER) {
            final SimpleAttributeSet userMiddle = new SimpleAttributeSet();
            userMiddle.addAttribute(AcpTranscriptEditorKit.USER_BACKGROUND, AcpChatTheme.messageSurface());
            userMiddle.addAttribute(AcpTranscriptEditorKit.USER_CARD_FIRST, Boolean.FALSE);
            userMiddle.addAttribute(AcpTranscriptEditorKit.USER_CARD_LAST, Boolean.FALSE);
            StyleConstants.setAlignment(userMiddle, StyleConstants.ALIGN_RIGHT);
            StyleConstants.setLeftIndent(userMiddle, 12F);
            StyleConstants.setRightIndent(userMiddle, 12F);
            StyleConstants.setSpaceAbove(userMiddle, 2F);
            StyleConstants.setSpaceBelow(userMiddle, 2F);
            document.setParagraphAttributes(entry.renderedStart, contentLength, userMiddle, false);

            final javax.swing.text.Element firstPara = document.getParagraphElement(entry.renderedStart);
            final int lastPos = Math.max(entry.renderedStart, entry.renderedStart + contentLength - 1);
            final javax.swing.text.Element lastPara = document.getParagraphElement(lastPos);
            if (firstPara == lastPara) {
                final SimpleAttributeSet single = new SimpleAttributeSet();
                single.addAttribute(AcpTranscriptEditorKit.USER_CARD_FIRST, Boolean.TRUE);
                single.addAttribute(AcpTranscriptEditorKit.USER_CARD_LAST, Boolean.TRUE);
                StyleConstants.setSpaceAbove(single, 16F);
                StyleConstants.setSpaceBelow(single, 14F);
                document.setParagraphAttributes(entry.renderedStart, 1, single, false);
            } else {
                final SimpleAttributeSet firstAttrs = new SimpleAttributeSet();
                firstAttrs.addAttribute(AcpTranscriptEditorKit.USER_CARD_FIRST, Boolean.TRUE);
                firstAttrs.addAttribute(AcpTranscriptEditorKit.USER_CARD_LAST, Boolean.FALSE);
                StyleConstants.setSpaceAbove(firstAttrs, 16F);
                StyleConstants.setSpaceBelow(firstAttrs, 2F);
                document.setParagraphAttributes(entry.renderedStart, 1, firstAttrs, false);

                final SimpleAttributeSet lastAttrs = new SimpleAttributeSet();
                lastAttrs.addAttribute(AcpTranscriptEditorKit.USER_CARD_FIRST, Boolean.FALSE);
                lastAttrs.addAttribute(AcpTranscriptEditorKit.USER_CARD_LAST, Boolean.TRUE);
                StyleConstants.setSpaceAbove(lastAttrs, 2F);
                StyleConstants.setSpaceBelow(lastAttrs, 14F);
                document.setParagraphAttributes(lastPara.getStartOffset(), 1, lastAttrs, false);
            }
        } else {
            final SimpleAttributeSet message = new SimpleAttributeSet();
            message.addAttribute(AcpTranscriptEditorKit.USER_BACKGROUND, Boolean.FALSE);
            message.addAttribute(AcpTranscriptEditorKit.USER_CARD_FIRST, Boolean.FALSE);
            message.addAttribute(AcpTranscriptEditorKit.USER_CARD_LAST, Boolean.FALSE);
            StyleConstants.setAlignment(message, StyleConstants.ALIGN_LEFT);
            document.setParagraphAttributes(start, length, message, false);
            if (start == entry.renderedStart) {
                final SimpleAttributeSet paragraph = new SimpleAttributeSet();
                StyleConstants.setLeftIndent(paragraph, 4F);
                StyleConstants.setRightIndent(paragraph, 12F);
                StyleConstants.setSpaceAbove(paragraph, 10F);
                // Preserve zero spacing on compact multi-line blocks such as tables and fenced code.
                if (StyleConstants.getSpaceBelow(
                                document.getParagraphElement(start).getAttributes())
                        > 0F) {
                    StyleConstants.setSpaceBelow(paragraph, 4F);
                }
                document.setParagraphAttributes(start, 1, paragraph, false);
            }
        }
    }

    SimpleAttributeSet contentAttributes(final Sender sender) {
        final SimpleAttributeSet content = new SimpleAttributeSet();
        StyleConstants.setForeground(
                content,
                sender == Sender.AGENT || sender == Sender.USER
                        ? window.transcript.getForeground()
                        : senderColor(sender));
        final Font font = window.transcript.getFont();
        StyleConstants.setFontFamily(content, font.getFamily());
        StyleConstants.setFontSize(content, font.getSize());
        StyleConstants.setBold(content, false);
        StyleConstants.setItalic(content, false);
        if (sender == Sender.THINKING) StyleConstants.setItalic(content, true);
        return content;
    }

    String renderedEntry(final TranscriptEntry entry) {
        if (entry.sender != Sender.TOOL) return entry.content.toString();
        final String identity =
                entry.title.isBlank() ? AcpActivityGroupRenderer.boundedToolMetadata(entry.id) : entry.title;
        if (identity.isBlank()) return entry.content.toString();
        final String kind = entry.kind.isBlank() ? "" : " (" + entry.kind + ")";
        return identity + kind + ": " + entry.content;
    }

    Color senderColor(final Sender sender) {
        return switch (sender) {
            case USER -> AcpChatTheme.accent();
            case ERROR -> AcpChatTheme.error();
            default -> AcpChatTheme.muted();
        };
    }

    static final class TranscriptEntry {
        final Sender sender;
        final String id;
        String title;
        String kind;
        final StringBuilder content;
        String input = "";
        String toolStatus = "";
        boolean expanded;
        boolean detailExpanded;
        final List<AcpActivityGroupRenderer.ToolPreview> previews = new ArrayList<>();
        boolean missingPreview;
        boolean attachment;
        boolean startsUserTurn;
        boolean loadingImage;
        AcpAttachment attachmentData;
        String timestampText;
        TurnCheckpointState checkpoint;
        javax.swing.ImageIcon image;
        final Map<String, javax.swing.ImageIcon> inlineImages = new LinkedHashMap<>();
        final Map<String, AcpAttachment> inlineAttachments = new LinkedHashMap<>();
        final java.util.Set<String> requestedImages = new java.util.HashSet<>();
        int renderedStart = -1;
        int renderedLength;
        int renderedFooterLength;
        int detailHeaderOffset = -1;
        int imageScanOffset;
        String cachedSummary = "";
        boolean cachedFailed;
        boolean cachedExpanded;
        AcpMessageRenderer.StreamRender stream;

        TranscriptEntry(
                final Sender sender,
                final String id,
                final String title,
                final String kind,
                final StringBuilder content) {
            this(sender, id, title, kind, content, "");
        }

        TranscriptEntry(
                final Sender sender,
                final String id,
                final String title,
                final String kind,
                final StringBuilder content,
                final String timestampText) {
            this.sender = Objects.requireNonNull(sender, "sender");
            startsUserTurn = sender == Sender.USER;
            this.id = Objects.requireNonNull(id, "id");
            this.title = Objects.requireNonNull(title, "title");
            this.kind = Objects.requireNonNull(kind, "kind");
            this.content = Objects.requireNonNull(content, "content");
            this.timestampText = Objects.requireNonNullElse(timestampText, "");
        }

        int weight() {
            if (sender != Sender.TOOL)
                return content.length()
                        + 1
                        + (image == null ? 0 : image.getIconWidth() * image.getIconHeight())
                        + inlineImages.values().stream()
                                .mapToInt(icon -> icon.getIconWidth() * icon.getIconHeight())
                                .sum();
            final int identityLength = title.isBlank()
                    ? AcpActivityGroupRenderer.boundedToolMetadata(id).length()
                    : title.length();
            final int kindLength = kind.isBlank() ? 0 : kind.length() + 3;
            final int separatorLength = identityLength == 0 ? 0 : 2;
            return identityLength
                    + kindLength
                    + separatorLength
                    + content.length()
                    + input.length()
                    + toolStatus.length()
                    + 1;
        }
    }
}
