package dev.turboism.plugin.parametersync.ui;

/** Callback invoked by {@link ParameterSyncDialog} when parameter synchronization rules change. */
@FunctionalInterface
public interface RuleSaveCallback {
    /**
     * Persists the updated synchronization rules for the given model.
     *
     * @param modelId active model identifier
     */
    void saveRules(String modelId);
}
