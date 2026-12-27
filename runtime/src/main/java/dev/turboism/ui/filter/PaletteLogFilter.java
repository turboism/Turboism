package dev.turboism.ui.filter;

import dev.turboism.sdk.ui.filter.PaletteFilterRegistry;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.ui.host.LogPaletteHostStructure;
import dev.turboism.ui.toolbar.PaletteToolbarHostOperations;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Container;
import java.awt.FlowLayout;
import java.awt.LayoutManager;
import java.beans.PropertyChangeListener;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JPanel;
import javax.swing.JTable;
import javax.swing.JTextPane;
import javax.swing.JTree;
import javax.swing.JViewport;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.tree.TreeModel;

/** Log-palette toolbar, filtered document install, and level filtering. */
/** Package-visible for the filter regression tests (coalesced EDT scheduling seam). */
final class PaletteFilterState {
    final PaletteFilterHostOperations.PaletteKind kind;
    volatile Object controller;
    volatile Object scenePalette;
    volatile JComponent root;
    volatile JTable table;
    volatile JTextPane sourceTextPane;
    volatile javax.swing.text.Document sourceDoc;
    volatile javax.swing.text.Document filteredDoc;
    volatile JViewport viewport;
    volatile Container scrollShell;
    volatile JPanel wrapper;
    volatile JPanel toolbarPanel;
    volatile Container toolbar;
    volatile FilterBox filterBox;
    volatile ToolbarPlacement toolbarPlacement;
    volatile JPanel toolbarButtonPanel;
    volatile List<PaletteToolbarHostOperations.ButtonContribution> toolbarSnapshot = List.of();
    final Map<String, JButton> toolbarButtons = new LinkedHashMap<>();
    volatile JPanel levelPanel;
    volatile JButton infoButton;
    volatile JButton warnButton;
    volatile JButton errorButton;
    volatile boolean showInfo = true;
    volatile boolean showWarn = true;
    volatile boolean showError = true;
    volatile JTree tree;
    volatile TreeModel treeModel;
    volatile FilteredTreeModel filteredTreeModel;
    volatile List<javax.swing.tree.TreePath> unfilteredExpandedPaths = List.of();
    volatile boolean treeFilterScheduled;
    volatile long treeFilterGeneration;
    volatile Object tableModel;
    volatile List<ParameterFilterRow> rows = List.of();
    ParameterFilterStamp parameterFilterStamp;
    final Map<JComponent, Boolean> originalRowVisibility = new java.util.IdentityHashMap<>();
    volatile String filterText = "";
    volatile boolean refreshScheduled;
    volatile String lastKeyword = "";
    volatile int syncedSourceLength;
    volatile boolean syncedEndsWithLineBreak;
    volatile LogLevel lastSourceLevel = LogLevel.INFO;
    volatile boolean fullRebuildRequired;
    volatile String appliedLogKeyword = "";
    volatile boolean appliedShowInfo = true;
    volatile boolean appliedShowWarn = true;
    volatile boolean appliedShowError = true;
    volatile javax.swing.text.DefaultStyledDocument transientLogDoc;
    volatile int transientLogSourceLength = -1;
    volatile String transientLogKeyword = "";
    volatile boolean transientLogShowInfo = true;
    volatile boolean transientLogShowWarn = true;
    volatile boolean transientLogShowError = true;
    volatile DocumentListener sourceDocumentListener;
    volatile boolean mirroringToSource;
    volatile boolean attached;
    volatile long appliedContributionVersion = -1L;

    PaletteFilterState(final PaletteFilterHostOperations.PaletteKind kind) {
        this.kind = Objects.requireNonNull(kind, "kind");
    }
}

enum LogLevel {
    INFO,
    WARN,
    ERROR
}

final class PaletteLogFilter {

    // LF separators prevent duplicate line breaks when Swing serializes log documents.
    private static final String DOCUMENT_LINE_SEPARATOR = "\n";
    private static final char CARRIAGE_RETURN = '\r';
    private static final char LINE_FEED = '\n';
    private static final int TAIL_CARET_MARGIN_CHARS = 80;

    private PaletteLogFilter() {}

