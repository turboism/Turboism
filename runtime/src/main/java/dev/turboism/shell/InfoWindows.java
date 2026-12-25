package dev.turboism.shell;

import dev.turboism.internal.TurboismEndpoints;
import dev.turboism.internal.core.ShellServices;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.runtime.RuntimeLogReader;
import dev.turboism.sdk.ui.UiHostColorMode;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.HeadlessException;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.datatransfer.StringSelection;
import java.io.IOException;
import java.io.InputStream;
import java.util.Objects;
import java.util.Properties;
import java.util.function.Consumer;
import java.util.function.Predicate;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.event.HyperlinkEvent;

/** Owns the About, Guide, and Logs information windows. */
final class InfoWindows {

    static final String ABOUT_HOMEPAGE = TurboismEndpoints.WWW_ORIGIN;
    static final String ABOUT_THANKS = TurboismEndpoints.THANKS_ORIGIN;
    static final String ABOUT_LICENSE = TurboismEndpoints.GITHUB_LICENSE_URL;
    static final String ABOUT_EULA = TurboismEndpoints.GITHUB_EULA_URL;
    static final String ABOUT_SPONSOR = TurboismEndpoints.SPONSOR_PAGE_URL;
    static final String ABOUT_NEW_ISSUE = TurboismEndpoints.GITHUB_NEW_ISSUE_URL;
    static final String ABOUT_SPONSOR_LABEL_KEY = "about.support-me";

    private static final String ABOUT_LINK_SEPARATOR = " / ";
    private static final int ABOUT_BODY_WIDTH = 360;
    private static final int ABOUT_DIALOG_WIDTH = 460;
    private static final int ABOUT_DIALOG_HEIGHT = 450;
    private static final int ABOUT_LAYOUT_VGAP = 8;
    private static final int ABOUT_OUTER_PADDING = 14;
    private static final int SUMMARY_PADDING = 10;
    private static final int SUMMARY_ROW_INSET = 3;
    private static final int SUMMARY_COL_GAP = 10;
    private static final int SUMMARY_FONT_SIZE = 12;
    private static final int ACTION_GAP = 8;
    private static final String HTML_CONTENT_TYPE = "text/html";
    private static final String WINDOW_ABOUT_TITLE_KEY = "window.about.title";
    private static final String COMMON_TURBOISM_KEY = "common.turboism";
    private static final String ABOUT_TAGLINE_KEY = "about.tagline";
    private static final String ABOUT_LICENSE_KEY = "about.license";
    private static final String ABOUT_EULA_KEY = "about.eula";
    private static final String ABOUT_OPEN_FAILED_KEY = "about.open-failed";
    private static final String ABOUT_ENV_TURBOISM_KEY = "about.env.turboism";
    private static final String ABOUT_ENV_CUBISM_KEY = "about.env.cubism";
    private static final String ABOUT_ENV_OS_KEY = "about.env.os";
    private static final String ABOUT_ENV_JAVA_KEY = "about.env.java";
    private static final String ABOUT_ENV_PLUGINS_KEY = "about.env.plugins";
    private static final String ABOUT_ENV_UNAVAILABLE_KEY = "about.env.unavailable";
    private static final String ABOUT_COPY_SYSTEM_INFO_KEY = "about.copy-system-info";
    private static final String ABOUT_COPY_SYSTEM_INFO_TOOLTIP_KEY = "about.copy-system-info.tooltip";
    private static final String ABOUT_COPY_SUCCESS_KEY = "about.copy-system-info.success";
    private static final String ABOUT_COPY_FAILED_KEY = "about.copy-system-info.failed";
    private static final String ABOUT_REPORT_ISSUE_KEY = "about.report-issue";
    private static final String ABOUT_REPORT_ISSUE_TOOLTIP_KEY = "about.report-issue.tooltip";
    private static final String ABOUT_REPORT_FALLBACK_COPIED_KEY = "about.report-issue.fallback-copied";
    private static final String VERSION_RESOURCE_PATH = "/META-INF/turboism/framework-version.properties";
    private static final String VERSION_PROPERTY = "version";
    private static final String DISPLAY_VERSION_PROPERTY = "displayVersion";
    private static final String UNKNOWN_VERSION = "unknown";
    private static final String ABOUT_TAGLINE_LIGHT_HEX = "#6495ED";
    private static final String ABOUT_TAGLINE_DARK_HEX = "#8AB4F8";

