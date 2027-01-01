package dev.turboism.plugin.acp.ui;

import static dev.turboism.plugin.acp.ui.AcpChatWindow.*;
import static dev.turboism.plugin.acp.ui.AcpChatWindowConstants.*;

import dev.turboism.plugin.acp.protocol.NativeCodexProvider;
import dev.turboism.plugin.acp.session.AcpChatController;
import dev.turboism.plugin.acp.support.AcpConfigOption;
import dev.turboism.plugin.acp.support.AcpPlanTracker;
import dev.turboism.plugin.acp.support.AcpPluginSettings;
import dev.turboism.plugin.acp.support.AcpTargetSdk;
import dev.turboism.plugin.acp.support.CustomModelOptionMerger;
import dev.turboism.plugin.acp.support.NativeCustomModelDiscovery;
import dev.turboism.plugin.acp.ui.composer.AcpComposerPanel;
import dev.turboism.plugin.acp.ui.composer.AcpThemeControls;
import dev.turboism.plugin.acp.ui.theme.AcpAgentIcons;
import dev.turboism.plugin.acp.ui.theme.AcpChatTheme;
import dev.turboism.plugin.acp.ui.theme.AcpIcons;
import dev.turboism.plugin.acp.ui.theme.AcpMotion;
import dev.turboism.plugin.acp.ui.theme.AcpTurnMeter;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.Executor;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.SwingUtilities;

final class AcpComposerOptionsPresenter {

    private static final String DEEPSEEK_AGENT_ID = "deepseek";
    private static final String USER_HOME_PROPERTY = "user.home";
    final AcpChatWindow window;
    AcpPluginSettings settings;
    volatile List<NativeCustomModelDiscovery.DiscoveredModel> discoveredDeepSeekModels = List.of();
    private final AtomicBoolean refreshScheduled = new AtomicBoolean(false);
    private final AtomicBoolean refreshPending = new AtomicBoolean(false);
    private final AtomicBoolean disposed = new AtomicBoolean(false);
    private final AtomicLong discoveryGeneration = new AtomicLong(0L);
    private volatile Executor deepSeekDiscoveryExecutor;
    private volatile ExecutorService ownedDeepSeekDiscoveryExecutor;
    private volatile Supplier<List<NativeCustomModelDiscovery.DiscoveredModel>> deepSeekModelSupplier;

    AcpComposerOptionsPresenter(final AcpChatWindow window) {
        this(window, null, AcpComposerOptionsPresenter::discoverDeepSeekModelsFromDisk);
    }

    AcpComposerOptionsPresenter(
            final AcpChatWindow window,
            final Executor deepSeekDiscoveryExecutor,
            final Supplier<List<NativeCustomModelDiscovery.DiscoveredModel>> deepSeekModelSupplier) {
        this.window = Objects.requireNonNull(window, "window");
        if (deepSeekDiscoveryExecutor == null) {
            final ExecutorService owned = createDeepSeekDiscoveryExecutor();
            this.ownedDeepSeekDiscoveryExecutor = owned;
            this.deepSeekDiscoveryExecutor = owned;
        } else {
            this.ownedDeepSeekDiscoveryExecutor = null;
            this.deepSeekDiscoveryExecutor = deepSeekDiscoveryExecutor;
        }
        this.deepSeekModelSupplier = Objects.requireNonNull(deepSeekModelSupplier, "deepSeekModelSupplier");
    }

    void configureDeepSeekDiscoveryForTest(
            final Executor executor, final Supplier<List<NativeCustomModelDiscovery.DiscoveredModel>> supplier) {
        Objects.requireNonNull(executor, "executor");
        Objects.requireNonNull(supplier, "supplier");
        discoveryGeneration.incrementAndGet();
        final ExecutorService previousOwned = ownedDeepSeekDiscoveryExecutor;
        ownedDeepSeekDiscoveryExecutor = null;
        if (previousOwned != null) {
            previousOwned.shutdownNow();
        }
        this.deepSeekDiscoveryExecutor = executor;
        this.deepSeekModelSupplier = supplier;
        this.discoveredDeepSeekModels = List.of();
        this.refreshPending.set(false);
        this.refreshScheduled.set(false);
    }

