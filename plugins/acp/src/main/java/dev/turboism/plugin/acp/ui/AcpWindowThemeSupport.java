package dev.turboism.plugin.acp.ui;

import static dev.turboism.plugin.acp.ui.AcpChatWindow.*;
import static dev.turboism.plugin.acp.ui.AcpChatWindowConstants.*;

import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Font;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import javax.swing.BorderFactory;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.UIManager;

final class AcpWindowThemeSupport {

    final AcpChatWindow window;

    AcpWindowThemeSupport(final AcpChatWindow window) {
        this.window = Objects.requireNonNull(window, "window");
    }

    static void installFallbackSwingUis(final javax.swing.UIDefaults defaults) {
        final Map<String, String> fallbacks = Map.ofEntries(
                Map.entry("ButtonUI", "javax.swing.plaf.basic.BasicButtonUI"),
                Map.entry("CheckBoxUI", "javax.swing.plaf.basic.BasicCheckBoxUI"),
                Map.entry("ComboBoxUI", "javax.swing.plaf.basic.BasicComboBoxUI"),
                Map.entry("EditorPaneUI", "javax.swing.plaf.basic.BasicEditorPaneUI"),
                Map.entry("FileChooserUI", "javax.swing.plaf.basic.BasicFileChooserUI"),
                Map.entry("LabelUI", "javax.swing.plaf.basic.BasicLabelUI"),
                Map.entry("ListUI", "javax.swing.plaf.basic.BasicListUI"),
                Map.entry("MenuUI", "javax.swing.plaf.basic.BasicMenuUI"),
                Map.entry("MenuItemUI", "javax.swing.plaf.basic.BasicMenuItemUI"),
                Map.entry("OptionPaneUI", "javax.swing.plaf.basic.BasicOptionPaneUI"),
                Map.entry("PanelUI", "javax.swing.plaf.basic.BasicPanelUI"),
                Map.entry("PasswordFieldUI", "javax.swing.plaf.basic.BasicPasswordFieldUI"),
                Map.entry("PopupMenuUI", "javax.swing.plaf.basic.BasicPopupMenuUI"),
                Map.entry("RadioButtonUI", "javax.swing.plaf.basic.BasicRadioButtonUI"),
                Map.entry("RootPaneUI", "javax.swing.plaf.basic.BasicRootPaneUI"),
                Map.entry("ScrollPaneUI", "javax.swing.plaf.basic.BasicScrollPaneUI"),
                Map.entry("SeparatorUI", "javax.swing.plaf.basic.BasicSeparatorUI"),
                Map.entry("SplitPaneUI", "javax.swing.plaf.basic.BasicSplitPaneUI"),
                Map.entry("TabbedPaneUI", "javax.swing.plaf.basic.BasicTabbedPaneUI"),
                Map.entry("TextAreaUI", "javax.swing.plaf.basic.BasicTextAreaUI"),
                Map.entry("TextFieldUI", "javax.swing.plaf.basic.BasicTextFieldUI"),
                Map.entry("TextPaneUI", "javax.swing.plaf.basic.BasicTextPaneUI"),
                Map.entry("ToolTipUI", "javax.swing.plaf.basic.BasicToolTipUI"),
                Map.entry("ViewportUI", "javax.swing.plaf.basic.BasicViewportUI"));
        // MultiUIDefaults.putIfAbsent bypasses the active LookAndFeel table and overwrites global UIs.
        // Resolving each UI class now caches the Class<?> via the LookAndFeel/context loader so
        // plugin Swing subclasses never load LookAndFeel UI classes through an isolated plugin loader.
        final javax.swing.LookAndFeel laf = UIManager.getLookAndFeel();
        final ClassLoader lafLoader = laf != null ? laf.getClass().getClassLoader() : null;
        final ClassLoader uiLoader = defaults.get("ClassLoader") instanceof ClassLoader loader ? loader : lafLoader;
        fallbacks.forEach((key, value) -> {
            if (defaults.get(key) == null) {
                defaults.put(key, value);
            }
            if (defaults.getUIClass(key, uiLoader) == null && uiLoader != null) {
                defaults.getUIClass(key, null);
            }
        });
    }

    static Color statusColor(final StatusTone tone) {
        return switch (tone) {
            case CONNECTED -> AcpChatTheme.success();
            case WORKING -> AcpChatTheme.warning();
            case ERROR -> AcpChatTheme.error();
        };
    }

    static Color color(final String key, final Color fallback) {
        final Color value = UIManager.getColor(key);
        return value == null ? fallback : value;
    }

    static Color secondaryForeground() {
        return AcpChatTheme.muted();
    }

    static Color outlineColor() {
        return AcpChatTheme.workspace();
    }

    static void tintPanels(final Component component, final Color color) {
        if (component instanceof JPanel
                || component instanceof JScrollPane
                || component instanceof javax.swing.JViewport
                || component instanceof JSplitPane) {
            if (component.isOpaque()) component.setBackground(color);
            for (Component child : ((Container) component).getComponents()) tintPanels(child, color);
        }
    }

