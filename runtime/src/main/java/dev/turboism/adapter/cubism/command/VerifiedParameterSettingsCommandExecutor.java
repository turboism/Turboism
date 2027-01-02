package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.constraint.VerifiedMorphTargetConstraintSupport;
import dev.turboism.adapter.cubism.command.modeling.EditorCommandLifecycleHooks;
import dev.turboism.adapter.cubism.editor.parameter.EditorParameterDefinitionWriteAccess;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureLifecycleEvents;
import dev.turboism.adapter.cubism.editor.parameter.ParameterStructureVetoedException;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorCommandExtendedVerificationManifest;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorParameterDefinitionWriteSelectorContract;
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
import dev.turboism.sdk.cubism.event.ParameterStructureLifecycleEvent;
import dev.turboism.sdk.cubism.id.ParameterGroupId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterDefinition;
import dev.turboism.sdk.cubism.model.ParameterMetadata;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.modeling.ModelingCommandLifecycleEvent;
import java.nio.file.Path;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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

    private static final String EXTENDED_UNDO_LISTENER_CLASS = "cubism.editor-command.extended.undo-listener.class";
    private static final String PARAMETER_GROUP_UNDO_LABEL = "Edit Parameter Group";

    private static final Set<String> PARAMETER_GROUP_ALIASES = Set.of(
            Aliases.EXTENDED_PARAMETER_GROUP_GET_NAME,
            Aliases.EXTENDED_PARAMETER_GROUP_SET_NAME,
            Aliases.EXTENDED_PARAMETER_GROUP_GET_DESCRIPTION,
            Aliases.EXTENDED_PARAMETER_GROUP_SET_DESCRIPTION,
            Aliases.EXTENDED_PARAMETER_GROUP_GET_ID,
            Aliases.EXTENDED_PARAMETER_GROUP_SET_ID,
            Aliases.EXTENDED_PARAMETER_GROUP_ID_CTOR,
            Aliases.EXTENDED_PARAMETER_GROUP_SET_GET_GROUPS,
            Aliases.EXTENDED_MODEL_SOURCE_GET_PARAMETER_GROUP_SET,
            Aliases.EXTENDED_MODEL_SOURCE_GET_HANDLER,
            "cubism.editor-command.extended.model-handler.validate-id",
            "cubism.editor-command.extended.model-handler.get-id-map",
            "cubism.editor-command.extended.model-handler.id-check-ok",
            "cubism.editor-command.extended.model-source.update-param-instance",
            Aliases.EXTENDED_VIEW_CONTEXT_GET_COMPLETE_PACK,
            Aliases.EXTENDED_COMPLETE_PACK_GET_UPDATE_MANAGER,
            Aliases.EXTENDED_UPDATE_MANAGER_UPDATE_PARAMETER,
            "cubism.editor-command.extended.undoable.add-listener",
            EXTENDED_UNDO_LISTENER_CLASS,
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
            VerifiedMorphTargetConstraintSupport.EXTENDED_MORPH_CONSTRAINT_REMOVE_ENTRY,
            VerifiedMorphTargetConstraintSupport.EXTENDED_MORPH_CONSTRAINT_GET_PARAMETER_VALUE,
            VerifiedMorphTargetConstraintSupport.EXTENDED_MORPH_CONSTRAINT_GET_BLEND_WEIGHT,
            "cubism.editor-command.extended.morph-constraint-set.create-undo-default",
            Aliases.EXTENDED_MORPH_TARGET_SET_GET_CONSTRAINT_SET,
            "cubism.editor-command.extended.morph-target-utils.instance",
            "cubism.editor-command.extended.morph-target-utils.is-supported",
            "cubism.editor-command.extended.morph-target-parameter-utils.instance",
            "cubism.editor-command.extended.morph-target-parameter-utils.has-morph-target",
            Aliases.EXTENDED_PARAMETER_CONTROLLABLE_SOURCE_CLASS,
            Aliases.EXTENDED_PARAMETER_CONTROLLABLE_GET_MORPH_TARGET_SET,
            Aliases.EXTENDED_MODEL_SOURCE_GET_ALL_PARAMETERS,
            Aliases.EXTENDED_MODEL_SOURCE_UPDATE_INSTANCES,
            "cubism.editor-command.extended.undoable.add-listener",
            EXTENDED_UNDO_LISTENER_CLASS,
            Aliases.EXTENDED_PARAMETER_GET_ID,
            Aliases.EXTENDED_PARAMETER_GET_GUID,
            Aliases.EXTENDED_ID_GET_ID_STRING);

    private static final Set<String> REQUIRED_DETAILED_DEFINITION_WRITE_ALIASES = Stream.concat(
                    EditorParameterDefinitionWriteSelectorContract.REQUIRED_ALIASES.stream(),
                    EditorParameterDefinitionWriteSelectorContract.METADATA_ALIASES.stream())
            .collect(Collectors.toUnmodifiableSet());

    private static final String MORPH_CONSTRAINT_UNDO_LABEL = "Edit Morph Target Constraint";

    private final VerifiedCommandSupport support;
    private final VerifiedMemberResolver extendedCommandResolver;
    private final VerifiedMemberResolver modelingCommandResolver;
    private final VerifiedMemberResolver editorModelResolver;
    private final Supplier<CubismModel> activeModelSupplier;
    private volatile ParameterStructureLifecycleEvents parameterStructureLifecycleEvents;
    private volatile Supplier<String> modelIdentitySupplier;
    private volatile EditorCommandLifecycleHooks.ShapeCopyPasteLifecycle shapeCopyPasteLifecycle;
    private volatile EditorCommandLifecycleHooks.ModelingCommandLifecycle modelingCommandLifecycle;

    VerifiedParameterSettingsCommandExecutor(
            final VerifiedCommandSupport support,
            final VerifiedMemberResolver extendedCommandResolver,
            final VerifiedMemberResolver modelingCommandResolver) {
        this(support, extendedCommandResolver, modelingCommandResolver, null, null);
    }

    VerifiedParameterSettingsCommandExecutor(
            final VerifiedCommandSupport support,
            final VerifiedMemberResolver extendedCommandResolver,
            final VerifiedMemberResolver modelingCommandResolver,
            final VerifiedMemberResolver editorModelResolver,
            final Supplier<CubismModel> activeModelSupplier) {
        this.support = Objects.requireNonNull(support, "support");
        this.extendedCommandResolver = extendedCommandResolver;
        this.modelingCommandResolver = modelingCommandResolver;
        this.editorModelResolver = editorModelResolver;
        this.activeModelSupplier = activeModelSupplier;
    }

    void bindParameterStructureLifecycleEvents(
            final ParameterStructureLifecycleEvents events, final Supplier<String> modelIdentitySupplier) {
        this.parameterStructureLifecycleEvents = Objects.requireNonNull(events, "events");
        this.modelIdentitySupplier = modelIdentitySupplier;
    }

    void bindShapeCopyPasteLifecycle(final EditorCommandLifecycleHooks.ShapeCopyPasteLifecycle lifecycle) {
        this.shapeCopyPasteLifecycle = lifecycle;
    }

    void bindModelingCommandLifecycle(final EditorCommandLifecycleHooks.ModelingCommandLifecycle lifecycle) {
        this.modelingCommandLifecycle = lifecycle;
    }

    private EditorCommandResult executeWithModelingLifecycle(
            final ModelingCommandLifecycleEvent.Operation operation,
            final Optional<String> detail,
            final String commandId,
            final Supplier<EditorCommandResult> action) {
        return EditorCommandLifecycleHooks.executeWithModelingLifecycle(
                modelingCommandLifecycle, operation, detail, commandId, action);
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
        return executeWithModelingLifecycle(
                ModelingCommandLifecycleEvent.Operation.DISPLAY_MULTI_PASTE_SHAPE_DIALOG,
                Optional.of("enabled=" + request.enabled()),
                request.commandId(),
                () -> {
                    final boolean previous = (Boolean)
                            ext(extended).extendedMultiPasteGetEnabled().invoke(holder);
                    try {
                        ext(extended).extendedMultiPasteSetEnabled().invoke(holder, request.enabled());
                        final boolean actual = (Boolean)
                                ext(extended).extendedMultiPasteGetEnabled().invoke(holder);
                        if (actual != request.enabled()) {
                            throw new IllegalStateException(
                                    "Multi-paste shape dialog preference readback mismatch: " + actual);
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
                });
    }

    private EditorCommandResult pasteBlendSetting(final EditorPasteBlendSettingRequest request) {
        return VerifiedParamControllerDisplaySettingsCommandExecutor.PasteBlendSettingHandler.execute(
                support, extendedCommandResolver, request, shapeCopyPasteLifecycle);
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
        return executeWithModelingLifecycle(
                ModelingCommandLifecycleEvent.Operation.OPEN_PARAMETER_BOOKMARK_SETTING,
                Optional.empty(),
                request.commandId(),
                () -> {
                    final boolean oldRecall = (Boolean) ext(extended)
                            .extendedBookmarkGetWindowPositionRecall()
                            .invoke(bookmark);
                    final boolean oldLock = (Boolean)
                            ext(extended).extendedBookmarkGetDefaultLockPin().invoke(bookmark);
                    final boolean oldCopy = (Boolean) ext(extended)
                            .extendedBookmarkGetLabelCopyWithTrack()
                            .invoke(bookmark);
                    final int oldWinOpacity = (Integer)
                            ext(extended).extendedBookmarkGetWindowOpacity().invoke(bookmark);
                    final int oldLblOpacity = (Integer)
                            ext(extended).extendedBookmarkGetLabelOpacity().invoke(bookmark);
                    final int oldLblSize = (Integer)
                            ext(extended).extendedBookmarkGetLabelSizeEffect().invoke(bookmark);
                    final boolean oldHide = (Boolean)
                            ext(extended).extendedBookmarkGetHideLabel().invoke(bookmark);
                    try {
                        ext(extended)
                                .extendedBookmarkSetWindowPositionRecall()
                                .invoke(bookmark, request.windowPositionRecall());
                        ext(extended).extendedBookmarkSetDefaultLockPin().invoke(bookmark, request.defaultLockPin());
                        ext(extended)
                                .extendedBookmarkSetLabelCopyWithTrack()
                                .invoke(bookmark, request.labelCopyWithTrack());
                        ext(extended).extendedBookmarkSetWindowOpacity().invoke(bookmark, request.windowOpacity());
                        ext(extended).extendedBookmarkSetLabelOpacity().invoke(bookmark, request.labelOpacity());
                        ext(extended).extendedBookmarkSetLabelSizeEffect().invoke(bookmark, request.labelSizeEffect());
                        ext(extended)
                                .extendedBookmarkSetHideLabel()
                                .invoke(bookmark, request.hideParameterBookmarkLabel());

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
                                || (Integer) ext(extended)
                                                .extendedBookmarkGetLabelOpacity()
                                                .invoke(bookmark)
                                        != request.labelOpacity()
                                || (Integer) ext(extended)
                                                .extendedBookmarkGetLabelSizeEffect()
                                                .invoke(bookmark)
                                        != request.labelSizeEffect()
                                || (Boolean) ext(extended)
                                                .extendedBookmarkGetHideLabel()
                                                .invoke(bookmark)
                                        != request.hideParameterBookmarkLabel()) {
                            throw new IllegalStateException("Parameter bookmark setting readback mismatch");
                        }
                    } catch (RuntimeException | Error failure) {
                        // @containment-exempt: restore previous bookmark settings on failure
                        try {
                            ext(extended)
                                    .extendedBookmarkSetWindowPositionRecall()
                                    .invoke(bookmark, oldRecall);
                            ext(extended).extendedBookmarkSetDefaultLockPin().invoke(bookmark, oldLock);
                            ext(extended)
                                    .extendedBookmarkSetLabelCopyWithTrack()
                                    .invoke(bookmark, oldCopy);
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
                });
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
        VerifiedCommandSupport.requireResolvable(extended, PARAMETER_GROUP_ALIASES.toArray(String[]::new));
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object group = parameterGroup(extended, context.modelSource(), request.groupId());
        if (group == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final String targetGroupId = request.newGroupId() != null ? request.newGroupId() : request.groupId();
        final boolean renamingId = !targetGroupId.equals(request.groupId());
        Object newGroupIdObj = null;
        if (renamingId) {
            if (!isValidAndUniqueGroupId(extended, context.modelSource(), targetGroupId)) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            newGroupIdObj = ext(extended).extendedParameterGroupIdCtor().construct(targetGroupId);
            if (newGroupIdObj == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
        }
        final String oldId = parameterGroupIdString(extended, group);
        final String oldName =
                (String) ext(extended).extendedParameterGroupGetName().invoke(group);
        final String oldDescription =
                (String) ext(extended).extendedParameterGroupGetDescription().invoke(group);
        final Object resolvedNewGroupIdObj = newGroupIdObj;
        final Supplier<EditorCommandResult> writeAction = () -> applyParameterGroupMutation(
                extended,
                context,
                request,
                group,
                targetGroupId,
                renamingId,
                resolvedNewGroupIdObj,
                oldId,
                oldName,
                oldDescription);
        final boolean renamingGroup = renamingId || !Objects.equals(oldName, request.name());
        final ParameterStructureLifecycleEvents events = parameterStructureLifecycleEvents;
        if (renamingGroup && events != null) {
            final String effectiveOldId = oldId != null && !oldId.isBlank() ? oldId : request.groupId();
            final String modelIdentity = resolveModelIdentity(context.modelSource());
            final Optional<ParameterGroupId> beforeGroupId = Optional.of(new ParameterGroupId(effectiveOldId));
            final Optional<ParameterGroupId> afterGroupId = Optional.of(new ParameterGroupId(targetGroupId));
            final Optional<String> groupName = Optional.of(request.name());
            try {
                return events.runVetoedLifecycle(
                        ParameterStructureLifecycleEvent.Operation.RENAME_GROUP,
                        modelIdentity,
                        List.of(),
                        beforeGroupId,
                        afterGroupId,
                        groupName,
                        PARAMETER_GROUP_UNDO_LABEL,
                        writeAction,
                        result -> result != null && result.executed());
            } catch (final ParameterStructureVetoedException vetoed) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, request.commandId());
            }
        }
        final boolean changingDescription = !Objects.equals(oldDescription, request.description());
        if (changingDescription && events != null) {
            final String effectiveOldId = oldId != null && !oldId.isBlank() ? oldId : request.groupId();
            final String modelIdentity = resolveModelIdentity(context.modelSource());
            final Optional<ParameterGroupId> groupId = Optional.of(new ParameterGroupId(effectiveOldId));
            try {
                return events.runVetoedLifecycle(
                        ParameterStructureLifecycleEvent.Operation.SET_GROUP_DESCRIPTION,
                        modelIdentity,
                        List.of(),
                        groupId,
                        groupId,
                        Optional.of(request.name()),
                        PARAMETER_GROUP_UNDO_LABEL,
                        writeAction,
                        result -> result != null && result.executed());
            } catch (final ParameterStructureVetoedException vetoed) {
                return new EditorCommandResult(EditorCommandResult.Status.REJECTED, request.commandId());
            }
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                writeAction, result -> result != null && result.executed());
    }

    private EditorCommandResult applyParameterGroupMutation(
            final VerifiedMemberResolver extended,
            final VerifiedCommandSupport.ModelingContext context,
            final EditorParameterGroupSettingRequest request,
            final Object group,
            final String targetGroupId,
            final boolean renamingId,
            final Object newGroupIdObj,
            final String oldId,
            final String oldName,
            final String oldDescription) {
        final int undoPosBefore = support.undoPosition(context.editMode());
        try {
            final Object groupUndo = support.beginCanvasEdit(context, PARAMETER_GROUP_UNDO_LABEL);
            support.admitSimpleUndo(groupUndo, PARAMETER_GROUP_UNDO_LABEL, group);
            registerUndoRedoSyncListener(extended, groupUndo, () -> syncParameterGroupState(extended, context));
            if (renamingId) {
                ext(extended).extendedParameterGroupSetId().invoke(group, newGroupIdObj);
            }
            ext(extended).extendedParameterGroupSetName().invoke(group, request.name());
            ext(extended).extendedParameterGroupSetDescription().invoke(group, request.description());
            final String actualId = parameterGroupIdString(extended, group);
            final String actualName =
                    (String) ext(extended).extendedParameterGroupGetName().invoke(group);
            final String actualDescription = (String)
                    ext(extended).extendedParameterGroupGetDescription().invoke(group);
            if (!targetGroupId.equals(actualId)
                    || !request.name().equals(actualName)
                    || !request.description().equals(actualDescription)) {
                throw new IllegalStateException("Parameter group readback mismatch: id=" + actualId + " name="
                        + actualName + " description=" + actualDescription);
            }
            support.endCanvasEditAndMarkDirty(context);
            syncParameterGroupState(extended, context);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback and readback unified in single boundary with fatal original preserved
            throw support.rollbackOrThrow(context.editMode(), undoPosBefore, failure, () -> {
                final String idAfter = parameterGroupIdString(extended, group);
                final String nameAfter =
                        (String) ext(extended).extendedParameterGroupGetName().invoke(group);
                final String descriptionAfter = (String)
                        ext(extended).extendedParameterGroupGetDescription().invoke(group);
                if (!Objects.equals(oldId, idAfter)
                        || !Objects.equals(oldName, nameAfter)
                        || !Objects.equals(oldDescription, descriptionAfter)) {
                    throw new VerifiedTypedEditorCommandOperations.RollbackFailed(
                            "parameter group rollback unverified: id=" + idAfter + " name=" + nameAfter
                                    + " description=" + descriptionAfter + " expected id=" + oldId + " name=" + oldName
                                    + " description=" + oldDescription,
                            null);
                }
                syncParameterGroupState(extended, context);
            });
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private String resolveModelIdentity(final Object modelSource) {
        final Supplier<String> supplier = this.modelIdentitySupplier;
        if (supplier != null) {
            try {
                final String identity = supplier.get();
                if (identity != null && !identity.isBlank()) {
                    return identity;
                }
            } catch (final RuntimeException ignored) {
                // Fall back to process-local model identity when the canonical supplier is unavailable.
            }
        }
        return "editor-model:" + Integer.toHexString(System.identityHashCode(modelSource));
    }

    private boolean isValidAndUniqueGroupId(
            final VerifiedMemberResolver extended, final Object modelSource, final String candidateId) {
        final Object modelHandler =
                ext(extended).extendedModelSourceGetHandler().invoke(modelSource);
        if (modelHandler == null) {
            return false;
        }
        final Object idMap = ext(extended).extendedModelHandlerGetIdMap().invoke(modelHandler);
        if (idMap == null) {
            return false;
        }
        final Object okResult = ext(extended).extendedModelHandlerIdCheckOk().readStatic();
        if (okResult == null) {
            return false;
        }
        final Object checkResult =
                ext(extended).extendedModelHandlerValidateId().invoke(modelHandler, candidateId, Boolean.FALSE, idMap);
        return okResult.equals(checkResult);
    }

    private String parameterGroupIdString(final VerifiedMemberResolver extended, final Object group) {
        final Object idObj = ext(extended).extendedParameterGroupGetId().invoke(group);
        return idObj == null
                ? null
                : (String) ext(extended).extendedIdGetIdString().invoke(idObj);
    }

    private void syncParameterGroupState(
            final VerifiedMemberResolver extended, final VerifiedCommandSupport.ModelingContext context) {
        ext(extended).extendedModelSourceUpdateParamInstance().invoke(context.modelSource(), Boolean.TRUE);
        final Object viewContext = context.viewContext();
        if (viewContext == null) {
            return;
        }
        final Object completePack =
                ext(extended).extendedViewContextGetCompletePack().invoke(viewContext);
        if (completePack == null) {
            return;
        }
        final Object updateManager =
                ext(extended).extendedCompletePackGetUpdateManager().invoke(completePack);
        if (updateManager != null) {
            ext(extended).extendedUpdateManagerUpdateParameter().invoke(updateManager, Boolean.FALSE);
        }
    }

    private EditorCommandResult parameterSetting(final EditorParameterSettingRequest request) {
        return applyParameterDefinitionSetting(
                request.commandId(),
                request.command(),
                PARAMETER_SETTING_ALIASES,
                request.parameterId(),
                request.name(),
                request.minValue(),
                request.defaultValue(),
                request.maxValue(),
                request.repeat(),
                ParameterMetadata.empty());
    }

    private EditorCommandResult parameterDetailedSetting(final EditorParameterDetailedSettingRequest request) {
        return applyParameterDefinitionSetting(
                request.commandId(),
                request.command(),
                PARAMETER_DETAILED_SETTING_ALIASES,
                request.parameterId(),
                request.name(),
                request.minValue(),
                request.defaultValue(),
                request.maxValue(),
                request.repeat(),
                ParameterMetadata.of(request.decimalPlaces(), request.description()));
    }

    private EditorCommandResult applyParameterDefinitionSetting(
            final String commandId,
            final EditorParameterizedCommand command,
            final Set<String> extendedAliases,
            final String parameterId,
            final String name,
            final float minValue,
            final float defaultValue,
            final float maxValue,
            final boolean repeat,
            final ParameterMetadata metadata) {
        final VerifiedMemberResolver extended = extendedCommandResolver;
        if (extended == null
                || !extended.authorizesFeature(
                        EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                        EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                        extendedAliases)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
        }
        if (!command.supports(extended.cubismVersion())) {
            return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, commandId);
        }
        final Set<String> requiredWriteAliases = metadata.isEmpty()
                ? EditorParameterDefinitionWriteSelectorContract.REQUIRED_ALIASES
                : REQUIRED_DETAILED_DEFINITION_WRITE_ALIASES;
        if (editorModelResolver == null
                || activeModelSupplier == null
                || !editorModelResolver.authorizesFeature(
                        EditorParameterDefinitionWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorParameterDefinitionWriteSelectorContract.CAPABILITY_ID,
                        requiredWriteAliases)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
        }
        support.requireModelingContextSelectors();
        support.requireCanvasEditSelectors();
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final CubismModel model = activeModelSupplier.get();
        if (model == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final ParameterId id = new ParameterId(parameterId);
        final Parameter target;
        try {
            target = model.parameters().find(id);
        } catch (NoSuchElementException absent) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final ParameterType currentType = target.type();
        if (currentType == null || currentType == ParameterType.UNKNOWN) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final ParameterDefinition definition =
                new ParameterDefinition(id, name, minValue, defaultValue, maxValue, currentType, repeat);
        try {
            target.updateDefinition(definition, metadata);
        } catch (ParameterStructureVetoedException | LifecycleOperationVetoedException vetoed) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
        } catch (ModelObjectOperationException opFailure) {
            final EditorCommandResult.Status status =
                    switch (opFailure.code()) {
                        case CONFLICT -> EditorCommandResult.Status.REJECTED;
                        case UNAVAILABLE -> EditorCommandResult.Status.UNAVAILABLE;
                        case INVALID_REQUEST, NOT_FOUND, STALE -> EditorCommandResult.Status.INVALID_STATE;
                        default -> EditorCommandResult.Status.FAILED;
                    };
            return new EditorCommandResult(status, commandId);
        } catch (EditorParameterDefinitionWriteAccess.ValidationRejectedException
                | IllegalArgumentException
                | NoSuchElementException rejected) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        } catch (UnsupportedOperationException unavailable) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
        } catch (VerifiedAccessException accessFailure) {
            if (accessFailure.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION) {
                return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
            }
            throw accessFailure;
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId),
                EditorCommandResult::executed);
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
        VerifiedCommandSupport.requireResolvable(extended, MORPH_CONSTRAINT_ALIASES.toArray(String[]::new));
        support.requireResolvable(
                modeling,
                Aliases.MODELING_SELECTOR,
                Aliases.MODELING_SELECTED_OBJECTS,
                Aliases.MODELING_UPDATE_MANAGER,
                Aliases.MODELING_UPDATE_INSPECTOR);
        final VerifiedCommandSupport.ModelingContext context = support.openModelingContext();
        if (support.isCanvasEditing(context.editMode())) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        Object morphTargetGuid = null;
        Object constraintGuid = null;
        if (request.action() != EditorMorphTargetConstraintEditRequest.Action.CLEAR) {
            final Object morphParam = parameter(extended, context.modelSource(), request.morphTargetParameterId());
            final Object constraintParam = parameter(extended, context.modelSource(), request.constraintParameterId());
            morphTargetGuid = morphParam == null
                    ? null
                    : ext(extended).extendedParameterGetGuid().invoke(morphParam);
            constraintGuid = constraintParam == null
                    ? null
                    : ext(extended).extendedParameterGetGuid().invoke(constraintParam);
            if (morphTargetGuid == null || constraintGuid == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
        }
        final GeneratedCommandExtendedCallSites extCallSites = ext(extended);
        final VerifiedMorphTargetConstraintSupport.Handles constraintHandles =
                new VerifiedMorphTargetConstraintSupport.Handles(
                        extCallSites.extendedMorphConstraintFind(),
                        extCallSites.extendedMorphConstraintGetParameterValue(),
                        extCallSites.extendedMorphConstraintGetBlendWeight(),
                        extCallSites.extendedMorphTargetUtilsInstance(),
                        extCallSites.extendedMorphTargetUtilsIsSupported(),
                        extCallSites.extendedMorphTargetParameterUtilsInstance(),
                        extCallSites.extendedMorphTargetParameterUtilsHasMorphTarget(),
                        extCallSites.extendedParameterControllableSourceClass(),
                        extCallSites.extendedParameterControllableGetMorphTargetSet(),
                        extCallSites.extendedMorphTargetSetGetConstraintSet());
        final List<Object> targetConstraintSets = VerifiedMorphTargetConstraintSupport.selectedEligibleConstraintSets(
                constraintHandles,
                support.selectedObjects(modeling, context.editMode()),
                request.action(),
                morphTargetGuid);
        if (targetConstraintSets.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }
        final Object resolvedMorphTargetGuid = morphTargetGuid;
        final Object resolvedConstraintGuid = constraintGuid;
        return executeWithModelingLifecycle(
                ModelingCommandLifecycleEvent.Operation.SHOW_MORPH_TARGET_CONSTRAINT_EDIT_DIALOG,
                Optional.of("action=" + request.action() + ",targets=" + targetConstraintSets.size()),
                request.commandId(),
                () -> {
                    final int undoPosBefore = support.undoPosition(context.editMode());
                    final Runnable sync = () -> {
                        ext(extended).extendedModelSourceUpdateInstances().invoke(context.modelSource());
                        support.refreshModelingInspector(modeling);
                    };
                    try {
                        final Object groupUndo = support.beginCanvasEdit(context, MORPH_CONSTRAINT_UNDO_LABEL);
                        registerUndoRedoSyncListener(extended, groupUndo, sync);
                        boolean anyRemoved = false;
                        for (final Object constraints : targetConstraintSets) {
                            final Object undoable = ext(extended)
                                    .extendedMorphConstraintCreateUndoDefault()
                                    .invokeStatic(constraints, null, Integer.valueOf(1), null);
                            support.admitUndoable(groupUndo, MORPH_CONSTRAINT_UNDO_LABEL, undoable);
                            switch (request.action()) {
                                case CLEAR ->
                                    ext(extended).extendedMorphConstraintClear().invoke(constraints);
                                case ADD -> {
                                    for (final Object conflicting :
                                            VerifiedMorphTargetConstraintSupport.matchingEntries(
                                                    constraintHandles,
                                                    constraints,
                                                    resolvedMorphTargetGuid,
                                                    resolvedConstraintGuid,
                                                    request.constraintParameterValue())) {
                                        extCallSites
                                                .extendedMorphConstraintRemoveEntry()
                                                .invoke(constraints, conflicting);
                                    }
                                    if (!Boolean.TRUE.equals(extCallSites
                                            .extendedMorphConstraintTryAdd()
                                            .invoke(
                                                    constraints,
                                                    resolvedMorphTargetGuid,
                                                    resolvedConstraintGuid,
                                                    Float.valueOf(request.constraintParameterValue()),
                                                    Float.valueOf(request.blendWeight())))) {
                                        throw new VerifiedTypedEditorCommandOperations.InvalidState();
                                    }
                                    if (!VerifiedMorphTargetConstraintSupport.hasMatchingConstraint(
                                            constraintHandles,
                                            constraints,
                                            resolvedMorphTargetGuid,
                                            resolvedConstraintGuid,
                                            request.constraintParameterValue(),
                                            Float.valueOf(request.blendWeight()))) {
                                        throw new IllegalStateException(
                                                "Morph target constraint add readback mismatch");
                                    }
                                }
                                case REMOVE -> {
                                    final List<Object> matchedEntries =
                                            VerifiedMorphTargetConstraintSupport.matchingEntries(
                                                    constraintHandles,
                                                    constraints,
                                                    resolvedMorphTargetGuid,
                                                    resolvedConstraintGuid,
                                                    request.constraintParameterValue());
                                    if (!matchedEntries.isEmpty()) {
                                        for (final Object entry : matchedEntries) {
                                            extCallSites
                                                    .extendedMorphConstraintRemoveEntry()
                                                    .invoke(constraints, entry);
                                        }
                                        if (VerifiedMorphTargetConstraintSupport.hasMatchingConstraint(
                                                constraintHandles,
                                                constraints,
                                                resolvedMorphTargetGuid,
                                                resolvedConstraintGuid,
                                                request.constraintParameterValue(),
                                                null)) {
                                            throw new IllegalStateException(
                                                    "Morph target constraint remove readback mismatch");
                                        }
                                        anyRemoved = true;
                                    }
                                }
                            }
                        }
                        if (request.action() == EditorMorphTargetConstraintEditRequest.Action.REMOVE && !anyRemoved) {
                            throw new VerifiedTypedEditorCommandOperations.InvalidState();
                        }
                        support.endCanvasEditAndMarkDirty(context);
                        sync.run();
                    } catch (RuntimeException | Error failure) {
                        // @containment-exempt: rollback failure prioritized over ordinary failure, but fatal original
                        // preserved
                        throw support.rollbackOrThrow(context.editMode(), undoPosBefore, failure, sync);
                    }
                    return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
                });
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

    private void registerUndoRedoSyncListener(
            final VerifiedMemberResolver extended, final Object groupUndo, final Runnable onUndoOrRedo) {
        final Object listener = extended.createFunctionalProxy(EXTENDED_UNDO_LISTENER_CLASS, ignored -> {
            onUndoOrRedo.run();
            return null;
        });
        ext(extended).extendedUndoableAddListener().invoke(groupUndo, listener);
    }
}
