package dev.turboism.plugin.frameanimation.ui;

import dev.turboism.plugin.frameanimation.domain.AnchorPoint;
import dev.turboism.plugin.frameanimation.domain.DisplayStrategy;
import dev.turboism.plugin.frameanimation.domain.FrameAnimationImportPlan;
import dev.turboism.plugin.frameanimation.domain.FrameSource;
import dev.turboism.plugin.frameanimation.domain.KeyformBindingMode;
import dev.turboism.plugin.frameanimation.domain.ParameterConfig;
import dev.turboism.plugin.frameanimation.domain.SpriteSheetConfig;
import dev.turboism.plugin.frameanimation.service.FrameProgress;
import dev.turboism.plugin.frameanimation.slice.FrameSequence;
import dev.turboism.plugin.frameanimation.slice.SpriteSheetSlicer;
import dev.turboism.plugin.frameanimation.ui.FramePreferences.Key;
import dev.turboism.plugin.swingutils.SwingDialogShortcuts;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismProgressDialog;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.io.IOException;
import java.text.ParseException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.function.BiFunction;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntConsumer;
import javax.imageio.ImageIO;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JFormattedTextField;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.WindowConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * Modal import wizard dialog configuring frame animation parameters, slice options, and placement.
 */
public final class FrameAnimationDialog extends JDialog {

    /** Loc. */
    private final PluginLocalization loc;

    // Sprite sheet tab controls
    /** Txt sheet path. */
    private final JTextField txtSheetPath = new JTextField(20);
    /** Spin rows. */
    private final JSpinner spinRows = new JSpinner(new SpinnerNumberModel(2, 1, 64, 1));
    /** Spin cols. */
    private final JSpinner spinCols = new JSpinner(new SpinnerNumberModel(4, 1, 64, 1));
    /** Spin frame count. */
    private final JSpinner spinFrameCount = new JSpinner(new SpinnerNumberModel(7, 0, 4096, 1));

    private enum ScanOrder {
        ROW_MAJOR,
        COLUMN_MAJOR
    }

    private static final String SCAN_LABEL = "dialog.grid.scanOrder";
    private static final String SCAN_ROW = "dialog.grid.rowMajor";
    private static final String SCAN_COLUMN = "dialog.grid.columnMajor";
    private static final String SCAN_HINT = "dialog.grid.scanHint";
    private static final String STEP = "dialog.strategy.step";
    private static final String CROSSFADE = "dialog.strategy.crossfade";
    private static final String TRANSITION_HINT = "dialog.strategy.transitionHint";
    private static final String LOCAL = "dialog.strategy.local";
    private static final String FULL = "dialog.strategy.full";
    private static final String BINDING_HINT = "dialog.strategy.bindingHint";
    private static final String FLIP = "dialog.placement.flipVertical";
    private static final String REPEAT_HINT = "dialog.param.repeatHint";
    private static final String FLIP_HINT = "dialog.placement.flipHint";
    private static final String ANCHOR_PREFIX = "dialog.anchor.";
    private static final String ANCHOR_HINT = "dialog.placement.anchorHint";
    private static final String STATUS_LOADING_SPRITE_SHEET = "dialog.status.loadingSpriteSheet";
    private static final String VALIDATION_PARAM_NAME = "dialog.validation.paramNameRequired";
    private static final String VALIDATION_PARAM_ID = "dialog.validation.paramIdRequired";
    private static final String VALIDATION_PART_NAME = "dialog.validation.partNameRequired";
    private static final String VALIDATION_DRAW_ORDER = "dialog.validation.drawOrderRange";
    private static final String LOOK_AND_FEEL_PROPERTY = "lookAndFeel";
    private static final int DRAW_ORDER_MIN = 0;
    private static final int DRAW_ORDER_MAX = 1000;

    private enum StatusSeverity {
        NONE,
        INFO,
        WARNING,
        ERROR
    }

    private record ValidationResult(boolean valid, String message, StatusSeverity severity, Component focusTarget) {
        static ValidationResult ok() {
            return new ValidationResult(true, "", StatusSeverity.NONE, null);
        }

        static ValidationResult invalid(
                final String message, final StatusSeverity severity, final Component focusTarget) {
            return new ValidationResult(false, message, severity, focusTarget);
        }
    }

    @FunctionalInterface
    interface SpriteSheetReader {
        BufferedImage read(File file) throws IOException;
    }

