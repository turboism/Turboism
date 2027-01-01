package dev.turboism.shell;

import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.RuntimeLogReader;
import dev.turboism.sdk.ui.UiHostColorMode;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import dev.turboism.shell.shared.CoreDialogs;
import dev.turboism.shell.shared.ShellHtml;
import dev.turboism.shell.shared.ShellWindowHost;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.Properties;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JPanel;
import javax.swing.event.HyperlinkEvent;

/** Owns the About, Guide, and Logs information windows. */
public final class InfoWindows {

    /** Shell UI constant {@code ABOUT_HOMEPAGE}. */
    public static final String ABOUT_HOMEPAGE = TurboismEndpoints.WWW_ORIGIN;
    /** Shell UI constant {@code ABOUT_THANKS}. */
    public static final String ABOUT_THANKS = TurboismEndpoints.THANKS_ORIGIN;
    /** Shell UI constant {@code ABOUT_LICENSE}. */
    public static final String ABOUT_LICENSE = TurboismEndpoints.GITHUB_LICENSE_URL;
    /** Shell UI constant {@code ABOUT_EULA}. */
    public static final String ABOUT_EULA = TurboismEndpoints.GITHUB_EULA_URL;
    /** Shell UI constant {@code ABOUT_SPONSOR}. */
    public static final String ABOUT_SPONSOR = TurboismEndpoints.SPONSOR_PAGE_URL;
    /** Shell UI constant {@code ABOUT_DISCORD}. */
    public static final String ABOUT_DISCORD = TurboismEndpoints.DISCORD_INVITE_URL;
    /** Shell UI constant {@code ABOUT_QQ_GROUP}. */
    public static final String ABOUT_QQ_GROUP = TurboismEndpoints.QQ_GROUP_NUMBER;
    /** Shell UI constant {@code ABOUT_SPONSOR_LABEL_KEY}. */
    public static final String ABOUT_SPONSOR_LABEL_KEY = "about.support-me";
    /** Shell UI constant {@code ABOUT_DISCORD_LABEL_KEY}. */
    public static final String ABOUT_DISCORD_LABEL_KEY = "about.discord";
    /** Shell UI constant {@code ABOUT_QQ_GROUP_KEY}. */
    public static final String ABOUT_QQ_GROUP_KEY = "about.qq-group";

    private static final String ABOUT_LINK_SEPARATOR = " / ";
    private static final int ABOUT_BODY_WIDTH = 360;
    private static final int ABOUT_DIALOG_WIDTH = 380;
    private static final int ABOUT_DIALOG_HEIGHT = 278;
    private static final int ABOUT_LAYOUT_VGAP = 8;
    private static final String HTML_CONTENT_TYPE = "text/html";
    private static final String WINDOW_ABOUT_TITLE_KEY = "window.about.title";
    private static final String COMMON_TURBOISM_KEY = "common.turboism";
    private static final String ABOUT_TAGLINE_KEY = "about.tagline";
    private static final String ABOUT_LICENSE_KEY = "about.license";
    private static final String ABOUT_EULA_KEY = "about.eula";
    private static final String ABOUT_OPEN_FAILED_KEY = "about.open-failed";
    private static final String VERSION_RESOURCE_PATH = "/META-INF/turboism/framework-version.properties";
    private static final String VERSION_PROPERTY = "version";
    private static final String DISPLAY_VERSION_PROPERTY = "displayVersion";
    private static final String UNKNOWN_VERSION = "unknown";
    private static final String ABOUT_TAGLINE_LIGHT_HEX = "#6495ED";
    private static final String ABOUT_TAGLINE_DARK_HEX = "#8AB4F8";

    private final ShellWindowHost windowHost;
    private final PluginLocalization i18n;
    private final CoreLogWindow logWindow;
    private final ShellWindowHost.DialogSlot aboutSlot;
    private final ShellWindowHost.WindowSlot<GuideWindow> guideSlot;

    /**
     * Creates a new {@link InfoWindows} instance.
     *
     * @param windowHost the window host
     * @param i18n the i18n
     * @param logs the logs
     */
    public InfoWindows(final ShellWindowHost windowHost, final PluginLocalization i18n, final RuntimeLogReader logs) {
        this.windowHost = Objects.requireNonNull(windowHost, "windowHost");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.logWindow = new CoreLogWindow(i18n, Objects.requireNonNull(logs, "logs"));
        // Stop the log refresh timer synchronously on teardown so it never leaks when the EDT is wedged.
        windowHost.onCloseSync(logWindow::close);
        this.aboutSlot = windowHost.dialogSlot();
        this.guideSlot = windowHost.windowSlot(GuideWindow::dispose);
    }

