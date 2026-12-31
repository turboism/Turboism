package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.mapping.verification.EditorCommandExtendedVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorBlendShapeRequest;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorCreateYureRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AutoYure;
import dev.turboism.sdk.cubism.model.AutoYureConfig;
import dev.turboism.sdk.cubism.model.YureDeformConfig;
import dev.turboism.sdk.cubism.model.YureRootDirection;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Domain-scoped executor for Wave 2 modeling commands: {@code BLEND_SHAPE}, {@code CREATE_YURE},
 * and {@code TEXTURE_ATLAS}.
 *
 * <p>All commands are gated on the independent {@link EditorCommandExtendedVerificationManifest}
 * slice so any selector drift fails closed only for Wave 2/3 extended commands.</p>
 */
final class VerifiedWave2ModelingCommandExecutor implements VerifiedParameterizedCommandExecutor {

    private static final Set<EditorParameterizedCommand> SUPPORTED = Set.of(
            EditorParameterizedCommand.BLEND_SHAPE,
            EditorParameterizedCommand.CREATE_YURE,
            EditorParameterizedCommand.TEXTURE_ATLAS);

    private static final Set<String> BLEND_SHAPE_BASE_ALIASES = union(
            Set.of(
                    Aliases.EXTENDED_PARAMETER_CONTROLLABLE_SOURCE_CLASS,
                    Aliases.EXTENDED_CONTROLLABLE_GET_GUID,
                    Aliases.EXTENDED_MODEL_GET_OBJECT,
                    Aliases.EXTENDED_CONTROLLABLE_INSTANCE_GET_CURRENT_KEYFORM,
                    Aliases.EXTENDED_CONTROLLABLE_INSTANCE_GET_CALCULATED_FORM,
                    Aliases.EXTENDED_FORM_INTERPOLATE,
                    Aliases.EXTENDED_MODEL_SOURCE_UPDATE_INSTANCES),
            FormPropertySnapshot.SNAPSHOT_ALIASES);
    private static final Set<String> BLEND_SHAPE_FILTER_ALIASES =
            union(BLEND_SHAPE_BASE_ALIASES, FormPropertySnapshot.RESTORE_ALIASES);
    private static final Set<String> BLEND_SHAPE_CLIPBOARD_COMMON_ALIASES = union(
            BLEND_SHAPE_BASE_ALIASES,
            Set.of(
                    Aliases.EXTENDED_COMPLETE_PACK_GET_CLIPBOARD,
                    Aliases.EXTENDED_CLIPBOARD_TRANSFERABLE_CLASS,
                    Aliases.EXTENDED_CLIPBOARD_TRANSFERABLE_GET_FLAVOR,
                    Aliases.EXTENDED_CLIPBOARD_TRANSFERABLE_GET_DATA,
                    Aliases.EXTENDED_CLIPBOARD_BLEND_SHAPE_CLASS,
                    Aliases.EXTENDED_CLIPBOARD_BLEND_SHAPE_GET_COPY_DATA_LIST,
                    Aliases.EXTENDED_SHAPE_COPY_DATA_CLASS,
                    Aliases.EXTENDED_SHAPE_COPY_DATA_GET_GUID,
                    Aliases.EXTENDED_SHAPE_COPY_DATA_IS_COMPATIBLE,
                    Aliases.EXTENDED_COPY_PASTE_UTIL_INSTANCE,
                    Aliases.EXTENDED_CONTROLLABLE_INSTANCE_GET_INTERPOLATED_FORM,
                    Aliases.EXTENDED_COPYABLE_COPY_DEFAULT));
    private static final Set<String> BLEND_SHAPE_CLIPBOARD_V50_ALIASES = Set.of(
            Aliases.EXTENDED_COPY_PASTE_V50_BLEND_SHAPE_ENTRY,
            Aliases.EXTENDED_COPY_PASTE_V50_BLEND_PASTE,
            Aliases.EXTENDED_SHAPE_COPY_DATA_V50_SET_DST_CACHE,
            Aliases.EXTENDED_SHAPE_COPY_DATA_V50_SET_DST_BACKUP);
    private static final Set<String> BLEND_SHAPE_CLIPBOARD_V52_ALIASES = Set.of(
            Aliases.EXTENDED_COPY_PASTE_V52_BLEND_SHAPE_ENTRY,
            Aliases.EXTENDED_COPY_PASTE_V52_APPLY_MAP,
            Aliases.EXTENDED_COPY_PASTE_V52_CACHE_ENTRY_CTOR);
    private static final Set<String> CREATE_YURE_ALIASES = Set.of(
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS,
            Aliases.EXTENDED_PARAMETER_GET_ID,
            Aliases.EXTENDED_ID_GET_ID_STRING,
            Aliases.EXTENDED_WARP_DEFORMER_CLASS,
            Aliases.EXTENDED_CONTROLLABLE_GET_ID);
    static final String ATLAS_GET_LOCK = "cubism.editor-command.extended.texture-atlas.get-lock-cached-atlas-image";
    static final String ATLAS_SET_LOCK = "cubism.editor-command.extended.texture-atlas.set-lock-cached-atlas-image";
    static final String ATLAS_SET_DIRTY = "cubism.editor-command.extended.texture-atlas.set-dirty-cached-atlas-image";
    static final String ATLAS_UPDATE_TEXTURE = "cubism.editor-command.extended.texture-atlas.update-texture";
    static final String ATLAS_SETUP_CACHE = "cubism.editor-command.extended.texture-atlas.setup-cache-image";
    static final String EDITOR_TEX_COMPANION = "cubism.editor-command.extended.editor-texture.companion";
    static final String EDITOR_TEX_CREATE_ATLAS = "cubism.editor-command.extended.editor-texture.create-atlas";
    static final String EDITOR_TEX_INSERT_VISIBLE = "cubism.editor-command.extended.editor-texture.auto-insert-visible";
    static final String EDITOR_TEX_INSERT_ALL = "cubism.editor-command.extended.editor-texture.auto-insert-all";
    static final String EDITOR_TEX_INSERT_NONE = "cubism.editor-command.extended.editor-texture.auto-insert-none";
    static final String EDITOR_TEX_LAYOUT_CTOR = "cubism.editor-command.extended.editor-texture.layout-setting.ctor";
    static final String EDITOR_TEX_AUTO_LAYOUT =
            "cubism.editor-command.extended.editor-texture.layout-setting.get-auto-layout";
    static final String AUTO_LAYOUT_SET_MARGIN = "cubism.editor-command.extended.atlas-auto-layout.set-margin";
    static final String AUTO_LAYOUT_SET_ALLOW_ROTATION =
            "cubism.editor-command.extended.atlas-auto-layout.set-allow-rotation";
    static final String AUTO_LAYOUT_SET_USE_MODEL_IMAGE_BOUNDS =
            "cubism.editor-command.extended.atlas-auto-layout.set-use-model-image-bounds";
    static final String AUTO_LAYOUT_SET_SCALE = "cubism.editor-command.extended.atlas-auto-layout.set-scale";
    static final String AUTO_LAYOUT_UNDO_MANAGER_CTOR =
            "cubism.editor-command.extended.atlas-auto-layout.undo-manager.ctor";
    static final String AUTO_LAYOUT_PAGE_STATE_CTOR =
            "cubism.editor-command.extended.atlas-auto-layout.page-state.ctor";
    static final String AUTO_LAYOUT_PAGE_STATE_GET_CONTAINER =
            "cubism.editor-command.extended.atlas-auto-layout.page-state.get-container";
    static final String AUTO_LAYOUT_TARGET_CTOR = "cubism.editor-command.extended.atlas-auto-layout.target.ctor";
    static final String AUTO_LAYOUT_TARGET_GET_ITEMS =
            "cubism.editor-command.extended.atlas-auto-layout.target.get-items";
    static final String AUTO_LAYOUT_ITEM_CTOR = "cubism.editor-command.extended.atlas-auto-layout.item.ctor";
    static final String AUTO_LAYOUT_ENGINE_CTOR = "cubism.editor-command.extended.atlas-auto-layout.engine.ctor";
    static final String AUTO_LAYOUT_ENGINE_EXECUTE = "cubism.editor-command.extended.atlas-auto-layout.engine.execute";
    static final String AUTO_LAYOUT_CANCEL_FLAG_CTOR =
            "cubism.editor-command.extended.atlas-auto-layout.cancel-flag.ctor";
    static final String ATLAS_GET_MODEL_IMAGES = "cubism.editor-command.extended.texture-atlas.get-model-images";
    static final String MODEL_IMAGE_ENTRY_GET_MODEL_IMAGE =
            "cubism.editor-command.extended.model-image-entry.get-model-image";
    static final String MODEL_IMAGE_ENTRY_SETUP_TRANSFORM =
            "cubism.editor-command.extended.model-image-entry.setup-transform";
    static final String EDIT_LAYER_MODEL_IMAGE_CTOR = "cubism.editor-command.extended.edit-layer-model-image.ctor";
    static final String EDIT_LAYER_MODEL_IMAGE_SET_ATLAS =
            "cubism.editor-command.extended.edit-layer-model-image.set-atlas";
    static final String EDIT_LAYER_MODEL_IMAGE_SET_ENTRY =
            "cubism.editor-command.extended.edit-layer-model-image.set-entry";
    static final String EDIT_LAYER_MODEL_IMAGE_SET_MODEL_IMAGE =
            "cubism.editor-command.extended.edit-layer-model-image.set-model-image";
    static final String CONTAINER_LAYER_ADD_CHILD = "cubism.editor-command.extended.container-layer.add-child";
    static final String LAYER_REF_GET_TRANSFORM = "cubism.editor-command.extended.layer-ref.get-transform-to-parent";
    static final String CAFFINE_CTOR_AWT = "cubism.editor-command.extended.caffine.ctor-awt";
    static final String ATLAS_UNDO_CREATE = "cubism.editor-command.extended.texture-atlas.undo-create";
    static final String SIMPLE_UNDO_FORCE_REDO = "cubism.editor-command.extended.simple-undoable.force-redo";
    static final String UNDOABLE_ADD_LISTENER = "cubism.editor-command.extended.undoable.add-listener";
    static final String UNDO_LISTENER_CLASS = "cubism.editor-command.extended.undo-listener.class";
    static final String TEX_MGR_TO_ATLAS = "cubism.editor-command.extended.texture-manager.change-input-to-atlas";
    static final String TEX_MGR_TO_MODEL_IMAGE =
            "cubism.editor-command.extended.texture-manager.change-input-to-model-image";
    static final String TEX_MGR_REINIT_INPUT = "cubism.editor-command.extended.texture-manager.reinit-input";
    static final String TEX_MGR_REMOVE_ALL = "cubism.editor-command.extended.texture-manager.remove-all-texture-atlas";
    static final String COMPLETE_PACK_REPAINT = "cubism.editor-command.extended.complete-pack.repaint-canvas";

