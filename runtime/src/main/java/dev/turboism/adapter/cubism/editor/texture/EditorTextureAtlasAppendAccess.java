package dev.turboism.adapter.cubism.editor.texture;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLifecycleEvents;
import dev.turboism.adapter.cubism.textureatlas.VerifiedTextureAtlasSelectorContract;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorEditSessionSelectorContract;
import dev.turboism.mapping.verification.selector.EditorTextureSelectorContract;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInput;
import dev.turboism.sdk.cubism.model.AtlasPageAppendPlan;
import dev.turboism.sdk.cubism.model.ModelImagePlacement;
import java.awt.geom.AffineTransform;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Executes append-only texture atlas layout, relinking, verification, and undo/rollback.
 */
final class EditorTextureAtlasAppendAccess {

    private static final String OPERATION_ID = "cubism.texture.write";
    private static final String APPEND_LABEL = "Turboism: Append Texture Atlas Pages";
    private static final String RESIZE_LABEL = "Turboism: Resize Texture Atlas";
    private static final String APP_INSTANCE = "cubism.editor-model.app-controller.instance";
    private static final String UNDO_ADD = "cubism.editor-model.undo.add";
    private static final String UNDO_ADD_LISTENER = "cubism.editor-model.undo.add-listener";
    private static final String UNDO_REVERT = "cubism.editor-model.texture-undo.undo";
    private static final String UNDO_LISTENER_CLASS = "cubism.editor-model.undo-listener.class";
    private static final String UPDATE_INSTANCES = "cubism.editor-model.model-source.update-instances";
    private static final String COMPLETE_PACK = "cubism.editor-model.app-controller.complete-pack";
    private static final String REPAINT_CANVAS = "cubism.editor-model.complete-pack.repaint-canvas";

    private static final String ATLAS_CREATE = "cubism.editor-model.texture-atlas.create";
    private static final String ATLAS_ENTRIES = "cubism.texture-atlas.atlas.entries";
    private static final String ENTRY_CLASS = "cubism.texture-atlas.entry.class";
    private static final String ENTRY_CREATE = "cubism.texture-atlas.entry.create";
    private static final String ENTRY_IMAGE = "cubism.texture-atlas.entry.image";
    private static final String IMAGE_GUID = "cubism.texture-atlas.image.guid";
    private static final String AFFINE_CREATE = "cubism.texture-atlas.affine.create";
    private static final String AFFINE_TRANSLATE = "cubism.texture-atlas.affine.translate";
    private static final String ATLAS_UNDO_CREATE = "cubism.texture-atlas.undo.create";
    private static final String ATLAS_UNDO_FORCE_REDO = "cubism.texture-atlas.undo.force-redo";
    private static final String RELINK_HELPER = "cubism.texture-atlas.texture-input-relink.helper-instance";
    private static final String RELINK_REBUILD = "cubism.texture-atlas.texture-input-relink.rebuild";
    private static final String MODEL_SOURCE_VERIFY = "cubism.editor-model.model-source.verify";
    private static final String CHANGE_INPUT_TO_ATLAS = "cubism.texture-atlas.texture-manager.change-input-to-atlas";
    private static final String REINIT_INPUT = "cubism.texture-atlas.texture-manager.reinit-input";

    private static final String TEXTURE_MANAGER = "cubism.editor-model.model-source.texture-manager";
    private static final String TEXTURE_ATLASES = "cubism.editor-model.texture-manager.texture-atlases";
    private static final String ALL_MODEL_IMAGES = "cubism.editor-model.texture-manager.all-model-images";
    private static final String ALL_ART_MESHES = "cubism.editor-model.model-source.all-art-meshes";
    private static final String ART_MESH_SOURCE_CLASS = "cubism.editor-model.art-mesh-source.class";
    private static final String SOURCE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String ID_VALUE = "cubism.editor-model.id.value";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";

    static final Set<String> APPEND_ATLAS_REQUIRED_ALIASES = Set.of(
            ATLAS_CREATE,
            ATLAS_ENTRIES,
            ENTRY_CLASS,
            ENTRY_CREATE,
            ENTRY_IMAGE,
            IMAGE_GUID,
            AFFINE_CREATE,
            AFFINE_TRANSLATE,
            ATLAS_UNDO_CREATE,
            ATLAS_UNDO_FORCE_REDO,
            RELINK_HELPER,
            RELINK_REBUILD,
            MODEL_SOURCE_VERIFY,
            CHANGE_INPUT_TO_ATLAS,
            REINIT_INPUT);

    @FunctionalInterface
    interface ArtMeshInputObserver {
        Optional<ArtMeshTextureInput> observe(String identity, Object source, Object model, ArtMeshId target);
    }

    private final VerifiedMemberResolver resolver;
    private final EditorTextureCallSites callSites;
    private final boolean ownsCallSites;
    private final EditorModelGuard modelGuard;
    private final EditorAuthoringWriter authoringWriter;
    private final ArtMeshInputObserver inputObserver;
    private volatile TextureAtlasLifecycleEvents lifecycleEvents;

    EditorTextureAtlasAppendAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringWriter authoringWriter,
            final ArtMeshInputObserver inputObserver) {
        this(resolver, modelGuard, authoringWriter, inputObserver, null);
    }

    EditorTextureAtlasAppendAccess(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorAuthoringWriter authoringWriter,
            final ArtMeshInputObserver inputObserver,
            final EditorTextureCallSites sharedCallSites) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.ownsCallSites = sharedCallSites == null;
        this.callSites = sharedCallSites != null ? sharedCallSites : EditorTextureCallSites.open(this.resolver);
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.authoringWriter = authoringWriter;
        this.inputObserver = Objects.requireNonNull(inputObserver, "inputObserver");
    }

    void bindLifecycleEvents(final TextureAtlasLifecycleEvents events) {
        this.lifecycleEvents = events;
    }

    private boolean writeAuthorized() {
        return resolver.authorizesFeature(
                EditorTextureSelectorContract.ADAPTER_SLICE_ID,
                EditorTextureSelectorContract.WRITE_CAPABILITY_ID,
                EditorTextureSelectorContract.WRITE_REQUIRED_ALIASES);
    }

    boolean supportsAppendTextureAtlasPages(final String identity, final Object model) {
        try {
            modelGuard.requireCurrent(identity, model);
        } catch (RuntimeException notCurrent) {
            return false;
        }
        if (!writeAuthorized()
                || !resolver.authorizesFeature(
                        VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                        VerifiedTextureAtlasSelectorContract.CAPABILITY_ID,
                        APPEND_ATLAS_REQUIRED_ALIASES)) {
            return false;
        }
        if ("false".equalsIgnoreCase(System.getProperty(CoordinatorAuthoringWriter.ENABLED_PROPERTY))) {
            return false;
        }
        return resolver.authorizesFeature(
                EditorEditSessionSelectorContract.ADAPTER_SLICE_ID,
                EditorEditSessionSelectorContract.EDIT_BEGIN_CAPABILITY_ID,
                Set.of("cubism.editor-model.undo.group-undo"));
    }

    List<TextureAtlasId> appendTextureAtlasPages(
            final String identity, final Object source, final Object model, final AtlasPageAppendPlan plan) {
        return EditorHostThread.dispatch(
                "Cubism texture write", () -> appendTextureAtlasPagesOnEdt(identity, source, model, plan));
    }

    private List<TextureAtlasId> appendTextureAtlasPagesOnEdt(
            final String identity, final Object source, final Object model, final AtlasPageAppendPlan plan) {
        Objects.requireNonNull(plan, "plan");
        if (!supportsAppendTextureAtlasPages(identity, model)) {
            throw new UnsupportedOperationException(
                    "Append texture atlas pages is unavailable without verified layout write capability.");
        }
        modelGuard.requireCurrent(identity, model);

        final Object manager = textureManager(source);
        final List<?> oldAtlasesRaw = list(TEXTURE_ATLASES, manager, "texture atlas");
        final List<Object> oldAtlases = new ArrayList<>(oldAtlasesRaw);
        final int oldPageCount = oldAtlases.size();
        final int totalPageCount = oldPageCount + plan.pageCount();
        if (totalPageCount > AtlasPageAppendPlan.MAX_PAGE_COUNT) {
            throw new IllegalArgumentException("Total atlas page count (" + totalPageCount
                    + ") exceeds maximum allowed (" + AtlasPageAppendPlan.MAX_PAGE_COUNT + ")");
        }

        long totalPixels = 0L;
        for (final Object oldAtlas : oldAtlases) {
            final int w = dimension(oldAtlas, "cubism.editor-model.texture-atlas.width", "texture atlas");
            final int h = dimension(oldAtlas, "cubism.editor-model.texture-atlas.height", "texture atlas");
            totalPixels += (long) w * (long) h;
        }
        totalPixels += (long) plan.pageWidth() * (long) plan.pageHeight() * (long) plan.pageCount();
        if (totalPixels > AtlasPageAppendPlan.MAX_TOTAL_PIXELS) {
            throw new IllegalArgumentException(
                    "Total atlas pixel budget exceeded: " + totalPixels + " > " + AtlasPageAppendPlan.MAX_TOTAL_PIXELS);
        }

        final List<String> oldGuids = new ArrayList<>(oldPageCount);
        for (final Object oldAtlas : oldAtlases) {
            final Object guidObj = callSites.invoke("cubism.editor-model.texture-atlas.guid", oldAtlas);
            oldGuids.add(guidValue(guidObj, "texture atlas"));
        }

        final java.util.HashSet<String> existingPlacedImageGuids = new java.util.HashSet<>();
        for (final Object oldAtlas : oldAtlases) {
            final Object entriesObj = callSites.invoke(ATLAS_ENTRIES, oldAtlas);
            if (entriesObj instanceof List<?> entries) {
                for (final Object entry : entries) {
                    if (callSites.isInstance(ENTRY_CLASS, entry)) {
                        final Object image = callSites.invoke(ENTRY_IMAGE, entry);
                        if (image != null) {
                            final Object guid = callSites.invoke(IMAGE_GUID, image);
                            final String val = guidValue(guid, "model image");
                            existingPlacedImageGuids.add(val);
                        }
                    }
                }
            }
        }

        final Map<ModelImageId, Object> modelImages = new LinkedHashMap<>();
        final Map<ModelImageId, Object> modelImageGuids = new LinkedHashMap<>();
        for (final ModelImagePlacement placement : plan.placements()) {
            final ModelImageId id = placement.modelImageId();
            if (existingPlacedImageGuids.contains(id.value())) {
                throw new IllegalArgumentException(
                        "ModelImage is already placed on an existing atlas page: " + id.value());
            }
            if (!modelImages.containsKey(id)) {
                final Object modelImage = findModelImage(source, id);
                final Object guid = findModelImageGuid(source, id);
                final int imgW = dimension(modelImage, "cubism.editor-model.model-image.width", "model image");
                final int imgH = dimension(modelImage, "cubism.editor-model.model-image.height", "model image");
                if (placement.width() != imgW || placement.height() != imgH) {
                    throw new IllegalArgumentException(
                            "Placement dimensions (" + placement.width() + "x" + placement.height()
                                    + ") must match ModelImage dimensions (" + imgW + "x" + imgH
                                    + ") for image " + id.value());
                }
                modelImages.put(id, modelImage);
                modelImageGuids.put(id, guid);
            }
        }

        final TextureAtlasLifecycleEvent.Operation operation =
                TextureAtlasLifecycleEvent.Operation.APPEND_TEXTURE_ATLAS_PAGES;
        vetoOrThrow(operation, "Append Texture Atlas Pages");

        return dev.turboism.core.event.DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    // Capture before-state of all art mesh texture inputs to verify applied and restored bindings
                    final Map<ArtMeshId, Optional<ArtMeshTextureInput>> beforeMeshInputs = new LinkedHashMap<>();
                    for (final Object meshSource : list(ALL_ART_MESHES, source, "art mesh")) {
                        if (callSites.isInstance(ART_MESH_SOURCE_CLASS, meshSource)) {
                            final Object idObj = callSites.invoke(SOURCE_ID, meshSource);
                            final Object text = callSites.invoke(ID_VALUE, idObj);
                            if (text instanceof String meshId && !meshId.isBlank()) {
                                final ArtMeshId targetId = new ArtMeshId(meshId);
                                beforeMeshInputs.put(
                                        targetId, inputObserver.observe(identity, source, model, targetId));
                            }
                        }
                    }

                    final List<Object> newAtlases = new ArrayList<>(oldPageCount + plan.pageCount());
                    newAtlases.addAll(oldAtlases);

                    for (int i = 0; i < plan.pageCount(); i++) {
                        final int pageIndex = oldPageCount + i;
                        final String pageName = (plan.pageNames() != null
                                        && i < plan.pageNames().size()
                                        && !plan.pageNames().get(i).isBlank())
                                ? plan.pageNames().get(i).strip()
                                : "Atlas Page " + (pageIndex + 1);
                        final Object newAtlas = callSites.construct(
                                ATLAS_CREATE, source, pageName, plan.pageWidth(), plan.pageHeight());
                        newAtlases.add(newAtlas);
                    }

                    for (final ModelImagePlacement placement : plan.placements()) {
                        final Object targetAtlas = newAtlases.get(oldPageCount + placement.pageIndex());
                        final Object guid = modelImageGuids.get(placement.modelImageId());
                        final Object affine = callSites.construct(AFFINE_CREATE);
                        callSites.invoke(AFFINE_TRANSLATE, affine, (float) placement.x(), (float) placement.y());
                        final Object entry = callSites.construct(ENTRY_CREATE, targetAtlas, guid, affine);
                        append(callSites.invoke(ATLAS_ENTRIES, targetAtlas), entry);
                    }

                    final List<TextureAtlasId> createdPageIds = new ArrayList<>(plan.pageCount());
                    for (int i = 0; i < plan.pageCount(); i++) {
                        final Object newAtlas = newAtlases.get(oldPageCount + i);
                        final Object guid = callSites.invoke("cubism.editor-model.texture-atlas.guid", newAtlas);
                        createdPageIds.add(new TextureAtlasId(guidValue(guid, "texture atlas")));
                    }

                    final Object undo = callSites.construct(
                            ATLAS_UNDO_CREATE, "Turboism: Append Texture Atlas Pages", source, oldAtlases, newAtlases);

                    final Object app = callSites.invokeStatic(APP_INSTANCE);
                    final Object completePack = app == null ? null : callSites.invoke(COMPLETE_PACK, app);

                    final TextureAtlasLifecycleEvents events = lifecycleEvents;
                    if (events != null) {
                        events.before(operation, Optional.empty());
                    }
                    boolean succeeded = false;
                    try {
                        authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, APPEND_LABEL)
                                .subject("texture:" + APPEND_LABEL)
                                .refusalLabel(APPEND_LABEL)
                                .admit((edit, transactionLabel) -> applyUndoAndRegisterListener(
                                        edit, undo, source, manager, completePack, oldPageCount))
                                .mutate(() -> {
                                    relinkTextureInputs(source, manager, true);
                                    refreshAtlas(source, completePack);
                                })
                                .verifyApplied(() -> verifyAtlasApplied(
                                        identity,
                                        model,
                                        manager,
                                        oldAtlases,
                                        oldGuids,
                                        newAtlases,
                                        plan.pageCount(),
                                        source,
                                        beforeMeshInputs,
                                        plan.placements(),
                                        createdPageIds))
                                .compensate(() -> rollbackAppend(undo, source, manager, completePack, oldPageCount))
                                .restored(() -> verifyAtlasRestored(
                                        identity, model, manager, oldAtlases, oldGuids, source, beforeMeshInputs))
                                .refresh(EnumSet.of(
                                        EditorRefreshRequirement.MODEL_INSTANCES,
                                        EditorRefreshRequirement.PART_PALETTE,
                                        EditorRefreshRequirement.PROJECT_PALETTE,
                                        EditorRefreshRequirement.CANVAS,
                                        EditorRefreshRequirement.MARK_DIRTY))
                                .build());
                        if (events != null) {
                            events.on(operation);
                        }
                        succeeded = true;
                        return createdPageIds;
                    } finally {
                        if (events != null) {
                            events.after(operation, succeeded, Optional.empty());
                        }
                    }
                },
                ignored -> true);
    }

    void resizeTextureAtlas(
            final String identity,
            final Object source,
            final Object model,
            final TextureAtlasId id,
            final int widthPixels,
            final int heightPixels) {
        Objects.requireNonNull(id, "id");
        EditorHostThread.dispatch("Cubism texture write", () -> {
            resizeTextureAtlasOnEdt(identity, source, model, id, widthPixels, heightPixels);
            return null;
        });
    }

    private void resizeTextureAtlasOnEdt(
            final String identity,
            final Object source,
            final Object model,
            final TextureAtlasId id,
            final int widthPixels,
            final int heightPixels) {
        if (widthPixels < 1 || widthPixels > 16384 || heightPixels < 1 || heightPixels > 16384) {
            throw new IllegalArgumentException(
                    "Texture atlas dimensions must be between 1 and 16384: " + widthPixels + "x" + heightPixels);
        }
        if (!supportsAppendTextureAtlasPages(identity, model)) {
            throw new UnsupportedOperationException(
                    "Resize texture atlas is unavailable without verified layout write capability.");
        }
        modelGuard.requireCurrent(identity, model);

        final Object manager = textureManager(source);
        final List<Object> oldAtlases = new ArrayList<>(list(TEXTURE_ATLASES, manager, "texture atlas"));
        int targetIndex = -1;
        final List<String> oldGuids = new ArrayList<>(oldAtlases.size());
        for (int i = 0; i < oldAtlases.size(); i++) {
            final Object atlas = oldAtlases.get(i);
            final String guidVal =
                    guidValue(callSites.invoke("cubism.editor-model.texture-atlas.guid", atlas), "texture atlas");
            oldGuids.add(guidVal);
            if (guidVal.equals(id.value())) {
                targetIndex = i;
            }
        }
        if (targetIndex < 0) {
            throw new NoSuchElementException("Cubism texture atlas is absent: " + id.value());
        }

        long totalPixels = (long) widthPixels * (long) heightPixels;
        for (int i = 0; i < oldAtlases.size(); i++) {
            if (i == targetIndex) continue;
            final Object oldAtlas = oldAtlases.get(i);
            final int w = dimension(oldAtlas, "cubism.editor-model.texture-atlas.width", "texture atlas");
            final int h = dimension(oldAtlas, "cubism.editor-model.texture-atlas.height", "texture atlas");
            totalPixels += (long) w * (long) h;
        }
        if (totalPixels > AtlasPageAppendPlan.MAX_TOTAL_PIXELS) {
            throw new IllegalArgumentException(
                    "Total atlas pixel budget exceeded: " + totalPixels + " > " + AtlasPageAppendPlan.MAX_TOTAL_PIXELS);
        }

        final Object oldAtlas = oldAtlases.get(targetIndex);
        final int oldWidth = dimension(oldAtlas, "cubism.editor-model.texture-atlas.width", "texture atlas");
        final int oldHeight = dimension(oldAtlas, "cubism.editor-model.texture-atlas.height", "texture atlas");
        if (oldWidth == widthPixels && oldHeight == heightPixels) {
            return;
        }

        final Object oldGuidObj = callSites.invoke("cubism.editor-model.texture-atlas.guid", oldAtlas);
        final Object rawOldName = callSites.invoke("cubism.editor-model.texture-atlas.name", oldAtlas);
        final String oldName =
                (rawOldName instanceof String s && !s.isBlank()) ? s : ("Atlas Page " + (targetIndex + 1));

        final List<CopiedEntry> copiedEntries = new ArrayList<>();
        final Object entriesObj = callSites.invoke(ATLAS_ENTRIES, oldAtlas);
        if (entriesObj instanceof List<?> entries) {
            for (final Object entry : entries) {
                if (!callSites.isInstance(ENTRY_CLASS, entry)) continue;
                final Object image = callSites.invoke(ENTRY_IMAGE, entry);
                if (image == null) continue;
                final Object imageGuid = callSites.invoke(IMAGE_GUID, image);
                final String imageGuidVal = guidValue(imageGuid, "model image");
                final int imgW = dimension(image, "cubism.editor-model.model-image.width", "model image");
                final int imgH = dimension(image, "cubism.editor-model.model-image.height", "model image");
                final AffineTransform transform = safeEntryTransform(entry);
                validateEntryBounds(id, imageGuidVal, imgW, imgH, transform, widthPixels, heightPixels);
                copiedEntries.add(new CopiedEntry(imageGuid, transform));
            }
        }

        final TextureAtlasLifecycleEvent.Operation operation =
                TextureAtlasLifecycleEvent.Operation.RESIZE_TEXTURE_ATLAS;
        vetoOrThrow(operation, "Resize Texture Atlas");

        final int finalTargetIndex = targetIndex;
        dev.turboism.core.event.DeferredSemanticLifecycleScope.enterConfirmedIfPresent(() -> {
            final Map<ArtMeshId, Optional<ArtMeshTextureInput>> beforeMeshInputs = new LinkedHashMap<>();
            for (final Object meshSource : list(ALL_ART_MESHES, source, "art mesh")) {
                if (callSites.isInstance(ART_MESH_SOURCE_CLASS, meshSource)) {
                    final Object idObj = callSites.invoke(SOURCE_ID, meshSource);
                    final Object text = callSites.invoke(ID_VALUE, idObj);
                    if (text instanceof String meshId && !meshId.isBlank()) {
                        final ArtMeshId targetId = new ArtMeshId(meshId);
                        beforeMeshInputs.put(targetId, inputObserver.observe(identity, source, model, targetId));
                    }
                }
            }

            final Object resizedAtlas = callSites.construct(ATLAS_CREATE, source, oldName, widthPixels, heightPixels);
            copyAtlasGuid(oldGuidObj, resizedAtlas);

            for (final CopiedEntry copied : copiedEntries) {
                final Object affine = cloneAffine(copied.transform());
                final Object entry = callSites.construct(ENTRY_CREATE, resizedAtlas, copied.imageGuid(), affine);
                append(callSites.invoke(ATLAS_ENTRIES, resizedAtlas), entry);
            }

            final List<Object> newAtlases = new ArrayList<>(oldAtlases);
            newAtlases.set(finalTargetIndex, resizedAtlas);

            final Object undo = callSites.construct(ATLAS_UNDO_CREATE, RESIZE_LABEL, source, oldAtlases, newAtlases);
            final Object app = callSites.invokeStatic(APP_INSTANCE);
            final Object completePack = app == null ? null : callSites.invoke(COMPLETE_PACK, app);

            final TextureAtlasLifecycleEvents events = lifecycleEvents;
            if (events != null) {
                events.before(operation, Optional.empty());
            }
            boolean succeeded = false;
            try {
                authoringWriter.apply(EditorAuthoringWrite.of(OPERATION_ID, RESIZE_LABEL)
                        .subject("texture:" + RESIZE_LABEL + ":" + id.value())
                        .refusalLabel(RESIZE_LABEL)
                        .admit((edit, transactionLabel) ->
                                applyResizeUndoAndRegisterListener(edit, undo, source, manager, completePack))
                        .mutate(() -> {
                            relinkTextureInputs(source, manager, !newAtlases.isEmpty());
                            refreshAtlas(source, completePack);
                        })
                        .verifyApplied(() -> verifyResizeApplied(
                                identity,
                                model,
                                manager,
                                oldAtlases,
                                oldGuids,
                                finalTargetIndex,
                                resizedAtlas,
                                id,
                                widthPixels,
                                heightPixels,
                                source,
                                beforeMeshInputs))
                        .compensate(() -> {
                            callSites.invoke(UNDO_REVERT, undo);
                            relinkTextureInputs(source, manager, !oldAtlases.isEmpty());
                            refreshAtlas(source, completePack);
                        })
                        .restored(() -> verifyAtlasRestored(
                                identity, model, manager, oldAtlases, oldGuids, source, beforeMeshInputs))
                        .refresh(EnumSet.of(
                                EditorRefreshRequirement.MODEL_INSTANCES,
                                EditorRefreshRequirement.PART_PALETTE,
                                EditorRefreshRequirement.PROJECT_PALETTE,
                                EditorRefreshRequirement.CANVAS,
                                EditorRefreshRequirement.MARK_DIRTY))
                        .build());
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

    private record CopiedEntry(Object imageGuid, AffineTransform transform) {}

    private AffineTransform safeEntryTransform(final Object entry) {
        try {
            final Object raw = callSites.invoke("cubism.texture-atlas.entry.transform", entry);
            if (raw instanceof AffineTransform at) {
                return new AffineTransform(at);
            }
        } catch (RuntimeException ignored) {
            // Fall through to reflective lookup when entry.transform alias is not registered.
        }
        for (final Field field : HostHandleBinder.declaredFieldsUp(entry.getClass())) {
            if (AffineTransform.class.isAssignableFrom(field.getType())) {
                try {
                    HostHandleBinder.open(field);
                    final Object value = field.get(entry);
                    if (value instanceof AffineTransform at) {
                        return new AffineTransform(at);
                    }
                } catch (ReflectiveOperationException | RuntimeException ignored) {
                    // Continue searching.
                }
            }
        }
        return new AffineTransform();
    }

    private static void validateEntryBounds(
            final TextureAtlasId atlasId,
            final String imageGuidVal,
            final int imgW,
            final int imgH,
            final AffineTransform transform,
            final int widthPixels,
            final int heightPixels) {
        final double[] src = {0.0, 0.0, imgW, 0.0, imgW, imgH, 0.0, imgH};
        final double[] dst = new double[8];
        transform.transform(src, 0, dst, 0, 4);
        double minX = Double.POSITIVE_INFINITY;
        double minY = Double.POSITIVE_INFINITY;
        double maxX = Double.NEGATIVE_INFINITY;
        double maxY = Double.NEGATIVE_INFINITY;
        for (int i = 0; i < 8; i += 2) {
            minX = Math.min(minX, dst[i]);
            maxX = Math.max(maxX, dst[i]);
            minY = Math.min(minY, dst[i + 1]);
            maxY = Math.max(maxY, dst[i + 1]);
        }
        final double eps = 1e-4;
        if (minX < -eps || minY < -eps || maxX > widthPixels + eps || maxY > heightPixels + eps) {
            throw new IllegalArgumentException("Cannot resize texture atlas " + atlasId.value() + " to " + widthPixels
                    + "x" + heightPixels + ": existing placement for image " + imageGuidVal + " exceeds new bounds.");
        }
    }

    private Object cloneAffine(final AffineTransform transform) {
        final Object affine = callSites.construct(AFFINE_CREATE);
        if (affine instanceof AffineTransform target) {
            target.setTransform(transform);
        } else {
            callSites.invoke(
                    AFFINE_TRANSLATE, affine, (float) transform.getTranslateX(), (float) transform.getTranslateY());
        }
        return affine;
    }

    private static void copyAtlasGuid(final Object oldGuid, final Object resizedAtlas) {
        if (oldGuid == null) return;
        for (final Method m : resizedAtlas.getClass().getMethods()) {
            if ("setGuid".equals(m.getName())
                    && m.getParameterCount() == 1
                    && m.getParameterTypes()[0].isInstance(oldGuid)) {
                try {
                    HostHandleBinder.invokeMethod(m, resizedAtlas, oldGuid);
                    return;
                } catch (ReflectiveOperationException ignored) {
                    // Fall through to field copy.
                }
            }
        }
        Field fallback = null;
        for (final Field field : HostHandleBinder.declaredFieldsUp(resizedAtlas.getClass())) {
            if (field.getType().isInstance(oldGuid)) {
                final String lower = field.getName().toLowerCase(java.util.Locale.ROOT);
                if (lower.contains("guid") || lower.equals("id")) {
                    try {
                        HostHandleBinder.open(field);
                        field.set(resizedAtlas, oldGuid);
                        return;
                    } catch (ReflectiveOperationException | RuntimeException ignored) {
                        // Continue searching.
                    }
                } else if (fallback == null) {
                    fallback = field;
                }
            }
        }
        if (fallback != null) {
            try {
                fallback.setAccessible(true);
                fallback.set(resizedAtlas, oldGuid);
            } catch (ReflectiveOperationException failure) {
                throw new IllegalStateException("Could not preserve texture atlas identity during resize.", failure);
            }
        }
    }

    private void applyResizeUndoAndRegisterListener(
            final Object edit,
            final Object undo,
            final Object source,
            final Object manager,
            final Object completePack) {
        callSites.invoke(ATLAS_UNDO_FORCE_REDO, undo);
        registerAppliedUndo(edit, undo);
        final Object listener = resolver.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
            final List<?> current = list(TEXTURE_ATLASES, manager, "texture atlas");
            relinkTextureInputs(source, manager, !current.isEmpty());
            refreshAtlas(source, completePack);
            return null;
        });
        final Object listenerAccepted = callSites.invoke(UNDO_ADD_LISTENER, undo, listener);
        if (!(listenerAccepted instanceof Boolean accepted) || !accepted) {
            throw new IllegalStateException("Cubism rejected the texture-atlas Undo/Redo refresh listener.");
        }
    }

    private boolean verifyResizeApplied(
            final String identity,
            final Object model,
            final Object manager,
            final List<Object> oldAtlases,
            final List<String> oldGuids,
            final int targetIndex,
            final Object resizedAtlas,
            final TextureAtlasId expectedId,
            final int expectedWidth,
            final int expectedHeight,
            final Object source,
            final Map<ArtMeshId, Optional<ArtMeshTextureInput>> beforeMeshInputs) {
        final List<?> current = list(TEXTURE_ATLASES, manager, "texture atlas");
        if (current.size() != oldAtlases.size()) {
            return false;
        }
        for (int i = 0; i < oldAtlases.size(); i++) {
            final Object guid = callSites.invoke("cubism.editor-model.texture-atlas.guid", current.get(i));
            if (i == targetIndex) {
                if (current.get(i) != resizedAtlas) return false;
                if (!expectedId.value().equals(guidValue(guid, "texture atlas"))) return false;
                final int w = dimension(current.get(i), "cubism.editor-model.texture-atlas.width", "texture atlas");
                final int h = dimension(current.get(i), "cubism.editor-model.texture-atlas.height", "texture atlas");
                if (w != expectedWidth || h != expectedHeight) return false;
            } else {
                if (current.get(i) != oldAtlases.get(i)) return false;
                if (!oldGuids.get(i).equals(guidValue(guid, "texture atlas"))) return false;
            }
        }
        for (final Map.Entry<ArtMeshId, Optional<ArtMeshTextureInput>> entry : beforeMeshInputs.entrySet()) {
            final ArtMeshId meshId = entry.getKey();
            final Optional<ArtMeshTextureInput> before = entry.getValue();
            final Optional<ArtMeshTextureInput> now;
            try {
                now = inputObserver.observe(identity, source, model, meshId);
            } catch (NoSuchElementException deleted) {
                return false;
            }
            if (!sameSemanticInput(before, now)) {
                return false;
            }
        }
        return true;
    }

    private Object createRelinkListener(
            final Object source, final Object manager, final Object completePack, final int oldPageCount) {
        return resolver.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
            final List<?> current = list(TEXTURE_ATLASES, manager, "texture atlas");
            final boolean isRedo = current.size() > oldPageCount;
            relinkTextureInputs(source, manager, isRedo);
            refreshAtlas(source, completePack);
            return null;
        });
    }

    private void applyUndoAndRegisterListener(
            final Object edit,
            final Object undo,
            final Object source,
            final Object manager,
            final Object completePack,
            final int oldPageCount) {
        callSites.invoke(ATLAS_UNDO_FORCE_REDO, undo);
        registerAppliedUndo(edit, undo);
        final Object listener = createRelinkListener(source, manager, completePack, oldPageCount);
        final Object listenerAccepted = callSites.invoke(UNDO_ADD_LISTENER, undo, listener);
        if (!(listenerAccepted instanceof Boolean accepted) || !accepted) {
            throw new IllegalStateException("Cubism rejected the texture-atlas Undo/Redo refresh listener.");
        }
    }

    private void rollbackAppend(
            final Object undo,
            final Object source,
            final Object manager,
            final Object completePack,
            final int oldPageCount) {
        callSites.invoke(UNDO_REVERT, undo);
        relinkTextureInputs(source, manager, oldPageCount > 0);
        refreshAtlas(source, completePack);
    }

    private boolean verifyAtlasApplied(
            final String identity,
            final Object model,
            final Object manager,
            final List<Object> oldAtlases,
            final List<String> oldGuids,
            final List<Object> newAtlases,
            final int newPageCount,
            final Object source,
            final Map<ArtMeshId, Optional<ArtMeshTextureInput>> beforeMeshInputs,
            final List<ModelImagePlacement> placements,
            final List<TextureAtlasId> createdPageIds) {
        final List<?> current = list(TEXTURE_ATLASES, manager, "texture atlas");
        if (current.size() != oldAtlases.size() + newPageCount) {
            return false;
        }
        for (int i = 0; i < oldAtlases.size(); i++) {
            if (current.get(i) != oldAtlases.get(i)) return false;
            final Object guid = callSites.invoke("cubism.editor-model.texture-atlas.guid", current.get(i));
            if (!oldGuids.get(i).equals(guidValue(guid, "texture atlas"))) return false;
        }
        for (int i = 0; i < newPageCount; i++) {
            if (current.get(oldAtlases.size() + i) != newAtlases.get(oldAtlases.size() + i)) {
                return false;
            }
        }
        final Map<ModelImageId, TextureAtlasId> expectedAtlasByImage = new LinkedHashMap<>();
        for (final ModelImagePlacement p : placements) {
            expectedAtlasByImage.put(p.modelImageId(), createdPageIds.get(p.pageIndex()));
        }
        for (final Map.Entry<ArtMeshId, Optional<ArtMeshTextureInput>> entry : beforeMeshInputs.entrySet()) {
            final ArtMeshId meshId = entry.getKey();
            final Optional<ArtMeshTextureInput> before = entry.getValue();
            final Optional<ArtMeshTextureInput> now;
            try {
                now = inputObserver.observe(identity, source, model, meshId);
            } catch (NoSuchElementException deleted) {
                return false;
            }
            if (before.isPresent() && before.get().kind() == ArtMeshTextureInput.Kind.MODEL_IMAGE) {
                final ModelImageId imgId = before.get().modelImageId().orElse(null);
                if (imgId != null && expectedAtlasByImage.containsKey(imgId)) {
                    final TextureAtlasId expectedAtlasId = expectedAtlasByImage.get(imgId);
                    if (now.isEmpty()
                            || now.get().kind() != ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION
                            || !expectedAtlasId.equals(
                                    now.get().textureAtlasId().orElse(null))) {
                        return false;
                    }
                    continue;
                }
            }
            if (!sameSemanticInput(before, now)) {
                return false;
            }
        }
        return true;
    }

    private boolean verifyAtlasRestored(
            final String identity,
            final Object model,
            final Object manager,
            final List<Object> oldAtlases,
            final List<String> oldGuids,
            final Object source,
            final Map<ArtMeshId, Optional<ArtMeshTextureInput>> beforeMeshInputs) {
        final List<?> current = list(TEXTURE_ATLASES, manager, "texture atlas");
        if (current.size() != oldAtlases.size()) {
            return false;
        }
        for (int i = 0; i < oldAtlases.size(); i++) {
            if (current.get(i) != oldAtlases.get(i)) return false;
            final Object guid = callSites.invoke("cubism.editor-model.texture-atlas.guid", current.get(i));
            if (!oldGuids.get(i).equals(guidValue(guid, "texture atlas"))) return false;
        }
        for (final Map.Entry<ArtMeshId, Optional<ArtMeshTextureInput>> entry : beforeMeshInputs.entrySet()) {
            final ArtMeshId meshId = entry.getKey();
            final Optional<ArtMeshTextureInput> expected = entry.getValue();
            final Optional<ArtMeshTextureInput> now;
            try {
                now = inputObserver.observe(identity, source, model, meshId);
            } catch (NoSuchElementException deleted) {
                // Mesh was deleted during root transaction rollback; this is expected and valid
                continue;
            }
            if (!sameSemanticInput(expected, now)) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameSemanticInput(
            final Optional<ArtMeshTextureInput> a, final Optional<ArtMeshTextureInput> b) {
        if (a.isEmpty() && b.isEmpty()) return true;
        if (a.isEmpty() || b.isEmpty()) return false;
        final ArtMeshTextureInput inputA = a.get();
        final ArtMeshTextureInput inputB = b.get();
        return inputA.kind() == inputB.kind()
                && Objects.equals(inputA.modelImageId(), inputB.modelImageId())
                && Objects.equals(inputA.textureAtlasId(), inputB.textureAtlasId());
    }

    private void relinkTextureInputs(final Object modelSource, final Object textureManager, final boolean selectAtlas) {
        final Object helper = callSites.readStaticField(RELINK_HELPER);
        callSites.invoke(RELINK_REBUILD, helper, modelSource);
        callSites.invokeStatic(MODEL_SOURCE_VERIFY, modelSource, Boolean.TRUE, null, 2, null);
        callSites.invoke(!selectAtlas ? REINIT_INPUT : CHANGE_INPUT_TO_ATLAS, textureManager);
    }

    private void refreshAtlas(final Object modelSource, final Object completePack) {
        callSites.invoke(UPDATE_INSTANCES, modelSource);
        if (completePack != null) {
            callSites.invoke("cubism.editor-model.complete-pack.update-project", completePack);
            callSites.invoke(REPAINT_CANVAS, completePack, Boolean.TRUE);
        }
    }

    private static void append(final Object value, final Object entry) {
        EditorHostCollections.appendToList(value, entry, "Verified texture atlas list is unavailable.");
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

    private Object textureManager(final Object source) {
        final Object manager = callSites.invoke(TEXTURE_MANAGER, source);
        if (manager == null) {
            throw new IllegalStateException("Editor texture manager is unavailable.");
        }
        return manager;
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

    private int dimension(final Object image, final String alias, final String label) {
        final Object raw = callSites.invoke(alias, image);
        if (!(raw instanceof Integer value) || value < 0) {
            throw new IllegalStateException("Editor " + label + " dimension is invalid.");
        }
        return value;
    }

    private Object findModelImage(final Object source, final ModelImageId id) {
        for (final Object image : list(ALL_MODEL_IMAGES, textureManager(source), "model image")) {
            if (!callSites.isInstance("cubism.editor-model.model-image.class", image)) {
                throw new IllegalStateException("Editor model image collection contains an invalid value.");
            }
            final Object guid = callSites.invoke("cubism.editor-model.model-image.guid", image);
            if (guidValue(guid, "model image").equals(id.value())) {
                return image;
            }
        }
        throw new NoSuchElementException("Cubism model image is absent: " + id.value());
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

    void closeCallSites() {
        if (ownsCallSites) {
            callSites.close();
        }
    }
}
