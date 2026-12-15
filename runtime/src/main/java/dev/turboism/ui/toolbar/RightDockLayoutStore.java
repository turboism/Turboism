package dev.turboism.ui.toolbar;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Properties;

/**
 * Persists expanded right-dock width and multi-group splitter height ratios under
 * {@code <turboism.home>/state/runtime/}.
 *
 * <p>Reads before layout and writes atomically when the user releases a resize handle or divider.</p>
 */
final class RightDockLayoutStore {

    private static final String TURBOISM_HOME_PROPERTY = "turboism.home";
    private static final String STATE_RELATIVE_DIR = "state/runtime";
    private static final String LAYOUT_FILE_NAME = "right-dock-layout.properties";
    private static final String PALETTE_FLYOUT_PLUGIN_ID = "dev.turboism.plugin.paletteflyout";
    private static final String PALETTE_FLYOUT_TAB_PREFIX = "turboism:" + PALETTE_FLYOUT_PLUGIN_ID + ":";
    private static final String PALETTE_FLYOUT_CONFIG_FILE = "palette-flyout.properties";
    private static final String PALETTE_FLYOUT_GROUP_KEY_PREFIX = "group.";
    private static final String PALETTE_FLYOUT_GROUP_ID_PREFIX = "palette.flyout.group.";
    private static final String TEMP_SUFFIX = ".tmp";
    private static final String FILE_HEADER = "Turboism right-dock layout state";
    private static final String EXPANDED_WIDTH_KEY = "dock.expandedWidth";
    private static final String SPLIT_RATIO_PREFIX = "dock.split.";
    private static final String TAB_GROUP_PREFIX = "dock.tabGroup.";
    private static final double MIN_SPLIT_RATIO = 0.05;
    private static final double MAX_SPLIT_RATIO = 0.95;

    private final Path file;
    private final Path paletteFlyoutConfigFile;

    private RightDockLayoutStore(final Path file, final Path paletteFlyoutConfigFile) {
        this.file = file;
        this.paletteFlyoutConfigFile = paletteFlyoutConfigFile;
    }

    /** Creates the runtime store under {@code turboism.home}, or a no-op store when unset. */
    static RightDockLayoutStore defaultStore() {
        final String home = System.getProperty(TURBOISM_HOME_PROPERTY);
        if (home == null || home.isBlank()) {
            return new RightDockLayoutStore(null, null);
        }
        final Path root = Path.of(home).toAbsolutePath().normalize();
        return new RightDockLayoutStore(
                root.resolve(STATE_RELATIVE_DIR).resolve(LAYOUT_FILE_NAME),
                root.resolve("config").resolve(PALETTE_FLYOUT_PLUGIN_ID).resolve(PALETTE_FLYOUT_CONFIG_FILE));
    }

    /** Creates a store backed by the given properties file. */
    static RightDockLayoutStore forFile(final Path file) {
        return new RightDockLayoutStore(
                Objects.requireNonNull(file, "file").toAbsolutePath().normalize(), null);
    }

    /** Reads the persisted expanded width in pixels, if present and valid. */
    synchronized OptionalInt readExpandedWidth(final int minWidth, final int maxWidth) {
        if (file == null || !Files.isRegularFile(file)) {
            return OptionalInt.empty();
        }
        final String raw = loadProperties().getProperty(EXPANDED_WIDTH_KEY);
        if (raw == null || raw.isBlank()) {
            return OptionalInt.empty();
        }
        try {
            final int parsed = Integer.parseInt(raw.trim());
            return OptionalInt.of(Math.max(minWidth, Math.min(maxWidth, parsed)));
        } catch (NumberFormatException ignored) {
            return OptionalInt.empty();
        }
    }

    /** Persists the expanded width in pixels immediately after a resize drag completes. */
    synchronized void writeExpandedWidth(final int width) {
        if (file == null || width <= 0) {
            return;
        }
        final Properties properties = loadProperties();
        properties.setProperty(EXPANDED_WIDTH_KEY, Integer.toString(width));
        saveProperties(properties);
    }

    /** Reads the persisted vertical split ratio for the given group, clamped to safe bounds. */
    synchronized OptionalDouble readSplitRatio(final String groupId) {
        if (file == null || groupId == null || groupId.isBlank() || !Files.isRegularFile(file)) {
            return OptionalDouble.empty();
        }
        final String raw = loadProperties().getProperty(SPLIT_RATIO_PREFIX + groupId);
        if (raw == null || raw.isBlank()) {
            return OptionalDouble.empty();
        }
        try {
            final double parsed = Double.parseDouble(raw.trim());
            if (!Double.isFinite(parsed)) {
                return OptionalDouble.empty();
            }
            return OptionalDouble.of(Math.max(MIN_SPLIT_RATIO, Math.min(MAX_SPLIT_RATIO, parsed)));
        } catch (NumberFormatException ignored) {
            return OptionalDouble.empty();
        }
    }

