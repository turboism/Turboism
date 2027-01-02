package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorModelInstanceReadSelectorContract;
import dev.turboism.sdk.cubism.model.InstanceRenderType;
import dev.turboism.sdk.cubism.model.ModelInstance;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Exact, generation-bound Editor projection for model-instance reads.
 *
 * <p>Read-only: the decompiled host mutations ({@code createModelInstance},
 * {@code setCurrentInstance}, {@code setModelEditing}, {@code createRootPart},
 * {@code removeParameterControllableSource}) are plain field/list mutations
 * without any Undo path, so the write family fails closed.</p>
 */
final class EditorModelInstanceAccess implements AutoCloseable {

    private final VerifiedMemberResolver resolver;
    private final GeneratedEditorCoreCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorModelGuard modelGuard;

    EditorModelInstanceAccess(final VerifiedMemberResolver resolver, final EditorModelGuard modelGuard) {
        this(resolver, modelGuard, null);
    }

    EditorModelInstanceAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final GeneratedEditorCoreCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : GeneratedEditorCoreCallSites.bind(this.resolver);
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
    }

    List<ModelInstance> modelInstances(final String identity, final Object source, final Object model) {
        requireAuthorization();
        modelGuard.requireCurrent(identity, model);
        final Object rawInstances = callSites.modelSourceModelInstances().invoke(source);
        if (!(rawInstances instanceof List<?> instances)) {
            throw unavailable("Editor model-instance list is unavailable.");
        }
        final List<ModelInstance> projections = new ArrayList<>(instances.size());
        for (Object instance : instances) {
            projections.add(project(instance));
        }
        final List<ModelInstance> result = List.copyOf(projections);
        modelGuard.requireCurrent(identity, model);
        return result;
    }

    Optional<ModelInstance> currentModelInstance(final String identity, final Object source, final Object model) {
        requireAuthorization();
        modelGuard.requireCurrent(identity, model);
        final Object rawCurrent = callSites.modelSourceCurrentInstance().invoke(source);
        if (rawCurrent == null) {
            modelGuard.requireCurrent(identity, model);
            return Optional.empty();
        }
        final Object rawInstances = callSites.modelSourceModelInstances().invoke(source);
        if (!(rawInstances instanceof List<?> instances)) {
            throw unavailable("Editor model-instance list is unavailable.");
        }
        for (Object instance : instances) {
            if (instance == rawCurrent) {
                final ModelInstance result = project(instance);
                modelGuard.requireCurrent(identity, model);
                return Optional.of(result);
            }
        }
        throw unavailable("Editor current model instance is absent from the instance list.");
    }

    boolean modelEditing(final String identity, final Object source, final Object model) {
        requireAuthorization();
        modelGuard.requireCurrent(identity, model);
        final Object rawEditing = callSites.modelSourceModelEditing().invoke(source);
        if (!(rawEditing instanceof Boolean editing)) {
            throw unavailable("Editor model-editing state is invalid.");
        }
        modelGuard.requireCurrent(identity, model);
        return editing;
    }

    private ModelInstance project(final Object instance) {
        if (!callSites.modelInstanceClass().isInstance(instance)) {
            throw unavailable("Editor model instance is invalid.");
        }
        final Object rawRenderType = callSites.modelInstanceRenderType().invoke(instance);
        return new EditorModelInstance(renderType(rawRenderType));
    }

    private InstanceRenderType renderType(final Object rawType) {
        if (sameInstance(rawType, "cubism.editor-model.render-type.normal")) {
            return InstanceRenderType.NORMAL;
        }
        if (sameInstance(rawType, "cubism.editor-model.render-type.psd-export")) {
            return InstanceRenderType.PSD_EXPORT;
        }
        if (sameInstance(rawType, "cubism.editor-model.render-type.art-path")) {
            return InstanceRenderType.ART_PATH;
        }
        if (sameInstance(rawType, "cubism.editor-model.render-type.art-path-illegal")) {
            return InstanceRenderType.ART_PATH_ILLEGAL;
        }
        if (supportsOnionSkin() && sameInstance(rawType, "cubism.editor-model.render-type.onion-skin-for-modeling")) {
            return InstanceRenderType.ONION_SKIN_FOR_MODELING;
        }
        throw unavailable("Editor model-instance render type is invalid.");
    }

    private boolean sameInstance(final Object value, final String fieldAlias) {
        return value != null
                && value
                        == (switch (fieldAlias) {
                                    case "cubism.editor-model.render-type.normal" -> callSites.renderTypeNormalField();
                                    case "cubism.editor-model.render-type.psd-export" ->
                                        callSites.renderTypePsdExportField();
                                    case "cubism.editor-model.render-type.art-path" ->
                                        callSites.renderTypeArtPathField();
                                    case "cubism.editor-model.render-type.art-path-illegal" ->
                                        callSites.renderTypeArtPathIllegalField();
                                    case "cubism.editor-model.render-type.onion-skin-for-modeling" ->
                                        callSites.renderTypeOnionSkinForModelingField();
                                    default ->
                                        throw new IllegalArgumentException("Unknown render-type alias: " + fieldAlias);
                                })
                                .readStatic();
    }

    private void requireAuthorization() {
        if (!resolver.authorizesFeature(
                EditorModelInstanceReadSelectorContract.ADAPTER_SLICE_ID,
                EditorModelInstanceReadSelectorContract.CAPABILITY_ID,
                requiredAliases())) {
            throw new UnsupportedOperationException(
                    "Model-instance access is unavailable without exact verified host evidence.");
        }
    }

    private Set<String> requiredAliases() {
        if (supportsOnionSkin()) {
            return EditorModelInstanceReadSelectorContract.REQUIRED_ALIASES;
        }
        final HashSet<String> aliases = new HashSet<>(EditorModelInstanceReadSelectorContract.REQUIRED_ALIASES);
        aliases.removeAll(EditorModelInstanceReadSelectorContract.ONION_SKIN_ALIASES);
        return Set.copyOf(aliases);
    }

    private boolean supportsOnionSkin() {
        return resolver.authorizesFeature(
                EditorModelInstanceReadSelectorContract.ADAPTER_SLICE_ID,
                EditorModelInstanceReadSelectorContract.CAPABILITY_ID,
                EditorModelInstanceReadSelectorContract.ONION_SKIN_ALIASES);
    }

    private static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    private record EditorModelInstance(InstanceRenderType renderType) implements ModelInstance {
        @Override
        public InstanceRenderType renderType() {
            return renderType;
        }
    }

    @Override
    public void close() {
        if (ownsCallSites) {
            callSites.close();
        }
    }
}