    static final String FILTERED_TEXT_PANE_KEY = LogPaletteHostStructure.FILTERED_TEXT_PANE_KEY;

    static final String WRAPPER_MARKER_KEY = LogPaletteHostStructure.FILTER_WRAPPER_MARKER_KEY;

    /** Reports whether keyword or level filtering currently restricts visible log lines. */
    static boolean isFilterActive(final PaletteFilterState state) {
        return !state.filterText.isEmpty() || !state.showInfo || !state.showWarn || !state.showError;
    }

    /** Publishes the current log filter to the framework service (pre-render interception). */
    static void publishLogFilter(final PaletteFilterHostOperations host, final PaletteFilterState state) {
        if (host.cubismLogService == null) {
            return;
        }
        host.cubismLogService.setFilter(new dev.turboism.sdk.runtime.CubismLogService.LogFilter(
                state.showInfo, state.showWarn, state.showError, state.filterText));
    }

    private static final String LOOK_AND_FEEL_PROPERTY = "lookAndFeel";

    static Color logLevelColor(final LogLevel level, final boolean active, final boolean dark) {
        if (!active) {
            return TurboismThemeTokens.textMuted(dark);
        }
        return switch (level) {
            case INFO -> TurboismThemeTokens.successForeground(dark);
            case WARN -> TurboismThemeTokens.warningForeground(dark);
            case ERROR -> TurboismThemeTokens.errorForeground(dark);
        };
    }

    static void ensureLogToolbar(
            final PaletteFilterHostOperations host,
            final PaletteFilterState state,
            final Container scrollShell,
            final PaletteFilterRegistry.PaletteFilterContribution contribution) {
        if (state.toolbarPanel == null) {
            state.toolbarPanel = new JPanel(new BorderLayout(4, 0));
            state.toolbarPanel.setOpaque(false);
            state.toolbarPanel.setBorder(BorderFactory.createEmptyBorder(2, 4, 2, 4));
        }
        if (contribution != null) {
            if (state.filterBox == null) {
                state.filterBox =
                        PaletteToolbarSupport.createFilterBox(contribution.placeholderKey(), state.filterText, text -> {
                            if (host.isApplyingViewState()) {
                                return;
                            }
                            state.filterText = PaletteFilterHostOperations.normalize(text);
                            refreshFilteredLogText(state);
                            publishLogFilter(host, state);
                        });
            }
            if (state.filterBox.panel.getParent() != state.toolbarPanel) {
                state.toolbarPanel.add(state.filterBox.panel, BorderLayout.CENTER);
            }
            if (state.levelPanel == null) {
                state.levelPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
                state.levelPanel.setOpaque(false);
            }
            if (state.infoButton == null) {
                state.infoButton = createLogLevelButton("info", LogLevel.INFO, () -> state.showInfo, () -> {
                    if (host.isApplyingViewState()) {
                        return;
                    }
                    state.showInfo = !state.showInfo;
                    refreshLogLevelButtons(state);
                    refreshFilteredLogText(state);
                    publishLogFilter(host, state);
                });
                state.warnButton = createLogLevelButton("warn", LogLevel.WARN, () -> state.showWarn, () -> {
                    if (host.isApplyingViewState()) {
                        return;
                    }
                    state.showWarn = !state.showWarn;
                    refreshLogLevelButtons(state);
                    refreshFilteredLogText(state);
                    publishLogFilter(host, state);
                });
                state.errorButton = createLogLevelButton("error", LogLevel.ERROR, () -> state.showError, () -> {
                    if (host.isApplyingViewState()) {
                        return;
                    }
                    state.showError = !state.showError;
                    refreshLogLevelButtons(state);
                    refreshFilteredLogText(state);
                    publishLogFilter(host, state);
                });
                state.levelPanel.add(state.infoButton);
                state.levelPanel.add(state.warnButton);
                state.levelPanel.add(state.errorButton);
                refreshLogLevelButtons(state);
            }
            if (state.levelPanel.getParent() != state.toolbarPanel) {
                state.toolbarPanel.add(state.levelPanel, BorderLayout.EAST);
            }
        }
        if (state.wrapper != null && state.wrapper.getParent() == scrollShell.getParent()) return;
        final Container parent = scrollShell.getParent();
        if (parent == null) return;
        final JPanel wrapper = new JPanel(new BorderLayout());
        wrapper.setOpaque(false);
        wrapper.putClientProperty(WRAPPER_MARKER_KEY, Boolean.TRUE);
        final LayoutManager parentLayout = parent.getLayout();
        final Object constraint =
                parentLayout instanceof BorderLayout ? ((BorderLayout) parentLayout).getConstraints(scrollShell) : null;
        final int zOrder = parent.getComponentZOrder(scrollShell);
        parent.remove(scrollShell);
        wrapper.add(state.toolbarPanel, BorderLayout.NORTH);
        wrapper.add(scrollShell, BorderLayout.CENTER);
        if (constraint != null) parent.add(wrapper, constraint);
        else
            parent.add(wrapper, zOrder < 0 ? parent.getComponentCount() : Math.min(zOrder, parent.getComponentCount()));
        parent.revalidate();
        parent.repaint();
        state.wrapper = wrapper;
    }

