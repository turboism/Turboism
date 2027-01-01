package dev.turboism.shell.updates;

import dev.turboism.sdk.i18n.PluginLocalization;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.util.List;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JEditorPane;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;

/** Assembles the Swing layout containers for {@link FrameworkUpdatesWindow}. */
final class FrameworkUpdatesViewBuilder {

    private static final int VERSION_ROW_GAP = 8;
    private static final double PROGRESS_WEIGHT = 1.0;
    private static final String VERSION_ARROW = "→";

    private FrameworkUpdatesViewBuilder() {}

    static void configureSplitPane(
            final PluginLocalization i18n,
            final JTable pluginTable,
            final JPanel pluginPanel,
            final JPanel listRegion,
            final JLabel emptyList,
            final String tableCard,
            final String placeholderCard,
            final JLabel notesTitle,
            final JLabel notesComponentName,
            final JEditorPane releaseNotes,
            final JSplitPane split) {
        final JScrollPane tableScroll = new JScrollPane(pluginTable);
        tableScroll.setPreferredSize(new Dimension(540, 340));
        // The card layout keeps a placeholder in the middle of the list area; a bottom strip
        // read as a footer note instead of the state of the list itself.
        final JPanel placeholder = new JPanel(new GridBagLayout());
        placeholder.add(emptyList, new GridBagConstraints());
        listRegion.add(tableScroll, tableCard);
        listRegion.add(placeholder, placeholderCard);
        pluginPanel.add(new JLabel(i18n.text("updates.plugins.header")), BorderLayout.NORTH);
        pluginPanel.add(listRegion, BorderLayout.CENTER);
        pluginPanel.setMinimumSize(new Dimension(240, 96));
        final JPanel notesPanel = new JPanel(new BorderLayout(4, 4));
        final JPanel notesHeading = new JPanel(new BorderLayout(8, 0));
        notesHeading.add(notesTitle, BorderLayout.LINE_START);
        notesHeading.add(notesComponentName, BorderLayout.LINE_END);
        notesPanel.add(notesHeading, BorderLayout.NORTH);
        notesPanel.add(new JScrollPane(releaseNotes), BorderLayout.CENTER);
        notesPanel.setMinimumSize(new Dimension(200, 96));
        split.setLeftComponent(pluginPanel);
        split.setRightComponent(notesPanel);
        split.setResizeWeight(0.55);
        split.setDividerLocation(550);
        split.setBorder(null);
    }

