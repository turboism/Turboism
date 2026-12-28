package dev.turboism.automesh;

import dev.turboism.internal.Requirements;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmPreset;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithm;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithmRegistry;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Plugin-generation-owned view of the session auto-mesh catalog.
 *
 * <p>One instance backs one plugin generation and publishes into the shared {@link
 * AutoMeshAlgorithmCatalog}, which owns the Editor's generator and the session selection. The
 * registry also exposes the shared {@link AutoMeshSelectionState} so a plugin can read or store
 * parameter values and presets without going through the popup widgets. Closing this registry
 * fences the generation: its liveness probe turns false, so its algorithms stop being listed and
 * resolved before the catalog bookkeeping finishes, and closing twice has no effect.</p>
 */
public final class RuntimeAutoMeshAlgorithmRegistry implements AutoMeshAlgorithmRegistry {

    /** Capability a plugin declares before it may register an algorithm. */
    public static final String REQUIRED_CAPABILITY = "cubism.mesh.automesh-algorithms";

    private final String pluginId;
    private final long pluginGeneration;
    private final PermissionChecker permissions;
    private final boolean capabilityGranted;
    private final AutoMeshAlgorithmCatalog catalog;
    private final AutoMeshSelectionState selection;
    private final AtomicBoolean closed = new AtomicBoolean();
    private final Object monitor = new Object();
    private final Map<String, Registration> registrations = new HashMap<>();

    /**
     * Creates a new {@code RuntimeAutoMeshAlgorithmRegistry} instance.
     *
     * @param pluginId the plugin id
     * @param pluginGeneration the plugin generation
     * @param permissions the permissions
     * @param capabilityGranted whether capability granted is enabled
     * @param catalog the catalog
     */
    public RuntimeAutoMeshAlgorithmRegistry(
            final String pluginId,
            final long pluginGeneration,
            final PermissionChecker permissions,
            final boolean capabilityGranted,
            final AutoMeshAlgorithmCatalog catalog) {
        this(pluginId, pluginGeneration, permissions, capabilityGranted, catalog, new AutoMeshSelectionState(catalog));
    }

    /**
     * Creates a new {@code RuntimeAutoMeshAlgorithmRegistry} instance.
     *
     * @param pluginId the plugin id
     * @param pluginGeneration the plugin generation
     * @param permissions the permissions
     * @param capabilityGranted whether capability granted is enabled
     * @param catalog the catalog
     * @param selection the selection
     */
    public RuntimeAutoMeshAlgorithmRegistry(
            final String pluginId,
            final long pluginGeneration,
            final PermissionChecker permissions,
            final boolean capabilityGranted,
            final AutoMeshAlgorithmCatalog catalog,
            final AutoMeshSelectionState selection) {
        this.pluginId = Requirements.text(pluginId, "pluginId");
        if (pluginGeneration < 0) {
            throw new IllegalArgumentException("pluginGeneration must not be negative");
        }
        this.pluginGeneration = pluginGeneration;
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.capabilityGranted = capabilityGranted;
        this.catalog = Objects.requireNonNull(catalog, "catalog");
        this.selection = Objects.requireNonNull(selection, "selection");
    }

    /**
     * Returns the exact plugin generation owned by this registry.
     *
     * @return the plugin generation
     */
    public long pluginGeneration() {
        return pluginGeneration;
    }

    /**
     * Binds registry cleanup to the plugin's disposable scope.
     *
     * @param scope the scope
     */
    public void bind(final DisposableScope scope) {
        Objects.requireNonNull(scope, "scope").register(this);
    }