    private final PluginLocalization i18n;
    private final ShellDiagnostics diagnostics;
    private final Consumer<String> clipboardWriter;
    private final Predicate<String> linkOpener;
    private final CoreLogWindow logWindow;
    private final ShellWindowHost.DialogSlot aboutSlot;
    private final ShellWindowHost.WindowSlot<GuideWindow> guideSlot;

    private JLabel turboismValueLabel;
    private JLabel cubismValueLabel;
    private JLabel osValueLabel;
    private JLabel javaValueLabel;
    private JLabel pluginsValueLabel;
    private JLabel aboutStatusLabel;
    private JButton copySystemInfoButton;
    private JButton reportIssueButton;

    InfoWindows(final ShellWindowHost windowHost, final PluginLocalization i18n, final RuntimeLogReader logs) {
        this(
                windowHost,
                i18n,
                logs,
                ShellDiagnostics.unavailable(),
                InfoWindows::writeClipboard,
                ShellWindowHost::openHttpLink);
    }

    InfoWindows(final ShellWindowHost windowHost, final PluginLocalization i18n, final ShellServices services) {
        this(
                windowHost,
                i18n,
                Objects.requireNonNull(services, "services").logs(),
                ShellDiagnostics.forServices(services),
                InfoWindows::writeClipboard,
                ShellWindowHost::openHttpLink);
    }

    InfoWindows(
            final ShellWindowHost windowHost,
            final PluginLocalization i18n,
            final RuntimeLogReader logs,
            final ShellDiagnostics diagnostics,
            final Consumer<String> clipboardWriter,
            final Predicate<String> linkOpener) {
        Objects.requireNonNull(windowHost, "windowHost");
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.diagnostics = Objects.requireNonNull(diagnostics, "diagnostics");
        this.clipboardWriter = Objects.requireNonNull(clipboardWriter, "clipboardWriter");
        this.linkOpener = Objects.requireNonNull(linkOpener, "linkOpener");
        this.logWindow = new CoreLogWindow(i18n, Objects.requireNonNull(logs, "logs"), diagnostics);
        // Stop the log refresh timer synchronously on teardown so it never leaks when the EDT is wedged.
        windowHost.onCloseSync(logWindow::close);
        this.aboutSlot = windowHost.dialogSlot();
        this.guideSlot = windowHost.windowSlot(GuideWindow::dispose);
    }

    /** Opens or focuses the logs window. */
    void showLogs() {
        logWindow.show();
    }

    /** Opens or focuses the About dialog, refreshing environment details and clearing stale status. */
    void showAbout() {
        aboutSlot.openOrFocus(this::createAboutDialog, this::refreshAboutDialog);
    }

    /** Opens the guide at its first page. Only user dismissal runs {@code dismissed}. */
    void showGuide(final Runnable dismissed) {
        Objects.requireNonNull(dismissed, "dismissed");
        guideSlot.openOrFocus(() -> new GuideWindow(i18n, dismissed), GuideWindow::show);
    }

    /** Test seam: returns the guide window this family owns, or {@code null} before first open. */
    GuideWindow guideWindowForTesting() {
        return guideSlot.current();
    }

