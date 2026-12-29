package dev.turboism.adapter.cubism.editor.texture;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorTextureSelectorContract;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import dev.turboism.sdk.cubism.model.ModelImageGroup;
import dev.turboism.sdk.cubism.model.RawTexture;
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

    private static final String TEXTURE_MANAGER = "cubism.editor-model.model-source.texture-manager";
    private static final String RAW_IMAGES = "cubism.editor-model.texture-manager.raw-images";
    private static final String MODEL_IMAGE_GROUPS = "cubism.editor-model.texture-manager.model-image-groups";
    private static final String ALL_MODEL_IMAGES = "cubism.editor-model.texture-manager.all-model-images";
    private static final String TEXTURE_ATLASES = "cubism.editor-model.texture-manager.texture-atlases";
    private static final String HANDLER = "cubism.editor-model.texture-manager.handler";
    private static final String WRAPPER_IMAGE = "cubism.editor-model.layered-image-wrapper.image";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";
    private static final String ATLAS_LOCK_CACHED_IMAGE = "cubism.editor-model.texture-atlas.lock-cached-atlas-image";
    private static final String ATLAS_CACHED_IMAGE = "cubism.editor-model.texture-atlas.cached-atlas-image";
    private static final String MODEL_IMAGE_MEMO = "cubism.editor-model.model-image.memo";

    private static final String OPERATION_ID = "cubism.texture.write";
    private static final String APP_INSTANCE = "cubism.editor-model.app-controller.instance";
    private static final String UNDO_ADD = "cubism.editor-model.undo.add";
    private static final String UNDO_ADD_LISTENER = "cubism.editor-model.undo.add-listener";
    private static final String UNDO_REVERT = "cubism.editor-model.texture-undo.undo";
    private static final String UNDO_FORCE_REDO = "cubism.editor-model.texture-undo.force-redo";
    private static final String UNDO_LISTENER_CLASS = "cubism.editor-model.undo-listener.class";
    private static final String UPDATE_INSTANCES = "cubism.editor-model.model-source.update-instances";
    private static final String COMPLETE_PACK = "cubism.editor-model.app-controller.complete-pack";
    private static final String UPDATE_PART_PALETTE = "cubism.editor-model.complete-pack.update-part-palette";
    private static final String REPAINT_CANVAS = "cubism.editor-model.complete-pack.repaint-canvas";

    private static final String GROUP_CREATE = "cubism.editor-model.model-image-group.create";
    private static final String ATLAS_CREATE = "cubism.editor-model.texture-atlas.create";
    private static final String ADD_MODEL_IMAGE_GROUP = "cubism.editor-model.texture-handler.add-model-image-group";
    private static final String REMOVE_MODEL_IMAGE = "cubism.editor-model.texture-handler.remove-model-image";
    private static final String ADD_TEXTURE_ATLAS = "cubism.editor-model.texture-handler.add-texture-atlas";
    private static final String REMOVE_TEXTURE_ATLAS = "cubism.editor-model.texture-handler.remove-texture-atlas";
    private static final String REMOVE_RAW_IMAGE = "cubism.editor-model.texture-handler.remove-raw-image";

    @FunctionalInterface
    private interface Operation {
        Object apply(Object edit);
    }

    private final VerifiedMemberResolver resolver;
    private final EditorTextureCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorModelGuard modelGuard;
    private final EditorAuthoringWriter authoringWriter;
    private volatile TextureAtlasLifecycleEvents lifecycleEvents;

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
            final EditorTextureCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : EditorTextureCallSites.open(this.resolver);
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.authoringWriter = authoringWriter;
    }

    void bindLifecycleEvents(final TextureAtlasLifecycleEvents events) {
        this.lifecycleEvents = events;
    }

    List<RawTexture> rawImages(final String identity, final Object source, final Object model) {
        modelGuard.requireCurrent(identity, model);
        final List<RawTexture> values = new ArrayList<>();
        for (Object wrapper : list(RAW_IMAGES, textureManager(source), "raw image")) {
            final Object image = callSites.invoke(WRAPPER_IMAGE, wrapper);
            if (!callSites.isInstance("cubism.editor-model.layered-image.class", image)) {
                throw new IllegalStateException("Editor raw image collection contains an invalid value.");
            }
            final String id = guidValue(callSites.invoke("cubism.editor-model.layered-image.guid", image), "raw image");
            values.add(new SimpleRawTexture(
                    new RawImageId(id),
                    name(image, "cubism.editor-model.layered-image.name", "raw image"),
                    dimension(image, "cubism.editor-model.layered-image.width", "raw image"),
                    dimension(image, "cubism.editor-model.layered-image.height", "raw image")));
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
        for (Object group : list(MODEL_IMAGE_GROUPS, textureManager(source), "model image group")) {
            if (!callSites.isInstance("cubism.editor-model.model-image-group.class", group)) {
                throw new IllegalStateException("Editor model image group collection contains an invalid value.");
            }
            final String groupName =
                    name(group, "cubism.editor-model.model-image-group.group-name", "model image group");
            final Object rawMemo = callSites.invoke("cubism.editor-model.model-image-group.memo", group);
            final String memo = rawMemo instanceof String value ? value : "";
            final List<ModelImageEntry> images = new ArrayList<>();
            for (Object image :
                    list("cubism.editor-model.model-image-group.model-images", group, "model image group images")) {
                if (!callSites.isInstance("cubism.editor-model.model-image.class", image)) {
                    throw new IllegalStateException("Editor model image collection contains an invalid value.");
                }
                final String id =
                        guidValue(callSites.invoke("cubism.editor-model.model-image.guid", image), "model image");
                final Object rawImageMemo = canReadModelImageMemo ? callSites.invoke(MODEL_IMAGE_MEMO, image) : null;
                final String imageMemo = rawImageMemo instanceof String value ? value : "";
                images.add(new SimpleModelImageEntry(
                        new ModelImageId(id),
                        name(image, "cubism.editor-model.model-image.name", "model image"),
                        dimension(image, "cubism.editor-model.model-image.width", "model image"),
                        dimension(image, "cubism.editor-model.model-image.height", "model image"),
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
        for (Object atlas : list(TEXTURE_ATLASES, textureManager(source), "texture atlas")) {
            if (!callSites.isInstance("cubism.editor-model.texture-atlas.class", atlas)) {
                throw new IllegalStateException("Editor texture atlas collection contains an invalid value.");
            }
            final String id =
                    guidValue(callSites.invoke("cubism.editor-model.texture-atlas.guid", atlas), "texture atlas");
            final String atlasName = name(atlas, "cubism.editor-model.texture-atlas.name", "texture atlas");
            final int width = dimension(atlas, "cubism.editor-model.texture-atlas.width", "texture atlas");
            final int height = dimension(atlas, "cubism.editor-model.texture-atlas.height", "texture atlas");
            final Object rawVersion = callSites.invoke("cubism.editor-model.texture-atlas.atlas-version", atlas);
            final int atlasVersion = rawVersion instanceof Integer value ? value : 0;
            final int modelImageCount = list(
                            "cubism.editor-model.texture-atlas.model-images", atlas, "texture atlas images")
                    .size();
            final boolean lockedCachedAtlas = canReadLockedCached
                    && Boolean.TRUE.equals(callSites.invoke(ATLAS_LOCK_CACHED_IMAGE, atlas))
                    && callSites.invoke(ATLAS_CACHED_IMAGE, atlas) != null;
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
        for (Object atlas : list(TEXTURE_ATLASES, textureManager(source), "texture atlas")) {
            if (!callSites.isInstance("cubism.editor-model.texture-atlas.class", atlas)) {
                continue;
            }
            final String atlasId =
                    guidValue(callSites.invoke("cubism.editor-model.texture-atlas.guid", atlas), "texture atlas");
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
        final Object group = callSites.construct(GROUP_CREATE, value);
        final int index = list(MODEL_IMAGE_GROUPS, textureManager(source), "model image group")
                .size();
        envelope(
                "Turboism: Add Model Image Group",
                source,
                edit -> callSites.invoke(ADD_MODEL_IMAGE_GROUP, handler(source), group, index),
                () -> list(MODEL_IMAGE_GROUPS, textureManager(source), "model image group")
                        .contains(group));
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
        final Object imageGuid = findModelImageGuid(source, id);
        envelope(
                "Turboism: Remove Model Image",
                source,
                edit -> callSites.invoke(REMOVE_MODEL_IMAGE, handler(source), imageGuid),
                () -> !hasModelImage(source, id));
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
        vetoOrThrow(operation, "Add Texture Atlas");
        return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    final TextureAtlasLifecycleEvents events = lifecycleEvents;
                    if (events != null) {
                        events.before(operation, Optional.empty());
                    }
                    boolean succeeded = false;
                    try {
                        final Object atlas =
                                callSites.construct(ATLAS_CREATE, source, value, widthPixels, heightPixels);
                        final int index = list(TEXTURE_ATLASES, textureManager(source), "texture atlas")
                                .size();
                        envelope(
                                "Turboism: Add Texture Atlas",
                                source,
                                edit -> callSites.invoke(ADD_TEXTURE_ATLAS, handler(source), atlas, index),
                                () -> list(TEXTURE_ATLASES, textureManager(source), "texture atlas")
                                        .contains(atlas));
                        final Object guid = callSites.invoke("cubism.editor-model.texture-atlas.guid", atlas);
                        final TextureAtlasId result = new TextureAtlasId(guidValue(guid, "texture atlas"));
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
        vetoOrThrow(operation, "Remove Texture Atlas");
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
                        edit -> callSites.invoke(REMOVE_TEXTURE_ATLAS, handler(source), atlas),
                        () -> !list(TEXTURE_ATLASES, textureManager(source), "texture atlas")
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

    private void vetoOrThrow(final TextureAtlasLifecycleEvent.Operation operation, final String label) {
        final TextureAtlasLifecycleEvents events = lifecycleEvents;
        if (events == null) {
            return;
        }
        final Optional<String> vetoReason = events.veto(operation, Optional.empty());
        if (vetoReason.isPresent()) {
            throw new IllegalStateException(label + " vetoed by plugin: " + vetoReason.get());
        }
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
        if (legacyRawImageRemoval()) {
            // Match the 5.3 handler's false branch: clear this raw image's layer inputs,
            // then remove only its raw-image entry. Never invoke the 5.2 dialog or layer purge.
            final List<Object> prepared = prepareRawImageRemoval5203(source, id);
            envelope(
                    "Turboism: Remove Raw Image",
                    source,
                    edit -> {
                        for (Object undoable : prepared) {
                            if (!Boolean.TRUE.equals(callSites.invoke(UNDO_ADD, edit, undoable, Boolean.TRUE))) {
                                throw new IllegalStateException("Cubism rejected the prepared texture Undo entry.");
                            }
                            callSites.invoke(UNDO_FORCE_REDO, undoable);
                        }
                        return edit;
                    },
                    () -> !hasRawImage(source, id));
        } else {
            final Object guid = findRawImageGuid(source, id);
            envelope(
                    "Turboism: Remove Raw Image",
                    source,
                    edit -> callSites.invoke(REMOVE_RAW_IMAGE, handler(source), guid, Boolean.FALSE),
                    () -> !hasRawImage(source, id));
        }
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
        final Object app = callSites.invokeStatic(APP_INSTANCE);
        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, label)
                .subject("texture:" + label)
                .refusalLabel(label)
                .admit((edit, transactionLabel) -> {
                    // Construct-and-redo: the operation applies against the supplied edit and returns
                    // the undoable; register it on the shared root exactly as the standalone envelope
                    // registers it on its own edit.
                    final Object undoable = operation.apply(edit);
                    if (undoable != edit) registerAppliedUndo(edit, undoable);
                    final Object listener = resolver.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
                        callSites.invoke(UPDATE_INSTANCES, source);
                        refresh(app);
                        return null;
                    });
                    callSites.invoke(UNDO_ADD_LISTENER, undoable, listener);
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
        for (Object image : list(ALL_MODEL_IMAGES, textureManager(source), "model image")) {
            final Object guid = callSites.invoke("cubism.editor-model.model-image.guid", image);
            if (id.value().equals(guidValue(guid, "model image"))) {
                return true;
            }
        }
        return false;
    }

    private boolean hasRawImage(final Object source, final RawImageId id) {
        for (Object wrapper : list(RAW_IMAGES, textureManager(source), "raw image")) {
            final Object image = callSites.invoke(WRAPPER_IMAGE, wrapper);
            final Object guid = callSites.invoke("cubism.editor-model.layered-image.guid", image);
            if (id.value().equals(guidValue(guid, "raw image"))) {
                return true;
            }
        }
        return false;
    }

    private void registerAppliedUndo(final Object edit, final Object undoable) {
        try {
            final Object accepted = callSites.invoke(UNDO_ADD, edit, undoable, Boolean.TRUE);
            if (!Boolean.TRUE.equals(accepted)) {
                throw new IllegalStateException("Cubism rejected the texture Undo entry.");
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: nested revert runs before rethrow with fatal error prioritized
            Throwable toThrow = failure;
            try {
                callSites.invoke(UNDO_REVERT, undoable);
            } catch (RuntimeException | Error compensation) {
                // @containment-exempt: compensation failure merged, prioritizing fatal error
                toThrow = FatalErrors.mergeForCleanup(toThrow, compensation);
            }
            throw FatalErrors.propagate(toThrow);
        }
    }

    private void refresh(final Object app) {
        final Object completePack = callSites.invoke(COMPLETE_PACK, app);
        callSites.invoke(UPDATE_PART_PALETTE, completePack, Boolean.TRUE);
        callSites.invoke("cubism.editor-model.complete-pack.update-project", completePack);
        callSites.invoke(REPAINT_CANVAS, completePack, Boolean.TRUE);
    }

    private List<Object> prepareRawImageRemoval5203(final Object source, final RawImageId id) {
        final Object guid = findRawImageGuid(source, id);
        Object rawImage = null;
        for (Object wrapper : list(RAW_IMAGES, textureManager(source), "raw image")) {
            final Object image = callSites.invoke(WRAPPER_IMAGE, wrapper);
            if (guidValue(callSites.invoke("cubism.editor-model.layered-image.guid", image), "raw image")
                    .equals(id.value())) {
                rawImage = image;
                break;
            }
        }
        if (rawImage == null) throw new NoSuchElementException("Cubism raw image is absent: " + id.value());
        final List<Object> undoables = new ArrayList<>();
        final Set<Object> observed = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object image : list(ALL_MODEL_IMAGES, textureManager(source), "model image")) {
            final Object environment = callSites.invoke("cubism.editor-model.model-image.input-filter-env", image);
            final Object inputs =
                    callSites.invoke("cubism.editor-model.model-image-filter-env.layer-input-data", environment);
            if (inputs == null) throw new IllegalStateException("Model image layer-input map is unavailable.");
            if (!observed.add(inputs)) continue;
            final Object layers = callSites.invoke("cubism.editor-model.layer-selector-map.get", inputs, guid);
            if (layers == null) continue;
            if (!(layers instanceof List<?>)) throw new IllegalStateException("Invalid raw-image layer inputs.");
            undoables.add(callSites.construct(
                    "cubism.editor-model.texture-undo.layer-input.create", inputs, guid, null, Boolean.FALSE));
        }
        undoables.add(callSites.construct(
                "cubism.editor-model.texture-undo.raw-image.create", source, rawImage, -1, Boolean.FALSE));
        return List.copyOf(undoables);
    }

    private Object findModelImageGuid(final Object source, final ModelImageId id) {
        for (Object image : list(ALL_MODEL_IMAGES, textureManager(source), "model image")) {
            if (!callSites.isInstance("cubism.editor-model.model-image.class", image)) {
                throw new IllegalStateException("Editor model image collection contains an invalid value.");
            }
            final Object guid = callSites.invoke("cubism.editor-model.model-image.guid", image);
            if (guidValue(guid, "model image").equals(id.value())) {
                return guid;
            }
        }
        throw new NoSuchElementException("Cubism model image is absent: " + id.value());
    }

    private Object findTextureAtlas(final Object source, final TextureAtlasId id) {
        for (Object atlas : list(TEXTURE_ATLASES, textureManager(source), "texture atlas")) {
            if (!callSites.isInstance("cubism.editor-model.texture-atlas.class", atlas)) {
                throw new IllegalStateException("Editor texture atlas collection contains an invalid value.");
            }
            final Object guid = callSites.invoke("cubism.editor-model.texture-atlas.guid", atlas);
            if (guidValue(guid, "texture atlas").equals(id.value())) {
                return atlas;
            }
        }
        throw new NoSuchElementException("Cubism texture atlas is absent: " + id.value());
    }

    private Object findRawImageGuid(final Object source, final RawImageId id) {
        for (Object wrapper : list(RAW_IMAGES, textureManager(source), "raw image")) {
            final Object image = callSites.invoke(WRAPPER_IMAGE, wrapper);
            if (!callSites.isInstance("cubism.editor-model.layered-image.class", image)) {
                throw new IllegalStateException("Editor raw image collection contains an invalid value.");
            }
            final Object guid = callSites.invoke("cubism.editor-model.layered-image.guid", image);
            if (guidValue(guid, "raw image").equals(id.value())) {
                return guid;
            }
        }
        throw new NoSuchElementException("Cubism raw image is absent: " + id.value());
    }

    private Object textureManager(final Object source) {
        final Object manager = callSites.invoke(TEXTURE_MANAGER, source);
        if (manager == null) {
            throw new IllegalStateException("Editor texture manager is unavailable.");
        }
        return manager;
    }

    private Object handler(final Object source) {
        final Object handler = callSites.invoke(HANDLER, textureManager(source));
        if (handler == null) {
            throw new IllegalStateException("Editor texture handler is unavailable.");
        }
        return handler;
    }

    private List<?> list(final String alias, final Object target, final String label) {
        final Object raw = callSites.invoke(alias, target);
        if (!(raw instanceof List<?> values)) {
            throw new IllegalStateException("Editor " + label + " collection is unavailable.");
        }
        return values;
    }

    private String guidValue(final Object guid, final String label) {
        final Object raw = callSites.invoke(GUID_VALUE, guid);
        if (!(raw instanceof String value) || value.isBlank()) {
            throw new IllegalStateException("Editor " + label + " GUID is invalid.");
        }
        return value;
    }

    private String name(final Object image, final String alias, final String label) {
        final Object raw = callSites.invoke(alias, image);
        if (!(raw instanceof String value) || value.isBlank()) {
            throw new IllegalStateException("Editor " + label + " name is invalid.");
        }
        return value;
    }

    private int dimension(final Object image, final String alias, final String label) {
        final Object raw = callSites.invoke(alias, image);
        if (!(raw instanceof Integer value) || value < 0) {
            throw new IllegalStateException("Editor " + label + " dimension is invalid.");
        }
        return value;
    }

    private record SimpleRawTexture(RawImageId id, String name, int width, int height) implements RawTexture {}

    private record SimpleModelImageEntry(ModelImageId id, String name, int width, int height, String memo)
            implements ModelImageEntry {}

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