    private static final Set<String> TEXTURE_ATLAS_ALIASES = Set.of(
            Aliases.EXTENDED_MODEL_SOURCE_GET_TEXTURE_MANAGER,
            Aliases.EXTENDED_MODEL_SOURCE_UPDATE_INSTANCES,
            Aliases.EXTENDED_TEXTURE_MANAGER_GET_TEXTURE_ATLASES,
            Aliases.EXTENDED_TEXTURE_ATLAS_CLASS,
            Aliases.EXTENDED_TEXTURE_ATLAS_GET_NAME,
            Aliases.EXTENDED_TEXTURE_ATLAS_SET_NAME,
            Aliases.EXTENDED_TEXTURE_ATLAS_GET_WIDTH,
            Aliases.EXTENDED_TEXTURE_ATLAS_SET_WIDTH,
            Aliases.EXTENDED_TEXTURE_ATLAS_GET_HEIGHT,
            Aliases.EXTENDED_TEXTURE_ATLAS_SET_HEIGHT,
            ATLAS_GET_LOCK,
            ATLAS_SET_LOCK,
            ATLAS_SET_DIRTY,
            ATLAS_UPDATE_TEXTURE,
            ATLAS_SETUP_CACHE,
            UNDOABLE_ADD_LISTENER,
            UNDO_LISTENER_CLASS,
            Aliases.EXTENDED_VIEW_CONTEXT_GET_COMPLETE_PACK,
            COMPLETE_PACK_REPAINT);
    private static final Set<String> TEXTURE_ATLAS_CREATE_ALIASES = union(
            TEXTURE_ATLAS_ALIASES,
            Set.of(
                    EDITOR_TEX_COMPANION,
                    EDITOR_TEX_CREATE_ATLAS,
                    EDITOR_TEX_INSERT_VISIBLE,
                    EDITOR_TEX_INSERT_ALL,
                    EDITOR_TEX_INSERT_NONE,
                    ATLAS_UNDO_CREATE,
                    SIMPLE_UNDO_FORCE_REDO,
                    TEX_MGR_TO_ATLAS,
                    TEX_MGR_TO_MODEL_IMAGE,
                    TEX_MGR_REINIT_INPUT,
                    TEX_MGR_REMOVE_ALL));
    private static final Set<String> TEXTURE_ATLAS_AUTO_LAYOUT_ALIASES = Set.of(
            EDITOR_TEX_LAYOUT_CTOR,
            EDITOR_TEX_AUTO_LAYOUT,
            AUTO_LAYOUT_SET_MARGIN,
            AUTO_LAYOUT_SET_ALLOW_ROTATION,
            AUTO_LAYOUT_SET_USE_MODEL_IMAGE_BOUNDS,
            AUTO_LAYOUT_SET_SCALE,
            AUTO_LAYOUT_UNDO_MANAGER_CTOR,
            AUTO_LAYOUT_PAGE_STATE_CTOR,
            AUTO_LAYOUT_PAGE_STATE_GET_CONTAINER,
            AUTO_LAYOUT_TARGET_CTOR,
            AUTO_LAYOUT_TARGET_GET_ITEMS,
            AUTO_LAYOUT_ITEM_CTOR,
            AUTO_LAYOUT_ENGINE_CTOR,
            AUTO_LAYOUT_ENGINE_EXECUTE,
            AUTO_LAYOUT_CANCEL_FLAG_CTOR,
            ATLAS_GET_MODEL_IMAGES,
            MODEL_IMAGE_ENTRY_GET_MODEL_IMAGE,
            MODEL_IMAGE_ENTRY_SETUP_TRANSFORM,
            EDIT_LAYER_MODEL_IMAGE_CTOR,
            EDIT_LAYER_MODEL_IMAGE_SET_ATLAS,
            EDIT_LAYER_MODEL_IMAGE_SET_ENTRY,
            EDIT_LAYER_MODEL_IMAGE_SET_MODEL_IMAGE,
            CONTAINER_LAYER_ADD_CHILD,
            LAYER_REF_GET_TRANSFORM,
            CAFFINE_CTOR_AWT);

