package dev.turboism.plugin.acp.ui;

import static dev.turboism.plugin.acp.ui.AcpChatWindow.*;
import static dev.turboism.plugin.acp.ui.AcpChatWindowConstants.*;

import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpJsonTextSupport;
import dev.turboism.plugin.acp.support.AcpToolLabels;
import dev.turboism.plugin.acp.ui.AcpTranscriptRenderer.TranscriptEntry;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.plugin.acp.ui.theme.AcpIcons;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import dev.turboism.plugin.acp.ui.transcript.AcpMessageRenderer;
import dev.turboism.plugin.acp.ui.transcript.AcpTranscriptEditorKit;
import java.awt.Color;
import java.awt.Font;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import javax.swing.text.SimpleAttributeSet;
import javax.swing.text.StyleConstants;
import javax.swing.text.StyledDocument;

final class AcpActivityGroupRenderer {
    private static final float TEXT_HEADER_INDENT = 18F;
    private static final float TEXT_DETAIL_INDENT = 30F;
    private static final float TEXT_HEADER_ABOVE = 3F;
    private static final float TEXT_DETAIL_GAP = 2F;
    private static final float TEXT_ROW_GAP = 4F;
    private static final int TERMINATOR_LENGTH = 1;

    final AcpChatWindow window;

    AcpActivityGroupRenderer(final AcpChatWindow window) {
        this.window = Objects.requireNonNull(window, "window");
    }

    String activitySummaryText(final List<TranscriptEntry> group) {
        final AcpTranscriptRenderer.TranscriptEntry first = group.get(0);
        long commands = 0L;
        long otherTools = 0L;
        long running = 0L;
        long failed = 0L;
        for (AcpTranscriptRenderer.TranscriptEntry entry : group) {
            if (entry.sender == Sender.TOOL) {
                if ("execute".equals(entry.kind)) commands++;
                else otherTools++;
                if (isToolRunningStatus(entry.toolStatus)) running++;
                if ("failed".equals(entry.toolStatus)) failed++;
            }
        }
        if (commands == 0L && otherTools == 0L) {
            return window.localization.text("sender.thinking") + "\n";
        }
        final String toolCounts = commands == 0L
                ? window.localization.format("transcript.tools-other-only", otherTools)
                : otherTools == 0L
                        ? window.localization.format("transcript.tools-commands-only", commands)
                        : window.localization.format("transcript.tools-summary", commands, otherTools);
        return toolCounts
                + (running > 0L ? "  ·  " + window.localization.format("transcript.tools-running", running) : "")
                + (failed > 0L ? "  ·  " + window.localization.format("transcript.tools-failed", failed) : "")
                + "\n";
    }

    static boolean activityHasFailure(final List<TranscriptEntry> group) {
        for (AcpTranscriptRenderer.TranscriptEntry entry : group) {
            if (entry.sender == Sender.TOOL && "failed".equals(entry.toolStatus)) return true;
        }
        return false;
    }

    static boolean activityHasRunning(final List<TranscriptEntry> group) {
        for (AcpTranscriptRenderer.TranscriptEntry entry : group) {
            if (entry.sender == Sender.TOOL && isToolRunningStatus(entry.toolStatus)) return true;
        }
        return false;
    }

    static boolean isToolRunningStatus(final String status) {
        return TOOL_STATUS_PENDING.equals(status) || TOOL_STATUS_IN_PROGRESS.equals(status);
    }

    /**
     * Returns whether an ACP tool kind represents a state-changing write operation. Write
     * operations earn the prominent card treatment in the transcript; read-only kinds stay
     * compact so frequent inspections do not flood the conversation with cards.
     */
    static boolean isWriteToolKind(final String kind) {
        if (kind == null) return false;
        return switch (kind.strip().toLowerCase(java.util.Locale.ROOT)) {
            case "edit", "write", "delete", "move" -> true;
            default -> false;
        };
    }