    void dispose() {
        if (!disposed.compareAndSet(false, true)) return;
        refreshPending.set(false);
        discoveryGeneration.incrementAndGet();
        final ExecutorService owned = ownedDeepSeekDiscoveryExecutor;
        if (owned != null) {
            owned.shutdownNow();
        }
        final Executor executor = deepSeekDiscoveryExecutor;
        if (executor != owned && executor instanceof ExecutorService service) {
            service.shutdownNow();
        }
    }

    private static ExecutorService createDeepSeekDiscoveryExecutor() {
        return Executors.newSingleThreadExecutor(runnable -> {
            final Thread thread = new Thread(runnable, "turboism-acp-deepseek-models");
            thread.setDaemon(true);
            return thread;
        });
    }

    void setSettings(final AcpPluginSettings settings) {
        this.settings = settings;
    }

    void bindExtendedControls(final java.util.function.Consumer<AcpChatController.PermissionMode> action) {
        window.onSelectPermissionMode = Objects.requireNonNull(action, "selectPermissionModeAction");
        window.extendedControlsBound = true;
        updatePermissionModeSelector();
        rebuildComposerOptions(window.currentConfigOptions);
    }

    void bindTargetSdkControl(
            final java.util.function.Consumer<AcpTargetSdk> selectAction, final Runnable refreshAction) {
        window.onSelectTargetSdk = Objects.requireNonNull(selectAction, "selectTargetSdkAction");
        window.onRefreshTargetSdk = Objects.requireNonNull(refreshAction, "refreshTargetSdkAction");
        window.targetSdkControlBound = true;
        updateTargetSdkSelector();
        rebuildComposerOptions(window.currentConfigOptions);
    }

