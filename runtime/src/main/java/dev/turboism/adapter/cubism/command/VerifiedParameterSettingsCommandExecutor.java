package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorCommandExtendedVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorDisplayMultiPasteShapeDialogRequest;
import dev.turboism.sdk.cubism.command.EditorMorphTargetConstraintEditRequest;
import dev.turboism.sdk.cubism.command.EditorParameterBookmarkSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterDetailedSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterGroupSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterSettingRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorPasteBlendSettingRequest;
import java.nio.file.Path;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Domain-scoped executor for Wave 3 parameter, bookmark, constraint, and paste settings commands.
 *
 * <p>All commands are gated on the independent {@link EditorCommandExtendedVerificationManifest}
 * slice and enforce readback verification and rollback on failure without polling or modal UI.</p>
 */
final class VerifiedParameterSettingsCommandExecutor implements VerifiedParameterizedCommandExecutor {

    private static final Set<EditorParameterizedCommand> SUPPORTED = Set.of(
            EditorParameterizedCommand.DISPLAY_MULTI_PASTE_SHAPE_DIALOG,
            EditorParameterizedCommand.OPEN_PASTE_BLEND_SETTING_DIALOG,
            EditorParameterizedCommand.OPEN_PARAMETER_BOOKMARK_SETTING,
            EditorParameterizedCommand.OPEN_PARAMETER_GROUP_SETTING,
            EditorParameterizedCommand.OPEN_PARAMETER_SETTING,
            EditorParameterizedCommand.SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG);

    private static final Set<String> MULTI_PASTE_ALIASES = Set.of(
            Aliases.EXTENDED_MULTI_PASTE_INSTANCE,
            Aliases.EXTENDED_MULTI_PASTE_GET_ENABLED,
            Aliases.EXTENDED_MULTI_PASTE_SET_ENABLED);

    private static final Set<String> BOOKMARK_ALIASES = Set.of(
            Aliases.EXTENDED_APP_SETTING_INSTANCE,
            Aliases.EXTENDED_APP_SETTING_ANIMATION,
            Aliases.EXTENDED_ANIMATION_PARAMETER_BOOKMARK,
            Aliases.EXTENDED_BOOKMARK_GET_WINDOW_POSITION_RECALL,
            Aliases.EXTENDED_BOOKMARK_SET_WINDOW_POSITION_RECALL,
            Aliases.EXTENDED_BOOKMARK_GET_DEFAULT_LOCK_PIN,
            Aliases.EXTENDED_BOOKMARK_SET_DEFAULT_LOCK_PIN,
            Aliases.EXTENDED_BOOKMARK_GET_LABEL_COPY_WITH_TRACK,
            Aliases.EXTENDED_BOOKMARK_SET_LABEL_COPY_WITH_TRACK,
            Aliases.EXTENDED_BOOKMARK_GET_WINDOW_OPACITY,
            Aliases.EXTENDED_BOOKMARK_SET_WINDOW_OPACITY,
            Aliases.EXTENDED_BOOKMARK_GET_LABEL_OPACITY,
            Aliases.EXTENDED_BOOKMARK_SET_LABEL_OPACITY,
            Aliases.EXTENDED_BOOKMARK_GET_LABEL_SIZE_EFFECT,
            Aliases.EXTENDED_BOOKMARK_SET_LABEL_SIZE_EFFECT,
            Aliases.EXTENDED_BOOKMARK_GET_HIDE_LABEL,
            Aliases.EXTENDED_BOOKMARK_SET_HIDE_LABEL);

    private static final Set<String> PARAMETER_GROUP_ALIASES = Set.of(
            Aliases.EXTENDED_PARAMETER_GROUP_GET_NAME,
            Aliases.EXTENDED_PARAMETER_GROUP_SET_NAME,
            Aliases.EXTENDED_PARAMETER_GROUP_GET_DESCRIPTION,
            Aliases.EXTENDED_PARAMETER_GROUP_SET_DESCRIPTION,
            Aliases.EXTENDED_PARAMETER_GROUP_GET_ID,
            Aliases.EXTENDED_PARAMETER_GROUP_SET_GET_GROUPS,
            Aliases.EXTENDED_MODEL_SOURCE_GET_PARAMETER_GROUP_SET,
            Aliases.EXTENDED_ID_GET_ID_STRING);

