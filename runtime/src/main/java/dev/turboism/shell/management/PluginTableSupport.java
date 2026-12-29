package dev.turboism.shell.management;

import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.window.TurboismCardPageView;
import dev.turboism.sdk.ui.window.TurboismThemeTokens;
import java.awt.Component;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalLong;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.stream.Collectors;
import javax.swing.AbstractAction;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.RowFilter;
import javax.swing.RowSorter;
import javax.swing.SortOrder;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.TableCellRenderer;
import javax.swing.table.TableColumnModel;
import javax.swing.table.TableRowSorter;

/**
 * Table model, column/sorter configuration, row filtering, and status/startup formatting
 * for the installed-plugins table.
 */
public final class PluginTableSupport {

    /** Runtime filter index matching all runtimes. */
    public static final int RUNTIME_FILTER_ALL = 0;

    /** Runtime filter index matching Java plugins only. */
    public static final int RUNTIME_FILTER_JAVA = 1;

    /** Runtime filter index matching Python plugins only. */
    public static final int RUNTIME_FILTER_PYTHON = 2;

    /** Status filter index matching all plugin statuses. */
    public static final int STATUS_FILTER_ALL = 0;

    /** Status filter index matching enabled plugins. */
    public static final int STATUS_FILTER_ENABLED = 1;

    /** Status filter index matching disabled plugins. */
    public static final int STATUS_FILTER_DISABLED = 2;

    /** Status filter index matching plugins in a failed state. */
    public static final int STATUS_FILTER_FAILED = 3;

    /** Status filter index matching plugins with pending operations or state changes. */
    public static final int STATUS_FILTER_PENDING = 4;

    private static final String STARTUP_TIME_PLACEHOLDER = "-";
    private static final String PENDING_UPDATE_PREFIX = "UPDATE (";
    private static final String PLUGINS_CATEGORY_PREFIX = "plugin.category.";
    private static final String PLUGINS_STARTUP_TIME_MS_KEY = "plugins.startup-time.ms";
    private static final String PLUGINS_STATE_RESTRICTED_PAUSED_KEY = "plugins.state.restricted-paused";
    private static final String PLUGINS_STATUS_RESTART_TO_ISOLATE_KEY = "plugins.status.restart-to-isolate";
    private static final Set<String> FAILED_STATES = Set.of(
            "LOAD_FAILED",
            "ENABLE_FAILED",
            "DISABLE_FAILED",
            "DEPENDENCY_FAILED",
            "PERMISSION_DENIED",
            "INVALID_DESCRIPTOR",
            "CLASSLOADER_FAILED",
            "SHUTDOWN_FAILED",
            "WORKER_CRASHED",
            "DEPENDENCY_CRASHED");
    private static final String FAILURE_STATUS_PREFIX = "⚠ ";
    private static final String DETAILS_ACTION_KEY = "turboism.plugins.details";
    private static final int DOUBLE_CLICK_COUNT = 2;

    private PluginTableSupport() {}

    /**
     * Returns whether the given mouse event is a left-button double-click that opens plugin details.
     *
     * @param event mouse event to inspect
     * @return {@code true} for a left-button double-click
     */
    public static boolean isDetailsDoubleClick(final MouseEvent event) {
        return event != null && event.getClickCount() == DOUBLE_CLICK_COUNT && SwingUtilities.isLeftMouseButton(event);
    }

