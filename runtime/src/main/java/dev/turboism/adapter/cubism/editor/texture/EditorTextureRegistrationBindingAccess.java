package dev.turboism.adapter.cubism.editor.texture;

import dev.turboism.adapter.cubism.editor.history.EditorHistoryPort;
import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.adapter.cubism.editor.transaction.VerifiedEditorAuthoringTransactionHost;
import dev.turboism.adapter.cubism.optimization.modelopen.ImageDecodeBridge;
import dev.turboism.adapter.cubism.optimization.modelopen.ImageDecodeBridge.PreparedPng;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorTextureSelectorContract;
import dev.turboism.runtime.exec.RuntimeThreads;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInputs;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import dev.turboism.sdk.cubism.model.ModelImageBinding;
import dev.turboism.sdk.cubism.model.TextureInputBinding;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Future;
import java.util.function.Supplier;

/**
 * Handles authorized image registration, model-image filter graph wiring,
 * ArtMesh texture-input binding, observation, and offline decode oracles.
 */
final class EditorTextureRegistrationBindingAccess {

    private static final String APP_INSTANCE = "cubism.editor-model.app-controller.instance";
    private static final String CURRENT_DOCUMENT = "cubism.editor-model.app-controller.current-document";
    private static final String MODELING_DOCUMENT_CLASS = "cubism.editor-model.modeling-document.class";
    private static final String DOCUMENT_MODEL_SOURCE = "cubism.editor-model.modeling-document.model-source";
    private static final String MODEL_SOURCE_INSTANCE = "cubism.editor-model.model-source.current-instance";

    private static final String TEXTURE_MANAGER = "cubism.editor-model.model-source.texture-manager";
    private static final String RAW_IMAGES = "cubism.editor-model.texture-manager.raw-images";
    private static final String MODEL_IMAGE_GROUPS = "cubism.editor-model.texture-manager.model-image-groups";
    private static final String ALL_MODEL_IMAGES = "cubism.editor-model.texture-manager.all-model-images";
    private static final String TEXTURE_ATLASES = "cubism.editor-model.texture-manager.texture-atlases";
    private static final String LAYERED_IMAGE_GUID = "cubism.editor-model.layered-image.guid";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";

    private static final String ALL_ART_MESHES = "cubism.editor-model.model-source.all-art-meshes";
    private static final String ART_MESH_SOURCE_CLASS = "cubism.editor-model.art-mesh-source.class";
    private static final String SOURCE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String ID_VALUE = "cubism.editor-model.id.value";
    private static final String LOCKED_IN_HIERARCHY =
            "cubism.editor-model.parameter-controllable-source.locked-in-hierarchy";
    private static final String EXTENSIONS = "cubism.editor-model.parameter-controllable-source.extensions";
    private static final String ALL_PARENT_DEFORMERS =
            "cubism.editor-model.parameter-controllable-source.all-parent-deformers";

    private static final String MESH_TEXTURE_INPUT = "cubism.editor-model.art-mesh-source.texture-input-extension";
    private static final String MESH_TEXTURE = "cubism.editor-model.art-mesh-source.texture";
    private static final String MESH_SET_TEXTURE = "cubism.editor-model.art-mesh-source.set-texture";
    private static final String MESH_TEXTURE_STATE = "cubism.editor-model.art-mesh-source.texture-state";
    private static final String MESH_SET_TEXTURE_STATE = "cubism.editor-model.art-mesh-source.set-texture-state";
    private static final String MESH_UVS = "cubism.editor-model.art-mesh-source.uvs";
    private static final String MESH_SET_UVS = "cubism.editor-model.art-mesh-source.set-uvs";
    private static final String TEXTURE_STATE_MODEL_IMAGE = "cubism.editor-model.texture-state.model-image";
    private static final String TEXTURE_STATE_TEXTURE_ATLAS = "cubism.editor-model.texture-state.texture-atlas";

    private static final String IMAGE_RESOURCE_CREATE = "cubism.editor-model.image-resource.create";
    private static final String IMAGE_COLOR_TYPE = "cubism.editor-model.image-color-type.int-argb";
    private static final String IMAGE_RESOURCE_IMAGE = "cubism.editor-model.image-resource.image";
    private static final String IMAGE_RESOURCE_WIDTH = "cubism.editor-model.image-resource.width";
    private static final String IMAGE_RESOURCE_HEIGHT = "cubism.editor-model.image-resource.height";
    private static final String LAYERED_IMAGE_CREATE = "cubism.editor-model.layered-image.create";
    private static final String WRAPPER_CREATE = "cubism.editor-model.layered-image-wrapper.create";
    private static final String MODEL_IMAGE_GUID_CREATE = "cubism.editor-model.model-image-guid.create";
    private static final String MODEL_IMAGE_CREATE = "cubism.editor-model.model-image.create";
    private static final String MODEL_IMAGE_GUID = "cubism.editor-model.model-image.guid";
    private static final String MODEL_IMAGE_FILTER = "cubism.editor-model.model-image.input-filter";
    private static final String MODEL_IMAGE_FILTER_ENV = "cubism.editor-model.model-image.input-filter-env";
    private static final String MODEL_IMAGE_LINKED_GUIDS = "cubism.editor-model.model-image.linked-raw-image-guids";
    private static final String GROUP_LINK = "cubism.editor-model.model-image-group.add-linked-layered-image";
    private static final String GROUP_IMAGES = "cubism.editor-model.model-image-group.model-images";
    private static final String ENV_COMPANION = "cubism.editor-model.model-image-filter-env.companion";
    private static final String ENV_OUTPUT_IMAGE = "cubism.editor-model.model-image-filter-env.output-image";
    private static final String ENV_OUTPUT_TRANSFORM = "cubism.editor-model.model-image-filter-env.output-transform";
    private static final String ENV_HAS_CURRENT_IMAGE_GUID =
            "cubism.editor-model.model-image-filter-env.has-current-image-guid";
    private static final String ENV_CURRENT_IMAGE_GUID =
            "cubism.editor-model.model-image-filter-env.current-image-guid";
    private static final String ENV_SET_CURRENT_IMAGE_GUID =
            "cubism.editor-model.model-image-filter-env.set-current-image-guid";
    private static final String FILTER_VALUE_CREATE = "cubism.editor-model.filter-value.create";
    private static final String FILTER_VALUE_ID = "cubism.editor-model.filter-value.id";
    private static final String EMPTY_FILTER_CREATE = "cubism.editor-model.empty-filter.create";
    private static final String FILTER_SET_ADD = "cubism.editor-model.filter-set.add-filter";
    private static final String FILTER_INSTANCE_SET_INPUT = "cubism.editor-model.filter-instance.set-input";
    private static final String CONST_CONNECTOR_CREATE = "cubism.editor-model.const-value-connector.create";
    private static final String CAFFINE_CREATE = "cubism.editor-model.caffine.create";
    private static final String FILTER_SET_CONNECT_OUTPUT = "cubism.editor-model.filter-set.connect-env-output";
    private static final String FILTER_SET_VERIFY = "cubism.editor-model.filter-set.verify";
    private static final String VERIFY_COLLECTOR_CREATE = "cubism.editor-model.verify-collector.create";

    private static final String UNDO_ADD = "cubism.editor-model.undo.add";
    private static final String UNDO_RAW_CREATE = "cubism.editor-model.undo-add-remove-raw-image-wrapper.create";
    private static final String UNDO_GROUP_CREATE = "cubism.editor-model.undo-add-remove-model-image-group.create";
    private static final String UNDO_IMAGE_CREATE = "cubism.editor-model.undo-add-remove-model-image.create";
    private static final String UNDO_EXTENSION_CREATE = "cubism.editor-model.undo-add-remove-extension.create";
    private static final String UNDO_EXECUTE_UNDO = "cubism.editor-model.undo.execute-undo";
    private static final String UU_UNDO_INSTANCE = "cubism.editor-model.uu-undo.instance";
    private static final String UU_UNDO_CREATE = "cubism.editor-model.uu-undo.local-simple-create";

