package dev.turboism.plugin.modeltemplateworkbench.ui;

import dev.turboism.plugin.swingutils.SwingDialogShortcuts;
import dev.turboism.sdk.cubism.template.ModelTemplateService.TemplateEntry;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.text.MessageFormat;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.WindowConstants;

/**
 * Modal Swing form and confirmation dialogs constructed via {@link TurboismWindowFactory#dialog}
 * for creating, importing, overwriting, and deleting local model templates.
 */
public final class TemplateFormDialogs {

    private static final String ESCAPE_KEY = "closeModelTemplateFormDialog";

    private TemplateFormDialogs() {}

    /** User decision returned by {@link #confirmStaleApply(Window, Function)}. */
    public enum StaleApplyDecision {
        /** Re-run dry-run preview before applying. */
        REPREVIEW,
        /** Proceed with applying the current stale snapshot anyway. */
        APPLY_ANYWAY,
        /** Cancel the apply operation. */
        CANCEL
    }

    /**
     * Metadata entered by the user when creating or importing a local model template.
     *
     * @param name non-blank template name
     * @param author optional author name
     * @param description optional template description
     * @param overwrite whether overwriting an existing local template is confirmed
     */
    public record TemplateMetadataInput(String name, String author, String description, boolean overwrite) {
        /**
         * Validates the metadata input fields.
         *
         * @param name non-blank template name
         * @param author optional author name
         * @param description optional template description
         * @param overwrite whether overwriting is enabled
         */
        public TemplateMetadataInput {
            Objects.requireNonNull(name, "name");
            author = author == null ? "" : author.trim();
            description = description == null ? "" : description.trim();
        }
    }

