package dev.turboism.exportsettings;

import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import dev.turboism.ui.SwingDialogSupport;
import dev.turboism.ui.host.EdtDispatch;
import java.awt.BorderLayout;
import java.awt.Dialog;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GraphicsEnvironment;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.Instant;
import java.util.Locale;
import java.util.MissingResourceException;
import java.util.Objects;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * Modal Swing prompt shown during protected export when per-export watermark entry is enabled.
 *
 * <p>Pre-populates every field from the saved hardening policy, renders a live preview of the
 * expanded watermark payload and 48-bit tag, and returns session-only overrides without mutating
 * persisted settings.</p>
 */
public final class ProtectedExportWatermarkPromptDialog {

    /** Stable window name for host-validation probes and Swing tests. */
    public static final String DIALOG_NAME = "turboism.protected-export.watermark-prompt";

    private static final String BUNDLE_NAME = "dev.turboism.exportsettings.messages";
    private static final String ACTION_CANCEL = "protected-export.watermark.cancel";
    private static final String DISPATCH_LABEL = "protected-export watermark prompt";
    private static final String KEY_TITLE = "watermark.prompt.title";
    private static final String KEY_DESCRIPTION = "watermark.prompt.description";
    private static final String KEY_AUTHOR = "watermark.prompt.author";
    private static final String KEY_RECIPIENT = "watermark.prompt.recipient";
    private static final String KEY_NOTE = "watermark.prompt.note";
    private static final String KEY_TEMPLATE = "watermark.prompt.template";
    private static final String KEY_PLACEHOLDERS = "watermark.prompt.placeholders";
    private static final String KEY_PREVIEW = "watermark.prompt.preview";
    private static final String KEY_TAG = "watermark.prompt.tag";
    private static final String KEY_VISIBLE_TEXT = "watermark.prompt.visible-text";
    private static final String KEY_VISIBLE_PREVIEW = "watermark.prompt.visible-preview";
    private static final String KEY_CONFIRM = "watermark.prompt.confirm";
    private static final String KEY_CANCEL = "watermark.prompt.cancel";
    private static final String FALLBACK_TITLE = "Protected Export Watermark";
    private static final String FALLBACK_DESCRIPTION =
            "Customize watermark metadata for this export (does not overwrite saved defaults).";
    private static final String FALLBACK_AUTHOR = "Author (%author%)";
    private static final String FALLBACK_RECIPIENT = "Recipient / Order (%recipient%)";
    private static final String FALLBACK_NOTE = "Extra Note (%note%)";
    private static final String FALLBACK_TEMPLATE = "Payload Template";
    private static final String FALLBACK_PLACEHOLDERS =
            "Placeholders: " + ProtectedExportWatermarkTemplate.PLACEHOLDER_SUMMARY;
    private static final String FALLBACK_PREVIEW = "Resolved Payload";
    private static final String FALLBACK_TAG = "Watermark Tag";
    private static final String FALLBACK_VISIBLE_TEXT = "Visible Texture Text";
    private static final String FALLBACK_VISIBLE_PREVIEW = "Resolved Visible Text";
    private static final String FALLBACK_CONFIRM = "Continue Export";
    private static final String FALLBACK_CANCEL = "Cancel";
    private static final int CONTENT_GAP = 10;
    private static final int OUTER_PADDING = 12;
    private static final int FIELD_INSET = 4;
    private static final int FIELD_RIGHT_INSET = 8;
    private static final int TEXT_COLUMNS = 34;
    private static final int MIN_WIDTH = 520;
    private static final int MIN_HEIGHT = 300;

    private ProtectedExportWatermarkPromptDialog() {}

