package dev.turboism.plugin.acp.ui;

import static dev.turboism.plugin.acp.ui.AcpChatWindow.*;
import static dev.turboism.plugin.acp.ui.AcpChatWindowConstants.*;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.support.AcpAttachment;
import dev.turboism.plugin.acp.support.AcpToolImageLabel;
import dev.turboism.plugin.acp.ui.AcpTranscriptRenderer.TranscriptEntry;
import dev.turboism.plugin.acp.ui.composer.AcpThemeControls;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import dev.turboism.plugin.acp.ui.transcript.AcpTranscriptImages;
import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Insets;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import javax.swing.AbstractAction;
import javax.swing.KeyStroke;
import javax.swing.SwingUtilities;
import javax.swing.text.StyleConstants;

final class AcpTranscriptInteractions {

    final AcpChatWindow window;

    AcpTranscriptInteractions(final AcpChatWindow window) {
        this.window = Objects.requireNonNull(window, "window");
    }

    void loadMarkdownImages(final TranscriptEntry entry) {
        final java.nio.file.Path baseDirectory = window.attachmentBaseDirectory;
        if (entry.attachment || baseDirectory == null || entry.requestedImages.size() >= MAX_INLINE_MARKDOWN_IMAGES) {
            return;
        }
        int scanStart = Math.min(entry.imageScanOffset, entry.content.length());
        while (scanStart > 0 && entry.content.charAt(scanStart - 1) != '\n') {
            scanStart--;
        }
        final Matcher images = MARKDOWN_IMAGE_LINE.matcher(entry.content);
        images.region(scanStart, entry.content.length());
        while (images.find() && entry.requestedImages.size() < MAX_INLINE_MARKDOWN_IMAGES) {
            final String reference = images.group(1);
            if (!entry.requestedImages.add(reference)) continue;
            final java.nio.file.Path path = parseLocalMarkdownImageCandidate(baseDirectory, reference);
            if (path == null) continue;
            new javax.swing.SwingWorker<LoadedInlineImage, Void>() {
                @Override
                protected LoadedInlineImage doInBackground() throws Exception {
                    final AcpAttachment attachment = AcpAttachment.fromPathWithin(baseDirectory, path);
                    return new LoadedInlineImage(attachment, attachment.preview());
                }

                @Override
                protected void done() {
                    if (!window.acceptingEvents.get() || !window.transcriptEntries.contains(entry)) return;
                    try {
                        final LoadedInlineImage loaded = get();
                        if (loaded == null || loaded.preview() == null) return;
                        final int before = entry.weight();
                        entry.inlineAttachments.put(reference, loaded.attachment());
                        entry.inlineImages.put(reference, loaded.preview());
                        window.transcriptChars += entry.weight() - before;
                        if (window.transcriptRenderer.trimTranscript()) {
                            window.transcriptRenderer.renderTranscript();
                        } else {
                            window.transcriptRenderer.replaceRenderedEntry(entry, entry.renderedLength);
                        }
                    } catch (Exception failure) {
                        // Preserve the original Markdown reference when the local file cannot be previewed.
                    }
                }
            }.execute();
        }
        int committedEnd = entry.content.length();
        while (committedEnd > scanStart && entry.content.charAt(committedEnd - 1) != '\n') {
            committedEnd--;
        }
        entry.imageScanOffset = committedEnd;
    }

