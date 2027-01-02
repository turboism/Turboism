package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.RollbackFailed;
import dev.turboism.adapter.cubism.command.modeling.EditorCommandLifecycleHooks;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorCommandExtendedVerificationManifest;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorParamControllerDisplaySettingsRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.command.EditorPasteBlendSettingRequest;
import dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent;
import java.nio.file.Path;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Domain-scoped executor for Cubism 5.2+ Parameter Controller canvas display settings
 * ({@link EditorParameterizedCommand#PARAM_CONTROLLER_DISPLAY_SETTING_DIALOG}).
 */
final class VerifiedParamControllerDisplaySettingsCommandExecutor implements VerifiedParameterizedCommandExecutor {

    private static final Set<EditorParameterizedCommand> SUPPORTED =
            Set.of(EditorParameterizedCommand.PARAM_CONTROLLER_DISPLAY_SETTING_DIALOG);

    private final VerifiedCommandSupport support;

    VerifiedParamControllerDisplaySettingsCommandExecutor(final VerifiedCommandSupport support) {
        this.support = Objects.requireNonNull(support, "support");
    }

    @Override
    public Set<EditorParameterizedCommand> supportedCommands() {
        return SUPPORTED;
    }

    @Override
    public EditorCommandResult execute(final EditorParameterizedRequest request, final Path resolvedFile) {
        final EditorParamControllerDisplaySettingsRequest settings =
                (EditorParamControllerDisplaySettingsRequest) request;
        support.requireResolvable(
                Aliases.PARAM_CTRL_DISPLAY_APP_SETTING_INSTANCE,
                Aliases.PARAM_CTRL_DISPLAY_GET_TOOL,
                Aliases.PARAM_CTRL_DISPLAY_GET_SETTING,
                Aliases.PARAM_CTRL_DISPLAY_IS_SHOW_MARKER_NAME,
                Aliases.PARAM_CTRL_DISPLAY_SET_SHOW_MARKER_NAME,
                Aliases.PARAM_CTRL_DISPLAY_IS_SHOW_MARKER_TARGET_LINK,
                Aliases.PARAM_CTRL_DISPLAY_SET_SHOW_MARKER_TARGET_LINK,
                Aliases.PARAM_CTRL_DISPLAY_IS_SHOW_MOVE_AREA,
                Aliases.PARAM_CTRL_DISPLAY_SET_SHOW_MOVE_AREA,
                Aliases.PARAM_CTRL_DISPLAY_IS_SHOW_WHEN_PLAY_SCENE,
                Aliases.PARAM_CTRL_DISPLAY_SET_SHOW_WHEN_PLAY_SCENE,
                Aliases.PARAM_CTRL_DISPLAY_IS_SHOW_WHEN_HIDE_TRACK,
                Aliases.PARAM_CTRL_DISPLAY_SET_SHOW_WHEN_HIDE_TRACK,
                Aliases.CANVAS_COMPLETE_PACK,
                Aliases.GRID_UPDATE_MANAGER,
                Aliases.GRID_REPAINT_DEFAULT,
                support.appInstanceAlias());

        final VerifiedMemberResolver resolver = support.resolver();
        final Object appSetting = support.callSites(resolver)
                .paramCtrlDisplayAppSettingInstanceStaticField()
                .readStatic();
        final Object toolSetting = appSetting == null
                ? null
                : support.callSites(resolver).paramCtrlDisplayGetTool().invoke(appSetting);
        final Object paramCtrlSetting = toolSetting == null
                ? null
                : support.callSites(resolver).paramCtrlDisplayGetSetting().invoke(toolSetting);
        if (paramCtrlSetting == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
        }

        final boolean oldShowMarkerName = (Boolean)
                support.callSites(resolver).paramCtrlDisplayIsShowMarkerName().invoke(paramCtrlSetting);
        final boolean oldShowMarkerTargetLink = (Boolean) support.callSites(resolver)
                .paramCtrlDisplayIsShowMarkerTargetLink()
                .invoke(paramCtrlSetting);
        final boolean oldShowMoveArea = (Boolean)
                support.callSites(resolver).paramCtrlDisplayIsShowMoveArea().invoke(paramCtrlSetting);
        final boolean oldShowWhenPlayScene = (Boolean) support.callSites(resolver)
                .paramCtrlDisplayIsShowWhenPlayScene()
                .invoke(paramCtrlSetting);
        final boolean oldShowWhenHideTrack = (Boolean) support.callSites(resolver)
                .paramCtrlDisplayIsShowWhenHideTrack()
                .invoke(paramCtrlSetting);

        if (oldShowMarkerName == settings.showMarkerName()
                && oldShowMarkerTargetLink == settings.showMarkerTargetLink()
                && oldShowMoveArea == settings.showMoveArea()
                && oldShowWhenPlayScene == settings.showWhenPlayScene()
                && oldShowWhenHideTrack == settings.showWhenHideTrack()) {
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }

        try {
            applyFlags(
                    resolver,
                    paramCtrlSetting,
                    settings.showMarkerName(),
                    settings.showMarkerTargetLink(),
                    settings.showMoveArea(),
                    settings.showWhenPlayScene(),
                    settings.showWhenHideTrack());
            if ((Boolean) support.callSites(resolver)
                                    .paramCtrlDisplayIsShowMarkerName()
                                    .invoke(paramCtrlSetting)
                            != settings.showMarkerName()
                    || (Boolean) support.callSites(resolver)
                                    .paramCtrlDisplayIsShowMarkerTargetLink()
                                    .invoke(paramCtrlSetting)
                            != settings.showMarkerTargetLink()
                    || (Boolean) support.callSites(resolver)
                                    .paramCtrlDisplayIsShowMoveArea()
                                    .invoke(paramCtrlSetting)
                            != settings.showMoveArea()
                    || (Boolean) support.callSites(resolver)
                                    .paramCtrlDisplayIsShowWhenPlayScene()
                                    .invoke(paramCtrlSetting)
                            != settings.showWhenPlayScene()
                    || (Boolean) support.callSites(resolver)
                                    .paramCtrlDisplayIsShowWhenHideTrack()
                                    .invoke(paramCtrlSetting)
                            != settings.showWhenHideTrack()) {
                throw new IllegalStateException("param-controller display settings write was not persisted");
            }
            repaintCanvas(resolver);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: rollback failure prioritized over ordinary failure, but fatal original preserved
            try {
                rollbackFlags(
                        resolver,
                        paramCtrlSetting,
                        oldShowMarkerName,
                        oldShowMarkerTargetLink,
                        oldShowMoveArea,
                        oldShowWhenPlayScene,
                        oldShowWhenHideTrack);
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: rollback failure merged with fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
    }

    private void applyFlags(
            final VerifiedMemberResolver resolver,
            final Object paramCtrlSetting,
            final boolean showMarkerName,
            final boolean showMarkerTargetLink,
            final boolean showMoveArea,
            final boolean showWhenPlayScene,
            final boolean showWhenHideTrack) {
        support.callSites(resolver).paramCtrlDisplaySetShowMarkerName().invoke(paramCtrlSetting, showMarkerName);
        support.callSites(resolver)
                .paramCtrlDisplaySetShowMarkerTargetLink()
                .invoke(paramCtrlSetting, showMarkerTargetLink);
        support.callSites(resolver).paramCtrlDisplaySetShowMoveArea().invoke(paramCtrlSetting, showMoveArea);
        support.callSites(resolver).paramCtrlDisplaySetShowWhenPlayScene().invoke(paramCtrlSetting, showWhenPlayScene);
        support.callSites(resolver).paramCtrlDisplaySetShowWhenHideTrack().invoke(paramCtrlSetting, showWhenHideTrack);
    }

    private void rollbackFlags(
            final VerifiedMemberResolver resolver,
            final Object paramCtrlSetting,
            final boolean oldShowMarkerName,
            final boolean oldShowMarkerTargetLink,
            final boolean oldShowMoveArea,
            final boolean oldShowWhenPlayScene,
            final boolean oldShowWhenHideTrack) {
        Throwable failure = null;
        try {
            applyFlags(
                    resolver,
                    paramCtrlSetting,
                    oldShowMarkerName,
                    oldShowMarkerTargetLink,
                    oldShowMoveArea,
                    oldShowWhenPlayScene,
                    oldShowWhenHideTrack);
        } catch (RuntimeException restoreFailure) {
            failure = restoreFailure;
        }
        try {
            repaintCanvas(resolver);
        } catch (RuntimeException refreshFailure) {
            failure = failure == null ? refreshFailure : failure;
        }
        final boolean restored;
        try {
            restored = (Boolean) support.callSites(resolver)
                                    .paramCtrlDisplayIsShowMarkerName()
                                    .invoke(paramCtrlSetting)
                            == oldShowMarkerName
                    && (Boolean) support.callSites(resolver)
                                    .paramCtrlDisplayIsShowMarkerTargetLink()
                                    .invoke(paramCtrlSetting)
                            == oldShowMarkerTargetLink
                    && (Boolean) support.callSites(resolver)
                                    .paramCtrlDisplayIsShowMoveArea()
                                    .invoke(paramCtrlSetting)
                            == oldShowMoveArea
                    && (Boolean) support.callSites(resolver)
                                    .paramCtrlDisplayIsShowWhenPlayScene()
                                    .invoke(paramCtrlSetting)
                            == oldShowWhenPlayScene
                    && (Boolean) support.callSites(resolver)
                                    .paramCtrlDisplayIsShowWhenHideTrack()
                                    .invoke(paramCtrlSetting)
                            == oldShowWhenHideTrack;
        } catch (RuntimeException readbackFailure) {
            failure = failure == null ? readbackFailure : failure;
            throw new RollbackFailed("param-controller display settings rollback could not be read back", failure);
        }
        if (failure != null || !restored) {
            throw new RollbackFailed(
                    "param-controller display settings rollback unverified: failure=" + failure + " restored="
                            + restored,
                    failure);
        }
    }

    private void repaintCanvas(final VerifiedMemberResolver resolver) {
        final Object app = support.appInstance();
        final Object pack = app == null
                ? null
                : support.callSites(resolver).canvasCompletePack().invoke(app);
        if (pack == null) {
            return;
        }
        final Object updateManager =
                support.callSites(resolver).gridUpdateManager().invoke(pack);
        if (updateManager != null) {
            support.callSites(resolver).gridRepaintDefaultStatic().invokeStatic(updateManager, null, 1, null);
        }
    }

    /**
     * Verified handler for {@code OPEN_PASTE_BLEND_SETTING_DIALOG} with
     * {@link ShapeCopyPasteLifecycleEvent.Operation#UPDATE_BLEND_SETTINGS} veto and lifecycle support.
     */
    static final class PasteBlendSettingHandler {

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

        private PasteBlendSettingHandler() {}

        static EditorCommandResult execute(
                final VerifiedCommandSupport support,
                final VerifiedMemberResolver extended,
                final EditorPasteBlendSettingRequest request,
                final EditorCommandLifecycleHooks.ShapeCopyPasteLifecycle lifecycle) {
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
            if (!hasV52 && request.overwriteKeyform()) {
                return new EditorCommandResult(EditorCommandResult.Status.UNSUPPORTED_VERSION, request.commandId());
            }
            final Optional<String> detail =
                    Optional.of("weight=" + request.blendWeight() + ",overwriteKeyform=" + request.overwriteKeyform());
            final Supplier<EditorCommandResult> writeAction =
                    () -> hasV52 ? applyV52(support, extended, request) : applyV50(support, extended, request);
            if (lifecycle != null) {
                return lifecycle.execute(
                        ShapeCopyPasteLifecycleEvent.Operation.UPDATE_BLEND_SETTINGS,
                        detail,
                        request.commandId(),
                        writeAction);
            }
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    writeAction, result -> result != null && result.executed());
        }

        private static EditorCommandResult applyV52(
                final VerifiedCommandSupport support,
                final VerifiedMemberResolver extended,
                final EditorPasteBlendSettingRequest request) {
            final GeneratedCommandExtendedCallSites ext = support.extendedCallSites(extended);
            final Object manager = ext.extendedPasteBlendV52ManagerInstance().readStatic();
            if (manager == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            final Object data = ext.extendedPasteBlendV52ManagerGetData().invoke(manager);
            final Object state = ext.extendedPasteBlendV52StateField().readStatic();
            if (data == null || state == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            final float prevWeight =
                    (Float) ext.extendedPasteBlendV52DataGetWeight().invoke(data);
            final boolean prevOverwrite =
                    (Boolean) ext.extendedPasteBlendV52DataGetOverwrite().invoke(data);
            final float prevStateWeight =
                    (Float) ext.extendedPasteBlendV52StateGetWeight().invoke(state);
            final boolean prevStateFlag =
                    (Boolean) ext.extendedPasteBlendV52StateGetFlag().invoke(state);
            try {
                ext.extendedPasteBlendV52DataSetWeight().invoke(data, request.blendWeight());
                ext.extendedPasteBlendV52DataSetOverwrite().invoke(data, request.overwriteKeyform());
                ext.extendedPasteBlendV52StateSetWeight().invoke(state, request.blendWeight());
                ext.extendedPasteBlendV52StateSetFlag().invoke(state, request.overwriteKeyform());

                final float actualWeight =
                        (Float) ext.extendedPasteBlendV52DataGetWeight().invoke(data);
                final boolean actualOverwrite =
                        (Boolean) ext.extendedPasteBlendV52DataGetOverwrite().invoke(data);
                final float actualStateWeight =
                        (Float) ext.extendedPasteBlendV52StateGetWeight().invoke(state);
                final boolean actualStateFlag =
                        (Boolean) ext.extendedPasteBlendV52StateGetFlag().invoke(state);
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
                    ext.extendedPasteBlendV52DataSetWeight().invoke(data, prevWeight);
                    ext.extendedPasteBlendV52DataSetOverwrite().invoke(data, prevOverwrite);
                    ext.extendedPasteBlendV52StateSetWeight().invoke(state, prevStateWeight);
                    ext.extendedPasteBlendV52StateSetFlag().invoke(state, prevStateFlag);
                } catch (RuntimeException | Error rollbackFailure) {
                    // @containment-exempt: fatal prioritized before rethrow
                    throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
                }
                throw failure;
            }
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }

        private static EditorCommandResult applyV50(
                final VerifiedCommandSupport support,
                final VerifiedMemberResolver extended,
                final EditorPasteBlendSettingRequest request) {
            final GeneratedCommandExtendedCallSites ext = support.extendedCallSites(extended);
            final Object setting = ext.extendedPasteBlendV50SettingCtor().construct();
            ext.extendedPasteBlendV50SettingLoad().invoke(setting);
            final Object blendSetting =
                    ext.extendedPasteBlendV50GetBlendSetting().invoke(setting);
            if (blendSetting == null) {
                return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, request.commandId());
            }
            final float prevWeight100 =
                    (Float) ext.extendedPasteBlendV50GetWeight100().invoke(blendSetting);
            final float targetWeight100 = request.blendWeight() * 100.0f;
            try {
                ext.extendedPasteBlendV50SetWeight100().invoke(blendSetting, targetWeight100);
                ext.extendedPasteBlendV50SettingSave().invoke(setting);

                final Object readbackSetting =
                        ext.extendedPasteBlendV50SettingCtor().construct();
                ext.extendedPasteBlendV50SettingLoad().invoke(readbackSetting);
                final Object readbackBlend =
                        ext.extendedPasteBlendV50GetBlendSetting().invoke(readbackSetting);
                if (readbackBlend == null) {
                    throw new IllegalStateException("Paste-blend setting readback returned null blendSetting");
                }
                final float actualWeight100 =
                        (Float) ext.extendedPasteBlendV50GetWeight100().invoke(readbackBlend);
                if (Math.abs(actualWeight100 - targetWeight100) > WEIGHT100_EPSILON) {
                    throw new IllegalStateException(
                            "Paste-blend setting readback mismatch: weight100=" + actualWeight100);
                }
            } catch (RuntimeException | Error failure) {
                // @containment-exempt: restore previous paste-blend config on failure
                try {
                    ext.extendedPasteBlendV50SetWeight100().invoke(blendSetting, prevWeight100);
                    ext.extendedPasteBlendV50SettingSave().invoke(setting);
                } catch (RuntimeException | Error rollbackFailure) {
                    // @containment-exempt: fatal prioritized before rethrow
                    throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
                }
                throw failure;
            }
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, request.commandId());
        }
    }
}