    static JButton createLogLevelButton(
            final String text, final LogLevel level, final BooleanSupplier activeSupplier, final Runnable action) {
        final JButton button = new JButton(text) {
            private final PropertyChangeListener lookAndFeelListener = event -> {
                if (LOOK_AND_FEEL_PROPERTY.equals(event.getPropertyName())) {
                    if (SwingUtilities.isEventDispatchThread()) {
                        applyLevelColor();
                    } else {
                        SwingUtilities.invokeLater(this::applyLevelColor);
                    }
                }
            };
            private boolean listenerRegistered;

            private void applyLevelColor() {
                setForeground(logLevelColor(level, activeSupplier.getAsBoolean(), TurboismThemeTokens.isDark()));
                repaint();
            }

            @Override
            public void updateUI() {
                super.updateUI();
                if (level != null && activeSupplier != null) {
                    applyLevelColor();
                }
            }

            @Override
            public void addNotify() {
                super.addNotify();
                if (!listenerRegistered) {
                    UIManager.addPropertyChangeListener(lookAndFeelListener);
                    listenerRegistered = true;
                }
                applyLevelColor();
            }

            @Override
            public void removeNotify() {
                if (listenerRegistered) {
                    listenerRegistered = false;
                    UIManager.removePropertyChangeListener(lookAndFeelListener);
                }
                super.removeNotify();
            }
        };
        button.setFocusable(false);
        button.setOpaque(false);
        button.setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
        button.setContentAreaFilled(false);
        button.setBorderPainted(false);
        button.setFocusPainted(false);
        button.setForeground(logLevelColor(level, activeSupplier.getAsBoolean(), TurboismThemeTokens.isDark()));
        button.addActionListener(event -> action.run());
        return button;
    }

    static void refreshLogLevelButtons(final PaletteFilterState state) {
        final boolean dark = TurboismThemeTokens.isDark();
        refreshLogLevelButton(state.infoButton, LogLevel.INFO, state.showInfo, dark);
        refreshLogLevelButton(state.warnButton, LogLevel.WARN, state.showWarn, dark);
        refreshLogLevelButton(state.errorButton, LogLevel.ERROR, state.showError, dark);
    }

    static void refreshLogLevelButton(
            final JButton button, final LogLevel level, final boolean active, final boolean dark) {
        if (button == null) {
            return;
        }
        button.setForeground(logLevelColor(level, active, dark));
        button.repaint();
    }

    /** Resets incremental log-sync metadata so detach, rebind, or filter exit leaves no stale offsets. */
    static void resetLogSyncState(final PaletteFilterState state) {
        state.syncedSourceLength = 0;
        state.syncedEndsWithLineBreak = false;
        state.lastSourceLevel = LogLevel.INFO;
        state.fullRebuildRequired = false;
        state.appliedLogKeyword = "";
        state.appliedShowInfo = true;
        state.appliedShowWarn = true;
        state.appliedShowError = true;
        state.transientLogDoc = null;
        state.transientLogSourceLength = -1;
        state.transientLogKeyword = "";
        state.transientLogShowInfo = true;
        state.transientLogShowWarn = true;
        state.transientLogShowError = true;
    }