    /** Maps an ACP tool status string to the visual icon state for the transcript card. */
    static AcpIcons.ToolStatus toolStatusIcon(final String status) {
        if (TOOL_STATUS_FAILED.equals(status)) return AcpIcons.ToolStatus.FAILED;
        if (TOOL_STATUS_PENDING.equals(status)) return AcpIcons.ToolStatus.PENDING;
        if (TOOL_STATUS_IN_PROGRESS.equals(status)) return AcpIcons.ToolStatus.RUNNING;
        return AcpIcons.ToolStatus.COMPLETED;
    }

    /** Returns the accent color for a tool status: green, amber, red, or the theme accent. */
    static Color toolStatusColor(final String status) {
        if (TOOL_STATUS_FAILED.equals(status)) return AcpChatTheme.error();
        if (TOOL_STATUS_PENDING.equals(status)) return TOOL_WAIT_COLOR;
        if (TOOL_STATUS_IN_PROGRESS.equals(status)) return AcpChatTheme.highlight();
        return TOOL_DONE_COLOR;
    }

    /** Returns the localized status label shown on the tool card, or empty for unknown statuses. */
    String toolStatusLabel(final String status) {
        if (status == null || status.isBlank()) return "";
        return switch (status) {
            case TOOL_STATUS_COMPLETED -> window.localization.text("transcript.tool-status-completed");
            case TOOL_STATUS_FAILED -> window.localization.text("transcript.tool-status-failed");
            case TOOL_STATUS_PENDING -> window.localization.text("transcript.tool-status-pending");
            case TOOL_STATUS_IN_PROGRESS -> window.localization.text("transcript.tool-status-running");
            default -> status;
        };
    }

    /**
     * Builds a one-line explanation for a tool card. The card shows the first line of the tool
     * output; write calls without output fall back to a human-readable argument field so the card
     * still explains what is about to change. Read calls never echo raw arguments.
     */
    static String toolContentPreview(final TranscriptEntry entry) {
        final String output = firstLine(entry.content.toString());
        if (!output.isEmpty()) return truncatePreview(output);
        if (!isWriteToolKind(entry.kind)) return "";
        final String input = Objects.requireNonNullElse(entry.input, "");
        final Matcher summary = TOOL_SUMMARY_FIELD.matcher(input);
        if (summary.find()) {
            final String text = firstLine(AcpJsonTextSupport.unescapeJson(summary.group(1)));
            if (!text.isEmpty()) return truncatePreview(text);
        }
        return truncatePreview(firstLine(compactJsonArguments(input)));
    }

    static String truncatePreview(final String text) {
        if (text.length() <= TOOL_PREVIEW_MAX_CHARS) return text;
        return AcpTranscriptRenderer.safePrefixLength(text, TOOL_PREVIEW_MAX_CHARS) + "…";
    }

    static String firstLine(final String raw) {
        final String text = Objects.requireNonNullElse(raw, "").strip();
        if (text.isEmpty()) return "";
        final int newline = text.indexOf('\n');
        return (newline >= 0 ? text.substring(0, newline) : text).strip();
    }

    /** Collapses raw arguments into one readable line so a card never shows a JSON blob. */
    static String compactJsonArguments(final String raw) {
        final String text = Objects.requireNonNullElse(raw, "").strip();
        if (text.isEmpty()) return "";
        return text.replaceAll("\\s+", " ")
                .replaceAll("^\\{[\\s]*", "")
                .replaceAll("[\\s]*}$", "")
                .replace("\"", "")
                .replaceAll("\\s*,\\s*", " · ")
                .replaceAll("\\s*:\\s*", ": ")
                .strip();
    }

