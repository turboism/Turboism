package dev.turboism.plugin.shapepasteworkbench.ui;

import dev.turboism.plugin.shapepasteworkbench.domain.ShapePasteCapabilities;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePastePreset;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.MirrorAxis;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMirrorPasteConfig;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapePasteAttributeFilter;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JSlider;
import javax.swing.JSpinner;
import javax.swing.SpinnerNumberModel;

/**
 * Right-pane options panel hosting the 11-attribute selective filter, mirror paste configuration,
 * and blend weight / host paste-blend settings controls.
 */
public final class ShapePasteOptionsPanel extends JPanel {

    private static final long serialVersionUID = 1L;

    private final transient Function<String, String> text;

    // 11-attribute filter controls (5.2.00+)
    private final transient JLabel attributeVersionHintLabel = new JLabel();
    private final transient JButton selectAllAttrButton;
    private final transient JButton selectNoneAttrButton;
    private final transient JButton invertAttrButton;
    private final transient JCheckBox attrPositions;
    private final transient JCheckBox attrOpacity;
    private final transient JCheckBox attrDrawOrder;
    private final transient JCheckBox attrMultiplyColor;
    private final transient JCheckBox attrScreenColor;
    private final transient JCheckBox attrRotationAngle;
    private final transient JCheckBox attrRotationScale;
    private final transient JCheckBox attrArtPathWidth;
    private final transient JCheckBox attrArtPathColor;
    private final transient JCheckBox attrArtPathOpacity;
    private final transient JCheckBox attrArtPathCorner;
    private final transient List<JCheckBox> allAttributeCheckBoxes;

    // Mirror controls (5.2.00+)
    private final transient JLabel mirrorVersionHintLabel = new JLabel();
    private final transient JComboBox<MirrorAxis> mirrorAxisCombo = new JComboBox<>(MirrorAxis.values());
    private final transient JSpinner axisPositionSpinner =
            new JSpinner(new SpinnerNumberModel(0.0, -10000.0, 10000.0, 0.5));
    private final transient JCheckBox adjustPointOrderCheck;
    private final transient JCheckBox reflectAngleCheck;

    // Blend weight & host settings controls (5.0.00+)
    private final transient JSlider blendWeightSlider = new JSlider(0, 100, 100);
    private final transient JSpinner blendWeightSpinner = new JSpinner(new SpinnerNumberModel(1.0, 0.0, 1.0, 0.05));
    private final transient JCheckBox overwriteKeyformCheck;
    private final transient JButton readHostSettingsButton;
    private final transient JButton syncHostSettingsButton;

    private transient boolean supportsSelectiveAndMirror = true;
    private transient boolean syncingWeightControls;

    /**
     * Creates the options panel containing attribute filter, mirror, and blend settings cards.
     *
     * @param text localization function
     * @param onReadHostSettings callback invoked when the user clicks Read Host Settings
     * @param onSyncHostSettings callback invoked when the user clicks Sync to Host
     */
    public ShapePasteOptionsPanel(
            final Function<String, String> text, final Runnable onReadHostSettings, final Runnable onSyncHostSettings) {
        super(new GridBagLayout());
        this.text = Objects.requireNonNull(text, "text");
        Objects.requireNonNull(onReadHostSettings, "onReadHostSettings");
        Objects.requireNonNull(onSyncHostSettings, "onSyncHostSettings");
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(0, 6, 0, 6));

        selectAllAttrButton = new JButton(text.apply("attributes.button.selectAll"));
        selectAllAttrButton.addActionListener(e -> setAllAttributes(true));
        selectNoneAttrButton = new JButton(text.apply("attributes.button.selectNone"));
        selectNoneAttrButton.addActionListener(e -> setAllAttributes(false));
        invertAttrButton = new JButton(text.apply("attributes.button.invert"));
        invertAttrButton.addActionListener(e -> invertAttributes());