    void refreshTheme() {
        if (!window.acceptingEvents.get()) return;
        applyThemeTree(window.agentFrame.getContentPane());
        applyThemeTree(window.settingsFrame.getContentPane());
        tintPanels(window.agentFrame.getContentPane(), AcpChatTheme.workspace());
        tintPanels(window.conversation, AcpChatTheme.paper());
        window.sessionList.setBackground(AcpChatTheme.workspace());
        window.sessionList.setForeground(AcpChatTheme.ink());
        window.sessionList.setSelectionBackground(AcpChatTheme.selectedSession());
        window.sessionList.setSelectionForeground(Color.WHITE);
        if (window.activePermissionDialog != null) applyThemeTree(window.activePermissionDialog.getContentPane());
        if (window.activeCustomCommandDialog != null) applyThemeTree(window.activeCustomCommandDialog.getContentPane());
        for (Component child : window.agentFrame.getContentPane().getComponents()) {
            if (child instanceof JSplitPane split
                    && split.getUI() instanceof javax.swing.plaf.basic.BasicSplitPaneUI ui) {
                ui.getDivider().setBackground(outlineColor());
            }
        }
        window.transcript.setBackground(AcpChatTheme.paper());
        window.transcript.setForeground(AcpChatTheme.ink());
        window.transcriptScroll.setBackground(AcpChatTheme.paper());
        window.transcriptScroll.getViewport().setBackground(AcpChatTheme.paper());
        window.prompt.setOpaque(false);
        window.openGuide.setForeground(AcpChatTheme.muted());
        window.openSettings.setForeground(AcpChatTheme.muted());
        window.titleBar.refreshTheme();
        window.agentStatus.setForeground(AcpChatTheme.secondaryInk());
        window.composerAgent.setForeground(AcpChatTheme.foreground());
        window.waitToSend.setForeground(AcpChatTheme.foreground());
        window.sendNow.setForeground(AcpChatTheme.accent());
        window.composerPermissionMode.setForeground(AcpChatTheme.foreground());
        window.composerOptionButtons.values().forEach(button -> button.setForeground(AcpChatTheme.foreground()));
        window.composerOptionsPresenter.refreshTodoPill();
        window.composerOptionsPresenter.refreshTpsPill();
        final Color statusDotColor = statusColor(window.currentStatusTone);
        window.connectionDot.setForeground(statusDotColor);
        window.settingsConnectionDot.setForeground(statusDotColor);
        window.sessionPresenter.refreshTaskStatus();
        final java.awt.Rectangle visible = window.transcript.getVisibleRect();
        window.transcriptRenderer.renderTranscript();
        window.transcript.scrollRectToVisible(visible);
        window.agentFrame.repaint();
        window.settingsFrame.repaint();
        if (window.activePermissionDialog != null) window.activePermissionDialog.repaint();
        if (window.activeCustomCommandDialog != null) window.activeCustomCommandDialog.repaint();
    }

    static void applyThemeTree(final Component component) {
        AcpThemeControls.applyThemeTree(component);
    }

    /** Relative "now / 5m / 3h / 2d" stamp for the sidebar, with a date fallback for old rows. */
    String relativeSessionTime(final String timestamp) {
        try {
            final java.time.Instant moment = java.time.Instant.parse(timestamp);
            final long minutes = Math.max(
                    0L,
                    java.time.Duration.between(moment, java.time.Instant.now()).toMinutes());
            if (minutes < 1) return window.localization.text("session.time.now");
            if (minutes < 60) return window.localization.format("session.time.minutes", minutes);
            final long hours = minutes / 60;
            if (hours < 24) return window.localization.format("session.time.hours", hours);
            final long days = hours / 24;
            if (days < 7) return window.localization.format("session.time.days", days);
            return DateTimeFormatter.ofPattern("yyyy-MM-dd")
                    .withZone(ZoneId.systemDefault())
                    .format(moment);
        } catch (DateTimeParseException invalid) {
            return "";
        }
    }

    static String sessionDateTime(final String timestamp, final ZoneId zone) {
        try {
            return DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")
                    .withZone(zone)
                    .format(Instant.parse(timestamp));
        } catch (DateTimeParseException invalid) {
            // "active" and "unknown" are local placeholders, not user-facing dates.
            return "active".equals(timestamp) || "unknown".equals(timestamp) ? "" : timestamp;
        }
    }

    /**
     * Sidebar row in the reference layout: conversation title, the model document the chat is bound
     * to, and the relative activity stamp pinned to the right edge.
     */
    static class SessionRenderer extends JPanel implements javax.swing.ListCellRenderer<SessionItem> {
        /** One family draws both scripts, so Chinese and Latin read at the same visual size. */
        private static final String[] CJK_FAMILIES = {
            "Microsoft YaHei UI",
            "Microsoft YaHei",
            "Microsoft JhengHei UI",
            "Yu Gothic UI",
            "Meiryo UI",
            "Malgun Gothic",
            "PingFang SC",
            "Noto Sans CJK SC",
            "Source Han Sans SC"
        };

