package dev.turboism.sdk.cubism.mesh.automesh;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Plugin-generation-scoped registry of auto-mesh placement algorithms.
 *
 * <p>The native Auto Mesh Generate entry lists every registered algorithm next to the Editor's own
 * generator and runs the selected one. The Editor's generator is always the first entry — it is
 * the default and cannot be removed — and the registered algorithms follow in registration
 * order.</p>
 *
 * <p>Registering and selecting require the {@code cubism.mesh.automesh-algorithms} capability and the
 * {@code turboism.cubism.mesh.automesh.contribute} permission. A registration lives until its {@link
 * Registration} is closed or the owning plugin generation ends, whichever comes first, and closing
 * it is idempotent.</p>
 *
 * <p>Selection is session state owned by the runtime, not by the registering plugin: it survives
 * plugin reloads and falls back to the Editor's generator while the selected algorithm is not
 * registered. Selecting never registers an algorithm, and registering never selects one.</p>
 *
 * <p><strong>Preview API:</strong> this contract may evolve before stabilization.</p>
 */
@CubismEditor
public interface AutoMeshAlgorithmRegistry extends AutoCloseable {

    /**
     * Registers one algorithm for this plugin generation.
     *
     * <p>A duplicate id fails, including an id another plugin already registered, because two
     * algorithms with the same id would make the session selection ambiguous.</p>
     *
     * @param algorithm the algorithm declaration and its compute function
     * @return the registration; closing it removes only that exact registration
     * @throws IllegalArgumentException when the id is blank, the native id, or already registered
     * @throws SecurityException when the plugin lacks the required permission or capability
     */
    Registration register(AutoMeshAlgorithm algorithm);

    /**
     * Lists the algorithms the native entry may offer.
     *
     * @return the Editor's own generator first, then the live registrations in registration order
     */
    List<AutoMeshAlgorithm> algorithms();

    /**
     * Finds one registered algorithm by id.
     *
     * @param algorithmId the algorithm id to resolve
     * @return the algorithm, or empty when it is not registered or its plugin generation ended
     */
    Optional<AutoMeshAlgorithm> find(String algorithmId);

    /**
     * Requests the algorithm the native Auto Mesh Generate entry runs.
     *
     * <p>Passing {@code null}, a blank id or {@link AutoMeshAlgorithm#NATIVE_ALGORITHM_ID} restores
     * the Editor's own generator. Any other id is stored as given: an id that is not registered at
     * the moment of the run resolves to the Editor's generator instead of failing, so a selection
     * survives a plugin reload.</p>
     *
     * @param algorithmId the algorithm to select, or a native value
     * @throws SecurityException when the plugin lacks the required permission or capability
     */
    void select(String algorithmId);

    /**
     * Returns the algorithm the native entry currently runs.
     *
     * @return the selected algorithm id, or empty when the Editor's own generator runs — either
     *     because nothing was selected or because the selected algorithm is not registered
     */
    Optional<String> selectedAlgorithmId();

    /**
     * Returns the resolved parameter values a run of {@code algorithmId} uses now.
     *
     * <p>The result carries canonical text for every declared parameter, including defaults and
     * hand-edited or preset values stored for this session.</p>
     *
     * @param algorithmId a registered plugin algorithm id
     * @return every declared parameter with its current canonical value
     * @throws IllegalArgumentException when the id names no live plugin algorithm
     */
    Map<String, String> parameterValues(String algorithmId);

    /**
     * Lists the presets a run of {@code algorithmId} offers now.
     *
     * @param algorithmId a registered plugin algorithm id
     * @return the user's customized preset list, or the declared list when the user changed none
     * @throws IllegalArgumentException when the id names no live plugin algorithm
     */
    List<AlgorithmPreset> presets(String algorithmId);

    /**
     * Returns the preset the user or a caller selected for {@code algorithmId}.
     *
     * <p>A hand edit of any parameter clears this value. The method then returns empty while the
     * current values differ from the last explicitly selected preset, even though an overwrite
     * action can still save those hand-edited values into that preset. Selecting or saving a preset
     * restores the returned name to that preset.</p>
     *
     * @param algorithmId a registered plugin algorithm id
     * @return the chosen preset name, or empty while the values are hand-edited or no preset was
     *     chosen
     * @throws IllegalArgumentException when the id names no live plugin algorithm
     */
    Optional<String> selectedPresetName(String algorithmId);

