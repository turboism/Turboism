package dev.turboism.plugin.acp.ui;

import dev.turboism.plugin.acp.support.AcpPluginSettings;
import dev.turboism.plugin.acp.support.AcpQuickCommand;
import dev.turboism.plugin.acp.support.AcpSlashCommandSupport;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Cross-package type {@code AcpQuickCommands}. */
public final class AcpQuickCommands {
    static final String TITLE = "quick.title";
    static final String BUTTON_NAME = "turboism-acp.quick-commands";
    static final String SEARCH_FIELD_NAME = "turboism-acp.quick-commands.search";
    static final String INSERT = "quick.insert";
    private static final String ADD = "quick.add";
    private static final String EDIT = "quick.edit";
    private static final int FIRST_COMMAND = 0;
    private static final String CANCEL = "question.cancel";
    private static final String REMOVE = "quick.remove";
    private static final String CONFIRM = "quick.confirm";
    private static final String SEND = "button.send";
    private static final String SAVE = "quick.save";
    private static final String NAME = "quick.name";
    private static final String PROMPT = "quick.prompt";
    private static final String INVALID = "quick.invalid";
    private static final String UNAVAILABLE = "quick.unavailable";
    private static final String SEARCH_PLACEHOLDER = "quick.search.placeholder";
    private static final String SEARCH_EMPTY = "quick.search.empty";
    private static final String FAILED = "status.settings-save-failed";
    private static final String EMPTY = "";
    private static final String DISABLE_HTML = "html.disable";
    private static final int GAP = 8;
    private static final int PADDING = 14;
    private static final int PREVIEW_ROWS = 3;
    private static final int NO_MODIFIERS = 0;
    private static final int FLUSH = 0;
    private static final Dimension SIZE = new Dimension(560, 640);

    /**
     * Handles encode.
     *
     * @param commands the commands
     * @return the result
     */
    public static String encode(final List<AcpQuickCommand> commands) {
        return AcpQuickCommand.encode(commands);
    }

    /**
     * Handles decode.
     *
     * @param value the value
     * @return the result
     */
    public static List<AcpQuickCommand> decode(final String value) {
        return AcpQuickCommand.decode(value);
    }

    private final PluginLocalization language;
    private final AcpPluginSettings settings;
    private final Function<String, String> send;
    private final Consumer<String> insert;
    private final Runnable onCatalogChanged;
    private final Font messageFont;
    private final JDialog dialog;
    private final JPanel shell = new JPanel(new BorderLayout()) {
        @Override
        public void updateUI() {
            super.updateUI();
            if (isDisplayable()) javax.swing.SwingUtilities.invokeLater(AcpQuickCommands.this::refreshTheme);
        }
    };
    private final JPanel page = new JPanel(new BorderLayout(GAP, GAP));
    private final JLabel status = new JLabel();
    private List<AcpQuickCommand> commands;
    private String searchQuery = EMPTY;

    static void show(
            final Frame owner,
            final PluginLocalization language,
            final AcpPluginSettings settings,
            final Font messageFont,
            final Predicate<String> send) {
        show(
                owner,
                language,
                settings,
                messageFont,
                text -> send.test(text) ? null : UNAVAILABLE,
                text -> {},
                () -> {});
    }

    static void show(
            final Frame owner,
            final PluginLocalization language,
            final AcpPluginSettings settings,
            final Font messageFont,
            final Function<String, String> send,
            final Consumer<String> insert,
            final Runnable onCatalogChanged) {
        final JDialog dialog = TurboismWindowFactory.dialog(owner, language.text(TITLE), true);
        if (dialog == null) return;
        try {
            configureDialog(dialog, owner, language, settings, messageFont, send, insert, onCatalogChanged);
            dialog.setVisible(true);
        } finally {
            dialog.dispose();
        }
    }

    static AcpQuickCommands configureDialog(
            final JDialog dialog,
            final Frame owner,
            final PluginLocalization language,
            final AcpPluginSettings settings,
            final Font messageFont,
            final Function<String, String> send,
            final Consumer<String> insert,
            final Runnable onCatalogChanged) {
        dialog.setUndecorated(true);
        dialog.getRootPane().setWindowDecorationStyle(javax.swing.JRootPane.NONE);
        dialog.setResizable(false);
        final AcpQuickCommands view =
                new AcpQuickCommands(dialog, language, settings, messageFont, send, insert, onCatalogChanged);
        view.list();
        dialog.getRootPane()
                .registerKeyboardAction(
                        event -> dialog.dispose(),
                        KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, NO_MODIFIERS),
                        JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.setSize(
                Math.min(Math.max(owner.getWidth(), SIZE.width), SIZE.width),
                Math.min(Math.max(owner.getHeight(), SIZE.height), SIZE.height));
        dialog.setLocationRelativeTo(owner);
        return view;
    }

