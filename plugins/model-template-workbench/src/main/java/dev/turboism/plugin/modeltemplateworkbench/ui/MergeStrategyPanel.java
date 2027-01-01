package dev.turboism.plugin.modeltemplateworkbench.ui;

import dev.turboism.plugin.modeltemplateworkbench.domain.MergeOptionsConfig;
import dev.turboism.sdk.cubism.template.ModelTemplateService.IdMergeMode;
import dev.turboism.sdk.cubism.template.ModelTemplateService.LabelColorMergeMode;
import dev.turboism.sdk.cubism.template.ModelTemplateService.LabelColorMergeSetting;
import dev.turboism.sdk.cubism.template.ModelTemplateService.NameMergeMode;
import dev.turboism.sdk.ui.appearance.NativeLabelColor;
import dev.turboism.sdk.ui.appearance.PresetColor;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.Objects;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JToggleButton;

/**
 * Configuration panel for {@link IdMergeMode} and the six fine-grained {@code MergeOptions} rules,
 * including one-click reset to host defaults.
 */
public final class MergeStrategyPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient Function<String, String> text;
    private final transient JComboBox<IdModeItem> idMergeModeCombo = new JComboBox<>();
    private final transient JToggleButton expandToggle = new JToggleButton();
    private final transient JButton resetDefaultsButton;
    private final transient JPanel advancedPanel = new JPanel(new GridBagLayout());

    private final transient JComboBox<NameModeItem> physicsModeCombo;
    private final transient JComboBox<NameModeItem> motionSyncModeCombo;
    private final transient LabelColorRow parameterGroupRow;
    private final transient LabelColorRow partRow;
    private final transient LabelColorRow deformerRow;
    private final transient LabelColorRow artMeshRow;

    /**
     * Creates the merge strategy configuration panel initialized to host defaults.
     *
     * @param text localization function
     */
    public MergeStrategyPanel(final Function<String, String> text) {
        super(new BorderLayout(0, 6));
        this.text = Objects.requireNonNull(text, "text");

        setOpaque(false);
        setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(TurboismThemeTokens.borderColor()),
                BorderFactory.createEmptyBorder(8, 10, 8, 10)));

        idMergeModeCombo.addItem(new IdModeItem(IdMergeMode.OVERWRITE, text.apply("merge.idMode.overwrite")));
        idMergeModeCombo.addItem(new IdModeItem(IdMergeMode.ADD, text.apply("merge.idMode.add")));

        physicsModeCombo = createNameModeCombo(text);
        motionSyncModeCombo = createNameModeCombo(text);
        parameterGroupRow = new LabelColorRow(text);
        partRow = new LabelColorRow(text);
        deformerRow = new LabelColorRow(text);
        artMeshRow = new LabelColorRow(text);

        expandToggle.setText(text.apply("merge.advanced.expand"));
        expandToggle.addActionListener(e -> setAdvancedExpanded(expandToggle.isSelected()));

        resetDefaultsButton = new JButton(text.apply("merge.button.resetDefaults"));
        resetDefaultsButton.addActionListener(e -> resetToHostDefaults());

        buildLayout();
        setAdvancedExpanded(false);
    }

    /**
     * Captures the currently selected {@link MergeOptionsConfig}.
     *
     * @return current merge strategy configuration
     */
    public MergeOptionsConfig currentConfig() {
        final IdModeItem idItem = (IdModeItem) idMergeModeCombo.getSelectedItem();
        final NameModeItem physicsItem = (NameModeItem) physicsModeCombo.getSelectedItem();
        final NameModeItem motionSyncItem = (NameModeItem) motionSyncModeCombo.getSelectedItem();
        return new MergeOptionsConfig(
                idItem == null ? IdMergeMode.OVERWRITE : idItem.mode(),
                physicsItem == null ? null : physicsItem.mode(),
                motionSyncItem == null ? null : motionSyncItem.mode(),
                parameterGroupRow.toSetting(),
                partRow.toSetting(),
                deformerRow.toSetting(),
                artMeshRow.toSetting());
    }

    /**
     * Resets {@link IdMergeMode} to {@link IdMergeMode#OVERWRITE} and all six fine-grained options
     * to host defaults ({@code MergeOptions.defaults()}).
     */
    public void resetToHostDefaults() {
        idMergeModeCombo.setSelectedIndex(0);
        physicsModeCombo.setSelectedIndex(0);
        motionSyncModeCombo.setSelectedIndex(0);
        parameterGroupRow.resetToHostDefault();
        partRow.resetToHostDefault();
        deformerRow.resetToHostDefault();
        artMeshRow.resetToHostDefault();
    }

    /**
     * Expands or collapses the six-rule advanced merge options section.
     *
     * @param expanded {@code true} to show advanced options
     */
    public void setAdvancedExpanded(final boolean expanded) {
        expandToggle.setSelected(expanded);
        expandToggle.setText(expanded ? text.apply("merge.advanced.collapse") : text.apply("merge.advanced.expand"));
        advancedPanel.setVisible(expanded);
        revalidate();
        repaint();
    }

    /**
     * Selects the {@link IdMergeMode} programmatically.
     *
     * @param mode desired ID merge mode
     */
    public void setIdMergeMode(final IdMergeMode mode) {
        final IdMergeMode target = mode == null ? IdMergeMode.OVERWRITE : mode;
        for (int i = 0; i < idMergeModeCombo.getItemCount(); i++) {
            if (idMergeModeCombo.getItemAt(i).mode() == target) {
                idMergeModeCombo.setSelectedIndex(i);
                return;
            }
        }
    }

    private void buildLayout() {
        final JPanel topRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        topRow.setOpaque(false);
        topRow.add(new JLabel(text.apply("merge.idMode.label")));
        topRow.add(idMergeModeCombo);
        topRow.add(expandToggle);
        topRow.add(resetDefaultsButton);
        add(topRow, BorderLayout.NORTH);

        advancedPanel.setOpaque(false);
        advancedPanel.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 4, 3, 6);
        gbc.anchor = GridBagConstraints.WEST;
        gbc.fill = GridBagConstraints.HORIZONTAL;

        addNameRow(gbc, 0, text.apply("merge.physics.label"), physicsModeCombo);
        addNameRow(gbc, 1, text.apply("merge.motionSync.label"), motionSyncModeCombo);
        addColorRow(gbc, 2, text.apply("merge.labelColor.parameterGroup"), parameterGroupRow);
        addColorRow(gbc, 3, text.apply("merge.labelColor.part"), partRow);
        addColorRow(gbc, 4, text.apply("merge.labelColor.deformer"), deformerRow);
        addColorRow(gbc, 5, text.apply("merge.labelColor.artMesh"), artMeshRow);

        add(advancedPanel, BorderLayout.CENTER);
    }

    private void addNameRow(
            final GridBagConstraints gbc, final int row, final String label, final JComboBox<NameModeItem> combo) {
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.weightx = 0.0;
        advancedPanel.add(new JLabel(label), gbc);

        gbc.gridx = 1;
        gbc.gridwidth = 2;
        gbc.weightx = 1.0;
        advancedPanel.add(combo, gbc);
        gbc.gridwidth = 1;
    }

    private void addColorRow(
            final GridBagConstraints gbc, final int row, final String label, final LabelColorRow colorRow) {
        gbc.gridx = 0;
        gbc.gridy = row;
        gbc.weightx = 0.0;
        advancedPanel.add(new JLabel(label), gbc);

        gbc.gridx = 1;
        gbc.weightx = 0.6;
        advancedPanel.add(colorRow.modeCombo, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0.4;
        advancedPanel.add(colorRow.colorCombo, gbc);
    }

    private static JComboBox<NameModeItem> createNameModeCombo(final Function<String, String> text) {
        final JComboBox<NameModeItem> combo = new JComboBox<>();
        combo.addItem(new NameModeItem(null, text.apply("merge.option.hostDefault")));
        combo.addItem(new NameModeItem(NameMergeMode.SKIP, text.apply("merge.nameMode.skip")));
        combo.addItem(new NameModeItem(NameMergeMode.RENAME, text.apply("merge.nameMode.rename")));
        return combo;
    }

    private record IdModeItem(IdMergeMode mode, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private record NameModeItem(NameMergeMode mode, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private record ColorModeItem(LabelColorMergeMode mode, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private record LabelColorValueItem(NativeLabelColor color, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    private static final class LabelColorRow {
        private final JComboBox<ColorModeItem> modeCombo = new JComboBox<>();
        private final JComboBox<LabelColorValueItem> colorCombo = new JComboBox<>();

        private LabelColorRow(final Function<String, String> text) {
            modeCombo.addItem(new ColorModeItem(null, text.apply("merge.option.hostDefault")));
            modeCombo.addItem(
                    new ColorModeItem(LabelColorMergeMode.USE_TEMPLATE, text.apply("merge.colorMode.useTemplate")));
            modeCombo.addItem(
                    new ColorModeItem(LabelColorMergeMode.USE_ORIGINAL, text.apply("merge.colorMode.useOriginal")));
            modeCombo.addItem(
                    new ColorModeItem(LabelColorMergeMode.USE_SPECIFIED, text.apply("merge.colorMode.useSpecified")));

            colorCombo.addItem(
                    new LabelColorValueItem(new NativeLabelColor.Default(), text.apply("merge.color.default")));
            for (final PresetColor preset : PresetColor.values()) {
                colorCombo.addItem(new LabelColorValueItem(
                        new NativeLabelColor.Preset(preset),
                        text.apply("merge.color.preset." + preset.name().toLowerCase(java.util.Locale.ROOT))));
            }
            modeCombo.addActionListener(e -> syncColorEnabled());
            syncColorEnabled();
        }

        private void syncColorEnabled() {
            final ColorModeItem item = (ColorModeItem) modeCombo.getSelectedItem();
            colorCombo.setEnabled(item != null && item.mode() == LabelColorMergeMode.USE_SPECIFIED);
        }

        private void resetToHostDefault() {
            modeCombo.setSelectedIndex(0);
            colorCombo.setSelectedIndex(0);
            syncColorEnabled();
        }

        private LabelColorMergeSetting toSetting() {
            final ColorModeItem modeItem = (ColorModeItem) modeCombo.getSelectedItem();
            if (modeItem == null || modeItem.mode() == null) {
                return null;
            }
            final LabelColorValueItem colorItem = (LabelColorValueItem) colorCombo.getSelectedItem();
            final NativeLabelColor color = colorItem == null ? new NativeLabelColor.Default() : colorItem.color();
            return new LabelColorMergeSetting(modeItem.mode(), color);
        }
    }
}