    /**
     * Input values provided to populate the per-export watermark dialog.
     *
     * @param exportedAt the exported at
     * @param modelGuid the model guid
     * @param modelName the model name
     * @param initialAuthor the initial author
     * @param initialRecipient the initial recipient
     * @param initialNote the initial note
     * @param initialTemplate the initial template
     * @param watermarkSecret the watermark secret
     * @param locale the locale
     * @param invisibleWatermarkEnabled whether invisible watermark enabled is enabled
     * @param visibleWatermarkEnabled whether visible watermark enabled is enabled
     * @param initialVisibleWatermarkText the initial visible watermark text
     */
    public record PromptRequest(
            Instant exportedAt,
            String modelGuid,
            String modelName,
            String initialAuthor,
            String initialRecipient,
            String initialNote,
            String initialTemplate,
            String watermarkSecret,
            Locale locale,
            boolean invisibleWatermarkEnabled,
            boolean visibleWatermarkEnabled,
            String initialVisibleWatermarkText) {

        /**
         * Normalizes null inputs so dialog rendering and preview stay safe.
         *
         * @param exportedAt the exported at
         * @param modelGuid the model guid
         * @param modelName the model name
         * @param initialAuthor the initial author
         * @param initialRecipient the initial recipient
         * @param initialNote the initial note
         * @param initialTemplate the initial template
         * @param watermarkSecret the watermark secret
         * @param locale the locale
         * @param invisibleWatermarkEnabled whether invisible watermark enabled is enabled
         * @param visibleWatermarkEnabled whether visible watermark enabled is enabled
         * @param initialVisibleWatermarkText the initial visible watermark text
         */
        public PromptRequest {
            exportedAt = exportedAt == null ? Instant.now() : exportedAt;
            modelGuid = modelGuid == null ? "" : modelGuid.strip();
            modelName = modelName == null ? "" : modelName.strip();
            initialAuthor = initialAuthor == null ? "" : initialAuthor.strip();
            initialRecipient = initialRecipient == null ? "" : initialRecipient.strip();
            initialNote = initialNote == null ? "" : initialNote.strip();
            initialTemplate = (initialTemplate == null || initialTemplate.isBlank())
                    ? ProtectedExportWatermarkTemplate.DEFAULT_TEMPLATE
                    : initialTemplate.strip();
            watermarkSecret = watermarkSecret == null ? "" : watermarkSecret.strip();
            locale = locale == null ? Locale.ENGLISH : locale;
            initialVisibleWatermarkText = (initialVisibleWatermarkText == null || initialVisibleWatermarkText.isBlank())
                    ? ProtectedExportVisibleWatermark.DEFAULT_TEXT
                    : initialVisibleWatermarkText.strip();
        }

        /**
         * Convenience constructor preserving the 9-parameter signature for invisible-watermark callers.
         *
         * @param exportedAt the exported at
         * @param modelGuid the model guid
         * @param modelName the model name
         * @param initialAuthor the initial author
         * @param initialRecipient the initial recipient
         * @param initialNote the initial note
         * @param initialTemplate the initial template
         * @param watermarkSecret the watermark secret
         * @param locale the locale
         */
        public PromptRequest(
                final Instant exportedAt,
                final String modelGuid,
                final String modelName,
                final String initialAuthor,
                final String initialRecipient,
                final String initialNote,
                final String initialTemplate,
                final String watermarkSecret,
                final Locale locale) {
            this(
                    exportedAt,
                    modelGuid,
                    modelName,
                    initialAuthor,
                    initialRecipient,
                    initialNote,
                    initialTemplate,
                    watermarkSecret,
                    locale,
                    true,
                    false,
                    ProtectedExportVisibleWatermark.DEFAULT_TEXT);
        }
    }

    /**
     * Confirmed per-export watermark field values returned to the orchestrator.
     *
     * @param author the author
     * @param recipient the recipient
     * @param note the note
     * @param payloadTemplate the payload template
     * @param visibleWatermarkText the visible watermark text
     */
    public record WatermarkInput(
            String author, String recipient, String note, String payloadTemplate, String visibleWatermarkText) {
        /**
         * Normalizes confirmed text fields.
         *
         * @param author the author
         * @param recipient the recipient
         * @param note the note
         * @param payloadTemplate the payload template
         * @param visibleWatermarkText the visible watermark text
         */
        public WatermarkInput {
            author = author == null ? "" : author.strip();
            recipient = recipient == null ? "" : recipient.strip();
            note = note == null ? "" : note.strip();
            payloadTemplate = payloadTemplate == null ? "" : payloadTemplate.strip();
            visibleWatermarkText = visibleWatermarkText == null ? "" : visibleWatermarkText.strip();
        }

        /**
         * Convenience constructor preserving the 4-parameter signature when visible text is unchanged.
         *
         * @param author the author
         * @param recipient the recipient
         * @param note the note
         * @param payloadTemplate the payload template
         */
        public WatermarkInput(
                final String author, final String recipient, final String note, final String payloadTemplate) {
            this(author, recipient, note, payloadTemplate, "");
        }
    }

    /**
     * Prompts the creator on the EDT for session-scoped watermark metadata.
     *
     * @param request initial defaults and immutable export context
     * @return confirmed input, or empty when the user cancels or closes the dialog
     */
    public static Optional<WatermarkInput> prompt(final PromptRequest request) {
        Objects.requireNonNull(request, "request");
        if (GraphicsEnvironment.isHeadless()) {
            return Optional.of(new WatermarkInput(
                    request.initialAuthor(),
                    request.initialRecipient(),
                    request.initialNote(),
                    request.initialTemplate(),
                    request.initialVisibleWatermarkText()));
        }
        final AtomicReference<JDialog> active = new AtomicReference<>();
        try {
            return EdtDispatch.call(
                    DISPATCH_LABEL, EdtDispatch.DEFAULT_ACCEPT_TIMEOUT, () -> showOnEdt(request, active), () -> {
                        final JDialog dialog = active.get();
                        if (dialog != null) {
                            dialog.dispose();
                        }
                    });
        } catch (RuntimeException failure) {
            return Optional.empty();
        }
    }