    /** Applies a read-only filtered document for passive mirror paints without altering live log sync state. */
    static void applyTransientLogFilter(
            final PaletteFilterState state,
            final String keyword,
            final boolean showInfo,
            final boolean showWarn,
            final boolean showError) {
        final JTextPane pane = state.sourceTextPane;
        if (pane == null || state.sourceDoc == null) {
            return;
        }
        final String normalized = PaletteFilterHostOperations.normalize(keyword);
        final boolean filterActive = !normalized.isEmpty() || !showInfo || !showWarn || !showError;
        if (!filterActive) {
            if (pane.getDocument() != state.sourceDoc) {
                pane.setDocument(state.sourceDoc);
            }
            return;
        }
        final int sourceLength = state.sourceDoc.getLength();
        if (state.filteredDoc != null
                && !state.fullRebuildRequired
                && state.syncedSourceLength == sourceLength
                && state.appliedLogKeyword.equals(normalized)
                && state.appliedShowInfo == showInfo
                && state.appliedShowWarn == showWarn
                && state.appliedShowError == showError) {
            if (pane.getDocument() != state.filteredDoc) {
                pane.setDocument(state.filteredDoc);
            }
            return;
        }
        if (state.transientLogDoc == null
                || state.transientLogSourceLength != sourceLength
                || !state.transientLogKeyword.equals(normalized)
                || state.transientLogShowInfo != showInfo
                || state.transientLogShowWarn != showWarn
                || state.transientLogShowError != showError) {
            final javax.swing.text.DefaultStyledDocument doc =
                    new javax.swing.text.DefaultStyledDocument(new javax.swing.text.StyleContext());
            doc.putProperty(javax.swing.text.DefaultEditorKit.EndOfLineStringProperty, DOCUMENT_LINE_SEPARATOR);
            final String raw = readAllText(state.sourceDoc);
            final ChunkFilterResult result =
                    filterLogChunk(raw, normalized, showInfo, showWarn, showError, LogLevel.INFO, false, false);
            try {
                if (!result.text().isEmpty()) {
                    doc.insertString(0, result.text(), null);
                }
            } catch (javax.swing.text.BadLocationException impossible) {
                throw new AssertionError(impossible);
            }
            state.transientLogDoc = doc;
            state.transientLogSourceLength = sourceLength;
            state.transientLogKeyword = normalized;
            state.transientLogShowInfo = showInfo;
            state.transientLogShowWarn = showWarn;
            state.transientLogShowError = showError;
        }
        if (pane.getDocument() != state.transientLogDoc) {
            pane.setDocument(state.transientLogDoc);
        }
    }

    private static void recordAppliedFilterCriteria(final PaletteFilterState state) {
        state.appliedLogKeyword = state.filterText;
        state.appliedShowInfo = state.showInfo;
        state.appliedShowWarn = state.showWarn;
        state.appliedShowError = state.showError;
    }

    /**
     * Attaches the source-document listener and keeps Cubism's shared document active while
     * unfiltered so the docked log palette and double-click popup window stay synchronized.
     */
    static void installFilteredDocument(final PaletteFilterState state) {
        if (state.sourceDoc == null || state.sourceTextPane == null) {
            return;
        }
        if (state.sourceDocumentListener == null) {
            state.sourceDocumentListener = new DocumentListener() {
                @Override
                public void insertUpdate(final DocumentEvent event) {
                    if (!state.mirroringToSource && isFilterActive(state)) {
                        if (event.getOffset() < state.syncedSourceLength) {
                            state.fullRebuildRequired = true;
                        }
                        scheduleLogRefresh(state);
                    }
                }

                @Override
                public void removeUpdate(final DocumentEvent event) {
                    if (!state.mirroringToSource && isFilterActive(state)) {
                        state.fullRebuildRequired = true;
                        scheduleLogRefresh(state);
                    }
                }

                @Override
                public void changedUpdate(final DocumentEvent event) {
                    // Attribute-only updates do not alter log text content.
                }
            };
            state.sourceDoc.addDocumentListener(state.sourceDocumentListener);
        }
        state.fullRebuildRequired = true;
        refreshFilteredLogText(state);
    }

