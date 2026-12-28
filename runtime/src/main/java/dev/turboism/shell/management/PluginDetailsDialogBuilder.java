package dev.turboism.shell.management;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.ui.panel.CollapsibleSection;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.event.HyperlinkEvent;

/**
 * Builds the plugin details dialog and formats metadata, compatibility, event contract,
 * and startup-timing sections.
 */
public final class PluginDetailsDialogBuilder {

    /** Seams into shell-level dialog, form, HTML, and settings helpers. */
    public interface HostOps {
        /** Ensures Swing UI defaults are initialized before constructing dialog components. */
        void ensureSwingUis();

        /**
         * Creates a modal details dialog owned by the plugins window.
         *
         * @param title localized dialog title
         * @param width initial dialog width in pixels
         * @param height initial dialog height in pixels
         * @return newly created dialog
         */
        JDialog createDialog(String title, int width, int height);

        /**
         * Creates a two-column form panel for displaying plugin metadata.
         *
         * @return newly created form panel
         */
        JPanel createFormPanel();

        /**
         * Adds a label/value row to a form panel.
         *
         * @param panel target form panel
         * @param row zero-based row index
         * @param label row label component
         * @param value row value component
         */
        void addFormRow(JPanel panel, int row, JComponent label, JComponent value);

        /**
         * Adds a full-width section component to a form panel.
         *
         * @param panel target form panel
         * @param row zero-based row index
         * @param section section panel to add
         */
        void addFormSection(JPanel panel, int row, JPanel section);

        /**
         * Appends trailing glue so form rows remain top-aligned.
         *
         * @param panel form panel to finalize
         */
        void finishForm(JPanel panel);

        /**
         * Escapes plain text for safe embedding inside Swing HTML labels.
         *
         * @param value raw text to escape
         * @return HTML-escaped string
         */
        String escapeHtml(String value);

        /**
         * Renders Markdown README content into an HTML document suitable for {@link JEditorPane}.
         *
         * @param markdown Markdown source text
         * @return rendered HTML document
         */
        String renderReadme(String markdown);

        /**
         * Returns whether the specified plugin exposes a settings screen.
         *
         * @param pluginId plugin identifier
         * @return {@code true} if settings are available for the plugin
         */
        boolean hasPluginSettings(String pluginId);

        /**
         * Opens the modal settings dialog for a plugin.
         *
         * @param owner parent window for the modal dialog
         * @param pluginId plugin identifier
         */
        void showPluginSettingsModal(Window owner, String pluginId);

        /**
         * Opens an external URL in the user's browser.
         *
         * @param url target URL
         */
        void openExternal(String url);
    }

    private static final int DETAILS_DIALOG_WIDTH = 760;
    private static final int DETAILS_DIALOG_HEIGHT = 620;
    private static final int LAYOUT_GAP = 8;
    private static final int BUTTON_GAP = 6;
    private static final int VERSION_GROUP_SIZE = 5;
    private static final String HTML_CONTENT_TYPE = "text/html";
    private static final String COMMON_CLOSE_KEY = "common.close";
    private static final String COMMON_NONE_KEY = "common.none";
    private static final String COMMON_YES_KEY = "common.yes";
    private static final String COMMON_NO_KEY = "common.no";
    private static final String WINDOW_PLUGIN_DETAILS_TITLE_KEY = "window.plugin-details.title";
    private static final String PLUGINS_DETAILS_STARTUP_TIME_KEY = "plugins.details.startup-time";
    private static final String PLUGINS_DETAILS_EDT_WAIT_KEY = "plugins.details.edt-wait";
    private static final String PLUGINS_DETAILS_EDT_WAIT_VALUE_KEY = "plugins.details.edt-wait.value";
    private static final String PLUGINS_DETAILS_EDT_WAIT_NONE_KEY = "plugins.details.edt-wait.none";
    private static final String PLUGINS_DETAILS_STARTUP_PHASES_KEY = "plugins.details.startup-phases";
    private static final String PLUGINS_SETTINGS_KEY = "plugins.settings";
    private static final String PLUGINS_DETAILS_README_UNAVAILABLE_KEY = "plugins.details.readme-unavailable";
    private static final String PLUGINS_DETAILS_METADATA_KEY = "plugins.details.metadata";
    private static final String PLUGINS_DETAILS_TECHNICAL_SECTION_KEY = "plugins.details.technical-section";
    private static final String PLUGINS_DETAILS_EVENT_REQUIRED_KEY = "plugins.details.event-import.required";
    private static final String PLUGINS_DETAILS_EVENT_OPTIONAL_KEY = "plugins.details.event-import.optional";
    private static final String PLUGINS_DETAILS_README_KEY = "plugins.details.readme";
    private static final String PLUGINS_DETAILS_OPEN_WEBSITE_KEY = "plugins.details.open-website";
    private static final String PLUGINS_DETAILS_UNDECLARED_KEY = "plugins.details.undeclared";
    private static final String PLUGINS_CATEGORY_PREFIX = "plugin.category.";
    private static final String MARKET_HOT_RELOAD_SUPPORTED_KEY = "market.hot-reload.supported";
    private static final String MARKET_HOT_RELOAD_RESTART_KEY = "market.hot-reload.restart-required";

