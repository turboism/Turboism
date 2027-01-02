package dev.turboism.adapter.cubism.editor.texture;

import static dev.turboism.adapter.cubism.editor.texture.EditorTextureAccessSupport.SimpleModelImageEntry;
import static dev.turboism.adapter.cubism.editor.texture.EditorTextureAccessSupport.dimension;
import static dev.turboism.adapter.cubism.editor.texture.EditorTextureAccessSupport.findModelImageGuid;
import static dev.turboism.adapter.cubism.editor.texture.EditorTextureAccessSupport.guidValue;
import static dev.turboism.adapter.cubism.editor.texture.EditorTextureAccessSupport.handler;
import static dev.turboism.adapter.cubism.editor.texture.EditorTextureAccessSupport.list;
import static dev.turboism.adapter.cubism.editor.texture.EditorTextureAccessSupport.registerAppliedUndo;
import static dev.turboism.adapter.cubism.editor.texture.EditorTextureAccessSupport.runVetoedConfirmedLifecycle;
import static dev.turboism.adapter.cubism.editor.texture.EditorTextureAccessSupport.textureManager;
import static dev.turboism.adapter.cubism.editor.texture.EditorTextureAccessSupport.vetoOrThrow;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.texture.lifecycle.ModelImageLifecycleEvents;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorTextureSelectorContract;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import dev.turboism.sdk.cubism.model.ModelImageGroup;
import dev.turboism.sdk.cubism.model.RawTexture;
import dev.turboism.sdk.cubism.modeling.ModelImageLifecycleEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.BooleanSupplier;

/**
 * Reads and mutates CTextureManager document state (raw images, model image groups,
 * texture atlases) inside native Undo envelopes.
 */
final class EditorTextureLibraryAccess {

    private static final String RAW_IMAGES = "cubism.editor-model.texture-manager.raw-images";
    private static final String MODEL_IMAGE_GROUPS = "cubism.editor-model.texture-manager.model-image-groups";
    private static final String ALL_MODEL_IMAGES = "cubism.editor-model.texture-manager.all-model-images";
    private static final String TEXTURE_ATLASES = "cubism.editor-model.texture-manager.texture-atlases";
    private static final String ATLAS_LOCK_CACHED_IMAGE = "cubism.editor-model.texture-atlas.lock-cached-atlas-image";
    private static final String ATLAS_CACHED_IMAGE = "cubism.editor-model.texture-atlas.cached-atlas-image";
    private static final String MODEL_IMAGE_MEMO = "cubism.editor-model.model-image.memo";

    private static final String OPERATION_ID = "cubism.texture.write";
    private static final String UNDO_LISTENER_CLASS = "cubism.editor-model.undo-listener.class";

    private static final String ADD_TEXTURE_ATLAS = "cubism.editor-model.texture-handler.add-texture-atlas";
    private static final String REMOVE_TEXTURE_ATLAS = "cubism.editor-model.texture-handler.remove-texture-atlas";
    private static final String REMOVE_RAW_IMAGE = "cubism.editor-model.texture-handler.remove-raw-image";

    @FunctionalInterface
    private interface Operation {
        Object apply(Object edit);
    }

    private final VerifiedMemberResolver resolver;
    private final GeneratedEditorTextureCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorModelGuard modelGuard;
    private final EditorAuthoringWriter authoringWriter;
    private volatile TextureAtlasLifecycleEvents lifecycleEvents;
    private volatile ModelImageLifecycleEvents modelImageLifecycleEvents;

    EditorTextureLibraryAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringWriter authoringWriter) {
        this(resolver, modelGuard, authoringWriter, null);
    }

    EditorTextureLibraryAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringWriter authoringWriter,
            final GeneratedEditorTextureCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites =
                sharedCallSites != null ? sharedCallSites : GeneratedEditorTextureCallSites.bind(this.resolver);
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.authoringWriter = authoringWriter;
    }

    void bindLifecycleEvents(final TextureAtlasLifecycleEvents events) {
        this.lifecycleEvents = events;
    }

    void bindModelImageLifecycleEvents(final ModelImageLifecycleEvents events) {
        this.modelImageLifecycleEvents = events;
    }

    List<RawTexture> rawImages(final String identity, final Object source, final Object model) {
        modelGuard.requireCurrent(identity, model);
        final List<RawTexture> values = new ArrayList<>();
        for (Object wrapper : list(callSites, RAW_IMAGES, textureManager(callSites, source), "raw image")) {
            final Object image = callSites.layeredImageWrapperImage().invoke(wrapper);
            if (!callSites.layeredImageClass().isInstance(image)) {
                throw new IllegalStateException("Editor raw image collection contains an invalid value.");
            }
            final String id = guidValue(callSites, callSites.layeredImageGuid().invoke(image), "raw image");
            values.add(new SimpleRawTexture(
                    new RawImageId(id),
                    name(image, "cubism.editor-model.layered-image.name", "raw image"),
                    dimension(callSites, image, "cubism.editor-model.layered-image.width", "raw image"),
                    dimension(callSites, image, "cubism.editor-model.layered-image.height", "raw image")));
        }
        return List.copyOf(values);
    }

    List<ModelImageGroup> modelImageGroups(final String identity, final Object source, final Object model) {
        modelGuard.requireCurrent(identity, model);
        final boolean canReadModelImageMemo = resolver.authorizesFeature(
                EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                EditorTextureSelectorContract.READ_CAPABILITY_ID,
                Set.of(MODEL_IMAGE_MEMO));
        final List<ModelImageGroup> values = new ArrayList<>();
        for (Object group :
                list(callSites, MODEL_IMAGE_GROUPS, textureManager(callSites, source), "model image group")) {
            if (!callSites.modelImageGroupClass().isInstance(group)) {
                throw new IllegalStateException("Editor model image group collection contains an invalid value.");
            }
            final String groupName =
                    name(group, "cubism.editor-model.model-image-group.group-name", "model image group");
            final Object rawMemo = callSites.modelImageGroupMemo().invoke(group);
            final String memo = rawMemo instanceof String value ? value : "";
            final List<ModelImageEntry> images = new ArrayList<>();
            for (Object image : list(
                    callSites,
                    "cubism.editor-model.model-image-group.model-images",
                    group,
                    "model image group images")) {
                if (!callSites.modelImageClass().isInstance(image)) {
                    throw new IllegalStateException("Editor model image collection contains an invalid value.");
                }
                final String id =
                        guidValue(callSites, callSites.modelImageGuid().invoke(image), "model image");
                final Object rawImageMemo =
                        canReadModelImageMemo ? callSites.modelImageMemo().invoke(image) : null;
                final String imageMemo = rawImageMemo instanceof String value ? value : "";
                images.add(new SimpleModelImageEntry(
                        new ModelImageId(id),
                        name(image, "cubism.editor-model.model-image.name", "model image"),
                        dimension(callSites, image, "cubism.editor-model.model-image.width", "model image"),
                        dimension(callSites, image, "cubism.editor-model.model-image.height", "model image"),
                        imageMemo));
            }
            values.add(new SimpleModelImageGroup(groupName, memo, List.copyOf(images)));
        }
        return List.copyOf(values);
    }

    List<AtlasTexture> textureAtlases(final String identity, final Object source, final Object model) {
        modelGuard.requireCurrent(identity, model);
        final boolean canReadLockedCached = resolver.authorizesFeature(
                EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                EditorTextureSelectorContract.READ_CAPABILITY_ID,
                Set.of(ATLAS_LOCK_CACHED_IMAGE, ATLAS_CACHED_IMAGE));
        final List<AtlasTexture> values = new ArrayList<>();
        for (Object atlas : list(callSites, TEXTURE_ATLASES, textureManager(callSites, source), "texture atlas")) {
            if (!callSites.textureAtlasClass().isInstance(atlas)) {
                throw new IllegalStateException("Editor texture atlas collection contains an invalid value.");
            }
            final String id =
                    guidValue(callSites, callSites.textureAtlasGuid_method().invoke(atlas), "texture atlas");
            final String atlasName = name(atlas, "cubism.editor-model.texture-atlas.name", "texture atlas");
            final int width = dimension(callSites, atlas, "cubism.editor-model.texture-atlas.width", "texture atlas");
            final int height = dimension(callSites, atlas, "cubism.editor-model.texture-atlas.height", "texture atlas");
            final Object rawVersion = callSites.textureAtlasAtlasVersion().invoke(atlas);
            final int atlasVersion = rawVersion instanceof Integer value ? value : 0;
            final int modelImageCount = list(
                            callSites, "cubism.editor-model.texture-atlas.model-images", atlas, "texture atlas images")
                    .size();
            final boolean lockedCachedAtlas = canReadLockedCached
                    && Boolean.TRUE.equals(
                            callSites.textureAtlasLockCachedAtlasImage().invoke(atlas))
                    && callSites.textureAtlasCachedAtlasImage().invoke(atlas) != null;
            values.add(new SimpleAtlasTexture(
                    new TextureAtlasId(id),
                    atlasName,
                    width,
                    height,
                    atlasVersion,
                    modelImageCount,
                    lockedCachedAtlas));
        }
        return List.copyOf(values);
    }

    java.util.Optional<dev.turboism.sdk.cubism.model.TexturePixels> atlasPixels(
            final String identity, final Object source, final Object model, final TextureAtlasId id) {
        Objects.requireNonNull(id, "id");
        modelGuard.requireCurrent(identity, model);
        if (!resolver.authorizesFeature(
                dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract
                        .TEXTURE_PIXELS_CAPABILITY_ID,
                dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract.TEXTURE_PIXELS_ALIASES)) {
            return java.util.Optional.empty();
        }
        for (Object atlas : list(callSites, TEXTURE_ATLASES, textureManager(callSites, source), "texture atlas")) {
            if (!callSites.textureAtlasClass().isInstance(atlas)) {
                continue;
            }
            final String atlasId =
                    guidValue(callSites, callSites.textureAtlasGuid_method().invoke(atlas), "texture atlas");
            if (!id.value().equals(atlasId)) {
                continue;
            }
            return readAtlasPixels(atlas);
        }
        return java.util.Optional.empty();
    }

    private java.util.Optional<dev.turboism.sdk.cubism.model.TexturePixels> readAtlasPixels(final Object atlas) {
        try {
            final Object cachedResource = invokePublic(atlas, "getCachedAtlasImage");
            final var direct = EditorObjectReadCore.readImageResourcePixels(resolver, cachedResource);
            if (direct.isPresent()) {
                return direct;
            }
            final Object param = EditorObjectReadCore.defaultCachedImageParam(resolver);
            if (param != null) {
                final Object cached = invokePublic(atlas, "getCachedImage", param);
                final Object resource = EditorObjectReadCore.cachedImageResource(resolver, cached);
                return EditorObjectReadCore.readImageResourcePixels(resolver, resource);
            }
        } catch (RuntimeException unavailable) {
            return java.util.Optional.empty();
        }
        return java.util.Optional.empty();
    }

    private static Object invokePublic(final Object target, final String methodName, final Object... args) {
        try {
            for (java.lang.reflect.Method method : target.getClass().getMethods()) {
                if (!method.getName().equals(methodName) || method.getParameterCount() != args.length) {
                    continue;
                }
                return HostHandleBinder.invokeMethod(method, target, args);
            }
            return null;
        } catch (ReflectiveOperationException failure) {
            return null;
        }
    }

    void addModelImageGroup(final String identity, final Object source, final Object model, final String name) {
        EditorHostThread.dispatch("Cubism texture write", () -> {
            addModelImageGroupOnEdt(identity, source, model, name);
            return null;
        });
    }

    private void addModelImageGroupOnEdt(
            final String identity, final Object source, final Object model, final String name) {
        requireWriteAuthorization();
        final String value = Objects.requireNonNull(name, "name");
        if (value.strip().isEmpty()) throw new IllegalArgumentException("name must not be blank");
        modelGuard.requireCurrent(identity, model);
        final ModelImageLifecycleEvents.Context context = ModelImageLifecycleEvents.Context.of(
                        ModelImageLifecycleEvent.Operation.ADD_MODEL_IMAGE_GROUP, identity)
                .withGroupName(value);
        runVetoedConfirmedLifecycle(modelImageLifecycleEvents, context, "Add Model Image Group", () -> {
            final Object group = callSites.newModelImageGroupCreate().construct(value);
            final int index = list(
                            callSites, MODEL_IMAGE_GROUPS, textureManager(callSites, source), "model image group")
                    .size();
            envelope(
                    "Turboism: Add Model Image Group",
                    source,
                    edit -> callSites
                            .textureHandlerAddModelImageGroup()
                            .invoke(handler(callSites, source), group, index),
                    () -> list(callSites, MODEL_IMAGE_GROUPS, textureManager(callSites, source), "model image group")
                            .contains(group));
        });
    }

    void removeModelImage(final String identity, final Object source, final Object model, final ModelImageId id) {
        EditorHostThread.dispatch("Cubism texture write", () -> {
            removeModelImageOnEdt(identity, source, model, id);
            return null;
        });
    }

    private void removeModelImageOnEdt(
            final String identity, final Object source, final Object model, final ModelImageId id) {
        requireWriteAuthorization();
        Objects.requireNonNull(id, "id");
        modelGuard.requireCurrent(identity, model);
        final Object imageGuid = findModelImageGuid(callSites, source, id);
        final ModelImageLifecycleEvents.Context context = ModelImageLifecycleEvents.Context.of(
                        ModelImageLifecycleEvent.Operation.REMOVE_MODEL_IMAGE, identity)
                .withModelImageId(id);
        runVetoedConfirmedLifecycle(
                modelImageLifecycleEvents,
                context,
                "Remove Model Image",
                () -> envelope(
                        "Turboism: Remove Model Image",
                        source,
                        edit -> callSites
                                .textureHandlerRemoveModelImage()
                                .invoke(handler(callSites, source), imageGuid),
                        () -> !hasModelImage(source, id)));
    }

    TextureAtlasId addTextureAtlas(
            final String identity,
            final Object source,
            final Object model,
            final String name,
            final int widthPixels,
            final int heightPixels) {
        return EditorHostThread.dispatch(
                "Cubism texture write",
                () -> addTextureAtlasOnEdt(identity, source, model, name, widthPixels, heightPixels));
    }

    private TextureAtlasId addTextureAtlasOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final String name,
            final int widthPixels,
            final int heightPixels) {
        requireWriteAuthorization();
        final String value = Objects.requireNonNull(name, "name");
        if (value.strip().isEmpty()) throw new IllegalArgumentException("name must not be blank");
        if (widthPixels <= 0 || heightPixels <= 0) {
            throw new IllegalArgumentException("atlas dimensions must be positive");
        }
        modelGuard.requireCurrent(identity, model);
        final TextureAtlasLifecycleEvent.Operation operation = TextureAtlasLifecycleEvent.Operation.ADD_TEXTURE_ATLAS;
        vetoOrThrow(lifecycleEvents, operation, "Add Texture Atlas");
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    final TextureAtlasLifecycleEvents events = lifecycleEvents;
                    if (events != null) {
                        events.before(operation, Optional.empty());
                    }
                    boolean succeeded = false;
                    try {
                        final Object atlas =
                                callSites.newTextureAtlasCreate().construct(source, value, widthPixels, heightPixels);
                        final int index = list(
                                        callSites, TEXTURE_ATLASES, textureManager(callSites, source), "texture atlas")
                                .size();
                        envelope(
                                "Turboism: Add Texture Atlas",
                                source,
                                edit -> callSites
                                        .textureHandlerAddTextureAtlas()
                                        .invoke(handler(callSites, source), atlas, index),
                                () -> list(
                                                callSites,
                                                TEXTURE_ATLASES,
                                                textureManager(callSites, source),
                                                "texture atlas")
                                        .contains(atlas));
                        final Object guid = callSites.textureAtlasGuid_method().invoke(atlas);
                        final TextureAtlasId result = new TextureAtlasId(guidValue(callSites, guid, "texture atlas"));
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
                },
                ignored -> true);
    }

    void removeTextureAtlas(final String identity, final Object source, final Object model, final TextureAtlasId id) {
        EditorHostThread.dispatch("Cubism texture write", () -> {
            removeTextureAtlasOnEdt(identity, source, model, id);
            return null;
        });
    }

    private void removeTextureAtlasOnEdt(
            final String identity, final Object source, final Object model, final TextureAtlasId id) {
        requireWriteAuthorization();
        Objects.requireNonNull(id, "id");
        modelGuard.requireCurrent(identity, model);
        final Object atlas = findTextureAtlas(source, id);
        final TextureAtlasLifecycleEvent.Operation operation =
                TextureAtlasLifecycleEvent.Operation.REMOVE_TEXTURE_ATLAS;
        vetoOrThrow(lifecycleEvents, operation, "Remove Texture Atlas");
        dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
            final TextureAtlasLifecycleEvents events = lifecycleEvents;
            if (events != null) {
                events.before(operation, Optional.empty());
            }
            boolean succeeded = false;
            try {
                envelope(
                        "Turboism: Remove Texture Atlas",
                        source,
                        edit -> callSites.textureHandlerRemoveTextureAtlas().invoke(handler(callSites, source), atlas),
                        () -> !list(callSites, TEXTURE_ATLASES, textureManager(callSites, source), "texture atlas")
                                .contains(atlas));
                if (events != null) {
                    events.on(operation);
                }
                succeeded = true;
            } finally {
                if (events != null) {
                    events.after(operation, succeeded, Optional.empty());
                }
            }
        });
    }

    void removeRawImage(final String identity, final Object source, final Object model, final RawImageId id) {
        EditorHostThread.dispatch("Cubism texture write", () -> {
            removeRawImageOnEdt(identity, source, model, id);
            return null;
        });
    }

    private void removeRawImageOnEdt(
            final String identity, final Object source, final Object model, final RawImageId id) {
        requireWriteAuthorization();
        requireRawImageRemoval();
        Objects.requireNonNull(id, "id");
        modelGuard.requireCurrent(identity, model);
        final boolean legacy = legacyRawImageRemoval();
        final Object guid = findRawImageGuid(source, id);
        final ModelImageLifecycleEvents.Context context = ModelImageLifecycleEvents.Context.of(
                        ModelImageLifecycleEvent.Operation.REMOVE_RAW_IMAGE, identity)
                .withRawImageId(id);
        runVetoedConfirmedLifecycle(modelImageLifecycleEvents, context, "Remove Raw Image", () -> {
            if (legacy) {
                // Match the 5.3 handler's false branch: clear this raw image's layer inputs,
                // then remove only its raw-image entry. Never invoke the 5.2 dialog or layer purge.
                final List<Object> prepared = prepareRawImageRemoval5203(source, id);
                envelope(
                        "Turboism: Remove Raw Image",
                        source,
                        edit -> {
                            for (Object undoable : prepared) {
                                if (!Boolean.TRUE.equals(callSites.undoAdd().invoke(edit, undoable, Boolean.TRUE))) {
                                    throw new IllegalStateException("Cubism rejected the prepared texture Undo entry.");
                                }
                                callSites.textureUndoForceRedo().invoke(undoable);
                            }
                            return edit;
                        },
                        () -> !hasRawImage(source, id));
            } else {
                envelope(
                        "Turboism: Remove Raw Image",
                        source,
                        edit -> callSites
                                .textureHandlerRemoveRawImage()
                                .invoke(handler(callSites, source), guid, Boolean.FALSE),
                        () -> !hasRawImage(source, id));
            }
        });
    }

    private boolean writeAuthorized() {
        return resolver.authorizesFeature(
                EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                EditorTextureSelectorContract.WRITE_CAPABILITY_ID,
                EditorTextureSelectorContract.WRITE_REQUIRED_ALIASES);
    }

    private void requireWriteAuthorization() {
        if (!writeAuthorized()) {
            throw new UnsupportedOperationException(
                    "Texture-library writing is unavailable without its verified transaction contract.");
        }
    }

    private boolean legacyRawImageRemoval() {
        return !resolver.authorizesFeature(
                EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                EditorTextureSelectorContract.WRITE_CAPABILITY_ID,
                Set.of(REMOVE_RAW_IMAGE));
    }

    private void requireRawImageRemoval() {
        if (!resolver.authorizesFeature(
                EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                EditorTextureSelectorContract.WRITE_CAPABILITY_ID,
                legacyRawImageRemoval()
                        ? EditorTextureSelectorContract.REMOVE_RAW_IMAGE_5203_ALIASES
                        : EditorTextureSelectorContract.REMOVE_RAW_IMAGE_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Raw image removal is unavailable without its verified non-dialog native Undo route.");
        }
    }

    private void envelope(
            final String label, final Object source, final Operation operation, final BooleanSupplier verifyApplied) {
        EditorHostThread.requireHostThread("Cubism texture write");
        final Object app = callSites.appControllerInstanceStatic().invokeStatic();
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, label)
                .subject("texture:" + label)
                .refusalLabel(label)
                .admit((edit, transactionLabel) -> {
                    // Construct-and-redo: the operation applies against the supplied edit and returns
                    // the undoable; register it on the shared root exactly as the standalone envelope
                    // registers it on its own edit.
                    final Object undoable = operation.apply(edit);
                    if (undoable != edit) registerAppliedUndo(callSites, edit, undoable);
                    final Object listener = resolver.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
                        callSites.modelSourceUpdateInstances().invoke(source);
                        refresh(app);
                        return null;
                    });
                    callSites.undoAddListener().invoke(undoable, listener);
                })
                .mutate(() -> {})
                .verifyApplied(verifyApplied)
                .refresh(EnumSet.of(
                        EditorRefreshRequirement.MODEL_INSTANCES,
                        EditorRefreshRequirement.PART_PALETTE,
                        EditorRefreshRequirement.PROJECT_PALETTE,
                        EditorRefreshRequirement.CANVAS,
                        EditorRefreshRequirement.MARK_DIRTY))
                .build());
    }

    private boolean hasModelImage(final Object source, final ModelImageId id) {
        for (Object image : list(callSites, ALL_MODEL_IMAGES, textureManager(callSites, source), "model image")) {
            final Object guid = callSites.modelImageGuid().invoke(image);
            if (id.value().equals(guidValue(callSites, guid, "model image"))) {
                return true;
            }
        }
        return false;
    }

    private boolean hasRawImage(final Object source, final RawImageId id) {
        for (Object wrapper : list(callSites, RAW_IMAGES, textureManager(callSites, source), "raw image")) {
            final Object image = callSites.layeredImageWrapperImage().invoke(wrapper);
            final Object guid = callSites.layeredImageGuid().invoke(image);
            if (id.value().equals(guidValue(callSites, guid, "raw image"))) {
                return true;
            }
        }
        return false;
    }

    private void refresh(final Object app) {
        final Object completePack = callSites.appControllerCompletePack().invoke(app);
        callSites.completePackUpdatePartPalette().invoke(completePack, Boolean.TRUE);
        callSites.completePackUpdateProject().invoke(completePack);
        callSites.completePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
    }

    private List<Object> prepareRawImageRemoval5203(final Object source, final RawImageId id) {
        final Object guid = findRawImageGuid(source, id);
        Object rawImage = null;
        for (Object wrapper : list(callSites, RAW_IMAGES, textureManager(callSites, source), "raw image")) {
            final Object image = callSites.layeredImageWrapperImage().invoke(wrapper);
            if (guidValue(callSites, callSites.layeredImageGuid().invoke(image), "raw image")
                    .equals(id.value())) {
                rawImage = image;
                break;
            }
        }
        if (rawImage == null) throw new NoSuchElementException("Cubism raw image is absent: " + id.value());
        final List<Object> undoables = new ArrayList<>();
        final Set<Object> observed = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object image : list(callSites, ALL_MODEL_IMAGES, textureManager(callSites, source), "model image")) {
            final Object environment = callSites.modelImageInputFilterEnv().invoke(image);
            final Object inputs = callSites.modelImageFilterEnvLayerInputData().invoke(environment);
            if (inputs == null) throw new IllegalStateException("Model image layer-input map is unavailable.");
            if (!observed.add(inputs)) continue;
            final Object layers = callSites.layerSelectorMapGet().invoke(inputs, guid);
            if (layers == null) continue;
            if (!(layers instanceof List<?>)) throw new IllegalStateException("Invalid raw-image layer inputs.");
            undoables.add(callSites.newTextureUndoLayerInputCreate().construct(inputs, guid, null, Boolean.FALSE));
        }
        undoables.add(callSites.newTextureUndoRawImageCreate().construct(source, rawImage, -1, Boolean.FALSE));
        return List.copyOf(undoables);
    }

    private Object findTextureAtlas(final Object source, final TextureAtlasId id) {
        for (Object atlas : list(callSites, TEXTURE_ATLASES, textureManager(callSites, source), "texture atlas")) {
            if (!callSites.textureAtlasClass().isInstance(atlas)) {
                throw new IllegalStateException("Editor texture atlas collection contains an invalid value.");
            }
            final Object guid = callSites.textureAtlasGuid_method().invoke(atlas);
            if (guidValue(callSites, guid, "texture atlas").equals(id.value())) {
                return atlas;
            }
        }
        throw new NoSuchElementException("Cubism texture atlas is absent: " + id.value());
    }

    private Object findRawImageGuid(final Object source, final RawImageId id) {
        for (Object wrapper : list(callSites, RAW_IMAGES, textureManager(callSites, source), "raw image")) {
            final Object image = callSites.layeredImageWrapperImage().invoke(wrapper);
            if (!callSites.layeredImageClass().isInstance(image)) {
                throw new IllegalStateException("Editor raw image collection contains an invalid value.");
            }
            final Object guid = callSites.layeredImageGuid().invoke(image);
            if (guidValue(callSites, guid, "raw image").equals(id.value())) {
                return guid;
            }
        }
        throw new NoSuchElementException("Cubism raw image is absent: " + id.value());
    }

    private String name(final Object image, final String alias, final String label) {
        final Object raw = (switch (alias) {
                    case "cubism.editor-model.layered-image.name" -> callSites.layeredImageName();
                    case "cubism.editor-model.model-image-group.group-name" -> callSites.modelImageGroupGroupName();
                    case "cubism.editor-model.model-image.name" -> callSites.modelImageName();
                    case "cubism.editor-model.texture-atlas.name" -> callSites.textureAtlasName();
                    default -> throw new IllegalArgumentException("Unknown texture name alias: " + alias);
                })
                .invoke(image);
        if (!(raw instanceof String value) || value.isBlank()) {
            throw new IllegalStateException("Editor " + label + " name is invalid.");
        }
        return value;
    }

    private record SimpleRawTexture(RawImageId id, String name, int width, int height) implements RawTexture {}

    private record SimpleModelImageGroup(String groupName, String memo, List<ModelImageEntry> modelImages)
            implements ModelImageGroup {}

    private record SimpleAtlasTexture(
            TextureAtlasId id,
            String name,
            int width,
            int height,
            int atlasVersion,
            int modelImageCount,
            boolean lockedCachedAtlas)
            implements AtlasTexture {}

    void closeCallSites() {
        if (ownsCallSites) {
            callSites.close();
        }
    }
}