    private AcpQuickCommands(
            final JDialog dialog,
            final PluginLocalization language,
            final AcpPluginSettings settings,
            final Font messageFont,
            final Function<String, String> send,
            final Consumer<String> insert,
            final Runnable onCatalogChanged) {
        this.dialog = dialog;
        this.language = language;
        this.settings = settings;
        this.send = send;
        this.insert = insert;
        this.onCatalogChanged = onCatalogChanged;
        this.messageFont = messageFont;
        commands = settings.quickCommands();
        shell.add(AcpTitleBar.dialogHeader(dialog, language), BorderLayout.NORTH);
        page.setBorder(BorderFactory.createEmptyBorder(FLUSH, PADDING, GAP, PADDING));
        shell.add(page, BorderLayout.CENTER);
        dialog.setContentPane(AcpWindowShadow.install(dialog, shell));
    }

    private void list() {
        final String placeholder = language.text(SEARCH_PLACEHOLDER);
        final JTextField searchField = new AcpComposerPanel.PromptSearchField(placeholder);
        searchField.setName(SEARCH_FIELD_NAME);
        searchField.setText(searchQuery);
        searchField.setToolTipText(placeholder);
        searchField.getAccessibleContext().setAccessibleName(placeholder);
        AcpThemeControls.styleTextField(searchField);

        final JPanel rows = new JPanel();
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        populateCards(rows, searchQuery);

        searchField.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent event) {
                applyFilter(searchField, rows);
            }

            @Override
            public void removeUpdate(final DocumentEvent event) {
                applyFilter(searchField, rows);
            }