    static void scheduleLogRefresh(final PaletteFilterState state) {
        if (state.refreshScheduled) {
            return;
        }
        state.refreshScheduled = true;
        PaletteFilterHostOperations.onEdt(() -> {
            state.refreshScheduled = false;
            refreshFilteredLogText(state);
        });
    }

    /** Returns true when the user is reading the tail of the filtered log (follow-tail mode). */
    static boolean isAtTail(final JTextPane pane) {
        if (pane == null) {
            return false;
        }
        final int length = pane.getDocument().getLength();
        if (length <= 0) {
            return true;
        }
        return pane.getCaretPosition() >= length - TAIL_CARET_MARGIN_CHARS;
    }

    static void refreshFilteredLogText(final PaletteFilterState state) {
        final JTextPane pane = state.sourceTextPane;
        if (pane == null || state.sourceDoc == null) {
            return;
        }
        if (!isFilterActive(state)) {
            if (pane.getDocument() != state.sourceDoc) {
                final boolean tail = isAtTail(pane);
                pane.setDocument(state.sourceDoc);
                if (tail) {
                    pane.setCaretPosition(state.sourceDoc.getLength());
                }
            }
            state.filteredDoc = null;
            resetLogSyncState(state);
            return;
        }

        final int sourceLength = state.sourceDoc.getLength();
        final boolean criteriaUnchanged = state.appliedLogKeyword.equals(state.filterText)
                && state.appliedShowInfo == state.showInfo
                && state.appliedShowWarn == state.showWarn
                && state.appliedShowError == state.showError;
        final boolean hasInstalledFilteredDoc =
                state.filteredDoc instanceof MirroredFilteredDocument && pane.getDocument() == state.filteredDoc;

        // Branch 1: O(1) short-circuit when criteria and source length are unchanged.
        if (hasInstalledFilteredDoc
                && criteriaUnchanged
                && !state.fullRebuildRequired
                && sourceLength == state.syncedSourceLength) {
            return;
        }

        final boolean tail = isAtTail(pane);
        final MirroredFilteredDocument filtered = state.filteredDoc instanceof MirroredFilteredDocument existing
                ? existing
                : new MirroredFilteredDocument(state);
        filtered.putProperty(javax.swing.text.DefaultEditorKit.EndOfLineStringProperty, DOCUMENT_LINE_SEPARATOR);

        // O(1) fast path when the source document has been cleared.
        if (sourceLength == 0) {
            if (filtered.getLength() > 0) {
                filtered.replaceAllInternal("");
            }
            state.filteredDoc = filtered;
            state.syncedSourceLength = 0;
            state.syncedEndsWithLineBreak = false;
            state.lastSourceLevel = LogLevel.INFO;
            state.fullRebuildRequired = false;
            recordAppliedFilterCriteria(state);
            if (pane.getDocument() != filtered) {
                pane.setDocument(filtered);
            }
            if (tail) {
                pane.setCaretPosition(0);
            }
            return;
        }

        // Branch 2: O(delta) incremental tail append when on a clean line boundary.
        if (hasInstalledFilteredDoc
                && criteriaUnchanged
                && !state.fullRebuildRequired
                && sourceLength > state.syncedSourceLength) {
            final String delta =
                    readTextRange(state.sourceDoc, state.syncedSourceLength, sourceLength - state.syncedSourceLength);
            if (canApplyIncrementalDelta(state, delta)) {
                applyIncrementalDelta(state, filtered, delta, sourceLength);
                if (tail) {
                    pane.setCaretPosition(filtered.getLength());
                }
                return;
            }
        }

        // Branch 3: Full scan and rebuild (criteria change, first activation, non-tail edit, or same-line append).
        final String raw = readAllText(state.sourceDoc);
        final String normalizedKeyword = PaletteFilterHostOperations.normalize(state.filterText);
        final ChunkFilterResult result = filterLogChunk(
                raw, normalizedKeyword, state.showInfo, state.showWarn, state.showError, LogLevel.INFO, false, false);
        filtered.replaceAllInternal(result.text());
        state.filteredDoc = filtered;
        state.syncedSourceLength = raw.length();
        state.syncedEndsWithLineBreak = endsWithLineBreak(raw);
        state.lastSourceLevel = result.endLevel();
        state.fullRebuildRequired = false;
        recordAppliedFilterCriteria(state);
        if (pane.getDocument() != filtered) {
            pane.setDocument(filtered);
        }
        if (tail) {
            pane.setCaretPosition(filtered.getLength());
        }
    }