    private static Optional<WatermarkInput> showOnEdt(
            final PromptRequest request, final AtomicReference<JDialog> active) {
        final ResourceBundle bundle = loadBundle(request.locale());
        final Window owner = SwingDialogSupport.activeOwner();
        final String title = text(bundle, KEY_TITLE, FALLBACK_TITLE);
        JDialog dialog = TurboismWindowFactory.dialog(owner, title, true);
        if (dialog == null) {
            dialog = new JDialog(owner, title, Dialog.ModalityType.APPLICATION_MODAL);
        }
        dialog.setName(DIALOG_NAME);
        active.set(dialog);

        final JPanel content = new JPanel(new BorderLayout(0, CONTENT_GAP));
        content.setBorder(BorderFactory.createEmptyBorder(OUTER_PADDING, OUTER_PADDING, OUTER_PADDING, OUTER_PADDING));

        final JLabel intro = new JLabel(text(bundle, KEY_DESCRIPTION, FALLBACK_DESCRIPTION));
        content.add(intro, BorderLayout.NORTH);

        final JPanel form = new JPanel(new GridBagLayout());
        final JTextField authorField = new JTextField(request.initialAuthor(), TEXT_COLUMNS);
        final JTextField recipientField = new JTextField(request.initialRecipient(), TEXT_COLUMNS);
        final JTextField noteField = new JTextField(request.initialNote(), TEXT_COLUMNS);
        final JTextField templateField = new JTextField(request.initialTemplate(), TEXT_COLUMNS);
        final JTextField previewField = new JTextField(TEXT_COLUMNS);
        previewField.setEditable(false);
        final JTextField tagField = new JTextField(TEXT_COLUMNS);
        tagField.setEditable(false);
        final JTextField visibleTextField = new JTextField(request.initialVisibleWatermarkText(), TEXT_COLUMNS);
        final JTextField visiblePreviewField = new JTextField(TEXT_COLUMNS);
        visiblePreviewField.setEditable(false);

        int row = 0;
        addRow(form, row++, text(bundle, KEY_AUTHOR, FALLBACK_AUTHOR), authorField);
        addRow(form, row++, text(bundle, KEY_RECIPIENT, FALLBACK_RECIPIENT), recipientField);
        addRow(form, row++, text(bundle, KEY_NOTE, FALLBACK_NOTE), noteField);
        if (request.invisibleWatermarkEnabled()) {
            addRow(form, row++, text(bundle, KEY_TEMPLATE, FALLBACK_TEMPLATE), templateField);
        }
        if (request.visibleWatermarkEnabled()) {
            addRow(form, row++, text(bundle, KEY_VISIBLE_TEXT, FALLBACK_VISIBLE_TEXT), visibleTextField);
        }

        final JLabel hintLabel = new JLabel(text(bundle, KEY_PLACEHOLDERS, FALLBACK_PLACEHOLDERS));
        addFullWidthRow(form, row++, hintLabel);
        if (request.invisibleWatermarkEnabled()) {
            addRow(form, row++, text(bundle, KEY_PREVIEW, FALLBACK_PREVIEW), previewField);
            addRow(form, row++, text(bundle, KEY_TAG, FALLBACK_TAG), tagField);
        }
        if (request.visibleWatermarkEnabled()) {
            addRow(form, row, text(bundle, KEY_VISIBLE_PREVIEW, FALLBACK_VISIBLE_PREVIEW), visiblePreviewField);
        }
        content.add(form, BorderLayout.CENTER);

        final Runnable updatePreview = () -> {
            final ProtectedExportWatermarkTemplate.Context context = new ProtectedExportWatermarkTemplate.Context(
                    request.exportedAt(),
                    request.modelGuid(),
                    request.modelName(),
                    authorField.getText(),
                    recipientField.getText(),
                    noteField.getText());
            if (request.invisibleWatermarkEnabled()) {
                final ProtectedExportWatermarkTemplate.ResolvedPayload resolved =
                        ProtectedExportWatermarkTemplate.resolve(templateField.getText(), context);
                previewField.setText(resolved.resolvedText());
                previewField.setCaretPosition(0);
                tagField.setText(
                        ProtectedExportWatermark.computeTagHex(resolved.resolvedText(), request.watermarkSecret()));
            }
            if (request.visibleWatermarkEnabled()) {
                final String visibleResolved = ProtectedExportWatermarkTemplate.expandPlaceholdersOnly(
                        visibleTextField.getText(), context, ProtectedExportVisibleWatermark.DEFAULT_TEXT);
                visiblePreviewField.setText(visibleResolved);
                visiblePreviewField.setCaretPosition(0);
            }
        };
        final DocumentListener livePreview = new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                updatePreview.run();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                updatePreview.run();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                updatePreview.run();
            }
        };
        authorField.getDocument().addDocumentListener(livePreview);
        recipientField.getDocument().addDocumentListener(livePreview);
        noteField.getDocument().addDocumentListener(livePreview);
        templateField.getDocument().addDocumentListener(livePreview);
        visibleTextField.getDocument().addDocumentListener(livePreview);
        updatePreview.run();

        final AtomicReference<WatermarkInput> confirmed = new AtomicReference<>();
        final JDialog modal = dialog;
        final JButton confirmButton = new JButton(text(bundle, KEY_CONFIRM, FALLBACK_CONFIRM));
        final JButton cancelButton = new JButton(text(bundle, KEY_CANCEL, FALLBACK_CANCEL));
        confirmButton.addActionListener(ignored -> {
            confirmed.set(new WatermarkInput(
                    authorField.getText(),
                    recipientField.getText(),
                    noteField.getText(),
                    templateField.getText(),
                    visibleTextField.getText()));
            modal.dispose();
        });
        cancelButton.addActionListener(ignored -> {
            confirmed.set(null);
            modal.dispose();
        });
        modal.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(final WindowEvent e) {
                confirmed.set(null);
            }
        });
        modal.getRootPane().setDefaultButton(confirmButton);
        modal.getRootPane()
                .getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), ACTION_CANCEL);
        modal.getRootPane().getActionMap().put(ACTION_CANCEL, new AbstractAction() {
            private static final long serialVersionUID = 1L;

            @Override
            public void actionPerformed(final ActionEvent e) {
                confirmed.set(null);
                modal.dispose();
            }
        });

        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        buttons.add(cancelButton);
        buttons.add(confirmButton);
        content.add(buttons, BorderLayout.SOUTH);

        modal.setDefaultCloseOperation(JDialog.DISPOSE_ON_CLOSE);
        modal.setContentPane(content);
        modal.setAlwaysOnTop(true);
        modal.pack();
        modal.setMinimumSize(new Dimension(MIN_WIDTH, MIN_HEIGHT));
        modal.setLocationRelativeTo(owner);
        try {
            modal.setVisible(true);
        } finally {
            active.compareAndSet(modal, null);
        }
        return Optional.ofNullable(confirmed.get());
    }

    private static void addRow(final JPanel panel, final int row, final String labelText, final JComponent field) {
        final GridBagConstraints labelConstraints = new GridBagConstraints();
        labelConstraints.gridx = 0;
        labelConstraints.gridy = row;
        labelConstraints.weightx = 0.0;
        labelConstraints.anchor = GridBagConstraints.WEST;
        labelConstraints.fill = GridBagConstraints.NONE;
        labelConstraints.insets = new Insets(FIELD_INSET, FIELD_INSET, FIELD_INSET, FIELD_RIGHT_INSET);
        panel.add(new JLabel(labelText), labelConstraints);

        final GridBagConstraints fieldConstraints = new GridBagConstraints();
        fieldConstraints.gridx = 1;
        fieldConstraints.gridy = row;
        fieldConstraints.weightx = 1.0;
        fieldConstraints.anchor = GridBagConstraints.WEST;
        fieldConstraints.fill = GridBagConstraints.HORIZONTAL;
        fieldConstraints.insets = new Insets(FIELD_INSET, 0, FIELD_INSET, FIELD_INSET);
        panel.add(field, fieldConstraints);
    }

    private static void addFullWidthRow(final JPanel panel, final int row, final JComponent component) {
        final GridBagConstraints constraints = new GridBagConstraints();
        constraints.gridx = 1;
        constraints.gridy = row;
        constraints.weightx = 1.0;
        constraints.anchor = GridBagConstraints.WEST;
        constraints.fill = GridBagConstraints.HORIZONTAL;
        constraints.insets = new Insets(0, 0, FIELD_INSET, FIELD_INSET);
        panel.add(component, constraints);
    }

    private static ResourceBundle loadBundle(final Locale locale) {
        try {
            return ResourceBundle.getBundle(BUNDLE_NAME, locale == null ? Locale.ENGLISH : locale);
        } catch (MissingResourceException ignored) {
            return null;
        }
    }

    private static String text(final ResourceBundle bundle, final String key, final String fallback) {
        if (bundle == null) {
            return fallback;
        }
        try {
            return bundle.getString(key);
        } catch (MissingResourceException ignored) {
            return fallback;
        }
    }
}