    private final PluginLocalization i18n;
    private final HostOps host;

    /**
     * Creates a builder for plugin details dialogs.
     *
     * @param i18n localization helper for field labels and values
     * @param host shell-level UI and navigation helpers
     */
    public PluginDetailsDialogBuilder(final PluginLocalization i18n, final HostOps host) {
        this.i18n = Objects.requireNonNull(i18n, "i18n");
        this.host = Objects.requireNonNull(host, "host");
    }

    /**
     * Builds the populated plugin details dialog for the given plugin metadata.
     *
     * @param details plugin metadata, compatibility, event contract, and README payload
     * @return constructed dialog ready to be shown
     */
    public JDialog build(final CorePluginManagement.PluginDetails details) {
        host.ensureSwingUis();
        final CorePluginManagement.PluginInfo plugin = details.plugin();
        final JDialog dialog = host.createDialog(
                i18n.format(WINDOW_PLUGIN_DETAILS_TITLE_KEY, plugin.name()),
                DETAILS_DIALOG_WIDTH,
                DETAILS_DIALOG_HEIGHT);
        dialog.setLayout(new BorderLayout(LAYOUT_GAP, LAYOUT_GAP));

        final JPanel metadata = host.createFormPanel();
        int row = 0;
        row = detail(metadata, row, "plugins.details.name", plugin.name());
        row = detail(metadata, row, "plugins.details.version", plugin.version());
        row = detail(metadata, row, "plugins.details.description", plugin.description());
        row = detail(
                metadata,
                row,
                "plugins.details.state",
                PluginTableSupport.localizeState(i18n, plugin.effectiveState()));
        row = detail(
                metadata,
                row,
                "plugins.details.desired",
                PluginTableSupport.localizeState(i18n, plugin.desiredState()));
        row = detail(
                metadata,
                row,
                "plugins.details.pending",
                plugin.pendingOperation()
                        .map(pending -> PluginTableSupport.localizePendingOperation(i18n, pending))
                        .orElse(text(COMMON_NONE_KEY)));
        row = detail(metadata, row, "plugins.details.category", text(PLUGINS_CATEGORY_PREFIX + plugin.category()));
        row = detail(
                metadata,
                row,
                "plugins.details.hot-reload",
                details.hotReload() ? text(MARKET_HOT_RELOAD_SUPPORTED_KEY) : text(MARKET_HOT_RELOAD_RESTART_KEY));
        row = detail(metadata, row, "plugins.details.authors", valueOrNone(formatAuthors(details.authors())));
        row = detail(metadata, row, "plugins.details.license", valueOrNone(details.license()));
        row = detail(metadata, row, "plugins.details.website", details.website().orElse(text(COMMON_NONE_KEY)));
        row = detail(metadata, row, "plugins.details.tags", valueOrNone(String.join(", ", plugin.tags())));
        row = detail(
                metadata, row, "plugins.details.dependencies", valueOrNone(formatDependencies(details.dependencies())));
        row = detail(
                metadata, row, "plugins.details.permissions", valueOrNone(formatPermissions(details.permissions())));
        row = detail(metadata, row, "plugins.details.locales", valueOrNone(String.join(", ", details.locales())));
        row = detail(metadata, row, "plugins.details.ui", details.ui());

        final JPanel technicalContent = host.createFormPanel();
        int techRow = 0;
        techRow = detail(technicalContent, techRow, "plugins.details.id", plugin.id());
        techRow = detail(technicalContent, techRow, "plugins.details.api", valueOrNone(details.turboismApi()));
        techRow = detail(
                technicalContent,
                techRow,
                "plugins.details.capabilities",
                valueOrNone(String.join(", ", details.capabilities())));
        techRow = detail(
                technicalContent,
                techRow,
                "plugins.details.requires-cubism",
                details.requiresCubism() ? text(COMMON_YES_KEY) : text(COMMON_NO_KEY));
        if (details.requiresCubism()) {
            final Optional<CorePluginManagement.CubismCompatibility> compatibility = details.cubismCompatibility();
            techRow = detail(
                    technicalContent,
                    techRow,
                    "plugins.details.cubism-supported",
                    compatibility
                            .map(value -> formatVersions(value.supportedVersions()))
                            .orElse(text(PLUGINS_DETAILS_UNDECLARED_KEY)));
            techRow = detail(
                    technicalContent,
                    techRow,
                    "plugins.details.cubism-full",
                    compatibility
                            .flatMap(CorePluginManagement.CubismCompatibility::fullFeatureVersions)
                            .map(this::formatVersions)
                            .orElse(text(PLUGINS_DETAILS_UNDECLARED_KEY)));
            techRow = detail(
                    technicalContent,
                    techRow,
                    "plugins.details.cubism-partial",
                    compatibility
                            .flatMap(value -> value.fullFeatureVersions()
                                    .map(full -> value.supportedVersions().stream()
                                            .filter(version -> !full.contains(version))
                                            .toList()))
                            .map(this::formatVersions)
                            .orElse(text(PLUGINS_DETAILS_UNDECLARED_KEY)));
        }
        techRow = detail(
                technicalContent,
                techRow,
                "plugins.details.entrypoints",
                valueOrNone(String.join("\n", details.entrypoints())));
        techRow = detail(
                technicalContent,
                techRow,
                "plugins.details.resources",
                valueOrNone(String.join("\n", details.resources())));
        techRow = detail(technicalContent, techRow, "plugins.details.i18n-base", valueOrNone(details.i18nBaseName()));
        techRow = detail(
                technicalContent,
                techRow,
                "plugins.details.event-exports",
                valueOrNone(formatEventExports(details.eventExports())));
        techRow = detail(
                technicalContent,
                techRow,
                "plugins.details.event-imports",
                valueOrNone(formatEventImports(i18n, details.eventImports())));
        final Optional<CorePluginManagement.StartupMetrics> startupMetrics = plugin.startupMetrics();
        techRow = detail(
                technicalContent,
                techRow,
                PLUGINS_DETAILS_STARTUP_TIME_KEY,
                startupMetrics
                        .map(metrics -> PluginTableSupport.formatStartupMillis(i18n, metrics.loadMillis()))
                        .orElse(text(COMMON_NONE_KEY)));
        techRow = detail(
                technicalContent,
                techRow,
                PLUGINS_DETAILS_EDT_WAIT_KEY,
                startupMetrics.map(this::formatEdtWait).orElse(text(COMMON_NONE_KEY)));
        final String phaseTimeline = startupMetrics
                .map(CorePluginManagement.StartupMetrics::phaseTimeline)
                .filter(timeline -> !timeline.isBlank())
                .orElse(text(COMMON_NONE_KEY));
        wrappedDetail(technicalContent, techRow, PLUGINS_DETAILS_STARTUP_PHASES_KEY, phaseTimeline);

        final JPanel technicalSection = CollapsibleSection.create(
                text(PLUGINS_DETAILS_TECHNICAL_SECTION_KEY), technicalContent, false, i18n.locale());
        technicalSection.setName(PLUGINS_DETAILS_TECHNICAL_SECTION_KEY);
        host.addFormSection(metadata, row, technicalSection);
        host.finishForm(metadata);

        final JEditorPane readme = new JEditorPane(
                HTML_CONTENT_TYPE,
                details.readme()
                        .map(host::renderReadme)
                        .orElseGet(() -> host.renderReadme(text(PLUGINS_DETAILS_README_UNAVAILABLE_KEY))));
        readme.setEditable(false);
        readme.setCaretPosition(0);
        readme.addHyperlinkListener(event -> {
            if (event.getEventType() == HyperlinkEvent.EventType.ACTIVATED && event.getURL() != null) {
                host.openExternal(event.getURL().toString());
            }
        });

        final JTabbedPane tabs = new JTabbedPane();
        tabs.addTab(text(PLUGINS_DETAILS_METADATA_KEY), new JScrollPane(metadata));
        tabs.addTab(text(PLUGINS_DETAILS_README_KEY), new JScrollPane(readme));

        final JButton settings = new JButton(text(PLUGINS_SETTINGS_KEY));
        settings.setName(PLUGINS_SETTINGS_KEY);
        settings.setEnabled(host.hasPluginSettings(plugin.id()));
        settings.addActionListener(ignored -> host.showPluginSettingsModal(dialog, plugin.id()));
        final JButton website = new JButton(text(PLUGINS_DETAILS_OPEN_WEBSITE_KEY));
        website.setEnabled(details.website().isPresent());
        website.addActionListener(ignored -> details.website().ifPresent(host::openExternal));
        final JButton close = new JButton(text(COMMON_CLOSE_KEY));
        close.addActionListener(ignored -> dialog.setVisible(false));
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, BUTTON_GAP, 0));
        buttons.add(settings);
        buttons.add(website);
        buttons.add(close);

        dialog.add(tabs, BorderLayout.CENTER);
        dialog.add(buttons, BorderLayout.SOUTH);
        return dialog;
    }

    /**
     * Formats declared event imports as newline-separated human-readable entries.
     *
     * @param i18n localization helper for required/optional labels
     * @param imports declared event imports
     * @return formatted multiline string
     */
    public static String formatEventImports(
            final PluginLocalization i18n, final List<CorePluginManagement.EventImport> imports) {
        return imports.stream()
                .map(imported -> imported.providerId() + ":" + imported.eventId()
                        + " " + imported.contractVersion() + " [" + imported.eventType() + "] "
                        + i18n.text(
                                imported.required()
                                        ? PLUGINS_DETAILS_EVENT_REQUIRED_KEY
                                        : PLUGINS_DETAILS_EVENT_OPTIONAL_KEY))
                .collect(Collectors.joining("\n"));
    }

    private int detail(final JPanel panel, final int row, final String labelKey, final String value) {
        final JLabel content = new JLabel("<html>" + host.escapeHtml(value).replace("\n", "<br>") + "</html>");
        host.addFormRow(panel, row, new JLabel(text(labelKey)), content);
        return row + 1;
    }

    private int wrappedDetail(final JPanel panel, final int row, final String labelKey, final String value) {
        final String escaped = host.escapeHtml(value).replace("\n", "<br>");
        final JLabel content = new JLabel("<html><div style='width: 360px'>" + escaped + "</div></html>");
        host.addFormRow(panel, row, new JLabel(text(labelKey)), content);
        return row + 1;
    }

    private String formatVersions(final List<String> versions) {
        if (versions.isEmpty()) {
            return text(COMMON_NONE_KEY);
        }
        final List<String> lines = new ArrayList<>();
        for (int start = 0; start < versions.size(); start += VERSION_GROUP_SIZE) {
            lines.add(
                    String.join(", ", versions.subList(start, Math.min(start + VERSION_GROUP_SIZE, versions.size()))));
        }
        return String.join("\n", lines);
    }

    private String valueOrNone(final String value) {
        return value == null || value.isBlank() ? text(COMMON_NONE_KEY) : value;
    }

    private String formatEdtWait(final CorePluginManagement.StartupMetrics metrics) {
        if (metrics.edtCalls() <= 0L) {
            return i18n.contains(PLUGINS_DETAILS_EDT_WAIT_NONE_KEY) ? text(PLUGINS_DETAILS_EDT_WAIT_NONE_KEY) : "0 ms";
        }
        final String waitText = Long.toString(metrics.edtWaitMillis());
        final String callsText = Long.toString(metrics.edtCalls());
        return i18n.contains(PLUGINS_DETAILS_EDT_WAIT_VALUE_KEY)
                ? i18n.format(PLUGINS_DETAILS_EDT_WAIT_VALUE_KEY, waitText, callsText)
                : waitText + " ms (" + callsText + ")";
    }

    private String text(final String key) {
        return i18n.text(key);
    }

    private static String formatAuthors(final List<CorePluginManagement.Author> authors) {
        return authors.stream()
                .map(author -> author.email()
                        .map(email -> author.name() + " <" + email + ">")
                        .orElse(author.name()))
                .collect(Collectors.joining(", "));
    }

    private static String formatDependencies(final List<CorePluginManagement.Dependency> dependencies) {
        return dependencies.stream()
                .map(dependency -> {
                    final StringBuilder value = new StringBuilder(dependency.id());
                    if (!dependency.version().isBlank()) {
                        value.append(' ').append(dependency.version());
                    }
                    if (!dependency.type().isBlank()) {
                        value.append(" [").append(dependency.type()).append(']');
                    }
                    dependency
                            .reason()
                            .filter(reason -> !reason.isBlank())
                            .ifPresent(reason -> value.append(" — ").append(reason));
                    return value.toString();
                })
                .collect(Collectors.joining("\n"));
    }

    private static String formatPermissions(final List<CorePluginManagement.Permission> permissions) {
        return permissions.stream()
                .map(permission -> {
                    final StringBuilder value = new StringBuilder(permission.id());
                    if (!permission.scope().isBlank()) {
                        value.append(" [").append(permission.scope()).append(']');
                    }
                    permission
                            .reason()
                            .filter(reason -> !reason.isBlank())
                            .ifPresent(reason -> value.append(" — ").append(reason));
                    return value.toString();
                })
                .collect(Collectors.joining("\n"));
    }

    private static String formatEventExports(final List<CorePluginManagement.EventExport> exports) {
        return exports.stream()
                .map(exported -> exported.id() + " " + exported.contractVersion() + " [" + exported.eventType() + "]")
                .collect(Collectors.joining("\n"));
    }
}