    /** Scan order. */
    private final JComboBox<ScanOrder> scanOrder = new JComboBox<>(ScanOrder.values());
    /** Preview panel. */
    private final SpriteSheetPreviewPanel previewPanel;
    /** Browse button. */
    private JButton btnBrowse;
    /** Current sprite sheet. */
    private BufferedImage currentSpriteSheet;
    /** Current sprite sheet file. */
    private File currentSpriteSheetFile;
    /** Loading sprite sheet flag. */
    private boolean loadingSpriteSheet;
    /** Sheet load generation. */
    private long sheetLoadGeneration;
    /** Active sheet loader. */
    private SwingWorker<BufferedImage, Void> activeSheetLoader;
    /** Sprite sheet reader. */
    private SpriteSheetReader spriteSheetReader = ImageIO::read;

    // Image sequence tab controls
    /** Image list panel. */
    private ImageSequenceListPanel imageListPanel;

    // Shared parameter & placement controls
    /** Txt param name. */
    private final JTextField txtParamName = new JTextField("Frame Animation", 15);
    /** Txt param id. */
    private final JTextField txtParamId = new JTextField("PARAM_FRAME", 15);
    /** Chk repeat. */
    private final JCheckBox chkRepeat = new JCheckBox();
    /** Combo strategy. */
    private final JComboBox<DisplayStrategy> comboStrategy = new JComboBox<>(DisplayStrategy.values());
    /** Combo binding. */
    private final JComboBox<KeyformBindingMode> comboBinding = new JComboBox<>(KeyformBindingMode.values());
    /** Txt part name. */
    private final JTextField txtPartName = new JTextField("Part_FrameAnim", 15);
    /** Combo anchor. */
    private final JComboBox<AnchorPoint> comboAnchor = new JComboBox<>(AnchorPoint.values());
    /** Spin draw order. */
    private final JSpinner spinDrawOrder = new JSpinner(new SpinnerNumberModel(500, 0, 1000, 10));
    /** Chk flip vertical. */
    private final JCheckBox chkFlipVertical = new JCheckBox();

    /** Tabbed pane. */
    private final JTabbedPane tabbedPane = new JTabbedPane();
    /** Import button. */
    private JButton btnImport;
    /** Inline status banner container. */
    private final JPanel statusBanner = new JPanel(new BorderLayout());
    /** Inline status message label. */
    private final JLabel statusLabel = new JLabel();
    /** Current status severity. */
    private StatusSeverity statusSeverity = StatusSeverity.NONE;
    /** Most recent inline failure message from loading or import execution. */
    private String inlineFailureMessage;
    /** Importer. */
    private BiFunction<FrameAnimationImportPlan, FrameProgress, ImportOutcome> importer;
    /** Look and feel listener. */
    private final PropertyChangeListener lookAndFeelListener = event -> {
        if (LOOK_AND_FEEL_PROPERTY.equals(event.getPropertyName())) {
            if (SwingUtilities.isEventDispatchThread()) {
                applyStatusBannerTheme();
            } else {
                SwingUtilities.invokeLater(this::applyStatusBannerTheme);
            }
        }
    };
    /** Look and feel listener registration flag. */
    private boolean lookAndFeelListenerRegistered;

    /**
     * Creates a new {@code FrameAnimationDialog} instance.
     *
     * @param owner the owner
     * @param localization the localization
     */
    public FrameAnimationDialog(final Frame owner, final PluginLocalization localization) {
        this((Window) owner, localization, null);
    }

    /**
     * Creates a new {@code FrameAnimationDialog} instance.
     *
     * @param owner the owner
     * @param localization the localization
     * @param preferences the preferences
     */
    public FrameAnimationDialog(
            final Frame owner, final PluginLocalization localization, FramePreferences preferences) {
        this((Window) owner, localization, preferences);
    }

    /**
     * Creates the frame animation import dialog owned by {@code owner} (or the resolved editor
     * owner when {@code owner} is {@code null}).
     *
     * @param owner optional owner window for modal stacking
     * @param localization plugin localization bundle
     * @param preferences optional persisted user preferences
     */
    public FrameAnimationDialog(
            final Window owner, final PluginLocalization localization, FramePreferences preferences) {
        super(resolveOwner(owner), localization.text("dialog.title"), ModalityType.APPLICATION_MODAL);
        setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        TurboismWindowFactory.style(this);
        this.loc = Objects.requireNonNull(localization, "localization");
        this.previewPanel = new SpriteSheetPreviewPanel(localization);

        buildUi();
        installKeyboardShortcuts();
        installValidationListeners();
        if (preferences != null) bindPreferences(preferences);
        refreshWizardState();
        pack();
        setMinimumSize(new Dimension(680, 580));
        setLocationRelativeTo(getOwner());
    }

