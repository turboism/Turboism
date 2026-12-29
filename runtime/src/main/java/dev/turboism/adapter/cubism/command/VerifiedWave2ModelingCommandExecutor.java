package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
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
                    Aliases.EXTENDED_VIEW_CONTEXT_FORM_ANIMATION_VIEW,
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
    private static final Set<String> TEXTURE_ATLAS_ALIASES = Set.of(
            Aliases.EXTENDED_MODEL_SOURCE_GET_TEXTURE_MANAGER,
            Aliases.EXTENDED_TEXTURE_MANAGER_GET_TEXTURE_ATLASES,
            Aliases.EXTENDED_TEXTURE_ATLAS_CLASS,
            Aliases.EXTENDED_TEXTURE_ATLAS_GET_NAME,
            Aliases.EXTENDED_TEXTURE_ATLAS_SET_NAME,
            Aliases.EXTENDED_TEXTURE_ATLAS_GET_WIDTH,
            Aliases.EXTENDED_TEXTURE_ATLAS_SET_WIDTH,
            Aliases.EXTENDED_TEXTURE_ATLAS_GET_HEIGHT,
            Aliases.EXTENDED_TEXTURE_ATLAS_SET_HEIGHT);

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
        final Object viewContext =
                support.callSites(support.resolver()).canvasCurrentViewContext().invoke(app);
        if (viewContext == null
                || support.extendedCallSites(extended)
                        .extendedViewContextFormAnimationView()
                        .isInstance(viewContext)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode()) || context.model() == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<?> selected = support.selectedObjects(modelingCommandResolver, context.editMode());
        if (selected.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        if (clipboardMode) {
            return blendShapeFromClipboard(extended, app, context, selected, request, v52ClipboardBranch);
        }
        return blendShapeFromCalculatedForm(extended, context, selected, request);
    }

    private EditorCommandResult blendShapeFromCalculatedForm(
            final VerifiedMemberResolver extended,
            final VerifiedCommandSupport.ModelingContext context,
            final List<?> selected,
            final EditorBlendShapeRequest request) {
        final List<BlendTarget> targets = new ArrayList<>();
        final Set<Object> seenKeyforms = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object obj : selected) {
            if (obj == null
                    || !support.extendedCallSites(extended)
                            .extendedParameterControllableSourceClass()
                            .isInstance(obj)) {
                continue;
            }
            final Object guid = support.extendedCallSites(extended)
                    .extendedControllableGetGuid()
                    .invoke(obj);
            if (guid == null) {
                continue;
            }
            final Object instance =
                    support.extendedCallSites(extended).extendedModelGetObject().invoke(context.model(), guid);
            if (instance == null) {
                continue;
            }
            final Object currentKeyform = support.extendedCallSites(extended)
                    .extendedControllableInstanceGetCurrentKeyform()
                    .invoke(instance);
            final Object calculatedForm = support.extendedCallSites(extended)
                    .extendedControllableInstanceGetCalculatedForm()
                    .invoke(instance);
            if (currentKeyform != null && calculatedForm != null && seenKeyforms.add(currentKeyform)) {
                final FormPropertySnapshot beforeSnapshot =
                        FormPropertySnapshot.capture(support.extendedCallSites(extended), currentKeyform);
                final FormPropertySnapshot calculatedSnapshot =
                        FormPropertySnapshot.capture(support.extendedCallSites(extended), calculatedForm);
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
                        support.extendedCallSites(extended)
                                .extendedFormInterpolate()
                                .invoke(target.currentKeyform(), target.calculatedForm(), weight);
                        if (!properties.isEmpty()) {
                            target.beforeSnapshot()
                                    .restoreExcludedProperties(
                                            support.extendedCallSites(extended), target.currentKeyform(), properties);
                        }
                    }
                    support.extendedCallSites(extended)
                            .extendedModelSourceUpdateInstances()
                            .invoke(context.modelSource());
                },
                () -> {
                    support.extendedCallSites(extended)
                            .extendedModelSourceUpdateInstances()
                            .invoke(context.modelSource());
                    for (BlendTarget target : changedTargets) {
                        final FormPropertySnapshot afterSnapshot = FormPropertySnapshot.capture(
                                support.extendedCallSites(extended), target.currentKeyform());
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
            final VerifiedMemberResolver extended,
            final Object app,
            final VerifiedCommandSupport.ModelingContext context,
            final List<?> selected,
            final EditorBlendShapeRequest request,
            final boolean v52ClipboardBranch) {
        final List<Object> copyDataEntries = readClipboardBlendShapeEntries(extended, app);
        if (copyDataEntries.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<ClipboardBlendTarget> targets = new ArrayList<>();
        final Set<Object> seenKeyforms = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Object obj : selected) {
            if (obj == null
                    || !support.extendedCallSites(extended)
                            .extendedParameterControllableSourceClass()
                            .isInstance(obj)) {
                continue;
            }
            final Object guid = support.extendedCallSites(extended)
                    .extendedControllableGetGuid()
                    .invoke(obj);
            if (guid == null) {
                continue;
            }
            final Object instance =
                    support.extendedCallSites(extended).extendedModelGetObject().invoke(context.model(), guid);
            if (instance == null) {
                continue;
            }
            final Object currentKeyform = support.extendedCallSites(extended)
                    .extendedControllableInstanceGetCurrentKeyform()
                    .invoke(instance);
            if (currentKeyform == null || !seenKeyforms.add(currentKeyform)) {
                continue;
            }
            final Object matchedCopyData = matchClipboardCopyData(extended, copyDataEntries, guid, instance);
            if (matchedCopyData == null) {
                continue;
            }
            final FormPropertySnapshot beforeSnapshot =
                    FormPropertySnapshot.capture(support.extendedCallSites(extended), currentKeyform);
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
                    final Object util = support.extendedCallSites(extended)
                            .extendedCopyPasteUtilInstance()
                            .readStatic();
                    if (util == null) {
                        throw new IllegalStateException("ModelingUtil_CopyAndPaste singleton is null");
                    }
                    if (v52ClipboardBranch) {
                        final Map<Object, Object> blendMap = new LinkedHashMap<>(targets.size());
                        final List<Object> cacheEntries = new ArrayList<>(targets.size());
                        for (ClipboardBlendTarget target : targets) {
                            blendMap.put(target.instance(), target.copyData());
                            final Object currentClone = cloneHostForm(extended, target.currentKeyform());
                            final Object interpolatedClone = cloneInterpolatedHostForm(extended, target.instance());
                            cacheEntries.add(support.extendedCallSites(extended)
                                    .extendedCopyPasteV52CacheEntryCtor()
                                    .construct(
                                            target.guid(), target.currentKeyform(), currentClone, interpolatedClone));
                        }
                        support.extendedCallSites(extended)
                                .extendedCopyPasteV52ApplyMap()
                                .invoke(util, blendMap, weight, cacheEntries, false);
                    } else {
                        final List<Object> copyDataList = new ArrayList<>(targets.size());
                        final List<Object> targetInstances = new ArrayList<>(targets.size());
                        final List<Object> baseForms = new ArrayList<>(targets.size());
                        try {
                            for (ClipboardBlendTarget target : targets) {
                                final Object currentClone = cloneHostForm(extended, target.currentKeyform());
                                support.extendedCallSites(extended)
                                        .extendedShapeCopyDataV50SetDstCache()
                                        .invoke(target.copyData(), target.currentKeyform());
                                support.extendedCallSites(extended)
                                        .extendedShapeCopyDataV50SetDstBackup()
                                        .invoke(target.copyData(), currentClone);
                                copyDataList.add(target.copyData());
                                targetInstances.add(target.instance());
                                baseForms.add(cloneInterpolatedHostForm(extended, target.instance()));
                            }
                            support.extendedCallSites(extended)
                                    .extendedCopyPasteV50BlendPaste()
                                    .invoke(util, copyDataList, weight, targetInstances, baseForms);
                        } finally {
                            for (ClipboardBlendTarget target : targets) {
                                support.extendedCallSites(extended)
                                        .extendedShapeCopyDataV50SetDstCache()
                                        .invoke(target.copyData(), (Object) null);
                                support.extendedCallSites(extended)
                                        .extendedShapeCopyDataV50SetDstBackup()
                                        .invoke(target.copyData(), (Object) null);
                            }
                        }
                    }
                    if (!properties.isEmpty()) {
                        for (ClipboardBlendTarget target : targets) {
                            target.beforeSnapshot()
                                    .restoreExcludedProperties(
                                            support.extendedCallSites(extended), target.currentKeyform(), properties);
                        }
                    }
                    support.extendedCallSites(extended)
                            .extendedModelSourceUpdateInstances()
                            .invoke(context.modelSource());
                },
                () -> {
                    support.extendedCallSites(extended)
                            .extendedModelSourceUpdateInstances()
                            .invoke(context.modelSource());
                    for (ClipboardBlendTarget target : targets) {
                        final FormPropertySnapshot afterSnapshot = FormPropertySnapshot.capture(
                                support.extendedCallSites(extended), target.currentKeyform());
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

    private List<Object> readClipboardBlendShapeEntries(final VerifiedMemberResolver extended, final Object app) {
        final Object completePack =
                support.callSites(support.resolver()).canvasCompletePack().invoke(app);
        if (completePack == null) {
            return List.of();
        }
        final Object rawClipboard = support.extendedCallSites(extended)
                .extendedCompletePackGetClipboard()
                .invoke(completePack);
        if (!(rawClipboard instanceof Clipboard clipboard)) {
            return List.of();
        }
        final Transferable contents = clipboard.getContents(null);
        if (contents == null) {
            return List.of();
        }
        final Object rawFlavor = support.extendedCallSites(extended)
                .extendedClipboardTransferableGetFlavor()
                .invokeStatic();
        if (!(rawFlavor instanceof DataFlavor flavor) || !contents.isDataFlavorSupported(flavor)) {
            return List.of();
        }
        final Object transferData;
        try {
            transferData = contents.getTransferData(flavor);
        } catch (UnsupportedFlavorException | IOException unavailable) {
            return List.of();
        }
        if (transferData == null
                || !support.extendedCallSites(extended)
                        .extendedClipboardTransferableClass()
                        .isInstance(transferData)) {
            return List.of();
        }
        final Object clipboardData = support.extendedCallSites(extended)
                .extendedClipboardTransferableGetData()
                .invoke(transferData);
        if (clipboardData == null
                || !support.extendedCallSites(extended)
                        .extendedClipboardBlendShapeClass()
                        .isInstance(clipboardData)) {
            return List.of();
        }
        final Object rawList = support.extendedCallSites(extended)
                .extendedClipboardBlendShapeGetCopyDataList()
                .invoke(clipboardData);
        if (!(rawList instanceof List<?> list) || list.isEmpty()) {
            return List.of();
        }
        final List<Object> entries = new ArrayList<>(list.size());
        for (Object item : list) {
            if (item != null
                    && support.extendedCallSites(extended)
                            .extendedShapeCopyDataClass()
                            .isInstance(item)) {
                entries.add(item);
            }
        }
        return List.copyOf(entries);
    }

    private Object matchClipboardCopyData(
            final VerifiedMemberResolver extended,
            final List<Object> copyDataEntries,
            final Object targetGuid,
            final Object targetInstance) {
        for (Object entry : copyDataEntries) {
            final Object entryGuid = support.extendedCallSites(extended)
                    .extendedShapeCopyDataGetGuid()
                    .invoke(entry);
            if (Objects.equals(targetGuid, entryGuid)
                    && Boolean.TRUE.equals(support.extendedCallSites(extended)
                            .extendedShapeCopyDataIsCompatible()
                            .invoke(entry, targetInstance))) {
                return entry;
            }
        }
        if (copyDataEntries.size() == 1) {
            final Object single = copyDataEntries.get(0);
            if (Boolean.TRUE.equals(support.extendedCallSites(extended)
                    .extendedShapeCopyDataIsCompatible()
                    .invoke(single, targetInstance))) {
                return single;
            }
        }
        return null;
    }

    private Object cloneHostForm(final VerifiedMemberResolver extended, final Object form) {
        final Object cloned = support.extendedCallSites(extended)
                .extendedCopyableCopyDefault()
                .invokeStatic(form, null, 1, null);
        if (cloned == null) {
            throw new IllegalStateException("Host form clone returned null");
        }
        return cloned;
    }

    private Object cloneInterpolatedHostForm(final VerifiedMemberResolver extended, final Object instance) {
        final Object interpolated = support.extendedCallSites(extended)
                .extendedControllableInstanceGetInterpolatedForm()
                .invoke(instance);
        if (interpolated == null) {
            throw new IllegalStateException("Host returned null interpolated form");
        }
        return cloneHostForm(extended, interpolated);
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
        final ParameterId targetParameterId =
                resolveTargetParameterId(extended, context.modelSource(), request.parameterId());
        if (targetParameterId == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<?> selected = support.selectedObjects(modelingCommandResolver, context.editMode());
        final List<DeformerId> warpDeformerIds = new ArrayList<>();
        for (Object obj : selected) {
            if (obj != null
                    && support.extendedCallSites(extended)
                            .extendedWarpDeformerClass()
                            .isInstance(obj)) {
                final Object idObj = support.extendedCallSites(extended)
                        .extendedControllableGetId()
                        .invoke(obj);
                final Object idStr = idObj == null
                        ? null
                        : support.extendedCallSites(extended)
                                .extendedIdGetIdString()
                                .invoke(idObj);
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

    private ParameterId resolveTargetParameterId(
            final VerifiedMemberResolver extended, final Object modelSource, final String requestedParameterId) {
        final Object rawParameters = support.extendedCallSites(extended)
                .extendedModelSourceGetAllParameters()
                .invoke(modelSource);
        if (!(rawParameters instanceof List<?> parameters) || parameters.isEmpty()) {
            return null;
        }
        if (requestedParameterId != null) {
            for (Object parameter : parameters) {
                if (parameter == null) {
                    continue;
                }
                final Object idObj = support.extendedCallSites(extended)
                        .extendedParameterGetId()
                        .invoke(parameter);
                final Object idStr = idObj == null
                        ? null
                        : support.extendedCallSites(extended)
                                .extendedIdGetIdString()
                                .invoke(idObj);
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
            final Object idObj =
                    support.extendedCallSites(extended).extendedParameterGetId().invoke(parameter);
            final Object idStr = idObj == null
                    ? null
                    : support.extendedCallSites(extended)
                            .extendedIdGetIdString()
                            .invoke(idObj);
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
        final Object rawAtlases = support.extendedCallSites(extended)
                .extendedTextureManagerGetTextureAtlases()
                .invoke(textureManager);
        if (!(rawAtlases instanceof List<?> atlases) || atlases.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object atlas = resolveTargetAtlas(extended, atlases, request);
        if (atlas == null
                || !support.extendedCallSites(extended)
                        .extendedTextureAtlasClass()
                        .isInstance(atlas)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final String oldName = (String) support.extendedCallSites(extended)
                .extendedTextureAtlasGetName()
                .invoke(atlas);
        final int oldWidth = (Integer) support.extendedCallSites(extended)
                .extendedTextureAtlasGetWidth()
                .invoke(atlas);
        final int oldHeight = (Integer) support.extendedCallSites(extended)
                .extendedTextureAtlasGetHeight()
                .invoke(atlas);
        final int undoPosBefore = support.undoPosition(context.editMode());
        final Object groupUndo = support.beginCanvasEdit(context, "Texture Atlas");
        try {
            support.admitSimpleUndo(groupUndo, "Texture Atlas", atlas);
            support.extendedCallSites(extended).extendedTextureAtlasSetName().invoke(atlas, request.atlasName());
            support.extendedCallSites(extended).extendedTextureAtlasSetWidth().invoke(atlas, request.width());
            support.extendedCallSites(extended).extendedTextureAtlasSetHeight().invoke(atlas, request.height());
            final String actualName = (String) support.extendedCallSites(extended)
                    .extendedTextureAtlasGetName()
                    .invoke(atlas);
            final int actualWidth = (Integer) support.extendedCallSites(extended)
                    .extendedTextureAtlasGetWidth()
                    .invoke(atlas);
            final int actualHeight = (Integer) support.extendedCallSites(extended)
                    .extendedTextureAtlasGetHeight()
                    .invoke(atlas);
            if (!request.atlasName().equals(actualName)
                    || actualWidth != request.width()
                    || actualHeight != request.height()) {
                throw new IllegalStateException("Texture atlas readback mismatch");
            }
            support.endCanvasEditAndMarkDirty(context);
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and readback unified in single boundary with fatal original preserved
            throw support.rollbackOrThrow(context.editMode(), undoPosBefore, failure, () -> {
                final String nameAfter = (String) support.extendedCallSites(extended)
                        .extendedTextureAtlasGetName()
                        .invoke(atlas);
                final int widthAfter = (Integer) support.extendedCallSites(extended)
                        .extendedTextureAtlasGetWidth()
                        .invoke(atlas);
                final int heightAfter = (Integer) support.extendedCallSites(extended)
                        .extendedTextureAtlasGetHeight()
                        .invoke(atlas);
                if (!Objects.equals(oldName, nameAfter) || widthAfter != oldWidth || heightAfter != oldHeight) {
                    throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                            "texture atlas rollback unverified: name=" + nameAfter + " size=" + widthAfter + "x"
                                    + heightAfter + " expected name=" + oldName + " size=" + oldWidth + "x"
                                    + oldHeight,
                            null);
                }
            });
        }
    }

    private Object resolveTargetAtlas(
            final VerifiedMemberResolver extended, final List<?> atlases, final EditorTextureAtlasRequest request) {
        if (request.targetAtlasName() != null) {
            for (Object candidate : atlases) {
                if (candidate != null
                        && support.extendedCallSites(extended)
                                .extendedTextureAtlasClass()
                                .isInstance(candidate)) {
                    final Object name = support.extendedCallSites(extended)
                            .extendedTextureAtlasGetName()
                            .invoke(candidate);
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
