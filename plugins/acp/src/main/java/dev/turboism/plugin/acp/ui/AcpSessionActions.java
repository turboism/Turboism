package dev.turboism.plugin.acp.ui;

import dev.turboism.plugin.acp.protocol.AcpClient;
import dev.turboism.plugin.acp.session.ConversationHistory;
import dev.turboism.plugin.acp.support.AcpMarkdownExporter;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.FlowLayout;
import java.awt.HeadlessException;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JMenuItem;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.SwingWorker;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Coordinates ACP session sidebar search wiring, context menu actions, themed rename dialog, and
 * Markdown copy/export workflows outside {@link AcpChatWindow}.
 */
final class AcpSessionActions {
    private AcpSessionActions() {}

    static void bindSidebarControls(
            final JTextField sessionSearch,
            final AcpAnimatedSessionList sessionList,
            final Runnable onFilterChanged,
            final BooleanSupplier canRename,
            final Consumer<AcpChatWindow.SessionItem> onRenameSelected) {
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
                final AcpChatWindow.SessionItem selected = sessionList.getSelectedValue();
                if (selected != null) onRenameSelected.accept(selected);
            }
        });
    }

    static boolean matchesFilter(final AcpChatWindow.SessionItem item, final String normalizedQuery) {
        if (normalizedQuery == null || normalizedQuery.isEmpty()) return true;
        if (item.label().toLowerCase(Locale.ROOT).contains(normalizedQuery)) return true;
        return !item.model().isBlank() && item.model().toLowerCase(Locale.ROOT).contains(normalizedQuery);
    }

    static void configureSearchComponents(
            final JTextField sessionSearch, final JLabel sessionEmptyState, final PluginLocalization localization) {
        sessionSearch.setName("turboism-acp.session-search");
        final String placeholder = localization.text("session.search.placeholder");
        sessionSearch.setToolTipText(placeholder);
        sessionSearch.getAccessibleContext().setAccessibleName(placeholder);
        sessionEmptyState.setName("turboism-acp.session-search-empty");
        sessionEmptyState.setText(localization.text("session.search.empty"));
        sessionEmptyState.setHorizontalAlignment(javax.swing.SwingConstants.CENTER);
        sessionEmptyState.setVerticalAlignment(javax.swing.SwingConstants.TOP);
        sessionEmptyState.setBorder(BorderFactory.createEmptyBorder(24, 12, 12, 12));
    }

    static JPanel buildSidebarPanel(
            final JPanel sessionHeader,
            final JTextField sessionSearch,
            final AcpAnimatedSessionList sessionList,
            final JLabel sessionEmptyState,
            final java.awt.CardLayout sessionListCards,
            final JPanel sessionListContainer,
            final String listCard,
            final String emptyCard,
            final int sessionPadding) {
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
        sessionListContainer.add(sessionScroll, listCard);
        sessionListContainer.add(sessionEmptyState, emptyCard);
        sessionListCards.show(sessionListContainer, listCard);
        sessionPanel.add(sessionListContainer, BorderLayout.CENTER);
        return sessionPanel;
    }

    static void applyFilter(
            final JTextField sessionSearch,
            final AcpAnimatedSessionList sessionList,
            final java.util.List<AcpChatWindow.SessionItem> allSessions,
            final javax.swing.DefaultListModel<AcpChatWindow.SessionItem> sessions,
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
        AcpChatWindow.SessionItem selected = null;
        for (AcpChatWindow.SessionItem item : allSessions) {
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

    static JPopupMenu buildContextMenu(
            final PluginLocalization localization,
            final AcpChatWindow.SessionItem item,
            final boolean mutable,
            final boolean prompting,
            final Consumer<AcpChatWindow.SessionItem> onRename,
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

    static void showExportPopup(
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

    static JDialog createRenameDialog(
            final Window owner,
            final PluginLocalization localization,
            final AcpChatWindow.SessionItem item,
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
        dialog.getRootPane()
                .registerKeyboardAction(
                        ignored -> dialog.dispose(),
                        KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                        JComponent.WHEN_IN_FOCUSED_WINDOW);
        themeTreeApplier.accept(dialog.getContentPane());
        errorLabel.setForeground(AcpChatTheme.error());
        dialog.pack();
        if (owner != null) dialog.setLocationRelativeTo(owner);
        input.selectAll();
        return dialog;
    }

    static void copyMarkdown(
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

    static void exportMarkdownFile(
            final Window owner,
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
            final JFileChooser chooser = new JFileChooser();
            chooser.setSelectedFile(new File(exported.suggestedFileName()));
            chooser.setFileFilter(
                    new FileNameExtensionFilter(localization.text("session.export-markdown.filter"), "md", "markdown"));
            if (chooser.showSaveDialog(owner) != JFileChooser.APPROVE_OPTION) return;
            final Path target = AcpMarkdownExporter.ensureMarkdownExtension(
                    chooser.getSelectedFile().toPath());
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() throws Exception {
                    Files.writeString(target, exported.markdown(), StandardCharsets.UTF_8);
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
        });
    }
}