        attrPositions = new JCheckBox(text.apply("attr.positions"), true);
        attrOpacity = new JCheckBox(text.apply("attr.opacity"), true);
        attrDrawOrder = new JCheckBox(text.apply("attr.drawOrder"), true);
        attrMultiplyColor = new JCheckBox(text.apply("attr.multiplyColor"), true);
        attrScreenColor = new JCheckBox(text.apply("attr.screenColor"), true);
        attrRotationAngle = new JCheckBox(text.apply("attr.rotationAngle"), true);
        attrRotationScale = new JCheckBox(text.apply("attr.rotationScale"), true);
        attrArtPathWidth = new JCheckBox(text.apply("attr.artPathWidth"), true);
        attrArtPathColor = new JCheckBox(text.apply("attr.artPathColor"), true);
        attrArtPathOpacity = new JCheckBox(text.apply("attr.artPathOpacity"), true);
        attrArtPathCorner = new JCheckBox(text.apply("attr.artPathCorner"), true);
        allAttributeCheckBoxes = List.of(
                attrPositions,
                attrOpacity,
                attrDrawOrder,
                attrMultiplyColor,
                attrScreenColor,
                attrRotationAngle,
                attrRotationScale,
                attrArtPathWidth,
                attrArtPathColor,
                attrArtPathOpacity,
                attrArtPathCorner);

        adjustPointOrderCheck = new JCheckBox(text.apply("mirror.adjustPointOrder"), true);
        reflectAngleCheck = new JCheckBox(text.apply("mirror.reflectAngle"), true);
        configureMirrorControls();

        overwriteKeyformCheck = new JCheckBox(text.apply("blend.overwriteKeyform"), true);
        readHostSettingsButton = new JButton(text.apply("blend.button.readHost"));
        readHostSettingsButton.addActionListener(e -> onReadHostSettings.run());
        syncHostSettingsButton = new JButton(text.apply("blend.button.syncHost"));
        syncHostSettingsButton.addActionListener(e -> onSyncHostSettings.run());
        configureWeightControls();

