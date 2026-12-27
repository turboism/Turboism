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
import java.util.OptionalInt;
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
    static final String SYNC_SCROLL_KEY = "syncScrollPosition";
    static final String SYNC_SELECTION_KEY = "syncSelection";
    static final String SYNC_FILTER_KEY = "syncFilter";
    static final String SYNC_EXPAND_KEY = "syncExpandState";
    static final String HIDDEN_VALUE = "hidden";
    static final int DEFAULT_GROUP = 1;
    static final int MAX_GROUPS = 3;
    static final boolean DEFAULT_SYNC_SCROLL = false;
    static final boolean DEFAULT_SYNC_SELECTION = false;
    static final boolean DEFAULT_SYNC_FILTER = false;
    static final boolean DEFAULT_SYNC_EXPAND = false;

    private static final String SETTINGS_TAB_ID = "palette-flyout";
    private static final String SECTION_SYNC_CONTROL_ID = "palette-flyout.section.sync";
    private static final String SYNC_SCROLL_CONTROL_ID = "palette-flyout.sync-scroll-position";
    private static final String SYNC_SELECTION_CONTROL_ID = "palette-flyout.sync-selection";
    private static final String SYNC_FILTER_CONTROL_ID = "palette-flyout.sync-filter";
    private static final String SYNC_EXPAND_CONTROL_ID = "palette-flyout.sync-expand-state";
    private static final String SECTION_GROUPS_CONTROL_ID = "palette-flyout.section.groups";
    private static final String NOTE_CONTROL_ID = "palette-flyout.note";
    private static final String DELETE_GROUP_CONTROL_ID = "palette-flyout.delete-group";
    private static final int SECTION_SYNC_INDEX = 10;
    private static final int SYNC_SCROLL_INDEX = 20;
    private static final int SYNC_SELECTION_INDEX = 30;
    private static final int SYNC_FILTER_INDEX = 40;
    private static final int SYNC_EXPAND_INDEX = 50;
    private static final int SECTION_GROUPS_INDEX = 100;
    private static final int NOTE_INDEX = 110;
    private static final int DELETE_GROUP_INDEX = 120;
    private static final int PANEL_CHOICE_START_INDEX = 200;
    private static final String DELETE_GROUP_NONE_VALUE = "none";
    private static final String CHOICE_ID_PREFIX = "palette-flyout.group.";
    private static final String KEY_SETTINGS_TITLE = "palette.flyout.settings.title";
    private static final String KEY_SETTINGS_SECTION_SYNC = "palette.flyout.settings.section.sync";
    private static final String KEY_SETTINGS_SECTION_GROUPS = "palette.flyout.settings.section.groups";
    private static final String KEY_SETTINGS_NOTE = "palette.flyout.settings.note";
    private static final String KEY_SETTINGS_SYNC_SCROLL = "palette.flyout.settings.syncScroll";
    private static final String KEY_SETTINGS_SYNC_SELECTION = "palette.flyout.settings.syncSelection";
    private static final String KEY_SETTINGS_SYNC_FILTER = "palette.flyout.settings.syncFilter";
    private static final String KEY_SETTINGS_SYNC_EXPAND = "palette.flyout.settings.syncExpand";
    private static final String SAVE_VIEW_OPTION_ERROR = "Could not save sidebar view preference: ";
    private static final String KEY_SETTINGS_HIDDEN = "palette.flyout.settings.hidden";
    private static final String KEY_SETTINGS_GROUP_FORMAT = "palette.flyout.settings.group.format";
    private static final String KEY_SETTINGS_DELETE_GROUP = "palette.flyout.settings.deleteGroup";
    private static final String KEY_SETTINGS_DELETE_NONE = "palette.flyout.settings.deleteGroup.none";
    private static final String KEY_SETTINGS_DELETE_OPTION = "palette.flyout.settings.deleteGroup.option";
    private static final int MAX_CONTROL_ID_LENGTH = 128;

    private final PluginContext context;
    private final PluginLogger logger;
    private final Runnable onLayoutChanged;
    private final Runnable onViewOptionsChanged;
    private final AtomicBoolean layoutRefreshPending = new AtomicBoolean();
    private final List<Registration> scopeRegistrations = new ArrayList<>();
    private final List<Registration> controlRegistrations = new ArrayList<>();
    private UiHostCapabilityService lastUiHost;
    private PluginLocalization lastLocalization;
    private List<PaletteTabInfo> trackedTabs = List.of();
    private List<Integer> contributedGroups = List.of();
    private boolean configReady;

    PaletteFlyoutSettings(final PluginContext context, final Runnable onLayoutChanged) {
        this(context, onLayoutChanged, () -> {});
    }

    PaletteFlyoutSettings(
            final PluginContext context, final Runnable onLayoutChanged, final Runnable onViewOptionsChanged) {
        this.context = Objects.requireNonNull(context, "context");
        this.logger = context.logger();
        this.onLayoutChanged = Objects.requireNonNull(onLayoutChanged, "onLayoutChanged");
        this.onViewOptionsChanged = Objects.requireNonNull(onViewOptionsChanged, "onViewOptionsChanged");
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

    /** Returns whether dock and flyout views keep one shared scroll position. */
    boolean isScrollSyncEnabled() {
        return readBooleanPreference(SYNC_SCROLL_KEY, DEFAULT_SYNC_SCROLL);
    }

    /** Returns whether dock and flyout views share live selection state. */
    boolean isSelectionSyncEnabled() {
        return readBooleanPreference(SYNC_SELECTION_KEY, DEFAULT_SYNC_SELECTION);
    }

    /** Returns whether dock and flyout views share one filter box. */
    boolean isFilterSyncEnabled() {
        return readBooleanPreference(SYNC_FILTER_KEY, DEFAULT_SYNC_FILTER);
    }

    /** Returns whether dock and flyout views share tree and folder expansion state. */
    boolean isExpandSyncEnabled() {
        return readBooleanPreference(SYNC_EXPAND_KEY, DEFAULT_SYNC_EXPAND);
    }

    private boolean readBooleanPreference(final String key, final boolean defaultValue) {
        final PluginConfigRegistry config = context.config();
        if (!configReady || config == null) {
            return defaultValue;
        }
        try {
            final String raw =
                    config.readString(CONFIG_FILE, key).map(String::strip).orElse(null);
            if (raw == null || raw.isEmpty()) {
                return defaultValue;
            }
            return Boolean.parseBoolean(raw);
        } catch (RuntimeException failure) {
            return defaultValue;
        }
    }

    private void saveBooleanPreference(final String key, final boolean defaultValue, final boolean enabled) {
        final boolean previous = readBooleanPreference(key, defaultValue);
        final PluginConfigRegistry config = context.config();
        if (configReady && config != null) {
            try {
                config.writeString(CONFIG_FILE, key, Boolean.toString(enabled));
            } catch (PluginConfigException failure) {
                throw new IllegalStateException(SAVE_VIEW_OPTION_ERROR + key, failure);
            }
        }
        if (previous != enabled) {
            onViewOptionsChanged.run();
        }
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
                SECTION_SYNC_CONTROL_ID,
                tab,
                OptionalInt.of(SECTION_SYNC_INDEX),
                new SettingsControl.Note(SECTION_SYNC_CONTROL_ID, lastLocalization.text(KEY_SETTINGS_SECTION_SYNC)))));
        registerControl(lastUiHost.contributeSettings(new SettingsContribution(
                SYNC_SCROLL_CONTROL_ID,
                tab,
                OptionalInt.of(SYNC_SCROLL_INDEX),
                new SettingsControl.Toggle(
                        SYNC_SCROLL_CONTROL_ID,
                        lastLocalization.text(KEY_SETTINGS_SYNC_SCROLL),
                        SettingsBinding.of(
                                this::isScrollSyncEnabled,
                                value -> saveBooleanPreference(SYNC_SCROLL_KEY, DEFAULT_SYNC_SCROLL, value))))));
        registerControl(lastUiHost.contributeSettings(new SettingsContribution(
                SYNC_SELECTION_CONTROL_ID,
                tab,
                OptionalInt.of(SYNC_SELECTION_INDEX),
                new SettingsControl.Toggle(
                        SYNC_SELECTION_CONTROL_ID,
                        lastLocalization.text(KEY_SETTINGS_SYNC_SELECTION),
                        SettingsBinding.of(
                                this::isSelectionSyncEnabled,
                                value -> saveBooleanPreference(SYNC_SELECTION_KEY, DEFAULT_SYNC_SELECTION, value))))));
        registerControl(lastUiHost.contributeSettings(new SettingsContribution(
                SYNC_FILTER_CONTROL_ID,
                tab,
                OptionalInt.of(SYNC_FILTER_INDEX),
                new SettingsControl.Toggle(
                        SYNC_FILTER_CONTROL_ID,
                        lastLocalization.text(KEY_SETTINGS_SYNC_FILTER),
                        SettingsBinding.of(
                                this::isFilterSyncEnabled,
                                value -> saveBooleanPreference(SYNC_FILTER_KEY, DEFAULT_SYNC_FILTER, value))))));
        registerControl(lastUiHost.contributeSettings(new SettingsContribution(
                SYNC_EXPAND_CONTROL_ID,
                tab,
                OptionalInt.of(SYNC_EXPAND_INDEX),
                new SettingsControl.Toggle(
                        SYNC_EXPAND_CONTROL_ID,
                        lastLocalization.text(KEY_SETTINGS_SYNC_EXPAND),
                        SettingsBinding.of(
                                this::isExpandSyncEnabled,
                                value -> saveBooleanPreference(SYNC_EXPAND_KEY, DEFAULT_SYNC_EXPAND, value))))));

        registerControl(lastUiHost.contributeSettings(new SettingsContribution(
                SECTION_GROUPS_CONTROL_ID,
                tab,
                OptionalInt.of(SECTION_GROUPS_INDEX),
                new SettingsControl.Note(
                        SECTION_GROUPS_CONTROL_ID, lastLocalization.text(KEY_SETTINGS_SECTION_GROUPS)))));
        registerControl(lastUiHost.contributeSettings(new SettingsContribution(
                NOTE_CONTROL_ID,
                tab,
                OptionalInt.of(NOTE_INDEX),
                new SettingsControl.Note(NOTE_CONTROL_ID, lastLocalization.text(KEY_SETTINGS_NOTE)))));

        if (activeGroups.size() >= 2) {
            registerControl(lastUiHost.contributeSettings(new SettingsContribution(
                    DELETE_GROUP_CONTROL_ID,
                    tab,
                    OptionalInt.of(DELETE_GROUP_INDEX),
                    new SettingsControl.Choice(
                            DELETE_GROUP_CONTROL_ID,
                            lastLocalization.text(KEY_SETTINGS_DELETE_GROUP),
                            deleteGroupOptions(activeGroups, lastLocalization),
                            SettingsBinding.of(() -> DELETE_GROUP_NONE_VALUE, this::deleteGroup)))));
        }

        final List<SettingsControl.Option> options = groupOptions(activeGroups, lastLocalization);
        int panelIndex = PANEL_CHOICE_START_INDEX;
        for (final PaletteTabInfo info : trackedTabs) {
            final String controlId = controlIdFor(info.paletteId());
            registerControl(lastUiHost.contributeSettings(new SettingsContribution(
                    controlId,
                    tab,
                    OptionalInt.of(panelIndex++),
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
