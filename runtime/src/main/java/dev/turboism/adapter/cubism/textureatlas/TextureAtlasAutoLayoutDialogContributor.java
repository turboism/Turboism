package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithm;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithmRegistry;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutQuality;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasRotationMode;
import java.awt.Component;
import java.awt.Container;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.ResourceBundle;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSeparator;
import javax.swing.JTextField;
import javax.swing.SwingConstants;

/**
 * Loader-neutral ingress contributing the algorithm selector and parallel-search
 * checkbox into the native automatic-layout settings dialog.
 *
 * <p>The algorithm list is read live from {@link TextureAtlasLayoutAlgorithmRegistry}:
 * any plugin-registered algorithm appears in the combo. The parallel checkbox is
 * enabled only while the selected algorithm declares {@code supportsParallel};
 * selecting a non-parallel algorithm (for example the native pass-through) unchecks
 * and disables the control. Rotation granularity, lock preset, scale mode,
 * auto-scale tolerance/max-try, and kernel selection are enabled only while the
 * selected algorithm declares {@code supportsPolygonOptions}; the bridged values
 * are ignored by every other planner. All static UI strings come from the
 * runtime resource bundle
 * {@code dev.turboism.adapter.cubism.textureatlas.messages}.</p>
 */
public final class TextureAtlasAutoLayoutDialogContributor {

    /** Shared bridge keys mirroring the runtime-owned selection for host-side observers. */
    public static final String ALGORITHM_KEY = "dev.turboism.texture-atlas.dialog.algorithm";

    /** Parallel key. */
    public static final String PARALLEL_KEY = "dev.turboism.texture-atlas.dialog.parallel";
    /** Quality key. */
    public static final String QUALITY_KEY = "dev.turboism.texture-atlas.dialog.quality";
    /** Rotation key. */
    public static final String ROTATION_KEY = "dev.turboism.texture-atlas.dialog.rotation";
    /** Lock preset key. */
    public static final String LOCK_PRESET_KEY = "dev.turboism.texture-atlas.dialog.lock-preset";
    /** Auto scale key. */
    public static final String AUTO_SCALE_KEY = "dev.turboism.texture-atlas.dialog.auto-scale";
    /** Fixed scale percent key. */
    public static final String FIXED_SCALE_PERCENT_KEY = "dev.turboism.texture-atlas.dialog.fixed-scale-percent";
    /** Auto scale tolerance key. */
    public static final String AUTO_SCALE_TOLERANCE_KEY = "dev.turboism.texture-atlas.dialog.auto-scale-tolerance";
    /** Auto scale max try key. */
    public static final String AUTO_SCALE_MAX_TRY_KEY = "dev.turboism.texture-atlas.dialog.auto-scale-max-try";
    /** Kernel key. */
    public static final String KERNEL_KEY = "dev.turboism.texture-atlas.dialog.kernel";
    /** Validation observer key. */
    public static final String VALIDATION_OBSERVER_KEY = "dev.turboism.texture-atlas.dialog.validation-observer";
    /** Algo native. */
    public static final String ALGO_NATIVE =
            dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSelection.NATIVE_ALGORITHM_ID;
    /** Algo maxrects. */
    public static final String ALGO_MAXRECTS = "maxrects";

    /** Lock-preset names mirrored by the dalsoo plugin's PolygonLayoutLockPreset. */
    private static final String[] LOCK_PRESETS = {"NONE", "ALL", "ANGLE", "SCALE", "ANGLE_SCALE", "POS_ANGLE"};
    /** Kernel ids mirrored by the dalsoo plugin settings (useAbey). */
    private static final String[] KERNELS = {"abey", "dalalah"};

    private static final String[] SCALE_MODES = {"auto", "fixed"};
    private static final int MAX_FIXED_SCALE_PERCENT = 800;
    private static final int MAX_AUTO_SCALE_TRY = 64;
    private static final String DEFAULT_TOLERANCE = "0.005";