    /** Test seam: returns the About dialog this family owns, or {@code null} before first open. */
    JDialog aboutDialogForTesting() {
        return aboutSlot.current();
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
        final boolean dark = TurboismThemeTokens.isDark(mode);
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

        final JPanel headerPanel = new JPanel(new GridBagLayout());
        headerPanel.setBackground(surface);
        headerPanel.setBorder(
                BorderFactory.createEmptyBorder(ABOUT_OUTER_PADDING, ABOUT_OUTER_PADDING, 0, ABOUT_OUTER_PADDING));
        headerPanel.add(content, new GridBagConstraints());

        final JPanel summaryCard = createEnvironmentSummaryCard(dark);
        final JPanel centerWrapper = new JPanel(new BorderLayout(0, ABOUT_LAYOUT_VGAP));
        centerWrapper.setBackground(surface);
        centerWrapper.setBorder(BorderFactory.createEmptyBorder(0, ABOUT_OUTER_PADDING, 0, ABOUT_OUTER_PADDING));
        centerWrapper.add(summaryCard, BorderLayout.CENTER);

        final JPanel footer = createAboutFooter(surface);

        final JPanel root = new JPanel(new BorderLayout(0, ABOUT_LAYOUT_VGAP));
        root.setBackground(surface);
        root.add(headerPanel, BorderLayout.NORTH);
        root.add(centerWrapper, BorderLayout.CENTER);
        root.add(footer, BorderLayout.SOUTH);

        dialog.add(root, BorderLayout.CENTER);
        refreshAboutDialog();
        return dialog;
    }