    /** Opens or focuses the logs window. */
    public void showLogs() {
        logWindow.show();
    }

    /**
     * Opens or focuses the logs window pre-filtered by the given keyword (such as a plugin ID).
     *
     * @param keywordFilter the keyword filter
     */
    public void showLogsFiltered(final String keywordFilter) {
        logWindow.showFiltered(keywordFilter);
    }

    /** Opens or focuses the About dialog. */
    public void showAbout() {
        aboutSlot.openOrFocus(this::createAboutDialog);
    }

    /**
     * Opens the guide at its first page. Only user dismissal runs {@code dismissed}.
     *
     * @param dismissed the dismissed
     */
    public void showGuide(final Runnable dismissed) {
        Objects.requireNonNull(dismissed, "dismissed");
        guideSlot.openOrFocus(() -> new GuideWindow(i18n, dismissed), GuideWindow::show);
    }

    /** Test seam: returns the guide window this family owns, or {@code null} before first open. */
    GuideWindow guideWindowForTesting() {
        return guideSlot.current();
    }

    /** Test seam: reports whether the log refresh timer is still scheduled. */
    boolean refreshTimerRunning() {
        return logWindow.refreshTimerRunning();
    }

    private JDialog createAboutDialog() {
        ShellWindowHost.ensureSwingUis();
        final JDialog dialog =
                CoreDialogs.create(i18n.text(WINDOW_ABOUT_TITLE_KEY), ABOUT_DIALOG_WIDTH, ABOUT_DIALOG_HEIGHT);
        dialog.setLayout(new BorderLayout(0, ABOUT_LAYOUT_VGAP));

        final UiHostColorMode mode = TurboismThemeTokens.currentColorMode();
        final Color surface = TurboismThemeTokens.surfaceBackground(mode);
        final JEditorPane content =
                new JEditorPane(HTML_CONTENT_TYPE, aboutHtml(i18n, frameworkDisplayVersion(), mode));
        content.setEditable(false);
        content.setOpaque(true);
        content.setBackground(surface);
        content.addHyperlinkListener(event -> {
            if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED && event.getURL() != null) {
                openAboutLink(event.getURL().toString());
            }
        });

        // Center the pane inside the dialog; the fixed-width HTML table wraps the tagline and sets preferred size.
        final JPanel body = new JPanel(new GridBagLayout());
        body.setBackground(surface);
        body.add(content, new GridBagConstraints());