    void rebuildComposerOptions(final List<AcpConfigOption> options) {
        window.composerOptions.removeAll();
        window.approvalOptions.removeAll();
        window.composerOptions.add(window.attach);
        if (window.quickCommands != null) window.composerOptions.add(window.quickCommands);
        window.composerOptions.add(window.composerAgent);
        window.composerOptionButtons.clear();
        final List<AcpConfigOption> ordered = new ArrayList<>(options);
        ordered.sort(java.util.Comparator.comparingInt(AcpComposerOptionsPresenter::composerOptionOrder));
        final List<String> customModels = persistedCustomModels();
        final List<NativeCustomModelDiscovery.DiscoveredModel> discoveredModels = discoveredCustomModels();
        boolean hasAgentPermissionOption = false;
        for (AcpConfigOption option : ordered) {
            if (NativeCodexProvider.PERSISTENT_OPTION.equals(option.id())) {
                window.composerInput.addPersistentToggle(option);
                continue;
            }
            final int role = composerOptionOrder(option);
            if (role == 2) hasAgentPermissionOption = true;
            final List<AcpConfigOption.Choice> availableChoices =
                    role == 0 ? modelChoices(option, customModels, discoveredModels) : option.choices();
            final boolean isAutoPermissionOverride =
                    role == 2 && window.permissionMode == AcpChatController.PermissionMode.AUTO;
            final String confirmedLabel = availableChoices.stream()
                    .filter(choice -> choice.value().equals(option.currentValue()))
                    .map(AcpConfigOption.Choice::name)
                    .findFirst()
                    .orElse(option.currentValue());
            final String value =
                    isAutoPermissionOverride ? window.localization.text("permission.mode.auto") : confirmedLabel;
            final boolean iconOnly = role == 3 || role == 4;
            final JButton button = new AcpComposerPanel.OptionButton(iconOnly ? "" : value);
            button.putClientProperty(AcpComposerPanel.CARET_PROPERTY, !iconOnly);
            AcpChatLayoutBuilder.configureCompactButton(button);
            button.setIcon(composerOptionIcon(role));
            button.setName("turboism-acp.composer-option." + option.id());
            final boolean active = (role == 3 || role == 4)
                    && java.util.Set.of("fast", "plan", "true", "on", "enabled")
                            .contains(option.currentValue().toLowerCase(java.util.Locale.ROOT));
            button.putClientProperty(AcpComposerPanel.ACTIVE_MODE_PROPERTY, active);
            button.setForeground(AcpChatTheme.foreground());
            button.setEnabled(window.connected && !window.configUpdating);
            button.setToolTipText(option.name() + ": " + value
                    + (option.description().isBlank() ? "" : " · " + option.description()));
            button.getAccessibleContext().setAccessibleName(option.name() + ": " + value);
            final Dimension size = button.getPreferredSize();
            button.setPreferredSize(new Dimension(
                    iconOnly ? 28 : Math.min(MAX_OPTION_BUTTON_WIDTH, size.width), Math.max(28, size.height)));
            final AcpThemeControls.ThemedPopupMenu menu =
                    new AcpThemeControls.ThemedPopupMenu(window.localization.text("composer.filter-options"));
            final javax.swing.Icon modelChoiceIcon = role == 0 ? AcpAgentIcons.icon(window.agentId()) : null;
            for (AcpConfigOption.Choice choice : availableChoices) {
                final boolean selectedChoice =
                        !isAutoPermissionOverride && choice.value().equals(option.currentValue());
                final String secondary = role == 0 ? modelChannelSubtitle(choice, window.agentId()) : "";
                menu.addChoice(choice.name(), secondary, selectedChoice, modelChoiceIcon, () -> {
                    if (!button.isEnabled() || window.applyingOptions || window.configUpdating) return;
                    if (role == 2 && window.permissionMode != AcpChatController.PermissionMode.ASK) {
                        window.permissionMode = AcpChatController.PermissionMode.ASK;
                        window.onSelectPermissionMode.accept(AcpChatController.PermissionMode.ASK);
                        if (choice.value().equals(option.currentValue())) {
                            rebuildComposerOptions(window.currentConfigOptions);
                            return;
                        }
                    }
                    if (choice.value().equals(option.currentValue())) return;
                    window.sessionPresenter.showConfigUpdating(option.id());
                    window.onConfig.accept(option.id(), choice.value());
                });
            }
            if (role == 0) {
                menu.addFooterAction(
                        CUSTOM_MODEL_ACTION,
                        window.localization.text(CUSTOM_MODEL_MENU_LABEL),
                        () -> promptAndApplyCustomModel(option, button));
            }
            if (role == 2 && window.extendedControlsBound) {
                menu.addChoice(window.localization.text("permission.mode.auto"), isAutoPermissionOverride, null, () -> {
                    if (!button.isEnabled() || window.applyingOptions || window.configUpdating) return;
                    window.permissionMode = AcpChatController.PermissionMode.AUTO;
                    window.onSelectPermissionMode.accept(AcpChatController.PermissionMode.AUTO);
                    rebuildComposerOptions(window.currentConfigOptions);
                });
            }
            final JPopupMenu finalizedMenu = menu.finish();
            AcpThemeControls.attachPopup(button, finalizedMenu);
            button.addActionListener(ignored -> AcpThemeControls.showPopup(button, finalizedMenu));
            window.composerOptionButtons.put(option.id(), button);
            if (role == PERMISSION_ROLE) window.approvalOptions.add(button);
            else window.composerOptions.add(button);
        }
        if (window.extendedControlsBound && !hasAgentPermissionOption) {
            updatePermissionModeSelector();
            window.approvalOptions.add(window.composerPermissionMode);
        }
        window.approvalOptions.revalidate();
        window.approvalOptions.repaint();
        if (window.composerCard != null) {
            window.composerCard.revalidate();
            window.composerCard.repaint();
        }
        if (window.targetSdkControlBound) {
            updateTargetSdkSelector();
            window.composerOptions.add(window.composerTargetSdk);
        }
        window.composerInput.refreshCommands();
        window.composerOptions.revalidate();
        window.composerOptions.repaint();
    }