    /**
     * Builds paragraph attributes for one line of a tool card, mirroring the reference card:
     * uniform pale outline, state-colored glyph and right-aligned state label, all vertically
     * centered on the card. Lines of one card share the card id for the centering computation.
     */
    SimpleAttributeSet toolCardParagraph(
            final TranscriptEntry entry,
            final boolean firstLine,
            final boolean lastLine,
            final TranscriptEntry groupId,
            final boolean groupExpanded) {
        final SimpleAttributeSet paragraph = new SimpleAttributeSet();
        paragraph.addAttribute(AcpTranscriptEditorKit.USER_BACKGROUND, Boolean.FALSE);
        paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_CARD_BACKGROUND, AcpChatTheme.toolCardSurface());
        paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_CARD_BORDER, AcpChatTheme.toolCardBorder());
        paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_CARD_ID, entry);
        paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_GROUP_ID, groupId);
        if (groupExpanded) {
            // The rail marks an expanded group; a collapsed group shows only its summary.
            paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_GROUP_RAIL, AcpChatTheme.highlight());
        }
        if (firstLine) {
            paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_CARD_FIRST, Boolean.TRUE);
            paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_STATUS_ICON, toolStatusIcon(entry.toolStatus));
            paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_STATUS_COLOR, toolStatusColor(entry.toolStatus));
            final String statusLabel = toolStatusLabel(entry.toolStatus);
            if (!statusLabel.isEmpty()) {
                paragraph.addAttribute(
                        AcpTranscriptEditorKit.TOOL_STATUS_TEXT, statusLabel.toUpperCase(window.localization.locale()));
            }
        }
        if (lastLine) {
            paragraph.addAttribute(AcpTranscriptEditorKit.TOOL_CARD_LAST, Boolean.TRUE);
        }
        StyleConstants.setLeftIndent(paragraph, TOOL_CARD_TEXT_INDENT);
        StyleConstants.setRightIndent(paragraph, TOOL_CARD_STATUS_RIGHT_PAD);
        return paragraph;
    }

    void updateToolStatus(final TranscriptEntry entry, final String newStatus) {
        final String normalized = Objects.requireNonNullElse(newStatus, "");
        final boolean wasRunning = isToolRunningStatus(entry.toolStatus);
        entry.toolStatus = normalized;
        final boolean isRunning = isToolRunningStatus(entry.toolStatus);
        if (!wasRunning && isRunning) {
            window.runningToolCount++;
        } else if (wasRunning && !isRunning) {
            window.runningToolCount = Math.max(0, window.runningToolCount - 1);
            if (window.runningToolCount == 0) {
                window.activitySpinnerStep = 0;
            }
        }
    }

    void advanceActivitySpinnerPhase() {
        if (window.runningToolCount <= 0) {
            window.activitySpinnerStep = 0;
            return;
        }
        if (AcpMotion.isReduceMotion()) {
            return;
        }
        window.activitySpinnerStep = (window.activitySpinnerStep + 1) % ACTIVITY_SPINNER_STEPS;
    }

    void repaintActivityRange(final int startOffset, final int length) {
        if (!window.acceptingEvents.get() || !window.transcript.isShowing() || length <= 0) {
            return;
        }
        final int width = window.transcript.getWidth();
        final int height = window.transcript.getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        final int documentLength = window.transcript.getDocument().getLength();
        if (startOffset < 0 || startOffset >= documentLength) {
            return;
        }
        final int endOffset = Math.max(startOffset, Math.min(documentLength - 1, startOffset + length - 1));
        try {
            final java.awt.geom.Rectangle2D startBounds = window.transcript.modelToView2D(startOffset);
            final java.awt.geom.Rectangle2D endBounds =
                    endOffset == startOffset ? startBounds : window.transcript.modelToView2D(endOffset);
            if (startBounds == null || endBounds == null) {
                return;
            }
            final int top = Math.max(
                    0, (int) Math.floor(Math.min(startBounds.getY(), endBounds.getY())) - ACTIVITY_REPAINT_PAD_PX);
            final int bottom = Math.min(
                    height,
                    (int) Math.ceil(Math.max(startBounds.getMaxY(), endBounds.getMaxY())) + ACTIVITY_REPAINT_PAD_PX);
            if (bottom > top) {
                window.transcript.repaint(new java.awt.Rectangle(0, top, width, bottom - top));
            }
        } catch (javax.swing.text.BadLocationException ignored) {
            // Layout may be unavailable while hidden or mid-mutation; skip local repaint safely.
        }
    }

    double activitySpinnerPhase() {
        if (AcpMotion.isReduceMotion() || window.runningToolCount <= 0) return 0.0;
        return (double) window.activitySpinnerStep / ACTIVITY_SPINNER_STEPS;
    }

    static final class ToolPreview {
        final AcpAttachment attachment;
        javax.swing.ImageIcon icon;
        boolean loading;
        boolean failed;
        boolean visible;

        ToolPreview(AcpAttachment attachment) {
            this.attachment = attachment;
        }
    }

    void trimToolImages() {
        int bytes = 0;
        int count = 0;
        boolean redraw = false;
        for (int index = window.transcriptEntries.size() - 1; index >= 0; index--) {
            final var entry = window.transcriptEntries.get(index);
            for (int image = entry.previews.size() - 1; image >= 0; image--) {
                final var preview = entry.previews.get(image);
                bytes += preview.attachment.byteSize();
                if (++count > MAX_TOOL_IMAGES || bytes > MAX_TOOL_IMAGE_BYTES) {
                    entry.previews.remove(image);
                    entry.missingPreview = true;
                    redraw |= preview.visible;
                }
            }
        }
        if (redraw) window.transcriptRenderer.renderTranscript();
    }

    void loadToolPreview(TranscriptEntry entry, ToolPreview preview) {
        if (preview.loading || preview.failed || preview.icon != null) return;
        preview.loading = true;
        new javax.swing.SwingWorker<javax.swing.ImageIcon, Void>() {
            @Override
            protected javax.swing.ImageIcon doInBackground() throws Exception {
                return preview.attachment.preview();
            }

            @Override
            protected void done() {
                preview.loading = false;
                if (!window.acceptingEvents.get()
                        || !preview.visible
                        || !entry.previews.contains(preview)
                        || !window.transcriptEntries.contains(entry)) return;
                try {
                    preview.icon = get();
                    preview.failed = preview.icon == null;
                } catch (Exception failure) {
                    preview.failed = true;
                }
                window.transcriptRenderer.refreshToolEntry(entry, false);
            }
        }.execute();
    }

    void renderActivityGroup(final StyledDocument document, final List<TranscriptEntry> group, final int start)
            throws javax.swing.text.BadLocationException {
        final AcpTranscriptRenderer.TranscriptEntry first = group.get(0);
        boolean hasTools = false;
        for (int i = 0; i < group.size(); i++) {
            final AcpTranscriptRenderer.TranscriptEntry member = group.get(i);
            for (var preview : member.previews) {
                preview.visible = first.expanded && member.detailExpanded;
                if (!preview.visible) preview.icon = null;
            }
            if (member.sender == Sender.TOOL) hasTools = true;
            if (i > 0) {
                member.renderedStart = -1;
                member.renderedLength = 0;
                member.stream = null;
            }
        }
        final int beforeLength = document.getLength();
        final String summary = activitySummaryText(group);
        final boolean hasFailed = activityHasFailure(group);
        final boolean hasRunning = activityHasRunning(group);
        final Color summaryColor =
                hasFailed ? AcpWindowThemeSupport.statusColor(StatusTone.ERROR) : AcpChatTheme.highlight();
        final SimpleAttributeSet style = window.transcriptRenderer.contentAttributes(Sender.TOOL);
        StyleConstants.setForeground(style, summaryColor);
        final SimpleAttributeSet link = new SimpleAttributeSet(style);
        link.addAttribute(DISCLOSURE, first);
        document.insertString(start, summary, link);

        final SimpleAttributeSet paragraph = new SimpleAttributeSet();
        paragraph.addAttribute(AcpTranscriptEditorKit.USER_BACKGROUND, Boolean.FALSE);
        StyleConstants.setLeftIndent(paragraph, 6F);
        StyleConstants.setSpaceAbove(paragraph, 8F);
        StyleConstants.setSpaceBelow(paragraph, first.expanded ? 4F : 8F);
        final SimpleAttributeSet summaryParagraph = new SimpleAttributeSet(paragraph);
        if (hasRunning) {
            summaryParagraph.addAttribute(AcpTranscriptEditorKit.ACTIVITY_SPINNER_COLOR, summaryColor);
        }
        document.setParagraphAttributes(start, summary.length(), summaryParagraph, true);

        int cursor = start + summary.length();
        if (first.expanded) {
            final SimpleAttributeSet thinkingStyle = window.transcriptRenderer.contentAttributes(Sender.THINKING);
            StyleConstants.setForeground(thinkingStyle, AcpWindowThemeSupport.secondaryForeground());
            StyleConstants.setItalic(thinkingStyle, false);

            final SimpleAttributeSet code = new SimpleAttributeSet(style);
            StyleConstants.setFontFamily(code, Font.MONOSPACED);
            StyleConstants.setForeground(code, window.transcript.getForeground());

            for (AcpTranscriptRenderer.TranscriptEntry entry : group) {
                if (entry.sender == Sender.THINKING) {
                    if (entry.content.isEmpty()) continue;
                    if (!hasTools) {
                        final int detailStart = cursor;
                        final int lenBeforeItem = document.getLength();
                        AcpMessageRenderer.insert(document, cursor, entry.content.toString(), thinkingStyle, true);
                        final int insertedForItem = document.getLength() - lenBeforeItem;
                        if (insertedForItem > 0) {
                            final SimpleAttributeSet detail = new SimpleAttributeSet(paragraph);
                            StyleConstants.setLeftIndent(detail, 18F);
                            StyleConstants.setSpaceAbove(detail, 2F);
                            StyleConstants.setSpaceBelow(detail, 4F);
                            document.setParagraphAttributes(detailStart, insertedForItem, detail, true);
                            cursor += insertedForItem;
                        }
                        continue;
                    }
                    final int headerStart = cursor;
                    entry.detailHeaderOffset = headerStart;
                    final String thinkingHeader = window.localization.text("sender.thinking") + "\n";
                    final SimpleAttributeSet thinkingLink = new SimpleAttributeSet(style);
                    StyleConstants.setForeground(thinkingLink, AcpWindowThemeSupport.secondaryForeground());
                    thinkingLink.addAttribute(DISCLOSURE, entry);
                    document.insertString(cursor, thinkingHeader, thinkingLink);
                    final SimpleAttributeSet headerParagraph = new SimpleAttributeSet(paragraph);
                    StyleConstants.setLeftIndent(headerParagraph, 18F);
                    StyleConstants.setSpaceAbove(headerParagraph, 3F);
                    StyleConstants.setSpaceBelow(headerParagraph, entry.detailExpanded ? 2F : 4F);
                    document.setParagraphAttributes(headerStart, thinkingHeader.length(), headerParagraph, true);
                    cursor += thinkingHeader.length();
                    if (entry.detailExpanded) {
                        final int bodyStart = cursor;
                        final int lenBeforeBody = document.getLength();
                        AcpMessageRenderer.insert(document, cursor, entry.content.toString(), thinkingStyle, true);
                        final int insertedBody = document.getLength() - lenBeforeBody;
                        if (insertedBody > 0) {
                            final SimpleAttributeSet bodyParagraph = new SimpleAttributeSet(paragraph);
                            StyleConstants.setLeftIndent(bodyParagraph, 30F);
                            StyleConstants.setSpaceAbove(bodyParagraph, 2F);
                            StyleConstants.setSpaceBelow(bodyParagraph, 4F);
                            document.setParagraphAttributes(bodyStart, insertedBody, bodyParagraph, true);
                            cursor += insertedBody;
                        }
                    }
                } else {
                    final int headerStart = cursor;
                    entry.detailHeaderOffset = headerStart;
                    final String reportedTitle = entry.title.isBlank() ? boundedToolMetadata(entry.id) : entry.title;
                    final boolean cards = window.toolCards.isSelected();
                    final AcpToolLabels.Label toolLabel =
                            cards ? AcpToolLabels.resolve(window.localization, reportedTitle) : null;
                    final String title = toolLabel == null ? reportedTitle : toolLabel.name();
                    final boolean hasDetails = !entry.input.isBlank()
                            || !entry.content.isEmpty()
                            || !entry.previews.isEmpty()
                            || entry.missingPreview;
                    final String preview = cards && !entry.detailExpanded ? toolContentPreview(entry) : "";
                    final boolean hasSubtitle = !preview.isEmpty();

                    final SimpleAttributeSet titleStyle = new SimpleAttributeSet(style);
                    if (cards) {
                        StyleConstants.setForeground(titleStyle, AcpChatTheme.toolCardName());
                        if (toolLabel == null) StyleConstants.setFontFamily(titleStyle, Font.MONOSPACED);
                        StyleConstants.setFontSize(titleStyle, TOOL_NAME_FONT_SIZE);
                    } else {
                        StyleConstants.setForeground(
                                titleStyle,
                                TOOL_STATUS_FAILED.equals(entry.toolStatus)
                                        ? AcpWindowThemeSupport.statusColor(StatusTone.ERROR)
                                        : AcpWindowThemeSupport.secondaryForeground());
                    }
                    StyleConstants.setBold(titleStyle, entry.detailExpanded);
                    if (hasDetails) {
                        titleStyle.addAttribute(DISCLOSURE, entry);
                    }
                    final String heading =
                            cards || entry.toolStatus.isBlank() ? title : title + AGENT_SEPARATOR + entry.toolStatus;
                    document.insertString(cursor, heading, titleStyle);
                    cursor += heading.length();
                    document.insertString(cursor, "\n", titleStyle);
                    cursor += 1;
                    final int headerLength = cursor - headerStart;

                    // Card line 2 (optional): one-line content preview in muted text.
                    int subtitleLength = 0;
                    if (hasSubtitle) {
                        final int subtitleStart = cursor;
                        final SimpleAttributeSet subtitleStyle = new SimpleAttributeSet(style);
                        StyleConstants.setForeground(subtitleStyle, AcpChatTheme.toolCardDetail());
                        StyleConstants.setBold(subtitleStyle, false);
                        StyleConstants.setFontSize(subtitleStyle, TOOL_DETAIL_FONT_SIZE);
                        // The whole card is the click target: the explanation toggles too.
                        subtitleStyle.addAttribute(DISCLOSURE, entry);
                        final String subtitleLine = preview + "\n";
                        document.insertString(cursor, subtitleLine, subtitleStyle);
                        cursor += subtitleLine.length();
                        subtitleLength = cursor - subtitleStart;
                    }

                    int detailLength = 0;
                    if (entry.detailExpanded && hasDetails) {
                        final int detailStart = cursor;
                        final StringBuilder detailBody = new StringBuilder();
                        boolean unavailable = entry.missingPreview;
                        for (var previewImage : entry.previews) {
                            loadToolPreview(entry, previewImage);
                            unavailable |= previewImage.failed;
                            if (previewImage.icon == null) continue;
                            final var imageStyle = new SimpleAttributeSet();
                            StyleConstants.setIcon(imageStyle, previewImage.icon);
                            imageStyle.addAttribute(
                                    IMAGE_SOURCE, new ImageSource(previewImage.attachment, previewImage.icon));
                            document.insertString(cursor++, " ", imageStyle);
                            document.insertString(cursor++, "\n", code);
                        }
                        if (unavailable)
                            detailBody
                                    .append(window.localization.text(PREVIEW_UNAVAILABLE))
                                    .append('\n');
                        if (!entry.input.isBlank()) {
                            detailBody.append(entry.input).append('\n');
                        }
                        if (!entry.content.isEmpty()) {
                            detailBody.append(entry.content).append('\n');
                        }
                        if (detailBody.length() > 0) {
                            final String bodyText = detailBody.toString();
                            document.insertString(cursor, bodyText, code);
                            cursor += bodyText.length();
                        }
                        detailLength = cursor - detailStart;
                    }

                    if (!cards) {
                        final SimpleAttributeSet header = new SimpleAttributeSet(paragraph);
                        StyleConstants.setLeftIndent(header, TEXT_HEADER_INDENT);
                        StyleConstants.setSpaceAbove(header, TEXT_HEADER_ABOVE);
                        StyleConstants.setSpaceBelow(header, detailLength > 0 ? TEXT_DETAIL_GAP : TEXT_ROW_GAP);
                        document.setParagraphAttributes(headerStart, headerLength, header, true);
                        if (detailLength > 0) {
                            final SimpleAttributeSet detail = new SimpleAttributeSet(paragraph);
                            StyleConstants.setLeftIndent(detail, TEXT_DETAIL_INDENT);
                            StyleConstants.setSpaceAbove(detail, TEXT_DETAIL_GAP);
                            StyleConstants.setSpaceBelow(detail, TEXT_ROW_GAP);
                            document.setParagraphAttributes(headerStart + headerLength, detailLength, detail, true);
                        }
                        continue;
                    }
                    final boolean cardHasMultipleLines = hasSubtitle || detailLength > 0;
                    if (detailLength > 0) {
                        final SimpleAttributeSet detailParagraph =
                                toolCardParagraph(entry, false, false, first, first.expanded);
                        StyleConstants.setLeftIndent(detailParagraph, TOOL_CARD_DETAIL_INDENT);
                        document.setParagraphAttributes(
                                headerStart + headerLength + subtitleLength, detailLength, detailParagraph, true);
                        // Only the final paragraph owns the bottom border and status badge.
                        final SimpleAttributeSet footer = new SimpleAttributeSet();
                        footer.addAttribute(AcpTranscriptEditorKit.TOOL_CARD_LAST, Boolean.TRUE);
                        StyleConstants.setSpaceBelow(footer, TOOL_CARD_GAP);
                        document.setParagraphAttributes(cursor - TERMINATOR_LENGTH, TERMINATOR_LENGTH, footer, false);
                    }
                    if (hasSubtitle) {
                        final SimpleAttributeSet subtitleParagraph =
                                toolCardParagraph(entry, false, detailLength == 0, first, first.expanded);
                        StyleConstants.setSpaceAbove(subtitleParagraph, 0F);
                        StyleConstants.setSpaceBelow(subtitleParagraph, detailLength > 0 ? 0F : TOOL_CARD_GAP);
                        document.setParagraphAttributes(
                                headerStart + headerLength, subtitleLength, subtitleParagraph, true);
                    }
                    final SimpleAttributeSet headerParagraph =
                            toolCardParagraph(entry, true, !cardHasMultipleLines, first, first.expanded);
                    if (toolLabel != null) {
                        // A localized name replaces the tool id as the card title, so the id the agent
                        // reported stays readable on the right of the same line.
                        headerParagraph.addAttribute(AcpTranscriptEditorKit.TOOL_CARD_RAW_NAME, toolLabel.id());
                    }
                    StyleConstants.setSpaceAbove(headerParagraph, TOOL_CARD_GAP);
                    StyleConstants.setSpaceBelow(headerParagraph, cardHasMultipleLines ? 0F : TOOL_CARD_GAP);
                    document.setParagraphAttributes(headerStart, headerLength, headerParagraph, true);
                }
            }
        }
        first.renderedStart = start;
        first.renderedLength = document.getLength() - beforeLength;
        first.cachedSummary = summary;
        first.cachedFailed = hasFailed;
        first.cachedExpanded = first.expanded;
        document.setParagraphAttributes(document.getLength(), 0, new SimpleAttributeSet(), true);
    }

    static String boundedDetailPreview(final CharSequence raw) {
        if (raw == null) return "";
        if (raw.length() <= MAX_RENDERED_TOOL_DETAIL_CHARS) return raw.toString();
        final int limit = AcpTranscriptRenderer.safePrefixLength(raw, MAX_RENDERED_TOOL_DETAIL_CHARS);
        return raw.subSequence(0, limit) + "\n…";
    }

    static String boundedToolMetadata(final String value) {
        final String text = Objects.requireNonNullElse(value, "");
        if (text.length() <= MAX_TOOL_METADATA_CHARS) return text;
        final Matcher graphemes = GRAPHEME.matcher(text);
        int end = 0;
        while (graphemes.find() && graphemes.end() <= MAX_TOOL_METADATA_CHARS) {
            end = graphemes.end();
        }
        return text.substring(0, end);
    }
}