    /**
     * Configures selection mode, column widths/renderers, tooltip, double-click, and Enter-key details triggers.
     *
     * @param table table to configure
     * @param detailsHintTooltip tooltip shown on the table
     * @param onSelectionChanged callback invoked when table selection changes
     * @param onOpenDetails callback invoked on double-click or Enter
     */
    public static void configurePluginTableInteractions(
            final JTable table,
            final String detailsHintTooltip,
            final Runnable onSelectionChanged,
            final Runnable onOpenDetails) {
        table.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        table.getTableHeader().setReorderingAllowed(false);
        configurePluginTableColumns(table);
        table.getSelectionModel().addListSelectionListener(ignored -> onSelectionChanged.run());
        table.setToolTipText(detailsHintTooltip);
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(final MouseEvent event) {
                if (isDetailsDoubleClick(event)) {
                    final int row = table.rowAtPoint(event.getPoint());
                    final int column = table.columnAtPoint(event.getPoint());
                    final int modelColumn = column >= 0 ? table.convertColumnIndexToModel(column) : -1;
                    if (row >= 0 && modelColumn != PluginTableModelBase.COLUMN_ENABLED) {
                        table.setRowSelectionInterval(row, row);
                        onOpenDetails.run();
                    }
                }
            }
        });
        table.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), DETAILS_ACTION_KEY);
        table.getActionMap().put(DETAILS_ACTION_KEY, new AbstractAction() {
            @Override
            public void actionPerformed(final ActionEvent event) {
                onOpenDetails.run();
            }
        });
    }

    /**
     * Returns the currently selected plugins in model order for the given table and model.
     *
     * @param table installed-plugins table
     * @param model backing table model
     * @return immutable list of selected plugins
     */
    public static List<CorePluginManagement.PluginInfo> selectedPlugins(
            final JTable table, final PluginTableModelBase model) {
        if (table == null || model == null) {
            return List.of();
        }
        final int[] viewRows = table.getSelectedRows();
        if (viewRows.length == 0) {
            return List.of();
        }
        final List<CorePluginManagement.PluginInfo> selected = new ArrayList<>(viewRows.length);
        for (final int viewRow : viewRows) {
            if (viewRow >= 0 && viewRow < table.getRowCount()) {
                selected.add(model.plugin(table.convertRowIndexToModel(viewRow)));
            }
        }
        return List.copyOf(selected);
    }

    /**
     * Configures column widths and cell renderers on the installed-plugins table.
     *
     * @param table table to configure
     */
    public static void configurePluginTableColumns(final JTable table) {
        final TableColumnModel columns = table.getColumnModel();
        if (columns.getColumnCount() != PluginTableModelBase.COLUMN_COUNT) {
            return;
        }
        setColumnWidth(columns, PluginTableModelBase.COLUMN_ENABLED, 60, 50);
        columns.getColumn(PluginTableModelBase.COLUMN_ENABLED).setMaxWidth(75);
        columns.getColumn(PluginTableModelBase.COLUMN_ENABLED).setCellRenderer(enabledCheckboxRenderer());
        setColumnWidth(columns, PluginTableModelBase.COLUMN_NAME, 200, 140);
        setColumnWidth(columns, PluginTableModelBase.COLUMN_VERSION, 80, 65);
        setColumnWidth(columns, PluginTableModelBase.COLUMN_STATUS, 185, 120);
        columns.getColumn(PluginTableModelBase.COLUMN_STATUS).setCellRenderer(statusCellRenderer());
        setColumnWidth(columns, PluginTableModelBase.COLUMN_CATEGORY, 105, 80);
        setColumnWidth(columns, PluginTableModelBase.COLUMN_RUNTIME, 75, 65);
        setColumnWidth(columns, PluginTableModelBase.COLUMN_AUTHOR, 150, 95);
        setColumnWidth(columns, PluginTableModelBase.COLUMN_STARTUP_TIME, 90, 75);
        final DefaultTableCellRenderer rightAligned = new DefaultTableCellRenderer();
        rightAligned.setHorizontalAlignment(SwingConstants.RIGHT);
        columns.getColumn(PluginTableModelBase.COLUMN_STARTUP_TIME).setCellRenderer(rightAligned);
    }

    private static TableCellRenderer enabledCheckboxRenderer() {
        return new TableCellRenderer() {
            private final JCheckBox checkBox = new JCheckBox();

            @Override
            public Component getTableCellRendererComponent(
                    final JTable table,
                    final Object value,
                    final boolean isSelected,
                    final boolean hasFocus,
                    final int row,
                    final int column) {
                checkBox.setHorizontalAlignment(SwingConstants.CENTER);
                checkBox.setSelected(Boolean.TRUE.equals(value));
                checkBox.setOpaque(true);
                checkBox.setBackground(isSelected ? table.getSelectionBackground() : table.getBackground());
                checkBox.setForeground(isSelected ? table.getSelectionForeground() : table.getForeground());
                final int modelRow = table.convertRowIndexToModel(row);
                final boolean editable = table.getModel().isCellEditable(modelRow, PluginTableModelBase.COLUMN_ENABLED);
                checkBox.setEnabled(editable);
                return checkBox;
            }
        };
    }

    private static TableCellRenderer statusCellRenderer() {
        return new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(
                    final JTable table,
                    final Object value,
                    final boolean isSelected,
                    final boolean hasFocus,
                    final int row,
                    final int column) {
                super.getTableCellRendererComponent(table, value, isSelected, hasFocus, row, column);
                final String baseText = value == null ? "" : value.toString();
                final CorePluginManagement.PluginInfo plugin = pluginAtViewRow(table, row);
                if (plugin != null && isFailedPlugin(plugin)) {
                    setText(baseText.isEmpty() ? baseText : FAILURE_STATUS_PREFIX + baseText);
                    setForeground(
                            isSelected
                                    ? table.getSelectionForeground()
                                    : TurboismThemeTokens.errorForeground(TurboismThemeTokens.isDark(table)));
                    setToolTipText(formatFailureTooltip(baseText, plugin.failureDiagnostic()));
                } else {
                    setText(baseText);
                    setForeground(isSelected ? table.getSelectionForeground() : table.getForeground());
                    setToolTipText(null);
                }
                return this;
            }
        };
    }

    private static CorePluginManagement.PluginInfo pluginAtViewRow(final JTable table, final int viewRow) {
        if (table == null || viewRow < 0 || !(table.getModel() instanceof PluginTableModelBase model)) {
            return null;
        }
        final int modelRow = table.convertRowIndexToModel(viewRow);
        if (modelRow < 0 || modelRow >= model.getRowCount()) {
            return null;
        }
        return model.plugin(modelRow);
    }

    private static boolean isFailedPlugin(final CorePluginManagement.PluginInfo plugin) {
        return plugin != null
                && (isFailedState(plugin.effectiveState())
                        || plugin.failureDiagnostic().isPresent());
    }

    /**
     * Formats an HTML-escaped tooltip for a failed plugin row.
     *
     * @param statusLabel localized status text shown in the cell
     * @param diagnostic optional structured failure diagnostic
     * @return HTML tooltip string, or {@code null} when no text is available
     */
    public static String formatFailureTooltip(
            final String statusLabel, final java.util.Optional<CorePluginManagement.FailureDiagnostic> diagnostic) {
        final String safeStatus = statusLabel == null ? "" : statusLabel.strip();
        final String summary = diagnostic == null
                ? ""
                : diagnostic
                        .map(CorePluginManagement.FailureDiagnostic::summary)
                        .orElse("");
        if (safeStatus.isEmpty() && summary.isEmpty()) {
            return null;
        }
        if (summary.isEmpty()) {
            return "<html><b>" + TurboismCardPageView.escapeHtml(safeStatus) + "</b></html>";
        }
        if (safeStatus.isEmpty()) {
            return "<html>" + TurboismCardPageView.escapeHtml(summary) + "</html>";
        }
        return "<html><b>"
                + TurboismCardPageView.escapeHtml(safeStatus)
                + "</b><br>"
                + TurboismCardPageView.escapeHtml(summary)
                + "</html>";
    }

    /**
     * Installs numeric startup-time sorting on the given plugin table sorter.
     *
     * @param sorter row sorter to configure
     */
    public static void configurePluginTableSorter(final TableRowSorter<? extends PluginTableModelBase> sorter) {
        sorter.setComparator(PluginTableModelBase.COLUMN_STARTUP_TIME, startupTimeComparator(sorter));
    }

    private static Comparator<Object> startupTimeComparator(
            final TableRowSorter<? extends PluginTableModelBase> sorter) {
        return (left, right) -> {
            final OptionalLong leftMillis = parseStartupTimeMillis(left);
            final OptionalLong rightMillis = parseStartupTimeMillis(right);
            if (leftMillis.isEmpty() && rightMillis.isEmpty()) {
                return 0;
            }
            final boolean descending =
                    sortOrderForColumn(sorter, PluginTableModelBase.COLUMN_STARTUP_TIME) == SortOrder.DESCENDING;
            if (leftMillis.isEmpty()) {
                return descending ? -1 : 1;
            }
            if (rightMillis.isEmpty()) {
                return descending ? 1 : -1;
            }
            return Long.compare(leftMillis.getAsLong(), rightMillis.getAsLong());
        };
    }

    private static SortOrder sortOrderForColumn(final TableRowSorter<?> sorter, final int column) {
        for (final RowSorter.SortKey key : sorter.getSortKeys()) {
            if (key.getColumn() == column) {
                return key.getSortOrder();
            }
        }
        return SortOrder.UNSORTED;
    }

    /**
     * Parses a formatted startup-time cell value into milliseconds.
     *
     * @param value table cell value to parse
     * @return parsed duration in milliseconds, or empty if absent or unparseable
     */
    public static OptionalLong parseStartupTimeMillis(final Object value) {
        if (value == null) {
            return OptionalLong.empty();
        }
        final String text = value.toString().trim();
        if (text.isEmpty() || STARTUP_TIME_PLACEHOLDER.equals(text)) {
            return OptionalLong.empty();
        }
        int end = 0;
        while (end < text.length() && Character.isDigit(text.charAt(end))) {
            end++;
        }
        if (end == 0) {
            return OptionalLong.empty();
        }
        try {
            return OptionalLong.of(Long.parseLong(text.substring(0, end)));
        } catch (NumberFormatException ignored) {
            return OptionalLong.empty();
        }
    }

    /**
     * Formats a plugin load duration in milliseconds for table display.
     *
     * @param i18n localization helper
     * @param loadMillis load duration in milliseconds
     * @return localized millisecond label
     */
    public static String formatStartupMillis(final PluginLocalization i18n, final long loadMillis) {
        final long nonNegative = Math.max(0L, loadMillis);
        final String millisText = Long.toString(nonNegative);
        return i18n.contains(PLUGINS_STARTUP_TIME_MS_KEY)
                ? i18n.format(PLUGINS_STARTUP_TIME_MS_KEY, millisText)
                : millisText + " ms";
    }

    private static void setColumnWidth(
            final TableColumnModel columns, final int index, final int preferred, final int min) {
        columns.getColumn(index).setPreferredWidth(preferred);
        columns.getColumn(index).setMinWidth(min);
    }

    /**
     * Creates a Swing row filter combining free-text search, runtime filter, and status filter.
     *
     * @param <M> table model type extending {@link PluginTableModelBase}
     * @param query optional free-text search query
     * @param runtimeIdx selected runtime filter index
     * @param statusIdx selected status filter index
     * @return configured row filter
     */
    public static <M extends PluginTableModelBase> RowFilter<M, Integer> createPluginRowFilter(
            final String query, final int runtimeIdx, final int statusIdx) {
        final String normalized = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        return new RowFilter<>() {
            @Override
            public boolean include(final Entry<? extends M, ? extends Integer> entry) {
                final CorePluginManagement.PluginInfo plugin = entry.getModel().plugin(entry.getIdentifier());
                if (runtimeIdx == RUNTIME_FILTER_JAVA && plugin.isPython()) {
                    return false;
                }
                if (runtimeIdx == RUNTIME_FILTER_PYTHON && !plugin.isPython()) {
                    return false;
                }
                if (!matchesStatusFilter(plugin, statusIdx)) {
                    return false;
                }
                if (normalized.isEmpty()) {
                    return true;
                }
                for (int col = 0; col < entry.getValueCount(); col++) {
                    if (col == PluginTableModelBase.COLUMN_ENABLED) {
                        continue;
                    }
                    final String cell = entry.getStringValue(col);
                    if (cell != null && cell.toLowerCase(Locale.ROOT).contains(normalized)) {
                        return true;
                    }
                }
                if (plugin.id() != null && plugin.id().toLowerCase(Locale.ROOT).contains(normalized)) {
                    return true;
                }
                for (String tag : plugin.tags()) {
                    if (tag != null && tag.toLowerCase(Locale.ROOT).contains(normalized)) {
                        return true;
                    }
                }
                if (plugin.failureDiagnostic().isPresent()) {
                    final CorePluginManagement.FailureDiagnostic diagnostic =
                            plugin.failureDiagnostic().get();
                    if (diagnostic.code().toLowerCase(Locale.ROOT).contains(normalized)
                            || diagnostic.summary().toLowerCase(Locale.ROOT).contains(normalized)
                            || diagnostic
                                    .detail()
                                    .map(detail ->
                                            detail.toLowerCase(Locale.ROOT).contains(normalized))
                                    .orElse(false)) {
                        return true;
                    }
                }
                return false;
            }
        };
    }

    /**
     * Returns whether a raw lifecycle state represents a failure state.
     *
     * @param state raw lifecycle state identifier
     * @return {@code true} if the state is a failure state
     */
    public static boolean isFailedState(final String state) {
        return state != null && FAILED_STATES.contains(state);
    }

    /**
     * Evaluates whether a plugin matches the selected status filter index.
     *
     * @param plugin plugin metadata to test
     * @param statusIdx selected status filter index
     * @return {@code true} if the plugin matches the status filter
     */
    public static boolean matchesStatusFilter(final CorePluginManagement.PluginInfo plugin, final int statusIdx) {
        if (plugin == null) {
            return false;
        }
        return switch (statusIdx) {
            case STATUS_FILTER_ALL -> true;
            case STATUS_FILTER_ENABLED -> "ENABLED".equals(plugin.desiredState()) && !isFailedPlugin(plugin);
            case STATUS_FILTER_DISABLED -> "DISABLED".equals(plugin.desiredState());
            case STATUS_FILTER_FAILED -> isFailedPlugin(plugin);
            case STATUS_FILTER_PENDING -> {
                final boolean hasPendingOp = plugin.pendingOperation().isPresent()
                        && !plugin.pendingOperation().get().isBlank();
                final boolean hasPendingStateChange = !isFailedPlugin(plugin)
                        && plugin.desiredState() != null
                        && !plugin.desiredState().isBlank()
                        && !plugin.desiredState().equals(plugin.effectiveState());
                yield hasPendingOp || hasPendingStateChange;
            }
            default -> true;
        };
    }

    /**
     * Localizes a raw plugin lifecycle state identifier.
     *
     * @param i18n localization helper
     * @param rawState raw lifecycle state identifier
     * @return localized state label, or the raw value if no translation exists
     */
    public static String localizeState(final PluginLocalization i18n, final String rawState) {
        if (rawState == null || rawState.isBlank()) {
            return "";
        }
        final String key =
                switch (rawState) {
                    case "ENABLED" -> "plugins.state.enabled";
                    case "DISABLED" -> "plugins.state.disabled";
                    case "NOT_INSTALLED" -> "plugins.state.not-installed";
                    case "DISCOVERED" -> "plugins.state.discovered";
                    case "RESOLVED" -> "plugins.state.resolved";
                    case "LOADED" -> "plugins.state.loaded";
                    case "LOAD_FAILED" -> "plugins.state.load-failed";
                    case "ENABLE_FAILED" -> "plugins.state.enable-failed";
                    case "DISABLE_FAILED" -> "plugins.state.disable-failed";
                    case "DEPENDENCY_FAILED" -> "plugins.state.dependency-failed";
                    case "PERMISSION_DENIED" -> "plugins.state.permission-denied";
                    case "INVALID_DESCRIPTOR" -> "plugins.state.invalid-descriptor";
                    case "CLASSLOADER_FAILED" -> "plugins.state.classloader-failed";
                    case "SHUTDOWN" -> "plugins.state.shutdown";
                    case "SHUTDOWN_FAILED" -> "plugins.state.shutdown-failed";
                    case "UNLOADED" -> "plugins.state.unloaded";
                    case "WORKER_CRASHED" -> "plugins.state.worker-crashed";
                    case "DEPENDENCY_CRASHED" -> "plugins.state.dependency-crashed";
                    default -> null;
                };
        return key != null && i18n.contains(key) ? i18n.text(key) : rawState;
    }

    /**
     * Localizes a raw pending plugin operation string.
     *
     * @param i18n localization helper
     * @param rawPending raw pending operation string
     * @return localized pending operation label, or the raw value if unrecognized
     */
    public static String localizePendingOperation(final PluginLocalization i18n, final String rawPending) {
        if (rawPending == null || rawPending.isBlank()) {
            return "";
        }
        if ("INSTALL".equals(rawPending)) {
            return i18n.contains("plugins.pending.install") ? i18n.text("plugins.pending.install") : rawPending;
        }
        if ("UNINSTALL".equals(rawPending)) {
            return i18n.contains("plugins.pending.uninstall") ? i18n.text("plugins.pending.uninstall") : rawPending;
        }
        if (rawPending.startsWith(PENDING_UPDATE_PREFIX) && rawPending.endsWith(")")) {
            final String version = rawPending
                    .substring(PENDING_UPDATE_PREFIX.length(), rawPending.length() - 1)
                    .trim();
            if (!version.isEmpty() && i18n.contains("plugins.pending.update")) {
                return i18n.format("plugins.pending.update", version);
            }
        }
        return rawPending;
    }

    /**
     * Formats the composite status column string for a plugin, including restricted-mode and pending details.
     *
     * @param i18n localization helper
     * @param plugin plugin metadata
     * @param restrictedModeActive {@code true} if restricted mode is currently active
     * @return formatted status label
     */
    public static String formatStatus(
            final PluginLocalization i18n,
            final CorePluginManagement.PluginInfo plugin,
            final boolean restrictedModeActive) {
        final List<String> extras = new ArrayList<>();
        final String effective;
        if (restrictedModeActive && !plugin.core() && !isFailedState(plugin.effectiveState())) {
            if ("ENABLED".equals(plugin.effectiveState()) || "LOADED".equals(plugin.effectiveState())) {
                effective = localizeState(i18n, plugin.effectiveState());
                if (i18n.contains(PLUGINS_STATUS_RESTART_TO_ISOLATE_KEY)) {
                    extras.add(i18n.text(PLUGINS_STATUS_RESTART_TO_ISOLATE_KEY));
                }
            } else if (!"NOT_INSTALLED".equals(plugin.effectiveState())) {
                effective = i18n.contains(PLUGINS_STATE_RESTRICTED_PAUSED_KEY)
                        ? i18n.text(PLUGINS_STATE_RESTRICTED_PAUSED_KEY)
                        : localizeState(i18n, plugin.effectiveState());
                if (plugin.desiredState() != null && !plugin.desiredState().isBlank()) {
                    final String desired = localizeState(i18n, plugin.desiredState());
                    extras.add(
                            i18n.contains("plugins.status.after-restart")
                                    ? i18n.format("plugins.status.after-restart", desired)
                                    : desired);
                }
            } else {
                effective = localizeState(i18n, plugin.effectiveState());
            }
        } else {
            effective = localizeState(i18n, plugin.effectiveState());
            if (plugin.desiredState() != null
                    && !plugin.desiredState().isBlank()
                    && !plugin.desiredState().equals(plugin.effectiveState())) {
                final String desired = localizeState(i18n, plugin.desiredState());
                extras.add(
                        i18n.contains("plugins.status.after-restart")
                                ? i18n.format("plugins.status.after-restart", desired)
                                : desired);
            }
        }
        if (plugin.pendingOperation().isPresent()
                && !plugin.pendingOperation().get().isBlank()) {
            extras.add(localizePendingOperation(i18n, plugin.pendingOperation().get()));
        }
        if (extras.isEmpty()) {
            return effective;
        }
        return effective + " · " + String.join(" · ", extras);
    }

    /** Base table model for the installed-plugins table. */
    public static class PluginTableModelBase extends AbstractTableModel {

        /** Column index for the enabled checkbox. */
        public static final int COLUMN_ENABLED = 0;

        /** Column index for the plugin name. */
        public static final int COLUMN_NAME = 1;

        /** Column index for the installed version. */
        public static final int COLUMN_VERSION = 2;

        /** Column index for the composite status text. */
        public static final int COLUMN_STATUS = 3;

        /** Column index for the plugin category. */
        public static final int COLUMN_CATEGORY = 4;

        /** Column index for the plugin runtime (Java/Python). */
        public static final int COLUMN_RUNTIME = 5;

        /** Column index for the plugin author list. */
        public static final int COLUMN_AUTHOR = 6;

        /** Column index for the plugin startup time. */
        public static final int COLUMN_STARTUP_TIME = 7;

        /** Total number of columns in the installed-plugins table. */
        public static final int COLUMN_COUNT = 8;

        /** Localization helper for column headers and cell labels. */
        private final PluginLocalization i18n;

        /** Supplier returning {@code true} while operations are in progress. */
        private final BooleanSupplier busySupplier;

        /** Callback invoked when the user toggles a plugin's enabled checkbox. */
        private final BiConsumer<CorePluginManagement.PluginInfo, Boolean> enabledToggleHandler;

        /** Current table rows backing the installed-plugins view. */
        private List<CorePluginManagement.PluginInfo> rows = List.of();

        /** Whether restricted mode is currently active. */
        private boolean restrictedModeActive;

        /** Localized column header labels. */
        private final String[] columns;

        /**
         * Creates a table model for the installed-plugins table.
         *
         * @param i18n localization helper for column headers and cell labels
         * @param busySupplier returns {@code true} while operations are in progress and checkboxes are disabled
         * @param enabledToggleHandler callback invoked when the user toggles a plugin's enabled checkbox
         */
        public PluginTableModelBase(
                final PluginLocalization i18n,
                final BooleanSupplier busySupplier,
                final BiConsumer<CorePluginManagement.PluginInfo, Boolean> enabledToggleHandler) {
            this.i18n = Objects.requireNonNull(i18n, "i18n");
            this.busySupplier = Objects.requireNonNull(busySupplier, "busySupplier");
            this.enabledToggleHandler = Objects.requireNonNull(enabledToggleHandler, "enabledToggleHandler");
            this.columns = new String[] {
                i18n.text("plugins.column.enabled"),
                i18n.text("plugins.column.name"),
                i18n.text("plugins.column.version"),
                i18n.text("plugins.column.status"),
                i18n.text("plugins.column.category"),
                i18n.text("plugins.column.runtime"),
                i18n.text("plugins.column.author"),
                i18n.text("plugins.column.startup-time")
            };
        }

        /**
         * Replaces the table rows with the given plugin snapshot.
         *
         * @param values updated plugin list
         */
        public void setPlugins(final List<CorePluginManagement.PluginInfo> values) {
            rows = List.copyOf(values);
            fireTableDataChanged();
        }

        /**
         * Updates whether restricted-mode status badges are shown in the status column.
         *
         * @param active {@code true} if restricted mode is active
         */
        public void setRestrictedModeActive(final boolean active) {
            if (this.restrictedModeActive != active) {
                this.restrictedModeActive = active;
                fireTableDataChanged();
            }
        }

        /**
         * Returns the number of installed non-core plugins.
         *
         * @return count of non-core plugins
         */
        public long installedPluginCount() {
            return rows.stream().filter(plugin -> !plugin.core()).count();
        }

        /**
         * Returns whether any non-core plugin is currently or desired to be enabled.
         *
         * @return {@code true} if at least one third-party plugin is enabled
         */
        public boolean hasEnabledThirdPartyPlugin() {
            return rows.stream()
                    .anyMatch(plugin -> !plugin.core()
                            && ("ENABLED".equals(plugin.desiredState()) || "ENABLED".equals(plugin.effectiveState())));
        }

        /**
         * Returns the plugin metadata at the specified model row index.
         *
         * @param row zero-based model row index
         * @return plugin metadata at {@code row}
         */
        public CorePluginManagement.PluginInfo plugin(final int row) {
            return rows.get(row);
        }

        @Override
        public int getRowCount() {
            return rows.size();
        }

        @Override
        public int getColumnCount() {
            return columns.length;
        }

        @Override
        public String getColumnName(final int column) {
            return columns[column];
        }

        @Override
        public Class<?> getColumnClass(final int columnIndex) {
            return columnIndex == COLUMN_ENABLED ? Boolean.class : String.class;
        }

        @Override
        public boolean isCellEditable(final int rowIndex, final int columnIndex) {
            return columnIndex == COLUMN_ENABLED
                    && !busySupplier.getAsBoolean()
                    && rowIndex >= 0
                    && rowIndex < rows.size()
                    && !rows.get(rowIndex).core();
        }

        @Override
        public Object getValueAt(final int row, final int column) {
            final CorePluginManagement.PluginInfo plugin = rows.get(row);
            return switch (column) {
                case COLUMN_ENABLED -> plugin.core() || "ENABLED".equals(plugin.desiredState());
                case COLUMN_NAME -> plugin.name() + (plugin.core() ? " (" + i18n.text("plugins.core") + ")" : "");
                case COLUMN_VERSION -> plugin.version();
                case COLUMN_STATUS -> formatStatus(i18n, plugin, restrictedModeActive);
                case COLUMN_CATEGORY -> i18n.text(PLUGINS_CATEGORY_PREFIX + plugin.category());
                case COLUMN_RUNTIME ->
                    plugin.isPython() ? i18n.text("plugins.runtime.python") : i18n.text("plugins.runtime.java");
                case COLUMN_AUTHOR ->
                    plugin.authors().stream()
                            .map(CorePluginManagement.Author::name)
                            .collect(Collectors.joining(", "));
                case COLUMN_STARTUP_TIME ->
                    plugin.startupMetrics()
                            .map(metrics -> formatStartupMillis(i18n, metrics.loadMillis()))
                            .orElse(STARTUP_TIME_PLACEHOLDER);
                default -> "";
            };
        }

        @Override
        public void setValueAt(final Object aValue, final int rowIndex, final int columnIndex) {
            if (columnIndex != COLUMN_ENABLED
                    || !(aValue instanceof Boolean enabled)
                    || !isCellEditable(rowIndex, columnIndex)) {
                return;
            }
            final CorePluginManagement.PluginInfo plugin = rows.get(rowIndex);
            if (enabled == "ENABLED".equals(plugin.desiredState())) {
                return;
            }
            enabledToggleHandler.accept(plugin, enabled);
        }
    }
}
