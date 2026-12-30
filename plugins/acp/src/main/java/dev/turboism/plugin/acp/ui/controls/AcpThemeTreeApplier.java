package dev.turboism.plugin.acp.ui.controls;

import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.util.Objects;
import java.util.function.Function;
import javax.swing.AbstractButton;
import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollBar;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.border.CompoundBorder;
import javax.swing.border.TitledBorder;
import javax.swing.plaf.basic.BasicSplitPaneDivider;
import javax.swing.text.JTextComponent;

/** Styling helpers that apply semantic theme colors across Swing component trees. */
public final class AcpThemeTreeApplier {

    private static final int SCROLL_UNIT_INCREMENT = 18;

    private AcpThemeTreeApplier() {}

    /**
     * Configures themed scroll bars and wheel scrolling on a scroll pane.
     *
     * @param scroll scroll pane to configure
     * @param compact whether to use compact scrollbar width
     * @param palette dynamic theme color palette
     */
    public static void configureScrollPane(
            final JScrollPane scroll, final boolean compact, final AcpThemePalette palette) {
        Objects.requireNonNull(scroll, "scroll");
        final int thickness =
                compact ? AcpThemedComponentUIs.COMPACT_SCROLLBAR_WIDTH : AcpThemedComponentUIs.SCROLLBAR_WIDTH;
        scroll.setWheelScrollingEnabled(true);
        configureScrollBar(scroll.getVerticalScrollBar(), thickness, true, palette);
        configureScrollBar(scroll.getHorizontalScrollBar(), thickness, false, palette);
    }

    private static void configureScrollBar(
            final JScrollBar bar, final int thickness, final boolean vertical, final AcpThemePalette palette) {
        if (bar == null) return;
        bar.setOpaque(false);
        bar.setUnitIncrement(SCROLL_UNIT_INCREMENT);
        bar.setPreferredSize(vertical ? new Dimension(thickness, 0) : new Dimension(0, thickness));
        bar.setUI(new AcpThemedComponentUIs.ThemedScrollBarUI(palette));
    }

    /**
     * Styles a button using the specified visual variant and dynamic theme palette.
     *
     * @param button button to style
     * @param variant visual button variant enum
     * @param palette dynamic theme color palette
     */
    public static void styleButton(final AbstractButton button, final Enum<?> variant, final AcpThemePalette palette) {
        Objects.requireNonNull(button, "button");
        Objects.requireNonNull(variant, "variant");
        button.putClientProperty(AcpThemedComponentUIs.VARIANT_PROPERTY, variant);
        button.putClientProperty("html.disable", true);
        button.setOpaque(false);
        button.setContentAreaFilled(false);
        button.setFocusPainted(false);
        button.setRolloverEnabled(true);
        button.setBorder(
                "GHOST".equals(variant.name())
                        ? BorderFactory.createEmptyBorder(4, 8, 4, 8)
                        : BorderFactory.createEmptyBorder(6, 12, 6, 12));
        button.setUI(new AcpThemedComponentUIs.ThemedButtonUI(palette));
    }

    /**
     * Styles a text field with dynamic outline border and text palette colors.
     *
     * @param field text field to style
     * @param palette dynamic theme color palette
     */
    public static void styleTextField(final JTextField field, final AcpThemePalette palette) {
        Objects.requireNonNull(field, "field");
        field.setBorder(BorderFactory.createCompoundBorder(
                new AcpThemedComponentUIs.DynamicOutlineBorder(field, palette),
                BorderFactory.createEmptyBorder(5, 8, 5, 8)));
        applyTextPalette(field, palette);
    }

    /**
     * Styles a combo box with custom themed UI and dynamic outline border.
     *
     * @param combo combo box to style
     * @param palette dynamic theme color palette
     */
    public static void styleComboBox(final JComboBox<?> combo, final AcpThemePalette palette) {
        Objects.requireNonNull(combo, "combo");
        combo.setOpaque(false);
        combo.setBorder(BorderFactory.createCompoundBorder(
                new AcpThemedComponentUIs.DynamicOutlineBorder(combo, palette),
                BorderFactory.createEmptyBorder(3, 6, 3, 4)));
        combo.setUI(new AcpThemedComponentUIs.ThemedComboBoxUI(
                palette, scroller -> configureScrollPane(scroller, true, palette)));
        combo.setBackground(palette.inputBackground());
        combo.setForeground(palette.foreground());
    }