    @Override
    public Registration register(final AutoMeshAlgorithm algorithm) {
        Objects.requireNonNull(algorithm, "algorithm");
        requireAuthorized("autoMeshAlgorithms.register");
        // Registration publishes canonical preset text, so a stored or rendered preset never
        // depends on how the plugin spelled a number.
        final AutoMeshAlgorithm canonical = AutoMeshValueCodec.canonicalPresets(algorithm);
        synchronized (monitor) {
            requireOpen();
            if (registrations.containsKey(canonical.id())) {
                throw new IllegalStateException(
                        "auto-mesh algorithm id is already registered by this plugin generation: " + canonical.id());
            }
            final Registration published = catalog.register(canonical, pluginId, pluginGeneration, () -> !closed.get());
            registrations.put(canonical.id(), published);
            return () -> {
                synchronized (monitor) {
                    registrations.remove(canonical.id(), published);
                }
                published.close();
            };
        }
    }

    @Override
    public List<AutoMeshAlgorithm> algorithms() {
        return catalog.algorithms();
    }

    @Override
    public Optional<AutoMeshAlgorithm> find(final String algorithmId) {
        return catalog.find(algorithmId);
    }

    @Override
    public void select(final String algorithmId) {
        requireAuthorized("autoMeshAlgorithms.select");
        catalog.select(algorithmId);
    }

    @Override
    public Optional<String> selectedAlgorithmId() {
        return catalog.selectedAlgorithmId();
    }

    @Override
    public Map<String, String> parameterValues(final String algorithmId) {
        return selection.parameterValues(requirePluginAlgorithm(algorithmId));
    }

    @Override
    public List<AlgorithmPreset> presets(final String algorithmId) {
        return selection.presets(requirePluginAlgorithm(algorithmId));
    }

    @Override
    public Optional<String> selectedPresetName(final String algorithmId) {
        return selection.selectedPresetName(requirePluginAlgorithm(algorithmId).id());
    }

    @Override
    public void selectPreset(final String algorithmId, final String presetName) {
        requireAuthorized("autoMeshAlgorithms.selectPreset");
        selection.selectPreset(requirePluginAlgorithm(algorithmId), presetName);
    }

    @Override
    public void setParameterValue(final String algorithmId, final String parameterId, final String value) {
        requireAuthorized("autoMeshAlgorithms.setParameterValue");
        selection.setParameterValue(requirePluginAlgorithm(algorithmId), parameterId, value);
    }

    @Override
    public void setParameterValues(final String algorithmId, final Map<String, String> values) {
        requireAuthorized("autoMeshAlgorithms.setParameterValues");
        selection.setParameterValues(requirePluginAlgorithm(algorithmId), values);
    }

    private AutoMeshAlgorithm requirePluginAlgorithm(final String algorithmId) {
        final AutoMeshAlgorithm algorithm = catalog.find(algorithmId)
                .orElseThrow(
                        () -> new IllegalArgumentException("auto-mesh algorithm is not registered: " + algorithmId));
        if (algorithm.isNative()) {
            throw new IllegalArgumentException("the native generator declares no parameters or presets");
        }
        return algorithm;
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        final List<Registration> owned;
        synchronized (monitor) {
            owned = new ArrayList<>(registrations.values());
            registrations.clear();
        }
        RuntimeException first = null;
        for (int index = owned.size() - 1; index >= 0; index--) {
            try {
                owned.get(index).close();
            } catch (RuntimeException failure) {
                first = append(first, failure);
            }
        }
        try {
            catalog.revokeAll(pluginId, pluginGeneration);
        } catch (RuntimeException failure) {
            first = append(first, failure);
        }
        if (first != null) {
            throw first;
        }
    }

    private void requireAuthorized(final String operation) {
        if (!capabilityGranted) {
            throw new UnsupportedOperationException("plugin capability " + REQUIRED_CAPABILITY + " is required");
        }
        permissions.check(PermissionIds.TURBOISM_CUBISM_MESH_AUTOMESH_CONTRIBUTE, operation);
    }

    private void requireOpen() {
        if (closed.get()) {
            throw new IllegalStateException("auto-mesh algorithm registry is closed");
        }
    }

    private static RuntimeException append(final RuntimeException first, final RuntimeException next) {
        if (next == null) {
            return first;
        }
        if (first == null) {
            return next;
        }
        first.addSuppressed(next);
        return first;
    }
}