    private static final Set<String> PARAMETER_SETTING_ALIASES = Set.of(
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS,
            Aliases.EXTENDED_PARAMETER_GET_ID,
            Aliases.EXTENDED_ID_GET_ID_STRING,
            Aliases.EXTENDED_PARAMETER_GET_NAME,
            Aliases.EXTENDED_PARAMETER_SET_NAME,
            Aliases.EXTENDED_PARAMETER_GET_MIN,
            Aliases.EXTENDED_PARAMETER_SET_MIN,
            Aliases.EXTENDED_PARAMETER_GET_DEFAULT,
            Aliases.EXTENDED_PARAMETER_SET_DEFAULT,
            Aliases.EXTENDED_PARAMETER_GET_MAX,
            Aliases.EXTENDED_PARAMETER_SET_MAX,
            Aliases.EXTENDED_PARAMETER_IS_REPEAT,
            Aliases.EXTENDED_PARAMETER_SET_REPEAT);

    private static final Set<String> PARAMETER_DETAILED_SETTING_ALIASES = Set.of(
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS,
            Aliases.EXTENDED_PARAMETER_GET_ID,
            Aliases.EXTENDED_ID_GET_ID_STRING,
            Aliases.EXTENDED_PARAMETER_GET_NAME,
            Aliases.EXTENDED_PARAMETER_SET_NAME,
            Aliases.EXTENDED_PARAMETER_GET_MIN,
            Aliases.EXTENDED_PARAMETER_SET_MIN,
            Aliases.EXTENDED_PARAMETER_GET_DEFAULT,
            Aliases.EXTENDED_PARAMETER_SET_DEFAULT,
            Aliases.EXTENDED_PARAMETER_GET_MAX,
            Aliases.EXTENDED_PARAMETER_SET_MAX,
            Aliases.EXTENDED_PARAMETER_IS_REPEAT,
            Aliases.EXTENDED_PARAMETER_SET_REPEAT,
            Aliases.EXTENDED_PARAMETER_GET_DECIMAL_PLACES,
            Aliases.EXTENDED_PARAMETER_SET_DECIMAL_PLACES,
            Aliases.EXTENDED_PARAMETER_GET_DESCRIPTION,
            Aliases.EXTENDED_PARAMETER_SET_DESCRIPTION);

    private static final Set<String> MORPH_CONSTRAINT_ALIASES = Set.of(
            Aliases.EXTENDED_MORPH_CONSTRAINT_CLEAR,
            Aliases.EXTENDED_MORPH_CONSTRAINT_TRY_ADD,
            Aliases.EXTENDED_MORPH_CONSTRAINT_FIND,
            Aliases.EXTENDED_MORPH_CONSTRAINT_REMOVE,
            Aliases.EXTENDED_MORPH_TARGET_SET_GET_CONSTRAINT_SET,
            Aliases.EXTENDED_PARAMETER_CONTROLLABLE_SOURCE_CLASS,
            Aliases.EXTENDED_PARAMETER_CONTROLLABLE_GET_MORPH_TARGET_SET,
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS,
            Aliases.EXTENDED_PARAMETER_GET_ID,
            Aliases.EXTENDED_PARAMETER_GET_GUID,
            Aliases.EXTENDED_ID_GET_ID_STRING);

    private static final String PARAMETER_GROUP_UNDO_LABEL = "Edit Parameter Group";
    private static final String PARAMETER_UNDO_LABEL = "Edit Parameter";
    private static final String MORPH_CONSTRAINT_UNDO_LABEL = "Edit Morph Target Constraint";

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver extendedCommandResolver;
    private final VerifiedMemberResolver modelingCommandResolver;

    VerifiedParameterSettingsCommandExecutor(
            final VerifiedCommandSupport support,
            final VerifiedMemberResolver extendedCommandResolver,
            final VerifiedMemberResolver modelingCommandResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.extendedCommandResolver = extendedCommandResolver;
        this.modelingCommandResolver = modelingCommandResolver;
    }

    @Override
    public Set<EditorParameterizedCommand> supportedCommands() {
        return SUPPORTED;
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest request, final Path resolvedFile) {
        return switch (request.command()) {
            case DISPLAY_MULTI_PASTE_SHAPE_DIALOG ->
                displayMultiPasteShape((EditorDisplayMultiPasteShapeDialogRequest) request);
            case OPEN_PASTE_BLEND_SETTING_DIALOG -> pasteBlendSetting((EditorPasteBlendSettingRequest) request);
            case OPEN_PARAMETER_BOOKMARK_SETTING ->
                parameterBookmarkSetting((EditorParameterBookmarkSettingRequest) request);
            case OPEN_PARAMETER_GROUP_SETTING -> parameterGroupSetting((EditorParameterGroupSettingRequest) request);
            case OPEN_PARAMETER_SETTING ->
                request instanceof EditorParameterDetailedSettingRequest detailed
                        ? parameterDetailedSetting(detailed)
                        : parameterSetting((EditorParameterSettingRequest) request);
            case SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG ->
                morphTargetConstraintEdit((EditorMorphTargetConstraintEditRequest) request);
            default -> new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        };
    }