    private JPanel createEnvironmentSummaryCard(final boolean dark) {
        final JPanel card = new JPanel(new GridBagLayout());
        card.setOpaque(true);
        card.setBackground(ShellThemeTokens.cardSubtleBackground(dark));
        card.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(ShellThemeTokens.borderColor(dark)),
                BorderFactory.createEmptyBorder(SUMMARY_PADDING, SUMMARY_PADDING, SUMMARY_PADDING, SUMMARY_PADDING)));

        final Color keyColor = TurboismThemeTokens.textMuted(dark);
        final Color valueColor = TurboismThemeTokens.textPrimary(dark);
        turboismValueLabel = createSummaryValueLabel(valueColor);
        cubismValueLabel = createSummaryValueLabel(valueColor);
        osValueLabel = createSummaryValueLabel(valueColor);
        javaValueLabel = createSummaryValueLabel(valueColor);
        pluginsValueLabel = createSummaryValueLabel(valueColor);

        addSummaryRow(card, 0, i18n.text(ABOUT_ENV_TURBOISM_KEY), turboismValueLabel, keyColor);
        addSummaryRow(card, 1, i18n.text(ABOUT_ENV_CUBISM_KEY), cubismValueLabel, keyColor);
        addSummaryRow(card, 2, i18n.text(ABOUT_ENV_OS_KEY), osValueLabel, keyColor);
        addSummaryRow(card, 3, i18n.text(ABOUT_ENV_JAVA_KEY), javaValueLabel, keyColor);
        addSummaryRow(card, 4, i18n.text(ABOUT_ENV_PLUGINS_KEY), pluginsValueLabel, keyColor);
        return card;
    }

    private static JLabel createSummaryValueLabel(final Color color) {
        final JLabel label = new JLabel();
        label.setForeground(color);
        label.setFont(label.getFont().deriveFont(Font.PLAIN, SUMMARY_FONT_SIZE));
        return label;
    }

    private static void addSummaryRow(
            final JPanel card, final int row, final String keyText, final JLabel valueLabel, final Color keyColor) {
        final JLabel keyLabel = new JLabel(keyText);
        keyLabel.setForeground(keyColor);
        keyLabel.setFont(keyLabel.getFont().deriveFont(Font.BOLD, SUMMARY_FONT_SIZE));

        final GridBagConstraints left = new GridBagConstraints();
        left.gridx = 0;
        left.gridy = row;
        left.anchor = GridBagConstraints.WEST;
        left.insets = new Insets(SUMMARY_ROW_INSET, 0, SUMMARY_ROW_INSET, SUMMARY_COL_GAP);
        card.add(keyLabel, left);

        final GridBagConstraints right = new GridBagConstraints();
        right.gridx = 1;
        right.gridy = row;
        right.weightx = 1.0;
        right.fill = GridBagConstraints.HORIZONTAL;
        right.anchor = GridBagConstraints.WEST;
        right.insets = new Insets(SUMMARY_ROW_INSET, 0, SUMMARY_ROW_INSET, 0);
        card.add(valueLabel, right);
    }

    private JPanel createAboutFooter(final Color surface) {
        copySystemInfoButton = new JButton(i18n.text(ABOUT_COPY_SYSTEM_INFO_KEY));
        copySystemInfoButton.setToolTipText(i18n.text(ABOUT_COPY_SYSTEM_INFO_TOOLTIP_KEY));
        copySystemInfoButton.addActionListener(ignored -> copySystemInfo());

        reportIssueButton = new JButton(i18n.text(ABOUT_REPORT_ISSUE_KEY));
        reportIssueButton.setToolTipText(i18n.text(ABOUT_REPORT_ISSUE_TOOLTIP_KEY));
        reportIssueButton.addActionListener(ignored -> reportIssue());

        final JPanel buttonRow = new JPanel(new FlowLayout(FlowLayout.CENTER, ACTION_GAP, 0));
        buttonRow.setBackground(surface);
        buttonRow.add(copySystemInfoButton);
        buttonRow.add(reportIssueButton);

        aboutStatusLabel = new JLabel(" ", SwingConstants.CENTER);
        aboutStatusLabel.setFont(aboutStatusLabel.getFont().deriveFont(Font.PLAIN, SUMMARY_FONT_SIZE));
        aboutStatusLabel.setBorder(BorderFactory.createEmptyBorder(4, 0, 0, 0));

        final JPanel footer = new JPanel(new BorderLayout(0, 4));
        footer.setBackground(surface);
        footer.setBorder(
                BorderFactory.createEmptyBorder(0, ABOUT_OUTER_PADDING, ABOUT_OUTER_PADDING, ABOUT_OUTER_PADDING));
        footer.add(buttonRow, BorderLayout.NORTH);
        footer.add(aboutStatusLabel, BorderLayout.SOUTH);
        return footer;
    }

    private void refreshAboutDialog() {
        final ShellDiagnostics.Snapshot snapshot = diagnostics.collect();
        final DiagnosticsRedactor redactor = diagnostics.redactor();
        if (turboismValueLabel != null) {
            turboismValueLabel.setText(redactor.redact(snapshot.turboismDisplayVersion()));
        }
        if (cubismValueLabel != null) {
            cubismValueLabel.setText(redactor.redact(snapshot.cubismDisplay(i18n.text(ABOUT_ENV_UNAVAILABLE_KEY))));
        }
        if (osValueLabel != null) {
            osValueLabel.setText(redactor.redact(snapshot.osDisplay()));
        }
        if (javaValueLabel != null) {
            javaValueLabel.setText(redactor.redact(snapshot.javaRuntime()));
        }
        if (pluginsValueLabel != null) {
            pluginsValueLabel.setText(String.valueOf(snapshot.installedPluginCount()));
        }
        if (aboutStatusLabel != null) {
            aboutStatusLabel.setText(" ");
        }
    }

    private void copySystemInfo() {
        final ShellDiagnostics.Snapshot snapshot = diagnostics.collect();
        final String markdown = diagnostics.formatSystemInfoMarkdown(snapshot);
        try {
            clipboardWriter.accept(markdown);
            showAboutStatus(i18n.text(ABOUT_COPY_SUCCESS_KEY), false);
        } catch (IllegalStateException | HeadlessException | SecurityException failure) {
            showAboutStatus(i18n.text(ABOUT_COPY_FAILED_KEY), true);
        }
    }

    private void reportIssue() {
        final ShellDiagnostics.Snapshot snapshot = diagnostics.collect();
        final String issueUrl = diagnostics.buildGitHubIssueUrl(snapshot);
        if (openAboutLink(issueUrl, false)) {
            if (aboutStatusLabel != null) {
                aboutStatusLabel.setText(" ");
            }
            return;
        }
        try {
            clipboardWriter.accept(diagnostics.formatIssueFallbackText(snapshot));
            showAboutStatus(i18n.text(ABOUT_REPORT_FALLBACK_COPIED_KEY), false);
        } catch (IllegalStateException | HeadlessException | SecurityException failure) {
            showAboutStatus(i18n.text(ABOUT_OPEN_FAILED_KEY), true);
        }
    }

    private void showAboutStatus(final String message, final boolean error) {
        if (aboutStatusLabel == null) {
            return;
        }
        final boolean dark = ShellThemeTokens.isDark(aboutStatusLabel);
        aboutStatusLabel.setForeground(
                error ? ShellThemeTokens.errorForeground(dark) : ShellThemeTokens.successForeground(dark));
        aboutStatusLabel.setText(message);
    }

    /** Builds the minimal centered HTML body for the About dialog using the active theme. */
    static String aboutHtml(final PluginLocalization i18n, final String version) {
        return aboutHtml(i18n, version, TurboismThemeTokens.currentColorMode());
    }

    /** Builds the minimal centered HTML body for the About dialog for an explicit host color mode. */
    static String aboutHtml(final PluginLocalization i18n, final String version, final UiHostColorMode mode) {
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
                + "a{text-decoration:none;}"
                + ".name a{color:" + textHex + ";}"
                + ".version a{color:" + mutedHex + ";}"
                + ".tagline a{color:" + taglineHex + ";}"
                + ".links a{color:" + linkHex + ";}"
                + "</style></head><body>"
                + "<table width=\"" + ABOUT_BODY_WIDTH + "\" cellpadding=\"0\" cellspacing=\"0\">"
                + "<tr><td align=\"center\">"
                + "<div class=\"name\"><a href=\"" + ABOUT_HOMEPAGE + "\">"
                + ShellHtml.escape(i18n.text(COMMON_TURBOISM_KEY)) + "</a></div>"
                + "<div class=\"version\"><a href=\"" + UpdateWindows.UPDATE_DOWNLOAD_PAGE + "\">"
                + ShellHtml.escape(version) + "</a></div>"
                + "<div class=\"tagline\"><a href=\"" + ABOUT_THANKS + "\">"
                + ShellHtml.escape(i18n.text(ABOUT_TAGLINE_KEY)) + "</a></div>"
                + "<div class=\"links\"><a href=\"" + ABOUT_LICENSE + "\">"
                + ShellHtml.escape(i18n.text(ABOUT_LICENSE_KEY)) + "</a>" + ABOUT_LINK_SEPARATOR
                + "<a href=\"" + ABOUT_EULA + "\">"
                + ShellHtml.escape(i18n.text(ABOUT_EULA_KEY)) + "</a>" + ABOUT_LINK_SEPARATOR
                + "<a href=\"" + ABOUT_SPONSOR + "\">"
                + ShellHtml.escape(i18n.text(ABOUT_SPONSOR_LABEL_KEY)) + "</a></div>"
                + "</td></tr></table>"
                + "</body></html>";
    }

    /** Reports whether {@code value} is an admitted static About link or pre-filled GitHub issue URL. */
    static boolean isAllowedAboutLink(final String value) {
        if (value == null || !ShellWindowHost.httpLinkAllowed(value)) {
            return false;
        }
        if (ABOUT_HOMEPAGE.equals(value)
                || ABOUT_THANKS.equals(value)
                || UpdateWindows.UPDATE_DOWNLOAD_PAGE.equals(value)
                || ABOUT_LICENSE.equals(value)
                || ABOUT_EULA.equals(value)
                || ABOUT_SPONSOR.equals(value)
                || ABOUT_NEW_ISSUE.equals(value)) {
            return true;
        }
        return value.startsWith(ABOUT_NEW_ISSUE + "?");
    }

    private void openAboutLink(final String value) {
        openAboutLink(value, true);
    }

    private boolean openAboutLink(final String value, final boolean showModalOnFailure) {
        if (!isAllowedAboutLink(value)) {
            return false;
        }
        if (linkOpener.test(value)) {
            return true;
        }
        if (showModalOnFailure) {
            CoreDialogs.message(aboutSlot.current(), i18n.text(COMMON_TURBOISM_KEY), i18n.text(ABOUT_OPEN_FAILED_KEY));
        }
        return false;
    }

    private static void writeClipboard(final String text) {
        Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(text), null);
    }

    /** Returns the packaged framework display version, falling back to {@link #frameworkVersion()}. */
    static String frameworkDisplayVersion() {
        return packagedVersionProperty(DISPLAY_VERSION_PROPERTY, frameworkVersion());
    }

    /** Returns the packaged framework semantic version, or {@code "unknown"} when unavailable. */
    static String frameworkVersion() {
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