    private static Window resolveOwner(final Window owner) {
        return owner != null ? owner : TurboismWindowFactory.editorOwner();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        if (!lookAndFeelListenerRegistered) {
            UIManager.addPropertyChangeListener(lookAndFeelListener);
            lookAndFeelListenerRegistered = true;
        }
        applyStatusBannerTheme();
    }

    @Override
    public void removeNotify() {
        unregisterLookAndFeelListener();
        super.removeNotify();
    }

    private void unregisterLookAndFeelListener() {
        if (lookAndFeelListenerRegistered) {
            lookAndFeelListenerRegistered = false;
            UIManager.removePropertyChangeListener(lookAndFeelListener);
        }
    }

    @Override
    public void dispose() {
        sheetLoadGeneration++;
        if (activeSheetLoader != null) {
            activeSheetLoader.cancel(true);
            activeSheetLoader = null;
        }
        loadingSpriteSheet = false;
        previewPanel.setLoading(false);
        restoreSheetPathText();
        unregisterLookAndFeelListener();
        super.dispose();
    }

    private void bindPreferences(FramePreferences preferences) {
        preferences.bind(tabbedPane);
        preferences.bind(Key.ROWS, spinRows);
        preferences.bind(Key.COLUMNS, spinCols);
        preferences.bind(Key.FRAME_COUNT, spinFrameCount);
        preferences.bind(Key.SCAN_ORDER, scanOrder);
        preferences.bind(Key.PARAMETER_NAME, txtParamName);
        preferences.bind(Key.PARAMETER_ID, txtParamId);
        preferences.bind(Key.REPEAT, chkRepeat);
        preferences.bind(Key.TRANSITION, comboStrategy);
        preferences.bind(Key.BINDING, comboBinding);
        preferences.bind(Key.PART_NAME, txtPartName);
        preferences.bind(Key.ANCHOR, comboAnchor);
        preferences.bind(Key.DRAW_ORDER, spinDrawOrder);
        preferences.bind(Key.FLIP_VERTICAL, chkFlipVertical);
    }

    private <E> void describe(JComboBox<E> combo, Function<E, String> label, String hint) {
        final var renderer = new DefaultListCellRenderer();
        combo.setToolTipText(loc.text(hint));
        combo.setRenderer((list, value, index, selected, focus) -> renderer.getListCellRendererComponent(
                list, value == null ? null : loc.text(label.apply(value)), index, selected, focus));
    }

    /**
     * Keeps the wizard open until the import transaction commits or the user cancels.
     *
     * @param importer the importer returning a structured {@link ImportOutcome}
     */
    public void showDialog(final BiFunction<FrameAnimationImportPlan, FrameProgress, ImportOutcome> importer) {
        this.importer = importer;
        setVisible(true);
    }

    private void buildUi() {
        final JPanel root = new JPanel(new BorderLayout(0, 10));
        root.setBorder(BorderFactory.createEmptyBorder(12, 14, 12, 14));

        // Center Tabs
        tabbedPane.addTab(loc.text("dialog.tab.spriteSheet"), buildSpriteSheetTab());
        imageListPanel = new ImageSequenceListPanel(loc);
        tabbedPane.addTab(loc.text("dialog.tab.images"), imageListPanel);
        root.add(tabbedPane, BorderLayout.NORTH);

        // Options Panel
        root.add(buildOptionsPanel(), BorderLayout.CENTER);

        // Inline Status & Buttons Footer
        final JPanel footer = new JPanel(new BorderLayout(0, 6));
        footer.add(buildStatusBanner(), BorderLayout.CENTER);
        footer.add(buildButtonPanel(), BorderLayout.SOUTH);
        root.add(footer, BorderLayout.SOUTH);

        setContentPane(root);
    }

    private JPanel buildStatusBanner() {
        statusBanner.setOpaque(false);
        statusBanner.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        statusLabel.setOpaque(false);
        statusBanner.add(statusLabel, BorderLayout.CENTER);
        statusBanner.setPreferredSize(new Dimension(0, 28));
        statusBanner.setMinimumSize(new Dimension(0, 28));
        return statusBanner;
    }

    private void installKeyboardShortcuts() {
        if (getRootPane() == null) {
            return;
        }
        SwingDialogShortcuts.installEscapeToDispose(this);
        getRootPane().setDefaultButton(btnImport);
    }