    static java.nio.file.Path parseLocalMarkdownImageCandidate(
            final java.nio.file.Path baseDirectory, final String reference) {
        if (baseDirectory == null || reference == null || reference.isBlank()) return null;
        if (reference.startsWith("\\\\") || reference.startsWith("//") || isDriveRelativePath(reference)) {
            return null;
        }
        try {
            final java.nio.file.Path candidate;
            if (reference.regionMatches(true, 0, "file:", 0, 5)) {
                final java.net.URI uri = java.net.URI.create(reference);
                if (uri.isOpaque()
                        || uri.getScheme() == null
                        || !uri.getScheme().equalsIgnoreCase("file")
                        || uri.getRawAuthority() != null
                        || uri.getAuthority() != null
                        || uri.getRawQuery() != null
                        || uri.getQuery() != null
                        || uri.getRawFragment() != null
                        || uri.getFragment() != null) {
                    return null;
                }
                candidate = java.nio.file.Path.of(uri);
                final String resolvedText = candidate.toString();
                if (resolvedText.startsWith("\\\\") || resolvedText.startsWith("//")) {
                    return null;
                }
            } else {
                if (reference.contains("://")) return null;
                candidate = java.nio.file.Path.of(reference);
            }
            if (!candidate.isAbsolute()) {
                final java.nio.file.Path normalizedBase =
                        baseDirectory.toAbsolutePath().normalize();
                final java.nio.file.Path resolved =
                        normalizedBase.resolve(candidate).normalize();
                if (!resolved.startsWith(normalizedBase)) return null;
                return resolved;
            }
            return candidate.normalize();
        } catch (IllegalArgumentException | java.nio.file.FileSystemNotFoundException failure) {
            return null;
        }
    }

    private static boolean isDriveRelativePath(final String reference) {
        if (reference.length() < 2) return false;
        final char drive = reference.charAt(0);
        if (!((drive >= 'A' && drive <= 'Z') || (drive >= 'a' && drive <= 'z'))) return false;
        if (reference.charAt(1) != ':') return false;
        return reference.length() == 2 || (reference.charAt(2) != '\\' && reference.charAt(2) != '/');
    }

    void appendAttachment(final AcpAttachment attachment, final boolean user) {
        if (!window.acceptingEvents.get()) return;
        if (!user && AcpToolImageLabel.isToolImageLabel(attachment.name())) {
            final String key = AcpToolImageLabel.toolId(attachment.name());
            if (!window.tools.containsKey(key))
                window.transcriptRenderer.appendTool(
                        key, window.localization.text("sender.tool"), UNKNOWN_TOOL_KIND, "");
            final var owner = window.tools.get(key);
            if (owner != null) {
                owner.previews.add(new AcpActivityGroupRenderer.ToolPreview(attachment));
                window.activityRenderer.trimToolImages();
                window.transcriptRenderer.refreshToolEntry(owner, window.transcriptRenderer.isNearBottom());
            }
            return;
        }
        final boolean isImage = attachment.mimeType().startsWith("image/");
        final AcpTranscriptRenderer.TranscriptEntry entry = new AcpTranscriptRenderer.TranscriptEntry(
                user ? Sender.USER : Sender.AGENT, "", "", "", new StringBuilder(attachment.name()));
        entry.attachment = true;
        entry.startsUserTurn = user
                && (window.attachmentStartsTurn
                        || window.transcriptEntries.isEmpty()
                        || window.transcriptEntries.get(window.transcriptEntries.size() - 1).sender != Sender.USER);
        window.attachmentStartsTurn = false;
        entry.attachmentData = attachment;
        entry.loadingImage = isImage;
        window.transcriptEntries.add(entry);
        window.transcriptChars += entry.weight();
        window.transcriptRenderer.trimTranscript();
        window.transcriptRenderer.renderTranscript();
        if (!isImage) return;
        new javax.swing.SwingWorker<javax.swing.ImageIcon, Void>() {
            @Override
            protected javax.swing.ImageIcon doInBackground() throws Exception {
                return attachment.preview();
            }

            @Override
            protected void done() {
                entry.loadingImage = false;
                if (!window.acceptingEvents.get() || !window.transcriptEntries.contains(entry)) return;
                try {
                    final int previousWeight = entry.weight();
                    entry.image = get();
                    window.transcriptChars += entry.weight() - previousWeight;
                    window.transcriptRenderer.trimTranscript();
                } catch (Exception failure) {
                    entry.content.append(" · ").append(window.localization.text(PREVIEW_UNAVAILABLE));
                }
                window.transcriptRenderer.renderTranscript();
            }
        }.execute();
    }

