package dev.turboism.plugin.paletteflyout;

import dev.turboism.sdk.config.PluginConfigException;
import dev.turboism.sdk.config.PluginConfigRegistry;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PaletteTabInfo;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.settings.SettingsBinding;
import dev.turboism.sdk.ui.settings.SettingsContribution;
import dev.turboism.sdk.ui.settings.SettingsControl;
import dev.turboism.sdk.ui.settings.SettingsTab;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.SwingUtilities;

/**
 * Persists per-panel sidebar group assignments and visibility in Plugin Settings.
 *
 * <p>All panels start in Group 1. Users can assign any panel to a group, create new groups,
 * delete groups, or hide panels; groups whose panel count drops to zero are removed automatically.</p>
 */
final class PaletteFlyoutSettings {

    static final String CONFIG_FILE = "palette-flyout.properties";
    static final String GROUP_KEY_PREFIX = "group.";
    static final String LEGACY_VISIBLE_KEY_PREFIX = "visible.";
    static final String HIDDEN_VALUE = "hidden";
    static final int DEFAULT_GROUP = 1;
    static final int MAX_GROUPS = 3;

    private static final String SETTINGS_TAB_ID = "palette-flyout";
    private static final String NOTE_CONTROL_ID = "palette-flyout.note";
    private static final String DELETE_GROUP_CONTROL_ID = "palette-flyout.delete-group";
    private static final String DELETE_GROUP_NONE_VALUE = "none";
    private static final String CHOICE_ID_PREFIX = "palette-flyout.group.";
    private static final String KEY_SETTINGS_TITLE = "palette.flyout.settings.title";
    private static final String KEY_SETTINGS_NOTE = "palette.flyout.settings.note";
    private static final String KEY_SETTINGS_HIDDEN = "palette.flyout.settings.hidden";
    private static final String KEY_SETTINGS_GROUP_FORMAT = "palette.flyout.settings.group.format";
    private static final String KEY_SETTINGS_DELETE_GROUP = "palette.flyout.settings.deleteGroup";
    private static final String KEY_SETTINGS_DELETE_NONE = "palette.flyout.settings.deleteGroup.none";
    private static final String KEY_SETTINGS_DELETE_OPTION = "palette.flyout.settings.deleteGroup.option";
    private static final int MAX_CONTROL_ID_LENGTH = 128;

    private final PluginContext context;
    private final PluginLogger logger;
    private final Runnable onLayoutChanged;
    private final AtomicBoolean layoutRefreshPending = new AtomicBoolean();
    private final List<Registration> scopeRegistrations = new ArrayList<>();
    private final List<Registration> controlRegistrations = new ArrayList<>();
    private UiHostCapabilityService lastUiHost;
    private PluginLocalization lastLocalization;
    private List<PaletteTabInfo> trackedTabs = List.of();
    private List<Integer> contributedGroups = List.of();
    private boolean configReady;