    private void installValidationListeners() {
        final DocumentListener fieldChangeListener = new DocumentListener() {
            @Override
            public void insertUpdate(final DocumentEvent e) {
                onFormInputChanged();
            }

            @Override
            public void removeUpdate(final DocumentEvent e) {
                onFormInputChanged();
            }

            @Override
            public void changedUpdate(final DocumentEvent e) {
                onFormInputChanged();
            }
        };
        txtParamName.getDocument().addDocumentListener(fieldChangeListener);
        txtParamId.getDocument().addDocumentListener(fieldChangeListener);
        txtPartName.getDocument().addDocumentListener(fieldChangeListener);
        if (spinDrawOrder.getEditor() instanceof JSpinner.DefaultEditor editor) {
            editor.getTextField().getDocument().addDocumentListener(fieldChangeListener);
        }
        spinDrawOrder.addChangeListener(e -> onFormInputChanged());
        tabbedPane.addChangeListener(e -> onFormInputChanged());
        imageListPanel.addFilesChangeListener(this::onFormInputChanged);
    }

    private void onFormInputChanged() {
        inlineFailureMessage = null;
        refreshWizardState();
    }

    private JPanel buildSpriteSheetTab() {
        final JPanel tab = new JPanel(new BorderLayout(10, 8));
        tab.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        final JPanel form = new JPanel(new GridBagLayout());
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(3, 3, 3, 3);
        gbc.gridx = 0;
        gbc.gridy = 0;

        // File picker
        form.add(new JLabel(loc.text("dialog.file.spriteSheetPath")), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        txtSheetPath.setEditable(false);
        form.add(txtSheetPath, gbc);
        gbc.gridx = 2;
        gbc.weightx = 0.0;
        btnBrowse = new JButton(loc.text("dialog.file.choose"));
        btnBrowse.addActionListener(e -> chooseSpriteSheet());
        form.add(btnBrowse, gbc);

        // Rows
        gbc.gridy++;
        gbc.gridx = 0;
        form.add(new JLabel(loc.text("dialog.grid.rows")), gbc);
        gbc.gridx = 1;
        gbc.gridwidth = 2;
        spinRows.addChangeListener(e -> refreshPreview());
        form.add(spinRows, gbc);

        // Columns
        gbc.gridy++;
        gbc.gridx = 0;
        gbc.gridwidth = 1;
        form.add(new JLabel(loc.text("dialog.grid.columns")), gbc);
        gbc.gridx = 1;
        gbc.gridwidth = 2;
        spinCols.addChangeListener(e -> refreshPreview());
        form.add(spinCols, gbc);

        // Frame Count
        gbc.gridy++;
        gbc.gridx = 0;
        gbc.gridwidth = 1;
        form.add(new JLabel(loc.text("dialog.grid.frameCount")), gbc);
        gbc.gridx = 1;
        gbc.gridwidth = 2;
        spinFrameCount.addChangeListener(e -> refreshPreview());
        form.add(spinFrameCount, gbc);

        gbc.gridy++;
        gbc.gridx = 0;
        gbc.gridwidth = 1;
        form.add(new JLabel(loc.text(SCAN_LABEL)), gbc);
        gbc.gridx++;
        gbc.gridwidth++;
        describe(scanOrder, order -> order == ScanOrder.ROW_MAJOR ? SCAN_ROW : SCAN_COLUMN, SCAN_HINT);
        scanOrder.addActionListener(e -> refreshPreview());
        form.add(scanOrder, gbc);

        tab.add(form, BorderLayout.CENTER);
        tab.add(previewPanel, BorderLayout.EAST);
        return tab;
    }

    private JPanel buildOptionsPanel() {
        final JPanel panel = new JPanel(new GridBagLayout());
        panel.setBorder(BorderFactory.createTitledBorder(loc.text("dialog.param.title")));
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.insets = new Insets(3, 4, 3, 4);

        // Row 0: Param Name & ID
        gbc.gridy = 0;
        gbc.gridx = 0;
        panel.add(new JLabel(loc.text("dialog.param.name")), gbc);
        gbc.gridx = 1;
        panel.add(txtParamName, gbc);

        gbc.gridx = 2;
        panel.add(new JLabel(loc.text("dialog.param.id")), gbc);
        gbc.gridx = 3;
        panel.add(txtParamId, gbc);

        gbc.gridy = 1;
        gbc.gridx = 0;
        chkRepeat.setText(loc.text("dialog.param.repeat"));
        chkRepeat.setToolTipText(loc.text(REPEAT_HINT));
        panel.add(chkRepeat, gbc);
        gbc.gridx++;
        chkFlipVertical.setText(loc.text(FLIP));
        chkFlipVertical.setToolTipText(loc.text(FLIP_HINT));
        panel.add(chkFlipVertical, gbc);

        gbc.gridx = 2;
        panel.add(new JLabel(loc.text("dialog.strategy.display")), gbc);
        gbc.gridx = 3;
        describe(comboStrategy, mode -> mode == DisplayStrategy.STEP_FLIPBOOK ? STEP : CROSSFADE, TRANSITION_HINT);
        panel.add(comboStrategy, gbc);

        // Row 2: Binding Mode & Part Name
        gbc.gridy = 2;
        gbc.gridx = 0;
        panel.add(new JLabel(loc.text("dialog.strategy.bindingMode")), gbc);
        gbc.gridx = 1;
        comboBinding.setSelectedItem(KeyformBindingMode.LOCAL_NEIGHBORHOOD);
        describe(comboBinding, mode -> mode == KeyformBindingMode.LOCAL_NEIGHBORHOOD ? LOCAL : FULL, BINDING_HINT);
        panel.add(comboBinding, gbc);

        gbc.gridx = 2;
        panel.add(new JLabel(loc.text("dialog.placement.partName")), gbc);
        gbc.gridx = 3;
        panel.add(txtPartName, gbc);

        // Row 3: Anchor & Draw Order
        gbc.gridy = 3;
        gbc.gridx = 0;
        panel.add(new JLabel(loc.text("dialog.placement.anchor")), gbc);
        gbc.gridx = 1;
        describe(comboAnchor, anchor -> ANCHOR_PREFIX + anchor.name().toLowerCase(Locale.ROOT), ANCHOR_HINT);
        panel.add(comboAnchor, gbc);

        gbc.gridx = 2;
        panel.add(new JLabel(loc.text("dialog.placement.drawOrder")), gbc);
        gbc.gridx = 3;
        panel.add(spinDrawOrder, gbc);

        return panel;
    }

    private JPanel buildButtonPanel() {
        final JPanel p = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        btnImport = new JButton(loc.text("dialog.import"));
        final JButton btnCancel = new JButton(loc.text("dialog.cancel"));

        btnImport.addActionListener(e -> onImportConfirmed());
        btnCancel.addActionListener(e -> dispose());

        p.add(btnImport);
        p.add(btnCancel);
        return p;
    }

    private void chooseSpriteSheet() {
        final JFileChooser chooser = new JFileChooser();
        final File defaultDocs = new File(System.getProperty("user.home"), "Documents");
        if (defaultDocs.exists()) {
            chooser.setCurrentDirectory(defaultDocs);
        }
        chooser.setFileFilter(new FileNameExtensionFilter(loc.text("dialog.file.filter.spriteSheet"), "png"));
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            final File f = chooser.getSelectedFile();
            if (f != null && f.exists()) {
                loadSpriteSheet(f);
            }
        }
    }