    static JPanel buildContentPane(
            final PluginLocalization i18n,
            final JComboBox<?> channelSelector,
            final JProgressBar progress,
            final JPanel versionRow,
            final JLabel version,
            final JComboBox<?> versionSelector,
            final JSplitPane split,
            final JTextArea detail,
            final JButton openPluginManagementButton,
            final JButton check,
            final JButton cancel,
            final JButton install) {
        final JPanel content = new JPanel(new BorderLayout(8, 8));
        content.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
        final JPanel headerRow = new JPanel(new GridBagLayout());
        final var channelLabelConstraints = new GridBagConstraints();
        channelLabelConstraints.anchor = GridBagConstraints.LINE_START;
        channelLabelConstraints.insets = new Insets(0, 0, 0, 8);
        headerRow.add(new JLabel(i18n.text("updates.channel.label")), channelLabelConstraints);
        final var channelSelectorConstraints = new GridBagConstraints();
        channelSelectorConstraints.anchor = GridBagConstraints.LINE_START;
        headerRow.add(channelSelector, channelSelectorConstraints);
        final var progressConstraints = new GridBagConstraints();
        progressConstraints.weightx = PROGRESS_WEIGHT;
        progressConstraints.fill = GridBagConstraints.HORIZONTAL;
        progressConstraints.insets.left = VERSION_ROW_GAP;
        final JPanel progressSlot = new JPanel(new BorderLayout());
        progressSlot.add(progress, BorderLayout.CENTER);
        headerRow.add(progressSlot, progressConstraints);
        final var versionRowConstraints = new GridBagConstraints();
        versionRowConstraints.anchor = GridBagConstraints.LINE_END;
        versionRowConstraints.insets.left = VERSION_ROW_GAP;
        headerRow.add(versionRow, versionRowConstraints);
        final var currentVersionConstraints = new GridBagConstraints();
        currentVersionConstraints.anchor = GridBagConstraints.LINE_START;
        currentVersionConstraints.insets = new Insets(0, 0, 0, VERSION_ROW_GAP);
        versionRow.add(version, currentVersionConstraints);
        final var versionArrowConstraints = new GridBagConstraints();
        versionArrowConstraints.anchor = GridBagConstraints.CENTER;
        versionArrowConstraints.insets = new Insets(0, 0, 0, VERSION_ROW_GAP);
        versionRow.add(new JLabel(VERSION_ARROW, JLabel.CENTER), versionArrowConstraints);
        final var versionSelectorConstraints = new GridBagConstraints();
        versionSelectorConstraints.anchor = GridBagConstraints.LINE_END;
        versionRow.add(versionSelector, versionSelectorConstraints);
        content.add(headerRow, BorderLayout.NORTH);
        final JPanel center = new JPanel(new BorderLayout(8, 8));
        center.add(split, BorderLayout.CENTER);
        final JPanel detailBar = new JPanel(new BorderLayout(8, 0));
        detailBar.add(new JScrollPane(detail), BorderLayout.CENTER);
        final JPanel detailAction = new JPanel(new FlowLayout(FlowLayout.TRAILING, 0, 0));
        detailAction.add(openPluginManagementButton);
        detailBar.add(detailAction, BorderLayout.EAST);
        center.add(detailBar, BorderLayout.SOUTH);
        content.add(center, BorderLayout.CENTER);
        final JPanel buttons = new JPanel(new FlowLayout(FlowLayout.TRAILING));
        for (JButton button : List.of(check, cancel, install)) buttons.add(button);
        content.add(buttons, BorderLayout.SOUTH);
        return content;
    }

    static String syncVersionSelector(
            final PluginLocalization i18n,
            final JComboBox<FrameworkUpdatesWindow.VersionChoice> versionSelector,
            final List<dev.turboism.internal.core.CoreUpdateService.VersionOption> options,
            final String currentSelectedVersion) {
        boolean changed = options.size() != versionSelector.getItemCount();
        if (!changed) {
            for (int i = 0; i < options.size(); i++) {
                if (!options.get(i)
                        .version()
                        .equals(versionSelector.getItemAt(i).version())) {
                    changed = true;
                    break;
                }
            }
        }
        if (changed) {
            versionSelector.removeAllItems();
            for (int i = 0; i < options.size(); i++) {
                final String versionText = options.get(i).version();
                final String label = i == 0 && options.size() > 1
                        ? versionText + " (" + i18n.text("updates.version.latest") + ")"
                        : versionText;
                versionSelector.addItem(new FrameworkUpdatesWindow.VersionChoice(versionText, label));
            }
        }
        final String desired = options.stream()
                .map(dev.turboism.internal.core.CoreUpdateService.VersionOption::version)
                .filter(currentSelectedVersion::equals)
                .findFirst()
                .orElseGet(() -> options.isEmpty() ? "" : options.get(0).version());
        for (int i = 0; i < options.size(); i++) {
            if (options.get(i).version().equals(desired)) {
                versionSelector.setSelectedIndex(i);
                break;
            }
        }
        return desired;
    }