    void updatePermissionModeSelector() {
        final boolean auto = window.permissionMode == AcpChatController.PermissionMode.AUTO;
        final String label = window.localization.text(auto ? "permission.mode.auto" : "permission.mode.ask");
        window.composerPermissionMode.setText(label);
        window.composerPermissionMode.setForeground(AcpChatTheme.foreground());
        window.composerPermissionMode.setEnabled(true);
        window.composerPermissionMode.putClientProperty(AcpComposerPanel.ACTIVE_MODE_PROPERTY, false);
        final String tooltip = window.localization.text("composer.permissions") + ": " + label;
        window.composerPermissionMode.setToolTipText(tooltip);
        window.composerPermissionMode.getAccessibleContext().setAccessibleName(tooltip);

        final AcpThemeControls.ThemedPopupMenu menu = new AcpThemeControls.ThemedPopupMenu();
        menu.addChoice(window.localization.text("permission.mode.ask"), !auto, null, () -> {
            window.permissionMode = AcpChatController.PermissionMode.ASK;
            window.onSelectPermissionMode.accept(AcpChatController.PermissionMode.ASK);
            updatePermissionModeSelector();
        });
        menu.addChoice(window.localization.text("permission.mode.auto"), auto, null, () -> {
            window.permissionMode = AcpChatController.PermissionMode.AUTO;
            window.onSelectPermissionMode.accept(AcpChatController.PermissionMode.AUTO);
            updatePermissionModeSelector();
        });
        AcpThemeControls.attachPopup(window.composerPermissionMode, menu.finish());
    }

    String targetSdkDisplayLabel(final AcpTargetSdk sdk) {
        return sdk.labelKey().map(window.localization::text).orElse(sdk.label());
    }

    void updateTargetSdkSelector() {
        final String label = targetSdkDisplayLabel(window.targetSdk);
        window.composerTargetSdk.setText(label);
        window.composerTargetSdk.setForeground(AcpChatTheme.foreground());
        window.composerTargetSdk.setEnabled(!window.prompting);
        window.composerTargetSdk.putClientProperty(AcpComposerPanel.ACTIVE_MODE_PROPERTY, false);
        final String tooltip = window.localization.text("composer.target-sdk") + ": " + label;
        window.composerTargetSdk.setToolTipText(tooltip);
        window.composerTargetSdk.getAccessibleContext().setAccessibleName(tooltip);

        final AcpThemeControls.ThemedPopupMenu menu = new AcpThemeControls.ThemedPopupMenu();
        for (AcpTargetSdk choice : window.targetSdkChoices) {
            final String choiceLabel = targetSdkDisplayLabel(choice);
            menu.addChoice(choiceLabel, choice == window.targetSdk, null, () -> {
                window.targetSdk = choice;
                updateTargetSdkSelector();
                window.onSelectTargetSdk.accept(choice);
            });
        }
        AcpThemeControls.attachPopup(window.composerTargetSdk, menu.finish());
    }

    static List<AcpConfigOption.Choice> modelChoices(final AcpConfigOption option, final List<String> customModels) {
        return CustomModelOptionMerger.modelChoices(option, customModels, List.of());
    }

    static List<AcpConfigOption.Choice> modelChoices(
            final AcpConfigOption option,
            final List<String> customModels,
            final List<NativeCustomModelDiscovery.DiscoveredModel> discoveredModels) {
        return CustomModelOptionMerger.modelChoices(option, customModels, discoveredModels);
    }

    private List<String> persistedCustomModels() {
        return settings == null ? List.of() : settings.customModels(window.agentId());
    }

    private List<NativeCustomModelDiscovery.DiscoveredModel> discoveredCustomModels() {
        if (!DEEPSEEK_AGENT_ID.equals(window.agentId())) return List.of();
        return discoveredDeepSeekModels;
    }

    void refreshDeepSeekModelsAsync() {
        if (disposed.get() || !window.acceptingEvents.get()) return;
        if (!DEEPSEEK_AGENT_ID.equals(window.agentId())) return;
        refreshPending.set(true);
        scheduleDeepSeekRefreshIfNeeded();
    }

