package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorArtMeshMorphSelectorContract;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.function.Supplier;
import javax.swing.SwingUtilities;

/** Shared default-coordinate ordinary keyform-grid matching across morph adapters. */
public final class EditorMorphGridSupport {
    /** Tolerance used when comparing keyform parameter coordinates against default values. */
    public static final float COORD_TOLERANCE = 1e-4f;

    private static final String BINDING_PARAMETER = "cubism.editor-history.semantic.keyform-binding.parameter";
    private static final String PARAMETER_DEFAULT = "cubism.editor-model.parameter-source.default";
    private static final String GRID_ACCESS_KEY = "cubism.editor-history.semantic.keyform-on-grid.access-key";
    private static final String GRID_COORDINATES = "cubism.editor-history.semantic.keyform-access-key.coordinates";
    private static final String GRID_COORD_BINDING = "cubism.editor-history.semantic.key-on-parameter.binding";
    private static final String GRID_COORD_VALUE = "cubism.editor-history.semantic.key-on-parameter.value";

    private EditorMorphGridSupport() {}

    /**
     * Verifies EDT execution and ArtMesh morph authoring authorization on the active host.
     *
     * @param resolver verified member resolver for the active host
     */
    public static void requireArtMeshMorphAuthorized(final VerifiedMemberResolver resolver) {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("morph reads require EDT");
        }
        if (!EditorReviewedGeneration.admits(resolver)
                || !resolver.authorizesFeature(
                        EditorArtMeshMorphSelectorContract.ADAPTER_SLICE_ID,
                        EditorArtMeshMorphSelectorContract.CAPABILITY_ID,
                        EditorArtMeshMorphSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException("unsupported root ArtMesh morph authoring domain");
        }
    }

    /**
     * Builds an identity map from native parameter binding objects to their default parameter values.
     *
     * @param resolver verified member resolver for the active host
     * @param bindings native parameter binding list
     * @param onInvalid exception supplier invoked if a native default value is invalid
     * @return identity map from each binding to its finite default parameter value
     */
    public static IdentityHashMap<Object, Float> defaultByBinding(
            final VerifiedMemberResolver resolver,
            final List<?> bindings,
            final Supplier<? extends RuntimeException> onInvalid) {
        final var defaults = new IdentityHashMap<Object, Float>();
        for (final Object binding : bindings) {
            final Object param = invoke(resolver, BINDING_PARAMETER, binding);
            final float defaultVal =
                    EditorAuthoringCoercions.requireFiniteNumber(invoke(resolver, PARAMETER_DEFAULT, param), onInvalid);
            defaults.put(binding, defaultVal);
        }
        return defaults;
    }

    /**
     * Checks whether a native keyform grid row sits at the default coordinate for all bound parameters.
     *
     * @param resolver verified member resolver for the active host
     * @param row native keyform grid row
     * @param defaultByBinding map of native parameter bindings to default values
     * @param onInvalid exception supplier invoked if native grid coordinates are invalid
     * @return {@code true} if the row corresponds to the default coordinate
     */
    public static boolean isDefaultGridRow(
            final VerifiedMemberResolver resolver,
            final Object row,
            final IdentityHashMap<Object, Float> defaultByBinding,
            final Supplier<? extends RuntimeException> onInvalid) {
        final Object accessKey = invoke(resolver, GRID_ACCESS_KEY, row);
        final List<?> coords =
                EditorAuthoringCoercions.liveList(invoke(resolver, GRID_COORDINATES, accessKey), onInvalid);
        if (defaultByBinding.isEmpty()) {
            return coords.isEmpty();
        }
        if (coords.isEmpty()) {
            return true;
        }
        if (coords.size() != defaultByBinding.size()) {
            return false;
        }
        for (final Object coord : coords) {
            final Object binding = invoke(resolver, GRID_COORD_BINDING, coord);
            final Float defVal = defaultByBinding.get(binding);
            if (defVal == null) {
                return false;
            }
            final float coordVal =
                    EditorAuthoringCoercions.requireFiniteNumber(invoke(resolver, GRID_COORD_VALUE, coord), onInvalid);
            if (Math.abs(coordVal - defVal) > COORD_TOLERANCE) {
                return false;
            }
        }
        return true;
    }

    private static Object invoke(final VerifiedMemberResolver resolver, final String alias, final Object receiver) {
        return EditorObjectCallSiteScope.withHandles(
                resolver,
                handles -> EditorObjectCallSiteRouting.method(handles, alias)
                        .invoke(Objects.requireNonNull(receiver, alias)));
    }
}