    private static final String INPUT_CLASS = "cubism.editor-model.texture-input-model-image.class";
    private static final String ATLAS_REGION_INPUT_CLASS =
            "cubism.editor-model.texture-input-texture-atlas-region.class";
    private static final String ATLAS_REGION_CREATE = "cubism.editor-model.texture-input-texture-atlas-region.create";
    private static final String ATLAS_REGION_GUID = "cubism.editor-model.texture-atlas-guid";
    private static final String EXTENSION_CLASS = "cubism.editor-model.texture-input-extension.class";
    private static final String EXTENSION_CREATE = "cubism.editor-model.texture-input-extension.create";
    private static final String INPUT_CREATE = "cubism.editor-model.texture-input-model-image.create";
    private static final String EXTENSION_ADD_INPUT = "cubism.editor-model.texture-input-extension.add-input";
    private static final String EXTENSION_REMOVE_INPUT = "cubism.editor-model.texture-input-extension.remove-input";
    private static final String EXTENSION_SET_CURRENT = "cubism.editor-model.texture-input-extension.set-current-input";
    private static final String EXTENSION_CURRENT_INPUT = "cubism.editor-model.texture-input-extension.current-input";
    private static final String EXTENSION_INPUTS = "cubism.editor-model.texture-input-extension.inputs";
    private static final String EXTENSION_UPDATE_UVS =
            "cubism.editor-model.texture-input-extension.update-art-mesh-source-uvs";
    private static final String EXTENSION_MODEL_IMAGE_INPUT =
            "cubism.editor-model.texture-input-extension.model-image-input";
    private static final String EXTENSION_TEXTURE_ATLAS_INPUT =
            "cubism.editor-model.texture-input-extension.texture-atlas-input";
    private static final String INPUT_MODEL_IMAGE = "cubism.editor-model.texture-input-model-image.model-image";
    private static final String INPUT_MODEL_IMAGE_GUID =
            "cubism.editor-model.texture-input-model-image.model-image-guid";
    private static final String INPUT_CACHED_IMAGE = "cubism.editor-model.texture-input-model-image.cached-image";
    private static final String TEXTURE_INPUT_CACHED_IMAGE = "cubism.editor-model.texture-input.cached-image";
    private static final String CACHED_PARAM_COMPANION = "cubism.editor-model.cached-image-param.companion";
    private static final String CACHED_PARAM_DEFAULT = "cubism.editor-model.cached-image-param.default";
    private static final String CACHED_IMAGE_TEXTURE = "cubism.editor-model.cached-image.texture";
    private static final String TEXTURE_ATLAS_CLASS = "cubism.editor-model.texture-atlas.class";
    private static final String TEXTURE_ATLAS_GUID = "cubism.editor-model.texture-atlas.guid";

    private static final String ATLAS_UNDO_FORCE_REDO = "cubism.texture-atlas.undo.force-redo";

    private static final String IMAGE_LOADED_COUNT = "cubism.editor-model.image-resource.loaded-count";
    private static final String IMAGE_LOADED_BYTES = "cubism.editor-model.image-resource.loaded-bytes";
    private static final String IMAGE_BYTE_DATA_BYTES = "cubism.editor-model.image-resource.byte-data-bytes";

    private static final String REGISTER_PLUGIN_ID = "runtime.editor-model";

    private final VerifiedMemberResolver resolver;
    private final EditorTextureCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorModelGuard modelGuard;
    private final EditorAuthoringTransactionCoordinator authoringCoordinator;
    private final Supplier<EditorAuthoringTransactionCoordinator.Binding> bindingSupplier;
    private final java.util.function.Function<VerifiedMemberResolver, EditorImageLayers> imageLayersBinder;
    private volatile dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents lifecycleEvents;

    EditorTextureRegistrationBindingAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> bindingSupplier) {
        this(resolver, modelGuard, authoringCoordinator, bindingSupplier, EditorImageLayers::bind, null);
    }

    EditorTextureRegistrationBindingAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> bindingSupplier,
            final java.util.function.Function<VerifiedMemberResolver, EditorImageLayers> imageLayersBinder) {
        this(resolver, modelGuard, authoringCoordinator, bindingSupplier, imageLayersBinder, null);
    }

    EditorTextureRegistrationBindingAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringTransactionCoordinator authoringCoordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> bindingSupplier,
            final java.util.function.Function<VerifiedMemberResolver, EditorImageLayers> imageLayersBinder,
            final EditorTextureCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : EditorTextureCallSites.open(this.resolver);
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.authoringCoordinator = authoringCoordinator;
        this.bindingSupplier = bindingSupplier;
        this.imageLayersBinder = Objects.requireNonNull(imageLayersBinder, "imageLayersBinder");
    }

    void bindLifecycleEvents(final dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents events) {
        this.lifecycleEvents = events;
    }

    private void requireRegisterBindAuthorization() {
        if (!resolver.authorizesFeature(
                EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                EditorTextureSelectorContract.REGISTER_BIND_CAPABILITY_ID,
                EditorTextureSelectorContract.REGISTER_BIND_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Model image registration and binding is unavailable without exact verified host evidence.");
        }
    }

    private void requireTextureInputReadAuthorization() {
        if (!resolver.authorizesFeature(
                EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                EditorTextureSelectorContract.READ_CAPABILITY_ID,
                EditorTextureSelectorContract.TEXTURE_INPUT_OBSERVE_ALIASES)) {
            throw new UnsupportedOperationException(
                    "ArtMesh texture input observation is unavailable without exact verified host evidence.");
        }
    }

    private void requireRebindAuthorization() {
        if (!resolver.authorizesFeature(
                EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                EditorTextureSelectorContract.WRITE_CAPABILITY_ID,
                EditorTextureSelectorContract.REBIND_REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "ArtMesh texture-input rebinding is unavailable without exact verified host evidence.");
        }
    }

    ModelImageBinding registerImageAndBind(
            final String identity,
            final Object source,
            final Object model,
            final AuthorizedImageContent image,
            final ArtMeshId target) {
        requireRegisterBindAuthorization();
        Objects.requireNonNull(image, "image");
        Objects.requireNonNull(target, "target");
        modelGuard.requireCurrent(identity, model);
        return EditorHostThread.dispatch("Model image registration and binding", () -> {
            image.claim();
            final long generation = generationOf(identity);
            final VerifiedEditorAuthoringTransactionHost host = selfHost(identity, source, model, generation);
            final EditorAuthoringTransactionCoordinator active = authoringCoordinator != null
                    ? authoringCoordinator
                    : new EditorAuthoringTransactionCoordinator(host);
            final EditorAuthoringTransactionCoordinator.Binding binding = bindingSupplier != null
                    ? bindingSupplier.get()
                    : host.binding(REGISTER_PLUGIN_ID)
                            .orElseThrow(() -> new IllegalStateException("Editor authoring binding is unavailable."));
            final Object meshSource = resolveArtMeshSource(source, target);
            final Object existing = requireBindableTarget(meshSource);
            if (existing != null) {
                throw new IllegalStateException("Cubism art mesh already carries a texture-input extension.");
            }
            return participateOrExecute(active, binding, "Turboism: Register and Bind Model Image", () -> {
                final RegistrationMembers registration = buildRegistration(source, model, image);
                active.mutate(
                        binding,
                        registrationContribution(
                                binding, CubismOperation.REGISTER_MODEL_IMAGE.id(), source, registration));
                final BindingMembers bound = buildBinding(meshSource, registration.modelImage, target);
                active.mutate(
                        binding,
                        bindingContribution(
                                binding,
                                CubismOperation.BIND_MODEL_IMAGE.id(),
                                meshSource,
                                registration.modelImage,
                                bound));
                return handle(
                        identity, binding, registration.rawImageGuidValue, registration.modelImageGuidValue, target);
            });
        });
    }

    ModelImageBinding bindModelImage(
            final String identity,
            final Object source,
            final Object model,
            final ModelImageId image,
            final ArtMeshId target) {
        requireRegisterBindAuthorization();
        Objects.requireNonNull(image, "image");
        Objects.requireNonNull(target, "target");
        modelGuard.requireCurrent(identity, model);
        return EditorHostThread.dispatch("Model image binding", () -> {
            final long generation = generationOf(identity);
            final VerifiedEditorAuthoringTransactionHost host = selfHost(identity, source, model, generation);
            final EditorAuthoringTransactionCoordinator active = authoringCoordinator != null
                    ? authoringCoordinator
                    : new EditorAuthoringTransactionCoordinator(host);
            final EditorAuthoringTransactionCoordinator.Binding binding = bindingSupplier != null
                    ? bindingSupplier.get()
                    : host.binding(REGISTER_PLUGIN_ID)
                            .orElseThrow(() -> new IllegalStateException("Editor authoring binding is unavailable."));
            final Object meshSource = resolveArtMeshSource(source, target);
            final Object modelImage = findModelImage(source, image);
            final Object existing = requireBindableTarget(meshSource);
            if (existing != null) {
                final Object boundImage = boundModelImage(existing);
                if (boundImage == modelImage) {
                    return handle(identity, binding, linkedRawImageId(modelImage), image.value(), target);
                }
                throw new IllegalStateException("Cubism art mesh is already bound to a different model image.");
            }
            return participateOrExecute(active, binding, "Turboism: Bind Model Image", () -> {
                final BindingMembers bound = buildBinding(meshSource, modelImage, target);
                active.mutate(
                        binding,
                        bindingContribution(
                                binding, CubismOperation.BIND_MODEL_IMAGE.id(), meshSource, modelImage, bound));
                return handle(identity, binding, linkedRawImageId(modelImage), image.value(), target);
            });
        });
    }

    Optional<ArtMeshTextureInput> textureInput(
            final String identity, final Object source, final Object model, final ArtMeshId target) {
        requireTextureInputReadAuthorization();
        Objects.requireNonNull(target, "target");
        modelGuard.requireCurrent(identity, model);
        return EditorHostThread.dispatch(
                "ArtMesh texture input observation", () -> observeTextureInput(identity, source, model, target));
    }

    ArtMeshTextureInputs rebindModelImage(
            final String identity,
            final Object source,
            final Object model,
            final ArtMeshId target,
            final ModelImageId image,
            final boolean syncSourceUvs,
            final boolean removePreviousInputs) {
        requireRebindAuthorization();
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(image, "image");
        modelGuard.requireCurrent(identity, model);
        return EditorHostThread.dispatch("ArtMesh model-image rebinding", () -> {
            modelGuard.requireCurrent(identity, model);
            resolveBoundDocument(source, model);
            final long generation = generationOf(identity);
            final VerifiedEditorAuthoringTransactionHost host = selfHost(identity, source, model, generation);
            final EditorAuthoringTransactionCoordinator active = authoringCoordinator != null
                    ? authoringCoordinator
                    : new EditorAuthoringTransactionCoordinator(host);
            final EditorAuthoringTransactionCoordinator.Binding binding = bindingSupplier != null
                    ? bindingSupplier.get()
                    : host.binding(REGISTER_PLUGIN_ID)
                            .orElseThrow(() -> new IllegalStateException("Editor authoring binding is unavailable."));
            final Object meshSource = resolveArtMeshSource(source, target);
            final Object extension = requireRebindableExtension(meshSource);
            final Object modelImage = findUniqueModelImage(source, image);
            final List<Object> oldInputs = List.copyOf(list(EXTENSION_INPUTS, extension, "texture input"));
            final Object targetInput = resolveOrCreateModelImageInput(extension, oldInputs, modelImage, image);
            final Object targetState = callSites.textureStateModelImage().readStatic();
            return executeRebind(
                    active,
                    binding,
                    source,
                    target,
                    meshSource,
                    extension,
                    oldInputs,
                    targetInput,
                    targetState,
                    syncSourceUvs,
                    removePreviousInputs,
                    "Turboism: Rebind ArtMesh Model Image",
                    "model-image:" + image.value());
        });
    }

    ArtMeshTextureInputs rebindTextureAtlasRegion(
            final String identity,
            final Object source,
            final Object model,
            final ArtMeshId target,
            final TextureAtlasId atlas,
            final boolean syncSourceUvs,
            final boolean removePreviousInputs) {
        requireRebindAuthorization();
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(atlas, "atlas");
        modelGuard.requireCurrent(identity, model);
        return EditorHostThread.dispatch("ArtMesh texture-atlas region rebinding", () -> {
            modelGuard.requireCurrent(identity, model);
            resolveBoundDocument(source, model);
            final long generation = generationOf(identity);
            final VerifiedEditorAuthoringTransactionHost host = selfHost(identity, source, model, generation);
            final EditorAuthoringTransactionCoordinator active = authoringCoordinator != null
                    ? authoringCoordinator
                    : new EditorAuthoringTransactionCoordinator(host);
            final EditorAuthoringTransactionCoordinator.Binding binding = bindingSupplier != null
                    ? bindingSupplier.get()
                    : host.binding(REGISTER_PLUGIN_ID)
                            .orElseThrow(() -> new IllegalStateException("Editor authoring binding is unavailable."));
            final Object meshSource = resolveArtMeshSource(source, target);
            final Object extension = requireRebindableExtension(meshSource);
            final Object targetAtlas = findUniqueTextureAtlas(source, atlas);
            final dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.Operation operation =
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.Operation.REBIND_TEXTURE_ATLAS_REGION;
            vetoOrThrow(operation, "Rebind ArtMesh Texture Atlas Region");
            final List<Object> oldInputs = List.copyOf(list(EXTENSION_INPUTS, extension, "texture input"));
            final Object targetInput = resolveOrCreateAtlasInput(extension, oldInputs, targetAtlas, atlas);
            final Object targetState = callSites.textureStateTextureAtlas().readStatic();
            final dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents events = lifecycleEvents;
            if (events != null) {
                events.before(operation, Optional.empty());
            }
            boolean succeeded = false;
            try {
                final ArtMeshTextureInputs result = executeRebind(
                        active,
                        binding,
                        source,
                        target,
                        meshSource,
                        extension,
                        oldInputs,
                        targetInput,
                        targetState,
                        syncSourceUvs,
                        removePreviousInputs,
                        "Turboism: Rebind ArtMesh Texture Atlas Region",
                        "texture-atlas:" + atlas.value());
                if (events != null) {
                    events.on(operation);
                }
                succeeded = true;
                return result;
            } finally {
                if (events != null) {
                    events.after(operation, succeeded, Optional.empty());
                }
            }
        });
    }

    private void vetoOrThrow(
            final dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.Operation operation, final String label) {
        final dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents events = lifecycleEvents;
        if (events == null) {
            return;
        }
        final Optional<String> vetoReason = events.veto(operation, Optional.empty());
        if (vetoReason.isPresent()) {
            throw new IllegalStateException(label + " vetoed by plugin: " + vetoReason.get());
        }
    }

    /**
     * Read-only observation of the native texture input bound to one ArtMesh.
     * Runs entirely on the EDT; performs no edit, Undo, dirty, or event calls.
     * {@code Optional.empty()} means the mesh genuinely carries no extension or
     * no current input; every other absence of evidence fails closed.
     */
    Optional<ArtMeshTextureInput> observeTextureInput(
            final String identity, final Object source, final Object model, final ArtMeshId target) {
        // Runs inside the dispatched EDT closure: the generation/current-model guard
        // is re-verified here so a document switch between dispatch and the read
        // cannot serve observations of a superseded binding.
        modelGuard.requireCurrent(identity, model);
        resolveBoundDocument(source, model);
        final Object meshSource = resolveArtMeshSource(source, target);
        final Object extension = callSites.artMeshSourceTextureInputExtension().invoke(meshSource);
        if (extension == null) {
            return Optional.empty();
        }
        final Object current = callSites.textureInputExtensionCurrentInput().invoke(extension);
        if (current == null) {
            return Optional.empty();
        }
        final long generation = generationOf(identity);
        final ModelId modelId = new ModelId(modelIdOf(identity));
        if (callSites.textureInputModelImageClass().isInstance(current)) {
            final Object modelImage =
                    callSites.textureInputModelImageModelImage().invoke(current);
            if (modelImage == null) {
                throw new IllegalStateException("Cubism model-image texture input resolves to no model image.");
            }
            if (!callSites.modelImageClass().isInstance(modelImage)) {
                throw new IllegalStateException("Cubism model-image texture input carries an invalid model image.");
            }
            final String imageGuid = guidValue(callSites.modelImageGuid().invoke(modelImage), "model image");
            requireUniqueModelImageMembership(source, imageGuid, modelImage);
            return Optional.of(new ArtMeshTextureInput(
                    target,
                    modelId,
                    generation,
                    ArtMeshTextureInput.Kind.MODEL_IMAGE,
                    Optional.of(new ModelImageId(imageGuid)),
                    Optional.empty()));
        }
        if (callSites.textureInputTextureAtlasRegionClass().isInstance(current)) {
            final String atlasGuid = guidValue(callSites.textureAtlasGuid().invoke(current), "texture atlas region");
            requireUniqueAtlasMembership(source, atlasGuid);
            return Optional.of(new ArtMeshTextureInput(
                    target,
                    modelId,
                    generation,
                    ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                    Optional.empty(),
                    Optional.of(new TextureAtlasId(atlasGuid))));
        }
        throw new IllegalStateException("Cubism art mesh carries an unknown texture input type: "
                + current.getClass().getName());
    }

    /**
     * Offline decode oracle: the three private {@code CImageResource} decode
     * counters are pinned by the verification record but are only resolvable
     * where the host exposes them (the offline fixture publishes same-signature
     * public statics). Never invoked on the real host, where the fields remain
     * private and fail closed.
     */
    Map<String, Integer> decodeOracleSnapshot() {
        return Map.of(
                "loadedCount", (Integer) callSites.imageResourceLoadedCount().readStatic(),
                "loadedBytes", (Integer) callSites.imageResourceLoadedBytes().readStatic(),
                "byteDataBytes",
                        (Integer) callSites.imageResourceByteDataBytes().readStatic());
    }

    private Object resolveBoundDocument(final Object source, final Object model) {
        final Object app = callSites.appControllerInstanceStatic().invokeStatic();
        final Object document =
                app == null ? null : callSites.appControllerCurrentDocument().invoke(app);
        if (!callSites.modelingDocumentClass().isInstance(document)) {
            throw new IllegalStateException("The active Cubism document is not a modeling document.");
        }
        final Object activeSource = callSites.modelingDocumentModelSource().invoke(document);
        final Object activeModel = activeSource == null
                ? null
                : callSites.modelSourceCurrentInstance().invoke(activeSource);
        if (activeSource != source || activeModel != model) {
            throw new IllegalStateException("Cubism model reference is stale for the active Editor model generation.");
        }
        return document;
    }

    private VerifiedEditorAuthoringTransactionHost selfHost(
            final String identity, final Object source, final Object model, final long generation) {
        return new VerifiedEditorAuthoringTransactionHost(
                resolver,
                () -> new VerifiedEditorAuthoringTransactionHost.NativeBinding(
                        identity, generation, resolveBoundDocument(source, model), source, model),
                () -> generation,
                new EditorHistoryPort(() -> Optional.of(resolver), () -> generation));
    }

    private long generationOf(final String identity) {
        final int separator = identity.lastIndexOf(':');
        if (separator < 0 || separator == identity.length() - 1) {
            throw new IllegalStateException("Cubism model identity carries no generation.");
        }
        try {
            return Long.parseLong(identity.substring(separator + 1));
        } catch (NumberFormatException malformed) {
            throw new IllegalStateException("Cubism model identity carries no generation.", malformed);
        }
    }

    private String modelIdOf(final String identity) {
        final int separator = identity.lastIndexOf(':');
        if (separator < 0) return identity;
        final String head = identity.substring(0, separator);
        final int second = head.lastIndexOf(':');
        return second < 0 ? head : head.substring(second + 1);
    }

    private Object resolveArtMeshSource(final Object source, final ArtMeshId target) {
        Object match = null;
        for (final Object meshSource : list(ALL_ART_MESHES, source, "art mesh")) {
            if (!callSites.artMeshSourceClass().isInstance(meshSource)) {
                throw new IllegalStateException("Editor art mesh collection contains an invalid value.");
            }
            final Object id = callSites.parameterControllableSourceId().invoke(meshSource);
            final Object text = callSites.idValue().invoke(id);
            if (target.value().equals(text)) {
                if (match != null) {
                    throw new IllegalStateException(
                            "Cubism art mesh id resolves to multiple sources: " + target.value());
                }
                match = meshSource;
            }
        }
        if (match == null) {
            throw new NoSuchElementException("Cubism art mesh is absent: " + target.value());
        }
        return match;
    }

    private Object requireBindableTarget(final Object meshSource) {
        if (Boolean.TRUE.equals(
                callSites.parameterControllableSourceLockedInHierarchy().invoke(meshSource))) {
            throw new IllegalStateException("Cubism art mesh is locked in its hierarchy.");
        }
        final Object parents =
                callSites.parameterControllableSourceAllParentDeformers().invoke(meshSource);
        if (parents instanceof Iterable<?> deformers && deformers.iterator().hasNext()) {
            throw new IllegalStateException("Cubism art mesh sits under a deformer.");
        }
        final Object extensions =
                callSites.parameterControllableSourceExtensions().invoke(meshSource);
        if (!(extensions instanceof List<?> extensionList)) {
            throw new IllegalStateException("Editor extension collection is unavailable.");
        }
        final Object textureInput =
                callSites.artMeshSourceTextureInputExtension().invoke(meshSource);
        boolean seenEditable = false;
        boolean seenTexture = false;
        for (final Object extension : extensionList) {
            if (extension != null && extension == textureInput && !seenTexture) {
                seenTexture = true;
            } else if (!seenEditable
                    && extension != null
                    && callSites.editableMeshExtensionClass().isInstance(extension)
                    && callSites.editableMeshExtensionOwner().invoke(extension) == meshSource
                    && Boolean.FALSE.equals(
                            callSites.editableMeshExtensionLocked().invoke(extension))) {
                seenEditable = true;
            } else {
                throw new IllegalStateException("Cubism art mesh carries a foreign or locked extension.");
            }
        }
        if (textureInput != null && !seenTexture) {
            throw new IllegalStateException("Cubism texture-input extension is detached.");
        }
        return textureInput;
    }

    private void admit(final Object edit, final Object undoable) {
        final Object accepted = callSites.undoAdd().invoke(edit, undoable, Boolean.TRUE);
        if (!(accepted instanceof Boolean admitted) || !admitted) {
            throw new IllegalStateException("Cubism rejected the model image Undo entry.");
        }
    }

    private EditorUndoContribution registrationContribution(
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final String operationId,
            final Object source,
            final RegistrationMembers members) {
        final Object textureManager = textureManager(source);
        final Object[] undoables = new Object[3];
        return new EditorUndoContribution(
                operationId,
                binding.modelIdentity() + ":model-image:" + members.modelImageGuidValue,
                "Turboism: Register Model Image",
                (edit, transactionLabel) -> {
                    if (members.ownsGroup) {
                        undoables[0] = callSites
                                .newUndoAddRemoveRawImageWrapperCreate()
                                .construct(source, members.wrapper, -1, true);
                        admit(edit, undoables[0]);
                        undoables[1] = callSites
                                .newUndoAddRemoveModelImageGroupCreate()
                                .construct(source, members.group, -1, true);
                        admit(edit, undoables[1]);
                    }
                    undoables[2] = callSites
                            .newUndoAddRemoveModelImageCreate()
                            .construct(members.group, members.modelImage, -1, true);
                    admit(edit, undoables[2]);
                },
                () -> {
                    if (members.ownsGroup) {
                        callSites.textureAtlasUndoForceRedo().invoke(undoables[0]);
                        callSites.textureAtlasUndoForceRedo().invoke(undoables[1]);
                    }
                    callSites.textureAtlasUndoForceRedo().invoke(undoables[2]);
                },
                () -> members.registered(textureManager),
                () -> members.unregister(textureManager, undoables),
                () -> members.unregistered(textureManager),
                EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.PROJECT_PALETTE,
                        EditorRefreshRequirement.MARK_DIRTY,
                        EditorRefreshRequirement.CANVAS),
                members.registrationDetail(binding.pluginId(), operationId));
    }

    private EditorUndoContribution bindingContribution(
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final String operationId,
            final Object meshSource,
            final Object modelImage,
            final BindingMembers members) {
        final Object[] undoables = new Object[3];
        final Object uuUndo = callSites.uuUndoInstance().readStatic();
        return new EditorUndoContribution(
                operationId,
                binding.modelIdentity() + ":art-mesh:" + members.meshId,
                "Turboism: Bind Model Image",
                (edit, transactionLabel) -> {
                    undoables[0] = callSites
                            .newUndoAddRemoveExtensionCreate()
                            .construct(meshSource, members.extension, -1, true);
                    admit(edit, undoables[0]);
                    undoables[1] = callSites
                            .uuUndoLocalSimpleCreate()
                            .invoke(
                                    uuUndo,
                                    transactionLabel,
                                    Boolean.FALSE,
                                    resolver.createFunctionalArgumentProxy(UU_UNDO_CREATE, 2, ignored -> {
                                        callSites.artMeshSourceSetTexture().invoke(meshSource, members.newTexture());
                                        return null;
                                    }),
                                    resolver.createFunctionalArgumentProxy(UU_UNDO_CREATE, 3, ignored -> {
                                        callSites.artMeshSourceSetTexture().invoke(meshSource, members.oldTexture);
                                        return null;
                                    }),
                                    null);
                    admit(edit, undoables[1]);
                    undoables[2] = callSites
                            .uuUndoLocalSimpleCreate()
                            .invoke(
                                    uuUndo,
                                    transactionLabel,
                                    Boolean.FALSE,
                                    resolver.createFunctionalArgumentProxy(UU_UNDO_CREATE, 2, ignored -> {
                                        callSites
                                                .artMeshSourceSetTextureState()
                                                .invoke(meshSource, members.modelImageState);
                                        return null;
                                    }),
                                    resolver.createFunctionalArgumentProxy(UU_UNDO_CREATE, 3, ignored -> {
                                        callSites.artMeshSourceSetTextureState().invoke(meshSource, members.oldState);
                                        return null;
                                    }),
                                    null);
                    admit(edit, undoables[2]);
                },
                () -> {
                    callSites.textureAtlasUndoForceRedo().invoke(undoables[0]);
                    members.publish(meshSource);
                },
                () -> members.bound(meshSource),
                () -> members.unbind(meshSource, undoables[0]),
                () -> members.unbound(meshSource),
                EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.MARK_DIRTY,
                        EditorRefreshRequirement.CANVAS),
                members.bindingDetail(binding.pluginId(), operationId));
    }

    private static final int PREFETCH_LIMIT = 4;
    private static final String DECODE_THREAD = "turboism-image-registration";
    private static final String DECODE_FAILED = "Image preparation failed";
    private PredecodeQueue predecode;

    /** Only the editor thread owns the queue. Workers receive immutable PNG grants. */
    void withImageGroup(
            final String groupName, String identity, Object model, List<AuthorizedImageContent> images, Runnable work) {
        requireRegisterBindAuthorization();
        modelGuard.requireCurrent(identity, model);
        if (!EditorHostThread.isCurrent()
                || authoringCoordinator == null
                || !authoringCoordinator.ambientScopeActive()) {
            work.run();
            return;
        }
        final var previous = predecode;
        try (var queue = new PredecodeQueue(groupName, model, images)) {
            predecode = queue;
            predecode.fill();
            work.run();
        } finally {
            predecode = previous;
        }
    }

    private final class PredecodeQueue implements AutoCloseable {
        private final EditorImageLayers layers = imageLayersBinder.apply(resolver);
        private final String groupName;
        private final Object model;
        private RegistrationMembers first;
        private final java.util.Set<AuthorizedImageContent> grants;
        private final java.util.Iterator<AuthorizedImageContent> pending;
        private final Map<AuthorizedImageContent, Future<PreparedPng>> resources = new java.util.IdentityHashMap<>();
        private final java.util.concurrent.ExecutorService workers;

        PredecodeQueue(String groupName, Object model, List<AuthorizedImageContent> images) {
            this.groupName = Objects.requireNonNull(groupName);
            this.model = model;
            grants = java.util.Set.copyOf(images);
            pending = List.copyOf(images).iterator();
            final int parallelism =
                    Math.min(PREFETCH_LIMIT, Runtime.getRuntime().availableProcessors());
            workers =
                    RuntimeThreads.fixedLane(parallelism, PREFETCH_LIMIT, RuntimeThreads.daemonThreads(DECODE_THREAD));
        }

        void fill() {
            while (resources.size() < PREFETCH_LIMIT && pending.hasNext()) {
                final var image = pending.next();
                if (image.consumed() || resources.containsKey(image)) continue;
                resources.put(image, workers.submit(() -> ImageDecodeBridge.preparePng(image.copyBytes())));
            }
        }

        PreparedPng take(AuthorizedImageContent image) {
            final var task = resources.remove(image);
            if (task == null) return null;
            try {
                final var resource = task.get();
                fill();
                return resource;
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(DECODE_FAILED, interrupted);
            } catch (ExecutionException failure) {
                final var cause = failure.getCause();
                if (cause instanceof Error error) throw error;
                if (cause instanceof RuntimeException runtime) throw runtime;
                throw new IllegalStateException(DECODE_FAILED, cause);
            }
        }

        @Override
        public void close() {
            workers.shutdownNow();
        }
    }

    private Object decodeResource(final AuthorizedImageContent image) {
        final Object colorType = callSites.imageColorTypeIntArgb().readStatic();
        final Object resource =
                callSites.newImageResourceCreate().construct(image.copyBytes(), colorType, Boolean.TRUE);
        final var prepared = predecode == null ? null : predecode.take(image);
        final Object decoded = prepared == null
                ? callSites.imageResourceImage().invoke(resource)
                : prepared.during(() -> callSites.imageResourceImage().invoke(resource));
        if (decoded == null) {
            throw new IllegalStateException("Cubism image decode produced no image.");
        }
        final int width = dimension(resource, IMAGE_RESOURCE_WIDTH, "registered image");
        final int height = dimension(resource, IMAGE_RESOURCE_HEIGHT, "registered image");
        if (width != image.width() || height != image.height()) {
            throw new IllegalStateException(
                    "Decoded image dimensions must match declared " + image.width() + "x" + image.height() + ".");
        }
        return resource;
    }

    private RegistrationMembers buildRegistration(
            final Object source, final Object model, final AuthorizedImageContent image) {
        final Object resource = decodeResource(image);
        final String name = image.sourceDescription();
        final var batch = predecode != null
                        && predecode.layers != null
                        && predecode.model == model
                        && predecode.grants.contains(image)
                ? predecode
                : null;
        final var first = batch == null ? null : batch.first;
        final String folder = batch == null ? name : batch.groupName;
        final Object page = callSites.newLayeredImageCreate().construct(resource, null, folder, name);
        if (first != null) batch.layers.append(resolver, first.layered, page);
        final Object layered = first == null ? page : first.layered;
        final Object layeredGuid = first == null ? callSites.layeredImageGuid().invoke(layered) : first.layeredGuid;
        final Object wrapper = first == null
                ? callSites.newLayeredImageWrapperCreate().construct(layered, -1L, -1L, Boolean.FALSE)
                : first.wrapper;
        final Object group =
                first == null ? callSites.newModelImageGroupCreate().construct(folder) : first.group;
        if (first == null) callSites.modelImageGroupAddLinkedLayeredImage().invoke(group, layeredGuid);
        final Object modelImageGuid = callSites.newModelImageGuidCreate().construct();
        final Object modelImage = callSites.newModelImageCreate().construct(source, name, modelImageGuid);
        wireModelImageFilters(modelImage, resource);
        claimCurrentImage(modelImage, layeredGuid);
        final Object linked = callSites.modelImageLinkedRawImageGuids().invoke(modelImage);
        if (!(linked instanceof List<?>)) {
            throw new IllegalStateException("Editor linked-raw-image collection is unavailable.");
        }
        // Verified host linked-GUID collection is mutated as List<Object>.
        @SuppressWarnings("unchecked")
        final List<Object> linkedGuids = (List<Object>) linked;
        linkedGuids.add(layeredGuid);
        final var registration = new RegistrationMembers(
                first == null,
                layered,
                layeredGuid,
                wrapper,
                group,
                modelImage,
                guidValue(layeredGuid, "raw image"),
                guidValue(modelImageGuid, "model image"));
        if (batch != null && first == null) batch.first = registration;
        return registration;
    }

    private static final String GROUP_CREATE = "cubism.editor-model.model-image-group.create";

    private void wireModelImageFilters(final Object modelImage, final Object resource) {
        final Object companion = callSites.modelImageFilterEnvCompanion().readStatic();
        final Object imageOutput = callSites.modelImageFilterEnvOutputImage().invoke(companion);
        final Object transformOutput =
                callSites.modelImageFilterEnvOutputTransform().invoke(companion);
        final Object filter = callSites.modelImageInputFilter().invoke(modelImage);
        final Object imageValue = callSites
                .newFilterValueCreate()
                .construct("Image", callSites.filterValueId().invoke(imageOutput), null);
        final Object imageInstance = callSites
                .filterSetAddFilter()
                .invoke(filter, callSites.newEmptyFilterCreate().construct(imageValue), null);
        callSites
                .filterInstanceSetInput()
                .invoke(
                        imageInstance,
                        imageValue,
                        callSites.newConstValueConnectorCreate().construct(resource));
        callSites.filterSetConnectEnvOutput().invoke(filter, imageInstance, imageValue, imageOutput);
        final Object transformValue = callSites
                .newFilterValueCreate()
                .construct("Transform", callSites.filterValueId().invoke(transformOutput), null);
        final Object transformInstance = callSites
                .filterSetAddFilter()
                .invoke(filter, callSites.newEmptyFilterCreate().construct(transformValue), null);
        callSites
                .filterInstanceSetInput()
                .invoke(
                        transformInstance,
                        transformValue,
                        callSites
                                .newConstValueConnectorCreate()
                                .construct(callSites.newCaffineCreate().construct()));
        callSites.filterSetConnectEnvOutput().invoke(filter, transformInstance, transformValue, transformOutput);
        callSites
                .filterSetVerify()
                .invoke(
                        filter,
                        Boolean.TRUE,
                        callSites.newVerifyCollectorCreate().construct());
    }

    private void claimCurrentImage(final Object modelImage, final Object layeredGuid) {
        final Object env = callSites.modelImageInputFilterEnv().invoke(modelImage);
        callSites.modelImageFilterEnvSetCurrentImageGuid().invoke(env, layeredGuid);
        if (!Boolean.TRUE.equals(
                        callSites.modelImageFilterEnvHasCurrentImageGuid().invoke(env))
                || !guidValue(layeredGuid, "raw image")
                        .equals(guidValue(
                                callSites.modelImageFilterEnvCurrentImageGuid().invoke(env), "raw image"))) {
            throw new IllegalStateException("Cubism model image did not retain its source image identity.");
        }
    }

    private Object findModelImage(final Object source, final ModelImageId id) {
        for (final Object image : list(ALL_MODEL_IMAGES, textureManager(source), "model image")) {
            if (!callSites.modelImageClass().isInstance(image)) {
                throw new IllegalStateException("Editor model image collection contains an invalid value.");
            }
            final Object guid = callSites.modelImageGuid().invoke(image);
            if (guidValue(guid, "model image").equals(id.value())) {
                return image;
            }
        }
        throw new NoSuchElementException("Cubism model image is absent: " + id.value());
    }

    private String linkedRawImageId(final Object modelImage) {
        final Object linked = callSites.modelImageLinkedRawImageGuids().invoke(modelImage);
        if (!(linked instanceof List<?> guids) || guids.isEmpty()) {
            throw new IllegalStateException("Cubism model image is not linked to a raw image.");
        }
        return guidValue(guids.get(0), "raw image");
    }

    private void requireUniqueModelImageMembership(
            final Object source, final String imageGuid, final Object boundImage) {
        Object unique = null;
        int matches = 0;
        for (final Object image : list(ALL_MODEL_IMAGES, textureManager(source), "model image")) {
            if (!callSites.modelImageClass().isInstance(image)) {
                throw new IllegalStateException("Editor model image collection contains an invalid value.");
            }
            if (guidValue(callSites.modelImageGuid().invoke(image), "model image")
                    .equals(imageGuid)) {
                unique = image;
                matches++;
            }
        }
        if (matches != 1 || unique != boundImage) {
            throw new IllegalStateException(
                    "Cubism texture input references a model image outside the active model's manager.");
        }
    }

    private void requireUniqueAtlasMembership(final Object source, final String atlasGuid) {
        int matches = 0;
        for (final Object atlas : list(TEXTURE_ATLASES, textureManager(source), "texture atlas")) {
            if (!callSites.textureAtlasClass().isInstance(atlas)) {
                throw new IllegalStateException("Editor texture atlas collection contains an invalid value.");
            }
            final Object guid = callSites.textureAtlasGuid_method().invoke(atlas);
            if (guidValue(guid, "texture atlas").equals(atlasGuid)) {
                matches++;
            }
        }
        if (matches != 1) {
            throw new IllegalStateException(
                    "Cubism texture input references a texture atlas outside the active model's manager.");
        }
    }

    private Object boundModelImage(final Object extension) {
        final Object current = callSites.textureInputExtensionCurrentInput().invoke(extension);
        if (current == null || !callSites.textureInputModelImageClass().isInstance(current)) {
            return null;
        }
        return callSites.textureInputModelImageModelImage().invoke(current);
    }

    private BindingMembers buildBinding(final Object meshSource, final Object modelImage, final ArtMeshId target) {
        final Object extension = callSites.newTextureInputExtensionCreate().construct(meshSource);
        final Object input = callSites.newTextureInputModelImageCreate().construct(extension, modelImage);
        callSites.textureInputExtensionAddInput().invoke(extension, input);
        callSites.textureInputExtensionSetCurrentInput().invoke(extension, input);
        return new BindingMembers(
                target.value(),
                extension,
                input,
                modelImage,
                callSites.artMeshSourceTexture().invoke(meshSource),
                callSites.artMeshSourceTextureState().invoke(meshSource),
                callSites.textureStateModelImage().readStatic());
    }

    private <T> T participateOrExecute(
            final EditorAuthoringTransactionCoordinator active,
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final String label,
            final Supplier<T> work) {
        // mutate validates the binding on every contribution. Exceptions propagate to
        // the owning root; only that root can commit or restore the complete import.
        if (active.ambientScopeActive()) return work.get();
        return requireCommitted(active.execute(binding, AuthoringTransactionOptions.of(label), work::get), label);
    }

    private ModelImageBinding handle(
            final String identity,
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final String rawImageGuidValue,
            final String modelImageGuidValue,
            final ArtMeshId target) {
        return new ModelImageBinding(
                binding.pluginId(),
                new ModelId(modelIdOf(identity)),
                binding.modelGeneration(),
                new RawImageId(rawImageGuidValue),
                new ModelImageId(modelImageGuidValue),
                Optional.of(target));
    }

    private <T> T requireCommitted(final AuthoringTransactionResult<T> result, final String operation) {
        if (!result.successful()) {
            throw new IllegalStateException("Cubism " + operation + " transaction failed: " + result.outcome()
                    + result.diagnosticId().map(id -> " [" + id + "]").orElse(""));
        }
        return result.value().orElseThrow();
    }

    private Object requireRebindableExtension(final Object meshSource) {
        if (Boolean.TRUE.equals(
                callSites.parameterControllableSourceLockedInHierarchy().invoke(meshSource))) {
            throw new IllegalStateException("Cubism art mesh is locked in its hierarchy.");
        }
        final Object extension = callSites.artMeshSourceTextureInputExtension().invoke(meshSource);
        if (extension == null) {
            throw new IllegalStateException("Cubism art mesh does not carry a texture-input extension.");
        }
        if (!callSites.textureInputExtensionClass().isInstance(extension)) {
            throw new IllegalStateException("Cubism art mesh carries an invalid texture-input extension.");
        }
        return extension;
    }

    private Object findUniqueModelImage(final Object source, final ModelImageId id) {
        Object match = null;
        int matches = 0;
        for (final Object image : list(ALL_MODEL_IMAGES, textureManager(source), "model image")) {
            if (!callSites.modelImageClass().isInstance(image)) {
                throw new IllegalStateException("Editor model image collection contains an invalid value.");
            }
            if (guidValue(callSites.modelImageGuid().invoke(image), "model image")
                    .equals(id.value())) {
                match = image;
                matches++;
            }
        }
        if (matches == 0) {
            throw new NoSuchElementException("Cubism model image is absent: " + id.value());
        }
        if (matches > 1) {
            throw new IllegalStateException("Cubism model image id resolves to multiple entries: " + id.value());
        }
        return match;
    }

    private Object findUniqueTextureAtlas(final Object source, final TextureAtlasId id) {
        Object match = null;
        int matches = 0;
        for (final Object atlas : list(TEXTURE_ATLASES, textureManager(source), "texture atlas")) {
            if (!callSites.textureAtlasClass().isInstance(atlas)) {
                throw new IllegalStateException("Editor texture atlas collection contains an invalid value.");
            }
            if (guidValue(callSites.textureAtlasGuid_method().invoke(atlas), "texture atlas")
                    .equals(id.value())) {
                match = atlas;
                matches++;
            }
        }
        if (matches == 0) {
            throw new NoSuchElementException("Cubism texture atlas is absent: " + id.value());
        }
        if (matches > 1) {
            throw new IllegalStateException("Cubism texture atlas id resolves to multiple entries: " + id.value());
        }
        return match;
    }

    private Object resolveOrCreateModelImageInput(
            final Object extension,
            final List<Object> existingInputs,
            final Object modelImage,
            final ModelImageId imageId) {
        final Object primary = callSites.textureInputExtensionModelImageInput().invoke(extension);
        if (matchesModelImageInput(primary, modelImage, imageId)) {
            return primary;
        }
        for (final Object candidate : existingInputs) {
            if (matchesModelImageInput(candidate, modelImage, imageId)) {
                return candidate;
            }
        }
        return callSites.newTextureInputModelImageCreate().construct(extension, modelImage);
    }

    private boolean matchesModelImageInput(
            final Object candidate, final Object modelImage, final ModelImageId imageId) {
        if (candidate == null || !callSites.textureInputModelImageClass().isInstance(candidate)) {
            return false;
        }
        final Object resolved = callSites.textureInputModelImageModelImage().invoke(candidate);
        if (resolved == modelImage) {
            return true;
        }
        final Object guid = callSites.textureInputModelImageModelImageGuid().invoke(candidate);
        return guid != null && imageId.value().equals(guidValue(guid, "model image texture input"));
    }

    private Object resolveOrCreateAtlasInput(
            final Object extension,
            final List<Object> existingInputs,
            final Object targetAtlas,
            final TextureAtlasId atlasId) {
        final Object primary =
                callSites.textureInputExtensionTextureAtlasInput().invoke(extension);
        if (matchesAtlasInput(primary, atlasId)) {
            return primary;
        }
        for (final Object candidate : existingInputs) {
            if (matchesAtlasInput(candidate, atlasId)) {
                return candidate;
            }
        }
        return callSites.newTextureInputTextureAtlasRegionCreate().construct(extension, targetAtlas);
    }

    private boolean matchesAtlasInput(final Object candidate, final TextureAtlasId atlasId) {
        if (candidate == null
                || !callSites.textureInputTextureAtlasRegionClass().isInstance(candidate)) {
            return false;
        }
        final Object guid = callSites.textureAtlasGuid().invoke(candidate);
        return guid != null && atlasId.value().equals(guidValue(guid, "texture atlas region"));
    }

    private ArtMeshTextureInputs executeRebind(
            final EditorAuthoringTransactionCoordinator active,
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final Object source,
            final ArtMeshId target,
            final Object meshSource,
            final Object extension,
            final List<Object> oldInputs,
            final Object targetInput,
            final Object targetState,
            final boolean syncSourceUvs,
            final boolean removePreviousInputs,
            final String transactionLabel,
            final String targetSummary) {
        final List<Object> inputsToRemove = removePreviousInputs
                ? oldInputs.stream().filter(input -> input != targetInput).toList()
                : List.of();
        final RebindMembers members = new RebindMembers(
                target.value(),
                extension,
                oldInputs,
                targetInput,
                inputsToRemove,
                callSites.textureInputExtensionCurrentInput().invoke(extension),
                callSites.artMeshSourceTexture().invoke(meshSource),
                callSites.artMeshSourceTextureState().invoke(meshSource),
                targetState,
                copyUvs(meshSource),
                syncSourceUvs,
                targetSummary);
        return participateOrExecute(active, binding, transactionLabel, () -> {
            active.mutate(
                    binding,
                    rebindContribution(
                            binding,
                            CubismOperation.REBIND_ARTMESH_TEXTURE_INPUT.id(),
                            meshSource,
                            transactionLabel,
                            members));
            return snapshotArtMeshTextureInputs(source, target, extension);
        });
    }

    private EditorUndoContribution rebindContribution(
            final EditorAuthoringTransactionCoordinator.Binding binding,
            final String operationId,
            final Object meshSource,
            final String label,
            final RebindMembers members) {
        final Object uuUndo = callSites.uuUndoInstance().readStatic();
        return new EditorUndoContribution(
                operationId,
                binding.modelIdentity() + ":art-mesh:" + members.meshId,
                label,
                (edit, transactionLabel) -> {
                    final Object undoable = callSites
                            .uuUndoLocalSimpleCreate()
                            .invoke(
                                    uuUndo,
                                    transactionLabel,
                                    Boolean.FALSE,
                                    resolver.createFunctionalArgumentProxy(UU_UNDO_CREATE, 2, ignored -> {
                                        members.applyForward(meshSource);
                                        return null;
                                    }),
                                    resolver.createFunctionalArgumentProxy(UU_UNDO_CREATE, 3, ignored -> {
                                        members.applyBackward(meshSource);
                                        return null;
                                    }),
                                    null);
                    admit(edit, undoable);
                },
                () -> members.applyForward(meshSource),
                () -> members.applied(meshSource),
                () -> members.applyBackward(meshSource),
                () -> members.reverted(meshSource),
                EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.MARK_DIRTY,
                        EditorRefreshRequirement.CANVAS),
                members.detail(binding.pluginId(), operationId));
    }

    private ArtMeshTextureInputs snapshotArtMeshTextureInputs(
            final Object source, final ArtMeshId target, final Object extension) {
        final Set<ModelImageId> modelImageIds = new HashSet<>();
        for (final Object image : list(ALL_MODEL_IMAGES, textureManager(source), "model image")) {
            if (callSites.modelImageClass().isInstance(image)) {
                modelImageIds.add(
                        new ModelImageId(guidValue(callSites.modelImageGuid().invoke(image), "model image")));
            }
        }
        final Set<String> atlasIds = new HashSet<>();
        for (final Object atlas : list(TEXTURE_ATLASES, textureManager(source), "texture atlas")) {
            if (callSites.textureAtlasClass().isInstance(atlas)) {
                atlasIds.add(guidValue(callSites.textureAtlasGuid_method().invoke(atlas), "texture atlas"));
            }
        }
        final List<?> inputs = list(EXTENSION_INPUTS, extension, "texture input");
        final List<TextureInputBinding> bindings = new ArrayList<>(inputs.size());
        final IdentityHashMap<Object, Integer> indices = new IdentityHashMap<>();
        for (int index = 0; index < inputs.size(); index++) {
            final Object input = inputs.get(index);
            indices.put(input, index);
            bindings.add(projectTextureInputBinding(input, modelImageIds, atlasIds));
        }
        final Object current = callSites.textureInputExtensionCurrentInput().invoke(extension);
        final OptionalInt currentIndex;
        if (current == null) {
            currentIndex = OptionalInt.empty();
        } else {
            final Integer index = indices.get(current);
            if (index == null) {
                throw new IllegalStateException("ArtMesh current texture input is not in its input list.");
            }
            currentIndex = OptionalInt.of(index);
        }
        return new ArtMeshTextureInputs(target, bindings, currentIndex);
    }

    private TextureInputBinding projectTextureInputBinding(
            final Object input, final Set<ModelImageId> modelImages, final Set<String> atlasIds) {
        if (input != null && callSites.textureInputModelImageClass().isInstance(input)) {
            final Object guid = callSites.textureInputModelImageModelImageGuid().invoke(input);
            if (guid == null) {
                return TextureInputBinding.modelImage(null, TextureInputBinding.ResolutionState.UNAVAILABLE);
            }
            final ModelImageId id = new ModelImageId(guidValue(guid, "model image texture input"));
            return TextureInputBinding.modelImage(
                    id,
                    modelImages.contains(id)
                            ? TextureInputBinding.ResolutionState.RESOLVED
                            : TextureInputBinding.ResolutionState.UNAVAILABLE);
        }
        if (input != null && callSites.textureInputTextureAtlasRegionClass().isInstance(input)) {
            final Object guid = callSites.textureAtlasGuid().invoke(input);
            if (guid == null) {
                return TextureInputBinding.atlas(null, TextureInputBinding.ResolutionState.UNAVAILABLE);
            }
            final TextureAtlasId id = new TextureAtlasId(guidValue(guid, "texture atlas region"));
            return TextureInputBinding.atlas(
                    id,
                    atlasIds.contains(id.value())
                            ? TextureInputBinding.ResolutionState.RESOLVED
                            : TextureInputBinding.ResolutionState.UNAVAILABLE);
        }
        return TextureInputBinding.unknown();
    }

    private float[] copyUvs(final Object meshSource) {
        final Object raw = callSites.artMeshSourceUvs().invoke(meshSource);
        if (raw == null) {
            return null;
        }
        if (!(raw instanceof float[] uvs)) {
            throw new IllegalStateException("Editor ArtMesh UV buffer is invalid.");
        }
        return uvs.clone();
    }

    private Object cachedImageTexture(final Object textureInput) {
        final Object param = callSites
                .cachedImageParamDefault()
                .invoke(callSites.cachedImageParamCompanion().readStatic());
        final Object cached = callSites.textureInputCachedImage().invoke(textureInput, param);
        return Objects.requireNonNull(callSites.cachedImageTexture().invoke(cached), "rebound texture");
    }

    private Object textureManager(final Object source) {
        final Object manager = callSites.modelSourceTextureManager().invoke(source);
        if (manager == null) {
            throw new IllegalStateException("Editor texture manager is unavailable.");
        }
        return manager;
    }

    private List<?> list(final String alias, final Object target, final String label) {
        final Object raw = callSites.methodByAlias(alias).invoke(target);
        if (!(raw instanceof List<?> values)) {
            throw new IllegalStateException("Editor " + label + " collection is unavailable.");
        }
        return values;
    }

    private String guidValue(final Object guid, final String label) {
        final Object raw = callSites.guidValue().invoke(guid);
        if (!(raw instanceof String value) || value.isBlank()) {
            throw new IllegalStateException("Editor " + label + " GUID is invalid.");
        }
        return value;
    }

    private int dimension(final Object image, final String alias, final String label) {
        final Object raw = callSites.methodByAlias(alias).invoke(image);
        if (!(raw instanceof Integer value) || value < 0) {
            throw new IllegalStateException("Editor " + label + " dimension is invalid.");
        }
        return value;
    }

    private final class RegistrationMembers {
        private final boolean ownsGroup;
        private final Object layered;
        private final Object layeredGuid;
        private final Object wrapper;
        private final Object group;
        private final Object modelImage;
        private final String rawImageGuidValue;
        private final String modelImageGuidValue;

        private RegistrationMembers(
                final boolean ownsGroup,
                final Object layered,
                final Object layeredGuid,
                final Object wrapper,
                final Object group,
                final Object modelImage,
                final String rawImageGuidValue,
                final String modelImageGuidValue) {
            this.ownsGroup = ownsGroup;
            this.layered = layered;
            this.layeredGuid = layeredGuid;
            this.wrapper = wrapper;
            this.group = group;
            this.modelImage = modelImage;
            this.rawImageGuidValue = rawImageGuidValue;
            this.modelImageGuidValue = modelImageGuidValue;
        }

        private boolean registered(final Object textureManager) {
            return list(RAW_IMAGES, textureManager, "raw image").contains(wrapper)
                    && list(MODEL_IMAGE_GROUPS, textureManager, "model image group")
                            .contains(group)
                    && list(GROUP_IMAGES, group, "model image").contains(modelImage)
                    && callSites.modelImageInputFilterEnv().invoke(modelImage) != null;
        }

        private void unregister(final Object textureManager, final Object[] undoables) {
            if (list(GROUP_IMAGES, group, "model image").contains(modelImage)) {
                callSites.undoExecuteUndo().invoke(undoables[2]);
            }
            if (!ownsGroup) return;
            if (list(MODEL_IMAGE_GROUPS, textureManager, "model image group").contains(group)) {
                callSites.undoExecuteUndo().invoke(undoables[1]);
            }
            if (list(RAW_IMAGES, textureManager, "raw image").contains(wrapper)) {
                callSites.undoExecuteUndo().invoke(undoables[0]);
            }
        }

        private boolean unregistered(final Object textureManager) {
            if (!ownsGroup) return !list(GROUP_IMAGES, group, "model image").contains(modelImage);
            return !list(RAW_IMAGES, textureManager, "raw image").contains(wrapper)
                    && !list(MODEL_IMAGE_GROUPS, textureManager, "model image group")
                            .contains(group)
                    && !list(GROUP_IMAGES, group, "model image").contains(modelImage);
        }

        private HistoryEntryDetail registrationDetail(final String pluginId, final String operationId) {
            return new HistoryEntryDetail(
                    "Register model image " + modelImageGuidValue,
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.turboism(pluginId, operationId),
                    List.of(
                            new HistoryTarget("RAW_IMAGE", Optional.of(rawImageGuidValue), Optional.empty()),
                            new HistoryTarget("MODEL_IMAGE", Optional.of(modelImageGuidValue), Optional.empty())),
                    List.of(
                            new HistoryChange(
                                    HistoryChange.Operation.ADD,
                                    Optional.of(0),
                                    Optional.of("rawImage"),
                                    Optional.empty(),
                                    Optional.of(rawImageGuidValue),
                                    new HistoryEditContext(
                                            HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of())),
                            new HistoryChange(
                                    HistoryChange.Operation.ADD,
                                    Optional.of(1),
                                    Optional.of("modelImage"),
                                    Optional.empty(),
                                    Optional.of(modelImageGuidValue),
                                    new HistoryEditContext(
                                            HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                    Optional.empty(),
                    Optional.empty());
        }
    }

    private final class BindingMembers {
        private final String meshId;
        private final Object extension;
        private final Object input;
        private final Object modelImage;
        private final Object oldTexture;
        private final Object oldState;
        private final Object modelImageState;
        private final Object[] texture = new Object[1];

        private BindingMembers(
                final String meshId,
                final Object extension,
                final Object input,
                final Object modelImage,
                final Object oldTexture,
                final Object oldState,
                final Object modelImageState) {
            this.meshId = meshId;
            this.extension = extension;
            this.input = input;
            this.modelImage = modelImage;
            this.oldTexture = oldTexture;
            this.oldState = oldState;
            this.modelImageState = modelImageState;
        }

        private Object newTexture() {
            return texture[0];
        }

        private void publish(final Object meshSource) {
            final Object param = callSites
                    .cachedImageParamDefault()
                    .invoke(callSites.cachedImageParamCompanion().readStatic());
            final Object cached = callSites.textureInputModelImageCachedImage().invoke(input, param);
            texture[0] = Objects.requireNonNull(callSites.cachedImageTexture().invoke(cached), "bound texture");
            callSites.artMeshSourceSetTexture().invoke(meshSource, texture[0]);
            callSites.artMeshSourceSetTextureState().invoke(meshSource, modelImageState);
        }

        private boolean bound(final Object meshSource) {
            final Object inputs = callSites.textureInputExtensionInputs().invoke(extension);
            if (!(inputs instanceof List<?> inputList)
                    || !inputList.contains(input)
                    || callSites.artMeshSourceTextureInputExtension().invoke(meshSource) != extension
                    || callSites.textureInputExtensionCurrentInput().invoke(extension) != input
                    || callSites.textureInputModelImageModelImage().invoke(input) != modelImage) {
                return false;
            }
            return callSites.artMeshSourceTexture().invoke(meshSource) == texture[0]
                    && callSites.artMeshSourceTextureState().invoke(meshSource) == modelImageState;
        }

        private void unbind(final Object meshSource, final Object extensionUndoable) {
            if (callSites.artMeshSourceTexture().invoke(meshSource) != oldTexture) {
                callSites.artMeshSourceSetTexture().invoke(meshSource, oldTexture);
            }
            if (callSites.artMeshSourceTextureState().invoke(meshSource) != oldState) {
                callSites.artMeshSourceSetTextureState().invoke(meshSource, oldState);
            }
            final Object extensions =
                    callSites.parameterControllableSourceExtensions().invoke(meshSource);
            if (extensions instanceof List<?> list && list.contains(extension)) {
                callSites.undoExecuteUndo().invoke(extensionUndoable);
            }
        }

        private boolean unbound(final Object meshSource) {
            final Object extensions =
                    callSites.parameterControllableSourceExtensions().invoke(meshSource);
            return extensions instanceof List<?> list
                    && !list.contains(extension)
                    && callSites.artMeshSourceTexture().invoke(meshSource) == oldTexture
                    && callSites.artMeshSourceTextureState().invoke(meshSource) == oldState;
        }

        private HistoryEntryDetail bindingDetail(final String pluginId, final String operationId) {
            return new HistoryEntryDetail(
                    "Bind model image to " + meshId,
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.turboism(pluginId, operationId),
                    List.of(new HistoryTarget("ART_MESH", Optional.of(meshId), Optional.empty())),
                    List.of(new HistoryChange(
                            HistoryChange.Operation.SET,
                            Optional.of(0),
                            Optional.of("textureInput"),
                            Optional.of("none"),
                            Optional.of("model-image"),
                            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                    Optional.empty(),
                    Optional.empty());
        }
    }

    private final class RebindMembers {
        private final String meshId;
        private final Object extension;
        private final List<Object> oldInputs;
        private final Object targetInput;
        private final List<Object> inputsToRemove;
        private final Object oldCurrent;
        private final Object oldTexture;
        private final Object oldState;
        private final Object targetState;
        private final float[] oldUvs;
        private final boolean syncSourceUvs;
        private final String targetSummary;
        private final Object[] newTexture = new Object[1];
        private final float[][] newUvs = new float[1][];

        private RebindMembers(
                final String meshId,
                final Object extension,
                final List<Object> oldInputs,
                final Object targetInput,
                final List<Object> inputsToRemove,
                final Object oldCurrent,
                final Object oldTexture,
                final Object oldState,
                final Object targetState,
                final float[] oldUvs,
                final boolean syncSourceUvs,
                final String targetSummary) {
            this.meshId = meshId;
            this.extension = extension;
            this.oldInputs = oldInputs;
            this.targetInput = targetInput;
            this.inputsToRemove = inputsToRemove;
            this.oldCurrent = oldCurrent;
            this.oldTexture = oldTexture;
            this.oldState = oldState;
            this.targetState = targetState;
            this.oldUvs = oldUvs;
            this.syncSourceUvs = syncSourceUvs;
            this.targetSummary = targetSummary;
        }

        private void applyForward(final Object meshSource) {
            if (!containsByIdentity(list(EXTENSION_INPUTS, extension, "texture input"), targetInput)) {
                callSites.textureInputExtensionAddInput().invoke(extension, targetInput);
            }
            for (final Object obsolete : inputsToRemove) {
                if (containsByIdentity(list(EXTENSION_INPUTS, extension, "texture input"), obsolete)) {
                    callSites.textureInputExtensionRemoveInput().invoke(extension, obsolete);
                }
            }
            callSites.textureInputExtensionSetCurrentInput().invoke(extension, targetInput);
            if (syncSourceUvs) {
                callSites.textureInputExtensionUpdateArtMeshSourceUvs().invoke(extension);
                Object updatedTexture = callSites.artMeshSourceTexture().invoke(meshSource);
                if (updatedTexture == null) {
                    updatedTexture = cachedImageTexture(targetInput);
                    callSites.artMeshSourceSetTexture().invoke(meshSource, updatedTexture);
                }
                newTexture[0] = updatedTexture;
                newUvs[0] = copyUvs(meshSource);
            } else {
                newTexture[0] = cachedImageTexture(targetInput);
                callSites.artMeshSourceSetTexture().invoke(meshSource, newTexture[0]);
            }
            callSites.artMeshSourceSetTextureState().invoke(meshSource, targetState);
        }

        private void applyBackward(final Object meshSource) {
            final List<Object> currentInputs = List.copyOf(list(EXTENSION_INPUTS, extension, "texture input"));
            for (final Object item : currentInputs) {
                callSites.textureInputExtensionRemoveInput().invoke(extension, item);
            }
            for (final Object original : oldInputs) {
                callSites.textureInputExtensionAddInput().invoke(extension, original);
            }
            callSites.textureInputExtensionSetCurrentInput().invoke(extension, oldCurrent);
            callSites.artMeshSourceSetTexture().invoke(meshSource, oldTexture);
            callSites.artMeshSourceSetTextureState().invoke(meshSource, oldState);
            if (oldUvs != null) {
                callSites.artMeshSourceSetUvs().invoke(meshSource, oldUvs.clone());
            }
        }

        private boolean applied(final Object meshSource) {
            final List<?> inputs = list(EXTENSION_INPUTS, extension, "texture input");
            if (!containsByIdentity(inputs, targetInput)) {
                return false;
            }
            for (final Object obsolete : inputsToRemove) {
                if (containsByIdentity(inputs, obsolete)) {
                    return false;
                }
            }
            if (callSites.textureInputExtensionCurrentInput().invoke(extension) != targetInput
                    || callSites.artMeshSourceTexture().invoke(meshSource) != newTexture[0]
                    || callSites.artMeshSourceTextureState().invoke(meshSource) != targetState) {
                return false;
            }
            if (syncSourceUvs && newUvs[0] != null) {
                return Arrays.equals(copyUvs(meshSource), newUvs[0]);
            }
            return true;
        }

        private boolean reverted(final Object meshSource) {
            final List<?> inputs = list(EXTENSION_INPUTS, extension, "texture input");
            if (inputs.size() != oldInputs.size()) {
                return false;
            }
            for (int i = 0; i < oldInputs.size(); i++) {
                if (inputs.get(i) != oldInputs.get(i)) {
                    return false;
                }
            }
            if (callSites.textureInputExtensionCurrentInput().invoke(extension) != oldCurrent
                    || callSites.artMeshSourceTexture().invoke(meshSource) != oldTexture
                    || callSites.artMeshSourceTextureState().invoke(meshSource) != oldState) {
                return false;
            }
            if (oldUvs != null) {
                return Arrays.equals(copyUvs(meshSource), oldUvs);
            }
            return true;
        }

        private boolean containsByIdentity(final List<?> list, final Object target) {
            for (final Object item : list) {
                if (item == target) {
                    return true;
                }
            }
            return false;
        }

        private HistoryEntryDetail detail(final String pluginId, final String operationId) {
            final String previousSummary = describeInputSummary(oldCurrent);
            return new HistoryEntryDetail(
                    "Rebind texture input on " + meshId + " to " + targetSummary,
                    HistoryAction.DetailLevel.FULL,
                    HistoryOrigin.turboism(pluginId, operationId),
                    List.of(new HistoryTarget("ART_MESH", Optional.of(meshId), Optional.empty())),
                    List.of(new HistoryChange(
                            HistoryChange.Operation.SET,
                            Optional.of(0),
                            Optional.of("textureInput"),
                            Optional.of(previousSummary),
                            Optional.of(targetSummary),
                            new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()))),
                    Optional.empty(),
                    Optional.empty());
        }

        private String describeInputSummary(final Object input) {
            if (input == null) {
                return "none";
            }
            if (callSites.textureInputModelImageClass().isInstance(input)) {
                final Object guid =
                        callSites.textureInputModelImageModelImageGuid().invoke(input);
                return guid == null ? "model-image:unknown" : "model-image:" + guidValue(guid, "model image");
            }
            if (callSites.textureInputTextureAtlasRegionClass().isInstance(input)) {
                final Object guid = callSites.textureAtlasGuid().invoke(input);
                return guid == null ? "texture-atlas:unknown" : "texture-atlas:" + guidValue(guid, "texture atlas");
            }
            return "unknown";
        }
    }

    void closeCallSites() {
        if (ownsCallSites) {
            callSites.close();
        }
    }
}