        private final JLabel title = new JLabel();
        private final JLabel model = new JLabel();
        private final JLabel stamp = new JLabel();
        private int swipeOffsetX;
        private float rowAlpha = 1.0F;

        SessionRenderer() {
            super(new BorderLayout(8, 0));
            setBorder(BorderFactory.createEmptyBorder(
                    SESSION_TEXT_PADDING, SESSION_TITLE_PADDING, SESSION_TEXT_PADDING, SESSION_TITLE_PADDING));
            for (JLabel label : List.of(title, model, stamp)) {
                label.putClientProperty("html.disable", true);
            }
            title.setFont(rowFont(title.getFont(), Font.PLAIN, title.getFont().getSize2D() + 0.5F));
            model.setFont(rowFont(
                    model.getFont(), Font.PLAIN, Math.max(10.5F, model.getFont().getSize2D() - 0.5F)));
            stamp.setFont(rowFont(
                    stamp.getFont(), Font.PLAIN, Math.max(10F, stamp.getFont().getSize2D() - 1F)));
            stamp.setHorizontalAlignment(javax.swing.SwingConstants.TRAILING);
            stamp.setVerticalAlignment(javax.swing.SwingConstants.TOP);
            stamp.setBorder(BorderFactory.createEmptyBorder(2, 0, 0, 0));
            final JPanel text = new JPanel(new BorderLayout(0, 1));
            text.setOpaque(false);
            text.add(title, BorderLayout.NORTH);
            text.add(model, BorderLayout.CENTER);
            add(text, BorderLayout.CENTER);
            add(stamp, BorderLayout.EAST);
        }

        /**
         * Picks a font that draws CJK and Latin glyphs from the same physical family. Logical
         * fonts such as {@code Dialog} fall back to a differently sized CJK face, which makes the
         * Chinese and English parts of one row look like different font sizes.
         */
        private static Font rowFont(final Font base, final int style, final float size) {
            if (drawsCjkNatively(base)) return base.deriveFont(style, size);
            for (String family : CJK_FAMILIES) {
                final Font candidate = new Font(family, style, 12).deriveFont(size);
                // An unknown family resolves to the logical Dialog font.
                if (candidate.getFamily().equalsIgnoreCase(Font.DIALOG)) continue;
                if (candidate.canDisplayUpTo("猫") != -1) continue;
                return candidate;
            }
            return base.deriveFont(style, size);
        }

        private static boolean drawsCjkNatively(final Font font) {
            final String family = font.getFamily();
            if (family.equalsIgnoreCase(Font.DIALOG)
                    || family.equalsIgnoreCase(Font.DIALOG_INPUT)
                    || family.equalsIgnoreCase(Font.SANS_SERIF)
                    || family.equalsIgnoreCase(Font.SERIF)
                    || family.equalsIgnoreCase(Font.MONOSPACED)) {
                return false;
            }
            return font.canDisplayUpTo("猫") == -1;
        }

        JLabel titleLabel() {
            return title;
        }

        JLabel modelLabel() {
            return model;
        }

        JLabel stampLabel() {
            return stamp;
        }

        @Override
        public Component getListCellRendererComponent(
                final JList<? extends SessionItem> list,
                final SessionItem value,
                final int index,
                final boolean selected,
                final boolean focus) {
            if (list instanceof AcpAnimatedSessionList animated) {
                swipeOffsetX = animated.swipeOffsetForRow(index);
                rowAlpha = animated.alphaForRow(index);
            } else {
                swipeOffsetX = 0;
                rowAlpha = 1.0F;
            }
            final String modelName = value.model();
            final boolean hasModel = !modelName.isBlank();
            final Color secondary = selected ? list.getSelectionForeground() : AcpChatTheme.secondaryInk();
            title.setText(value.label());
            model.setVisible(hasModel);
            model.setText(hasModel ? modelName : "");
            stamp.setText(value.dateTime());
            setOpaque(!(list instanceof AcpAnimatedSessionList));
            setBackground(selected ? list.getSelectionBackground() : list.getBackground());
            title.setForeground(selected ? list.getSelectionForeground() : list.getForeground());
            model.setForeground(secondary);
            stamp.setForeground(secondary);
            setToolTipText(value.label()
                    + (hasModel ? " · " + modelName : "")
                    + (value.stamp().isBlank() ? "" : " · " + value.stamp()));
            getAccessibleContext().setAccessibleName(getToolTipText());
            return this;
        }

        @Override
        protected void paintChildren(final java.awt.Graphics graphics) {
            if (swipeOffsetX == 0 && rowAlpha >= 0.999F) {
                super.paintChildren(graphics);
                return;
            }
            final java.awt.Graphics2D g = (java.awt.Graphics2D) graphics.create();
            try {
                if (rowAlpha < 0.999F) {
                    g.setComposite(java.awt.AlphaComposite.getInstance(
                            java.awt.AlphaComposite.SRC_OVER, Math.max(0.0F, Math.min(1.0F, rowAlpha))));
                }
                if (swipeOffsetX != 0) {
                    g.translate(swipeOffsetX, 0);
                }
                super.paintChildren(g);
            } finally {
                g.dispose();
            }
        }
    }
}
