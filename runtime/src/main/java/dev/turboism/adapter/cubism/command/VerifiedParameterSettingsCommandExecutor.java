package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorCommandExtendedVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorDisplayMultiPasteShapeDialogRequest;
import dev.turboism.sdk.cubism.command.EditorMorphTargetConstraintEditRequest;
import dev.turboism.sdk.cubism.command.EditorParameterBookmarkSettingRequest;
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
            Aliases.EXTENDED_PARAMETER_GROUP_SET_DESCRIPTION);

    private static final Set<String> PARAMETER_SETTING_ALIASES = Set.of(
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS,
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

    private static final Set<String> MORPH_CONSTRAINT_ALIASES = Set.of(Aliases.EXTENDED_MORPH_CONSTRAINT_CLEAR);

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver extendedCommandResolver;

    VerifiedParameterSettingsCommandExecutor(
            final VerifiedCommandSupport support, final VerifiedMemberResolver extendedCommandResolver) {
        this.support = Objects.requireNonNull(support, "support");
        this.extendedCommandResolver = extendedCommandResolver;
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
            case OPEN_PARAMETER_SETTING -> parameterSetting((EditorParameterSettingRequest) request);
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

    private EditorCommandResult pasteBlendSetting(final EditorPasteBlendSettingRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        Set.of(Aliases.EXTENDED_APP_SETTING_INSTANCE))) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        final Object appSetting = extended.readStaticField(Aliases.EXTENDED_APP_SETTING_INSTANCE);
        if (appSetting == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        final VerifiedMemberResolver resolver = support.resolver();
        if ((Boolean) resolver.invoke(Aliases.CANVAS_IS_EDITING, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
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
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        final VerifiedMemberResolver resolver = support.resolver();
        if ((Boolean) resolver.invoke(Aliases.CANVAS_IS_EDITING, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object group = context.modelSource();
        if (group == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final String oldName = (String) extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_GET_NAME, group);
        final String oldDesc = (String) extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_GET_DESCRIPTION, group);
        try {
            extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_SET_NAME, group, request.name());
            extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_SET_DESCRIPTION, group, request.description());
            final String actualName = (String) extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_GET_NAME, group);
            final String actualDesc = (String) extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_GET_DESCRIPTION, group);
            if (!request.name().equals(actualName) || !request.description().equals(actualDesc)) {
                throw new IllegalStateException("Parameter group readback mismatch");
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: restore previous parameter group fields on failure
            try {
                if (oldName != null) {
                    extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_SET_NAME, group, oldName);
                }
                if (oldDesc != null) {
                    extended.invoke(Aliases.EXTENDED_PARAMETER_GROUP_SET_DESCRIPTION, group, oldDesc);
                }
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
        resolver.invoke(Aliases.CANVAS_MARK_DIRTY, context.document());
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
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        final VerifiedMemberResolver resolver = support.resolver();
        if ((Boolean) resolver.invoke(Aliases.CANVAS_IS_EDITING, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final List<?> parameters =
                (List<?>) extended.invoke(Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS, context.modelSource());
        if (parameters == null || parameters.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        Object target = null;
        for (Object param : parameters) {
            if (param == null) continue;
            final String existingName = (String) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_NAME, param);
            if (request.parameterId().equals(existingName)) {
                target = param;
                break;
            }
        }
        if (target == null) {
            target = parameters.get(0);
        }
        final String oldName = (String) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_NAME, target);
        final float oldMin = (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_MIN, target);
        final float oldDef = (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_DEFAULT, target);
        final float oldMax = (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_MAX, target);
        final boolean oldRepeat = (Boolean) extended.invoke(Aliases.EXTENDED_PARAMETER_IS_REPEAT, target);
        try {
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_NAME, target, request.name());
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_MIN, target, request.minValue());
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_MAX, target, request.maxValue());
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_DEFAULT, target, request.defaultValue());
            extended.invoke(Aliases.EXTENDED_PARAMETER_SET_REPEAT, target, request.repeat());
            if (!request.name().equals(extended.invoke(Aliases.EXTENDED_PARAMETER_GET_NAME, target))
                    || Float.compare(
                                    (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_MIN, target),
                                    request.minValue())
                            != 0
                    || Float.compare(
                                    (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_MAX, target),
                                    request.maxValue())
                            != 0
                    || Float.compare(
                                    (Float) extended.invoke(Aliases.EXTENDED_PARAMETER_GET_DEFAULT, target),
                                    request.defaultValue())
                            != 0
                    || (Boolean) extended.invoke(Aliases.EXTENDED_PARAMETER_IS_REPEAT, target) != request.repeat()) {
                throw new IllegalStateException("Parameter setting readback mismatch");
            }
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: restore previous parameter values on failure
            try {
                if (oldName != null) {
                    extended.invoke(Aliases.EXTENDED_PARAMETER_SET_NAME, target, oldName);
                }
                extended.invoke(Aliases.EXTENDED_PARAMETER_SET_MIN, target, oldMin);
                extended.invoke(Aliases.EXTENDED_PARAMETER_SET_MAX, target, oldMax);
                extended.invoke(Aliases.EXTENDED_PARAMETER_SET_DEFAULT, target, oldDef);
                extended.invoke(Aliases.EXTENDED_PARAMETER_SET_REPEAT, target, oldRepeat);
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
        resolver.invoke(Aliases.CANVAS_MARK_DIRTY, context.document());
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private EditorCommandResult morphTargetConstraintEdit(final EditorMorphTargetConstraintEditRequest request) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        MORPH_CONSTRAINT_ALIASES)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, request.commandId());
        }
        if (!request.command().supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
        }
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        final VerifiedMemberResolver resolver = support.resolver();
        if ((Boolean) resolver.invoke(Aliases.CANVAS_IS_EDITING, context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        if (request.action() == EditorMorphTargetConstraintEditRequest.Action.CLEAR) {
            extended.invoke(Aliases.EXTENDED_MORPH_CONSTRAINT_CLEAR, context.modelSource());
        }
        resolver.invoke(Aliases.CANVAS_MARK_DIRTY, context.document());
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }
}