    void loadSpriteSheet(final File file) {
        final long generation = ++sheetLoadGeneration;
        if (activeSheetLoader != null) {
            activeSheetLoader.cancel(true);
        }
        inlineFailureMessage = null;
        loadingSpriteSheet = true;
        txtSheetPath.setText(loc.text(STATUS_LOADING_SPRITE_SHEET));
        previewPanel.setLoading(true);
        refreshWizardState();
        activeSheetLoader = loadSpriteSheetAsync(
                file,
                loc,
                spriteSheetReader,
                decoded -> {
                    if (generation != sheetLoadGeneration || !isDisplayable()) {
                        return;
                    }
                    activeSheetLoader = null;
                    loadingSpriteSheet = false;
                    currentSpriteSheet = decoded;
                    currentSpriteSheetFile = file;
                    txtSheetPath.setText(file.getAbsolutePath());
                    previewPanel.setLoading(false);
                    refreshPreview();
                    refreshWizardState();
                },
                errorMessage -> {
                    if (generation != sheetLoadGeneration || !isDisplayable()) {
                        return;
                    }
                    activeSheetLoader = null;
                    loadingSpriteSheet = false;
                    restoreSheetPathText();
                    previewPanel.setLoading(false);
                    showInlineFailure(errorMessage);
                },
                () -> {
                    if (generation != sheetLoadGeneration || !isDisplayable()) {
                        return;
                    }
                    activeSheetLoader = null;
                    loadingSpriteSheet = false;
                    restoreSheetPathText();
                    previewPanel.setLoading(false);
                    refreshWizardState();
                });
    }

    private void restoreSheetPathText() {
        txtSheetPath.setText(currentSpriteSheetFile != null ? currentSpriteSheetFile.getAbsolutePath() : "");
    }

