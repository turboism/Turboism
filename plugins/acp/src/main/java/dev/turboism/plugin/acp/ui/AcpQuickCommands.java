package dev.turboism.plugin.acp.ui;

import dev.turboism.plugin.acp.support.AcpPluginSettings;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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

/** Cross-package type {@code AcpQuickCommands}. */
public final class AcpQuickCommands {
    static final String TITLE = "quick.title";
    static final String BUTTON_NAME = "turboism-acp.quick-commands";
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
    private static final String FAILED = "status.settings-save-failed";
    private static final String NAME_FIELD = "name";
    private static final String PROMPT_FIELD = "prompt";
    private static final String BODY_SUFFIX = ".body";
    private static final String EMPTY = "";
    private static final String DISABLE_HTML = "html.disable";
    private static final int GAP = 8;
    private static final int PADDING = 14;
    private static final int PREVIEW_ROWS = 3;
    private static final int NO_MODIFIERS = 0;
    private static final int FLUSH = 0;
    private static final Dimension SIZE = new Dimension(560, 640);
    private static final List<Command> DEFAULTS = List.of(
            new Command("quick.model", null),
            new Command("quick.texture", null),
            new Command("quick.performance", null),
            new Command("quick.parameters", null),
            new Command("quick.plugin", null),
            new Command("quick.plugin.install", null),
            new Command("quick.plugin.submit", null));

    /** A null prompt keeps a built-in command in the current interface language. */
    public record Command(String name, String prompt) {
        String label(final PluginLocalization language) {
            return prompt == null ? language.text(name) : name;
        }

        String body(final PluginLocalization language) {
            return prompt == null ? language.text(name + BODY_SUFFIX) : prompt;
        }

        Object data() {
            return prompt == null ? name : Map.of(NAME_FIELD, name, PROMPT_FIELD, prompt);
        }
    }

    /**
     * Handles encode.
     *
     * @param commands the commands
     * @return the result
     */
    public static String encode(final List<Command> commands) {
        return Json.stringify(commands.stream().map(Command::data).toList());
    }

    /**
     * Handles decode.
     *
     * @param value the value
     * @return the result
     */
    public static List<Command> decode(final String value) {
        if (value == null || value.isBlank()) return DEFAULTS;
        final List<Command> commands = new ArrayList<>();
        try {
            for (final Object item : Json.parseArray(value)) {
                if (item instanceof String key) {
                    DEFAULTS.stream()
                            .filter(command -> command.name().equals(key))
                            .findFirst()
                            .ifPresent(commands::add);
                } else if (item instanceof Map<?, ?> fields
                        && fields.get(NAME_FIELD) instanceof String name
                        && !name.isBlank()
                        && fields.get(PROMPT_FIELD) instanceof String prompt
                        && !prompt.isBlank()) {
                    commands.add(new Command(name, prompt));
                }
            }
        } catch (IllegalArgumentException malformed) {
            return DEFAULTS;
        }
        return List.copyOf(commands);
    }

    private final PluginLocalization language;
    private final AcpPluginSettings settings;
    private final Predicate<String> send;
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
    private List<Command> commands;