    /**
     * Prompts the user for template name, author, description, and overwrite preference.
     *
     * @param owner parent window
     * @param dialogTitle modal dialog title
     * @param submitLabel confirm button text
     * @param text localization function
     * @return entered metadata, or empty if canceled or headless
     */
    public static Optional<TemplateMetadataInput> promptTemplateMetadata(
            final Window owner,
            final String dialogTitle,
            final String submitLabel,
            final Function<String, String> text) {
        if (GraphicsEnvironment.isHeadless()) {
            return Optional.empty();
        }
        final JDialog dialog = TurboismWindowFactory.dialog(owner, dialogTitle, true);
        if (dialog == null) {
            return Optional.empty();
        }
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        final JTextField nameField = new JTextField(24);
        final JTextField authorField = new JTextField(24);
        final JTextArea descArea = new JTextArea(4, 24);
        descArea.setLineWrap(true);
        descArea.setWrapStyleWord(true);
        final JCheckBox overwriteCheckbox = new JCheckBox(text.apply("form.field.overwrite"));
        overwriteCheckbox.setOpaque(false);
        final JLabel validationLabel = new JLabel(" ");
        validationLabel.setForeground(TurboismThemeTokens.warningBanner().foreground());

        final JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(4, 4, 4, 4);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        gbc.gridx = 0;
        gbc.gridy = 0;
        gbc.weightx = 0.0;
        form.add(new JLabel(text.apply("form.field.name")), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        form.add(nameField, gbc);

        gbc.gridx = 0;
        gbc.gridy = 1;
        gbc.weightx = 0.0;
        form.add(new JLabel(text.apply("form.field.author")), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        form.add(authorField, gbc);

        gbc.gridx = 0;
        gbc.gridy = 2;
        gbc.weightx = 0.0;
        gbc.anchor = GridBagConstraints.NORTHWEST;
        form.add(new JLabel(text.apply("form.field.description")), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        form.add(new JScrollPane(descArea), gbc);

        gbc.gridx = 1;
        gbc.gridy = 3;
        gbc.anchor = GridBagConstraints.WEST;
        form.add(overwriteCheckbox, gbc);

        gbc.gridx = 0;
        gbc.gridy = 4;
        gbc.gridwidth = 2;
        form.add(validationLabel, gbc);

        final AtomicReference<TemplateMetadataInput> result = new AtomicReference<>();
        final JButton cancelBtn = new JButton(text.apply("button.cancel"));
        cancelBtn.addActionListener(e -> dialog.dispose());
        final JButton submitBtn = new JButton(submitLabel);
        submitBtn.addActionListener(e -> {
            final String name = nameField.getText().trim();
            if (name.isEmpty()) {
                validationLabel.setText(text.apply("form.validation.nameRequired"));
                return;
            }
            result.set(new TemplateMetadataInput(
                    name, authorField.getText(), descArea.getText(), overwriteCheckbox.isSelected()));
            dialog.dispose();
        });

        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(cancelBtn);
        buttons.add(submitBtn);

        final JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(TurboismThemeTokens.surfaceBackground());
        root.setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));
        root.add(form, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);

        dialog.setContentPane(root);
        dialog.getRootPane().setDefaultButton(submitBtn);
        SwingDialogShortcuts.installEscapeToDispose(dialog, ESCAPE_KEY, dialog::dispose);
        dialog.pack();
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
        return Optional.ofNullable(result.get());
    }

    /**
     * Displays a confirmation dialog before deleting a local template.
     *
     * @param owner parent window
     * @param entry local template entry to delete
     * @param text localization function
     * @return {@code true} if the user confirmed deletion
     */
    public static boolean confirmDelete(
            final Window owner, final TemplateEntry entry, final Function<String, String> text) {
        final String message = MessageFormat.format(text.apply("dialog.delete.message"), entry.name(), entry.id());
        return showConfirmation(owner, text.apply("dialog.delete.title"), message, text.apply("button.delete"), text);
    }

    /**
     * Displays a confirmation dialog before overwriting an existing local template.
     *
     * @param owner parent window
     * @param templateName colliding template name
     * @param text localization function
     * @return {@code true} if the user confirmed overwrite
     */
    public static boolean confirmOverwrite(
            final Window owner, final String templateName, final Function<String, String> text) {
        final String message = MessageFormat.format(text.apply("dialog.overwrite.message"), templateName);
        return showConfirmation(
                owner, text.apply("dialog.overwrite.title"), message, text.apply("button.overwrite"), text);
    }

    /**
     * Displays a confirmation dialog before discarding unapplied manual ArtMesh mapping edits.
     *
     * @param owner parent window
     * @param text localization function
     * @return {@code true} if the user confirmed discarding manual edits
     */
    public static boolean confirmDiscardManualEdits(final Window owner, final Function<String, String> text) {
        return showConfirmation(
                owner,
                text.apply("dialog.discardEdits.title"),
                text.apply("dialog.discardEdits.message"),
                text.apply("dialog.discardEdits.confirm"),
                text);
    }

    /**
     * Displays a three-way confirmation dialog when applying a template whose dry-run preview is
     * marked stale.
     *
     * @param owner parent window
     * @param text localization function
     * @return chosen decision, or {@link StaleApplyDecision#CANCEL} when canceled or headless
     */
    public static StaleApplyDecision confirmStaleApply(final Window owner, final Function<String, String> text) {
        if (GraphicsEnvironment.isHeadless()) {
            return StaleApplyDecision.CANCEL;
        }
        final JDialog dialog = TurboismWindowFactory.dialog(owner, text.apply("dialog.staleApply.title"), true);
        if (dialog == null) {
            return StaleApplyDecision.CANCEL;
        }
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        final JTextArea area = new JTextArea(text.apply("dialog.staleApply.message"));
        area.setEditable(false);
        area.setFocusable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        final TurboismThemeTokens.BannerColors warn = TurboismThemeTokens.warningBanner();
        area.setBackground(warn.background());
        area.setForeground(warn.foreground());
        area.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(warn.border()), BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        area.setPreferredSize(new Dimension(440, 84));

        final AtomicReference<StaleApplyDecision> decision = new AtomicReference<>(StaleApplyDecision.CANCEL);

        final JButton cancelBtn = new JButton(text.apply("button.cancel"));
        cancelBtn.addActionListener(e -> {
            decision.set(StaleApplyDecision.CANCEL);
            dialog.dispose();
        });

        final JButton applyAnywayBtn = new JButton(text.apply("dialog.staleApply.applyAnyway"));
        applyAnywayBtn.addActionListener(e -> {
            decision.set(StaleApplyDecision.APPLY_ANYWAY);
            dialog.dispose();
        });

        final JButton repreviewBtn = new JButton(text.apply("dialog.staleApply.repreview"));
        repreviewBtn.addActionListener(e -> {
            decision.set(StaleApplyDecision.REPREVIEW);
            dialog.dispose();
        });

        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(cancelBtn);
        buttons.add(applyAnywayBtn);
        buttons.add(repreviewBtn);

        final JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(TurboismThemeTokens.surfaceBackground());
        root.setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));
        root.add(area, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);

