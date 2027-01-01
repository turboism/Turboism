package dev.turboism.plugin.skinningweighttools.ui;

import dev.turboism.plugin.skinningweighttools.domain.SkinningModelSnapshot.GlueItem;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.util.Objects;
import java.util.function.Function;
import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextArea;

/**
 * Package-private Swing UI helper shared by {@link WeightCleanupPanel} and
 * {@link WeightTransferPanel}.
 */
final class SkinningPanelUiSupport {

    private SkinningPanelUiSupport() {}

    static DefaultListCellRenderer glueItemRenderer() {
        return new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (value instanceof GlueItem item) {
                    setText(item.displayLabel());
                }
                return this;
            }
        };
    }

    static <E extends Enum<E>> DefaultListCellRenderer enumRenderer(
            final Class<E> enumType, final Function<E, String> formatter) {
        Objects.requireNonNull(enumType, "enumType");
        Objects.requireNonNull(formatter, "formatter");
        return new DefaultListCellRenderer() {
            private static final long serialVersionUID = 1L;

            @Override
            public Component getListCellRendererComponent(
                    final JList<?> list,
                    final Object value,
                    final int index,
                    final boolean isSelected,
                    final boolean cellHasFocus) {
                super.getListCellRendererComponent(list, value, index, isSelected, cellHasFocus);
                if (enumType.isInstance(value)) {
                    setText(formatter.apply(enumType.cast(value)));
                }
                return this;
            }
        };
    }

    static void configureSummaryArea(final JTextArea area) {
        Objects.requireNonNull(area, "area");
        area.setEditable(false);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
    }

    static JSplitPane buildPreviewSplitPane(
            final JPanel form,
            final String previewTitle,
            final JTextArea summaryArea,
            final Dimension preferredSize,
            final double resizeWeight) {
        final JPanel previewCard = new JPanel(new BorderLayout(4, 4));
        previewCard.setOpaque(false);
        previewCard.setBorder(BorderFactory.createTitledBorder(previewTitle));
        final JScrollPane previewScroll = new JScrollPane(summaryArea);
        previewScroll.setPreferredSize(preferredSize);
        previewCard.add(previewScroll, BorderLayout.CENTER);

        final JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, new JScrollPane(form), previewCard);
        split.setResizeWeight(resizeWeight);
        split.setBorder(BorderFactory.createEmptyBorder());
        return split;
    }

    static JPanel buildFooter(final JLabel statusLabel, final JButton... actionButtons) {
        final JPanel footer = new JPanel(new BorderLayout(8, 0));
        footer.setOpaque(false);
        footer.add(statusLabel, BorderLayout.CENTER);
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        for (final JButton button : actionButtons) {
            buttons.add(button);
        }
        footer.add(buttons, BorderLayout.EAST);
        return footer;
    }

    static void setStatusInfo(final JLabel statusLabel, final String message) {
        statusLabel.setForeground(TurboismThemeTokens.textPrimary());
        statusLabel.setText(message);
    }

    static void setStatusWarning(final JLabel statusLabel, final String message) {
        statusLabel.setForeground(TurboismThemeTokens.warningBanner().foreground());
        statusLabel.setText(message);
    }

    static void setStatusError(final JLabel statusLabel, final String message) {
        statusLabel.setForeground(TurboismThemeTokens.errorBanner().foreground());
        statusLabel.setText(message);
    }

    static void addRow(
            final JPanel panel,
            final GridBagConstraints gbc,
            final int row,
            final String label,
            final Component field) {
        gbc.gridy = row;
        gbc.gridwidth = 1;
        gbc.gridx = 0;
        gbc.weightx = 0.0;
        panel.add(new JLabel(label), gbc);
        gbc.gridx = 1;
        gbc.weightx = 1.0;
        panel.add(field, gbc);
    }
}