    /**
     * Selects one preset of {@code algorithmId} and stores its complete parameter values.
     *
     * <p>The stored values reach the next confirmation of the native Auto Mesh Generate entry.
     * The method accepts a declared preset and a preset the user saved earlier. Any plugin with
     * the required permission may change any registered plugin algorithm's session values,
     * consistent with {@link #select(String)}.</p>
     *
     * @param algorithmId a registered plugin algorithm id
     * @param presetName the preset to apply
     * @throws IllegalArgumentException when the id names no live plugin algorithm or the preset
     *     list holds no entry with that name
     * @throws SecurityException when the plugin lacks the required permission or capability
     */
    void selectPreset(String algorithmId, String presetName);

    /**
     * Stores one hand-edited parameter value for {@code algorithmId}.
     *
     * <p>The runtime validates the value against its descriptor and drops the active preset name
     * because the stored values no longer equal that preset. Any plugin with the required
     * permission may change any registered plugin algorithm's session values, consistent with
     * {@link #select(String)}.</p>
     *
     * @param algorithmId a registered plugin algorithm id
     * @param parameterId the declared parameter to change
     * @param value the canonical or parseable value text
     * @throws IllegalArgumentException when the id names no live plugin algorithm, the parameter
     *     is undeclared, or the value fails its descriptor
     * @throws SecurityException when the plugin lacks the required permission or capability
     */
    void setParameterValue(String algorithmId, String parameterId, String value);

    /**
     * Stores a complete set of parameter values for {@code algorithmId}.
     *
     * <p>The method accepts every declared parameter id and validates every value. The active
     * preset name survives when the resolved values still equal that preset. Any plugin with the
     * required permission may change any registered plugin algorithm's session values, consistent
     * with {@link #select(String)}.</p>
     *
     * @param algorithmId a registered plugin algorithm id
     * @param values the values to store; every key must name a declared parameter
     * @throws IllegalArgumentException when the id names no live plugin algorithm, a key is
     *     undeclared, or a value fails its descriptor
     * @throws SecurityException when the plugin lacks the required permission or capability
     */
    void setParameterValues(String algorithmId, Map<String, String> values);

    /**
     * Reports whether a live runtime surface backs this instance.
     *
     * @return {@code false} when the backend backing this instance is unavailable, including the
     *     {@link #unavailable()} sentinel
     */
    default boolean isAvailable() {
        return true;
    }

    /**
     * Returns this service's fail-closed {@code Unavailable} sentinel.
     *
     * @return the shared singleton; {@link #isAvailable()} is {@code false} only for it
     */
    static AutoMeshAlgorithmRegistry unavailable() {
        return Unavailable.INSTANCE;
    }

    /**
     * Revokes every algorithm this plugin generation registered.
     *
     * <p>Calling it more than once has no further effect.</p>
     */
    @Override
    void close();

    /**
     * Sentinel returned by {@link #unavailable()}: writes throw a stable {@link
     * UnsupportedOperationException} and reads report empty.
     */
    enum Unavailable implements AutoMeshAlgorithmRegistry {
        INSTANCE;

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public Registration register(final AutoMeshAlgorithm algorithm) {
            throw unavailable();
        }

        @Override
        public List<AutoMeshAlgorithm> algorithms() {
            return List.of();
        }

        @Override
        public Optional<AutoMeshAlgorithm> find(final String algorithmId) {
            return Optional.empty();
        }

        @Override
        public void select(final String algorithmId) {
            throw unavailable();
        }

        @Override
        public Optional<String> selectedAlgorithmId() {
            return Optional.empty();
        }

        @Override
        public Map<String, String> parameterValues(final String algorithmId) {
            return Map.of();
        }

        @Override
        public List<AlgorithmPreset> presets(final String algorithmId) {
            return List.of();
        }

        @Override
        public Optional<String> selectedPresetName(final String algorithmId) {
            return Optional.empty();
        }

        @Override
        public void selectPreset(final String algorithmId, final String presetName) {
            throw unavailable();
        }

        @Override
        public void setParameterValue(final String algorithmId, final String parameterId, final String value) {
            throw unavailable();
        }

        @Override
        public void setParameterValues(final String algorithmId, final Map<String, String> values) {
            throw unavailable();
        }

        @Override
        public void close() {}

        private static UnsupportedOperationException unavailable() {
            return new UnsupportedOperationException("autoMeshAlgorithms service is not available");
        }
    }
}