    void configureDisclosures() {
        final MouseAdapter mouse = new MouseAdapter() {
            @Override
            public void mouseClicked(final MouseEvent event) {
                if (SwingUtilities.isLeftMouseButton(event)) {
                    final java.awt.Point point = event.getPoint();
                    final int offset = window.transcript.viewToModel2D(point);
                    final String checkpointId = checkpointActionAtPoint(point, offset);
                    if (checkpointId != null) {
                        window.onTurnCheckpointAction.accept(checkpointId);
                        return;
                    }
                    if (disclosureAtPoint(point, offset) != null) {
                        toggleDisclosure(offset, true);
                    }
                }
            }

            @Override
            public void mousePressed(final MouseEvent event) {
                maybeShowImageContextMenu(event);
            }

            @Override
            public void mouseReleased(final MouseEvent event) {
                maybeShowImageContextMenu(event);
            }

            @Override
            public void mouseMoved(final MouseEvent event) {
                final java.awt.Point point = event.getPoint();
                final int offset = window.transcript.viewToModel2D(point);
                final int cursorType;
                if (checkpointActionAtPoint(point, offset) != null || disclosureAtPoint(point, offset) != null) {
                    cursorType = Cursor.HAND_CURSOR;
                } else if (imageAtPoint(point) != null) {
                    cursorType = Cursor.DEFAULT_CURSOR;
                } else {
                    cursorType = Cursor.TEXT_CURSOR;
                }
                window.transcript.setCursor(Cursor.getPredefinedCursor(cursorType));
            }
        };
        window.transcript.addMouseListener(mouse);
        window.transcript.addMouseMotionListener(mouse);
        final String action = "turboism-acp.toggle-disclosure";
        window.transcript.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), action);
        window.transcript.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_SPACE, 0), action);
        window.transcript.getActionMap().put(action, new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                final int caret = window.transcript.getCaretPosition();
                final String checkpointId = checkpointActionAt(caret);
                if (checkpointId != null) {
                    window.onTurnCheckpointAction.accept(checkpointId);
                    return;
                }
                toggleDisclosure(caret, false);
            }
        });
    }

    void maybeShowImageContextMenu(final MouseEvent event) {
        if (!event.isPopupTrigger()) return;
        final ImageSource source = imageAtPoint(event.getPoint());
        if (source == null) return;
        event.consume();
        final AcpThemeControls.ThemedPopupMenu menu = buildImageContextMenu(source);
        AcpThemeControls.showPopupAt(window.transcript, menu, event.getX(), event.getY());
    }

    AcpThemeControls.ThemedPopupMenu buildImageContextMenu(final ImageSource source) {
        Objects.requireNonNull(source, "source");
        final AcpThemeControls.ThemedPopupMenu menu = new AcpThemeControls.ThemedPopupMenu();
        menu.setName("turboism-acp.image-context-menu");
        final var copyItem =
                menu.addChoice(window.localization.text("image.menu.copy"), false, null, () -> copyImage(source));
        copyItem.setName("turboism-acp.image-menu-copy");
        final var saveItem =
                menu.addChoice(window.localization.text("image.menu.save-as"), false, null, () -> saveImageAs(source));
        saveItem.setName("turboism-acp.image-menu-save-as");
        menu.finish();
        return menu;
    }

    ImageSource imageAtPoint(final java.awt.Point point) {
        if (point == null) return null;
        final int length = window.transcript.getDocument().getLength();
        if (length <= 0) return null;
        final int offset = window.transcript.viewToModel2D(point);
        final int[] candidates = offset > 0 ? new int[] {offset, offset - 1} : new int[] {offset};
        for (int candidate : candidates) {
            if (candidate < 0 || candidate >= length) continue;
            final ImageSource source = imageAtOffset(candidate);
            if (source == null) continue;
            if (isPointInsideIcon(candidate, source.icon(), point)) {
                return source;
            }
        }
        return null;
    }

    ImageSource imageAtOffset(final int offset) {
        if (offset < 0 || offset >= window.transcript.getDocument().getLength()) return null;
        final var attributes = window.transcript
                .getStyledDocument()
                .getCharacterElement(offset)
                .getAttributes();
        if (attributes.getAttribute(IMAGE_SOURCE) instanceof ImageSource source) {
            return source;
        }
        final javax.swing.Icon icon = StyleConstants.getIcon(attributes);
        if (icon instanceof javax.swing.ImageIcon imageIcon) {
            return new ImageSource(findInlineAttachment(imageIcon), imageIcon);
        }
        return null;
    }

    AcpAttachment findInlineAttachment(final javax.swing.ImageIcon icon) {
        for (AcpTranscriptRenderer.TranscriptEntry entry : window.transcriptEntries) {
            for (var entryImage : entry.inlineImages.entrySet()) {
                if (entryImage.getValue() == icon) {
                    return entry.inlineAttachments.get(entryImage.getKey());
                }
            }
        }
        return null;
    }

    boolean isPointInsideIcon(final int offset, final javax.swing.Icon icon, final java.awt.Point point) {
        if (icon == null) return false;
        try {
            final java.awt.geom.Rectangle2D rect = window.transcript.modelToView2D(offset);
            if (rect == null) return false;
            final double left = rect.getX();
            final double top = rect.getY();
            final double right = left + icon.getIconWidth();
            final double bottom = top + icon.getIconHeight();
            return point.x >= left && point.x <= right && point.y >= top && point.y <= bottom;
        } catch (javax.swing.text.BadLocationException failure) {
            return false;
        }
    }

    void copyImage(final ImageSource source) {
        new javax.swing.SwingWorker<java.awt.image.BufferedImage, Void>() {
            @Override
            protected java.awt.image.BufferedImage doInBackground() throws Exception {
                return AcpTranscriptImages.toBufferedImage(source.attachment(), source.icon());
            }

            @Override
            protected void done() {
                if (!window.acceptingEvents.get()) return;
                try {
                    AcpTranscriptImages.copyToSystemClipboard(get());
                } catch (Exception failure) {
                    final Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                    final String message =
                            window.localization.format("image.copy-failed", AcpClient.failureDetails(cause));
                    window.agentStatus.setText(message);
                    window.agentStatus.setToolTipText(message);
                }
            }
        }.execute();
    }

    void saveImageAs(final ImageSource source) {
        final javax.swing.JFileChooser chooser = new javax.swing.JFileChooser();
        final String suggested = AcpTranscriptImages.suggestedFileName(source.attachment());
        final String defaultExtension = AcpTranscriptImages.extensionForMime(
                source.attachment() == null ? null : source.attachment().mimeType());
        chooser.setSelectedFile(new java.io.File(suggested));
        chooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
                window.localization.format("image.filter-description", "*." + defaultExtension),
                defaultExtension,
                "png",
                "jpg",
                "jpeg",
                "gif",
                "bmp"));
        if (chooser.showSaveDialog(window.agentFrame) != javax.swing.JFileChooser.APPROVE_OPTION) return;
        final java.nio.file.Path target =
                AcpTranscriptImages.ensureExtension(chooser.getSelectedFile().toPath(), defaultExtension);
        new javax.swing.SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                AcpTranscriptImages.saveToFile(source.attachment(), source.icon(), target);
                return null;
            }

            @Override
            protected void done() {
                if (!window.acceptingEvents.get()) return;
                try {
                    get();
                } catch (Exception failure) {
                    final Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                    final String message =
                            window.localization.format("image.save-failed", AcpClient.failureDetails(cause));
                    window.agentStatus.setText(message);
                    window.agentStatus.setToolTipText(message);
                }
            }
        }.execute();
    }

    private static final double LINK_HIT_PAD_X = 6.0;
    private static final double LINK_HIT_PAD_Y = 2.0;

    String checkpointActionAtPoint(final java.awt.Point point, final int offset) {
        final String id = checkpointActionAt(offset);
        if (id == null) return null;
        return isPointWithinAttributedText(point, offset, CHECKPOINT_ACTION, id) ? id : null;
    }

    TranscriptEntry disclosureAtPoint(final java.awt.Point point, final int offset) {
        final TranscriptEntry entry = disclosureAt(offset);
        if (entry == null) return null;
        return isPointWithinAttributedText(point, offset, DISCLOSURE, entry) ? entry : null;
    }

    private boolean isPointWithinAttributedText(
            final java.awt.Point point, final int offset, final Object attributeKey, final Object expectedValue) {
        if (point == null) return false;
        final var doc = window.transcript.getStyledDocument();
        final int docLen = doc.getLength();
        if (offset < 0 || offset >= docLen) return false;
        try {
            final var paragraph = doc.getParagraphElement(offset);
            final int paraStart = paragraph.getStartOffset();
            final int paraEnd = Math.min(docLen, paragraph.getEndOffset());
            int runStart = offset;
            while (runStart > paraStart) {
                final var prev = doc.getCharacterElement(runStart - 1);
                if (!Objects.equals(prev.getAttributes().getAttribute(attributeKey), expectedValue)) break;
                runStart = Math.max(paraStart, prev.getStartOffset());
            }
            int runEnd = offset;
            while (runEnd < paraEnd) {
                final var next = doc.getCharacterElement(runEnd);
                if (!Objects.equals(next.getAttributes().getAttribute(attributeKey), expectedValue)) break;
                runEnd = Math.min(paraEnd, next.getEndOffset());
            }
            final String text = doc.getText(runStart, Math.max(0, runEnd - runStart));
            int visibleEnd = runEnd;
            while (visibleEnd > runStart) {
                final char ch = text.charAt(visibleEnd - runStart - 1);
                if (ch != '\n' && ch != '\r' && ch != ' ') break;
                visibleEnd--;
            }
            if (visibleEnd <= runStart) return false;
            final java.awt.geom.Rectangle2D startRect = window.transcript.modelToView2D(runStart);
            final java.awt.geom.Rectangle2D endRect = window.transcript.modelToView2D(visibleEnd);
            if (startRect == null || endRect == null) return false;
            if (Math.abs(startRect.getY() - endRect.getY())
                    <= Math.max(startRect.getHeight(), endRect.getHeight()) * 0.5) {
                final double left = Math.min(startRect.getX(), endRect.getX()) - LINK_HIT_PAD_X;
                final double right = Math.max(startRect.getX(), endRect.getX()) + LINK_HIT_PAD_X;
                final double top = Math.min(startRect.getY(), endRect.getY()) - LINK_HIT_PAD_Y;
                final double bottom = Math.max(startRect.getMaxY(), endRect.getMaxY()) + LINK_HIT_PAD_Y;
                return point.x >= left && point.x <= right && point.y >= top && point.y <= bottom;
            }
            final java.awt.geom.Rectangle2D charRect =
                    window.transcript.modelToView2D(Math.min(offset, visibleEnd - 1));
            if (charRect == null) return false;
            final double top = charRect.getY() - LINK_HIT_PAD_Y;
            final double bottom = charRect.getMaxY() + LINK_HIT_PAD_Y;
            if (point.y < top || point.y > bottom) return false;
            return offset < visibleEnd || point.x <= endRect.getX() + LINK_HIT_PAD_X;
        } catch (javax.swing.text.BadLocationException failure) {
            return false;
        }
    }

    String checkpointActionAt(final int offset) {
        if (window.prompting
                || offset < 0
                || offset >= window.transcript.getDocument().getLength()) return null;
        final Object value = window.transcript
                .getStyledDocument()
                .getCharacterElement(offset)
                .getAttributes()
                .getAttribute(CHECKPOINT_ACTION);
        return value instanceof String id && !id.isBlank() ? id : null;
    }

    TranscriptEntry disclosureAt(final int offset) {
        if (offset < 0 || offset >= window.transcript.getDocument().getLength()) return null;
        final Object value = window.transcript
                .getStyledDocument()
                .getCharacterElement(offset)
                .getAttributes()
                .getAttribute(DISCLOSURE);
        return value instanceof AcpTranscriptRenderer.TranscriptEntry entry ? entry : null;
    }

    void toggleDisclosure(final int offset, final boolean fromMouse) {
        final AcpTranscriptRenderer.TranscriptEntry target = disclosureAt(offset);
        if (target == null) return;
        final int index = window.transcriptEntries.indexOf(target);
        final javax.swing.JScrollBar vBar = window.transcriptScroll.getVerticalScrollBar();
        final int scrollValue = vBar != null ? vBar.getValue() : 0;
        if (index < 0) {
            target.expanded = !target.expanded;
            window.transcriptRenderer.renderTranscript();
            if (vBar != null) vBar.setValue(Math.min(scrollValue, vBar.getMaximum()));
            return;
        }
        int groupStart = index;
        while (groupStart > 0
                && AcpTranscriptRenderer.isActivity(window.transcriptEntries.get(groupStart - 1).sender)) {
            groupStart--;
        }
        final AcpTranscriptRenderer.TranscriptEntry groupFirst = window.transcriptEntries.get(groupStart);
        final int anchorOffset = groupFirst.renderedStart >= 0 ? groupFirst.renderedStart : offset;
        final boolean togglingGroupHeader =
                target == groupFirst && offset < anchorOffset + groupFirst.cachedSummary.length();
        final boolean expanding;
        if (togglingGroupHeader) {
            groupFirst.expanded = !groupFirst.expanded;
            expanding = groupFirst.expanded;
        } else {
            target.detailExpanded = !target.detailExpanded;
            expanding = target.detailExpanded;
        }
        window.transcriptRenderer.updateActivityGroupAt(index);
        if (expanding && window.transcript.isShowing()) {
            triggerDisclosureReveal(groupFirst, target, togglingGroupHeader);
        }
        if (!fromMouse) {
            final int caretTarget =
                    togglingGroupHeader || target.detailHeaderOffset < 0 ? anchorOffset : target.detailHeaderOffset;
            window.transcript.setCaretPosition(Math.min(
                    Math.max(0, caretTarget), window.transcript.getDocument().getLength()));
        }
        if (vBar != null) {
            vBar.setValue(Math.min(scrollValue, vBar.getMaximum()));
        }
    }

    void triggerDisclosureReveal(
            final TranscriptEntry groupFirst, final TranscriptEntry target, final boolean togglingGroupHeader) {
        final int docLen = window.transcript.getDocument().getLength();
        if (docLen <= 0 || groupFirst.renderedStart < 0) return;
        final int revealStart = togglingGroupHeader
                ? Math.min(docLen - 1, groupFirst.renderedStart + groupFirst.cachedSummary.length())
                : Math.min(docLen - 1, Math.max(0, target.detailHeaderOffset));
        final int revealEnd =
                Math.min(docLen - 1, Math.max(revealStart, groupFirst.renderedStart + groupFirst.renderedLength - 1));
        if (revealEnd <= revealStart) return;
        try {
            final java.awt.geom.Rectangle2D startRect = window.transcript.modelToView2D(revealStart);
            final java.awt.geom.Rectangle2D endRect = window.transcript.modelToView2D(revealEnd);
            if (startRect == null || endRect == null) return;
            final int topY = (int) Math.floor(startRect.getY());
            final int bottomY = (int) Math.ceil(endRect.getY() + endRect.getHeight());
            if (bottomY > topY) {
                window.transcript.triggerRevealFade(topY, bottomY - topY);
            }
        } catch (javax.swing.text.BadLocationException ignored) {
            // Skip visual reveal when offsets shift concurrently.
        }
    }

    record LoadedInlineImage(AcpAttachment attachment, javax.swing.ImageIcon preview) {}

    /** Keeps message navigation outside the text selection and the scroll bar hit area. */
    final class MessageRail extends MouseAdapter implements javax.swing.border.Border {
        private static final int SHORT_WIDTH = 15;
        private static final int CURRENT_WIDTH = 27;
        private static final int GAP = 10;
        private static final int WIDTH = CURRENT_WIDTH + GAP;
        private static final int HEIGHT = 3;
        private static final int PITCH = 9;
        private static final int INACTIVE_ALPHA = 165;
        private static final int MIN_PITCH = HEIGHT + 2;
        private static final int CENTER = 2;
        private static final int NO_ROW = -1;
        private static final int HOVER_MS = 140;
        private static final int HOVER_HEIGHT = HEIGHT + 2;
        private static final int HOVER_WIDTH = (SHORT_WIDTH + CURRENT_WIDTH) / CENTER;
        private static final int SCROLL_ANIMATION_MS = 240;
        private final AcpMotion.Track hover = new AcpMotion.Track(0.0);
        private final AcpMotion.Track scrollTrack = new AcpMotion.Track(0.0);
        private int highlightedRow = NO_ROW;

        void stopScrollAnimation() {
            scrollTrack.stop();
        }

        void install() {
            window.transcriptScroll.setViewportBorder(this);
            window.transcriptScroll.addMouseListener(this);
            window.transcriptScroll.addMouseMotionListener(this);
            window.transcriptScroll.getViewport().addChangeListener(event -> repaintRail());
        }

        private void repaintRail() {
            final var bounds = window.transcriptScroll.getViewport().getBounds();
            window.transcriptScroll.repaint(bounds.x + bounds.width, bounds.y, WIDTH, bounds.height);
        }

        void resetHover() {
            highlightedRow = NO_ROW;
            hover.snapTo(0.0);
            window.transcriptScroll.setCursor(null);
        }

        private void highlight(final int row) {
            final boolean inside = row != NO_ROW;
            final double target = inside ? 1.0 : 0.0;
            if (hover.target() == target && (!inside || highlightedRow == row)) return;
            window.transcriptScroll.setCursor(inside ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
            if (inside && highlightedRow != row) {
                highlightedRow = row;
                hover.snapTo(0.0);
            }
            if (AcpMotion.isReduceMotion()) {
                hover.snapTo(target);
                repaintRail();
            } else {
                hover.animateTo(target, HOVER_MS, AcpMotion.EMPHASIZED, this::repaintRail, this::repaintRail);
            }
        }

        @Override
        public void mouseEntered(final MouseEvent event) {
            mouseMoved(event);
        }

        @Override
        public void mouseMoved(final MouseEvent event) {
            final var bounds = window.transcriptScroll.getViewport().getBounds();
            highlight(rowAt(event, bounds, layout(bounds.height)));
        }

        @Override
        public void mouseExited(final MouseEvent event) {
            highlight(NO_ROW);
        }

        private int rowAt(final MouseEvent event, final java.awt.Rectangle bounds, final Layout rail) {
            final int left = bounds.x + bounds.width;
            if (rail == null || event.getX() < left || event.getX() >= left + CURRENT_WIDTH) return NO_ROW;
            final int relative = event.getY() - bounds.y - rail.top();
            if (relative < 0 || relative >= rail.count() * rail.pitch()) return NO_ROW;
            return relative / rail.pitch();
        }

        @Override
        public Insets getBorderInsets(final Component component) {
            return new Insets(0, 0, 0, WIDTH);
        }

        @Override
        public boolean isBorderOpaque() {
            return false;
        }

        private record Layout(List<Integer> starts, int current, int first, int count, int top, int pitch) {}

        private Layout layout(final int height) {
            final var viewport = window.transcriptScroll.getViewport();
            final var visible = viewport.getViewRect();
            final boolean atEnd = visible.y + visible.height >= window.transcript.getHeight();
            final int offset = atEnd
                    ? window.transcript.getDocument().getLength()
                    : window.transcript.viewToModel2D(
                            new java.awt.Point(visible.x, visible.y + window.transcript.getInsets().top));
            final List<Integer> starts = new ArrayList<>();
            int current = 0;
            for (final AcpTranscriptRenderer.TranscriptEntry entry : window.transcriptEntries) {
                if (entry.startsUserTurn && entry.renderedStart >= 0) {
                    if (entry.renderedStart <= offset) current = starts.size();
                    starts.add(entry.renderedStart);
                }
            }
            if (starts.isEmpty() || height < MIN_PITCH) return null;
            final int count = Math.min(starts.size(), height / MIN_PITCH);
            final int pitch = Math.min(PITCH, height / count);
            final int first = Math.max(0, Math.min(current - count / CENTER, starts.size() - count));
            return new Layout(starts, current, first, count, (height - count * pitch) / CENTER, pitch);
        }

        @Override
        public void paintBorder(
                final Component component,
                final java.awt.Graphics graphics,
                final int x,
                final int y,
                final int width,
                final int height) {
            final Layout rail = layout(height);
            if (rail == null) return;
            final int right = x + width - GAP;
            final Color accent = AcpChatTheme.highlight();
            final Color current =
                    accent.equals(AcpChatTheme.foreground()) ? AcpChatTheme.selectionBackground() : accent;
            final Color idle = new Color(current.getRed(), current.getGreen(), current.getBlue(), INACTIVE_ALPHA);
            for (int row = 0; row < rail.count(); row++) {
                final boolean active = rail.first() + row == rail.current();
                final double progress = row == highlightedRow ? hover.value() : 0.0;
                final int length =
                        active ? CURRENT_WIDTH : (int) Math.round(AcpMotion.lerp(SHORT_WIDTH, HOVER_WIDTH, progress));
                final int thickness = (int) Math.round(AcpMotion.lerp(HEIGHT, HOVER_HEIGHT, progress));
                final int top = y + rail.top() + row * rail.pitch() + (rail.pitch() - thickness) / CENTER;
                graphics.setColor(
                        active ? current : progress > 0 ? AcpMotion.blendColor(idle, current, progress) : idle);
                graphics.fillRoundRect(right - length, top, length, thickness, thickness, thickness);
            }
        }

        @Override
        public void mousePressed(final MouseEvent event) {
            if (!javax.swing.SwingUtilities.isLeftMouseButton(event)) return;
            final var bounds = window.transcriptScroll.getViewport().getBounds();
            final Layout rail = layout(bounds.height);
            final int row = rowAt(event, bounds, rail);
            if (row == NO_ROW) return;
            final int index = rail.first() + row;
            try {
                final var target = window.transcript.modelToView2D(rail.starts().get(index));
                if (target == null) return;
                window.transcriptRenderer.cancelAutoScroll();
                window.readingHistory = true;
                final var bar = window.transcriptScroll.getVerticalScrollBar();
                final int startY = bar.getValue();
                final int maxY = Math.max(0, bar.getMaximum() - bar.getVisibleAmount());
                final int targetY =
                        Math.max(0, Math.min(maxY, (int) target.getY() - window.transcript.getInsets().top));
                if (AcpMotion.isReduceMotion() || startY == targetY) {
                    scrollTrack.stop();
                    bar.setValue(targetY);
                    return;
                }
                scrollTrack.snapTo(startY);
                scrollTrack.animateTo(
                        targetY,
                        SCROLL_ANIMATION_MS,
                        AcpMotion.EASE_IN_OUT,
                        () -> bar.setValue((int) Math.round(scrollTrack.value())),
                        () -> bar.setValue(targetY));
            } catch (final javax.swing.text.BadLocationException ignored) {
                window.transcriptScroll.repaint();
            }
        }
    }
}