    /** Persists the vertical split ratio for the given group immediately after a divider drag completes. */
    synchronized void writeSplitRatio(final String groupId, final double ratio) {
        if (file == null || groupId == null || groupId.isBlank() || !Double.isFinite(ratio)) {
            return;
        }
        final double clamped = Math.max(MIN_SPLIT_RATIO, Math.min(MAX_SPLIT_RATIO, ratio));
        final Properties properties = loadProperties();
        properties.setProperty(SPLIT_RATIO_PREFIX + groupId, String.format(Locale.ROOT, "%.4f", clamped));
        saveProperties(properties);
    }

    /** Reads the persisted group ID for a tab moved via expanded-mode tab drag-and-drop. */
    synchronized Optional<String> readTabGroup(final String tabId) {
        if (tabId == null || tabId.isBlank()) {
            return Optional.empty();
        }
        if (tabId.startsWith(PALETTE_FLYOUT_TAB_PREFIX)) {
            return Optional.empty();
        }
        final String tabKey = stableTabKey(tabId);
        if (file == null || tabKey.isBlank() || !Files.isRegularFile(file)) {
            return Optional.empty();
        }
        final String raw = loadProperties(file).getProperty(TAB_GROUP_PREFIX + tabKey);
        return raw == null || raw.isBlank() ? Optional.empty() : Optional.of(raw.trim());
    }

    /** Persists the target group ID immediately after a drag-and-drop group move. */
    synchronized void writeTabGroup(final String tabId, final String groupId) {
        if (tabId == null || tabId.isBlank() || groupId == null || groupId.isBlank()) {
            return;
        }
        final String tabKey = stableTabKey(tabId);
        if (tabKey.isBlank()) {
            return;
        }
        if (tabId.startsWith(PALETTE_FLYOUT_TAB_PREFIX) && paletteFlyoutConfigFile != null) {
            final Properties pluginConfig = loadProperties(paletteFlyoutConfigFile);
            pluginConfig.setProperty(
                    PALETTE_FLYOUT_GROUP_KEY_PREFIX + tabKey, Integer.toString(groupNumberFor(groupId)));
            saveProperties(paletteFlyoutConfigFile, pluginConfig);
            if (file != null && Files.isRegularFile(file)) {
                final Properties dockProps = loadProperties(file);
                if (dockProps.remove(TAB_GROUP_PREFIX + tabKey) != null) {
                    saveProperties(file, dockProps);
                }
            }
            return;
        }
        if (file == null) {
            return;
        }
        final Properties properties = loadProperties(file);
        properties.setProperty(TAB_GROUP_PREFIX + tabKey, groupId.trim());
        saveProperties(file, properties);
    }

    private static int groupNumberFor(final String groupId) {
        if (groupId != null && groupId.startsWith(PALETTE_FLYOUT_GROUP_ID_PREFIX)) {
            try {
                final int parsed = Integer.parseInt(groupId.substring(PALETTE_FLYOUT_GROUP_ID_PREFIX.length())
                        .trim());
                if (parsed >= 1) {
                    return parsed;
                }
            } catch (NumberFormatException ignored) {
                // Fall back to Group 1.
            }
        }
        return 1;
    }

    private static String stableTabKey(final String tabId) {
        final int dot = tabId.lastIndexOf('.');
        return dot >= 0 && dot + 1 < tabId.length() ? tabId.substring(dot + 1) : tabId;
    }

    private Properties loadProperties() {
        return loadProperties(file);
    }

    private static Properties loadProperties(final Path target) {
        final Properties properties = new Properties();
        if (target == null || !Files.isRegularFile(target)) {
            return properties;
        }
        try (InputStream in = Files.newInputStream(target)) {
            properties.load(in);
        } catch (IOException ignored) {
            // Fall back to empty state when the local layout file is unreadable.
        }
        return properties;
    }

    private void saveProperties(final Properties properties) {
        saveProperties(file, properties);
    }

    private static void saveProperties(final Path target, final Properties properties) {
        if (target == null) {
            return;
        }
        try {
            final Path parent = target.getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            final Path temp = target.resolveSibling(target.getFileName() + TEMP_SUFFIX);
            try (OutputStream out = Files.newOutputStream(temp)) {
                properties.store(out, FILE_HEADER);
            }
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException fallback) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ignored) {
            // Best-effort persistence: never block UI interaction on filesystem errors.
        }
    }
}