        dialog.setContentPane(root);
        dialog.getRootPane().setDefaultButton(repreviewBtn);
        SwingDialogShortcuts.installEscapeToDispose(dialog, ESCAPE_KEY, dialog::dispose);
        dialog.pack();
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
        return decision.get();
    }

    /**
     * Shows a modal notice dialog styled with {@link TurboismThemeTokens}.
     *
     * @param owner optional owner window
     * @param title dialog title
     * @param message localized message
     * @param warning {@code true} to use warning banner colors
     * @param text localization function
     */
    public static void showNotice(
            final Window owner,
            final String title,
            final String message,
            final boolean warning,
            final Function<String, String> text) {
        if (GraphicsEnvironment.isHeadless()) {
            return;
        }
        final Window resolvedOwner = owner != null ? owner : TurboismWindowFactory.editorOwner();
        final JDialog dialog = TurboismWindowFactory.dialog(resolvedOwner, title, true);
        if (dialog == null) {
            return;
        }
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        final JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(TurboismThemeTokens.surfaceBackground());
        root.setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));

        final JTextArea area = new JTextArea(message);
        area.setEditable(false);
        area.setFocusable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        if (warning) {
            final TurboismThemeTokens.BannerColors warn = TurboismThemeTokens.warningBanner();
            area.setBackground(warn.background());
            area.setForeground(warn.foreground());
            area.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createLineBorder(warn.border()), BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        } else {
            area.setBackground(TurboismThemeTokens.surfaceBackground());
            area.setForeground(TurboismThemeTokens.textPrimary());
            area.setBorder(BorderFactory.createEmptyBorder(10, 12, 10, 12));
        }
        area.setPreferredSize(new Dimension(420, 76));
        root.add(area, BorderLayout.CENTER);

        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 0, 0));
        buttons.setOpaque(false);
        final JButton okButton = new JButton(text.apply("button.ok"));
        okButton.addActionListener(e -> dialog.dispose());
        buttons.add(okButton);
        root.add(buttons, BorderLayout.SOUTH);

        dialog.setContentPane(root);
        dialog.getRootPane().setDefaultButton(okButton);
        SwingDialogShortcuts.installEscapeToDispose(dialog, ESCAPE_KEY, dialog::dispose);
        dialog.pack();
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(resolvedOwner);
        dialog.setVisible(true);
    }

    private static boolean showConfirmation(
            final Window owner,
            final String title,
            final String message,
            final String confirmLabel,
            final Function<String, String> text) {
        if (GraphicsEnvironment.isHeadless()) {
            return false;
        }
        final JDialog dialog = TurboismWindowFactory.dialog(owner, title, true);
        if (dialog == null) {
            return false;
        }
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        final JTextArea area = new JTextArea(message);
        area.setEditable(false);
        area.setFocusable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setForeground(TurboismThemeTokens.textPrimary());
        area.setPreferredSize(new Dimension(400, 68));

        final AtomicBoolean confirmed = new AtomicBoolean(false);
        final JButton cancelBtn = new JButton(text.apply("button.cancel"));
        cancelBtn.addActionListener(e -> dialog.dispose());
        final JButton confirmBtn = new JButton(confirmLabel);
        confirmBtn.addActionListener(e -> {
            confirmed.set(true);
            dialog.dispose();
        });

        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(cancelBtn);
        buttons.add(confirmBtn);

        final JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(TurboismThemeTokens.surfaceBackground());
        root.setBorder(BorderFactory.createEmptyBorder(14, 16, 12, 16));
        root.add(area, BorderLayout.CENTER);
        root.add(buttons, BorderLayout.SOUTH);

        dialog.setContentPane(root);
        dialog.getRootPane().setDefaultButton(confirmBtn);
        SwingDialogShortcuts.installEscapeToDispose(dialog, ESCAPE_KEY, dialog::dispose);
        dialog.pack();
        dialog.setResizable(false);
        dialog.setLocationRelativeTo(owner);
        dialog.setVisible(true);
        return confirmed.get();
    }
}