    static void configurePluginTable(
            final JTable pluginTable,
            final PluginSelectionTableModel pluginTableModel,
            final Runnable onSelectionChanged) {
        pluginTable.setSelectionMode(javax.swing.ListSelectionModel.SINGLE_SELECTION);
        pluginTable.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) onSelectionChanged.run();
        });
        pluginTable.getColumnModel().getColumn(0).setMaxWidth(60);
        final var checkboxRenderer = pluginTable.getDefaultRenderer(Boolean.class);
        pluginTable.getColumnModel().getColumn(0).setCellRenderer((table, value, selected, focused, row, column) -> {
            final var checkbox =
                    checkboxRenderer.getTableCellRendererComponent(table, value, selected, focused, row, column);
            checkbox.setEnabled(pluginTableModel.isCellEditable(row, column));
            return checkbox;
        });
        pluginTable.getColumnModel().getColumn(1).setPreferredWidth(180);
        pluginTable.setRowHeight(
                Math.max(pluginTable.getRowHeight(), pluginTable.getFont().getSize() + 12));
    }

    static void renderElapsed(final JProgressBar progress, final JLabel elapsed, final long nanos) {
        final long seconds = java.util.concurrent.TimeUnit.NANOSECONDS.toSeconds(nanos);
        elapsed.setText(String.format(java.util.Locale.ROOT, "%dm%02ds", seconds / 60, seconds % 60));
        elapsed.setFont(progress.getFont());
        final var background = progress.getValue() >= 95 ? progress.getForeground() : progress.getBackground();
        elapsed.setForeground(
                background.getRed() + background.getGreen() + background.getBlue() < 384
                        ? java.awt.Color.WHITE
                        : java.awt.Color.BLACK);
    }

    static void syncChannelSelector(
            final JComboBox<FrameworkUpdatesWindow.ChannelOption> channelSelector, final String channelId) {
        for (int i = 0; i < channelSelector.getItemCount(); i++) {
            if (channelSelector.getItemAt(i).id().equals(channelId)) {
                channelSelector.setSelectedIndex(i);
                return;
            }
        }
    }

    static dev.turboism.pluginmanagement.CoordinatedPluginUpdateService resolveCoordinatedService(
            final dev.turboism.pluginmanagement.CoordinatedPluginUpdateService coordinator,
            final dev.turboism.internal.core.CorePluginManagement plugins,
            final dev.turboism.internal.core.CoreUpdateService discovery) {
        if (coordinator != null) {
            return coordinator;
        }
        if (plugins instanceof dev.turboism.pluginmanagement.RuntimePluginManagementService runtime) {
            return new dev.turboism.pluginmanagement.CoordinatedPluginUpdateService(
                    runtime.homeDirectory(),
                    new dev.turboism.pluginmanagement.PluginCatalogClient(),
                    runtime.pendingOperations(),
                    () -> dev.turboism.pluginmanagement.UpdatePreferencesStore.toFrameworkChannel(
                            discovery.updateChannel()),
                    runtime.cubismVersionSupplier(),
                    dev.turboism.internal.update.FrameworkBuildInfo.current().apiVersion());
        }
        return null;
    }

    static void configureWidgets(
            final JButton openPluginManagementButton,
            final Runnable openPluginManagement,
            final JTextArea detail,
            final JEditorPane releaseNotes,
            final java.util.function.BooleanSupplier closed,
            final java.util.function.BooleanSupplier hasDisplayedNotes,
            final Runnable renderNotes,
            final java.util.function.Consumer<String> openExternal,
            final JProgressBar progress,
            final JLabel elapsed) {
        openPluginManagementButton.setName("updates.plugins.open-management");
        openPluginManagementButton.setVisible(false);
        openPluginManagementButton.addActionListener(e -> {
            if (openPluginManagement != null) {
                openPluginManagement.run();
            }
        });
        detail.setEditable(false);
        detail.setLineWrap(true);
        detail.setWrapStyleWord(true);
        detail.setRows(3);
        releaseNotes.setContentType("text/html");
        releaseNotes.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, true);
        releaseNotes.setEditable(false);
        releaseNotes.setBorder(BorderFactory.createEmptyBorder(4, 6, 4, 6));
        releaseNotes.addPropertyChangeListener("UI", event -> {
            if (hasDisplayedNotes.getAsBoolean()) {
                dev.turboism.shell.shared.CoreDialogs.onEdt(renderNotes);
            }
        });
        releaseNotes.addHyperlinkListener(event -> {
            if (closed.getAsBoolean() || event.getEventType() != javax.swing.event.HyperlinkEvent.EventType.ACTIVATED) {
                return;
            }
            final String target = event.getURL() != null ? event.getURL().toExternalForm() : event.getDescription();
            if (target != null && !target.isBlank()) {
                openExternal.accept(target);
            }
        });
        progress.setStringPainted(true);
        progress.setLayout(new BorderLayout());
        elapsed.setHorizontalAlignment(JLabel.TRAILING);
        elapsed.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 6));
        progress.add(elapsed, BorderLayout.LINE_END);
    }
}