    private void scheduleDeepSeekRefreshIfNeeded() {
        if (disposed.get() || !window.acceptingEvents.get()) {
            refreshPending.set(false);
            return;
        }
        if (!refreshScheduled.compareAndSet(false, true)) return;
        try {
            deepSeekDiscoveryExecutor.execute(this::runDeepSeekDiscoveryTask);
        } catch (RuntimeException failure) {
            refreshScheduled.set(false);
            refreshPending.set(false);
        }
    }

    private void runDeepSeekDiscoveryTask() {
        try {
            if (disposed.get() || !window.acceptingEvents.get()) {
                refreshPending.set(false);
                return;
            }
            refreshPending.set(false);
            final long generation = discoveryGeneration.incrementAndGet();
            final List<NativeCustomModelDiscovery.DiscoveredModel> discovered;
            try {
                final List<NativeCustomModelDiscovery.DiscoveredModel> raw = deepSeekModelSupplier.get();
                discovered = raw == null ? List.of() : List.copyOf(raw);
            } catch (RuntimeException failure) {
                return;
            }
            if (disposed.get() || !window.acceptingEvents.get() || generation != discoveryGeneration.get()) {
                return;
            }
            SwingUtilities.invokeLater(() -> {
                if (disposed.get() || !window.acceptingEvents.get()) return;
                if (generation != discoveryGeneration.get()) return;
                if (!DEEPSEEK_AGENT_ID.equals(window.agentId())) return;
                if (discovered.equals(discoveredDeepSeekModels)) return;
                discoveredDeepSeekModels = discovered;
                rebuildComposerOptions(window.currentConfigOptions);
            });
        } finally {
            refreshScheduled.set(false);
            if (refreshPending.get() && !disposed.get() && window.acceptingEvents.get()) {
                scheduleDeepSeekRefreshIfNeeded();
            }
        }
    }

    private static List<NativeCustomModelDiscovery.DiscoveredModel> discoverDeepSeekModelsFromDisk() {
        return NativeCustomModelDiscovery.discoverDeepSeekModels(processEnvironment(), processHome())
                .models();
    }

    private static Map<String, String> processEnvironment() {
        try {
            return System.getenv();
        } catch (SecurityException denied) {
            return Map.of();
        }
    }

