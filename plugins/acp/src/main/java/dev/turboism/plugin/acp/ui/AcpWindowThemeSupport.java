package dev.turboism.plugin.acp.ui;

import static dev.turboism.plugin.acp.ui.AcpChatWindow.*;
import static dev.turboism.plugin.acp.ui.AcpChatWindowConstants.*;

import dev.turboism.plugin.acp.ui.composer.AcpThemeControls;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.sdk.ui.window.TurboismWindowBounds;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.GraphicsConfiguration;
import java.awt.Insets;
import java.awt.Rectangle;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Map;
import java.util.Objects;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.UIManager;

final class AcpWindowThemeSupport {

    final AcpChatWindow window;

    AcpWindowThemeSupport(final AcpChatWindow window) {
        this.window = Objects.requireNonNull(window, "window");
    }

    java.beans.PropertyChangeListener createUiDefaultsListener() {
        return event -> {
            if ("lookAndFeel".equals(event.getPropertyName())) {
                installFallbackSwingUis(UIManager.getDefaults());
                if (window.themeReady && window.acceptingEvents.get()) {
                    javax.swing.SwingUtilities.invokeLater(this::refreshTheme);
                }
            }
        };
    }

    static java.util.function.LongSupplier ensureSwingUis(final java.util.function.LongSupplier taskClock) {
        installFallbackSwingUis(UIManager.getDefaults());
        return Objects.requireNonNull(taskClock, "taskClock");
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
        window.dialogs.refreshActiveDialogs(AcpWindowThemeSupport::applyThemeTree);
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
        window.slashCommands.refreshTheme();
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
        window.dialogs.repaintActiveDialogs();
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
}

/** Keeps ACP window bounds inside the desktop area that the Windows taskbar does not cover. */
final class AcpWindowBounds {
    private AcpWindowBounds() {}

    /** Returns the work area of the screen that displays {@code configuration}. */
    static Rectangle workArea(final GraphicsConfiguration configuration) {
        return TurboismWindowBounds.workArea(configuration);
    }

    /** Returns the screen area that remains after the operating system reserves its desktop insets. */
    static Rectangle workArea(final Rectangle screen, final Insets insets) {
        return TurboismWindowBounds.workArea(screen, insets);
    }
}
