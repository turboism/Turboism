package dev.turboism.plugin.deformerbatchrename.ui;

import dev.turboism.plugin.deformerbatchrename.domain.RenamePlanner;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.resource.CubismIcon;
import dev.turboism.sdk.ui.resource.UiIconRef;
import dev.turboism.sdk.ui.resource.UiRasterImage;
import dev.turboism.sdk.ui.resource.UiResourceService;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.Map;
import javax.swing.Icon;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.JTextField;
import javax.swing.SwingConstants;

/** Package-private layout and icon helpers for {@link RenameDialog.WorkbenchDialog}. */
final class RenameDialogSupport {
    private static final int ICON_SIZE = 16;

    private RenameDialogSupport() {}

    static void loadIcons(final UiResourceService uiResources, final Map<CubismIcon, Icon> iconCache) {
        if (uiResources == null) return;
        for (CubismIcon icon : List.of(
                CubismIcon.PART,
                CubismIcon.WARP_DEFORMER,
                CubismIcon.ROTATION_DEFORMER,
                CubismIcon.ART_MESH,
                CubismIcon.PARAMETER)) {
            try {
                uiResources
                        .iconImage(new UiIconRef(icon))
                        .map(RenameDialogSupport::toSwingIcon)
                        .ifPresent(swingIcon -> iconCache.put(icon, swingIcon));
            } catch (RuntimeException ignored) {
                // Fall back to localized text label when an icon is unavailable.
            }
        }
    }

    private static Icon toSwingIcon(final UiRasterImage raster) {
        final BufferedImage src = new BufferedImage(raster.width(), raster.height(), BufferedImage.TYPE_INT_ARGB);
        src.setRGB(0, 0, raster.width(), raster.height(), raster.argb(), 0, raster.width());
        if (raster.width() == ICON_SIZE && raster.height() == ICON_SIZE) {
            return new ImageIcon(src);
        }
        final BufferedImage scaled = new BufferedImage(ICON_SIZE, ICON_SIZE, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g = scaled.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(src, 0, 0, ICON_SIZE, ICON_SIZE, null);
        } finally {
            g.dispose();
        }
        return new ImageIcon(scaled);
    }

    static JLabel boldLabel(final String text) {
        final JLabel label = new JLabel(text);
        label.setFont(label.getFont().deriveFont(Font.BOLD));
        label.setHorizontalAlignment(SwingConstants.LEFT);
        return label;
    }

    static JPanel buildRulePanel(
            final PluginLocalization i18n,
            final JTextField findField,
            final JTextField replaceField,
            final JCheckBox regexBox,
            final JCheckBox caseSensitiveBox,
            final JTextField addPrefixField,
            final JTextField addSuffixField,
            final JTextField removePrefixField,
            final JTextField removeSuffixField,
            final JSpinner trimStartSpinner,
            final JSpinner trimEndSpinner,
            final JComboBox<RenamePlanner.CaseMode> caseCombo,
            final JButton resetRulesButton) {
        final JPanel panel = new JPanel(new GridBagLayout());
        final GridBagConstraints gbc = new GridBagConstraints();
        gbc.insets = new Insets(3, 4, 3, 4);
        gbc.anchor = GridBagConstraints.WEST;

        // Row 0: Find / Replace / Regex / Case-sensitive
        gbc.gridy = 0;
        gbc.gridx = 0;
        gbc.weightx = 0;
        gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(i18n.text("rule.find")), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(findField, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0;
        gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(i18n.text("rule.replace")), gbc);
        gbc.gridx = 3;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(replaceField, gbc);

        gbc.gridx = 4;
        gbc.weightx = 0;
        gbc.fill = GridBagConstraints.NONE;
        panel.add(regexBox, gbc);
        gbc.gridx = 5;
        panel.add(caseSensitiveBox, gbc);

        // Row 1: Add prefix / Add suffix
        gbc.gridy = 1;
        gbc.gridx = 0;
        gbc.weightx = 0;
        gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(i18n.text("rule.addPrefix")), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(addPrefixField, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0;
        gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(i18n.text("rule.addSuffix")), gbc);
        gbc.gridx = 3;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(addSuffixField, gbc);

        // Row 2: Remove prefix / Remove suffix
        gbc.gridy = 2;
        gbc.gridx = 0;
        gbc.weightx = 0;
        gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(i18n.text("rule.removePrefix")), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(removePrefixField, gbc);

        gbc.gridx = 2;
        gbc.weightx = 0;
        gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(i18n.text("rule.removeSuffix")), gbc);
        gbc.gridx = 3;
        gbc.weightx = 1.0;
        gbc.fill = GridBagConstraints.HORIZONTAL;
        panel.add(removeSuffixField, gbc);

        // Row 3: Trim start / Trim end / Case / Reset
        trimStartSpinner.setPreferredSize(new Dimension(72, trimStartSpinner.getPreferredSize().height));
        trimEndSpinner.setPreferredSize(new Dimension(72, trimEndSpinner.getPreferredSize().height));

        gbc.gridy = 3;
        gbc.gridx = 0;
        gbc.weightx = 0;
        gbc.fill = GridBagConstraints.NONE;
        panel.add(new JLabel(i18n.text("rule.trimStart")), gbc);
        gbc.gridx = 1;
        panel.add(trimStartSpinner, gbc);

        gbc.gridx = 2;
        panel.add(new JLabel(i18n.text("rule.trimEnd")), gbc);
        gbc.gridx = 3;
        panel.add(trimEndSpinner, gbc);

        final JPanel casePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        casePanel.add(new JLabel(i18n.text("rule.case")));
        casePanel.add(caseCombo);
        gbc.gridx = 4;
        panel.add(casePanel, gbc);

        gbc.gridx = 5;
        gbc.anchor = GridBagConstraints.EAST;
        panel.add(resetRulesButton, gbc);

        return panel;
    }
}