    private static boolean canApplyIncrementalDelta(final PaletteFilterState state, final String delta) {
        if (delta.isEmpty()) {
            return true;
        }
        if (state.syncedSourceLength == 0) {
            return true;
        }
        final char first = delta.charAt(0);
        if (state.syncedEndsWithLineBreak) {
            // Fall back to full rebuild if a CRLF pair was split across two appends.
            if (first == LINE_FEED) {
                final String prevChar = readTextRange(state.sourceDoc, state.syncedSourceLength - 1, 1);
                return prevChar.isEmpty() || prevChar.charAt(0) != CARRIAGE_RETURN;
            }
            return true;
        }
        return first == LINE_FEED || first == CARRIAGE_RETURN;
    }

    private static void applyIncrementalDelta(
            final PaletteFilterState state,
            final MirroredFilteredDocument filtered,
            final String delta,
            final int newSourceLength) {
        final String chunk;
        final boolean trailingSeparatorAlreadyPresent;
        if (state.syncedSourceLength == 0) {
            chunk = delta;
            trailingSeparatorAlreadyPresent = false;
        } else if (state.syncedEndsWithLineBreak) {
            chunk = delta;
            trailingSeparatorAlreadyPresent = filtered.endsWithLineSeparator();
        } else {
            chunk = stripLeadingLineSeparator(delta);
            trailingSeparatorAlreadyPresent = false;
        }
        final String normalizedKeyword = PaletteFilterHostOperations.normalize(state.filterText);
        final ChunkFilterResult result = filterLogChunk(
                chunk,
                normalizedKeyword,
                state.showInfo,
                state.showWarn,
                state.showError,
                state.lastSourceLevel,
                filtered.getLength() > 0,
                trailingSeparatorAlreadyPresent);
        if (!result.text().isEmpty()) {
            filtered.appendInternal(result.text(), null);
        } else if (trailingSeparatorAlreadyPresent && !result.emittedAny()) {
            filtered.removeTrailingLineSeparatorInternal();
        }
        state.syncedSourceLength = newSourceLength;
        state.syncedEndsWithLineBreak = endsWithLineBreak(delta);
        state.lastSourceLevel = result.endLevel();
    }

    private static String readAllText(final javax.swing.text.Document document) {
        return readTextRange(document, 0, document.getLength());
    }

    private static String readTextRange(final javax.swing.text.Document document, final int offset, final int length) {
        if (length <= 0) {
            return "";
        }
        try {
            return document.getText(offset, length);
        } catch (javax.swing.text.BadLocationException impossible) {
            throw new AssertionError(impossible);
        }
    }

    private static boolean endsWithLineBreak(final String value) {
        if (value == null || value.isEmpty()) {
            return false;
        }
        final char last = value.charAt(value.length() - 1);
        return last == LINE_FEED || last == CARRIAGE_RETURN;
    }

    private static String stripLeadingLineSeparator(final String value) {
        int start = 0;
        if (start < value.length() && value.charAt(start) == CARRIAGE_RETURN) {
            start++;
        }
        if (start < value.length() && value.charAt(start) == LINE_FEED) {
            start++;
        }
        return start == 0 ? value : value.substring(start);
    }

    /**
     * Filtered view document that mirrors external Cubism appends and clears back to the shared
     * source document so the double-click popup window never falls behind.
     */
    private static final class MirroredFilteredDocument extends javax.swing.text.DefaultStyledDocument {
        private final PaletteFilterState state;
        private boolean internalUpdate;

        private MirroredFilteredDocument(final PaletteFilterState state) {
            super(new javax.swing.text.StyleContext());
            this.state = state;
        }