    private static Path processHome() {
        final String home = System.getProperty(USER_HOME_PROPERTY, "");
        if (home.isBlank()) return null;
        try {
            return Path.of(home);
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private void promptAndApplyCustomModel(final AcpConfigOption option, final JButton button) {
        if (!button.isEnabled() || window.applyingOptions || window.configUpdating) return;
        final String modelId = window.dialogs.promptCustomModelId();
        if (modelId == null) return;
        final String configValue = CustomModelOptionMerger.configValue(option, modelId);
        if (configValue == null) {
            window.transcriptRenderer.appendError(window.localization.text(CUSTOM_MODEL_INVALID));
            return;
        }
        if (configValue.equals(option.currentValue()) || modelId.equals(option.currentValue())) {
            window.sessionPresenter.showConfigOptions(window.currentConfigOptions);
            return;
        }
        window.sessionPresenter.showConfigUpdating(option.id());
        window.onConfig.accept(option.id(), configValue);
    }

    static String modelChannelSubtitle(final AcpConfigOption.Choice choice, final String selectedAgentId) {
        final String desc = choice.description();
        final String raw = !desc.isEmpty() ? desc : choice.value();
        if (raw.isEmpty() || "unavailable".equalsIgnoreCase(raw)) return "";
        if (raw.contains("/")) return raw;
        final String prefix = defaultChannelPrefix(raw, selectedAgentId);
        if (!prefix.isEmpty()) return prefix + "/" + raw;
        return raw.equalsIgnoreCase(choice.name()) ? "" : raw;
    }

    static String defaultChannelPrefix(final String modelValue, final String selectedAgentId) {
        final String lower = modelValue.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("claude-")) return "anthropic";
        if (lower.startsWith("gpt-") || lower.startsWith("o1-") || lower.startsWith("o3") || lower.startsWith("o4")) {
            return "openai";
        }
        if (lower.startsWith("gemini-")) return "google";
        if (lower.startsWith("codestral") || lower.startsWith("mistral") || lower.startsWith("devstral")) {
            return "mistral";
        }
        if (lower.startsWith("deepseek-")) return "deepseek";
        if (lower.startsWith("qwen")) return "qwen";
        if (lower.startsWith("glm-")) return "zai";
        if (lower.startsWith("kimi-")) return "moonshot";
        return switch (Objects.requireNonNullElse(selectedAgentId, "")) {
            case "claude" -> "anthropic";
            case "codex" -> "openai";
            case "gemini" -> "google";
            case "deepseek" -> "deepseek";
            default -> "";
        };
    }

    void refreshTodoPill() {
        final List<AcpPlanTracker.Item> items = window.planTracker.items();
        if (items.isEmpty()) {
            window.todoPill.setVisible(false);
            updateComposerTrackVisibility();
            return;
        }
        final long completed = items.stream()
                .filter(item -> item.status() == AcpPlanTracker.Status.COMPLETED)
                .count();
        final String activeText = items.stream()
                .filter(item -> item.status() == AcpPlanTracker.Status.IN_PROGRESS)
                .map(AcpPlanTracker.Item::displayText)
                .findFirst()
                .orElse("");
        final String label = activeText.isEmpty()
                ? window.localization.format("todo.pill-progress", completed, items.size())
                : window.localization.format("todo.pill-active", completed, items.size(), truncatePill(activeText));
        window.todoPill.setText(label);
        window.todoPill.setForeground(AcpChatTheme.foreground());
        window.todoPill.putClientProperty(
                AcpComposerPanel.ACTIVE_MODE_PROPERTY, completed < items.size() && !activeText.isEmpty());
        window.todoPill.setToolTipText(window.localization.format("todo.tooltip", completed, items.size()));
        window.todoPill.getAccessibleContext().setAccessibleName(window.todoPill.getToolTipText());
        window.todoPill.setVisible(true);
        updateComposerTrackVisibility();
    }

    void refreshTpsPill() {
        final AcpTurnMeter.Snapshot snap = window.turnMeter.snapshot();
        final String text = snap.pillText();
        if (!snap.visible() || text.isEmpty()) {
            window.tpsPill.setVisible(false);
            updateComposerTrackVisibility();
            return;
        }
        window.tpsPill.setText(text);
        window.tpsPill.setForeground(snap.running() ? AcpChatTheme.foreground() : AcpChatTheme.muted());
        window.tpsPill.putClientProperty(AcpComposerPanel.ACTIVE_MODE_PROPERTY, false);
        final String tooltip = window.localization.format(
                "tps.tooltip",
                AcpTurnMeter.formatApproximate(AcpTurnMeter.formatRate(snap.averageTokPerSec()), snap.approximate()),
                AcpTurnMeter.formatApproximate(AcpTurnMeter.formatTokens(snap.outputTokens()), snap.approximate()),
                AcpTurnMeter.formatDurationMillis(snap.ttftMillis()));
        window.tpsPill.setToolTipText(tooltip);
        window.tpsPill.getAccessibleContext().setAccessibleName(tooltip);
        window.tpsPill.setVisible(true);
        updateComposerTrackVisibility();
    }

    void updateComposerTrackVisibility() {
        final boolean visible = window.todoPill.isVisible() || window.tpsPill.isVisible();
        window.composerTrack.setExpanded(visible, AcpMotion.STRIP_EXPAND_MS, null);
        window.composerTrack.revalidate();
        window.composerTrack.repaint();
    }

    JPopupMenu buildTodoPopover() {
        final JPopupMenu popup = new AcpThemeControls.AnimatedPopupMenu();
        popup.setUI(new javax.swing.plaf.basic.BasicPopupMenuUI());
        popup.setOpaque(true);
        popup.setBackground(AcpChatTheme.surface());
        popup.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AcpChatTheme.border()),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        final JPanel root = new JPanel(new BorderLayout(0, 8));
        root.setOpaque(false);
        final List<AcpPlanTracker.Item> items = window.planTracker.items();
        final long done = items.stream()
                .filter(i -> i.status() == AcpPlanTracker.Status.COMPLETED)
                .count();
        final JLabel header = new JLabel(window.localization.format("todo.popover-title", done, items.size()));
        header.setFont(header.getFont().deriveFont(Font.BOLD));
        header.setForeground(AcpChatTheme.foreground());
        root.add(header, BorderLayout.NORTH);

        final JPanel listPanel = new JPanel();
        listPanel.setLayout(new javax.swing.BoxLayout(listPanel, javax.swing.BoxLayout.Y_AXIS));
        listPanel.setOpaque(false);
        for (AcpPlanTracker.Item item : items) {
            final JPanel row = new JPanel(new BorderLayout(8, 0));
            row.setOpaque(false);
            row.setBorder(BorderFactory.createEmptyBorder(3, 0, 3, 4));
            final String mark =
                    switch (item.status()) {
                        case COMPLETED -> "✓";
                        case IN_PROGRESS -> "●";
                        case PENDING -> "○";
                    };
            final JLabel bullet = new JLabel(mark);
            bullet.putClientProperty(AcpThemeControls.PRESERVE_FOREGROUND_PROPERTY, Boolean.TRUE);
            bullet.setForeground(
                    switch (item.status()) {
                        case COMPLETED -> AcpChatTheme.success();
                        case IN_PROGRESS -> AcpChatTheme.accent();
                        case PENDING -> AcpChatTheme.muted();
                    });
            final JLabel content = new JLabel(item.displayText());
            content.putClientProperty("html.disable", true);
            content.putClientProperty(AcpThemeControls.PRESERVE_FOREGROUND_PROPERTY, Boolean.TRUE);
            content.setForeground(
                    item.status() == AcpPlanTracker.Status.COMPLETED
                            ? AcpChatTheme.muted()
                            : AcpChatTheme.foreground());
            row.add(bullet, BorderLayout.WEST);
            row.add(content, BorderLayout.CENTER);
            row.setAlignmentX(Component.LEFT_ALIGNMENT);
            listPanel.add(row);
        }
        final JScrollPane scroll = new JScrollPane(
                listPanel, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        AcpThemeControls.configureScrollPane(scroll, true);
        final Dimension listPref = listPanel.getPreferredSize();
        scroll.setPreferredSize(new Dimension(
                Math.max(POPOVER_WIDTH, Math.min(380, listPref.width + 16)),
                Math.min(POPOVER_MAX_SCROLL_HEIGHT, listPref.height + 4)));
        root.add(scroll, BorderLayout.CENTER);
        popup.add(root);
        return popup;
    }

    JPopupMenu buildTpsPopover() {
        final AcpTurnMeter.Snapshot snap = window.turnMeter.snapshot();
        final JPopupMenu popup = new AcpThemeControls.AnimatedPopupMenu();
        popup.setUI(new javax.swing.plaf.basic.BasicPopupMenuUI());
        popup.setOpaque(true);
        popup.setBackground(AcpChatTheme.surface());
        popup.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(AcpChatTheme.border()),
                BorderFactory.createEmptyBorder(10, 12, 10, 12)));
        final JPanel panel = new JPanel(new GridBagLayout());
        panel.setOpaque(false);
        final GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.gridy = 0;
        gc.gridwidth = 2;
        gc.weightx = 1;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(0, 0, 6, 0);
        final JLabel title = new JLabel(window.localization.text("tps.popover-title"));
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        title.setForeground(AcpChatTheme.foreground());
        panel.add(title, gc);