            @Override
            public void changedUpdate(final DocumentEvent event) {
                applyFilter(searchField, rows);
            }
        });

        final JScrollPane listScroll = scroll(rows);
        listScroll.setBorder(BorderFactory.createEmptyBorder());
        final JPanel container = new JPanel(new BorderLayout(GAP, GAP));
        container.setOpaque(false);
        container.add(searchField, BorderLayout.NORTH);
        container.add(listScroll, BorderLayout.CENTER);

        final JButton add = button(ADD, true);
        add.addActionListener(event -> edit(commands.size()));
        page(container, actions(add));
    }

    private void applyFilter(final JTextField searchField, final JPanel rows) {
        searchQuery = searchField.getText();
        populateCards(rows, searchQuery);
        AcpThemeControls.applyThemeTree(rows);
        rows.revalidate();
        rows.repaint();
    }

    private void populateCards(final JPanel rows, final String rawQuery) {
        rows.removeAll();
        final String query = rawQuery == null ? EMPTY : rawQuery.strip();
        int visibleCount = 0;
        for (int index = FIRST_COMMAND; index < commands.size(); index++) {
            final int position = index;
            final AcpQuickCommand command = commands.get(position);
            final String label = command.label(language);
            final String body = command.body(language);
            if (!query.isEmpty() && AcpSlashCommandSupport.matchRank(query, label, command.name(), body) < 0) {
                continue;
            }
            if (visibleCount > FIRST_COMMAND) rows.add(javax.swing.Box.createVerticalStrut(GAP));
            visibleCount++;
            final JPanel card = new AcpChatLayoutBuilder.PaperPanel(new BorderLayout(GAP, GAP));
            card.setBorder(BorderFactory.createEmptyBorder(GAP, PADDING, GAP, PADDING));
            final JLabel title = new JLabel();
            title.putClientProperty(DISABLE_HTML, true);
            title.setText(label);
            title.setFont(messageFont.deriveFont(Font.BOLD));
            title.setToolTipText(label);
            final JPanel header = new JPanel(new BorderLayout());
            header.setOpaque(false);
            header.add(title, BorderLayout.CENTER);
            final JButton edit = button(EDIT, false);
            edit.addActionListener(event -> edit(position));
            final JButton remove = button(REMOVE, false);
            remove.addActionListener(event -> {
                if (remove.getText().equals(language.text(CONFIRM))) {
                    final List<AcpQuickCommand> next = new ArrayList<>(commands);
                    next.remove(position);
                    save(next);
                } else {
                    remove.setText(language.text(CONFIRM));
                }
            });
            final JButton insertButton = button(INSERT, false);
            insertButton.addActionListener(event -> {
                insert.accept(body);
                dialog.dispose();
            });
            final JButton run = button(SEND, true);
            run.addActionListener(event -> {
                final String failureKey = send.apply(body);
                if (failureKey == null) dialog.dispose();
                else status.setText(language.text(failureKey));
            });
            header.add(actions(edit, remove, insertButton, run), BorderLayout.EAST);
            card.add(header, BorderLayout.NORTH);
            final JTextArea preview = area(body);
            preview.setEditable(false);
            preview.setRows(PREVIEW_ROWS);
            card.add(textScroll(preview), BorderLayout.CENTER);
            rows.add(card);
        }
        if (visibleCount == 0 && !query.isEmpty()) {
            final JLabel empty = new JLabel(language.text(SEARCH_EMPTY));
            empty.putClientProperty(DISABLE_HTML, true);
            empty.setForeground(AcpChatTheme.secondaryInk());
            empty.setBorder(BorderFactory.createEmptyBorder(PADDING, PADDING, PADDING, PADDING));
            rows.add(empty);
        }
    }

    private void edit(final int position) {
        final boolean adding = position == commands.size();
        final String originalTitle = adding ? EMPTY : commands.get(position).label(language);
        final String originalBody = adding ? EMPTY : commands.get(position).body(language);
        final JTextField name = new JTextField(originalTitle);
        AcpThemeControls.styleTextField(name);
        final JTextArea body = area(originalBody);
        final JPanel form = new AcpChatLayoutBuilder.PaperPanel(new BorderLayout(GAP, PADDING));
        form.setBorder(BorderFactory.createEmptyBorder(PADDING, PADDING, PADDING, PADDING));
        final JPanel fields = new JPanel(new BorderLayout(GAP, GAP));
        fields.setOpaque(false);
        fields.add(fieldLabel(NAME, name), BorderLayout.NORTH);
        fields.add(name, BorderLayout.CENTER);
        fields.add(fieldLabel(PROMPT, body), BorderLayout.SOUTH);
        form.add(fields, BorderLayout.NORTH);
        final AcpComposerPanel composer = new AcpComposerPanel();
        composer.setLayout(new BorderLayout());
        composer.setBorder(BorderFactory.createEmptyBorder(PADDING, PADDING, PADDING, PADDING));
        composer.add(textScroll(body), BorderLayout.CENTER);
        form.add(composer, BorderLayout.CENTER);
        final JButton cancel = button(CANCEL, false);
        cancel.addActionListener(event -> list());
        final JButton save = button(SAVE, true);
        save.addActionListener(event -> {
            if (name.getText().isBlank() || body.getText().isBlank()) {
                status.setText(language.text(INVALID));
                return;
            }
            final AcpQuickCommand updated =
                    new AcpQuickCommand(name.getText().strip(), body.getText().strip());
            if (updated.name().equals(originalTitle) && updated.prompt().equals(originalBody)) {
                list();
                return;
            }
            final List<AcpQuickCommand> next = new ArrayList<>(commands);
            if (adding) next.add(updated);
            else next.set(position, updated);
            save(next);
        });
        page(form, actions(cancel, save));
        name.selectAll();
        name.requestFocusInWindow();
    }

    private void save(final List<AcpQuickCommand> next) {
        if (!settings.saveQuickCommands(next)) {
            status.setText(language.text(FAILED));
            return;
        }
        commands = next;
        onCatalogChanged.run();
        list();
    }

    private JLabel fieldLabel(final String key, final JComponent field) {
        final JLabel label = new JLabel(language.text(key));
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        label.setLabelFor(field);
        return label;
    }

    private void page(final JComponent content, final JPanel actions) {
        page.removeAll();
        status.setText(EMPTY);
        final JPanel footer = new JPanel(new BorderLayout(GAP, GAP));
        footer.add(status, BorderLayout.CENTER);
        footer.add(actions, BorderLayout.EAST);
        page.add(content, BorderLayout.CENTER);
        page.add(footer, BorderLayout.SOUTH);
        refreshTheme();
    }

    private void refreshTheme() {
        AcpThemeControls.applyThemeTree(shell);
        AcpWindowThemeSupport.tintPanels(shell, AcpChatTheme.workspace());
        dialog.revalidate();
        dialog.repaint();
    }

    private JButton button(final String key, final boolean primary) {
        final JButton button = new JButton(language.text(key));
        AcpThemeControls.styleButton(
                button,
                !primary
                        ? AcpThemeControls.ButtonVariant.GHOST
                        : SEND.equals(key)
                                ? AcpThemeControls.ButtonVariant.TINTED
                                : AcpThemeControls.ButtonVariant.ACCENT);
        if (ADD.equals(key)) button.setIcon(AcpIcons.compactIcon(AcpIcons.Kind.ATTACH));
        return button;
    }

    private static JPanel actions(final JButton... buttons) {
        final JPanel panel = new JPanel(new FlowLayout(FlowLayout.TRAILING, GAP, FLUSH));
        panel.setOpaque(false);
        for (final JButton button : buttons) panel.add(button);
        return panel;
    }

    private JTextArea area(final String value) {
        final JTextArea area = new AcpComposerPanel.PromptArea();
        area.setColumns(FLUSH);
        area.setText(value);
        area.setFont(messageFont);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        return area;
    }

    private static JScrollPane textScroll(final JTextArea area) {
        final JScrollPane scroll = scroll(area);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        area.setOpaque(false);
        return scroll;
    }

    private static JScrollPane scroll(final JComponent content) {
        final JScrollPane scroll = new JScrollPane(content);
        AcpThemeControls.configureScrollPane(scroll, true);
        return scroll;
    }
}