        private void replaceAllInternal(final String text) {
            internalUpdate = true;
            try {
                if (getLength() > 0) {
                    super.remove(0, getLength());
                }
                if (!text.isEmpty()) {
                    super.insertString(0, text, null);
                }
            } catch (javax.swing.text.BadLocationException impossible) {
                throw new AssertionError(impossible);
            } finally {
                internalUpdate = false;
            }
        }

        private void appendInternal(final String text, final javax.swing.text.AttributeSet attributes) {
            if (text == null || text.isEmpty()) {
                return;
            }
            internalUpdate = true;
            try {
                super.insertString(getLength(), text, attributes);
            } catch (javax.swing.text.BadLocationException impossible) {
                throw new AssertionError(impossible);
            } finally {
                internalUpdate = false;
            }
        }

        private boolean endsWithLineSeparator() {
            final int length = getLength();
            if (length <= 0) {
                return false;
            }
            try {
                return DOCUMENT_LINE_SEPARATOR.equals(getText(length - 1, 1));
            } catch (javax.swing.text.BadLocationException impossible) {
                throw new AssertionError(impossible);
            }
        }

        private void removeTrailingLineSeparatorInternal() {
            final int length = getLength();
            if (length <= 0) {
                return;
            }
            internalUpdate = true;
            try {
                if (DOCUMENT_LINE_SEPARATOR.equals(getText(length - 1, 1))) {
                    super.remove(length - 1, 1);
                }
            } catch (javax.swing.text.BadLocationException impossible) {
                throw new AssertionError(impossible);
            } finally {
                internalUpdate = false;
            }
        }

        @Override
        public void insertString(final int offs, final String str, final javax.swing.text.AttributeSet attributes)
                throws javax.swing.text.BadLocationException {
            if (internalUpdate) {
                super.insertString(offs, str, attributes);
                return;
            }
            if (str == null || str.isEmpty()) {
                return;
            }
            final String chunk = stripLeadingLineSeparator(str);
            final javax.swing.text.Document source = state.sourceDoc;
            final boolean hadSourceContent = source != null && source.getLength() > 0;
            final boolean sourceOutOfSync =
                    source != null && (state.fullRebuildRequired || source.getLength() != state.syncedSourceLength);
            final boolean trailingSeparatorAlreadyPresent =
                    !sourceOutOfSync && hadSourceContent && state.syncedEndsWithLineBreak && endsWithLineSeparator();
            final String mirrored;
            if (source != null) {
                mirrored = hadSourceContent && !state.syncedEndsWithLineBreak ? DOCUMENT_LINE_SEPARATOR + chunk : chunk;
                state.mirroringToSource = true;
                try {
                    source.insertString(source.getLength(), mirrored, attributes);
                } finally {
                    state.mirroringToSource = false;
                }
            } else {
                mirrored = chunk;
            }
            if (sourceOutOfSync) {
                state.fullRebuildRequired = true;
                scheduleLogRefresh(state);
                return;
            }
            final String normalizedKeyword = PaletteFilterHostOperations.normalize(state.filterText);
            final ChunkFilterResult result = filterLogChunk(
                    chunk,
                    normalizedKeyword,
                    state.showInfo,
                    state.showWarn,
                    state.showError,
                    state.lastSourceLevel,
                    getLength() > 0,
                    trailingSeparatorAlreadyPresent);
            if (!result.text().isEmpty()) {
                appendInternal(result.text(), attributes);
            } else if (trailingSeparatorAlreadyPresent && !result.emittedAny()) {
                removeTrailingLineSeparatorInternal();
            }
            state.lastSourceLevel = result.endLevel();
            if (source != null) {
                state.syncedSourceLength = source.getLength();
                state.syncedEndsWithLineBreak = endsWithLineBreak(mirrored);
            }
            recordAppliedFilterCriteria(state);
        }

        @Override
        public void remove(final int offs, final int len) throws javax.swing.text.BadLocationException {
            if (internalUpdate) {
                super.remove(offs, len);
                return;
            }
            final boolean fullClear = offs == 0 && len == getLength();
            super.remove(offs, len);
            final javax.swing.text.Document source = state.sourceDoc;
            if (fullClear) {
                if (source != null && source.getLength() > 0) {
                    state.mirroringToSource = true;
                    try {
                        source.remove(0, source.getLength());
                    } finally {
                        state.mirroringToSource = false;
                    }
                }
                state.syncedSourceLength = 0;
                state.syncedEndsWithLineBreak = false;
                state.lastSourceLevel = LogLevel.INFO;
                state.fullRebuildRequired = false;
                recordAppliedFilterCriteria(state);
            } else {
                state.fullRebuildRequired = true;
            }
        }
    }

