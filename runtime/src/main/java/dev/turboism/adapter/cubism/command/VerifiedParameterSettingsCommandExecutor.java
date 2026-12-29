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

    private final String PARAMETER_GROUP_UNDO_LABEL = "Edit Parameter Group";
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

    private GeneratedCommandExtendedCallSites ext(final VerifiedMemberResolver extended) {
        return support.extendedCallSites(extended);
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
        final Object holder = ext(extended).extendedMultiPasteInstance().readStatic();
        if (holder == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final boolean previous =
                (Boolean) ext(extended).extendedMultiPasteGetEnabled().invoke(holder);
        try {
            ext(extended).extendedMultiPasteSetEnabled().invoke(holder, request.enabled());
            final boolean actual =
                    (Boolean) ext(extended).extendedMultiPasteGetEnabled().invoke(holder);
            if (actual != request.enabled()) {
                throw new IllegalStateException("Multi-paste shape dialog preference readback mismatch: " + actual);
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: restore previous preference value on failure
            try {
                ext(extended).extendedMultiPasteSetEnabled().invoke(holder, previous);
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
        final Object manager =
                ext(extended).extendedPasteBlendV52ManagerInstance().readStatic();
        if (manager == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object data = ext(extended).extendedPasteBlendV52ManagerGetData().invoke(manager);
        final Object state = ext(extended).extendedPasteBlendV52StateField().readStatic();
        if (data == null || state == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final float prevWeight =
                (Float) ext(extended).extendedPasteBlendV52DataGetWeight().invoke(data);
        final boolean prevOverwrite =
                (Boolean) ext(extended).extendedPasteBlendV52DataGetOverwrite().invoke(data);
        final float prevStateWeight =
                (Float) ext(extended).extendedPasteBlendV52StateGetWeight().invoke(state);
        final boolean prevStateFlag =
                (Boolean) ext(extended).extendedPasteBlendV52StateGetFlag().invoke(state);
        try {
            ext(extended).extendedPasteBlendV52DataSetWeight().invoke(data, request.blendWeight());
            ext(extended).extendedPasteBlendV52DataSetOverwrite().invoke(data, request.overwriteKeyform());
            ext(extended).extendedPasteBlendV52StateSetWeight().invoke(state, request.blendWeight());
            ext(extended).extendedPasteBlendV52StateSetFlag().invoke(state, request.overwriteKeyform());

            final float actualWeight =
                    (Float) ext(extended).extendedPasteBlendV52DataGetWeight().invoke(data);
            final boolean actualOverwrite = (Boolean)
                    ext(extended).extendedPasteBlendV52DataGetOverwrite().invoke(data);
            final float actualStateWeight =
                    (Float) ext(extended).extendedPasteBlendV52StateGetWeight().invoke(state);
            final boolean actualStateFlag =
                    (Boolean) ext(extended).extendedPasteBlendV52StateGetFlag().invoke(state);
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
                ext(extended).extendedPasteBlendV52DataSetWeight().invoke(data, prevWeight);
                ext(extended).extendedPasteBlendV52DataSetOverwrite().invoke(data, prevOverwrite);
                ext(extended).extendedPasteBlendV52StateSetWeight().invoke(state, prevStateWeight);
                ext(extended).extendedPasteBlendV52StateSetFlag().invoke(state, prevStateFlag);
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
        final Object setting = ext(extended).extendedPasteBlendV50SettingCtor().construct();
        ext(extended).extendedPasteBlendV50SettingLoad().invoke(setting);
        final Object blendSetting =
                ext(extended).extendedPasteBlendV50GetBlendSetting().invoke(setting);
        if (blendSetting == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final float prevWeight100 =
                (Float) ext(extended).extendedPasteBlendV50GetWeight100().invoke(blendSetting);
        final float targetWeight100 = request.blendWeight() * 100.0f;
        try {
            ext(extended).extendedPasteBlendV50SetWeight100().invoke(blendSetting, targetWeight100);
            ext(extended).extendedPasteBlendV50SettingSave().invoke(setting);

            final Object readbackSetting =
                    ext(extended).extendedPasteBlendV50SettingCtor().construct();
            ext(extended).extendedPasteBlendV50SettingLoad().invoke(readbackSetting);
            final Object readbackBlend =
                    ext(extended).extendedPasteBlendV50GetBlendSetting().invoke(readbackSetting);
            if (readbackBlend == null) {
                throw new IllegalStateException("Paste-blend setting readback returned null blendSetting");
            }
            final float actualWeight100 =
                    (Float) ext(extended).extendedPasteBlendV50GetWeight100().invoke(readbackBlend);
            if (Math.abs(actualWeight100 - targetWeight100) > WEIGHT100_EPSILON) {
                throw new IllegalStateException("Paste-blend setting readback mismatch: weight100=" + actualWeight100);
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: restore previous paste-blend config on failure
            try {
                ext(extended).extendedPasteBlendV50SetWeight100().invoke(blendSetting, prevWeight100);
                ext(extended).extendedPasteBlendV50SettingSave().invoke(setting);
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
        final Object appSetting = ext(extended).extendedAppSettingInstance().readStatic();
        if (appSetting == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object animation = ext(extended).extendedAppSettingAnimation().invoke(appSetting);
        if (animation == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object bookmark =
                ext(extended).extendedAnimationParameterBookmark().invoke(animation);
        if (bookmark == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final boolean oldRecall = (Boolean)
                ext(extended).extendedBookmarkGetWindowPositionRecall().invoke(bookmark);
        final boolean oldLock =
                (Boolean) ext(extended).extendedBookmarkGetDefaultLockPin().invoke(bookmark);
        final boolean oldCopy =
                (Boolean) ext(extended).extendedBookmarkGetLabelCopyWithTrack().invoke(bookmark);
        final int oldWinOpacity =
                (Integer) ext(extended).extendedBookmarkGetWindowOpacity().invoke(bookmark);
        final int oldLblOpacity =
                (Integer) ext(extended).extendedBookmarkGetLabelOpacity().invoke(bookmark);
        final int oldLblSize =
                (Integer) ext(extended).extendedBookmarkGetLabelSizeEffect().invoke(bookmark);
        final boolean oldHide =
                (Boolean) ext(extended).extendedBookmarkGetHideLabel().invoke(bookmark);
        try {
            ext(extended).extendedBookmarkSetWindowPositionRecall().invoke(bookmark, request.windowPositionRecall());
            ext(extended).extendedBookmarkSetDefaultLockPin().invoke(bookmark, request.defaultLockPin());
            ext(extended).extendedBookmarkSetLabelCopyWithTrack().invoke(bookmark, request.labelCopyWithTrack());
            ext(extended).extendedBookmarkSetWindowOpacity().invoke(bookmark, request.windowOpacity());
            ext(extended).extendedBookmarkSetLabelOpacity().invoke(bookmark, request.labelOpacity());
            ext(extended).extendedBookmarkSetLabelSizeEffect().invoke(bookmark, request.labelSizeEffect());
            ext(extended).extendedBookmarkSetHideLabel().invoke(bookmark, request.hideParameterBookmarkLabel());

            if ((Boolean) ext(extended)
                                    .extendedBookmarkGetWindowPositionRecall()
                                    .invoke(bookmark)
                            != request.windowPositionRecall()
                    || (Boolean) ext(extended)
                                    .extendedBookmarkGetDefaultLockPin()
                                    .invoke(bookmark)
                            != request.defaultLockPin()
                    || (Boolean) ext(extended)
                                    .extendedBookmarkGetLabelCopyWithTrack()
                                    .invoke(bookmark)
                            != request.labelCopyWithTrack()
                    || (Integer) ext(extended)
                                    .extendedBookmarkGetWindowOpacity()
                                    .invoke(bookmark)
                            != request.windowOpacity()
                    || (Integer) ext(extended).extendedBookmarkGetLabelOpacity().invoke(bookmark)
                            != request.labelOpacity()
                    || (Integer) ext(extended)
                                    .extendedBookmarkGetLabelSizeEffect()
                                    .invoke(bookmark)
                            != request.labelSizeEffect()
                    || (Boolean) ext(extended).extendedBookmarkGetHideLabel().invoke(bookmark)
                            != request.hideParameterBookmarkLabel()) {
                throw new IllegalStateException("Parameter bookmark setting readback mismatch");
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: restore previous bookmark settings on failure
            try {
                ext(extended).extendedBookmarkSetWindowPositionRecall().invoke(bookmark, oldRecall);
                ext(extended).extendedBookmarkSetDefaultLockPin().invoke(bookmark, oldLock);
                ext(extended).extendedBookmarkSetLabelCopyWithTrack().invoke(bookmark, oldCopy);
                ext(extended).extendedBookmarkSetWindowOpacity().invoke(bookmark, oldWinOpacity);
                ext(extended).extendedBookmarkSetLabelOpacity().invoke(bookmark, oldLblOpacity);
                ext(extended).extendedBookmarkSetLabelSizeEffect().invoke(bookmark, oldLblSize);
                ext(extended).extendedBookmarkSetHideLabel().invoke(bookmark, oldHide);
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
        final String oldName =
                (String) ext(extended).extendedParameterGroupGetName().invoke(group);
        final String oldDescription =
                (String) ext(extended).extendedParameterGroupGetDescription().invoke(group);
        final int undoPosBefore = support.undoPosition(context.editMode());
        try {
            final Object groupUndo = support.beginCanvasEdit(context, PARAMETER_GROUP_UNDO_LABEL);
            support.admitSimpleUndo(groupUndo, PARAMETER_GROUP_UNDO_LABEL, group);
            ext(extended).extendedParameterGroupSetName().invoke(group, request.name());
            ext(extended).extendedParameterGroupSetDescription().invoke(group, request.description());
            final String actualName =
                    (String) ext(extended).extendedParameterGroupGetName().invoke(group);
            final String actualDescription = (String)
                    ext(extended).extendedParameterGroupGetDescription().invoke(group);
            if (!request.name().equals(actualName) || !request.description().equals(actualDescription)) {
                throw new IllegalStateException(
                        "Parameter group readback mismatch: name=" + actualName + " description=" + actualDescription);
            }
            support.endCanvasEditAndMarkDirty(context);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and readback unified in single boundary with fatal original preserved
            throw support.rollbackOrThrow(context.editMode(), undoPosBefore, failure, () -> {
                final String nameAfter =
                        (String) ext(extended).extendedParameterGroupGetName().invoke(group);
                final String descriptionAfter = (String)
                        ext(extended).extendedParameterGroupGetDescription().invoke(group);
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
        final String oldName = (String) ext(extended).extendedParameterGetName().invoke(target);
        final float oldMin = (Float) ext(extended).extendedParameterGetMin().invoke(target);
        final float oldDefault =
                (Float) ext(extended).extendedParameterGetDefault().invoke(target);
        final float oldMax = (Float) ext(extended).extendedParameterGetMax().invoke(target);
        final boolean oldRepeat =
                (Boolean) ext(extended).extendedParameterIsRepeat().invoke(target);
        final int undoPosBefore = support.undoPosition(context.editMode());
        try {
            final Object groupUndo = support.beginCanvasEdit(context, PARAMETER_UNDO_LABEL);
            support.admitSimpleUndo(groupUndo, PARAMETER_UNDO_LABEL, target);
            ext(extended).extendedParameterSetName().invoke(target, request.name());
            ext(extended).extendedParameterSetMin().invoke(target, request.minValue());
            ext(extended).extendedParameterSetMax().invoke(target, request.maxValue());
            ext(extended).extendedParameterSetDefault().invoke(target, request.defaultValue());
            ext(extended).extendedParameterSetRepeat().invoke(target, request.repeat());
            if (!matches(target, extended, request)) {
                throw new IllegalStateException("Parameter setting readback mismatch");
            }
            support.endCanvasEditAndMarkDirty(context);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and readback unified in single boundary with fatal original preserved
            throw support.rollbackOrThrow(context.editMode(), undoPosBefore, failure, () -> {
                if (!Objects.equals(
                                oldName,
                                ext(extended).extendedParameterGetName().invoke(target))
                        || Float.compare(
                                        (Float) ext(extended)
                                                .extendedParameterGetMin()
                                                .invoke(target),
                                        oldMin)
                                != 0
                        || Float.compare(
                                        (Float) ext(extended)
                                                .extendedParameterGetMax()
                                                .invoke(target),
                                        oldMax)
                                != 0
                        || Float.compare(
                                        (Float) ext(extended)
                                                .extendedParameterGetDefault()
                                                .invoke(target),
                                        oldDefault)
                                != 0
                        || (Boolean) ext(extended).extendedParameterIsRepeat().invoke(target) != oldRepeat) {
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
        final String oldName = (String) ext(extended).extendedParameterGetName().invoke(target);
        final float oldMin = (Float) ext(extended).extendedParameterGetMin().invoke(target);
        final float oldDefault =
                (Float) ext(extended).extendedParameterGetDefault().invoke(target);
        final float oldMax = (Float) ext(extended).extendedParameterGetMax().invoke(target);
        final boolean oldRepeat =
                (Boolean) ext(extended).extendedParameterIsRepeat().invoke(target);
        final int oldDecimalPlaces =
                (Integer) ext(extended).extendedParameterGetDecimalPlaces().invoke(target);
        final String oldDescription =
                (String) ext(extended).extendedParameterGetDescription().invoke(target);
        final int undoPosBefore = support.undoPosition(context.editMode());
        try {
            final Object groupUndo = support.beginCanvasEdit(context, PARAMETER_UNDO_LABEL);
            support.admitSimpleUndo(groupUndo, PARAMETER_UNDO_LABEL, target);
            ext(extended).extendedParameterSetName().invoke(target, request.name());
            ext(extended).extendedParameterSetMin().invoke(target, request.minValue());
            ext(extended).extendedParameterSetMax().invoke(target, request.maxValue());
            ext(extended).extendedParameterSetDefault().invoke(target, request.defaultValue());
            ext(extended).extendedParameterSetRepeat().invoke(target, request.repeat());
            ext(extended).extendedParameterSetDecimalPlaces().invoke(target, request.decimalPlaces());
            ext(extended).extendedParameterSetDescription().invoke(target, request.description());
            if (!matchesDetailed(target, extended, request)) {
                throw new IllegalStateException("Parameter detailed setting readback mismatch");
            }
            support.endCanvasEditAndMarkDirty(context);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and readback unified in single boundary with fatal original preserved
            throw support.rollbackOrThrow(context.editMode(), undoPosBefore, failure, () -> {
                if (!Objects.equals(
                                oldName,
                                ext(extended).extendedParameterGetName().invoke(target))
                        || Float.compare(
                                        (Float) ext(extended)
                                                .extendedParameterGetMin()
                                                .invoke(target),
                                        oldMin)
                                != 0
                        || Float.compare(
                                        (Float) ext(extended)
                                                .extendedParameterGetMax()
                                                .invoke(target),
                                        oldMax)
                                != 0
                        || Float.compare(
                                        (Float) ext(extended)
                                                .extendedParameterGetDefault()
                                                .invoke(target),
                                        oldDefault)
                                != 0
                        || (Boolean) ext(extended).extendedParameterIsRepeat().invoke(target) != oldRepeat
                        || (Integer) ext(extended)
                                        .extendedParameterGetDecimalPlaces()
                                        .invoke(target)
                                != oldDecimalPlaces
                        || !Objects.equals(
                                oldDescription,
                                ext(extended).extendedParameterGetDescription().invoke(target))) {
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
                ext(extended).extendedParameterControllableGetMorphTargetSet().invoke(source);
        if (morphTargetSet == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object constraints =
                ext(extended).extendedMorphTargetSetGetConstraintSet().invoke(morphTargetSet);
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
                case CLEAR -> ext(extended).extendedMorphConstraintClear().invoke(constraints);
                case ADD -> {
                    if (!Boolean.TRUE.equals(ext(extended)
                            .extendedMorphConstraintTryAdd()
                            .invoke(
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
                    final Object matched = ext(extended)
                            .extendedMorphConstraintFind()
                            .invoke(constraints, resolvedMorphTargetGuid, resolvedConstraintGuid);
                    if (!(matched instanceof Iterable<?> matchedConstraints)
                            || !matchedConstraints.iterator().hasNext()) {
                        throw new VerifiedTypedEditorCommandOperations.InvalidState();
                    }
                    ext(extended).extendedMorphConstraintRemove().invoke(constraints, matchedConstraints);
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
        final Object groupSet =
                ext(extended).extendedModelSourceGetParameterGroupSet().invoke(modelSource);
        if (groupSet == null) {
            return null;
        }
        final Object groups = ext(extended).extendedParameterGroupSetGetGroups().invoke(groupSet);
        if (!(groups instanceof List<?> candidates)) {
            return null;
        }
        for (Object group : candidates) {
            if (group == null) continue;
            final Object id = ext(extended).extendedParameterGroupGetId().invoke(group);
            if (id != null
                    && groupId.equals(ext(extended).extendedIdGetIdString().invoke(id))) {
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
        final Object parameters =
                ext(extended).extendedModelSourceGetAllParameters().invoke(modelSource);
        if (!(parameters instanceof List<?> candidates)) {
            return null;
        }
        for (Object candidate : candidates) {
            if (candidate == null) continue;
            final Object id = ext(extended).extendedParameterGetId().invoke(candidate);
            if (id != null
                    && parameterId.equals(ext(extended).extendedIdGetIdString().invoke(id))) {
                return candidate;
            }
        }
        return null;
    }

    /** Resolves a parameter identifier to the host's parameter GUID, or null when it is absent. */
    private Object parameterGuid(
            final VerifiedMemberResolver extended, final Object modelSource, final String parameterId) {
        final Object target = parameter(extended, modelSource, parameterId);
        return target == null ? null : ext(extended).extendedParameterGetGuid().invoke(target);
    }

    /** Reports whether the constraint set currently contains a matching parameter-pair entry. */
    private boolean hasMatchingConstraint(
            final VerifiedMemberResolver extended,
            final Object constraints,
            final Object morphTargetGuid,
            final Object constraintGuid) {
        final Object matched =
                ext(extended).extendedMorphConstraintFind().invoke(constraints, morphTargetGuid, constraintGuid);
        return matched instanceof Iterable<?> entries && entries.iterator().hasNext();
    }

    /** Picks the first selected modeling object that is a host parameter-controllable source. */
    private Object selectedParameterControllable(
            final VerifiedMemberResolver extended,
            final VerifiedMemberResolver modeling,
            final VerifiedCommandSupport.ModelingContext context) {
        for (Object candidate : support.selectedObjects(modeling, context.editMode())) {
            if (ext(extended).extendedParameterControllableSourceClass().isInstance(candidate)) {
                return candidate;
            }
        }
        return null;
    }

    /** Reads back the parameter fields the request claims to have written. */
    private boolean matches(
            final Object target, final VerifiedMemberResolver extended, final EditorParameterSettingRequest request) {
        return request.name().equals(ext(extended).extendedParameterGetName().invoke(target))
                && Float.compare((Float) ext(extended).extendedParameterGetMin().invoke(target), request.minValue())
                        == 0
                && Float.compare((Float) ext(extended).extendedParameterGetMax().invoke(target), request.maxValue())
                        == 0
                && Float.compare(
                                (Float) ext(extended)
                                        .extendedParameterGetDefault()
                                        .invoke(target),
                                request.defaultValue())
                        == 0
                && (Boolean) ext(extended).extendedParameterIsRepeat().invoke(target) == request.repeat();
    }

    /** Reads back the parameter fields including decimalPlaces and description. */
    private boolean matchesDetailed(
            final Object target,
            final VerifiedMemberResolver extended,
            final EditorParameterDetailedSettingRequest request) {
        return request.name().equals(ext(extended).extendedParameterGetName().invoke(target))
                && Float.compare((Float) ext(extended).extendedParameterGetMin().invoke(target), request.minValue())
                        == 0
                && Float.compare((Float) ext(extended).extendedParameterGetMax().invoke(target), request.maxValue())
                        == 0
                && Float.compare(
                                (Float) ext(extended)
                                        .extendedParameterGetDefault()
                                        .invoke(target),
                                request.defaultValue())
                        == 0
                && (Boolean) ext(extended).extendedParameterIsRepeat().invoke(target) == request.repeat()
                && (Integer) ext(extended).extendedParameterGetDecimalPlaces().invoke(target) == request.decimalPlaces()
                && request.description()
                        .equals(ext(extended).extendedParameterGetDescription().invoke(target));
    }
}