    PaletteFlyoutSettings(final PluginContext context, final Runnable onLayoutChanged) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.onLayoutChanged = Objects.requireNonNull(onLayoutChanged, "onLayoutChanged");
    }

    /** Opens plugin config scopes for reading and writing sidebar panel group preferences. */
    synchronized void enable() {
        final PluginConfigRegistry config = context.config();
        if (config == null) {
            configReady = false;
            return;
        }
        try {
            registerScope(config.readScope(CONFIG_FILE));
            registerScope(config.writeScope(CONFIG_FILE));
            configReady = true;
        } catch (RuntimeException failure) {
            closeScopes();
            configReady = false;
            logger.warn("PaletteFlyoutSettings config scope setup failed safely: " + failure.getMessage());
        }
    }

    /** Closes all contributed settings controls and config scopes. */
    synchronized void disable() {
        clearControls();
        trackedTabs = List.of();
        contributedGroups = List.of();
        lastUiHost = null;
        lastLocalization = null;
        closeScopes();
        configReady = false;
    }

    /** Reconciles Plugin Settings controls against the discovered palette tabs and active groups. */
    synchronized void syncTabControls(
            final UiHostCapabilityService uiHost,
            final List<PaletteTabInfo> discoveredTabs,
            final PluginLocalization localization) {
        if (uiHost == null) {
            return;
        }
        lastUiHost = uiHost;
        lastLocalization = localization;
        final List<PaletteTabInfo> snapshot = List.copyOf(discoveredTabs);
        final List<Integer> activeGroups = activeGroups(snapshot);
        if (snapshot.equals(trackedTabs) && activeGroups.equals(contributedGroups)) {
            return;
        }
        trackedTabs = snapshot;
        rebuildControls(activeGroups);
    }

    /** Returns the positive group number for a visible panel, or {@code 0} when hidden. */
    int groupOf(final String paletteId) {
        final PluginConfigRegistry config = context.config();
        if (!configReady || config == null || paletteId == null || paletteId.isBlank()) {
            return DEFAULT_GROUP;
        }
        try {
            final String raw = config.readString(CONFIG_FILE, groupKeyFor(paletteId))
                    .map(String::strip)
                    .orElse(null);
            if (raw != null) {
                return parseGroupValue(raw);
            }
            final String legacyVisible = config.readString(CONFIG_FILE, legacyVisibleKeyFor(paletteId))
                    .map(String::strip)
                    .orElse(null);
            if ("false".equalsIgnoreCase(legacyVisible)) {
                return 0;
            }
            return DEFAULT_GROUP;
        } catch (RuntimeException failure) {
            return DEFAULT_GROUP;
        }
    }

    /** Returns whether the given palette should appear in the right sidebar strip. */
    boolean isVisible(final String paletteId) {
        return groupOf(paletteId) >= DEFAULT_GROUP;
    }

    /** Partitions visible discovered tabs into ordered non-empty groups keyed by 1-based group index. */
    Map<Integer, List<PaletteTabInfo>> groupVisibleTabs(final List<PaletteTabInfo> discoveredTabs) {
        final Map<Integer, List<PaletteTabInfo>> grouped = new LinkedHashMap<>();
        final TreeSet<Integer> groupNumbers = new TreeSet<>();
        for (final PaletteTabInfo tab : discoveredTabs) {
            final int group = groupOf(tab.paletteId());
            if (group >= DEFAULT_GROUP) {
                groupNumbers.add(group);
            }
        }
        for (final Integer number : groupNumbers) {
            final List<PaletteTabInfo> members = new ArrayList<>();
            for (final PaletteTabInfo tab : discoveredTabs) {
                if (groupOf(tab.paletteId()) == number) {
                    members.add(tab);
                }
            }
            if (!members.isEmpty()) {
                grouped.put(number, List.copyOf(members));
            }
        }
        return grouped;
    }

    static String groupKeyFor(final String paletteId) {
        return GROUP_KEY_PREFIX + PaletteIconCatalog.buttonIdFor(paletteId);
    }

    static String legacyVisibleKeyFor(final String paletteId) {
        return LEGACY_VISIBLE_KEY_PREFIX + PaletteIconCatalog.buttonIdFor(paletteId);
    }

    static String controlIdFor(final String paletteId) {
        final String raw = CHOICE_ID_PREFIX + PaletteIconCatalog.buttonIdFor(paletteId);
        return raw.length() <= MAX_CONTROL_ID_LENGTH ? raw : raw.substring(0, MAX_CONTROL_ID_LENGTH);
    }

    private List<Integer> activeGroups(final List<PaletteTabInfo> discoveredTabs) {
        final TreeSet<Integer> used = new TreeSet<>();
        for (final PaletteTabInfo tab : discoveredTabs) {
            final int group = groupOf(tab.paletteId());
            if (group >= DEFAULT_GROUP) {
                used.add(group);
            }
        }
        if (used.isEmpty()) {
            used.add(DEFAULT_GROUP);
        }
        return new ArrayList<>(used);
    }

    private void rebuildControls(final List<Integer> activeGroups) {
        clearControls();
        contributedGroups = List.copyOf(activeGroups);
        if (lastUiHost == null || lastLocalization == null || trackedTabs.isEmpty()) {
            return;
        }
        final SettingsTab tab = new SettingsTab(SETTINGS_TAB_ID, lastLocalization.text(KEY_SETTINGS_TITLE));
        registerControl(lastUiHost.contributeSettings(new SettingsContribution(
                NOTE_CONTROL_ID,
                tab,
                new SettingsControl.Note(NOTE_CONTROL_ID, lastLocalization.text(KEY_SETTINGS_NOTE)))));

        if (activeGroups.size() >= 2) {
            registerControl(lastUiHost.contributeSettings(new SettingsContribution(
                    DELETE_GROUP_CONTROL_ID,
                    tab,
                    new SettingsControl.Choice(
                            DELETE_GROUP_CONTROL_ID,
                            lastLocalization.text(KEY_SETTINGS_DELETE_GROUP),
                            deleteGroupOptions(activeGroups, lastLocalization),
                            SettingsBinding.of(() -> DELETE_GROUP_NONE_VALUE, this::deleteGroup)))));
        }

        final List<SettingsControl.Option> options = groupOptions(activeGroups, lastLocalization);
        for (final PaletteTabInfo info : trackedTabs) {
            final String controlId = controlIdFor(info.paletteId());
            registerControl(lastUiHost.contributeSettings(new SettingsContribution(
                    controlId,
                    tab,
                    new SettingsControl.Choice(
                            controlId,
                            info.title(),
                            options,
                            SettingsBinding.of(
                                    () -> choiceValueFor(info.paletteId()),
                                    value -> saveAssignment(info.paletteId(), value))))));
        }
    }

    private String choiceValueFor(final String paletteId) {
        final int group = groupOf(paletteId);
        return group >= DEFAULT_GROUP ? Integer.toString(group) : HIDDEN_VALUE;
    }

    private void saveAssignment(final String paletteId, final String rawValue) {
        final boolean changed;
        synchronized (this) {
            final String targetValue;
            if (HIDDEN_VALUE.equalsIgnoreCase(rawValue)) {
                targetValue = HIDDEN_VALUE;
            } else {
                final int parsed = parseGroupValue(rawValue);
                targetValue = parsed >= DEFAULT_GROUP ? Integer.toString(parsed) : HIDDEN_VALUE;
            }
            changed = !targetValue.equals(choiceValueFor(paletteId));
            if (changed) {
                writeRawGroup(paletteId, targetValue);
            }
        }
        if (changed) {
            scheduleLayoutRefresh();
        }
    }

    private void deleteGroup(final String rawGroup) {
        if (rawGroup == null || DELETE_GROUP_NONE_VALUE.equals(rawGroup)) {
            return;
        }
        boolean changed = false;
        synchronized (this) {
            final int groupToDelete = parseGroupValue(rawGroup);
            if (groupToDelete <= DEFAULT_GROUP) {
                return;
            }
            for (final PaletteTabInfo tab : trackedTabs) {
                if (groupOf(tab.paletteId()) == groupToDelete) {
                    writeRawGroup(tab.paletteId(), Integer.toString(DEFAULT_GROUP));
                    changed = true;
                }
            }
        }
        if (changed) {
            scheduleLayoutRefresh();
        }
    }

    /** Coalesces batch settings writes into a single deferred compaction and toolbar rebuild. */
    private void scheduleLayoutRefresh() {
        if (!layoutRefreshPending.compareAndSet(false, true)) {
            return;
        }
        final Runnable apply = () -> {
            layoutRefreshPending.set(false);
            synchronized (this) {
                compactEmptyGroups();
            }
            onLayoutChanged.run();
        };
        if (SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(apply);
        } else {
            apply.run();
        }
    }

    /** Removes any empty groups and compacts remaining group numbers to contiguous 1..N. */
    private void compactEmptyGroups() {
        final TreeSet<Integer> used = new TreeSet<>();
        for (final PaletteTabInfo tab : trackedTabs) {
            final int group = groupOf(tab.paletteId());
            if (group >= DEFAULT_GROUP) {
                used.add(group);
            }
        }
        if (used.isEmpty()) {
            return;
        }
        final Map<Integer, Integer> remap = new LinkedHashMap<>();
        int next = DEFAULT_GROUP;
        boolean changed = false;
        for (final Integer original : used) {
            remap.put(original, next);
            if (original != next) {
                changed = true;
            }
            next++;
        }
        if (!changed) {
            return;
        }
        for (final PaletteTabInfo tab : trackedTabs) {
            final int current = groupOf(tab.paletteId());
            final Integer compacted = remap.get(current);
            if (compacted != null && compacted != current) {
                writeRawGroup(tab.paletteId(), Integer.toString(compacted));
            }
        }
    }

    private void writeRawGroup(final String paletteId, final String value) {
        final PluginConfigRegistry config = context.config();
        if (!configReady || config == null) {
            return;
        }
        try {
            config.writeString(CONFIG_FILE, groupKeyFor(paletteId), value);
        } catch (PluginConfigException failure) {
            throw new IllegalStateException("Could not save sidebar panel group preference", failure);
        }
    }

    private static List<SettingsControl.Option> groupOptions(
            final List<Integer> activeGroups, final PluginLocalization localization) {
        final List<SettingsControl.Option> options = new ArrayList<>(MAX_GROUPS + 1);
        options.add(new SettingsControl.Option(HIDDEN_VALUE, localization.text(KEY_SETTINGS_HIDDEN)));
        for (int group = DEFAULT_GROUP; group <= MAX_GROUPS; group++) {
            options.add(new SettingsControl.Option(
                    Integer.toString(group), localization.format(KEY_SETTINGS_GROUP_FORMAT, group)));
        }
        return options;
    }

    private static List<SettingsControl.Option> deleteGroupOptions(
            final List<Integer> activeGroups, final PluginLocalization localization) {
        final List<SettingsControl.Option> options = new ArrayList<>(activeGroups.size());
        options.add(new SettingsControl.Option(DELETE_GROUP_NONE_VALUE, localization.text(KEY_SETTINGS_DELETE_NONE)));
        for (final Integer group : activeGroups) {
            if (group > DEFAULT_GROUP) {
                options.add(new SettingsControl.Option(
                        Integer.toString(group), localization.format(KEY_SETTINGS_DELETE_OPTION, group)));
            }
        }
        return options;
    }

    private static int parseGroupValue(final String raw) {
        if (raw == null || raw.isBlank() || HIDDEN_VALUE.equalsIgnoreCase(raw)) {
            return 0;
        }
        try {
            final int parsed = Integer.parseInt(raw.trim());
            if (parsed < DEFAULT_GROUP) {
                return DEFAULT_GROUP;
            }
            return Math.min(MAX_GROUPS, parsed);
        } catch (NumberFormatException ignored) {
            return DEFAULT_GROUP;
        }
    }

    private void registerScope(final Registration registration) {
        if (registration != null) {
            scopeRegistrations.add(registration);
        }
    }

    private void registerControl(final Registration registration) {
        if (registration != null) {
            controlRegistrations.add(registration);
        }
    }

    private void clearControls() {
        for (int index = controlRegistrations.size() - 1; index >= 0; index--) {
            try {
                controlRegistrations.get(index).close();
            } catch (RuntimeException ignored) {
                // Best-effort settings cleanup.
            }
        }
        controlRegistrations.clear();
    }

    private void closeScopes() {
        for (int index = scopeRegistrations.size() - 1; index >= 0; index--) {
            try {
                scopeRegistrations.get(index).close();
            } catch (RuntimeException ignored) {
                // Best-effort config scope cleanup.
            }
        }
        scopeRegistrations.clear();
    }
}