    private record ChunkFilterResult(String text, LogLevel endLevel, boolean emittedAny) {}

    /** Pure log-line filter ported from the legacy log palette installer (keyword + level). */
    static String filterLogText(
            final String rawText,
            final String keyword,
            final boolean showInfo,
            final boolean showWarn,
            final boolean showError) {
        if (rawText == null || rawText.isEmpty()) {
            return "";
        }
        final String normalizedKeyword = PaletteFilterHostOperations.normalize(keyword);
        return filterLogChunk(rawText, normalizedKeyword, showInfo, showWarn, showError, LogLevel.INFO, false, false)
                .text();
    }

    private static ChunkFilterResult filterLogChunk(
            final String chunk,
            final String normalizedKeyword,
            final boolean showInfo,
            final boolean showWarn,
            final boolean showError,
            final LogLevel initialLevel,
            final boolean hasPriorOutput,
            final boolean skipFirstSeparatorInitial) {
        final StringBuilder builder = new StringBuilder(chunk.length());
        LogLevel currentLevel = initialLevel == null ? LogLevel.INFO : initialLevel;
        boolean hasOutput = hasPriorOutput;
        boolean skipFirstSeparator = skipFirstSeparatorInitial;
        boolean emittedAny = false;

        int lineStart = 0;
        final int length = chunk.length();
        while (true) {
            int lineEnd = lineStart;
            while (lineEnd < length) {
                final char ch = chunk.charAt(lineEnd);
                if (ch == LINE_FEED || ch == CARRIAGE_RETURN) {
                    break;
                }
                lineEnd++;
            }
            final String line = chunk.substring(lineStart, lineEnd);
            final LogLevel explicitLevel = detectExplicitLogLevel(line);
            if (explicitLevel != null) {
                currentLevel = explicitLevel;
            }
            final boolean levelVisible = isLevelVisible(currentLevel, showInfo, showWarn, showError);
            final boolean keywordVisible = normalizedKeyword.isEmpty()
                    || PaletteFilterHostOperations.normalize(line).contains(normalizedKeyword);
            if (levelVisible && keywordVisible) {
                if (skipFirstSeparator) {
                    skipFirstSeparator = false;
                    hasOutput = true;
                } else if (hasOutput) {
                    builder.append(DOCUMENT_LINE_SEPARATOR);
                }
                builder.append(line);
                if (builder.length() > 0) {
                    hasOutput = true;
                }
                emittedAny = true;
            }
            if (lineEnd >= length) {
                break;
            }
            if (chunk.charAt(lineEnd) == CARRIAGE_RETURN
                    && lineEnd + 1 < length
                    && chunk.charAt(lineEnd + 1) == LINE_FEED) {
                lineStart = lineEnd + 2;
            } else {
                lineStart = lineEnd + 1;
            }
        }
        return new ChunkFilterResult(builder.toString(), currentLevel, emittedAny);
    }

    private static boolean isLevelVisible(
            final LogLevel level, final boolean showInfo, final boolean showWarn, final boolean showError) {
        return (level == LogLevel.INFO && showInfo)
                || (level == LogLevel.WARN && showWarn)
                || (level == LogLevel.ERROR && showError);
    }

    static LogLevel detectExplicitLogLevel(final String line) {
        if (line == null || line.isEmpty()) {
            return null;
        }
        if (line.contains("ERROR") || line.contains("FATAL") || line.contains("[e")) {
            return LogLevel.ERROR;
        }
        if (line.contains("WARN") || line.contains("WARNING") || line.contains("[w")) {
            return LogLevel.WARN;
        }
        if (line.contains("INFO") || line.contains("DEBUG") || line.contains("TRACE") || line.contains("[i")) {
            return LogLevel.INFO;
        }
        return null;
    }
}
