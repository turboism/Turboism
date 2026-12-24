package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.RollbackFailed;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorCommandModelingVerificationManifest;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCanvasSettingsRequest;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorModelingReflectionRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorResizeModelRequest;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;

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

    VerifiedModelingCommandExecutor(
            final VerifiedCommandSupport support,
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver modelingCommandResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.editorModelResolver = editorModelResolver;
        this.modelingCommandResolver = modelingCommandResolver;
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
        support.requireResolvable(
                Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                Aliases.CANVAS_MODELING_VIEW,
                Aliases.CANVAS_MODELING_DOC,
                Aliases.CANVAS_EDIT_MODE,
                Aliases.CANVAS_EDIT_MODE_MAIN,
                Aliases.CANVAS_MODEL_SOURCE,
                Aliases.CANVAS_CANVAS,
                Aliases.CANVAS_MODEL,
                Aliases.CANVAS_IS_EDITING,
                Aliases.CANVAS_PIXEL_WIDTH,
                Aliases.CANVAS_PIXEL_HEIGHT,
                Aliases.CANVAS_UNDO_MANAGER,
                Aliases.CANVAS_UNDO_POS,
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
                Aliases.CANVAS_END_EDIT_DEFAULT,
                Aliases.CANVAS_MARK_DIRTY,
                Aliases.CANVAS_UNDO,
                support.appInstanceAlias());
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
        if ((Boolean) resolver.invoke(Aliases.CANVAS_IS_EDITING, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final int oldWidth = (Integer) resolver.invoke(Aliases.CANVAS_PIXEL_WIDTH, context.canvas());
        final int oldHeight = (Integer) resolver.invoke(Aliases.CANVAS_PIXEL_HEIGHT, context.canvas());
        if (oldWidth == request.widthPixels() && oldHeight == request.heightPixels()) {
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }
        final int undoPosBefore = support.undoPosition(context.editMode());
        try {
            applyCanvasSize(context, request, oldWidth, oldHeight, rebuildInstances);
            final int actualWidth = (Integer) resolver.invoke(Aliases.CANVAS_PIXEL_WIDTH, context.canvas());
            final int actualHeight = (Integer) resolver.invoke(Aliases.CANVAS_PIXEL_HEIGHT, context.canvas());
            if (actualWidth != request.widthPixels() || actualHeight != request.heightPixels()) {
                throw new IllegalStateException("Canvas size readback mismatch: " + actualWidth + "x" + actualHeight);
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and readback unified in single boundary with fatal original preserved
            try {
                support.rollbackEdit(context.editMode(), undoPosBefore);
                if (rebuildInstances) {
                    editorModelResolver.invoke(
                            "cubism.editor-model.model-source.update-instances", context.modelSource());
                }
                final int widthAfter = (Integer) resolver.invoke(Aliases.CANVAS_PIXEL_WIDTH, context.canvas());
                final int heightAfter = (Integer) resolver.invoke(Aliases.CANVAS_PIXEL_HEIGHT, context.canvas());
                if (widthAfter != oldWidth || heightAfter != oldHeight) {
                    throw new RollbackFailed(
                            "canvas rollback unverified: canvas=" + widthAfter + "x" + heightAfter + " expected="
                                    + oldWidth + "x" + oldHeight,
                            null);
                }
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: rollback failure merged with fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private void applyCanvasSize(
            final VerifiedCommandSupport.ModelingContext context,
            final EditorCanvasSettingsRequest request,
            final int oldWidth,
            final int oldHeight,
            final boolean rebuildInstances) {
        final VerifiedMemberResolver resolver = support.resolver();
        final Object group = resolver.invoke(
                Aliases.CANVAS_BEGIN_EDIT, context.editMode(), VerifiedTypedEditorCommandOperations.CANVAS_EDIT_LABEL);
        final Object undo = resolver.construct(Aliases.CANVAS_SIMPLE_UNDO, "canvas", context.canvas(), null);
        resolver.invoke(Aliases.CANVAS_GROUP_ADD, group, undo);
        final Object companion = resolver.readStaticField(Aliases.CANVAS_COMPANION);
        resolver.invoke(Aliases.CANVAS_NOTIFY_SIZE, companion, request.widthPixels(), request.heightPixels());
        resolver.invoke(Aliases.CANVAS_SET_PIXEL_WIDTH, context.canvas(), request.widthPixels());
        resolver.invoke(Aliases.CANVAS_SET_PIXEL_HEIGHT, context.canvas(), request.heightPixels());
        final float deltaX = (request.widthPixels() - oldWidth) / 2.0f;
        final float deltaY = (request.heightPixels() - oldHeight) / 2.0f;
        final Object translate = resolver.construct(Aliases.CANVAS_VECTOR2, deltaX, deltaY);
        final Object zero = resolver.construct(Aliases.CANVAS_VECTOR2_ZERO);
        final Object handler = resolver.invoke(Aliases.CANVAS_HANDLER, context.modelSource());
        resolver.invoke(Aliases.CANVAS_SCALE_WITH_ANCHOR, handler, context.model(), 1.0f, translate, zero, group);
        if (rebuildInstances) {
            editorModelResolver.invoke("cubism.editor-model.model-source.update-instances", context.modelSource());
        }
        resolver.invokeStatic(Aliases.CANVAS_END_EDIT_DEFAULT, context.editMode(), false, null, 1, null);
        resolver.invoke(Aliases.CANVAS_MARK_DIRTY, context.document());
    }

    private EditorCommandResult resizeModelDocument(final EditorResizeModelRequest request) {
        support.requireResolvable(
                Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                Aliases.CANVAS_MODELING_VIEW,
                Aliases.CANVAS_MODELING_DOC,
                Aliases.CANVAS_EDIT_MODE,
                Aliases.CANVAS_EDIT_MODE_MAIN,
                Aliases.CANVAS_MODEL_SOURCE,
                Aliases.CANVAS_CANVAS,
                Aliases.CANVAS_MODEL,
                Aliases.CANVAS_IS_EDITING,
                Aliases.CANVAS_UNDO_MANAGER,
                Aliases.CANVAS_UNDO_POS,
                Aliases.RESIZE_GUARD,
                Aliases.RESIZE_GUARD_CURRENT,
                Aliases.RESIZE_GUARD_ACTIVE,
                Aliases.CANVAS_HANDLER,
                Aliases.CANVAS_COMPLETE_PACK,
                Aliases.RESIZE_SCALE_MODEL,
                Aliases.CANVAS_MARK_DIRTY,
                Aliases.CANVAS_UNDO,
                Aliases.CANVAS_END_EDIT_DEFAULT,
                support.appInstanceAlias());
        final VerifiedMemberResolver resolver = support.resolver();
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if ((Boolean) resolver.invoke(Aliases.CANVAS_IS_EDITING, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        if (request.percent() == 100) {
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }
        final Object guard = resolver.readStaticField(Aliases.RESIZE_GUARD);
        final Object current = resolver.invoke(Aliases.RESIZE_GUARD_CURRENT, guard);
        if ((Boolean) resolver.invoke(Aliases.RESIZE_GUARD_ACTIVE, guard, current)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object handler = resolver.invoke(Aliases.CANVAS_HANDLER, context.modelSource());
        final Object pack = resolver.invoke(Aliases.CANVAS_COMPLETE_PACK, support.appInstance());
        final float scale = request.percent() / 100.0f;
        final int undoPosBefore = support.undoPosition(context.editMode());
        try {
            resolver.invokeStatic(
                    Aliases.RESIZE_SCALE_MODEL,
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
            // @containment-exempt: rollback failure prioritized over ordinary failure, but fatal original preserved
            try {
                support.rollbackEdit(context.editMode(), undoPosBefore);
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: rollback failure merged with fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
        if ((Boolean) resolver.invoke(Aliases.CANVAS_IS_EDITING, context.editMode())) {
            support.rollbackEdit(context.editMode(), undoPosBefore);
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId());
        }
        resolver.invoke(Aliases.CANVAS_MARK_DIRTY, context.document());
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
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
        support.requireResolvable(
                Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                Aliases.CANVAS_MODELING_VIEW,
                Aliases.CANVAS_MODELING_DOC,
                Aliases.CANVAS_IS_EDITING,
                Aliases.CANVAS_UNDO_MANAGER,
                Aliases.CANVAS_UNDO_POS,
                Aliases.CANVAS_END_EDIT_DEFAULT,
                Aliases.CANVAS_UNDO,
                Aliases.CANVAS_MARK_DIRTY,
                support.appInstanceAlias());
        final VerifiedMemberResolver resolver = support.resolver();
        final Object app = support.appInstance();
        final Object viewContext = resolver.invoke(Aliases.CANVAS_CURRENT_VIEW_CONTEXT, app);
        final Object document = support.modelingDocument(viewContext);
        if (document == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object editMode = modeling.invoke(Aliases.MODELING_EDIT_MODE, document);
        if (editMode == null || (Boolean) resolver.invoke(Aliases.CANVAS_IS_EDITING, editMode)) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object selector = modeling.invoke(Aliases.MODELING_SELECTOR, editMode);
        final List<?> selectedObjects =
                selector == null ? null : (List<?>) modeling.invoke(Aliases.MODELING_SELECTED_OBJECTS, selector);
        if (selectedObjects == null || selectedObjects.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final String axisAlias =
                switch (request.axis()) {
                    case HORIZONTAL -> Aliases.MODELING_REFLECT_AXIS_HORIZONTAL;
                    case VERTICAL -> Aliases.MODELING_REFLECT_AXIS_VERTICAL;
                    case BOTH -> Aliases.MODELING_REFLECT_AXIS_BOTH;
                };
        final Object axisValue = modeling.readStaticField(axisAlias);
        final int undoPosBefore = support.undoPosition(editMode);
        try {
            modeling.invoke(Aliases.MODELING_REFLECT, editMode, axisValue);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback failure prioritized over ordinary failure, but fatal original preserved
            try {
                support.rollbackEdit(editMode, undoPosBefore);
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: rollback failure merged with fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
        if ((Boolean) resolver.invoke(Aliases.CANVAS_IS_EDITING, editMode)) {
            support.rollbackEdit(editMode, undoPosBefore);
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, request.commandId());
        }
        final Object updateManager = modeling.invoke(Aliases.MODELING_UPDATE_MANAGER, app);
        if (updateManager != null) {
            modeling.invokeStatic(Aliases.MODELING_UPDATE_INSPECTOR, updateManager, 0, 1, null);
        }
        resolver.invoke(Aliases.CANVAS_MARK_DIRTY, document);
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }
}