    private static final int SPACER_ROW = 5;
    private static final int CONTRIBUTED_ROWS = 11;

    private final RuntimeTextureAtlasLayoutAlgorithmRegistry registry;
    private final TextureAtlasAutoLayoutSelection selection;
    private final ResourceBundle bundle;

    /**
     * Creates a new {@code TextureAtlasAutoLayoutDialogContributor} instance.
     *
     * @param registry the registry
     * @param locale the locale
     */
    public TextureAtlasAutoLayoutDialogContributor(
            final RuntimeTextureAtlasLayoutAlgorithmRegistry registry, final Locale locale) {
        this.registry = Objects.requireNonNull(registry, "registry");
        this.selection = registry.selectionState();
        this.bundle = ResourceBundle.getBundle(
                "dev.turboism.adapter.cubism.textureatlas.messages", locale == null ? Locale.getDefault() : locale);
    }

    /**
     * Loader-neutral ingress entry; fails open on any non-JDialog or UI failure.
     *
     * @return the ingress
     */
    public java.util.function.Consumer<Object> ingress() {
        return this::contribute;
    }

    private void contribute(final Object dialog) {
        try {
            inject(Objects.requireNonNull(dialog, "dialog"));
        } catch (RuntimeException | LinkageError failure) {
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "texture-atlas", "Texture-atlas dialog contribution failed safely", failure);
        }
    }

    private void inject(final Object dialog) {
        if (!(dialog instanceof JDialog jDialog)) {
            return;
        }
        final JPanel center = findGridBagPanel(jDialog.getContentPane());
        if (center == null) {
            return;
        }
        injectInto(center);

        jDialog.pack();
        jDialog.setMinimumSize(jDialog.getSize());
        center.revalidate();
        center.repaint();
    }

    void injectInto(final JPanel center) {
        if (!(center.getLayout() instanceof GridBagLayout layout)) {
            return;
        }

        final List<TextureAtlasLayoutAlgorithm> algorithms = registry.algorithms();
        if (algorithms.isEmpty()) {
            return;
        }

        // Host versions can add native options after row 5. Append after every
        // occupied native row, moving only the legacy empty spacer to the end.
        int firstRow = SPACER_ROW;
        for (Component component : center.getComponents()) {
            final GridBagConstraints constraints = layout.getConstraints(component);
            if (isLegacySpacer(component, constraints)) continue;
            firstRow = Math.max(firstRow, constraints.gridy + Math.max(1, constraints.gridheight));
        }
        for (Component component : center.getComponents()) {
            final GridBagConstraints constraints = layout.getConstraints(component);
            if (isLegacySpacer(component, constraints)) {
                constraints.gridy = firstRow + CONTRIBUTED_ROWS;
                layout.setConstraints(component, constraints);
            }
        }

        final int insetY = 4;

        final JSeparator separator = new JSeparator(SwingConstants.HORIZONTAL);
        final GridBagConstraints separatorConstraints = new GridBagConstraints();
        separatorConstraints.gridx = 0;
        separatorConstraints.gridy = firstRow;
        separatorConstraints.gridwidth = 3;
        separatorConstraints.fill = GridBagConstraints.HORIZONTAL;
        separatorConstraints.insets = new Insets(insetY + 4, 0, insetY + 4, 0);
        center.add(separator, separatorConstraints);

        final JLabel algorithmLabel = new JLabel(bundle.getString("dialog.algorithm.label"));
        final GridBagConstraints labelConstraints = new GridBagConstraints();
        labelConstraints.gridx = 0;
        labelConstraints.gridy = firstRow + 1;
        labelConstraints.anchor = GridBagConstraints.WEST;
        labelConstraints.insets = new Insets(insetY, 0, insetY, 12);
        center.add(algorithmLabel, labelConstraints);

        // Index 0 is the synthetic native entry; plugin registrations follow.
        final String[] names = new String[algorithms.size() + 1];
        names[0] = bundle.getString("dialog.algorithm.native");
        for (int i = 0; i < algorithms.size(); i++) {
            names[i + 1] = algorithms.get(i).displayName();
        }
        final JComboBox<String> algorithmCombo = new JComboBox<>(names);
        final dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSelection current = selection.selection();
        int initialIndex = 0;
        for (int i = 0; i < algorithms.size(); i++) {
            if (algorithms.get(i).id().equals(current.algorithmId())) {
                initialIndex = i + 1;
                break;
            }
        }
        algorithmCombo.setSelectedIndex(initialIndex);
        algorithmCombo.setToolTipText(bundle.getString("dialog.algorithm.tooltip"));
        if (current.algorithmId() != null) {
            HostSlotRegistry.put(ALGORITHM_KEY, current.algorithmId());
        }

        final TextureAtlasRotationMode[] rotations = TextureAtlasRotationMode.values();
        final String[] rotationLabels = new String[rotations.length];
        for (int i = 0; i < rotations.length; i++) {
            rotationLabels[i] = bundle.getString(
                    "dialog.rotation.option." + rotations[i].name().toLowerCase(Locale.ROOT));
        }
        final JComboBox<String> rotationCombo = new JComboBox<>(rotationLabels);
        rotationCombo.setSelectedIndex(
                indexOf(rotations, readOption(ROTATION_KEY, TextureAtlasRotationMode.QUARTER.name())));
        rotationCombo.setToolTipText(bundle.getString("dialog.rotation.tooltip"));

        final TextureAtlasLayoutQuality[] qualities = TextureAtlasLayoutQuality.values();
        final String[] qualityLabels = new String[qualities.length];
        for (int i = 0; i < qualities.length; i++) {
            qualityLabels[i] = bundle.getString(
                    "dialog.quality.option." + qualities[i].name().toLowerCase(Locale.ROOT));
        }
        final JComboBox<String> qualityCombo = new JComboBox<>(qualityLabels);
        qualityCombo.setSelectedIndex(
                indexOfQuality(readOption(QUALITY_KEY, TextureAtlasLayoutQuality.BALANCED.name())));
        qualityCombo.setToolTipText(bundle.getString("dialog.quality.tooltip"));

        final String[] lockLabels = new String[LOCK_PRESETS.length];
        for (int i = 0; i < LOCK_PRESETS.length; i++) {
            lockLabels[i] = bundle.getString("dialog.lock.option." + LOCK_PRESETS[i].toLowerCase(Locale.ROOT));
        }
        final JComboBox<String> lockCombo = new JComboBox<>(lockLabels);
        lockCombo.setSelectedIndex(indexOf(LOCK_PRESETS, readOption(LOCK_PRESET_KEY, LOCK_PRESETS[0])));
        lockCombo.setToolTipText(bundle.getString("dialog.lock.tooltip"));

        final String[] scaleModeLabels = {
            bundle.getString("dialog.scale-mode.option.auto"), bundle.getString("dialog.scale-mode.option.fixed")
        };
        final JComboBox<String> scaleModeCombo = new JComboBox<>(scaleModeLabels);
        scaleModeCombo.setSelectedIndex("false".equals(readOption(AUTO_SCALE_KEY, "true")) ? 1 : 0);
        scaleModeCombo.setToolTipText(bundle.getString("dialog.scale-mode.tooltip"));

        final JTextField fixedScaleField = new JTextField(readOption(FIXED_SCALE_PERCENT_KEY, "100"), 6);
        fixedScaleField.setToolTipText(bundle.getString("dialog.fixed-scale.tooltip"));
        final JTextField toleranceField = new JTextField(toleranceText(readOption(AUTO_SCALE_TOLERANCE_KEY, null)), 6);
        toleranceField.setToolTipText(bundle.getString("dialog.auto-scale-tolerance.tooltip"));
        final JTextField maxTryField = new JTextField(readOption(AUTO_SCALE_MAX_TRY_KEY, "0"), 6);
        maxTryField.setToolTipText(bundle.getString("dialog.auto-scale-max-try.tooltip"));

        final String[] kernelLabels = {
            bundle.getString("dialog.kernel.option.abey"), bundle.getString("dialog.kernel.option.dalalah")
        };
        final JComboBox<String> kernelCombo = new JComboBox<>(kernelLabels);
        kernelCombo.setSelectedIndex(indexOf(KERNELS, readOption(KERNEL_KEY, KERNELS[0])));
        kernelCombo.setToolTipText(bundle.getString("dialog.kernel.tooltip"));

        final JCheckBox parallelCheck = new JCheckBox(bundle.getString("dialog.parallel.check"), current.parallel());
        parallelCheck.setToolTipText(bundle.getString("dialog.parallel.tooltip"));

        final Runnable publishSelection = () -> {
            final int index = algorithmCombo.getSelectedIndex();
            // The synthetic native entry uses the "native" id (never a real registration):
            // dispatch resolves a missing id to the native fallback, and an explicit
            // native choice stays distinguishable from an unset selection.
            final String algorithmId = index <= 0
                    ? ALGO_NATIVE
                    : algorithms.get(Math.min(index - 1, algorithms.size() - 1)).id();
            final dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSelection next =
                    new dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSelection(
                            algorithmId, parallelCheck.isSelected());
            selection.select(next);
            // Mirror the runtime-owned selection onto the bridge keys for host-side observers.
            HostSlotRegistry.put(ALGORITHM_KEY, algorithmId);
            HostSlotRegistry.put(PARALLEL_KEY, String.valueOf(next.parallel()));
        };

        final Runnable syncControls = () -> {
            final int index = algorithmCombo.getSelectedIndex();
            final TextureAtlasLayoutAlgorithm selected =
                    index <= 0 ? null : algorithms.get(Math.min(index - 1, algorithms.size() - 1));
            final boolean supported = selected != null && selected.supportsParallel();
            parallelCheck.setEnabled(supported);
            if (!supported && parallelCheck.isSelected()) {
                parallelCheck.setSelected(false);
                publishSelection.run();
            }
            // polygon-option controls only apply to algorithms declaring
            // supportsPolygonOptions; other selections leave them disabled and
            // the bridged values are ignored by every other planner
            final boolean polygon = selected != null && selected.supportsPolygonOptions();
            final boolean autoScale = !"false".equals(readOption(AUTO_SCALE_KEY, "true"));
            rotationCombo.setEnabled(polygon);
            qualityCombo.setEnabled(polygon);
            lockCombo.setEnabled(polygon);
            scaleModeCombo.setEnabled(polygon);
            fixedScaleField.setEnabled(polygon && !autoScale);
            toleranceField.setEnabled(polygon && autoScale);
            maxTryField.setEnabled(polygon && autoScale);
            kernelCombo.setEnabled(polygon);
        };
        syncControls.run();

        algorithmCombo.addActionListener(event -> {
            syncControls.run();
            publishSelection.run();
        });
        parallelCheck.addActionListener(event -> publishSelection.run());
        rotationCombo.addActionListener(
                event -> writeOption(ROTATION_KEY, rotations[rotationCombo.getSelectedIndex()].name()));
        qualityCombo.addActionListener(
                event -> writeOption(QUALITY_KEY, qualities[qualityCombo.getSelectedIndex()].name()));
        lockCombo.addActionListener(event -> writeOption(LOCK_PRESET_KEY, LOCK_PRESETS[lockCombo.getSelectedIndex()]));
        scaleModeCombo.addActionListener(event -> {
            writeOption(
                    AUTO_SCALE_KEY, SCALE_MODES[scaleModeCombo.getSelectedIndex()].equals("auto") ? "true" : "false");
            syncControls.run();
        });
        kernelCombo.addActionListener(event -> writeOption(KERNEL_KEY, KERNELS[kernelCombo.getSelectedIndex()]));
        wireIntField(fixedScaleField, FIXED_SCALE_PERCENT_KEY, 1, MAX_FIXED_SCALE_PERCENT);
        wireToleranceField(toleranceField);
        wireIntField(maxTryField, AUTO_SCALE_MAX_TRY_KEY, 0, MAX_AUTO_SCALE_TRY);

        final GridBagConstraints comboConstraints = new GridBagConstraints();
        comboConstraints.gridx = 1;
        comboConstraints.gridy = firstRow + 1;
        comboConstraints.gridwidth = 2;
        comboConstraints.anchor = GridBagConstraints.WEST;
        comboConstraints.weightx = 1.0;
        comboConstraints.insets = new Insets(insetY, 0, insetY, 0);
        center.add(algorithmCombo, comboConstraints);

        addOptionRow(center, firstRow + 2, "dialog.rotation.label", rotationCombo, insetY);
        addOptionRow(center, firstRow + 3, "dialog.lock.label", lockCombo, insetY);
        addOptionRow(center, firstRow + 4, "dialog.scale-mode.label", scaleModeCombo, insetY);
        addOptionRow(center, firstRow + 5, "dialog.fixed-scale.label", fixedScaleField, insetY);
        addOptionRow(center, firstRow + 6, "dialog.auto-scale-tolerance.label", toleranceField, insetY);
        addOptionRow(center, firstRow + 7, "dialog.auto-scale-max-try.label", maxTryField, insetY);
        addOptionRow(center, firstRow + 8, "dialog.kernel.label", kernelCombo, insetY);
        final JLabel parallelLabel = addOptionRow(center, firstRow + 9, "dialog.parallel.label", parallelCheck, insetY);

        addOptionRow(center, firstRow + 10, "dialog.quality.label", qualityCombo, insetY);

        final Map<String, JComponent> optionControls = new LinkedHashMap<>();
        optionControls.put("rotation", rotationCombo);
        optionControls.put("quality", qualityCombo);
        optionControls.put("lockPreset", lockCombo);
        optionControls.put("scaleMode", scaleModeCombo);
        optionControls.put("fixedScale", fixedScaleField);
        optionControls.put("autoScaleTolerance", toleranceField);
        optionControls.put("autoScaleMaxTry", maxTryField);
        optionControls.put("kernel", kernelCombo);
        notifyValidationObserver(new DialogObservation(
                center,
                algorithmLabel,
                algorithmCombo,
                parallelLabel,
                parallelCheck,
                List.copyOf(algorithms),
                Map.copyOf(optionControls)));
    }

    private static boolean isLegacySpacer(final Component component, final GridBagConstraints constraints) {
        return constraints.gridy == SPACER_ROW && component instanceof JPanel panel && panel.getComponentCount() == 0;
    }

    private JLabel addOptionRow(
            final JPanel center, final int gridy, final String labelKey, final JComponent control, final int insetY) {
        final JLabel label = new JLabel(bundle.getString(labelKey));
        final GridBagConstraints labelConstraints = new GridBagConstraints();
        labelConstraints.gridx = 0;
        labelConstraints.gridy = gridy;
        labelConstraints.anchor = GridBagConstraints.WEST;
        labelConstraints.insets = new Insets(insetY, 0, insetY, 12);
        center.add(label, labelConstraints);
        final GridBagConstraints controlConstraints = new GridBagConstraints();
        controlConstraints.gridx = 1;
        controlConstraints.gridy = gridy;
        controlConstraints.gridwidth = 2;
        controlConstraints.anchor = GridBagConstraints.WEST;
        controlConstraints.weightx = 1.0;
        controlConstraints.insets = new Insets(insetY, 0, insetY, 0);
        center.add(control, controlConstraints);
        return label;
    }

    private static int indexOfQuality(final String name) {
        try {
            return TextureAtlasLayoutQuality.valueOf(name).ordinal();
        } catch (final IllegalArgumentException ignored) {
            return TextureAtlasLayoutQuality.BALANCED.ordinal();
        }
    }

    private static int indexOf(final TextureAtlasRotationMode[] values, final String name) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].name().equals(name)) {
                return i;
            }
        }
        return TextureAtlasRotationMode.QUARTER.ordinal();
    }

    private static int indexOf(final String[] values, final String name) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equalsIgnoreCase(name)) {
                return i;
            }
        }
        return 0;
    }

    private String readOption(final String key, final String fallback) {
        final String registryValue = registry.dialogOption(key);
        if (registryValue != null) {
            return registryValue;
        }
        final String systemValue = System.getProperty(key);
        return systemValue != null ? systemValue : fallback;
    }

    private void writeOption(final String key, final String value) {
        registry.setDialogOption(key, value);
        HostSlotRegistry.put(key, value);
    }

    /** Commits a bounded integer field into its bridge key; invalid input reverts. */
    private void wireIntField(final JTextField field, final String key, final int min, final int max) {
        final Runnable commit = () -> {
            try {
                final int value = Integer.parseInt(field.getText().trim());
                if (value >= min && value <= max) {
                    writeOption(key, String.valueOf(value));
                    return;
                }
            } catch (NumberFormatException ignored) {
            }
            field.setText(readOption(key, String.valueOf(min)));
        };
        field.addActionListener(event -> commit.run());
        field.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(final FocusEvent event) {
                commit.run();
            }
        });
    }

    /** Tolerance is bridged in per-mille (0 falls back to the built-in default). */
    private void wireToleranceField(final JTextField field) {
        final Runnable commit = () -> {
            try {
                final double value = Double.parseDouble(field.getText().trim());
                if (value > 0 && value <= 1 && Double.isFinite(value)) {
                    writeOption(AUTO_SCALE_TOLERANCE_KEY, String.valueOf((int) Math.round(value * 1000)));
                    return;
                }
            } catch (NumberFormatException ignored) {
            }
            field.setText(toleranceText(readOption(AUTO_SCALE_TOLERANCE_KEY, null)));
        };
        field.addActionListener(event -> commit.run());
        field.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(final FocusEvent event) {
                commit.run();
            }
        });
    }

    private static String toleranceText(final String permille) {
        try {
            final int value = Integer.parseInt(permille == null ? "" : permille.trim());
            if (value > 0) {
                return BigDecimal.valueOf(value)
                        .movePointLeft(3)
                        .stripTrailingZeros()
                        .toPlainString();
            }
        } catch (NumberFormatException ignored) {
        }
        return DEFAULT_TOLERANCE;
    }

    private static void notifyValidationObserver(final DialogObservation observation) {
        final Object registered = HostSlotRegistry.get(VALIDATION_OBSERVER_KEY);
        if (!(registered instanceof java.util.function.Consumer<?> consumer)) {
            return;
        }
        // Verified host dialog observer is a Consumer<Object> accepting observation snapshots.
        @SuppressWarnings("unchecked")
        final java.util.function.Consumer<Object> observer = (java.util.function.Consumer<Object>) consumer;
        try {
            observer.accept(observation);
        } catch (RuntimeException | Error failure) {
            dev.turboism.core.runtime.work.FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "texture-atlas", "Texture-atlas dialog validation observer failed safely", failure);
        }
    }

    /**
     * Task-scoped exact-host observation of the injected semantic controls.
     *
     * @param center the center
     * @param algorithmLabel the algorithm label
     * @param algorithmCombo the algorithm combo
     * @param parallelLabel the parallel label
     * @param parallelCheck the parallel check
     * @param algorithms the algorithms
     * @param optionControls the option controls
     */
    public record DialogObservation(
            JPanel center,
            JLabel algorithmLabel,
            JComboBox<String> algorithmCombo,
            JLabel parallelLabel,
            JCheckBox parallelCheck,
            List<TextureAtlasLayoutAlgorithm> algorithms,
            Map<String, JComponent> optionControls) {}

    private static JPanel findGridBagPanel(final Container container) {
        for (Component component : container.getComponents()) {
            if (component instanceof JPanel panel && panel.getLayout() instanceof GridBagLayout) {
                return panel;
            }
        }
        return null;
    }
}
