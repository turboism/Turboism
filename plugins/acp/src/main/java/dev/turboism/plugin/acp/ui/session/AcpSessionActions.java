package dev.turboism.plugin.acp.ui.session;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.session.ConversationHistory;
import dev.turboism.plugin.acp.support.AcpMarkdownExporter;
import dev.turboism.plugin.acp.ui.composer.AcpThemeControls;
import dev.turboism.plugin.acp.ui.composer.AcpTitleBar;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.plugin.acp.ui.theme.AcpWindowShadow;
import dev.turboism.plugin.swingutils.SwingDialogShortcuts;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.HeadlessException;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Coordinates ACP session sidebar search wiring, context menu actions, themed rename dialog, and
 * Markdown copy/export workflows outside {@code AcpChatWindow}.
 */
public final class AcpSessionActions {
    private AcpSessionActions() {}

    /**
     * Binds sidebar search filtering and keyboard rename shortcuts to session controls.
     *
     * @param sessionSearch search input field
     * @param sessionList animated session list
     * @param onFilterChanged callback invoked when the search text changes
     * @param canRename supplier reporting whether renaming is currently permitted
     * @param onRenameSelected callback invoked to rename the selected session
     */
    public static void bindSidebarControls(
            final JTextField sessionSearch,
            final AcpAnimatedSessionList sessionList,
            final Runnable onFilterChanged,
            final BooleanSupplier canRename,
            final Consumer<AcpSessionItem> onRenameSelected) {
        sessionSearch.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent event) {
                onFilterChanged.run();
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                onFilterChanged.run();
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {
                onFilterChanged.run();
            }
        });
        sessionSearch
                .getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "clear-session-search");
        sessionSearch.getActionMap().put("clear-session-search", new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                if (!sessionSearch.getText().isEmpty()) {
                    sessionSearch.setText("");
                }
            }
        });
        sessionList
                .getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_F2, 0), "rename-selected-session");
        sessionList.getActionMap().put("rename-selected-session", new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                if (!canRename.getAsBoolean()) return;
                final AcpSessionItem selected = sessionList.getSelectedValue();
                if (selected != null) onRenameSelected.accept(selected);
            }
        });
    }

    /**
     * Tests whether a session item matches a normalized lowercase search query.
     *
     * @param item session list item
     * @param normalizedQuery trimmed lowercase query string
     * @return {@code true} when the query is empty or matches label or model
     */
    public static boolean matchesFilter(final AcpSessionItem item, final String normalizedQuery) {
        if (normalizedQuery == null || normalizedQuery.isEmpty()) return true;
        if (item.label().toLowerCase(Locale.ROOT).contains(normalizedQuery)) return true;
        return !item.model().isBlank() && item.model().toLowerCase(Locale.ROOT).contains(normalizedQuery);
    }

    /**
     * Configures component name, tooltip, and accessibility label for the session search field.
     *
     * @param sessionSearch search input field
     * @param localization plugin localization bundle
     */
    public static void configureSearchField(final JTextField sessionSearch, final PluginLocalization localization) {
        sessionSearch.setName("turboism-acp.session-search");
        final String placeholder = localization.text("session.search.placeholder");
        sessionSearch.setToolTipText(placeholder);
        sessionSearch.getAccessibleContext().setAccessibleName(placeholder);
    }

    /**
     * Builds the session sidebar panel containing header, search field, list, and empty state.
     *
     * @param sessionHeader top header panel
     * @param sessionSearch search input field
     * @param sessionList animated session list
     * @param sessionListCards card layout switching between list and empty-search states
     * @param sessionListContainer container managed by {@code sessionListCards}
     * @param listCard card name for the session list
     * @param emptyCard card name for the empty search state
     * @param sessionPadding horizontal search wrapper padding in pixels
     * @param localization plugin localization bundle
     * @return assembled sidebar panel
     */
    public static JPanel buildSidebarPanel(
            final JPanel sessionHeader,
            final JTextField sessionSearch,
            final AcpAnimatedSessionList sessionList,
            final java.awt.CardLayout sessionListCards,
            final JPanel sessionListContainer,
            final String listCard,
            final String emptyCard,
            final int sessionPadding,
            final PluginLocalization localization) {
        final JPanel sessionPanel = new JPanel(new BorderLayout());
        sessionPanel.setMinimumSize(new java.awt.Dimension(180, 0));
        final JPanel sessionSearchWrapper = new JPanel(new BorderLayout());
        sessionSearchWrapper.setBorder(BorderFactory.createEmptyBorder(0, sessionPadding, 8, sessionPadding));
        sessionSearchWrapper.add(sessionSearch, BorderLayout.CENTER);
        final JPanel sessionTop = new JPanel(new BorderLayout());
        sessionTop.add(sessionHeader, BorderLayout.NORTH);
        sessionTop.add(sessionSearchWrapper, BorderLayout.SOUTH);
        sessionPanel.add(sessionTop, BorderLayout.NORTH);
        final javax.swing.JScrollPane sessionScroll = new javax.swing.JScrollPane(sessionList);
        sessionScroll.setBorder(BorderFactory.createEmptyBorder());
        sessionScroll.setHorizontalScrollBarPolicy(javax.swing.JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        AcpThemeControls.configureScrollPane(sessionScroll, true);

        final JLabel sessionEmptyState = new JLabel();
        sessionEmptyState.setName("turboism-acp.session-search-empty");
        sessionEmptyState.putClientProperty("html.disable", true);
        final String emptyText = localization.text("session.search.empty");
        sessionEmptyState.setText(emptyText);
        sessionEmptyState.getAccessibleContext().setAccessibleName(emptyText);
        sessionEmptyState.setHorizontalAlignment(SwingConstants.CENTER);
        sessionEmptyState.setAlignmentX(Component.CENTER_ALIGNMENT);
        AcpThemeControls.styleMutedLabel(sessionEmptyState);

        final JButton sessionEmptyClear = new JButton();
        sessionEmptyClear.setName("turboism-acp.session-search-clear");
        final String clearText = localization.text("session.search.clear");
        sessionEmptyClear.setText(clearText);
        sessionEmptyClear.setToolTipText(clearText);
        sessionEmptyClear.getAccessibleContext().setAccessibleName(clearText);
        sessionEmptyClear.setAlignmentX(Component.CENTER_ALIGNMENT);
        AcpThemeControls.styleButton(sessionEmptyClear, AcpThemeControls.ButtonVariant.SECONDARY);
        sessionEmptyClear.addActionListener(ignored -> {
            if (!sessionSearch.getText().isEmpty()) {
                sessionSearch.setText("");
            }
            sessionSearch.requestFocusInWindow();
        });

        final JPanel sessionEmptyPanel = new JPanel(new BorderLayout());
        sessionEmptyPanel.setName("turboism-acp.session-search-empty-panel");
        final JPanel emptyStack = new JPanel();
        emptyStack.setLayout(new BoxLayout(emptyStack, BoxLayout.Y_AXIS));
        emptyStack.setBorder(BorderFactory.createEmptyBorder(24, 12, 12, 12));
        emptyStack.add(sessionEmptyState);
        emptyStack.add(Box.createVerticalStrut(10));
        emptyStack.add(sessionEmptyClear);
        sessionEmptyPanel.add(emptyStack, BorderLayout.NORTH);

        sessionListContainer.add(sessionScroll, listCard);
        sessionListContainer.add(sessionEmptyPanel, emptyCard);
        sessionListCards.show(sessionListContainer, listCard);
        sessionPanel.add(sessionListContainer, BorderLayout.CENTER);
        return sessionPanel;
    }

    /**
     * Reconciles the displayed session list model against the current search query.
     *
     * @param sessionSearch search input field
     * @param sessionList animated session list
     * @param allSessions complete unfiltered session list
     * @param sessions visible list model to update in place
     * @param activeSessionId identifier of the active session to keep selected
     * @param sessionListCards card layout switching between list and empty-search states
     * @param sessionListContainer container managed by {@code sessionListCards}
     * @param listCard card name for the session list
     * @param emptyCard card name for the empty search state
     */
    public static void applyFilter(
            final JTextField sessionSearch,
            final AcpAnimatedSessionList sessionList,
            final java.util.List<AcpSessionItem> allSessions,
            final javax.swing.DefaultListModel<AcpSessionItem> sessions,
            final String activeSessionId,
            final java.awt.CardLayout sessionListCards,
            final JPanel sessionListContainer,
            final String listCard,
            final String emptyCard) {
        final String query = sessionSearch.getText() == null
                ? ""
                : sessionSearch.getText().strip().toLowerCase(Locale.ROOT);
        sessionList.resetSwipeImmediate();
        int row = 0;
        AcpSessionItem selected = null;
        for (AcpSessionItem item : allSessions) {
            if (!matchesFilter(item, query)) continue;
            if (row == sessions.size()) sessions.addElement(item);
            else if (!item.equals(sessions.get(row))) sessions.set(row, item);
            row++;
            if (item.sessionId().equals(activeSessionId)) selected = item;
        }
        if (row < sessions.size()) sessions.removeRange(row, sessions.size() - 1);
        if (selected == null) {
            if (sessionList.getSelectedIndex() >= 0) sessionList.clearSelection();
        } else if (!java.util.Objects.equals(selected, sessionList.getSelectedValue())) {
            sessionList.setSelectedValue(selected, true);
        }
        final boolean showEmpty = !query.isEmpty() && sessions.isEmpty();
        sessionListCards.show(sessionListContainer, showEmpty ? emptyCard : listCard);
        sessionListContainer.revalidate();
        sessionListContainer.repaint();
    }

    /**
     * Builds the right-click context menu for a session row.
     *
     * @param localization plugin localization bundle
     * @param item target session item
     * @param mutable whether rename, pin, and delete actions are enabled
     * @param prompting whether an active turn disables export actions
     * @param onRename callback invoked to rename the session
     * @param onPin callback invoked to toggle pin state
     * @param onCopyMarkdown callback invoked to copy session Markdown
     * @param onExportMarkdown callback invoked to export session Markdown to a file
     * @param onDelete callback invoked to delete the session
     * @return populated popup menu
     */
    public static JPopupMenu buildContextMenu(
            final PluginLocalization localization,
            final AcpSessionItem item,
            final boolean mutable,
            final boolean prompting,
            final Consumer<AcpSessionItem> onRename,
            final BiConsumer<String, Boolean> onPin,
            final Consumer<String> onCopyMarkdown,
            final Consumer<String> onExportMarkdown,
            final Consumer<String> onDelete) {
        final JPopupMenu menu = new JPopupMenu();
        menu.setName("turboism-acp.session-context-menu");

        final JMenuItem renameItem = new JMenuItem(localization.text("session.rename"));
        renameItem.setName("turboism-acp.session-rename-item");
        renameItem.setEnabled(mutable);
        renameItem.addActionListener(ignored -> onRename.accept(item));
        menu.add(renameItem);

        final JMenuItem pinItem = new JMenuItem(localization.text(item.pinned() ? "session.unpin" : "session.pin"));
        pinItem.setName("turboism-acp.session-pin-item");
        pinItem.setEnabled(mutable);
        pinItem.addActionListener(ignored -> onPin.accept(item.sessionId(), !item.pinned()));
        menu.add(pinItem);

        menu.addSeparator();

        final JMenuItem copyMarkdownItem = new JMenuItem(localization.text("session.copy-markdown"));
        copyMarkdownItem.setName("turboism-acp.session-copy-markdown-item");
        copyMarkdownItem.setEnabled(!prompting);
        copyMarkdownItem.addActionListener(ignored -> onCopyMarkdown.accept(item.sessionId()));
        menu.add(copyMarkdownItem);

        final JMenuItem exportMarkdownItem = new JMenuItem(localization.text("session.export-markdown"));
        exportMarkdownItem.setName("turboism-acp.session-export-markdown-item");
        exportMarkdownItem.setEnabled(!prompting);
        exportMarkdownItem.addActionListener(ignored -> onExportMarkdown.accept(item.sessionId()));
        menu.add(exportMarkdownItem);

        menu.addSeparator();

        final JMenuItem deleteItem = new JMenuItem(localization.text("session.delete"));
        deleteItem.setName("turboism-acp.session-delete-item");
        deleteItem.setEnabled(mutable);
        deleteItem.addActionListener(ignored -> onDelete.accept(item.sessionId()));
        menu.add(deleteItem);
        return menu;
    }

    /**
     * Displays the Markdown copy and file-export popup anchored to a button.
     *
     * @param anchor component anchoring the popup menu
     * @param localization plugin localization bundle
     * @param sessionId session identifier to export
     * @param onCopyMarkdown callback copying session Markdown to the clipboard
     * @param onExportMarkdown callback exporting session Markdown to a file
     */
    public static void showExportPopup(
            final JComponent anchor,
            final PluginLocalization localization,
            final String sessionId,
            final Consumer<String> onCopyMarkdown,
            final Consumer<String> onExportMarkdown) {
        final AcpThemeControls.ThemedPopupMenu menu = new AcpThemeControls.ThemedPopupMenu();
        menu.addChoice(localization.text("session.copy-markdown"), false, null, () -> onCopyMarkdown.accept(sessionId));
        menu.addChoice(
                localization.text("session.export-markdown"), false, null, () -> onExportMarkdown.accept(sessionId));
        AcpThemeControls.showPopup(anchor, menu.finish());
    }

    /**
     * Creates a modal dialog for renaming a session.
     *
     * @param owner parent window
     * @param localization plugin localization bundle
     * @param item session item being renamed
     * @param themeTreeApplier callback applying the active theme to the dialog subtree
     * @param onConfirm callback receiving the validated new session title
     * @return configured modal dialog
     */
    public static JDialog createRenameDialog(
            final Window owner,
            final PluginLocalization localization,
            final AcpSessionItem item,
            final Consumer<Component> themeTreeApplier,
            final Consumer<String> onConfirm) {
        final JDialog dialog =
                new JDialog(owner, localization.text("session.rename.title"), Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setName("turboism-acp.rename-session-dialog");
        dialog.setUndecorated(true);
        dialog.setResizable(false);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);

        final JPanel shell = new JPanel(new BorderLayout());
        shell.add(AcpTitleBar.dialogHeader(dialog, localization), BorderLayout.NORTH);

        final JPanel body = new JPanel(new BorderLayout(0, 8));
        body.setBorder(BorderFactory.createEmptyBorder(8, 16, 16, 16));

        final JLabel promptLabel = new JLabel(localization.text("session.rename.label"));
        promptLabel.putClientProperty("html.disable", true);
        body.add(promptLabel, BorderLayout.NORTH);

        final JTextField input = new JTextField(item.label(), 28);
        input.setName("turboism-acp.rename-session.input");
        AcpThemeControls.styleTextField(input);
        body.add(input, BorderLayout.CENTER);

        final JLabel errorLabel = new JLabel(" ");
        errorLabel.setName("turboism-acp.rename-session.error");
        errorLabel.putClientProperty("html.disable", true);
        errorLabel.setForeground(AcpChatTheme.error());

        final JButton cancelButton = new JButton(localization.text("session.rename.cancel"));
        cancelButton.setName("turboism-acp.rename-session.cancel");
        AcpThemeControls.styleButton(cancelButton, AcpThemeControls.ButtonVariant.SECONDARY);
        cancelButton.addActionListener(ignored -> dialog.dispose());

        final JButton saveButton = new JButton(localization.text("session.rename.save"));
        saveButton.setName("turboism-acp.rename-session.save");
        AcpThemeControls.styleButton(saveButton, AcpThemeControls.ButtonVariant.PRIMARY);
        final Runnable submit = () -> {
            final String normalized = ConversationHistory.normalizeTitle(input.getText());
            if (normalized.isEmpty()) {
                errorLabel.setText(localization.text("session.rename.empty"));
                input.requestFocusInWindow();
                return;
            }
            dialog.dispose();
            onConfirm.accept(normalized);
        };
        saveButton.addActionListener(ignored -> submit.run());
        input.addActionListener(ignored -> submit.run());

        final JPanel footer = new JPanel(new BorderLayout(0, 8));
        footer.add(errorLabel, BorderLayout.NORTH);
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 8, 0));
        buttons.add(cancelButton);
        buttons.add(saveButton);
        footer.add(buttons, BorderLayout.SOUTH);
        body.add(footer, BorderLayout.SOUTH);

        shell.add(body, BorderLayout.CENTER);
        dialog.setContentPane(AcpWindowShadow.install(dialog, shell));
        dialog.getRootPane().setDefaultButton(saveButton);
        SwingDialogShortcuts.installEscapeToDispose(dialog);
        themeTreeApplier.accept(dialog.getContentPane());
        errorLabel.setForeground(AcpChatTheme.error());
        dialog.pack();
        if (owner != null) dialog.setLocationRelativeTo(owner);
        input.selectAll();
        return dialog;
    }

    /**
     * Creates a modal confirmation dialog for deleting a session.
     *
     * @param owner parent window
     * @param localization plugin localization bundle
     * @param item session item to delete
     * @param themeTreeApplier callback applying the active theme to the dialog subtree
     * @param onConfirm callback invoked when deletion is confirmed
     * @return configured modal dialog
     */
    public static JDialog createDeleteSessionDialog(
            final Window owner,
            final PluginLocalization localization,
            final AcpSessionItem item,
            final Consumer<Component> themeTreeApplier,
            final Runnable onConfirm) {
        final String title = localization.text("session.delete.confirm.title");
        final JDialog dialog = new JDialog(owner, title, Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setName("turboism-acp.delete-session-dialog");
        dialog.getAccessibleContext().setAccessibleName(title);
        dialog.setUndecorated(true);
        dialog.setResizable(false);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);

        final JPanel shell = new JPanel(new BorderLayout());
        shell.add(AcpTitleBar.dialogHeader(dialog, localization), BorderLayout.NORTH);

        final JPanel body = new JPanel(new BorderLayout(0, 12));
        body.setBorder(BorderFactory.createEmptyBorder(8, 16, 16, 16));

        final JPanel content = new JPanel();
        content.setLayout(new BoxLayout(content, BoxLayout.Y_AXIS));
        final String messageText = localization.format("session.delete.confirm.message", item.label());
        content.add(createDialogMessageArea(messageText, "turboism-acp.delete-session.message", false));
        if (item.pinned()) {
            content.add(Box.createVerticalStrut(8));
            final String pinnedWarning = localization.text("session.delete.confirm.pinned-warning");
            content.add(createDialogMessageArea(pinnedWarning, "turboism-acp.delete-session.pinned-warning", true));
        }
        body.add(content, BorderLayout.CENTER);

        final String cancelText = localization.text("session.delete.confirm.cancel");
        final JButton cancelButton = new JButton(cancelText);
        cancelButton.setName("turboism-acp.delete-session.cancel");
        cancelButton.getAccessibleContext().setAccessibleName(cancelText);
        AcpThemeControls.styleButton(cancelButton, AcpThemeControls.ButtonVariant.SECONDARY);
        cancelButton.addActionListener(ignored -> dialog.dispose());

        final String confirmText = localization.text("session.delete.confirm.action");
        final JButton confirmButton = new JButton(confirmText);
        confirmButton.setName("turboism-acp.delete-session.confirm");
        confirmButton.getAccessibleContext().setAccessibleName(confirmText);
        AcpThemeControls.styleButton(confirmButton, AcpThemeControls.ButtonVariant.PRIMARY);
        confirmButton.addActionListener(ignored -> {
            dialog.dispose();
            onConfirm.run();
        });

        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 8, 0));
        buttons.add(cancelButton);
        buttons.add(confirmButton);
        body.add(buttons, BorderLayout.SOUTH);

        shell.add(body, BorderLayout.CENTER);
        dialog.setContentPane(AcpWindowShadow.install(dialog, shell));
        installSafeConfirmDefaults(dialog, cancelButton);
        themeTreeApplier.accept(dialog.getContentPane());
        dialog.pack();
        if (owner != null) dialog.setLocationRelativeTo(owner);
        return dialog;
    }

    /**
     * Creates a modal confirmation dialog before overwriting an existing Markdown export file.
     *
     * @param owner parent window
     * @param localization plugin localization bundle
     * @param fileName destination file name
     * @param themeTreeApplier callback applying the active theme to the dialog subtree
     * @param onConfirm callback invoked when overwrite is confirmed
     * @return configured modal dialog
     */
    public static JDialog createExportOverwriteDialog(
            final Window owner,
            final PluginLocalization localization,
            final String fileName,
            final Consumer<Component> themeTreeApplier,
            final Runnable onConfirm) {
        final String title = localization.text("session.export-markdown.overwrite.title");
        final JDialog dialog = new JDialog(owner, title, Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setName("turboism-acp.export-overwrite-dialog");
        dialog.getAccessibleContext().setAccessibleName(title);
        dialog.setUndecorated(true);
        dialog.setResizable(false);
        dialog.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);

        final JPanel shell = new JPanel(new BorderLayout());
        shell.add(AcpTitleBar.dialogHeader(dialog, localization), BorderLayout.NORTH);

        final JPanel body = new JPanel(new BorderLayout(0, 12));
        body.setBorder(BorderFactory.createEmptyBorder(8, 16, 16, 16));

        final String messageText = localization.format("session.export-markdown.overwrite.message", fileName);
        body.add(
                createDialogMessageArea(messageText, "turboism-acp.export-overwrite.message", false),
                BorderLayout.CENTER);

        final String cancelText = localization.text("session.export-markdown.overwrite.cancel");
        final JButton cancelButton = new JButton(cancelText);
        cancelButton.setName("turboism-acp.export-overwrite.cancel");
        cancelButton.getAccessibleContext().setAccessibleName(cancelText);
        AcpThemeControls.styleButton(cancelButton, AcpThemeControls.ButtonVariant.SECONDARY);
        cancelButton.addActionListener(ignored -> dialog.dispose());

        final String confirmText = localization.text("session.export-markdown.overwrite.confirm");
        final JButton confirmButton = new JButton(confirmText);
        confirmButton.setName("turboism-acp.export-overwrite.confirm");
        confirmButton.getAccessibleContext().setAccessibleName(confirmText);
        AcpThemeControls.styleButton(confirmButton, AcpThemeControls.ButtonVariant.PRIMARY);
        confirmButton.addActionListener(ignored -> {
            dialog.dispose();
            onConfirm.run();
        });

        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING, 8, 0));
        buttons.add(cancelButton);
        buttons.add(confirmButton);
        body.add(buttons, BorderLayout.SOUTH);

        shell.add(body, BorderLayout.CENTER);
        dialog.setContentPane(AcpWindowShadow.install(dialog, shell));
        installSafeConfirmDefaults(dialog, cancelButton);
        themeTreeApplier.accept(dialog.getContentPane());
        dialog.pack();
        if (owner != null) dialog.setLocationRelativeTo(owner);
        return dialog;
    }

    private static JTextArea createDialogMessageArea(final String text, final String name, final boolean errorTone) {
        final JTextArea area = errorTone
                ? new JTextArea(text) {
                    @Override
                    public Color getForeground() {
                        return AcpChatTheme.error();
                    }
                }
                : new JTextArea(text);
        area.setName(name);
        area.getAccessibleContext().setAccessibleName(text);
        area.setEditable(false);
        area.setFocusable(false);
        area.setOpaque(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBorder(null);
        final Font baseFont = new JLabel().getFont();
        area.setFont(errorTone ? baseFont.deriveFont(Font.BOLD) : baseFont);
        area.setAlignmentX(Component.LEFT_ALIGNMENT);
        final int targetWidth = 380;
        area.setSize(new Dimension(targetWidth, Short.MAX_VALUE));
        final Dimension preferred = area.getPreferredSize();
        final Dimension fixed = new Dimension(targetWidth, Math.max(1, preferred.height));
        area.setPreferredSize(fixed);
        area.setMaximumSize(fixed);
        return area;
    }

    private static void installSafeConfirmDefaults(final JDialog dialog, final JButton cancelButton) {
        dialog.getRootPane().setDefaultButton(cancelButton);
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(final WindowEvent event) {
                cancelButton.requestFocusInWindow();
            }
        });
        SwingDialogShortcuts.installEscapeToDispose(dialog);
    }

    /**
     * Exports a session as Markdown and copies it to the system clipboard.
     *
     * @param sessionId session identifier to export
     * @param acceptingEvents supplier reporting whether UI callbacks are still active
     * @param localization plugin localization bundle
     * @param exporter asynchronous Markdown exporter
     * @param statusSink consumer receiving localized status feedback
     */
    public static void copyMarkdown(
            final String sessionId,
            final BooleanSupplier acceptingEvents,
            final PluginLocalization localization,
            final BiConsumer<String, Consumer<AcpMarkdownExporter.ExportedMarkdown>> exporter,
            final Consumer<String> statusSink) {
        exporter.accept(sessionId, exported -> {
            if (!acceptingEvents.getAsBoolean()) return;
            if (exported == null || exported.markdown().isBlank()) {
                statusSink.accept(localization.text("session.export.empty"));
                return;
            }
            try {
                Toolkit.getDefaultToolkit()
                        .getSystemClipboard()
                        .setContents(new StringSelection(exported.markdown()), null);
                statusSink.accept(localization.text("session.copy-markdown.success"));
            } catch (HeadlessException | IllegalStateException | SecurityException failure) {
                statusSink.accept(
                        localization.format("session.copy-markdown.failed", AcpClient.failureDetails(failure)));
            }
        });
    }

    /**
     * Prompts for a destination file and writes exported session Markdown asynchronously.
     *
     * @param owner parent window for the file chooser
     * @param sessionId session identifier to export
     * @param acceptingEvents supplier reporting whether UI callbacks are still active
     * @param localization plugin localization bundle
     * @param exporter asynchronous Markdown exporter
     * @param confirmOverwrite predicate confirming overwrite of an existing file
     * @param statusSink consumer receiving localized status feedback
     */
    public static void exportMarkdownFile(
            final Window owner,
            final String sessionId,
            final BooleanSupplier acceptingEvents,
            final PluginLocalization localization,
            final BiConsumer<String, Consumer<AcpMarkdownExporter.ExportedMarkdown>> exporter,
            final Predicate<Path> confirmOverwrite,
            final Consumer<String> statusSink) {
        exporter.accept(sessionId, exported -> {
            if (!acceptingEvents.getAsBoolean()) return;
            if (exported == null || exported.markdown().isBlank()) {
                statusSink.accept(localization.text("session.export.empty"));
                return;
            }
            final JFileChooser chooser = new JFileChooser();
            chooser.setSelectedFile(new File(exported.suggestedFileName()));
            chooser.setFileFilter(
                    new FileNameExtensionFilter(localization.text("session.export-markdown.filter"), "md", "markdown"));
            if (chooser.showSaveDialog(owner) != JFileChooser.APPROVE_OPTION) return;
            final Path target = AcpMarkdownExporter.ensureMarkdownExtension(
                    chooser.getSelectedFile().toPath());
            writeMarkdownToPath(
                    target, exported.markdown(), acceptingEvents, localization, confirmOverwrite, statusSink);
        });
    }

    /**
     * Writes exported Markdown text to a target path on a background Swing worker.
     *
     * @param target destination file path
     * @param markdown Markdown content to write
     * @param acceptingEvents supplier reporting whether UI callbacks are still active
     * @param localization plugin localization bundle
     * @param confirmOverwrite predicate confirming overwrite when the file exists
     * @param statusSink consumer receiving localized status feedback
     */
    public static void writeMarkdownToPath(
            final Path target,
            final String markdown,
            final BooleanSupplier acceptingEvents,
            final PluginLocalization localization,
            final Predicate<Path> confirmOverwrite,
            final Consumer<String> statusSink) {
        new SwingWorker<Boolean, Void>() {
            @Override
            protected Boolean doInBackground() {
                return Files.exists(target, LinkOption.NOFOLLOW_LINKS);
            }

            @Override
            protected void done() {
                if (!acceptingEvents.getAsBoolean()) return;
                final boolean exists;
                try {
                    exists = get();
                } catch (Exception failure) {
                    final Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                    statusSink.accept(
                            localization.format("session.export-markdown.failed", AcpClient.failureDetails(cause)));
                    return;
                }
                if (exists) {
                    final boolean approved = confirmOverwrite.test(target);
                    if (!acceptingEvents.getAsBoolean()) return;
                    if (!approved) {
                        statusSink.accept(localization.text("session.export-markdown.cancelled"));
                        return;
                    }
                }
                writeMarkdownFileOnWorker(target, markdown, acceptingEvents, localization, statusSink);
            }
        }.execute();
    }

    private static void writeMarkdownFileOnWorker(
            final Path target,
            final String markdown,
            final BooleanSupplier acceptingEvents,
            final PluginLocalization localization,
            final Consumer<String> statusSink) {
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                Files.writeString(target, markdown, StandardCharsets.UTF_8);
                return null;
            }

            @Override
            protected void done() {
                if (!acceptingEvents.getAsBoolean()) return;
                try {
                    get();
                    statusSink.accept(localization.format(
                            "session.export-markdown.success",
                            target.getFileName() == null
                                    ? target.toString()
                                    : target.getFileName().toString()));
                } catch (Exception failure) {
                    final Throwable cause = failure.getCause() == null ? failure : failure.getCause();
                    statusSink.accept(
                            localization.format("session.export-markdown.failed", AcpClient.failureDetails(cause)));
                }
            }
        }.execute();
    }
}