    private static final YureDeformConfig.Spec DEFAULT_YURE_DEFORM_CONFIG =
            new YureDeformConfig.Spec(100.0f, 100.0f, 1.0f, 0.0);

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver extendedCommandResolver;
    private final VerifiedMemberResolver modelingCommandResolver;
    private final Consumer<AutoYure.BindingSpec> autoYureApplier;

    VerifiedWave2ModelingCommandExecutor(
            final VerifiedCommandSupport support,
            final VerifiedMemberResolver extendedCommandResolver,
            final VerifiedMemberResolver modelingCommandResolver) {
        this(support, extendedCommandResolver, modelingCommandResolver, null);
    }

    VerifiedWave2ModelingCommandExecutor(
            final VerifiedCommandSupport support,
            final VerifiedMemberResolver extendedCommandResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final Consumer<AutoYure.BindingSpec> autoYureApplier) {
        this.support = Objects.requireNonNull(support, "support");
        this.extendedCommandResolver = extendedCommandResolver;
        this.modelingCommandResolver = modelingCommandResolver;
        this.autoYureApplier = autoYureApplier;
    }

    @Override
    public Set<EditorParameterizedCommand> supportedCommands() {
        return SUPPORTED;
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest request, final Path resolvedFile) {
        return switch (request.command()) {
            case BLEND_SHAPE -> blendShape((EditorBlendShapeRequest) request);
            case CREATE_YURE -> createYure((EditorCreateYureRequest) request);
            case TEXTURE_ATLAS -> textureAtlas((EditorTextureAtlasRequest) request);
            default -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        };
    }

    private EditorCommandResult blendShape(final EditorBlendShapeRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        final boolean hasPropertyFilter = !request.properties().isEmpty();
        final boolean clipboardMode = request.sourceMode() == EditorBlendShapeRequest.SourceMode.CLIPBOARD;
        if (modelingCommandResolver == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        final Set<String> requiredAliases;
        final boolean v52ClipboardBranch;
        if (clipboardMode) {
            final boolean v52Authorized = extended.authorizesFeature(
                    EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                    EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                    BLEND_SHAPE_CLIPBOARD_V52_ALIASES);
            final boolean v50Authorized = !v52Authorized
                    && extended.authorizesFeature(
                            EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                            EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                            BLEND_SHAPE_CLIPBOARD_V50_ALIASES);
            if (!v52Authorized && !v50Authorized) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
            }
            v52ClipboardBranch = v52Authorized;
            final Set<String> branchAliases =
                    v52ClipboardBranch ? BLEND_SHAPE_CLIPBOARD_V52_ALIASES : BLEND_SHAPE_CLIPBOARD_V50_ALIASES;
            final Set<String> clipboardAliases = union(BLEND_SHAPE_CLIPBOARD_COMMON_ALIASES, branchAliases);
            requiredAliases = hasPropertyFilter
                    ? union(clipboardAliases, FormPropertySnapshot.RESTORE_ALIASES)
                    : clipboardAliases;
        } else {
            v52ClipboardBranch = false;
            requiredAliases = hasPropertyFilter ? BLEND_SHAPE_FILTER_ALIASES : BLEND_SHAPE_BASE_ALIASES;
        }
        if (!extended.authorizesFeature(
                EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                requiredAliases)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        support.requireModelingContextSelectors();
        support.requireCanvasEditSelectors();
        support.requireSimpleUndoSelectors();
        if (clipboardMode) {
            support.requireResolvable(Aliases.CANVAS_COMPLETE_PACK);
        }
        VerifiedCommandSupport.requireResolvable(extended, requiredAliases.toArray(String[]::new));
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver,
                Aliases.MODELING_SELECTOR,
                Aliases.MODELING_SELECTED_OBJECTS,
                Aliases.MODELING_UPDATE_MANAGER,
                Aliases.MODELING_UPDATE_INSPECTOR);
        final Object app = support.appInstance();
        if (app == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final GeneratedCommandExtendedCallSites ext = support.extendedCallSites(extended);
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode()) || context.model() == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<?> selected = support.selectedObjects(modelingCommandResolver, context.editMode());
        if (selected.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        if (clipboardMode) {
            return blendShapeFromClipboard(ext, app, context, selected, request, v52ClipboardBranch);
        }
        return blendShapeFromCalculatedForm(ext, context, selected, request);
    }

    private EditorCommandResult blendShapeFromCalculatedForm(
            final GeneratedCommandExtendedCallSites ext,
            final VerifiedCommandSupport.ModelingContext context,
            final List<?> selected,
            final EditorBlendShapeRequest request) {
        final List<BlendTarget> targets = new ArrayList<>();
        final Set<Object> seenKeyforms = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object obj : selected) {
            if (obj == null || !ext.extendedParameterControllableSourceClass().isInstance(obj)) {
                continue;
            }
            final Object guid = ext.extendedControllableGetGuid().invoke(obj);
            if (guid == null) {
                continue;
            }
            final Object instance = ext.extendedModelGetObject().invoke(context.model(), guid);
            if (instance == null) {
                continue;
            }
            final Object currentKeyform =
                    ext.extendedControllableInstanceGetCurrentKeyform().invoke(instance);
            final Object calculatedForm =
                    ext.extendedControllableInstanceGetCalculatedForm().invoke(instance);
            if (currentKeyform != null && calculatedForm != null && seenKeyforms.add(currentKeyform)) {
                final FormPropertySnapshot beforeSnapshot = FormPropertySnapshot.capture(ext, currentKeyform);
                final FormPropertySnapshot calculatedSnapshot = FormPropertySnapshot.capture(ext, calculatedForm);
                targets.add(new BlendTarget(currentKeyform, calculatedForm, beforeSnapshot, calculatedSnapshot));
            }
        }
        if (targets.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final float weight = request.blendWeight();
        final Set<EditorBlendShapeRequest.Property> properties = request.properties();
        final List<BlendTarget> changedTargets = targets.stream()
                .filter(target -> !target.isNoOp(weight, properties))
                .toList();
        if (changedTargets.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }
        final EditorCommandResult result = support.executeCanvasSimpleUndoEdit(
                context,
                request.commandId(),
                "Blend Shape",
                undoRegistrar -> {
                    for (BlendTarget target : changedTargets) {
                        undoRegistrar.admit(target.currentKeyform());
                    }
                    for (BlendTarget target : changedTargets) {
                        ext.extendedFormInterpolate().invoke(target.currentKeyform(), target.calculatedForm(), weight);
                        if (!properties.isEmpty()) {
                            target.beforeSnapshot().restoreExcludedProperties(ext, target.currentKeyform(), properties);
                        }
                    }
                    ext.extendedModelSourceUpdateInstances().invoke(context.modelSource());
                },
                () -> {
                    ext.extendedModelSourceUpdateInstances().invoke(context.modelSource());
                    for (BlendTarget target : changedTargets) {
                        final FormPropertySnapshot afterSnapshot =
                                FormPropertySnapshot.capture(ext, target.currentKeyform());
                        if (!target.beforeSnapshot().equals(afterSnapshot)) {
                            throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                                    "blendShape rollback unverified: keyform properties did not restore", null);
                        }
                    }
                });
        if (result.status() == EditorCommandResult.Status.EXECUTED) {
            support.refreshModelingInspector(modelingCommandResolver);
        }
        return result;
    }

