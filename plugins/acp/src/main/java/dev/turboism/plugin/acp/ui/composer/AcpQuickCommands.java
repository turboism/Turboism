package dev.turboism.plugin.acp.ui.composer;

import dev.turboism.plugin.acp.support.AcpPluginSettings;
import dev.turboism.plugin.acp.support.AcpQuickCommand;
import dev.turboism.plugin.acp.support.AcpSlashCommandSupport;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.plugin.acp.ui.theme.AcpIcons;
import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/** Quick-command management panel for searching, editing, inserting, and sending saved prompts. */
public final class AcpQuickCommands {
    /** Localization key for the quick-commands view title. */
    public static final String TITLE = "quick.title";
    /** Swing component name for the quick-commands toolbar button. */
    public static final String BUTTON_NAME = "turboism-acp.quick-commands";
    /** Swing component name for the quick-commands search field. */
    public static final String SEARCH_FIELD_NAME = "turboism-acp.quick-commands.search";
    /** Swing component name for the quick-commands back button. */
    public static final String BACK_BUTTON_NAME = "turboism-acp.quick-commands.back";
    /** Swing component name for the quick-commands page container. */
    public static final String VIEW_NAME = "turboism-acp.quick-commands.page";
    /** Swing component name for the quick-commands add button. */
    public static final String ADD_BUTTON_NAME = "turboism-acp.quick-commands.add";
    /** Swing component name for the quick-commands edit cancel button. */
    public static final String CANCEL_BUTTON_NAME = "turboism-acp.quick-commands.cancel";
    /** Swing component name for the quick-commands edit save button. */
    public static final String SAVE_BUTTON_NAME = "turboism-acp.quick-commands.save";
    /** Swing component name for the quick-commands edit name field. */
    public static final String NAME_FIELD_NAME = "turboism-acp.quick-commands.name";
    /** Swing component name for the quick-commands edit prompt body field. */
    public static final String BODY_FIELD_NAME = "turboism-acp.quick-commands.body";
    /** Swing component name for the quick-commands empty-list guidance label. */
    public static final String EMPTY_STATE_LABEL_NAME = "turboism-acp.quick-commands.empty";
    /** Localization key for the insert-prompt action label. */
    public static final String INSERT = "quick.insert";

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
    private static final String SEARCH_PLACEHOLDER = "quick.search.placeholder";
    private static final String SEARCH_EMPTY = "quick.search.empty";
    private static final String LIST_EMPTY = "quick.empty";
    private static final String ESCAPE_ACTION_KEY = "turboism-acp.quick-commands.escape";
    private static final String FAILED = "status.settings-save-failed";
    private static final String EMPTY = "";
    private static final String DISABLE_HTML = "html.disable";
    private static final int GAP = 8;
    private static final int PADDING = 14;
    private static final int PREVIEW_ROWS = 3;
    private static final int FLUSH = 0;
    private static final String BACK = "quick.back";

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
    private final Runnable onBack;
    private final BooleanSupplier confirmDiscard;
    private final Font messageFont;
    private final JPanel shell = new JPanel(new BorderLayout()) {
        @Override
        public void updateUI() {
            super.updateUI();
            if (isDisplayable()) javax.swing.SwingUtilities.invokeLater(AcpQuickCommands.this::refreshTheme);
        }
    };
    private final JPanel page = new JPanel(new BorderLayout(GAP, GAP));
    private final JLabel status = new JLabel();
    private JTextField searchField;
    private List<AcpQuickCommand> commands;
    private String searchQuery = EMPTY;
    private boolean editing;
    private JTextField editNameField;
    private JTextArea editBodyArea;
    private String editOriginalTitle = EMPTY;
    private String editOriginalBody = EMPTY;

    /**
     * Creates and populates a quick-commands management view.
     *
     * @param language plugin localization bundle
     * @param settings persistent ACP plugin settings
     * @param messageFont message font used for prompt editors
     * @param send callback sending a prompt directly and returning an optional error message
     * @param insert callback inserting a prompt into the composer
     * @param onCatalogChanged callback invoked after command catalog mutations
     * @param onBack callback invoked when navigating back to the chat view
     * @param confirmDiscard callback confirming whether unsaved edits may be discarded
     * @return initialized quick-commands view
     */
    public static AcpQuickCommands create(
            final PluginLocalization language,
            final AcpPluginSettings settings,
            final Font messageFont,
            final Function<String, String> send,
            final Consumer<String> insert,
            final Runnable onCatalogChanged,
            final Runnable onBack,
            final BooleanSupplier confirmDiscard) {
        final AcpQuickCommands view = new AcpQuickCommands(
                language, settings, messageFont, send, insert, onCatalogChanged, onBack, confirmDiscard);
        view.list();
        return view;
    }

    /**
     * Returns whether the quick-command editor currently has unsaved modifications.
     *
     * @return {@code true} when editing and the stripped title or prompt differs from its initial value
     */
    public boolean hasUnsavedEdits() {
        if (!editing || editNameField == null || editBodyArea == null) {
            return false;
        }
        return !editNameField.getText().strip().equals(editOriginalTitle.strip())
                || !editBodyArea.getText().strip().equals(editOriginalBody.strip());
    }