        if (snap.running()) {
            addMetricRow(
                    panel,
                    ++gc.gridy,
                    window.localization.text("tps.live"),
                    AcpTurnMeter.formatApproximate(AcpTurnMeter.formatRate(snap.liveTokPerSec()), snap.approximate())
                            + " tok/s");
        }
        addMetricRow(
                panel,
                ++gc.gridy,
                window.localization.text("tps.decode"),
                AcpTurnMeter.formatApproximate(AcpTurnMeter.formatRate(snap.averageTokPerSec()), snap.approximate())
                        + " tok/s");
        addMetricRow(
                panel,
                ++gc.gridy,
                window.localization.text("tps.tokens"),
                AcpTurnMeter.formatApproximate(AcpTurnMeter.formatTokens(snap.outputTokens()), snap.approximate()));
        addMetricRow(
                panel,
                ++gc.gridy,
                window.localization.text("tps.ttft"),
                AcpTurnMeter.formatDurationMillis(snap.ttftMillis()));
        addMetricRow(
                panel,
                ++gc.gridy,
                window.localization.text("tps.duration"),
                AcpTurnMeter.formatDurationMillis(snap.activeMillis()));
        popup.add(panel);
        return popup;
    }

    static void addMetricRow(final JPanel panel, final int row, final String labelText, final String valueText) {
        final GridBagConstraints left = new GridBagConstraints();
        left.gridx = 0;
        left.gridy = row;
        left.anchor = GridBagConstraints.WEST;
        left.insets = new Insets(2, 0, 2, 20);
        final JLabel label = new JLabel(labelText);
        label.putClientProperty(AcpThemeControls.PRESERVE_FOREGROUND_PROPERTY, Boolean.TRUE);
        label.setForeground(AcpChatTheme.muted());
        panel.add(label, left);

        final GridBagConstraints right = new GridBagConstraints();
        right.gridx = 1;
        right.gridy = row;
        right.weightx = 1;
        right.anchor = GridBagConstraints.EAST;
        right.insets = new Insets(2, 0, 2, 0);
        final JLabel value = new JLabel(valueText);
        value.setFont(new Font(Font.MONOSPACED, Font.PLAIN, value.getFont().getSize()));
        value.setForeground(AcpChatTheme.foreground());
        panel.add(value, right);
    }

    static String truncatePill(final String text) {
        if (text == null || text.length() <= MAX_PILL_TEXT_CHARS) return Objects.requireNonNullElse(text, "");
        final int cut = Character.isLowSurrogate(text.charAt(MAX_PILL_TEXT_CHARS))
                ? MAX_PILL_TEXT_CHARS - 1
                : MAX_PILL_TEXT_CHARS;
        return text.substring(0, cut) + "…";
    }

    static javax.swing.Icon composerOptionIcon(final int role) {
        return switch (role) {
            case 3 -> AcpIcons.icon(AcpIcons.Kind.FAST);
            case 4 -> AcpIcons.icon(AcpIcons.Kind.PLAN);
            default -> null;
        };
    }

    static int composerOptionOrder(final AcpConfigOption option) {
        final String key = (option.category() + " " + option.id()).toLowerCase(java.util.Locale.ROOT);
        if (key.contains("model")) return 0;
        if (key.contains("effort") || key.contains("thought") || key.contains("thinking") || key.contains("reasoning"))
            return 1;
        if (key.contains("permission")
                || key.contains("approval")
                || AGENT_MODE.equals(option.id())
                        && option.choices().stream().anyMatch(choice -> ACCEPT_EDITS.equals(choice.value())))
            return PERMISSION_ROLE;
        if (key.contains("fast") || key.contains("speed")) return 3;
        if (key.contains("plan")
                || option.choices().stream().anyMatch(choice -> choice.value().equalsIgnoreCase("plan"))) return 4;
        return 5;
    }

    static String selectedConfigValue(final JComboBox<AcpConfigOption.Choice> combo) {
        final Object selected = combo.getEditor().getItem();
        if (selected instanceof AcpConfigOption.Choice choice) {
            return "unavailable".equals(choice.value()) ? null : choice.value();
        }
        if (selected instanceof String text && !text.isBlank()) {
            return text;
        }
        return null;
    }
}