    private EditorCommandResult blendShapeFromClipboard(
            final GeneratedCommandExtendedCallSites ext,
            final Object app,
            final VerifiedCommandSupport.ModelingContext context,
            final List<?> selected,
            final EditorBlendShapeRequest request,
            final boolean v52ClipboardBranch) {
        final List<Object> copyDataEntries = readClipboardBlendShapeEntries(ext, app);
        if (copyDataEntries.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<ClipboardBlendTarget> targets = new ArrayList<>();
        final Set<Object> seenKeyforms = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object obj : selected) {
            if (obj == null || !ext.extendedParameterControllableSourceClass().isInstance(obj)) {
                continue;
            }
            final Object guid = ext.extendedControllableGetGuid().invoke(obj);
            if (guid == null) {
                continue;
            }
            final Object instance = ext.extendedModelGetObject().invoke(context.model(), guid);
            if (instance == null) {
                continue;
            }
            final Object currentKeyform =
                    ext.extendedControllableInstanceGetCurrentKeyform().invoke(instance);
            if (currentKeyform == null || !seenKeyforms.add(currentKeyform)) {
                continue;
            }
            final Object matchedCopyData = matchClipboardCopyData(ext, copyDataEntries, guid, instance);
            if (matchedCopyData == null) {
                continue;
            }
            final FormPropertySnapshot beforeSnapshot = FormPropertySnapshot.capture(ext, currentKeyform);
            targets.add(new ClipboardBlendTarget(guid, instance, currentKeyform, matchedCopyData, beforeSnapshot));
        }
        if (targets.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final float weight = request.blendWeight();
        if (weight == 0.0f) {
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }
        final Set<EditorBlendShapeRequest.Property> properties = request.properties();
        final EditorCommandResult result = support.executeCanvasSimpleUndoEdit(
                context,
                request.commandId(),
                "Blend Shape",
                undoRegistrar -> {
                    for (ClipboardBlendTarget target : targets) {
                        undoRegistrar.admit(target.currentKeyform());
                    }
                    final Object util = ext.extendedCopyPasteUtilInstance().readStatic();
                    if (util == null) {
                        throw new IllegalStateException("ModelingUtil_CopyAndPaste singleton is null");
                    }
                    if (v52ClipboardBranch) {
                        final Map<Object, Object> blendMap = new LinkedHashMap<>(targets.size());
                        final List<Object> cacheEntries = new ArrayList<>(targets.size());
                        for (ClipboardBlendTarget target : targets) {
                            blendMap.put(target.instance(), target.copyData());
                            final Object currentClone = cloneHostForm(ext, target.currentKeyform());
                            final Object interpolatedClone = cloneInterpolatedHostForm(ext, target.instance());
                            cacheEntries.add(ext.extendedCopyPasteV52CacheEntryCtor()
                                    .construct(
                                            target.guid(), target.currentKeyform(), currentClone, interpolatedClone));
                        }
                        ext.extendedCopyPasteV52ApplyMap().invoke(util, blendMap, weight, cacheEntries, false);
                    } else {
                        final List<Object> copyDataList = new ArrayList<>(targets.size());
                        final List<Object> targetInstances = new ArrayList<>(targets.size());
                        final List<Object> baseForms = new ArrayList<>(targets.size());
                        try {
                            for (ClipboardBlendTarget target : targets) {
                                final Object currentClone = cloneHostForm(ext, target.currentKeyform());
                                ext.extendedShapeCopyDataV50SetDstCache()
                                        .invoke(target.copyData(), target.currentKeyform());
                                ext.extendedShapeCopyDataV50SetDstBackup().invoke(target.copyData(), currentClone);
                                copyDataList.add(target.copyData());
                                targetInstances.add(target.instance());
                                baseForms.add(cloneInterpolatedHostForm(ext, target.instance()));
                            }
                            ext.extendedCopyPasteV50BlendPaste()
                                    .invoke(util, copyDataList, weight, targetInstances, baseForms);
                        } finally {
                            for (ClipboardBlendTarget target : targets) {
                                ext.extendedShapeCopyDataV50SetDstCache().invoke(target.copyData(), (Object) null);
                                ext.extendedShapeCopyDataV50SetDstBackup().invoke(target.copyData(), (Object) null);
                            }
                        }
                    }
                    if (!properties.isEmpty()) {
                        for (ClipboardBlendTarget target : targets) {
                            target.beforeSnapshot().restoreExcludedProperties(ext, target.currentKeyform(), properties);
                        }
                    }
                    ext.extendedModelSourceUpdateInstances().invoke(context.modelSource());
                },
                () -> {
                    ext.extendedModelSourceUpdateInstances().invoke(context.modelSource());
                    for (ClipboardBlendTarget target : targets) {
                        final FormPropertySnapshot afterSnapshot =
                                FormPropertySnapshot.capture(ext, target.currentKeyform());
                        if (!target.beforeSnapshot().equals(afterSnapshot)) {
                            throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                                    "blendShape clipboard rollback unverified: keyform properties did not restore",
                                    null);
                        }
                    }
                });
        if (result.status() == EditorCommandResult.Status.EXECUTED) {
            support.refreshModelingInspector(modelingCommandResolver);
        }
        return result;
    }