    /**
     * Returns the root Swing panel hosting the quick-commands view.
     *
     * @return root panel component
     */
    public JPanel component() {
        return shell;
    }

    /** Moves keyboard focus to the quick-commands search field when available. */
    public void focusSearch() {
        javax.swing.SwingUtilities.invokeLater(() -> {
            if (searchField != null) searchField.requestFocusInWindow();
        });
    }

    private AcpQuickCommands(
            final PluginLocalization language,
            final AcpPluginSettings settings,
            final Font messageFont,
            final Function<String, String> send,
            final Consumer<String> insert,
            final Runnable onCatalogChanged,
            final Runnable onBack,
            final BooleanSupplier confirmDiscard) {
        this.language = language;
        this.settings = settings;
        this.send = send;
        this.insert = insert;
        this.onCatalogChanged = onCatalogChanged;
        this.onBack = onBack;
        this.confirmDiscard = Objects.requireNonNull(confirmDiscard, "confirmDiscard");
        this.messageFont = messageFont;
        commands = settings.quickCommands();
        shell.setName(VIEW_NAME);
        shell.add(header(), BorderLayout.NORTH);
        page.setBorder(BorderFactory.createEmptyBorder(FLUSH, PADDING, GAP, PADDING));
        shell.add(page, BorderLayout.CENTER);
        bindEscapeShortcut();
    }

    private void bindEscapeShortcut() {
        shell.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), ESCAPE_ACTION_KEY);
        shell.getActionMap().put(ESCAPE_ACTION_KEY, new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                handleEscape();
            }
        });
    }

    private void handleEscape() {
        if (editing) {
            requestCancelEdit();
        } else {
            onBack.run();
        }
    }

    private void requestBack() {
        if (hasUnsavedEdits() && !confirmDiscard.getAsBoolean()) {
            return;
        }
        clearEditState();
        onBack.run();
    }

    private void requestCancelEdit() {
        if (hasUnsavedEdits() && !confirmDiscard.getAsBoolean()) {
            return;
        }
        list();
        focusSearch();
    }

    private void clearEditState() {
        editing = false;
        editNameField = null;
        editBodyArea = null;
        editOriginalTitle = EMPTY;
        editOriginalBody = EMPTY;
    }

    private JPanel header() {
        final JPanel header = new JPanel(new BorderLayout(GAP, FLUSH));
        header.setBorder(BorderFactory.createEmptyBorder(FLUSH, PADDING, FLUSH, PADDING));
        header.setPreferredSize(new Dimension(FLUSH, AcpTitleBar.HEIGHT));
        final JLabel heading = new JLabel(language.text(TITLE));
        heading.putClientProperty(DISABLE_HTML, true);
        heading.setFont(heading.getFont().deriveFont(Font.BOLD));
        final JButton back = button(BACK, false);
        back.setName(BACK_BUTTON_NAME);
        back.addActionListener(event -> requestBack());
        header.add(heading, BorderLayout.CENTER);
        header.add(back, BorderLayout.EAST);
        return header;
    }

    private void list() {
        clearEditState();
        final String placeholder = language.text(SEARCH_PLACEHOLDER);
        searchField = new AcpComposerPanel.PromptSearchField(placeholder);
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
        add.setName(ADD_BUTTON_NAME);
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
            final JPanel card =
                    new dev.turboism.plugin.acp.ui.theme.AcpUiPrimitives.PaperPanel(new BorderLayout(GAP, GAP));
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
                onBack.run();
            });
            final JButton run = button(SEND, true);
            run.addActionListener(event -> {
                final String failureKey = send.apply(body);
                if (failureKey == null) onBack.run();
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
        if (visibleCount == 0) {
            final JLabel empty = new JLabel(language.text(query.isEmpty() ? LIST_EMPTY : SEARCH_EMPTY));
            if (query.isEmpty()) empty.setName(EMPTY_STATE_LABEL_NAME);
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
        name.setName(NAME_FIELD_NAME);
        AcpThemeControls.styleTextField(name);
        final JTextArea body = area(originalBody);
        body.setName(BODY_FIELD_NAME);
        editing = true;
        editNameField = name;
        editBodyArea = body;
        editOriginalTitle = originalTitle;
        editOriginalBody = originalBody;
        final JPanel form =
                new dev.turboism.plugin.acp.ui.theme.AcpUiPrimitives.PaperPanel(new BorderLayout(GAP, PADDING));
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
        cancel.setName(CANCEL_BUTTON_NAME);
        cancel.addActionListener(event -> requestCancelEdit());
        final JButton save = button(SAVE, true);
        save.setName(SAVE_BUTTON_NAME);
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
        dev.turboism.plugin.acp.ui.theme.AcpUiPrimitives.tintPanels(shell, AcpChatTheme.workspace());
        shell.revalidate();
        shell.repaint();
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