        buildCards();
    }

    /**
     * Reads the current 11-attribute filter from the UI checkboxes.
     *
     * @return attribute filter
     */
    public ShapePasteAttributeFilter currentAttributeFilter() {
        return new ShapePasteAttributeFilter(
                attrPositions.isSelected(),
                attrOpacity.isSelected(),
                attrDrawOrder.isSelected(),
                attrMultiplyColor.isSelected(),
                attrScreenColor.isSelected(),
                attrRotationAngle.isSelected(),
                attrRotationScale.isSelected(),
                attrArtPathWidth.isSelected(),
                attrArtPathColor.isSelected(),
                attrArtPathOpacity.isSelected(),
                attrArtPathCorner.isSelected());
    }

    /**
     * Reads the current mirror paste configuration from the UI controls.
     *
     * @return mirror paste configuration
     */
    public ShapeMirrorPasteConfig currentMirrorConfig() {
        final MirrorAxis axis = (MirrorAxis) mirrorAxisCombo.getSelectedItem();
        if (axis == null || axis == MirrorAxis.NONE) {
            return ShapeMirrorPasteConfig.disabled();
        }
        final float axisPos = ((Number) axisPositionSpinner.getValue()).floatValue();
        return new ShapeMirrorPasteConfig(
                true, axis, axisPos, adjustPointOrderCheck.isSelected(), reflectAngleCheck.isSelected());
    }

    /**
     * Returns the current blend weight in {@code [0.0, 1.0]}.
     *
     * @return blend weight
     */
    public float currentBlendWeight() {
        final double val = ((Number) blendWeightSpinner.getValue()).doubleValue();
        return (float) Math.max(0.0, Math.min(1.0, val));
    }

    /**
     * Returns whether overwrite-keyform is checked.
     *
     * @return {@code true} when overwrite-keyform is selected
     */
    public boolean isOverwriteKeyform() {
        return overwriteKeyformCheck.isSelected();
    }

    /**
     * Sets the overwrite-keyform checkbox state.
     *
     * @param overwrite overwrite flag
     */
    public void setOverwriteKeyform(final boolean overwrite) {
        overwriteKeyformCheck.setSelected(overwrite);
    }

    /**
     * Updates both the blend weight slider and spinner synchronously.
     *
     * @param weight blend weight in {@code [0.0, 1.0]}
     */
    public void setBlendWeightValue(final float weight) {
        final float clamped = Float.isFinite(weight) ? Math.max(0.0f, Math.min(1.0f, weight)) : 1.0f;
        syncingWeightControls = true;
        try {
            blendWeightSpinner.setValue((double) clamped);
            blendWeightSlider.setValue(Math.round(clamped * 100.0f));
        } finally {
            syncingWeightControls = false;
        }
    }

    /**
     * Sets the selected mirror axis.
     *
     * @param axis mirror axis
     */
    public void setMirrorAxis(final MirrorAxis axis) {
        mirrorAxisCombo.setSelectedItem(axis);
    }

    /**
     * Sets all 11 attribute checkboxes to {@code selected}.
     *
     * @param selected checked state
     */
    public void setAllAttributes(final boolean selected) {
        for (final JCheckBox cb : allAttributeCheckBoxes) {
            cb.setSelected(selected);
        }
    }

    /** Inverts all 11 attribute checkboxes. */
    public void invertAttributes() {
        for (final JCheckBox cb : allAttributeCheckBoxes) {
            cb.setSelected(!cb.isSelected());
        }
    }

    /**
     * Applies a preset's blend weight, overwrite mode, attribute filter, and mirror config.
     *
     * @param preset preset to load into controls
     */
    public void applyPreset(final ShapePastePreset preset) {
        setBlendWeightValue(preset.blendWeight());
        overwriteKeyformCheck.setSelected(preset.overwriteKeyform());
        final ShapePasteAttributeFilter f = preset.attributeFilter();
        attrPositions.setSelected(f.positions());
        attrOpacity.setSelected(f.opacity());
        attrDrawOrder.setSelected(f.drawOrder());
        attrMultiplyColor.setSelected(f.multiplyColor());
        attrScreenColor.setSelected(f.screenColor());
        attrRotationAngle.setSelected(f.rotationAngle());
        attrRotationScale.setSelected(f.rotationScale());
        attrArtPathWidth.setSelected(f.artPathWidth());
        attrArtPathColor.setSelected(f.artPathColor());
        attrArtPathOpacity.setSelected(f.artPathOpacity());
        attrArtPathCorner.setSelected(f.artPathCorner());

        final ShapeMirrorPasteConfig m = preset.mirrorConfig();
        mirrorAxisCombo.setSelectedItem(m.isActive() ? m.axis() : MirrorAxis.NONE);
        axisPositionSpinner.setValue((double) m.axisPosition());
        adjustPointOrderCheck.setSelected(m.adjustPointOrder());
        reflectAngleCheck.setSelected(m.reflectAngle());
        updateMirrorSubControlsEnabled();
    }

    /**
     * Enables or disables selective attribute and mirror controls based on Cubism capabilities.
     *
     * @param caps active Cubism version capabilities
     */
    public void applyCapabilityGating(final ShapePasteCapabilities caps) {
        this.supportsSelectiveAndMirror = caps.supportsSelectiveAttributesAndMirror();
        for (final JCheckBox cb : allAttributeCheckBoxes) {
            cb.setEnabled(supportsSelectiveAndMirror);
        }
        selectAllAttrButton.setEnabled(supportsSelectiveAndMirror);
        selectNoneAttrButton.setEnabled(supportsSelectiveAndMirror);
        invertAttrButton.setEnabled(supportsSelectiveAndMirror);
        attributeVersionHintLabel.setVisible(!supportsSelectiveAndMirror);

        mirrorAxisCombo.setEnabled(supportsSelectiveAndMirror);
        mirrorVersionHintLabel.setVisible(!supportsSelectiveAndMirror);
        updateMirrorSubControlsEnabled();
    }

    /**
     * Returns whether the 11-attribute filter controls are enabled.
     *
     * @return {@code true} when attribute controls are enabled
     */
    public boolean areAttributeControlsEnabled() {
        return attrPositions.isEnabled() && selectAllAttrButton.isEnabled();
    }

    /**
     * Returns whether the mirror axis control is enabled.
     *
     * @return {@code true} when mirror controls are enabled
     */
    public boolean areMirrorControlsEnabled() {
        return mirrorAxisCombo.isEnabled();
    }

    private void configureMirrorControls() {
        mirrorAxisCombo.setRenderer(new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof MirrorAxis axis) {
                    setText(
                            switch (axis) {
                                case NONE -> text.apply("mirror.axis.none");
                                case HORIZONTAL -> text.apply("mirror.axis.horizontal");
                                case VERTICAL -> text.apply("mirror.axis.vertical");
                            });
                }
                return this;
            }
        });
        mirrorAxisCombo.addActionListener(e -> updateMirrorSubControlsEnabled());
    }

    private void configureWeightControls() {
        blendWeightSlider.setMajorTickSpacing(25);
        blendWeightSlider.setPaintTicks(true);
        blendWeightSlider.addChangeListener(e -> {
            if (syncingWeightControls) {
                return;
            }
            syncingWeightControls = true;
            try {
                blendWeightSpinner.setValue(blendWeightSlider.getValue() / 100.0);
            } finally {
                syncingWeightControls = false;
            }
        });
        blendWeightSpinner.setEditor(new JSpinner.NumberEditor(blendWeightSpinner, "0.00"));
        blendWeightSpinner.addChangeListener(e -> {
            if (syncingWeightControls) {
                return;
            }
            syncingWeightControls = true;
            try {
                final double val = ((Number) blendWeightSpinner.getValue()).doubleValue();
                blendWeightSlider.setValue((int) Math.round(Math.max(0.0, Math.min(1.0, val)) * 100.0));
            } finally {
                syncingWeightControls = false;
            }
        });
    }

    private void updateMirrorSubControlsEnabled() {
        final MirrorAxis axis = (MirrorAxis) mirrorAxisCombo.getSelectedItem();
        final boolean mirrorActive = supportsSelectiveAndMirror && axis != null && axis != MirrorAxis.NONE;
        axisPositionSpinner.setEnabled(mirrorActive);
        adjustPointOrderCheck.setEnabled(mirrorActive);
        reflectAngleCheck.setEnabled(mirrorActive);
    }

    private void buildCards() {
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.gridx = 0;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        gbc.anchor = GridBagConstraints.NORTHWEST;

        gbc.gridy = 0;
        gbc.insets = new Insets(0, 0, 8, 0);
        add(buildAttributesCard(), gbc);

        gbc.gridy = 1;
        gbc.insets = new Insets(0, 0, 8, 0);
        add(buildMirrorCard(), gbc);

        gbc.gridy = 2;
        gbc.insets = new Insets(0, 0, 0, 0);
        add(buildBlendCard(), gbc);

        gbc.gridy = 3;
        gbc.weighty = 1.0;
        gbc.fill = GridBagConstraints.BOTH;
        final JPanel filler = new JPanel();
        filler.setOpaque(false);
        add(filler, gbc);
    }

    private JPanel buildAttributesCard() {
        final JPanel card = new JPanel(new BorderLayout(6, 6));
        card.setOpaque(false);
        card.setBorder(BorderFactory.createTitledBorder(text.apply("attributes.section.title")));

        final JPanel top = new JPanel(new BorderLayout(4, 4));
        top.setOpaque(false);
        attributeVersionHintLabel.setText(
                "<html><body style='width:460px'>" + text.apply("gating.requires52.attributes") + "</body></html>");
        attributeVersionHintLabel.setForeground(
                TurboismThemeTokens.warningBanner().foreground());
        attributeVersionHintLabel.setVisible(false);
        top.add(attributeVersionHintLabel, BorderLayout.NORTH);

        final JPanel quickButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        quickButtons.setOpaque(false);
        quickButtons.add(selectAllAttrButton);
        quickButtons.add(selectNoneAttrButton);
        quickButtons.add(invertAttrButton);
        top.add(quickButtons, BorderLayout.SOUTH);
        card.add(top, BorderLayout.NORTH);

        final JPanel groups = new JPanel(new GridBagLayout());
        groups.setOpaque(false);
        final GridBagConstraints g = new GridBagConstraints();
        g.gridx = 0;
        g.weightx = 1.0;
        g.fill = GridBagConstraints.HORIZONTAL;
        g.insets = new Insets(2, 0, 4, 0);

        final JPanel generalGroup = new JPanel(new GridLayout(0, 3, 6, 2));
        generalGroup.setOpaque(false);
        generalGroup.setBorder(BorderFactory.createTitledBorder(text.apply("attributes.group.general")));
        generalGroup.add(attrPositions);
        generalGroup.add(attrOpacity);
        generalGroup.add(attrDrawOrder);
        generalGroup.add(attrMultiplyColor);
        generalGroup.add(attrScreenColor);
        g.gridy = 0;
        groups.add(generalGroup, g);

        final JPanel rotationGroup = new JPanel(new GridLayout(0, 2, 6, 2));
        rotationGroup.setOpaque(false);
        rotationGroup.setBorder(BorderFactory.createTitledBorder(text.apply("attributes.group.rotation")));
        rotationGroup.add(attrRotationAngle);
        rotationGroup.add(attrRotationScale);
        g.gridy = 1;
        groups.add(rotationGroup, g);

        final JPanel artPathGroup = new JPanel(new GridLayout(0, 2, 6, 2));
        artPathGroup.setOpaque(false);
        artPathGroup.setBorder(BorderFactory.createTitledBorder(text.apply("attributes.group.artPath")));
        artPathGroup.add(attrArtPathWidth);
        artPathGroup.add(attrArtPathColor);
        artPathGroup.add(attrArtPathOpacity);
        artPathGroup.add(attrArtPathCorner);
        g.gridy = 2;
        groups.add(artPathGroup, g);

        card.add(groups, BorderLayout.CENTER);
        return card;
    }

    private JPanel buildMirrorCard() {
        final JPanel card = new JPanel(new GridBagLayout());
        card.setOpaque(false);
        card.setBorder(BorderFactory.createTitledBorder(text.apply("mirror.section.title")));
        final GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 4, 3, 4);
        g.anchor = GridBagConstraints.WEST;

        mirrorVersionHintLabel.setText(
                "<html><body style='width:460px'>" + text.apply("gating.requires52.mirror") + "</body></html>");
        mirrorVersionHintLabel.setForeground(TurboismThemeTokens.warningBanner().foreground());
        mirrorVersionHintLabel.setVisible(false);
        g.gridx = 0;
        g.gridy = 0;
        g.gridwidth = 4;
        g.fill = GridBagConstraints.HORIZONTAL;
        card.add(mirrorVersionHintLabel, g);

        g.gridwidth = 1;
        g.gridy = 1;
        g.gridx = 0;
        g.fill = GridBagConstraints.NONE;
        card.add(new JLabel(text.apply("mirror.label.axis")), g);

        g.gridx = 1;
        g.weightx = 0.5;
        g.fill = GridBagConstraints.HORIZONTAL;
        card.add(mirrorAxisCombo, g);

        g.gridx = 2;
        g.weightx = 0.0;
        g.fill = GridBagConstraints.NONE;
        card.add(new JLabel(text.apply("mirror.label.axisPosition")), g);

        g.gridx = 3;
        g.weightx = 0.5;
        g.fill = GridBagConstraints.HORIZONTAL;
        card.add(axisPositionSpinner, g);

        g.gridy = 2;
        g.gridx = 0;
        g.gridwidth = 2;
        card.add(adjustPointOrderCheck, g);

        g.gridx = 2;
        g.gridwidth = 2;
        card.add(reflectAngleCheck, g);
        return card;
    }

    private JPanel buildBlendCard() {
        final JPanel card = new JPanel(new GridBagLayout());
        card.setOpaque(false);
        card.setBorder(BorderFactory.createTitledBorder(text.apply("blend.section.title")));
        final GridBagConstraints g = new GridBagConstraints();
        g.insets = new Insets(3, 4, 3, 4);
        g.anchor = GridBagConstraints.WEST;

        g.gridx = 0;
        g.gridy = 0;
        card.add(new JLabel(text.apply("blend.label.weight")), g);

        g.gridx = 1;
        g.weightx = 1.0;
        g.fill = GridBagConstraints.HORIZONTAL;
        card.add(blendWeightSlider, g);

        g.gridx = 2;
        g.weightx = 0.0;
        g.fill = GridBagConstraints.NONE;
        blendWeightSpinner.setPreferredSize(new Dimension(76, 26));
        card.add(blendWeightSpinner, g);

        g.gridx = 0;
        g.gridy = 1;
        g.gridwidth = 3;
        card.add(overwriteKeyformCheck, g);

        final JPanel hostRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        hostRow.setOpaque(false);
        hostRow.add(readHostSettingsButton);
        hostRow.add(syncHostSettingsButton);
        g.gridy = 2;
        card.add(hostRow, g);
        return card;
    }
}
