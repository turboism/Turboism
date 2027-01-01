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
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismProgressDialog;
import dev.turboism.sdk.ui.window.TurboismWindowFactory;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.function.BiConsumer;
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
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTabbedPane;
import javax.swing.JTextField;
import javax.swing.SpinnerNumberModel;
import javax.swing.SwingWorker;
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
    /** Scan order. */
    private final JComboBox<ScanOrder> scanOrder = new JComboBox<>(ScanOrder.values());
    /** Preview panel. */
    private final SpriteSheetPreviewPanel previewPanel;
    /** Current sprite sheet. */
    private BufferedImage currentSpriteSheet;
    /** Sheet load generation. */
    private long sheetLoadGeneration;
    /** Active sheet loader. */
    private SwingWorker<BufferedImage, Void> activeSheetLoader;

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
    /** Importer. */
    private BiConsumer<FrameAnimationImportPlan, FrameProgress> importer;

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
        TurboismWindowFactory.style(this);
        this.loc = Objects.requireNonNull(localization, "localization");
        this.previewPanel = new SpriteSheetPreviewPanel(localization);

        buildUi();
        if (preferences != null) bindPreferences(preferences);
        pack();
        setMinimumSize(new Dimension(680, 560));
        setLocationRelativeTo(getOwner());
    }

    private static Window resolveOwner(final Window owner) {
        return owner != null ? owner : TurboismWindowFactory.editorOwner();
    }

    @Override
    public void dispose() {
        sheetLoadGeneration++;
        if (activeSheetLoader != null) {
            activeSheetLoader.cancel(true);
            activeSheetLoader = null;
        }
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
     * Keeps the wizard open until the import transaction ends.
     *
     * @param importer the importer
     */
    public void showDialog(final BiConsumer<FrameAnimationImportPlan, FrameProgress> importer) {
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

        // Buttons
        root.add(buildButtonPanel(), BorderLayout.SOUTH);

        setContentPane(root);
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
        final JButton btnBrowse = new JButton(loc.text("dialog.file.choose"));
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
        final JButton btnImport = new JButton(loc.text("dialog.import"));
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

    private void loadSpriteSheet(final File file) {
        final long generation = ++sheetLoadGeneration;
        if (activeSheetLoader != null) {
            activeSheetLoader.cancel(true);
        }
        activeSheetLoader = loadSpriteSheetAsync(
                file,
                loc,
                decoded -> {
                    if (generation != sheetLoadGeneration || !isDisplayable()) {
                        return;
                    }
                    activeSheetLoader = null;
                    currentSpriteSheet = decoded;
                    txtSheetPath.setText(file.getAbsolutePath());
                    refreshPreview();
                },
                errorMessage -> {
                    if (generation != sheetLoadGeneration || !isDisplayable()) {
                        return;
                    }
                    activeSheetLoader = null;
                    showError(errorMessage);
                });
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
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(localization, "localization");
        Objects.requireNonNull(onSuccess, "onSuccess");
        Objects.requireNonNull(onError, "onError");
        final SwingWorker<BufferedImage, Void> worker = new SwingWorker<>() {
            @Override
            protected BufferedImage doInBackground() throws IOException {
                return ImageIO.read(file);
            }

            @Override
            protected void done() {
                if (isCancelled()) {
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

    private void refreshPreview() {
        if (currentSpriteSheet == null) return;
        final int rows = ((Number) spinRows.getValue()).intValue();
        final int cols = ((Number) spinCols.getValue()).intValue();
        final int fc = ((Number) spinFrameCount.getValue()).intValue();
        final boolean colMajor = scanOrder.getSelectedItem() == ScanOrder.COLUMN_MAJOR;

        final SpriteSheetConfig cfg = new SpriteSheetConfig(rows, cols, fc, colMajor);
        previewPanel.update(currentSpriteSheet, cfg);
    }

    private void onImportConfirmed() {
        if (tabbedPane.getSelectedIndex() == 0) {
            // Sprite Sheet Mode
            if (currentSpriteSheet == null) {
                showWarning(loc.text("status.noFrames"));
                return;
            }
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
            if (files.isEmpty()) {
                showWarning(loc.text("status.noFrames"));
                return;
            }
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
                try (progress) {
                    if (isCancelled() || !FrameAnimationDialog.this.isShowing()) return;
                    final var frames = get();
                    cancel.setEnabled(false);
                    importer.accept(plan(frames), display);
                } catch (InterruptedException failure) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (ExecutionException failure) {
                    showFailure(failure.getCause());
                    return;
                } catch (IllegalArgumentException failure) {
                    showFailure(failure);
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

    private void showFailure(Throwable failure) {
        showError(loc.format(FAILED, failure.getMessage()));
    }

    private void showWarning(final String message) {
        JOptionPane.showMessageDialog(this, message, loc.text("dialog.title"), JOptionPane.WARNING_MESSAGE);
    }

    private void showError(final String message) {
        JOptionPane.showMessageDialog(this, message, loc.text("dialog.title"), JOptionPane.ERROR_MESSAGE);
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
