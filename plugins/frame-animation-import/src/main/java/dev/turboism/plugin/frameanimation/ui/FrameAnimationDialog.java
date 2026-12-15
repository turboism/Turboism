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
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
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

    private final PluginLocalization loc;

    // Sprite sheet tab controls
    private final JTextField txtSheetPath = new JTextField(20);
    private final JSpinner spinRows = new JSpinner(new SpinnerNumberModel(2, 1, 64, 1));
    private final JSpinner spinCols = new JSpinner(new SpinnerNumberModel(4, 1, 64, 1));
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
    private final JComboBox<ScanOrder> scanOrder = new JComboBox<>(ScanOrder.values());
    private final SpriteSheetPreviewPanel previewPanel;
    private BufferedImage currentSpriteSheet;

    // Image sequence tab controls
    private ImageSequenceListPanel imageListPanel;

    // Shared parameter & placement controls
    private final JTextField txtParamName = new JTextField("Frame Animation", 15);
    private final JTextField txtParamId = new JTextField("PARAM_FRAME", 15);
    private final JCheckBox chkRepeat = new JCheckBox();
    private final JComboBox<DisplayStrategy> comboStrategy = new JComboBox<>(DisplayStrategy.values());
    private final JComboBox<KeyformBindingMode> comboBinding = new JComboBox<>(KeyformBindingMode.values());
    private final JTextField txtPartName = new JTextField("Part_FrameAnim", 15);
    private final JComboBox<AnchorPoint> comboAnchor = new JComboBox<>(AnchorPoint.values());
    private final JSpinner spinDrawOrder = new JSpinner(new SpinnerNumberModel(500, 0, 1000, 10));
    private final JCheckBox chkFlipVertical = new JCheckBox();

    private final JTabbedPane tabbedPane = new JTabbedPane();
    private BiConsumer<FrameAnimationImportPlan, FrameProgress> importer;

    public FrameAnimationDialog(final Frame owner, final PluginLocalization localization) {
        this(owner, localization, null);
    }

    public FrameAnimationDialog(
            final Frame owner, final PluginLocalization localization, FramePreferences preferences) {
        super(owner, localization.text("dialog.title"), true);
        TurboismWindowFactory.style(this);
        this.loc = Objects.requireNonNull(localization, "localization");
        this.previewPanel = new SpriteSheetPreviewPanel(localization);

        buildUi();
        if (preferences != null) bindPreferences(preferences);
        pack();
        setMinimumSize(new Dimension(680, 560));
        setLocationRelativeTo(owner);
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

    /** Keeps the wizard open until the import transaction ends. */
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
        chooser.setFileFilter(new FileNameExtensionFilter("PNG Images (*.png)", "png"));
        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            final File f = chooser.getSelectedFile();
            if (f != null && f.exists()) {
                try {
                    currentSpriteSheet = ImageIO.read(f);
                    txtSheetPath.setText(f.getAbsolutePath());
                    refreshPreview();
                } catch (IOException e) {
                    JOptionPane.showMessageDialog(this, "Failed to load sprite sheet: " + e.getMessage());
                }
            }
        }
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
                JOptionPane.showMessageDialog(this, loc.text("status.noFrames"));
                return;
            }
            final int rows = ((Number) spinRows.getValue()).intValue();
            final int cols = ((Number) spinCols.getValue()).intValue();
            final int fc = ((Number) spinFrameCount.getValue()).intValue();
            final boolean colMajor = scanOrder.getSelectedItem() == ScanOrder.COLUMN_MAJOR;
            final SpriteSheetConfig cfg = new SpriteSheetConfig(rows, cols, fc, colMajor);

            final BufferedImage sheet = currentSpriteSheet;
            prepare(cfg.frameCount(), (cancelled, count) -> SpriteSheetSlicer.slice(sheet, cfg, cancelled, count));
        } else {
            // Image Sequence Mode
            final List<File> files = imageListPanel.getFiles();
            if (files.isEmpty()) {
                JOptionPane.showMessageDialog(this, loc.text("status.noFrames"));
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
        JOptionPane.showMessageDialog(this, loc.format(FAILED, failure.getMessage()));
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