    private List<Object> readClipboardBlendShapeEntries(final GeneratedCommandExtendedCallSites ext, final Object app) {
        final Object completePack =
                support.callSites(support.resolver()).canvasCompletePack().invoke(app);
        if (completePack == null) {
            return List.of();
        }
        final Object rawClipboard = ext.extendedCompletePackGetClipboard().invoke(completePack);
        if (!(rawClipboard instanceof Clipboard clipboard)) {
            return List.of();
        }
        final Transferable contents = clipboard.getContents(null);
        if (contents == null) {
            return List.of();
        }
        final Object rawFlavor = ext.extendedClipboardTransferableGetFlavor().invokeStatic();
        if (!(rawFlavor instanceof DataFlavor flavor) || !contents.isDataFlavorSupported(flavor)) {
            return List.of();
        }
        final Object transferData;
        try {
            transferData = contents.getTransferData(flavor);
        } catch (UnsupportedFlavorException | IOException unavailable) {
            return List.of();
        }
        if (transferData == null || !ext.extendedClipboardTransferableClass().isInstance(transferData)) {
            return List.of();
        }
        final Object clipboardData = ext.extendedClipboardTransferableGetData().invoke(transferData);
        if (clipboardData == null || !ext.extendedClipboardBlendShapeClass().isInstance(clipboardData)) {
            return List.of();
        }
        final Object rawList = ext.extendedClipboardBlendShapeGetCopyDataList().invoke(clipboardData);
        if (!(rawList instanceof List<?> list) || list.isEmpty()) {
            return List.of();
        }
        final List<Object> entries = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item != null && ext.extendedShapeCopyDataClass().isInstance(item)) {
                entries.add(item);
            }
        }
        return List.copyOf(entries);
    }

    private static Object matchClipboardCopyData(
            final GeneratedCommandExtendedCallSites ext,
            final List<Object> copyDataEntries,
            final Object targetGuid,
            final Object targetInstance) {
        for (Object entry : copyDataEntries) {
            final Object entryGuid = ext.extendedShapeCopyDataGetGuid().invoke(entry);
            if (Objects.equals(targetGuid, entryGuid)
                    && Boolean.TRUE.equals(
                            ext.extendedShapeCopyDataIsCompatible().invoke(entry, targetInstance))) {
                return entry;
            }
        }
        if (copyDataEntries.size() == 1) {
            final Object single = copyDataEntries.get(0);
            if (Boolean.TRUE.equals(ext.extendedShapeCopyDataIsCompatible().invoke(single, targetInstance))) {
                return single;
            }
        }
        return null;
    }

    private static Object cloneHostForm(final GeneratedCommandExtendedCallSites ext, final Object form) {
        final Object cloned = ext.extendedCopyableCopyDefault().invokeStatic(form, null, 1, null);
        if (cloned == null) {
            throw new IllegalStateException("Host form clone returned null");
        }
        return cloned;
    }

    private static Object cloneInterpolatedHostForm(
            final GeneratedCommandExtendedCallSites ext, final Object instance) {
        final Object interpolated =
                ext.extendedControllableInstanceGetInterpolatedForm().invoke(instance);
        if (interpolated == null) {
            throw new IllegalStateException("Host returned null interpolated form");
        }
        return cloneHostForm(ext, interpolated);
    }

    private static Set<String> union(final Set<String> first, final Set<String> second) {
        final Set<String> merged = new LinkedHashSet<>(first.size() + second.size());
        merged.addAll(first);
        merged.addAll(second);
        return Set.copyOf(merged);
    }

    private record BlendTarget(
            Object currentKeyform,
            Object calculatedForm,
            FormPropertySnapshot beforeSnapshot,
            FormPropertySnapshot calculatedSnapshot) {
        boolean isNoOp(final float weight, final Set<EditorBlendShapeRequest.Property> properties) {
            if (weight == 0.0f || currentKeyform == calculatedForm) {
                return true;
            }
            if (!beforeSnapshot.hasAnyCapturedState() && !calculatedSnapshot.hasAnyCapturedState()) {
                return false;
            }
            return beforeSnapshot.matchesForProperties(calculatedSnapshot, properties);
        }
    }

    private record ClipboardBlendTarget(
            Object guid,
            Object instance,
            Object currentKeyform,
            Object copyData,
            FormPropertySnapshot beforeSnapshot) {}

    private EditorCommandResult createYure(final EditorCreateYureRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        if (modelingCommandResolver == null
                || autoYureApplier == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        CREATE_YURE_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        support.requireModelingContextSelectors();
        VerifiedCommandSupport.requireResolvable(extended, CREATE_YURE_ALIASES.toArray(String[]::new));
        VerifiedCommandSupport.requireResolvable(
                modelingCommandResolver, Aliases.MODELING_SELECTOR, Aliases.MODELING_SELECTED_OBJECTS);
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final YureRootDirection rootDirection = parseYureRootDirection(request.rootDirection());
        if (rootDirection == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final GeneratedCommandExtendedCallSites ext = support.extendedCallSites(extended);
        final ParameterId targetParameterId =
                resolveTargetParameterId(ext, context.modelSource(), request.parameterId());
        if (targetParameterId == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<?> selected = support.selectedObjects(modelingCommandResolver, context.editMode());
        final List<DeformerId> warpDeformerIds = new ArrayList<>();
        for (Object obj : selected) {
            if (obj != null && ext.extendedWarpDeformerClass().isInstance(obj)) {
                final Object idObj = ext.extendedControllableGetId().invoke(obj);
                final Object idStr =
                        idObj == null ? null : ext.extendedIdGetIdString().invoke(idObj);
                if (idStr instanceof String text && !text.isBlank()) {
                    warpDeformerIds.add(new DeformerId(text));
                }
            }
        }
        if (warpDeformerIds.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final YureDeformConfig.Spec leftConfig =
                request.leftConfig() != null ? request.leftConfig() : DEFAULT_YURE_DEFORM_CONFIG;
        final YureDeformConfig.Spec rightConfig = request.rightConfig() != null ? request.rightConfig() : leftConfig;
        final AutoYureConfig.Spec yureConfig = new AutoYureConfig.Spec(
                leftConfig, rightConfig, request.syncLeftRight(), rootDirection, request.flip());
        for (DeformerId deformerId : warpDeformerIds) {
            try {
                autoYureApplier.accept(new AutoYure.BindingSpec(deformerId, targetParameterId, yureConfig));
            } catch (UnsupportedOperationException unsupported) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
            } catch (IllegalArgumentException | NoSuchElementException invalid) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private static ParameterId resolveTargetParameterId(
            final GeneratedCommandExtendedCallSites ext, final Object modelSource, final String requestedParameterId) {
        final Object rawParameters = ext.extendedModelSourceGetAllParameters().invoke(modelSource);
        if (!(rawParameters instanceof List<?> parameters) || parameters.isEmpty()) {
            return null;
        }
        if (requestedParameterId != null) {
            for (Object parameter : parameters) {
                if (parameter == null) {
                    continue;
                }
                final Object idObj = ext.extendedParameterGetId().invoke(parameter);
                final Object idStr =
                        idObj == null ? null : ext.extendedIdGetIdString().invoke(idObj);
                if (requestedParameterId.equals(idStr)) {
                    return new ParameterId(requestedParameterId);
                }
            }
            return null;
        }
        for (Object parameter : parameters) {
            if (parameter == null) {
                continue;
            }
            final Object idObj = ext.extendedParameterGetId().invoke(parameter);
            final Object idStr =
                    idObj == null ? null : ext.extendedIdGetIdString().invoke(idObj);
            if (idStr instanceof String text && !text.isBlank()) {
                return new ParameterId(text);
            }
        }
        return null;
    }

    private static YureRootDirection parseYureRootDirection(final String rawDirection) {
        if (rawDirection == null || rawDirection.isBlank()) {
            return null;
        }
        return switch (rawDirection.trim().toUpperCase(Locale.ROOT)) {
            case "TOP" -> YureRootDirection.TOP;
            case "RIGHT" -> YureRootDirection.RIGHT;
            case "BOTTOM" -> YureRootDirection.BOTTOM;
            case "LEFT" -> YureRootDirection.LEFT;
            default -> null;
        };
    }

    private EditorCommandResult textureAtlas(final EditorTextureAtlasRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        TEXTURE_ATLAS_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        support.requireModelingContextSelectors();
        support.requireCanvasEditSelectors();
        support.requireSimpleUndoSelectors();
        VerifiedCommandSupport.requireResolvable(extended, TEXTURE_ATLAS_ALIASES.toArray(String[]::new));
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object textureManager = support.extendedCallSites(extended)
                .extendedModelSourceGetTextureManager()
                .invoke(context.modelSource());
        if (textureManager == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final GeneratedCommandExtendedCallSites ext = support.extendedCallSites(extended);
        final Object rawAtlases = ext.extendedTextureManagerGetTextureAtlases().invoke(textureManager);
        if (!(rawAtlases instanceof List<?> atlases)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        if (atlases.isEmpty()) {
            return createFirstTextureAtlas(extended, ext, context, textureManager, request);
        }
        return updateExistingTextureAtlas(extended, ext, context, atlases, request);
    }

    private EditorCommandResult createFirstTextureAtlas(
            final VerifiedMemberResolver extended,
            final GeneratedCommandExtendedCallSites ext,
            final VerifiedCommandSupport.ModelingContext context,
            final Object textureManager,
            final EditorTextureAtlasRequest request) {
        if (request.targetAtlasName() != null
                || (request.targetAtlasIndex() != null && request.targetAtlasIndex() != 0)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final boolean runAutoLayout = request.autoInsertType() != EditorTextureAtlasRequest.AutoInsertType.NONE
                && request.autoLayout().enabled();
        final Set<String> requiredAliases = runAutoLayout
                ? union(TEXTURE_ATLAS_CREATE_ALIASES, TEXTURE_ATLAS_AUTO_LAYOUT_ALIASES)
                : TEXTURE_ATLAS_CREATE_ALIASES;
        if (!extended.authorizesFeature(
                EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                requiredAliases)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        VerifiedCommandSupport.requireResolvable(extended, requiredAliases.toArray(String[]::new));
        final List<Object> beforeAtlases = List.of();
        final int undoPosBefore = support.undoPosition(context.editMode());
        final Object groupUndo = support.beginCanvasEdit(context, "Texture Atlas");
        boolean undoAdmitted = false;
        try {
            final Object editorTextureCompanion =
                    ext.extendedEditorTextureCompanion().readStatic();
            final Object insertType = resolveAutoInsertType(ext, request.autoInsertType());
            if (editorTextureCompanion == null || insertType == null) {
                throw new IllegalStateException("Native texture atlas creation entrypoints returned null");
            }
            final Object createdAtlas = ext.extendedEditorTextureCreateAtlas()
                    .invoke(
                            editorTextureCompanion,
                            context.modelSource(),
                            request.atlasName(),
                            request.width(),
                            request.height(),
                            insertType);
            if (createdAtlas == null || !ext.extendedTextureAtlasClass().isInstance(createdAtlas)) {
                throw new IllegalStateException("Native texture atlas creation did not return a CTextureAtlas");
            }
            if (runAutoLayout) {
                runNativeAtlasAutoLayout(ext, createdAtlas, request);
            }
            rebuildAtlasCache(ext, createdAtlas);
            final Object rawAfter =
                    ext.extendedTextureManagerGetTextureAtlases().invoke(textureManager);
            if (!(rawAfter instanceof List<?> afterList) || afterList.isEmpty()) {
                throw new IllegalStateException("Texture atlas manager remained empty after creation");
            }
            final List<Object> afterAtlases = new ArrayList<>(afterList);
            final Object atlasUndo = ext.extendedTextureAtlasUndoCreate()
                    .construct("Texture Atlas", context.modelSource(), beforeAtlases, afterAtlases);
            ext.extendedSimpleUndoableForceRedo().invoke(atlasUndo);
            support.admitUndoable(groupUndo, "Texture Atlas", atlasUndo);
            undoAdmitted = true;
            registerCreateUndoRedoListener(extended, ext, context, textureManager, atlasUndo);
            ext.extendedTextureManagerChangeInputToAtlas().invoke(textureManager);
            ext.extendedTextureManagerReinitInput().invoke(textureManager);
            verifyAtlasReadback(ext, createdAtlas, request.atlasName(), request.width(), request.height());
            refreshModelAndCanvas(ext, context);
            support.endCanvasEditAndMarkDirty(context);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and readback unified in single boundary with fatal original preserved
            final boolean admitted = undoAdmitted;
            throw support.rollbackOrThrow(context.editMode(), undoPosBefore, failure, () -> {
                if (!admitted) {
                    ext.extendedTextureManagerRemoveAllTextureAtlas().invoke(textureManager);
                    ext.extendedTextureManagerChangeInputToModelImage().invoke(textureManager);
                    ext.extendedTextureManagerReinitInput().invoke(textureManager);
                    refreshModelAndCanvas(ext, context);
                }
                final Object afterRollback =
                        ext.extendedTextureManagerGetTextureAtlases().invoke(textureManager);
                if (!(afterRollback instanceof List<?> remaining) || !remaining.isEmpty()) {
                    throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                            "texture atlas creation rollback unverified: remaining=" + afterRollback, null);
                }
            });
        }
    }

    private static Object resolveAutoInsertType(
            final GeneratedCommandExtendedCallSites ext, final EditorTextureAtlasRequest.AutoInsertType insertType) {
        return switch (insertType) {
            case VISIBLE -> ext.extendedEditorTextureAutoInsertVisible().readStatic();
            case ALL -> ext.extendedEditorTextureAutoInsertAll().readStatic();
            case NONE -> ext.extendedEditorTextureAutoInsertNone().readStatic();
        };
    }

    private static void runNativeAtlasAutoLayout(
            final GeneratedCommandExtendedCallSites ext,
            final Object createdAtlas,
            final EditorTextureAtlasRequest request) {
        final Object rawEntries = ext.extendedTextureAtlasGetModelImages().invoke(createdAtlas);
        if (!(rawEntries instanceof List<?> entries) || entries.isEmpty()) {
            return;
        }
        final Object layoutSetting =
                ext.extendedEditorTextureLayoutSettingCtor().construct();
        final Object autoLayout =
                ext.extendedEditorTextureLayoutSettingGetAutoLayout().invoke(layoutSetting);
        if (autoLayout == null) {
            throw new IllegalStateException("Native texture atlas auto-layout config returned null");
        }
        final EditorTextureAtlasRequest.AutoLayoutConfig config = request.autoLayout();
        if (config.margin() != null) {
            ext.extendedAtlasAutoLayoutSetMargin().invoke(autoLayout, config.margin());
        }
        if (config.allowRotation() != null) {
            ext.extendedAtlasAutoLayoutSetAllowRotation().invoke(autoLayout, config.allowRotation());
        }
        if (config.useModelImageBounds() != null) {
            ext.extendedAtlasAutoLayoutSetUseModelImageBounds().invoke(autoLayout, config.useModelImageBounds());
        }
        if (config.scale() != null) {
            ext.extendedAtlasAutoLayoutSetScale().invoke(autoLayout, config.scale());
        }
        final Object undoManager = ext.extendedAtlasAutoLayoutUndoManagerCtor().construct();
        final Object pageState = ext.extendedAtlasAutoLayoutPageStateCtor()
                .construct(
                        createdAtlas,
                        Integer.valueOf(0),
                        request.atlasName(),
                        Integer.valueOf(request.width()),
                        Integer.valueOf(request.height()),
                        undoManager);
        final Object container =
                ext.extendedAtlasAutoLayoutPageStateGetContainer().invoke(pageState);
        final Object layoutTarget = ext.extendedAtlasAutoLayoutTargetCtor().construct(pageState);
        final Object rawItems = ext.extendedAtlasAutoLayoutTargetGetItems().invoke(layoutTarget);
        if (container == null || !(rawItems instanceof List<?> itemsList)) {
            throw new IllegalStateException("Native texture atlas auto-layout target initialization failed");
        }
        final List<Object> layerRefs = new ArrayList<>(entries.size());
        for (Object entry : entries) {
            final Object modelImage = ext.extendedModelImageEntryGetModelImage().invoke(entry);
            if (modelImage == null) {
                throw new IllegalStateException("Texture atlas entry has null model image");
            }
            final Object layer = ext.extendedEditLayerModelImageCtor().construct();
            ext.extendedEditLayerModelImageSetAtlas().invoke(layer, createdAtlas);
            ext.extendedEditLayerModelImageSetEntry().invoke(layer, entry);
            ext.extendedEditLayerModelImageSetModelImage().invoke(layer, modelImage);
            final Object layerRef = ext.extendedContainerLayerAddChild().invoke(container, layer);
            if (layerRef == null) {
                throw new IllegalStateException("Native atlas container failed to register edit layer");
            }
            layerRefs.add(layerRef);
            final Object layoutItem = ext.extendedAtlasAutoLayoutItemCtor().construct(layer);
            appendRawListEntry(itemsList, layoutItem);
        }
        final Object engine =
                ext.extendedAtlasAutoLayoutEngineCtor().construct(autoLayout, layoutTarget, Boolean.FALSE);
        final Object cancelFlag = ext.extendedAtlasAutoLayoutCancelFlagCtor().construct();
        final Object packed = ext.extendedAtlasAutoLayoutEngineExecute().invoke(engine, cancelFlag);
        if (!Boolean.TRUE.equals(packed)) {
            throw new IllegalStateException("Native texture atlas auto-layout returned false");
        }
        for (int i = 0; i < entries.size(); i++) {
            final Object rawTransform =
                    ext.extendedLayerRefGetTransformToParent().invoke(layerRefs.get(i));
            if (rawTransform == null) {
                throw new IllegalStateException("Native texture atlas auto-layout produced null layer transform");
            }
            final Object cAffine = ext.extendedCAffineCtorAwt().construct(rawTransform);
            ext.extendedModelImageEntrySetupTransform().invoke(entries.get(i), cAffine);
        }
    }

    private static void appendRawListEntry(final List<?> list, final Object element) {
        try {
            HostHandleBinder.invokeMethod(
                    HostHandleBinder.publicMethod(List.class, "add", Object.class), list, element);
        } catch (ReflectiveOperationException failure) {
            final Throwable cause = failure.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Failed to append native texture atlas auto-layout item", failure);
        }
    }

    private EditorCommandResult updateExistingTextureAtlas(
            final VerifiedMemberResolver extended,
            final GeneratedCommandExtendedCallSites ext,
            final VerifiedCommandSupport.ModelingContext context,
            final List<?> atlases,
            final EditorTextureAtlasRequest request) {
        final Object atlas = resolveTargetAtlas(ext, atlases, request);
        if (atlas == null || !ext.extendedTextureAtlasClass().isInstance(atlas)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final String oldName = (String) ext.extendedTextureAtlasGetName().invoke(atlas);
        final int oldWidth = (Integer) ext.extendedTextureAtlasGetWidth().invoke(atlas);
        final int oldHeight = (Integer) ext.extendedTextureAtlasGetHeight().invoke(atlas);
        final boolean wasLocked = Boolean.TRUE.equals(
                ext.extendedTextureAtlasGetLockCachedAtlasImage().invoke(atlas));
        final boolean sizeChanged = oldWidth != request.width() || oldHeight != request.height();
        final int undoPosBefore = support.undoPosition(context.editMode());
        final Object groupUndo = support.beginCanvasEdit(context, "Texture Atlas");
        try {
            final Object simpleUndo = support.admitSimpleUndo(groupUndo, "Texture Atlas", atlas);
            registerUpdateUndoRedoListener(extended, ext, context, atlas, simpleUndo);
            if (sizeChanged && wasLocked) {
                ext.extendedTextureAtlasSetLockCachedAtlasImage().invoke(atlas, Boolean.FALSE);
            }
            ext.extendedTextureAtlasSetName().invoke(atlas, request.atlasName());
            ext.extendedTextureAtlasSetWidth().invoke(atlas, request.width());
            ext.extendedTextureAtlasSetHeight().invoke(atlas, request.height());
            rebuildAtlasCache(ext, atlas);
            if (sizeChanged && wasLocked) {
                ext.extendedTextureAtlasSetLockCachedAtlasImage().invoke(atlas, Boolean.TRUE);
            }
            verifyAtlasReadback(ext, atlas, request.atlasName(), request.width(), request.height());
            if (Boolean.TRUE.equals(
                            ext.extendedTextureAtlasGetLockCachedAtlasImage().invoke(atlas))
                    != wasLocked) {
                throw new IllegalStateException("Texture atlas lockCachedAtlasImage readback mismatch");
            }
            refreshModelAndCanvas(ext, context);
            support.endCanvasEditAndMarkDirty(context);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and readback unified in single boundary with fatal original preserved
            throw support.rollbackOrThrow(context.editMode(), undoPosBefore, failure, () -> {
                final String nameAfter =
                        (String) ext.extendedTextureAtlasGetName().invoke(atlas);
                final int widthAfter =
                        (Integer) ext.extendedTextureAtlasGetWidth().invoke(atlas);
                final int heightAfter =
                        (Integer) ext.extendedTextureAtlasGetHeight().invoke(atlas);
                final boolean lockedAfter = Boolean.TRUE.equals(
                        ext.extendedTextureAtlasGetLockCachedAtlasImage().invoke(atlas));
                if (!Objects.equals(oldName, nameAfter)
                        || widthAfter != oldWidth
                        || heightAfter != oldHeight
                        || lockedAfter != wasLocked) {
                    throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                            "texture atlas rollback unverified: name=" + nameAfter + " size=" + widthAfter + "x"
                                    + heightAfter + " locked=" + lockedAfter + " expected name=" + oldName + " size="
                                    + oldWidth + "x" + oldHeight + " locked=" + wasLocked,
                            null);
                }
            });
        }
    }

    private static void rebuildAtlasCache(final GeneratedCommandExtendedCallSites ext, final Object atlas) {
        ext.extendedTextureAtlasSetDirtyCachedAtlasImage().invoke(atlas, Boolean.TRUE);
        ext.extendedTextureAtlasSetupCacheImage().invoke(atlas, Boolean.TRUE, null);
        ext.extendedTextureAtlasUpdateTexture().invoke(atlas, Boolean.FALSE, Boolean.TRUE, null);
    }

    private static void rebuildAtlasCachePreservingLock(
            final GeneratedCommandExtendedCallSites ext, final Object atlas) {
        final boolean locked = Boolean.TRUE.equals(
                ext.extendedTextureAtlasGetLockCachedAtlasImage().invoke(atlas));
        if (locked) {
            ext.extendedTextureAtlasSetLockCachedAtlasImage().invoke(atlas, Boolean.FALSE);
        }
        try {
            rebuildAtlasCache(ext, atlas);
        } finally {
            if (locked) {
                ext.extendedTextureAtlasSetLockCachedAtlasImage().invoke(atlas, Boolean.TRUE);
            }
        }
    }

    private static void refreshModelAndCanvas(
            final GeneratedCommandExtendedCallSites ext, final VerifiedCommandSupport.ModelingContext context) {
        ext.extendedModelSourceUpdateInstances().invoke(context.modelSource());
        final Object completePack = ext.extendedViewContextGetCompletePack().invoke(context.viewContext());
        if (completePack != null) {
            ext.extendedCompletePackRepaintCanvas().invoke(completePack, Boolean.TRUE);
        }
    }

    private static void registerCreateUndoRedoListener(
            final VerifiedMemberResolver extended,
            final GeneratedCommandExtendedCallSites ext,
            final VerifiedCommandSupport.ModelingContext context,
            final Object textureManager,
            final Object undoable) {
        final Object listener = extended.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
            final Object raw = ext.extendedTextureManagerGetTextureAtlases().invoke(textureManager);
            if (raw instanceof List<?> current && !current.isEmpty()) {
                for (final Object atlas : current) {
                    if (atlas != null && ext.extendedTextureAtlasClass().isInstance(atlas)) {
                        rebuildAtlasCachePreservingLock(ext, atlas);
                    }
                }
                ext.extendedTextureManagerChangeInputToAtlas().invoke(textureManager);
            } else {
                ext.extendedTextureManagerChangeInputToModelImage().invoke(textureManager);
            }
            ext.extendedTextureManagerReinitInput().invoke(textureManager);
            refreshModelAndCanvas(ext, context);
            return null;
        });
        ext.extendedUndoableAddListener().invoke(undoable, listener);
    }

    private static void registerUpdateUndoRedoListener(
            final VerifiedMemberResolver extended,
            final GeneratedCommandExtendedCallSites ext,
            final VerifiedCommandSupport.ModelingContext context,
            final Object atlas,
            final Object undoable) {
        final Object listener = extended.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
            rebuildAtlasCachePreservingLock(ext, atlas);
            refreshModelAndCanvas(ext, context);
            return null;
        });
        ext.extendedUndoableAddListener().invoke(undoable, listener);
    }

    private static void verifyAtlasReadback(
            final GeneratedCommandExtendedCallSites ext,
            final Object atlas,
            final String expectedName,
            final int expectedWidth,
            final int expectedHeight) {
        final String actualName = (String) ext.extendedTextureAtlasGetName().invoke(atlas);
        final int actualWidth = (Integer) ext.extendedTextureAtlasGetWidth().invoke(atlas);
        final int actualHeight = (Integer) ext.extendedTextureAtlasGetHeight().invoke(atlas);
        if (!expectedName.equals(actualName) || actualWidth != expectedWidth || actualHeight != expectedHeight) {
            throw new IllegalStateException("Texture atlas readback mismatch");
        }
    }

    private static Object resolveTargetAtlas(
            final GeneratedCommandExtendedCallSites ext,
            final List<?> atlases,
            final EditorTextureAtlasRequest request) {
        if (request.targetAtlasName() != null) {
            for (Object candidate : atlases) {
                if (candidate != null && ext.extendedTextureAtlasClass().isInstance(candidate)) {
                    final Object name = ext.extendedTextureAtlasGetName().invoke(candidate);
                    if (request.targetAtlasName().equals(name)) {
                        return candidate;
                    }
                }
            }
            return null;
        }
        if (request.targetAtlasIndex() != null) {
            final int index = request.targetAtlasIndex();
            return index >= 0 && index < atlases.size() ? atlases.get(index) : null;
        }
        return atlases.get(0);
    }
}