        dialog.add(body, BorderLayout.CENTER);
        return dialog;
    }

    /**
     * Builds the minimal centered HTML body for the About dialog using the active theme.
     *
     * @param i18n the i18n
     * @param version the version
     * @return the result
     */
    public static String aboutHtml(final PluginLocalization i18n, final String version) {
        return aboutHtml(i18n, version, TurboismThemeTokens.currentColorMode());
    }

    /**
     * Builds the minimal centered HTML body for the About dialog for an explicit host color mode.
     *
     * @param i18n the i18n
     * @param version the version
     * @param mode the mode
     * @return the result
     */
    public static String aboutHtml(final PluginLocalization i18n, final String version, final UiHostColorMode mode) {
        final boolean dark = TurboismThemeTokens.isDark(mode);
        final String surfaceHex = TurboismThemeTokens.toHex(TurboismThemeTokens.surfaceBackground(dark));
        final String textHex = TurboismThemeTokens.toHex(TurboismThemeTokens.textPrimary(dark));
        final String mutedHex = TurboismThemeTokens.toHex(TurboismThemeTokens.textMuted(dark));
        final String taglineHex = dark ? ABOUT_TAGLINE_DARK_HEX : ABOUT_TAGLINE_LIGHT_HEX;
        final String linkHex = TurboismThemeTokens.linkHex(dark);
        return "<html><head><meta charset=\"UTF-8\"><style>"
                + "body{margin:0;width:" + ABOUT_BODY_WIDTH + "px;"
                + "font-family:Inter,\"Segoe UI\",\"Microsoft YaHei\",sans-serif;"
                + "background:" + surfaceHex + ";color:" + textHex + ";}"
                + ".name{font-size:22px;font-weight:bold;text-align:center;}"
                + ".version{margin-top:4px;font-size:13px;color:" + mutedHex + ";text-align:center;}"
                + ".tagline{margin-top:10px;font-size:11px;color:" + taglineHex + ";text-align:center;}"
                + ".links{margin-top:14px;font-size:12px;text-align:center;}"
                + ".community{margin-top:8px;font-size:12px;color:" + mutedHex + ";text-align:center;}"
                + "a{text-decoration:none;}"
                + ".name a{color:" + textHex + ";}"
                + ".version a{color:" + mutedHex + ";}"
                + ".tagline a{color:" + taglineHex + ";}"
                + ".links a{color:" + linkHex + ";}"
                + ".community a{color:" + linkHex + ";}"
                + "</style></head><body>"
                + "<table width=\"" + ABOUT_BODY_WIDTH + "\" cellpadding=\"0\" cellspacing=\"0\">"
                + "<tr><td align=\"center\">"
                + "<div class=\"name\"><a href=\"" + ABOUT_HOMEPAGE + "\">"
                + ShellHtml.escape(i18n.text(COMMON_TURBOISM_KEY)) + "</a></div>"
                + "<div class=\"version\"><a href=\"" + TurboismEndpoints.DOWNLOAD_PAGE_URL + "\">"
                + ShellHtml.escape(version) + "</a></div>"
                + "<div class=\"tagline\"><a href=\"" + ABOUT_THANKS + "\">"
                + ShellHtml.escape(i18n.text(ABOUT_TAGLINE_KEY)) + "</a></div>"
                + "<div class=\"links\"><a href=\"" + ABOUT_LICENSE + "\">"
                + ShellHtml.escape(i18n.text(ABOUT_LICENSE_KEY)) + "</a>" + ABOUT_LINK_SEPARATOR
                + "<a href=\"" + ABOUT_EULA + "\">"
                + ShellHtml.escape(i18n.text(ABOUT_EULA_KEY)) + "</a>" + ABOUT_LINK_SEPARATOR
                + "<a href=\"" + ABOUT_SPONSOR + "\">"
                + ShellHtml.escape(i18n.text(ABOUT_SPONSOR_LABEL_KEY)) + "</a></div>"
                + "<div class=\"community\"><a href=\"" + ABOUT_DISCORD + "\">"
                + ShellHtml.escape(i18n.text(ABOUT_DISCORD_LABEL_KEY)) + "</a>" + ABOUT_LINK_SEPARATOR
                + ShellHtml.escape(i18n.format(ABOUT_QQ_GROUP_KEY, ABOUT_QQ_GROUP)) + "</div>"
                + "</td></tr></table>"
                + "</body></html>";
    }

    private void openAboutLink(final String value) {
        if (!ABOUT_HOMEPAGE.equals(value)
                && !ABOUT_THANKS.equals(value)
                && !TurboismEndpoints.DOWNLOAD_PAGE_URL.equals(value)
                && !ABOUT_LICENSE.equals(value)
                && !ABOUT_EULA.equals(value)
                && !ABOUT_SPONSOR.equals(value)
                && !ABOUT_DISCORD.equals(value)) {
            return;
        }
        if (!ShellWindowHost.openHttpLink(value)) {
            CoreDialogs.message(aboutSlot.current(), i18n.text(COMMON_TURBOISM_KEY), i18n.text(ABOUT_OPEN_FAILED_KEY));
        }
    }

    /**
     * Returns the packaged framework display version, falling back to {@link #frameworkVersion()}.
     *
     * @return the result
     */
    public static String frameworkDisplayVersion() {
        return packagedVersionProperty(DISPLAY_VERSION_PROPERTY, frameworkVersion());
    }

    /**
     * Returns the packaged framework semantic version, or {@code "unknown"} when unavailable.
     *
     * @return the result
     */
    public static String frameworkVersion() {
        return packagedVersionProperty(VERSION_PROPERTY, UNKNOWN_VERSION);
    }

    private static String packagedVersionProperty(final String key, final String fallback) {
        try (InputStream stream = InfoWindows.class.getResourceAsStream(VERSION_RESOURCE_PATH)) {
            if (stream == null) {
                return fallback;
            }
            final Properties properties = new Properties();
            properties.load(stream);
            return properties.getProperty(key, fallback);
        } catch (IOException unavailable) {
            return fallback;
        }
    }
}
