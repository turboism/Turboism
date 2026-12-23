package dev.turboism.plugin.physicsruntimeparametermonitor;

import dev.turboism.sdk.plugin.PluginLogger;
import java.util.Objects;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;

/**
 * Persists input/output section collapse states for the Physics Runtime Parameter Monitor plugin.
 *
 * <p>Reads persisted values once when the plugin initializes at editor startup and writes
 * immediately whenever the user toggles a section.</p>
 */
final class CollapseStateStore {

    private static final String DEFAULT_PREFS_NODE = "turboism/plugin/physics-runtime-parameter-monitor";
    private static final String KEY_INPUTS_COLLAPSED = "inputsCollapsed";
    private static final String KEY_OUTPUTS_COLLAPSED = "outputsCollapsed";

    private final Persistence persistence;
    private Snapshot current;

    CollapseStateStore(final Persistence persistence) {
        this.persistence = Objects.requireNonNull(persistence, "persistence");
        final Snapshot loaded = this.persistence.load();
        this.current = loaded == null ? Snapshot.EXPANDED : loaded;
    }

    static CollapseStateStore userPreferences(final PluginLogger logger) {
        return new CollapseStateStore(new PreferencesPersistence(DEFAULT_PREFS_NODE, logger));
    }

    static Persistence userPreferencesPersistence(final String nodePath, final PluginLogger logger) {
        return new PreferencesPersistence(Objects.requireNonNull(nodePath, "nodePath"), logger);
    }

    synchronized Snapshot current() {
        return current;
    }

    synchronized Snapshot toggleInputs() {
        current = current.toggleInputs();
        persistence.save(current);
        return current;
    }

    synchronized Snapshot toggleOutputs() {
        current = current.toggleOutputs();
        persistence.save(current);
        return current;
    }

    record Snapshot(boolean inputsCollapsed, boolean outputsCollapsed) {
        static final Snapshot EXPANDED = new Snapshot(false, false);

        Snapshot toggleInputs() {
            return new Snapshot(!inputsCollapsed, outputsCollapsed);
        }

        Snapshot toggleOutputs() {
            return new Snapshot(inputsCollapsed, !outputsCollapsed);
        }
    }

    interface Persistence {
        Snapshot load();

        void save(Snapshot state);
    }

    private static final class PreferencesPersistence implements Persistence {
        private final String nodePath;
        private final PluginLogger logger;

        private PreferencesPersistence(final String nodePath, final PluginLogger logger) {
            this.nodePath = nodePath;
            this.logger = logger;
        }

        @Override
        public Snapshot load() {
            try {
                final Preferences prefs = Preferences.userRoot().node(nodePath);
                return new Snapshot(
                        prefs.getBoolean(KEY_INPUTS_COLLAPSED, false), prefs.getBoolean(KEY_OUTPUTS_COLLAPSED, false));
            } catch (RuntimeException failure) {
                if (logger != null) {
                    logger.error("Could not load parameter monitor collapse state", failure);
                }
                return Snapshot.EXPANDED;
            }
        }

        @Override
        public void save(final Snapshot state) {
            Objects.requireNonNull(state, "state");
            try {
                final Preferences prefs = Preferences.userRoot().node(nodePath);
                prefs.putBoolean(KEY_INPUTS_COLLAPSED, state.inputsCollapsed());
                prefs.putBoolean(KEY_OUTPUTS_COLLAPSED, state.outputsCollapsed());
                prefs.flush();
            } catch (BackingStoreException | RuntimeException failure) {
                if (logger != null) {
                    logger.error("Could not persist parameter monitor collapse state", failure);
                }
            }
        }
    }
}