    /**
     * Applies a themed titled border to a section panel.
     *
     * @param panel panel to decorate
     * @param title section title text
     * @param palette dynamic theme color palette
     */
    public static void styleTitledSection(final JPanel panel, final String title, final AcpThemePalette palette) {
        Objects.requireNonNull(panel, "panel");
        final TitledBorder border = BorderFactory.createTitledBorder(
                new AcpThemedComponentUIs.DynamicLineBorder(palette), Objects.requireNonNull(title, "title"));
        border.setTitleColor(palette.foreground());
        panel.setBorder(BorderFactory.createCompoundBorder(border, BorderFactory.createEmptyBorder(6, 6, 6, 6)));
    }

    /**
     * Recursively applies semantic theme colors across a Swing component subtree.
     *
     * @param component root component to theme
     * @param palette dynamic theme color palette
     * @param preserveForegroundProperty client property name marking components that keep custom foregrounds
     * @param mutedForegroundProperty client property name marking labels that use muted foregrounds
     * @param attachedPopupLookup lookup returning any popup menu attached to a button
     */
    public static void applyThemeTree(
            final Component component,
            final AcpThemePalette palette,
            final String preserveForegroundProperty,
            final String mutedForegroundProperty,
            final Function<AbstractButton, JPopupMenu> attachedPopupLookup) {
        if (component == null) return;
        if (component instanceof JScrollPane scroll) {
            final boolean keepTransparent = !scroll.isOpaque();
            if (!keepTransparent) {
                scroll.setBackground(palette.background());
                scroll.getViewport().setBackground(palette.background());
            }
            if (!(scroll.getVerticalScrollBar().getUI() instanceof AcpThemedComponentUIs.ThemedScrollBarUI)) {
                configureScrollPane(scroll, keepTransparent, palette);
            }
        } else if (component instanceof JPanel panel) {
            if (panel.isOpaque()) {
                panel.setBackground(palette.background());
            }
            if (panel.getBorder() instanceof CompoundBorder compound
                    && compound.getOutsideBorder() instanceof TitledBorder titled) {
                titled.setTitleColor(palette.foreground());
            } else if (panel.getBorder() instanceof TitledBorder titled) {
                titled.setTitleColor(palette.foreground());
            }
        }
        if (component instanceof JLabel label) {
            if (Boolean.TRUE.equals(label.getClientProperty(mutedForegroundProperty))) {
                label.setForeground(palette.muted());
            } else if (!Boolean.TRUE.equals(label.getClientProperty(preserveForegroundProperty))) {
                label.setForeground(palette.foreground());
            }
        }
        if (component instanceof AbstractButton button) {
            if (button.getClientProperty(AcpThemedComponentUIs.VARIANT_PROPERTY) instanceof Enum<?> variant
                    && !(button.getUI() instanceof AcpThemedComponentUIs.ThemedButtonUI)) {
                styleButton(button, variant, palette);
            }
            button.setForeground(palette.foreground());
            button.setBackground(palette.surface());
            final JPopupMenu popup = attachedPopupLookup.apply(button);
            if (popup != null) {
                applyThemeTree(
                        popup, palette, preserveForegroundProperty, mutedForegroundProperty, attachedPopupLookup);
            }
        }
        if (component instanceof JComboBox<?> combo) {
            combo.setBackground(palette.inputBackground());
            combo.setForeground(palette.foreground());
        }
        if (component instanceof JTextComponent text) {
            applyTextPalette(text, palette);
            if (Boolean.TRUE.equals(text.getClientProperty(preserveForegroundProperty))) {
                text.setForeground(palette.muted());
            }
        }
        if (component instanceof JList<?> list) {
            list.setBackground(palette.background());
            list.setForeground(palette.foreground());
            list.setSelectionBackground(palette.selectionBackground());
            list.setSelectionForeground(palette.selectionForeground());
        }
        if (component instanceof JPopupMenu popup) {
            popup.setBackground(palette.surface());
            popup.setForeground(palette.foreground());
        }
        if (component instanceof BasicSplitPaneDivider divider) {
            divider.setBackground(palette.border());
        }
        if (component instanceof Container container) {
            for (Component child : container.getComponents()) {
                applyThemeTree(
                        child, palette, preserveForegroundProperty, mutedForegroundProperty, attachedPopupLookup);
            }
        }
    }

    /**
     * Applies input text background, foreground, caret, and selection colors to a text component.
     *
     * @param text text component to style
     * @param palette dynamic theme color palette
     */
    public static void applyTextPalette(final JTextComponent text, final AcpThemePalette palette) {
        text.setBackground(palette.inputBackground());
        text.setForeground(palette.foreground());
        text.setCaretColor(palette.foreground());
        text.setDisabledTextColor(palette.muted());
        text.setSelectionColor(palette.selectionBackground());
        text.setSelectedTextColor(palette.selectionForeground());
    }
}