    static void show(
            final Frame owner,
            final PluginLocalization language,
            final AcpPluginSettings settings,
            final Font messageFont,
            final Predicate<String> send) {
        final JDialog dialog = TurboismWindowFactory.dialog(owner, language.text(TITLE), true);
        if (dialog == null) return;
        try {
            dialog.setUndecorated(true);
            dialog.getRootPane().setWindowDecorationStyle(javax.swing.JRootPane.NONE);
            dialog.setResizable(false);
            new AcpQuickCommands(dialog, language, settings, messageFont, send).list();
            dialog.getRootPane()
                    .registerKeyboardAction(
                            event -> dialog.dispose(),
                            KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, NO_MODIFIERS),
                            JComponent.WHEN_IN_FOCUSED_WINDOW);
            dialog.setSize(Math.min(owner.getWidth(), SIZE.width), Math.min(owner.getHeight(), SIZE.height));
            dialog.setLocationRelativeTo(owner);
            dialog.setVisible(true);
        } finally {
            dialog.dispose();
        }
    }

    private AcpQuickCommands(
            final JDialog dialog,
            final PluginLocalization language,
            final AcpPluginSettings settings,
            final Font messageFont,
            final Predicate<String> send) {
        this.dialog = dialog;
        this.language = language;
        this.settings = settings;
        this.send = send;
        this.messageFont = messageFont;
        commands = settings.quickCommands();
        shell.add(AcpTitleBar.dialogHeader(dialog, language), BorderLayout.NORTH);
        page.setBorder(BorderFactory.createEmptyBorder(FLUSH, PADDING, GAP, PADDING));
        shell.add(page, BorderLayout.CENTER);
        dialog.setContentPane(AcpWindowShadow.install(dialog, shell));
    }

    private void list() {
        final JPanel rows = new JPanel();
        rows.setLayout(new BoxLayout(rows, BoxLayout.Y_AXIS));
        for (int index = FIRST_COMMAND; index < commands.size(); index++) {
            final int position = index;
            final Command command = commands.get(position);
            if (position > FIRST_COMMAND) rows.add(javax.swing.Box.createVerticalStrut(GAP));
            final JPanel card = AcpChatWindow.paperPanel(new BorderLayout(GAP, GAP));
            card.setBorder(BorderFactory.createEmptyBorder(GAP, PADDING, GAP, PADDING));
            final JLabel title = new JLabel();
            title.putClientProperty(DISABLE_HTML, true);
            title.setText(command.label(language));
            title.setFont(messageFont.deriveFont(Font.BOLD));
            title.setToolTipText(command.label(language));
            final JPanel header = new JPanel(new BorderLayout());
            header.setOpaque(false);
            header.add(title, BorderLayout.CENTER);
            final JButton edit = button(EDIT, false);
            edit.addActionListener(event -> edit(position));
            final JButton remove = button(REMOVE, false);
            remove.addActionListener(event -> {
                if (remove.getText().equals(language.text(CONFIRM))) {
                    final List<Command> next = new ArrayList<>(commands);
                    next.remove(position);
                    save(next);
                } else {
                    remove.setText(language.text(CONFIRM));
                }
            });
            final JButton run = button(SEND, true);
            run.addActionListener(event -> {
                if (send.test(command.body(language))) dialog.dispose();
                else status.setText(language.text(UNAVAILABLE));
            });
            header.add(actions(edit, remove, run), BorderLayout.EAST);
            card.add(header, BorderLayout.NORTH);
            final JTextArea preview = area(command.body(language));
            preview.setEditable(false);
            preview.setRows(PREVIEW_ROWS);
            card.add(textScroll(preview), BorderLayout.CENTER);
            rows.add(card);
        }
        final JButton add = button(ADD, true);
        add.addActionListener(event -> edit(commands.size()));
        final JScrollPane list = scroll(rows);
        list.setBorder(BorderFactory.createEmptyBorder());
        page(list, actions(add));
    }

    private void edit(final int position) {
        final boolean adding = position == commands.size();
        final String originalTitle = adding ? EMPTY : commands.get(position).label(language);
        final String originalBody = adding ? EMPTY : commands.get(position).body(language);
        final JTextField name = new JTextField(originalTitle);
        AcpThemeControls.styleTextField(name);
        final JTextArea body = area(originalBody);
        final JPanel form = AcpChatWindow.paperPanel(new BorderLayout(GAP, PADDING));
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
            final Command updated =
                    new Command(name.getText().strip(), body.getText().strip());
            if (updated.name().equals(originalTitle) && updated.prompt().equals(originalBody)) {
                list();
                return;
            }
            final List<Command> next = new ArrayList<>(commands);
            if (adding) next.add(updated);
            else next.set(position, updated);
            save(next);
        });
        page(form, actions(cancel, save));
        name.selectAll();
        name.requestFocusInWindow();
    }

    private void save(final List<Command> next) {
        if (!settings.saveQuickCommands(next)) {
            status.setText(language.text(FAILED));
            return;
        }
        commands = next;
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
        AcpChatWindow.tintPanels(shell, AcpChatTheme.workspace());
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
