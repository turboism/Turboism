package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.RollbackFailed;
import dev.turboism.adapter.cubism.modeling.ModelingCommandLifecycleEvents;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.mapping.verification.EditorCommandModelingVerificationManifest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCanvasSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorModelingReflectionRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorResizeModelRequest;
import dev.turboism.sdk.cubism.command.EditorTextureAtlasRequest;
import dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Domain-scoped executor for modeling canvas, resize, and reflection transform commands.
 *
 * <p>{@link EditorParameterizedCommand#MODELING_REFLECTION} is gated on the independent
 * {@link EditorCommandModelingVerificationManifest} slice so a missing or drifted modeling
 * transform record fails closed only for reflection without affecting canvas or resize commands.</p>
 */
final class VerifiedModelingCommandExecutor implements VerifiedParameterizedCommandExecutor {

    private static final Set<EditorParameterizedCommand> SUPPORTED = Set.of(
            EditorParameterizedCommand.MODEL_SETTING,
            EditorParameterizedCommand.RESIZE_MODEL_DOCUMENT,
            EditorParameterizedCommand.MODELING_REFLECTION);

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver editorModelResolver;
    private final VerifiedMemberResolver modelingCommandResolver;
    private volatile ModelingCommandLifecycleEvents modelingCommandLifecycleEvents;

    VerifiedModelingCommandExecutor(
            final VerifiedCommandSupport support,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver modelingCommandResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.editorModelResolver = editorModelResolver;
        this.modelingCommandResolver = modelingCommandResolver;
    }

    void bindModelingCommandLifecycleEvents(final ModelingCommandLifecycleEvents events) {
        this.modelingCommandLifecycleEvents = Objects.requireNonNull(events, "events");
    }

    private EditorCommandResult executeWithModelingLifecycle(
            final ModelingCommandLifecycleEvent.Operation operation,
            final Optional<String> detail,
            final String commandId,
            final Supplier<EditorCommandResult> action) {
        final ModelingCommandLifecycleEvents events = modelingCommandLifecycleEvents;
        if (events != null) {
            return events.runLifecycle(
                    operation,
                    detail,
                    () -> new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId),
                    action,
                    result -> result != null && result.executed());
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(action, result -> result != null && result.executed());
    }

    @Override
    public Set<EditorParameterizedCommand> supportedCommands() {
        return SUPPORTED;
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest request, final Path resolvedFile) {
        return switch (request.command()) {
            case MODEL_SETTING -> canvasSetting((EditorCanvasSettingsRequest) request);
            case RESIZE_MODEL_DOCUMENT -> resizeModelDocument((EditorResizeModelRequest) request);
            case MODELING_REFLECTION -> modelingReflection((EditorModelingReflectionRequest) request);
            default -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        };
    }

    private EditorCommandResult canvasSetting(final EditorCanvasSettingsRequest request) {
        support.requireModelingContextSelectors();
        support.requireResolvable(
                Aliases.CANVAS_PIXEL_WIDTH,
                Aliases.CANVAS_PIXEL_HEIGHT,
                Aliases.CANVAS_BEGIN_EDIT,
                Aliases.CANVAS_SIMPLE_UNDO,
                Aliases.CANVAS_GROUP_ADD,
                Aliases.CANVAS_COMPANION,
                Aliases.CANVAS_NOTIFY_SIZE,
                Aliases.CANVAS_SET_PIXEL_WIDTH,
                Aliases.CANVAS_SET_PIXEL_HEIGHT,
                Aliases.CANVAS_VECTOR2,
                Aliases.CANVAS_VECTOR2_ZERO,
                Aliases.CANVAS_HANDLER,
                Aliases.CANVAS_SCALE_WITH_ANCHOR,
                Aliases.CANVAS_MARK_DIRTY);
        final VerifiedMemberResolver resolver = support.resolver();
        final boolean rebuildInstances =
                ReviewedHostArtifacts.reviewedCubismVersions().contains(resolver.cubismVersion());
        if (rebuildInstances
                && (editorModelResolver == null
                        || !resolver.cubismVersion().equals(editorModelResolver.cubismVersion()))) {
            throw new IllegalStateException("Canvas instance rebuild requires the verified editor-model selector.");
        }
        if (rebuildInstances) editorModelResolver.bind("cubism.editor-model.model-source.update-instances");
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final int oldWidth =
                (Integer) support.callSites(resolver).canvasPixelWidth().invoke(context.canvas());
        final int oldHeight =
                (Integer) support.callSites(resolver).canvasPixelHeight().invoke(context.canvas());
        if (oldWidth == request.widthPixels() && oldHeight == request.heightPixels()) {
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId()),
                    EditorCommandResult::executed);
        }
        return executeWithModelingLifecycle(
                ModelingCommandLifecycleEvent.Operation.MODEL_SETTING,
                Optional.of(request.widthPixels() + "x" + request.heightPixels()),
                request.commandId(),
                () -> {
                    final int undoPosBefore = support.undoPosition(context.editMode());
                    try {
                        applyCanvasSize(context, request, oldWidth, oldHeight, rebuildInstances);
                        final int actualWidth = (Integer)
                                support.callSites(resolver).canvasPixelWidth().invoke(context.canvas());
                        final int actualHeight = (Integer)
                                support.callSites(resolver).canvasPixelHeight().invoke(context.canvas());
                        if (actualWidth != request.widthPixels() || actualHeight != request.heightPixels()) {
                            throw new IllegalStateException(
                                    "Canvas size readback mismatch: " + actualWidth + "x" + actualHeight);
                        }
                    } catch (RuntimeException | Error failure) {
                        // @containment-exempt: rollback and readback unified in single boundary with fatal original
                        // preserved
                        throw support.runCleanupOrThrow(failure, () -> {
                            support.rollbackEdit(context.editMode(), undoPosBefore);
                            if (rebuildInstances) {
                                support.callSites(editorModelResolver)
                                        .modelSourceUpdateInstances()
                                        .invoke(context.modelSource());
                            }
                            final int widthAfter = (Integer) support.callSites(resolver)
                                    .canvasPixelWidth()
                                    .invoke(context.canvas());
                            final int heightAfter = (Integer) support.callSites(resolver)
                                    .canvasPixelHeight()
                                    .invoke(context.canvas());
                            if (widthAfter != oldWidth || heightAfter != oldHeight) {
                                throw new RollbackFailed(
                                        "canvas rollback unverified: canvas=" + widthAfter + "x" + heightAfter
                                                + " expected=" + oldWidth + "x" + oldHeight,
                                        null);
                            }
                        });
                    }
                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
                });
    }

    private void applyCanvasSize(
            final VerifiedCommandSupport.ModelingContext context,
            final EditorCanvasSettingsRequest request,
            final int oldWidth,
            final int oldHeight,
            final boolean rebuildInstances) {
        final VerifiedMemberResolver resolver = support.resolver();
        final Object group = support.callSites(resolver)
                .canvasBeginEdit()
                .invoke(context.editMode(), VerifiedTypedEditorCommandOperations.CANVAS_EDIT_LABEL);
        final Object undo =
                support.callSites(resolver).newCanvasSimpleUndo().construct("canvas", context.canvas(), null);
        support.callSites(resolver).canvasGroupAdd().invoke(group, undo);
        final Object companion =
                support.callSites(resolver).canvasCompanionStaticField().readStatic();
        support.callSites(resolver).canvasNotifySize().invoke(companion, request.widthPixels(), request.heightPixels());
        support.callSites(resolver).canvasSetPixelWidth().invoke(context.canvas(), request.widthPixels());
        support.callSites(resolver).canvasSetPixelHeight().invoke(context.canvas(), request.heightPixels());
        final float deltaX = (request.widthPixels() - oldWidth) / 2.0f;
        final float deltaY = (request.heightPixels() - oldHeight) / 2.0f;
        final Object translate = support.callSites(resolver).newCanvasVector2().construct(deltaX, deltaY);
        final Object zero = support.callSites(resolver).newCanvasVector2Zero().construct();
        final Object handler = support.callSites(resolver).canvasHandler().invoke(context.modelSource());
        support.callSites(resolver)
                .canvasScaleWithAnchor()
                .invoke(handler, context.model(), 1.0f, translate, zero, group);
        if (rebuildInstances) {
            support.callSites(editorModelResolver).modelSourceUpdateInstances().invoke(context.modelSource());
        }
        support.callSites(resolver).canvasEndEditDefaultStatic().invokeStatic(context.editMode(), false, null, 1, null);
        support.callSites(resolver).canvasMarkDirty().invoke(context.document());
    }

    private EditorCommandResult resizeModelDocument(final EditorResizeModelRequest request) {
        support.requireModelingContextSelectors();
        support.requireResolvable(
                Aliases.RESIZE_GUARD,
                Aliases.RESIZE_GUARD_CURRENT,
                Aliases.RESIZE_GUARD_ACTIVE,
                Aliases.CANVAS_HANDLER,
                Aliases.CANVAS_COMPLETE_PACK,
                Aliases.RESIZE_SCALE_MODEL,
                Aliases.CANVAS_MARK_DIRTY);
        final VerifiedMemberResolver resolver = support.resolver();
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        if (request.percent() == 100) {
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId()),
                    EditorCommandResult::executed);
        }
        final Object guard =
                support.callSites(resolver).resizeGuardStaticField().readStatic();
        final Object current = support.callSites(resolver).resizeGuardCurrent().invoke(guard);
        if ((Boolean) support.callSites(resolver).resizeGuardActive().invoke(guard, current)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        return executeWithModelingLifecycle(
                ModelingCommandLifecycleEvent.Operation.RESIZE_MODEL_DOCUMENT,
                Optional.of("percent=" + request.percent()),
                request.commandId(),
                () -> {
                    final Object handler =
                            support.callSites(resolver).canvasHandler().invoke(context.modelSource());
                    final Object pack =
                            support.callSites(resolver).canvasCompletePack().invoke(support.appInstance());
                    final float scale = request.percent() / 100.0f;
                    final int undoPosBefore = support.undoPosition(context.editMode());
                    try {
                        support.callSites(resolver)
                                .resizeScaleModelStatic()
                                .invokeStatic(
                                        handler,
                                        pack,
                                        context.editMode(),
                                        context.model(),
                                        scale,
                                        null,
                                        null,
                                        48,
                                        null);
                    } catch (RuntimeException | Error failure) {
                        // @containment-exempt: rollback failure prioritized over ordinary failure, but fatal original
                        // preserved
                        throw support.rollbackOrThrow(context.editMode(), undoPosBefore, failure);
                    }
                    if (support.isCanvasEditing(context.editMode())) {
                        support.rollbackEdit(context.editMode(), undoPosBefore);
                        return new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId());
                    }
                    support.callSites(resolver).canvasMarkDirty().invoke(context.document());
                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
                });
    }

    private static final Set<String> MODELING_REFLECTION_ALIASES = Set.of(
            Aliases.MODELING_EDIT_MODE,
            Aliases.MODELING_SELECTOR,
            Aliases.MODELING_SELECTED_OBJECTS,
            Aliases.MODELING_REFLECT,
            Aliases.MODELING_REFLECT_AXIS_HORIZONTAL,
            Aliases.MODELING_REFLECT_AXIS_VERTICAL,
            Aliases.MODELING_REFLECT_AXIS_BOTH,
            Aliases.MODELING_UPDATE_MANAGER,
            Aliases.MODELING_UPDATE_INSPECTOR);

    private EditorCommandResult modelingReflection(final EditorModelingReflectionRequest request) {
        final VerifiedMemberResolver modeling = modelingCommandResolver;
        if (modeling == null
                || !modeling.authorizesFeature(
                        EditorCommandModelingVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandModelingVerificationManifest.CAPABILITY_ID,
                        MODELING_REFLECTION_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        VerifiedCommandSupport.requireResolvable(
                modeling,
                Aliases.MODELING_EDIT_MODE,
                Aliases.MODELING_SELECTOR,
                Aliases.MODELING_SELECTED_OBJECTS,
                Aliases.MODELING_REFLECT,
                Aliases.MODELING_REFLECT_AXIS_HORIZONTAL,
                Aliases.MODELING_REFLECT_AXIS_VERTICAL,
                Aliases.MODELING_REFLECT_AXIS_BOTH,
                Aliases.MODELING_UPDATE_MANAGER,
                Aliases.MODELING_UPDATE_INSPECTOR);
        support.requireModelingContextSelectors();
        support.requireResolvable(Aliases.CANVAS_MARK_DIRTY);
        final VerifiedMemberResolver resolver = support.resolver();
        final Object app = support.appInstance();
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        final Object document = context.document();
        final Object editMode =
                support.domainCallSites(modeling).modelingEditMode().invoke(document);
        if (editMode == null || support.isCanvasEditing(editMode)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<?> selectedObjects = support.selectedObjects(modeling, editMode);
        if (selectedObjects.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        return executeWithModelingLifecycle(
                ModelingCommandLifecycleEvent.Operation.MODELING_REFLECTION,
                Optional.of("axis=" + request.axis() + ",selected=" + selectedObjects.size()),
                request.commandId(),
                () -> {
                    final GeneratedCommandDomainCallSites domainSites = support.domainCallSites(modeling);
                    final Object axisValue = (switch (request.axis()) {
                                case HORIZONTAL -> domainSites.modelingReflectAxisHorizontal();
                                case VERTICAL -> domainSites.modelingReflectAxisVertical();
                                case BOTH -> domainSites.modelingReflectAxisBoth();
                            })
                            .readStatic();
                    final int undoPosBefore = support.undoPosition(editMode);
                    try {
                        support.domainCallSites(modeling).modelingReflect().invoke(editMode, axisValue);
                    } catch (RuntimeException | Error failure) {
                        // @containment-exempt: rollback failure prioritized over ordinary failure, but fatal original
                        // preserved
                        throw support.rollbackOrThrow(editMode, undoPosBefore, failure);
                    }
                    if (support.isCanvasEditing(editMode)) {
                        support.rollbackEdit(editMode, undoPosBefore);
                        return new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId());
                    }
                    support.refreshModelingInspector(modeling, app);
                    support.callSites(resolver).canvasMarkDirty().invoke(document);
                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
                });
    }

    /** Helper executing native Cubism texture atlas auto-insert selection and synchronous auto-layout packing. */
    static final class TextureAtlasAutoLayoutSupport {

        private TextureAtlasAutoLayoutSupport() {}

        static Object resolveAutoInsertType(
                final GeneratedCommandExtendedCallSites ext,
                final EditorTextureAtlasRequest.AutoInsertType insertType) {
            return switch (insertType) {
                case VISIBLE -> ext.extendedEditorTextureAutoInsertVisible().readStatic();
                case ALL -> ext.extendedEditorTextureAutoInsertAll().readStatic();
                case NONE -> ext.extendedEditorTextureAutoInsertNone().readStatic();
            };
        }

        static void runNativeAtlasAutoLayout(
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
            final Object undoManager =
                    ext.extendedAtlasAutoLayoutUndoManagerCtor().construct();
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
            if (container == null || !(rawItems instanceof List<?>)) {
                throw new IllegalStateException("Native texture atlas auto-layout target initialization failed");
            }
            final Collection<Object> itemsList = HostHandles.asMutableCollection(
                    rawItems, "Native texture atlas auto-layout target initialization failed");
            final List<Object> layerRefs = new ArrayList<>(entries.size());
            for (Object entry : entries) {
                final Object modelImage =
                        ext.extendedModelImageEntryGetModelImage().invoke(entry);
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
                itemsList.add(layoutItem);
            }
            final Object engine =
                    ext.extendedAtlasAutoLayoutEngineCtor().construct(autoLayout, layoutTarget, Boolean.FALSE);
            final Object cancelFlag =
                    ext.extendedAtlasAutoLayoutCancelFlagCtor().construct();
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
    }
}