    /**
     * Decodes a sprite sheet image off the Swing EDT and delivers the decoded image or a
     * localized error message back on the EDT. Rejects {@code null} decode results.
     */
    static SwingWorker<BufferedImage, Void> loadSpriteSheetAsync(
            final File file,
            final PluginLocalization localization,
            final Consumer<BufferedImage> onSuccess,
            final Consumer<String> onError) {
        return loadSpriteSheetAsync(file, localization, ImageIO::read, onSuccess, onError, () -> {});
    }

    static SwingWorker<BufferedImage, Void> loadSpriteSheetAsync(
            final File file,
            final PluginLocalization localization,
            final SpriteSheetReader reader,
            final Consumer<BufferedImage> onSuccess,
            final Consumer<String> onError,
            final Runnable onCancel) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(localization, "localization");
        Objects.requireNonNull(reader, "reader");
        Objects.requireNonNull(onSuccess, "onSuccess");
        Objects.requireNonNull(onError, "onError");
        Objects.requireNonNull(onCancel, "onCancel");
        final SwingWorker<BufferedImage, Void> worker = new SwingWorker<>() {
            @Override
            protected BufferedImage doInBackground() throws IOException {
                return reader.read(file);
            }

            @Override
            protected void done() {
                if (isCancelled()) {
                    onCancel.run();
                    return;
                }
                try {
                    final BufferedImage decoded = get();
                    if (decoded == null) {
                        onError.accept(localization.format(
                                "status.loadSpriteSheetFailed", localization.text("status.invalidImage")));
                        return;
                    }
                    onSuccess.accept(decoded);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    onCancel.run();
                } catch (ExecutionException failure) {
                    final Throwable cause = failure.getCause();
                    final String detail = cause != null
                                    && cause.getMessage() != null
                                    && !cause.getMessage().isBlank()
                            ? cause.getMessage()
                            : localization.text("status.invalidImage");
                    onError.accept(localization.format("status.loadSpriteSheetFailed", detail));
                }
            }
        };
        worker.execute();
        return worker;
    }

    private ValidationResult validateForm() {
        if (loadingSpriteSheet) {
            return ValidationResult.invalid(loc.text(STATUS_LOADING_SPRITE_SHEET), StatusSeverity.INFO, null);
        }
        if (txtParamName.getText().trim().isEmpty()) {
            return ValidationResult.invalid(loc.text(VALIDATION_PARAM_NAME), StatusSeverity.WARNING, txtParamName);
        }
        if (txtParamId.getText().trim().isEmpty()) {
            return ValidationResult.invalid(loc.text(VALIDATION_PARAM_ID), StatusSeverity.WARNING, txtParamId);
        }
        if (txtPartName.getText().trim().isEmpty()) {
            return ValidationResult.invalid(loc.text(VALIDATION_PART_NAME), StatusSeverity.WARNING, txtPartName);
        }
        if (!isDrawOrderValid()) {
            return ValidationResult.invalid(
                    loc.text(VALIDATION_DRAW_ORDER), StatusSeverity.WARNING, drawOrderFocusComponent());
        }
        if (tabbedPane.getSelectedIndex() == 0) {
            if (currentSpriteSheet == null) {
                return ValidationResult.invalid(loc.text("status.noFrames"), StatusSeverity.INFO, btnBrowse);
            }
        } else if (imageListPanel.getFiles().isEmpty()) {
            return ValidationResult.invalid(loc.text("status.noFrames"), StatusSeverity.INFO, imageListPanel);
        }
        return ValidationResult.ok();
    }

    private boolean isDrawOrderValid() {
        if (spinDrawOrder.getEditor() instanceof JSpinner.DefaultEditor editor) {
            final JFormattedTextField textField = editor.getTextField();
            final String text = textField.getText().trim();
            if (text.isEmpty()) {
                return false;
            }
            final JFormattedTextField.AbstractFormatter formatter = textField.getFormatter();
            if (formatter != null) {
                try {
                    final Object parsed = formatter.stringToValue(text);
                    if (!(parsed instanceof Number number)) {
                        return false;
                    }
                    final int value = number.intValue();
                    if (value < DRAW_ORDER_MIN || value > DRAW_ORDER_MAX) {
                        return false;
                    }
                } catch (ParseException ex) {
                    return false;
                }
            }
        }
        final Object raw = spinDrawOrder.getValue();
        if (!(raw instanceof Number number)) {
            return false;
        }
        final int value = number.intValue();
        return value >= DRAW_ORDER_MIN && value <= DRAW_ORDER_MAX;
    }

    private Component drawOrderFocusComponent() {
        if (spinDrawOrder.getEditor() instanceof JSpinner.DefaultEditor editor) {
            return editor.getTextField();
        }
        return spinDrawOrder;
    }

    private void refreshWizardState() {
        final ValidationResult validation = validateForm();
        if (btnImport != null) {
            btnImport.setEnabled(validation.valid());
        }
        if (loadingSpriteSheet) {
            updateStatusBanner(loc.text(STATUS_LOADING_SPRITE_SHEET), StatusSeverity.INFO);
        } else if (inlineFailureMessage != null && !inlineFailureMessage.isBlank()) {
            updateStatusBanner(inlineFailureMessage, StatusSeverity.ERROR);
        } else if (!validation.valid()) {
            updateStatusBanner(validation.message(), validation.severity());
        } else {
            updateStatusBanner("", StatusSeverity.NONE);
        }
    }

    private void updateStatusBanner(final String message, final StatusSeverity severity) {
        statusSeverity = severity;
        statusLabel.setText(message);
        applyStatusBannerTheme();
    }

    private void applyStatusBannerTheme() {
        final boolean dark = TurboismThemeTokens.isDark();
        if (statusSeverity == StatusSeverity.NONE) {
            statusBanner.setOpaque(false);
            statusBanner.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
            statusLabel.setForeground(TurboismThemeTokens.textMuted(dark));
            statusBanner.repaint();
            return;
        }
        final TurboismThemeTokens.BannerColors colors =
                switch (statusSeverity) {
                    case ERROR -> TurboismThemeTokens.errorBanner(dark);
                    case WARNING -> TurboismThemeTokens.warningBanner(dark);
                    case INFO -> TurboismThemeTokens.infoBanner(dark);
                    case NONE -> TurboismThemeTokens.infoBanner(dark);
                };
        statusBanner.setOpaque(true);
        statusBanner.setBackground(colors.background());
        statusBanner.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(colors.border()), BorderFactory.createEmptyBorder(3, 7, 3, 7)));
        statusLabel.setForeground(colors.foreground());
        statusBanner.repaint();
    }

    private void showInlineFailure(final String message) {
        inlineFailureMessage = message;
        refreshWizardState();
    }

    private void refreshPreview() {
        if (currentSpriteSheet == null) return;
        final int rows = ((Number) spinRows.getValue()).intValue();
        final int cols = ((Number) spinCols.getValue()).intValue();
        final int fc = ((Number) spinFrameCount.getValue()).intValue();
        final boolean colMajor = scanOrder.getSelectedItem() == ScanOrder.COLUMN_MAJOR;

        final SpriteSheetConfig cfg = new SpriteSheetConfig(rows, cols, fc, colMajor);
        previewPanel.update(currentSpriteSheet, cfg);
    }

    void onImportConfirmed() {
        final ValidationResult validation = validateForm();
        if (!validation.valid()) {
            inlineFailureMessage = null;
            refreshWizardState();
            if (validation.focusTarget() != null) {
                validation.focusTarget().requestFocusInWindow();
            }
            return;
        }
        inlineFailureMessage = null;
        refreshWizardState();

        if (tabbedPane.getSelectedIndex() == 0) {
            // Sprite Sheet Mode
            final int rows = ((Number) spinRows.getValue()).intValue();
            final int cols = ((Number) spinCols.getValue()).intValue();
            final int fc = ((Number) spinFrameCount.getValue()).intValue();
            final boolean colMajor = scanOrder.getSelectedItem() == ScanOrder.COLUMN_MAJOR;
            final SpriteSheetConfig cfg = new SpriteSheetConfig(rows, cols, fc, colMajor);

            final BufferedImage sheet = currentSpriteSheet;
            prepare(cfg.frameCount(), (cancelled, count) -> SpriteSheetSlicer.prepare(sheet, cfg, cancelled, count));
        } else {
            // Image Sequence Mode
            final List<File> files = imageListPanel.getFiles();
            prepare(files.size(), (cancelled, count) -> FrameSequence.prepare(files, cancelled, count));
        }
    }

    private static final String IMPORT = "dialog.import";
    private static final String CANCEL = "dialog.cancel";
    private static final String FAILED = "status.failed";
    private static final int START = 0;
    private static final int LAST_OFFSET = 1;

    @FunctionalInterface
    private interface Preparation {
        List<? extends FrameSource> run(BooleanSupplier cancelled, IntConsumer count) throws IOException;
    }

    private void prepare(final int total, final Preparation preparation) {
        final var progress = new TurboismProgressDialog(loc.text(IMPORT), loc.text(IMPORT));
        final var display = new ImportProgress(loc, progress);
        display.update(FrameProgress.Stage.PREPARE, START, total);
        final JButton cancel = new JButton(loc.text(CANCEL));
        final SwingWorker<List<? extends FrameSource>, Integer> worker = new SwingWorker<>() {
            @Override
            protected List<? extends FrameSource> doInBackground() throws IOException {
                return preparation.run(this::isCancelled, this::publish);
            }

            @Override
            protected void process(List<Integer> counts) {
                if (cancel.isEnabled() && !isCancelled()) {
                    display.update(FrameProgress.Stage.PREPARE, counts.get(counts.size() - LAST_OFFSET), total);
                }
            }

            @Override
            protected void done() {
                final ImportOutcome outcome;
                try (progress) {
                    if (isCancelled() || !FrameAnimationDialog.this.isShowing()) return;
                    final var frames = get();
                    cancel.setEnabled(false);
                    final FrameAnimationImportPlan importPlan = plan(frames);
                    outcome = importer != null
                            ? Objects.requireNonNull(
                                    importer.apply(importPlan, display), "importer returned null outcome")
                            : ImportOutcome.success();
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (ExecutionException failure) {
                    final Throwable cause = failure.getCause() != null ? failure.getCause() : failure;
                    showFailure(cause);
                    return;
                } catch (IllegalArgumentException failure) {
                    showFailure(failure);
                    return;
                } catch (RuntimeException failure) {
                    showFailure(failure);
                    return;
                }
                if (outcome instanceof ImportOutcome.Failure failure) {
                    showInlineFailure(failure.message());
                    return;
                }
                dispose();
            }
        };
        cancel.addActionListener(event -> worker.cancel(true));
        worker.execute();
        progress.showModal(this, cancel);
        if (!worker.isDone()) worker.cancel(true);
    }

    private void showFailure(final Throwable failure) {
        final String detail = failure != null
                        && failure.getMessage() != null
                        && !failure.getMessage().isBlank()
                ? failure.getMessage()
                : (failure != null ? failure.getClass().getSimpleName() : "");
        showInlineFailure(loc.format(FAILED, detail));
    }

    JButton importButtonForTest() {
        return btnImport;
    }

    JLabel statusLabelForTest() {
        return statusLabel;
    }

    JTextField sheetPathFieldForTest() {
        return txtSheetPath;
    }

    JTextField paramNameFieldForTest() {
        return txtParamName;
    }

    JTextField paramIdFieldForTest() {
        return txtParamId;
    }

    JTextField partNameFieldForTest() {
        return txtPartName;
    }

    JSpinner drawOrderSpinnerForTest() {
        return spinDrawOrder;
    }

    JTabbedPane tabbedPaneForTest() {
        return tabbedPane;
    }

    SpriteSheetPreviewPanel previewPanelForTest() {
        return previewPanel;
    }

    ImageSequenceListPanel imageListPanelForTest() {
        return imageListPanel;
    }

    BufferedImage currentSpriteSheetForTest() {
        return currentSpriteSheet;
    }

    SwingWorker<BufferedImage, Void> activeSheetLoaderForTest() {
        return activeSheetLoader;
    }

    void setSpriteSheetReaderForTest(final SpriteSheetReader reader) {
        this.spriteSheetReader = Objects.requireNonNull(reader, "reader");
    }

    private FrameAnimationImportPlan plan(final List<? extends FrameSource> frames) {
        final String paramId = txtParamId.getText().trim();
        final String paramName = txtParamName.getText().trim();
        final String partName = txtPartName.getText().trim();
        final boolean repeat = chkRepeat.isSelected();
        final DisplayStrategy strategy = (DisplayStrategy) comboStrategy.getSelectedItem();
        final KeyformBindingMode bindingMode = (KeyformBindingMode) comboBinding.getSelectedItem();
        final AnchorPoint anchor = (AnchorPoint) comboAnchor.getSelectedItem();
        final int drawOrder = ((Number) spinDrawOrder.getValue()).intValue();
        final boolean flipVertical = chkFlipVertical.isSelected();

        final ParameterConfig paramCfg = ParameterConfig.ofFrames(paramId, paramName, frames.size(), repeat);
        return new FrameAnimationImportPlan(
                partName, frames, paramCfg, strategy, bindingMode, anchor, 0f, 0f, drawOrder, flipVertical);
    }
}