    private EditorCommandResult displayMultiPasteShape(final EditorDisplayMultiPasteShapeDialogRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        if (!extended.authorizesFeature(
                EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                MULTI_PASTE_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        final Object holder = extended.readStaticField(Aliases.EXTENDED_MULTI_PASTE_INSTANCE);
        if (holder == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final boolean previous = (Boolean) extended.invoke(Aliases.EXTENDED_MULTI_PASTE_GET_ENABLED, holder);
        try {
            extended.invoke(Aliases.EXTENDED_MULTI_PASTE_SET_ENABLED, holder, request.enabled());
            final boolean actual = (Boolean) extended.invoke(Aliases.EXTENDED_MULTI_PASTE_GET_ENABLED, holder);
            if (actual != request.enabled()) {
                throw new IllegalStateException("Multi-paste shape dialog preference readback mismatch: " + actual);
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: restore previous preference value on failure
            try {
                extended.invoke(Aliases.EXTENDED_MULTI_PASTE_SET_ENABLED, holder, previous);
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private static final Set<String> PASTE_BLEND_V50_ALIASES = Set.of(
            Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_CLASS,
            Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_CTOR,
            Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_LOAD,
            Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_SAVE,
            Aliases.EXTENDED_PASTE_BLEND_V50_GET_BLEND_SETTING,
            Aliases.EXTENDED_PASTE_BLEND_V50_GET_WEIGHT100,
            Aliases.EXTENDED_PASTE_BLEND_V50_SET_WEIGHT100);

    private static final Set<String> PASTE_BLEND_V52_ALIASES = Set.of(
            Aliases.EXTENDED_PASTE_BLEND_V52_MANAGER_INSTANCE,
            Aliases.EXTENDED_PASTE_BLEND_V52_MANAGER_GET_DATA,
            Aliases.EXTENDED_PASTE_BLEND_V52_DATA_GET_WEIGHT,
            Aliases.EXTENDED_PASTE_BLEND_V52_DATA_SET_WEIGHT,
            Aliases.EXTENDED_PASTE_BLEND_V52_DATA_GET_OVERWRITE,
            Aliases.EXTENDED_PASTE_BLEND_V52_DATA_SET_OVERWRITE,
            Aliases.EXTENDED_PASTE_BLEND_V52_STATE_FIELD,
            Aliases.EXTENDED_PASTE_BLEND_V52_STATE_GET_WEIGHT,
            Aliases.EXTENDED_PASTE_BLEND_V52_STATE_SET_WEIGHT,
            Aliases.EXTENDED_PASTE_BLEND_V52_STATE_GET_FLAG,
            Aliases.EXTENDED_PASTE_BLEND_V52_STATE_SET_FLAG);

    private static final float WEIGHT_EPSILON = 1e-4f;
    private static final float WEIGHT100_EPSILON = 0.01f;

    private EditorCommandResult pasteBlendSetting(final EditorPasteBlendSettingRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        final boolean hasV52 = extended.authorizesFeature(
                EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                PASTE_BLEND_V52_ALIASES);
        final boolean hasV50 = !hasV52
                && extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        PASTE_BLEND_V50_ALIASES);
        if (!hasV52 && !hasV50) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        final VerifiedMemberResolver resolver = support.resolver();
        if ((Boolean) support.callSites(resolver).canvasIsEditing().invoke(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        if (hasV52) {
            return applyPasteBlendSettingV52(extended, request);
        }
        return applyPasteBlendSettingV50(extended, request);
    }

    private EditorCommandResult applyPasteBlendSettingV52(
            final VerifiedMemberResolver extended, final EditorPasteBlendSettingRequest request) {
        final Object manager = extended.readStaticField(Aliases.EXTENDED_PASTE_BLEND_V52_MANAGER_INSTANCE);
        if (manager == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object data = extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_MANAGER_GET_DATA, manager);
        final Object state = extended.readStaticField(Aliases.EXTENDED_PASTE_BLEND_V52_STATE_FIELD);
        if (data == null || state == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final float prevWeight = (Float) extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_DATA_GET_WEIGHT, data);
        final boolean prevOverwrite =
                (Boolean) extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_DATA_GET_OVERWRITE, data);
        final float prevStateWeight = (Float) extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_STATE_GET_WEIGHT, state);
        final boolean prevStateFlag = (Boolean) extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_STATE_GET_FLAG, state);
        try {
            extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_DATA_SET_WEIGHT, data, request.blendWeight());
            extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_DATA_SET_OVERWRITE, data, request.overwriteKeyform());
            extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_STATE_SET_WEIGHT, state, request.blendWeight());
            extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_STATE_SET_FLAG, state, request.overwriteKeyform());

            final float actualWeight = (Float) extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_DATA_GET_WEIGHT, data);
            final boolean actualOverwrite =
                    (Boolean) extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_DATA_GET_OVERWRITE, data);
            final float actualStateWeight =
                    (Float) extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_STATE_GET_WEIGHT, state);
            final boolean actualStateFlag =
                    (Boolean) extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_STATE_GET_FLAG, state);
            if (Math.abs(actualWeight - request.blendWeight()) > WEIGHT_EPSILON
                    || actualOverwrite != request.overwriteKeyform()
                    || Math.abs(actualStateWeight - request.blendWeight()) > WEIGHT_EPSILON
                    || actualStateFlag != request.overwriteKeyform()) {
                throw new IllegalStateException("Paste-blend setting readback mismatch: weight=" + actualWeight
                        + ", overwrite=" + actualOverwrite + ", stateWeight=" + actualStateWeight + ", stateFlag="
                        + actualStateFlag);
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: restore previous paste-blend state on failure
            try {
                extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_DATA_SET_WEIGHT, data, prevWeight);
                extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_DATA_SET_OVERWRITE, data, prevOverwrite);
                extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_STATE_SET_WEIGHT, state, prevStateWeight);
                extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V52_STATE_SET_FLAG, state, prevStateFlag);
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private EditorCommandResult applyPasteBlendSettingV50(
            final VerifiedMemberResolver extended, final EditorPasteBlendSettingRequest request) {
        if (request.overwriteKeyform()) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        final Object setting = extended.construct(Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_CTOR);
        extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_LOAD, setting);
        final Object blendSetting = extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V50_GET_BLEND_SETTING, setting);
        if (blendSetting == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final float prevWeight100 =
                (Float) extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V50_GET_WEIGHT100, blendSetting);
        final float targetWeight100 = request.blendWeight() * 100.0f;
        try {
            extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V50_SET_WEIGHT100, blendSetting, targetWeight100);
            extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_SAVE, setting);

            final Object readbackSetting = extended.construct(Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_CTOR);
            extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_LOAD, readbackSetting);
            final Object readbackBlend =
                    extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V50_GET_BLEND_SETTING, readbackSetting);
            if (readbackBlend == null) {
                throw new IllegalStateException("Paste-blend setting readback returned null blendSetting");
            }
            final float actualWeight100 =
                    (Float) extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V50_GET_WEIGHT100, readbackBlend);
            if (Math.abs(actualWeight100 - targetWeight100) > WEIGHT100_EPSILON) {
                throw new IllegalStateException("Paste-blend setting readback mismatch: weight100=" + actualWeight100);
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: restore previous paste-blend config on failure
            try {
                extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V50_SET_WEIGHT100, blendSetting, prevWeight100);
                extended.invoke(Aliases.EXTENDED_PASTE_BLEND_V50_SETTING_SAVE, setting);
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private EditorCommandResult parameterBookmarkSetting(final EditorParameterBookmarkSettingRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        BOOKMARK_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        final Object appSetting = extended.readStaticField(Aliases.EXTENDED_APP_SETTING_INSTANCE);
        if (appSetting == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object animation = extended.invoke(Aliases.EXTENDED_APP_SETTING_ANIMATION, appSetting);
        if (animation == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object bookmark = extended.invoke(Aliases.EXTENDED_ANIMATION_PARAMETER_BOOKMARK, animation);
        if (bookmark == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final boolean oldRecall =
                (Boolean) extended.invoke(Aliases.EXTENDED_BOOKMARK_GET_WINDOW_POSITION_RECALL, bookmark);
        final boolean oldLock = (Boolean) extended.invoke(Aliases.EXTENDED_BOOKMARK_GET_DEFAULT_LOCK_PIN, bookmark);
        final boolean oldCopy =
                (Boolean) extended.invoke(Aliases.EXTENDED_BOOKMARK_GET_LABEL_COPY_WITH_TRACK, bookmark);
        final int oldWinOpacity = (Integer) extended.invoke(Aliases.EXTENDED_BOOKMARK_GET_WINDOW_OPACITY, bookmark);
        final int oldLblOpacity = (Integer) extended.invoke(Aliases.EXTENDED_BOOKMARK_GET_LABEL_OPACITY, bookmark);
        final int oldLblSize = (Integer) extended.invoke(Aliases.EXTENDED_BOOKMARK_GET_LABEL_SIZE_EFFECT, bookmark);
        final boolean oldHide = (Boolean) extended.invoke(Aliases.EXTENDED_BOOKMARK_GET_HIDE_LABEL, bookmark);
        try {
            extended.invoke(
                    Aliases.EXTENDED_BOOKMARK_SET_WINDOW_POSITION_RECALL, bookmark, request.windowPositionRecall());
            extended.invoke(Aliases.EXTENDED_BOOKMARK_SET_DEFAULT_LOCK_PIN, bookmark, request.defaultLockPin());
            extended.invoke(
                    Aliases.EXTENDED_BOOKMARK_SET_LABEL_COPY_WITH_TRACK, bookmark, request.labelCopyWithTrack());
            extended.invoke(Aliases.EXTENDED_BOOKMARK_SET_WINDOW_OPACITY, bookmark, request.windowOpacity());
            extended.invoke(Aliases.EXTENDED_BOOKMARK_SET_LABEL_OPACITY, bookmark, request.labelOpacity());
            extended.invoke(Aliases.EXTENDED_BOOKMARK_SET_LABEL_SIZE_EFFECT, bookmark, request.labelSizeEffect());
            extended.invoke(Aliases.EXTENDED_BOOKMARK_SET_HIDE_LABEL, bookmark, request.hideParameterBookmarkLabel());

            if ((Boolean) extended.invoke(Aliases.EXTENDED_BOOKMARK_GET_WINDOW_POSITION_RECALL, bookmark)
                            != request.windowPositionRecall()
                    || (Boolean) extended.invoke(Aliases.EXTENDED_BOOKMARK_GET_DEFAULT_LOCK_PIN, bookmark)
                            != request.defaultLockPin()
                    || (Boolean) extended.invoke(Aliases.EXTENDED_BOOKMARK_GET_LABEL_COPY_WITH_TRACK, bookmark)
                            != request.labelCopyWithTrack()
                    || (Integer) extended.invoke(Aliases.EXTENDED_BOOKMARK_GET_WINDOW_OPACITY, bookmark)
                            != request.windowOpacity()
                    || (Integer) extended.invoke(Aliases.EXTENDED_BOOKMARK_GET_LABEL_OPACITY, bookmark)
                            != request.labelOpacity()
                    || (Integer) extended.invoke(Aliases.EXTENDED_BOOKMARK_GET_LABEL_SIZE_EFFECT, bookmark)
                            != request.labelSizeEffect()
                    || (Boolean) extended.invoke(Aliases.EXTENDED_BOOKMARK_GET_HIDE_LABEL, bookmark)
                            != request.hideParameterBookmarkLabel()) {
                throw new IllegalStateException("Parameter bookmark setting readback mismatch");
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: restore previous bookmark settings on failure
            try {
                extended.invoke(Aliases.EXTENDED_BOOKMARK_SET_WINDOW_POSITION_RECALL, bookmark, oldRecall);
                extended.invoke(Aliases.EXTENDED_BOOKMARK_SET_DEFAULT_LOCK_PIN, bookmark, oldLock);
                extended.invoke(Aliases.EXTENDED_BOOKMARK_SET_LABEL_COPY_WITH_TRACK, bookmark, oldCopy);
                extended.invoke(Aliases.EXTENDED_BOOKMARK_SET_WINDOW_OPACITY, bookmark, oldWinOpacity);
                extended.invoke(Aliases.EXTENDED_BOOKMARK_SET_LABEL_OPACITY, bookmark, oldLblOpacity);
                extended.invoke(Aliases.EXTENDED_BOOKMARK_SET_LABEL_SIZE_EFFECT, bookmark, oldLblSize);
                extended.invoke(Aliases.EXTENDED_BOOKMARK_SET_HIDE_LABEL, bookmark, oldHide);
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private EditorCommandResult parameterGroupSetting(final EditorParameterGroupSettingRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        if (!extended.authorizesFeature(
                EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                PARAMETER_GROUP_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        support.requireModelingContextSelectors();
        support.requireCanvasEditSelectors();
        support.requireSimpleUndoSelectors();
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object group = parameterGroup(extended, context.modelSource(), request.groupId());
        if (group == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final String oldName = (String) extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_GET_NAME, group);
        final String oldDescription = (String) extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_GET_DESCRIPTION, group);
        final int undoPosBefore = support.undoPosition(context.editMode());
        try {
            final Object groupUndo = support.beginCanvasEdit(context, PARAMETER_GROUP_UNDO_LABEL);
            support.admitSimpleUndo(groupUndo, PARAMETER_GROUP_UNDO_LABEL, group);
            extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_SET_NAME, group, request.name());
            extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_SET_DESCRIPTION, group, request.description());
            final String actualName = (String) extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_GET_NAME, group);
            final String actualDescription =
                    (String) extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_GET_DESCRIPTION, group);
            if (!request.name().equals(actualName) || !request.description().equals(actualDescription)) {
                throw new IllegalStateException(
                        "Parameter group readback mismatch: name=" + actualName + " description=" + actualDescription);
            }
            support.endCanvasEditAndMarkDirty(context);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and readback unified in single boundary with fatal original preserved
            throw support.rollbackOrThrow(context.editMode(), undoPosBefore, failure, () -> {
                final String nameAfter = (String) extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_GET_NAME, group);
                final String descriptionAfter =
                        (String) extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_GET_DESCRIPTION, group);
                if (!Objects.equals(oldName, nameAfter) || !Objects.equals(oldDescription, descriptionAfter)) {
                    throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                            "parameter group rollback unverified: name=" + nameAfter + " description="
                                    + descriptionAfter + " expected name=" + oldName + " description="
                                    + oldDescription,
                            null);
                }
            });
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private EditorCommandResult parameterSetting(final EditorParameterSettingRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        PARAMETER_SETTING_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        support.requireModelingContextSelectors();
        support.requireCanvasEditSelectors();
        support.requireSimpleUndoSelectors();
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object target = parameter(extended, context.modelSource(), request.parameterId());
        if (target == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final String oldName = (String) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_NAME, target);
        final float oldMin = (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_MIN, target);
        final float oldDefault = (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_DEFAULT, target);
        final float oldMax = (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_MAX, target);
        final boolean oldRepeat = (Boolean) extended.invoke(Aliases.EXTENDED_PARAMETER_IS_REPEAT, target);
        final int undoPosBefore = support.undoPosition(context.editMode());
        try {
            final Object groupUndo = support.beginCanvasEdit(context, PARAMETER_UNDO_LABEL);
            support.admitSimpleUndo(groupUndo, PARAMETER_UNDO_LABEL, target);
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_NAME, target, request.name());
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_MIN, target, request.minValue());
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_MAX, target, request.maxValue());
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_DEFAULT, target, request.defaultValue());
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_REPEAT, target, request.repeat());
            if (!matches(target, extended, request)) {
                throw new IllegalStateException("Parameter setting readback mismatch");
            }
            support.endCanvasEditAndMarkDirty(context);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and readback unified in single boundary with fatal original preserved
            throw support.rollbackOrThrow(context.editMode(), undoPosBefore, failure, () -> {
                if (!Objects.equals(oldName, extended.invoke(Aliases.EXTENDED_PARAMETER_GET_NAME, target))
                        || Float.compare((Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_MIN, target), oldMin)
                                != 0
                        || Float.compare((Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_MAX, target), oldMax)
                                != 0
                        || Float.compare(
                                        (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_DEFAULT, target),
                                        oldDefault)
                                != 0
                        || (Boolean) extended.invoke(Aliases.EXTENDED_PARAMETER_IS_REPEAT, target) != oldRepeat) {
                    throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                            "parameter setting rollback unverified for " + request.parameterId(), null);
                }
            });
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private EditorCommandResult parameterDetailedSetting(final EditorParameterDetailedSettingRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        PARAMETER_DETAILED_SETTING_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        support.requireModelingContextSelectors();
        support.requireCanvasEditSelectors();
        support.requireSimpleUndoSelectors();
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object target = parameter(extended, context.modelSource(), request.parameterId());
        if (target == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final String oldName = (String) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_NAME, target);
        final float oldMin = (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_MIN, target);
        final float oldDefault = (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_DEFAULT, target);
        final float oldMax = (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_MAX, target);
        final boolean oldRepeat = (Boolean) extended.invoke(Aliases.EXTENDED_PARAMETER_IS_REPEAT, target);
        final int oldDecimalPlaces = (Integer) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_DECIMAL_PLACES, target);
        final String oldDescription = (String) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_DESCRIPTION, target);
        final int undoPosBefore = support.undoPosition(context.editMode());
        try {
            final Object groupUndo = support.beginCanvasEdit(context, PARAMETER_UNDO_LABEL);
            support.admitSimpleUndo(groupUndo, PARAMETER_UNDO_LABEL, target);
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_NAME, target, request.name());
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_MIN, target, request.minValue());
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_MAX, target, request.maxValue());
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_DEFAULT, target, request.defaultValue());
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_REPEAT, target, request.repeat());
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_DECIMAL_PLACES, target, request.decimalPlaces());
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_DESCRIPTION, target, request.description());
            if (!matchesDetailed(target, extended, request)) {
                throw new IllegalStateException("Parameter detailed setting readback mismatch");
            }
            support.endCanvasEditAndMarkDirty(context);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and readback unified in single boundary with fatal original preserved
            throw support.rollbackOrThrow(context.editMode(), undoPosBefore, failure, () -> {
                if (!Objects.equals(oldName, extended.invoke(Aliases.EXTENDED_PARAMETER_GET_NAME, target))
                        || Float.compare((Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_MIN, target), oldMin)
                                != 0
                        || Float.compare((Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_MAX, target), oldMax)
                                != 0
                        || Float.compare(
                                        (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_DEFAULT, target),
                                        oldDefault)
                                != 0
                        || (Boolean) extended.invoke(Aliases.EXTENDED_PARAMETER_IS_REPEAT, target) != oldRepeat
                        || (Integer) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_DECIMAL_PLACES, target)
                                != oldDecimalPlaces
                        || !Objects.equals(
                                oldDescription, extended.invoke(Aliases.EXTENDED_PARAMETER_GET_DESCRIPTION, target))) {
                    throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                            "parameter detailed setting rollback unverified for " + request.parameterId(), null);
                }
            });
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private EditorCommandResult morphTargetConstraintEdit(final EditorMorphTargetConstraintEditRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        final VerifiedMemberResolver modeling = modelingCommandResolver;
        if (extended == null
                || modeling == null
                || !support.resolver().cubismVersion().equals(modeling.cubismVersion())
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        MORPH_CONSTRAINT_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        support.requireModelingContextSelectors();
        support.requireCanvasEditSelectors();
        support.requireSimpleUndoSelectors();
        support.requireResolvable(modeling, Aliases.MODELING_SELECTOR, Aliases.MODELING_SELECTED_OBJECTS);
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object source = selectedParameterControllable(extended, modeling, context);
        if (source == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object morphTargetSet =
                extended.invoke(Aliases.EXTENDED_PARAMETER_CONTROLLABLE_GET_MORPH_TARGET_SET, source);
        if (morphTargetSet == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object constraints =
                extended.invoke(Aliases.EXTENDED_MORPH_TARGET_SET_GET_CONSTRAINT_SET, morphTargetSet);
        if (constraints == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        Object morphTargetGuid = null;
        Object constraintGuid = null;
        if (request.action() != EditorMorphTargetConstraintEditRequest.Action.CLEAR) {
            morphTargetGuid = parameterGuid(extended, context.modelSource(), request.morphTargetParameterId());
            constraintGuid = parameterGuid(extended, context.modelSource(), request.constraintParameterId());
            if (morphTargetGuid == null || constraintGuid == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
        }
        final Object resolvedMorphTargetGuid = morphTargetGuid;
        final Object resolvedConstraintGuid = constraintGuid;
        final int undoPosBefore = support.undoPosition(context.editMode());
        try {
            final Object groupUndo = support.beginCanvasEdit(context, MORPH_CONSTRAINT_UNDO_LABEL);
            support.admitSimpleUndo(groupUndo, MORPH_CONSTRAINT_UNDO_LABEL, constraints);
            switch (request.action()) {
                case CLEAR -> extended.invoke(Aliases.EXTENDED_MORPH_CONSTRAINT_CLEAR, constraints);
                case ADD -> {
                    if (!Boolean.TRUE.equals(extended.invoke(
                            Aliases.EXTENDED_MORPH_CONSTRAINT_TRY_ADD,
                            constraints,
                            resolvedMorphTargetGuid,
                            resolvedConstraintGuid,
                            Float.valueOf(request.constraintParameterValue()),
                            Float.valueOf(request.blendWeight())))) {
                        throw new VerifiedTypedEditorCommandOperations.InvalidState();
                    }
                    if (!hasMatchingConstraint(
                            extended, constraints, resolvedMorphTargetGuid, resolvedConstraintGuid)) {
                        throw new IllegalStateException("Morph target constraint add readback mismatch");
                    }
                }
                case REMOVE -> {
                    final Object matched = extended.invoke(
                            Aliases.EXTENDED_MORPH_CONSTRAINT_FIND,
                            constraints,
                            resolvedMorphTargetGuid,
                            resolvedConstraintGuid);
                    if (!(matched instanceof Iterable<?> matchedConstraints)
                            || !matchedConstraints.iterator().hasNext()) {
                        throw new VerifiedTypedEditorCommandOperations.InvalidState();
                    }
                    extended.invoke(Aliases.EXTENDED_MORPH_CONSTRAINT_REMOVE, constraints, matchedConstraints);
                    if (hasMatchingConstraint(extended, constraints, resolvedMorphTargetGuid, resolvedConstraintGuid)) {
                        throw new IllegalStateException("Morph target constraint remove readback mismatch");
                    }
                }
            }
            support.endCanvasEditAndMarkDirty(context);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback failure prioritized over ordinary failure, but fatal original preserved
            throw support.rollbackOrThrow(context.editMode(), undoPosBefore, failure);
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    /** Resolves one parameter group by {@code Id.getIdString()}, never by index or display name. */
    private Object parameterGroup(
            final VerifiedMemberResolver extended, final Object modelSource, final String groupId) {
        if (modelSource == null || groupId == null) {
            return null;
        }
        final Object groupSet = extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_PARAMETER_GROUP_SET, modelSource);
        if (groupSet == null) {
            return null;
        }
        final Object groups = extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_SET_GET_GROUPS, groupSet);
        if (!(groups instanceof List<?> candidates)) {
            return null;
        }
        for (Object group : candidates) {
            if (group == null) continue;
            final Object id = extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_GET_ID, group);
            if (id != null && groupId.equals(extended.invoke(Aliases.EXTENDED_ID_GET_ID_STRING, id))) {
                return group;
            }
        }
        return null;
    }

    /** Resolves one parameter by {@code Id.getIdString()}, never by display name or index. */
    private Object parameter(
            final VerifiedMemberResolver extended, final Object modelSource, final String parameterId) {
        if (modelSource == null || parameterId == null) {
            return null;
        }
        final Object parameters = extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS, modelSource);
        if (!(parameters instanceof List<?> candidates)) {
            return null;
        }
        for (Object candidate : candidates) {
            if (candidate == null) continue;
            final Object id = extended.invoke(Aliases.EXTENDED_PARAMETER_GET_ID, candidate);
            if (id != null && parameterId.equals(extended.invoke(Aliases.EXTENDED_ID_GET_ID_STRING, id))) {
                return candidate;
            }
        }
        return null;
    }

    /** Resolves a parameter identifier to the host's parameter GUID, or null when it is absent. */
    private Object parameterGuid(
            final VerifiedMemberResolver extended, final Object modelSource, final String parameterId) {
        final Object target = parameter(extended, modelSource, parameterId);
        return target == null ? null : extended.invoke(Aliases.EXTENDED_PARAMETER_GET_GUID, target);
    }

    /** Reports whether the constraint set currently contains a matching parameter-pair entry. */
    private static boolean hasMatchingConstraint(
            final VerifiedMemberResolver extended,
            final Object constraints,
            final Object morphTargetGuid,
            final Object constraintGuid) {
        final Object matched =
                extended.invoke(Aliases.EXTENDED_MORPH_CONSTRAINT_FIND, constraints, morphTargetGuid, constraintGuid);
        return matched instanceof Iterable<?> entries && entries.iterator().hasNext();
    }

    /** Picks the first selected modeling object that is a host parameter-controllable source. */
    private Object selectedParameterControllable(
            final VerifiedMemberResolver extended,
            final VerifiedMemberResolver modeling,
            final VerifiedCommandSupport.ModelingContext context) {
        for (Object candidate : support.selectedObjects(modeling, context.editMode())) {
            if (extended.isInstance(Aliases.EXTENDED_PARAMETER_CONTROLLABLE_SOURCE_CLASS, candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /** Reads back the parameter fields the request claims to have written. */
    private static boolean matches(
            final Object target, final VerifiedMemberResolver extended, final EditorParameterSettingRequest request) {
        return request.name().equals(extended.invoke(Aliases.EXTENDED_PARAMETER_GET_NAME, target))
                && Float.compare(
                                (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_MIN, target), request.minValue())
                        == 0
                && Float.compare(
                                (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_MAX, target), request.maxValue())
                        == 0
                && Float.compare(
                                (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_DEFAULT, target),
                                request.defaultValue())
                        == 0
                && (Boolean) extended.invoke(Aliases.EXTENDED_PARAMETER_IS_REPEAT, target) == request.repeat();
    }

    /** Reads back the parameter fields including decimalPlaces and description. */
    private static boolean matchesDetailed(
            final Object target,
            final VerifiedMemberResolver extended,
            final EditorParameterDetailedSettingRequest request) {
        return request.name().equals(extended.invoke(Aliases.EXTENDED_PARAMETER_GET_NAME, target))
                && Float.compare(
                                (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_MIN, target), request.minValue())
                        == 0
                && Float.compare(
                                (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_MAX, target), request.maxValue())
                        == 0
                && Float.compare(
                                (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_DEFAULT, target),
                                request.defaultValue())
                        == 0
                && (Boolean) extended.invoke(Aliases.EXTENDED_PARAMETER_IS_REPEAT, target) == request.repeat()
                && (Integer) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_DECIMAL_PLACES, target)
                        == request.decimalPlaces()
                && request.description().equals(extended.invoke(Aliases.EXTENDED_PARAMETER_GET_DESCRIPTION, target));
    }
}
