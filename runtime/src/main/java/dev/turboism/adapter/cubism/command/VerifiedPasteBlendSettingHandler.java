package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.command.VerifiedTypedEditorCommandOperations.Aliases;
import dev.turboism.adapter.cubism.shapecopypaste.ShapeCopyPasteLifecycleEvents;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorCommandExtendedVerificationManifest;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorPasteBlendSettingRequest;
import dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Verified handler for {@code OPEN_PASTE_BLEND_SETTING_DIALOG} with
 * {@link ShapeCopyPasteLifecycleEvent.Operation#UPDATE_BLEND_SETTINGS} veto and lifecycle support.
 */
final class VerifiedPasteBlendSettingHandler {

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

    private VerifiedPasteBlendSettingHandler() {}

    static EditorCommandResult execute(
            final VerifiedCommandSupport support,
            final VerifiedMemberResolver extended,
            final EditorPasteBlendSettingRequest request,
            final ShapeCopyPasteLifecycleEvents lifecycleEvents) {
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
        return runWithLifecycle(
                lifecycleEvents,
                detail,
                request.commandId(),
                () -> hasV52 ? applyV52(support, extended, request) : applyV50(support, extended, request));
    }

    private static EditorCommandResult runWithLifecycle(
            final ShapeCopyPasteLifecycleEvents events,
            final Optional<String> detail,
            final String commandId,
            final Supplier<EditorCommandResult> writeAction) {
        final ShapeCopyPasteLifecycleEvent.Operation op = ShapeCopyPasteLifecycleEvent.Operation.UPDATE_BLEND_SETTINGS;
        if (events != null && events.veto(op, detail).isPresent()) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
        }
        return DeferredSemanticLifecycleScope.enterIfPresent(
                () -> {
                    if (events != null) {
                        events.before(op, detail);
                    }
                    boolean succeeded = false;
                    try {
                        final EditorCommandResult result = writeAction.get();
                        succeeded = result != null && result.executed();
                        if (succeeded && events != null) {
                            events.on(op, detail);
                        }
                        return result;
                    } finally {
                        if (events != null) {
                            events.after(op, detail, succeeded);
                        }
                    }
                },
                result -> result != null && result.executed());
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
        final Object blendSetting = ext.extendedPasteBlendV50GetBlendSetting().invoke(setting);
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
                throw new IllegalStateException("Paste-blend setting readback mismatch: weight100=" + actualWeight100);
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
