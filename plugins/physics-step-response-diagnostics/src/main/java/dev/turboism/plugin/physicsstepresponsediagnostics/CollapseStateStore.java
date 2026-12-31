package dev.turboism.plugin.physicsstepresponsediagnostics;

import dev.turboism.sdk.plugin.PluginLogger;
import java.util.Objects;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

/**
 * Persists the step-response diagnostics section collapse state across editor restarts.
 */
final class CollapseStateStore {

    private static final String DEFAULT_PREFS_NODE = "turboism/plugin/physics-step-response-diagnostics";
    private static final String KEY_COLLAPSED = "collapsed";

    private final Persistence persistence;
    private boolean collapsed;

    CollapseStateStore(final Persistence persistence) {
        this.persistence = Objects.requireNonNull(persistence, "persistence");
        this.collapsed = this.persistence.load();
    }

    static CollapseStateStore userPreferences(final PluginLogger logger) {
        return new CollapseStateStore(new PreferencesPersistence(DEFAULT_PREFS_NODE, logger));
    }

    static Persistence userPreferencesPersistence(final String nodePath, final PluginLogger logger) {
        return new PreferencesPersistence(Objects.requireNonNull(nodePath, "nodePath"), logger);
    }

    synchronized boolean isCollapsed() {
        return collapsed;
    }

    synchronized boolean toggleCollapsed() {
        collapsed = !collapsed;
        persistence.save(collapsed);
        return collapsed;
    }

    interface Persistence {
        boolean load();

        void save(boolean collapsed);
    }

    private static final class PreferencesPersistence implements Persistence {
        private final String nodePath;
        private final PluginLogger logger;

        private PreferencesPersistence(final String nodePath, final PluginLogger logger) {
            this.nodePath = nodePath;
            this.logger = logger;
        }

        @Override
        public boolean load() {
            try {
                final Preferences prefs = Preferences.userRoot().node(nodePath);
                return prefs.getBoolean(KEY_COLLAPSED, false);
            } catch (RuntimeException failure) {
                if (logger != null) {
                    logger.error("Could not load step-response diagnostics collapse state", failure);
                }
                return false;
            }
        }

        @Override
        public void save(final boolean collapsed) {
            try {
                final Preferences prefs = Preferences.userRoot().node(nodePath);
                prefs.putBoolean(KEY_COLLAPSED, collapsed);
                prefs.flush();
            } catch (BackingStoreException | RuntimeException failure) {
                if (logger != null) {
                    logger.error("Could not persist step-response diagnostics collapse state", failure);
                }
            }
        }
    }
}
