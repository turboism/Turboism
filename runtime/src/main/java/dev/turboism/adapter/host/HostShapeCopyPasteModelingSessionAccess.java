package dev.turboism.adapter.host;

import dev.turboism.adapter.cubism.editor.host.EditorSharedModelCallSites;
import dev.turboism.adapter.cubism.shapecopypaste.VerifiedShapeCopyPasteHostBridge;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.EditorCommandExtendedVerificationManifest;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.PasteBlendSettingsSnapshot;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Production {@link VerifiedShapeCopyPasteHostBridge.ModelingSessionAccess} backed exclusively by
 * verified {@link VerifiedMemberResolver} instances for the active Cubism Editor host.
 *
 * <p>Contains zero hardcoded obfuscated host names, zero bare version literals, and zero polling
 * loops.</p>
 */
final class HostShapeCopyPasteModelingSessionAccess implements VerifiedShapeCopyPasteHostBridge.ModelingSessionAccess {

    private static final String APP_INSTANCE = "cubism.ui-top-menu.app-controller.instance";
    private static final String CANVAS_CURRENT_VIEW_CONTEXT = "cubism.editor-command.canvas.current-view-context";
    private static final String CANVAS_MODELING_VIEW = "cubism.editor-command.canvas.modeling-view";
    private static final String CANVAS_FORM_ANIMATION_VIEW = "cubism.editor-command.canvas.form-animation-view";
    private static final String CANVAS_MODELING_DOC = "cubism.editor-command.canvas.modeling-doc";
    private static final String CANVAS_EDIT_MODE = "cubism.editor-command.canvas.edit-mode";
    private static final String CANVAS_EDIT_MODE_MAIN = "cubism.editor-command.canvas.edit-mode-main";
    private static final String CANVAS_MODEL_SOURCE = "cubism.editor-command.canvas.model-source";
    private static final String CANVAS_CANVAS = "cubism.editor-command.canvas.canvas";
    private static final String CANVAS_MODEL = "cubism.editor-command.canvas.model";
    private static final String CANVAS_IS_EDITING = "cubism.editor-command.canvas.is-editing";
    private static final String CANVAS_BEGIN_EDIT = "cubism.editor-command.canvas.begin-edit";
    private static final String CANVAS_END_EDIT_DEFAULT = "cubism.editor-command.canvas.end-edit-default";
    private static final String CANVAS_GROUP_ADD = "cubism.editor-command.canvas.group-add";
    private static final String CANVAS_UNDO_MANAGER = "cubism.editor-command.canvas.undo-manager";
    private static final String CANVAS_UNDO_POS = "cubism.editor-command.canvas.undo-pos";
    private static final String CANVAS_UNDO = "cubism.editor-command.canvas.undo";
    private static final String CANVAS_MARK_DIRTY = "cubism.editor-command.canvas.mark-dirty";

    private static final String MODEL_SOURCE_GET_OBJECT = "cubism.editor-model.model-source.get-object";
    private static final String CONTROLLABLE_SOURCE_ID = "cubism.editor-model.parameter-controllable-source.id";
    private static final String MODEL_GET_OBJECT = "cubism.editor-model.model.get-object";
    private static final String CONTROLLABLE_SOURCE = "cubism.editor-model.parameter-controllable.source";
    private static final String CONTROLLABLE_MORPH_TARGET_SET =
            "cubism.editor-model.parameter-controllable.morph-target-set";
    private static final String MORPH_TARGET_SET_CONSTRAINTS = "cubism.editor-model.morph-target-set.constraints";
    private static final String UNDO_LISTENER_CLASS = "cubism.editor-model.undo-listener.class";
    private static final int IMMEDIATE_INSPECTOR_REFRESH_DELAY_MS = 0;

    private static final String PASTE_BLEND_V50_SETTING_CLASS =
            "cubism.editor-command.extended.paste-blend.v50.setting-class";
    private static final String PASTE_BLEND_V50_SETTING_CTOR =
            "cubism.editor-command.extended.paste-blend.v50.setting-ctor";
    private static final String PASTE_BLEND_V50_SETTING_LOAD =
            "cubism.editor-command.extended.paste-blend.v50.setting-load";
    private static final String PASTE_BLEND_V50_SETTING_SAVE =
            "cubism.editor-command.extended.paste-blend.v50.setting-save";
    private static final String PASTE_BLEND_V50_GET_BLEND_SETTING =
            "cubism.editor-command.extended.paste-blend.v50.get-blend-setting";
    private static final String PASTE_BLEND_V50_GET_WEIGHT100 =
            "cubism.editor-command.extended.paste-blend.v50.get-weight100";
    private static final String PASTE_BLEND_V50_SET_WEIGHT100 =
            "cubism.editor-command.extended.paste-blend.v50.set-weight100";

    private static final String PASTE_BLEND_V52_MANAGER_INSTANCE =
            "cubism.editor-command.extended.paste-blend.v52.manager-instance";
    private static final String PASTE_BLEND_V52_MANAGER_GET_DATA =
            "cubism.editor-command.extended.paste-blend.v52.manager-get-data";
    private static final String PASTE_BLEND_V52_DATA_GET_WEIGHT =
            "cubism.editor-command.extended.paste-blend.v52.data-get-weight";
    private static final String PASTE_BLEND_V52_DATA_SET_WEIGHT =
            "cubism.editor-command.extended.paste-blend.v52.data-set-weight";
    private static final String PASTE_BLEND_V52_DATA_GET_OVERWRITE =
            "cubism.editor-command.extended.paste-blend.v52.data-get-overwrite";
    private static final String PASTE_BLEND_V52_DATA_SET_OVERWRITE =
            "cubism.editor-command.extended.paste-blend.v52.data-set-overwrite";
    private static final String PASTE_BLEND_V52_STATE_FIELD =
            "cubism.editor-command.extended.paste-blend.v52.state-field";
    private static final String PASTE_BLEND_V52_STATE_GET_WEIGHT =
            "cubism.editor-command.extended.paste-blend.v52.state-get-weight";
    private static final String PASTE_BLEND_V52_STATE_SET_WEIGHT =
            "cubism.editor-command.extended.paste-blend.v52.state-set-weight";
    private static final String PASTE_BLEND_V52_STATE_GET_FLAG =
            "cubism.editor-command.extended.paste-blend.v52.state-get-flag";
    private static final String PASTE_BLEND_V52_STATE_SET_FLAG =
            "cubism.editor-command.extended.paste-blend.v52.state-set-flag";

    private static final Set<String> PASTE_BLEND_V50_ALIASES = Set.of(
            PASTE_BLEND_V50_SETTING_CLASS,
            PASTE_BLEND_V50_SETTING_CTOR,
            PASTE_BLEND_V50_SETTING_LOAD,
            PASTE_BLEND_V50_SETTING_SAVE,
            PASTE_BLEND_V50_GET_BLEND_SETTING,
            PASTE_BLEND_V50_GET_WEIGHT100,
            PASTE_BLEND_V50_SET_WEIGHT100);

    private static final Set<String> PASTE_BLEND_V52_ALIASES = Set.of(
            PASTE_BLEND_V52_MANAGER_INSTANCE,
            PASTE_BLEND_V52_MANAGER_GET_DATA,
            PASTE_BLEND_V52_DATA_GET_WEIGHT,
            PASTE_BLEND_V52_DATA_SET_WEIGHT,
            PASTE_BLEND_V52_DATA_GET_OVERWRITE,
            PASTE_BLEND_V52_DATA_SET_OVERWRITE,
            PASTE_BLEND_V52_STATE_FIELD,
            PASTE_BLEND_V52_STATE_GET_WEIGHT,
            PASTE_BLEND_V52_STATE_SET_WEIGHT,
            PASTE_BLEND_V52_STATE_GET_FLAG,
            PASTE_BLEND_V52_STATE_SET_FLAG);

    private static final float WEIGHT_EPSILON = 1e-4f;
    private static final float WEIGHT100_EPSILON = 0.01f;

    private final VerifiedMemberResolver editorModelResolver;
    private final EditorSharedModelCallSites editorSharedModelCallSites;
    private final VerifiedMemberResolver topMenuResolver;
    private final VerifiedMemberResolver extendedCommandResolver;
    private final String cubismVersion;
    private volatile VerifiedClassCheck formAnimationViewClass;

    HostShapeCopyPasteModelingSessionAccess(
            final VerifiedMemberResolver editorModelResolver,
            final VerifiedMemberResolver topMenuResolver,
            final VerifiedMemberResolver extendedCommandResolver,
            final String cubismVersion) {
        this.editorModelResolver = Objects.requireNonNull(editorModelResolver, "editorModelResolver");
        this.editorSharedModelCallSites = EditorSharedModelCallSites.open(
                this.editorModelResolver, HostShapeCopyPasteModelingSessionAccess.class.getName());
        this.topMenuResolver = topMenuResolver;
        this.extendedCommandResolver = extendedCommandResolver;
        this.cubismVersion = Objects.requireNonNull(cubismVersion, "cubismVersion");
    }

    @Override
    public boolean isCanvasEditing() {
        final ModelingContext ctx = openModelingContext();
        return Boolean.TRUE.equals(topMenuResolver.invoke(CANVAS_IS_EDITING, ctx.editMode()));
    }

    @Override
    public Optional<Object> findHostObject(final String objectId) {
        Objects.requireNonNull(objectId, "objectId");
        final ModelingContext ctx = openModelingContext();
        final Object source = editorModelResolver.invoke(MODEL_SOURCE_GET_OBJECT, ctx.modelSource(), objectId);
        if (source == null) {
            return Optional.empty();
        }
        final Object idObject = editorModelResolver.invoke(CONTROLLABLE_SOURCE_ID, source);
        if (idObject == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(editorModelResolver.invoke(MODEL_GET_OBJECT, ctx.model(), idObject));
    }

    @Override
    public Optional<Object> constraintSetOf(final Object hostObject) {
        Objects.requireNonNull(hostObject, "hostObject");
        final Object source = editorModelResolver.invoke(CONTROLLABLE_SOURCE, hostObject);
        if (source == null) {
            return Optional.empty();
        }
        final Object morphTargetSet = editorModelResolver.invoke(CONTROLLABLE_MORPH_TARGET_SET, source);
        if (morphTargetSet == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(editorModelResolver.invoke(MORPH_TARGET_SET_CONSTRAINTS, morphTargetSet));
    }

    @Override
    public void runInUndoGroup(final String undoLabel, final VerifiedShapeCopyPasteHostBridge.UndoGroupAction body) {
        Objects.requireNonNull(undoLabel, "undoLabel");
        Objects.requireNonNull(body, "body");
        final ModelingContext ctx = openModelingContext();
        final Object undoManager = topMenuResolver.invoke(CANVAS_UNDO_MANAGER, ctx.editMode());
        final int undoPosBefore = (Integer) topMenuResolver.invoke(CANVAS_UNDO_POS, undoManager);
        final Object groupUndo = topMenuResolver.invoke(CANVAS_BEGIN_EDIT, ctx.editMode(), undoLabel);
        final int[] registeredUndoables = {0};
        try {
            if (groupUndo == null) {
                throw new IllegalStateException("Active GroupUndo is required for " + undoLabel);
            }
            registerUndoRefreshListener(groupUndo, ctx.modelSource(), undoLabel);
            final VerifiedShapeCopyPasteHostBridge.UndoRegistrar registrar = undoable -> {
                if (undoable == null) {
                    throw new IllegalStateException("Undoable must not be null for " + undoLabel);
                }
                topMenuResolver.invoke(CANVAS_GROUP_ADD, groupUndo, undoable);
                registeredUndoables[0]++;
            };
            body.execute(registrar);
            if (registeredUndoables[0] <= 0) {
                throw new IllegalStateException(
                        "Undo transaction '" + undoLabel + "' must register at least one ACUndoable before commit");
            }
            topMenuResolver.invokeStatic(CANVAS_END_EDIT_DEFAULT, ctx.editMode(), false, null, 1, null);
            topMenuResolver.invoke(CANVAS_MARK_DIRTY, ctx.document());
            refreshHostState(ctx.modelSource());
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: roll back partial host edit before rethrowing with fatal prioritized
            try {
                rollbackEdit(ctx.editMode(), undoPosBefore);
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
    }

    private void registerUndoRefreshListener(
            final Object groupUndo, final Object modelSource, final String undoLabel) {
        final Object listener = editorModelResolver.createFunctionalProxy(UNDO_LISTENER_CLASS, ignored -> {
            refreshHostState(modelSource);
            return null;
        });
        final Object accepted = editorSharedModelCallSites.undoAddListener().invoke(groupUndo, listener);
        if (!Boolean.TRUE.equals(accepted)) {
            throw new IllegalStateException(
                    "Host rejected Undo/Redo refresh listener registration for '" + undoLabel + "'");
        }
    }

    private void refreshHostState(final Object modelSource) {
        editorSharedModelCallSites.modelSourceUpdateInstances().invoke(modelSource);
        final Object app = editorSharedModelCallSites.appControllerInstance().invokeStatic();
        if (app != null) {
            final Object completePack =
                    editorSharedModelCallSites.appControllerCompletePack().invoke(app);
            if (completePack != null) {
                editorSharedModelCallSites
                        .completePackUpdateInspector()
                        .invoke(completePack, Integer.valueOf(IMMEDIATE_INSPECTOR_REFRESH_DELAY_MS));
            }
        }
    }

    @Override
    public PasteBlendSettingsSnapshot readPasteBlendSettings() {
        final VerifiedMemberResolver extended = requireExtendedResolver();
        if (hasV52PasteBlend(extended)) {
            final Object manager = extended.readStaticField(PASTE_BLEND_V52_MANAGER_INSTANCE);
            if (manager == null) {
                throw new IllegalStateException("Paste-blend settings manager is unavailable");
            }
            final Object data = extended.invoke(PASTE_BLEND_V52_MANAGER_GET_DATA, manager);
            if (data == null) {
                throw new IllegalStateException("Paste-blend settings data is unavailable");
            }
            final float weight = (Float) extended.invoke(PASTE_BLEND_V52_DATA_GET_WEIGHT, data);
            final boolean overwrite = (Boolean) extended.invoke(PASTE_BLEND_V52_DATA_GET_OVERWRITE, data);
            return new PasteBlendSettingsSnapshot(overwrite, weight, true, cubismVersion);
        }
        if (hasV50PasteBlend(extended)) {
            final Object setting = extended.construct(PASTE_BLEND_V50_SETTING_CTOR);
            extended.invoke(PASTE_BLEND_V50_SETTING_LOAD, setting);
            final Object blendSetting = extended.invoke(PASTE_BLEND_V50_GET_BLEND_SETTING, setting);
            if (blendSetting == null) {
                throw new IllegalStateException("Paste-blend settings object is unavailable");
            }
            final float weight100 = (Float) extended.invoke(PASTE_BLEND_V50_GET_WEIGHT100, blendSetting);
            return new PasteBlendSettingsSnapshot(false, clampWeight(weight100 / 100.0f), true, cubismVersion);
        }
        throw new IllegalStateException("Verified paste-blend settings selectors are unavailable");
    }

    @Override
    public PasteBlendSettingsSnapshot writePasteBlendSettings(final boolean overwriteKeyform, final float blendWeight) {
        final VerifiedMemberResolver extended = requireExtendedResolver();
        if (hasV52PasteBlend(extended)) {
            return writePasteBlendV52(extended, overwriteKeyform, blendWeight);
        }
        if (hasV50PasteBlend(extended)) {
            return writePasteBlendV50(extended, overwriteKeyform, blendWeight);
        }
        throw new IllegalStateException("Verified paste-blend settings selectors are unavailable");
    }

    private PasteBlendSettingsSnapshot writePasteBlendV52(
            final VerifiedMemberResolver extended, final boolean overwriteKeyform, final float blendWeight) {
        final Object manager = extended.readStaticField(PASTE_BLEND_V52_MANAGER_INSTANCE);
        if (manager == null) {
            throw new IllegalStateException("Paste-blend settings manager is unavailable");
        }
        final Object data = extended.invoke(PASTE_BLEND_V52_MANAGER_GET_DATA, manager);
        final Object state = extended.readStaticField(PASTE_BLEND_V52_STATE_FIELD);
        if (data == null || state == null) {
            throw new IllegalStateException("Paste-blend settings state is unavailable");
        }
        final float prevWeight = (Float) extended.invoke(PASTE_BLEND_V52_DATA_GET_WEIGHT, data);
        final boolean prevOverwrite = (Boolean) extended.invoke(PASTE_BLEND_V52_DATA_GET_OVERWRITE, data);
        final float prevStateWeight = (Float) extended.invoke(PASTE_BLEND_V52_STATE_GET_WEIGHT, state);
        final boolean prevStateFlag = (Boolean) extended.invoke(PASTE_BLEND_V52_STATE_GET_FLAG, state);
        try {
            extended.invoke(PASTE_BLEND_V52_DATA_SET_WEIGHT, data, blendWeight);
            extended.invoke(PASTE_BLEND_V52_DATA_SET_OVERWRITE, data, overwriteKeyform);
            extended.invoke(PASTE_BLEND_V52_STATE_SET_WEIGHT, state, blendWeight);
            extended.invoke(PASTE_BLEND_V52_STATE_SET_FLAG, state, overwriteKeyform);

            final float actualWeight = (Float) extended.invoke(PASTE_BLEND_V52_DATA_GET_WEIGHT, data);
            final boolean actualOverwrite = (Boolean) extended.invoke(PASTE_BLEND_V52_DATA_GET_OVERWRITE, data);
            final float actualStateWeight = (Float) extended.invoke(PASTE_BLEND_V52_STATE_GET_WEIGHT, state);
            final boolean actualStateFlag = (Boolean) extended.invoke(PASTE_BLEND_V52_STATE_GET_FLAG, state);
            if (Math.abs(actualWeight - blendWeight) > WEIGHT_EPSILON
                    || actualOverwrite != overwriteKeyform
                    || Math.abs(actualStateWeight - blendWeight) > WEIGHT_EPSILON
                    || actualStateFlag != overwriteKeyform) {
                throw new IllegalStateException("Paste-blend setting readback mismatch: weight=" + actualWeight
                        + ", overwrite=" + actualOverwrite);
            }
            return new PasteBlendSettingsSnapshot(actualOverwrite, actualWeight, true, cubismVersion);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: restore previous paste-blend state on failure
            try {
                extended.invoke(PASTE_BLEND_V52_DATA_SET_WEIGHT, data, prevWeight);
                extended.invoke(PASTE_BLEND_V52_DATA_SET_OVERWRITE, data, prevOverwrite);
                extended.invoke(PASTE_BLEND_V52_STATE_SET_WEIGHT, state, prevStateWeight);
                extended.invoke(PASTE_BLEND_V52_STATE_SET_FLAG, state, prevStateFlag);
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
    }

    private PasteBlendSettingsSnapshot writePasteBlendV50(
            final VerifiedMemberResolver extended, final boolean overwriteKeyform, final float blendWeight) {
        if (overwriteKeyform) {
            throw new UnsupportedOperationException(
                    "overwriteKeyform paste-blend setting is not supported on this Cubism Editor version");
        }
        final Object setting = extended.construct(PASTE_BLEND_V50_SETTING_CTOR);
        extended.invoke(PASTE_BLEND_V50_SETTING_LOAD, setting);
        final Object blendSetting = extended.invoke(PASTE_BLEND_V50_GET_BLEND_SETTING, setting);
        if (blendSetting == null) {
            throw new IllegalStateException("Paste-blend settings object is unavailable");
        }
        final float prevWeight100 = (Float) extended.invoke(PASTE_BLEND_V50_GET_WEIGHT100, blendSetting);
        final float targetWeight100 = blendWeight * 100.0f;
        try {
            extended.invoke(PASTE_BLEND_V50_SET_WEIGHT100, blendSetting, targetWeight100);
            extended.invoke(PASTE_BLEND_V50_SETTING_SAVE, setting);

            final Object readbackSetting = extended.construct(PASTE_BLEND_V50_SETTING_CTOR);
            extended.invoke(PASTE_BLEND_V50_SETTING_LOAD, readbackSetting);
            final Object readbackBlend = extended.invoke(PASTE_BLEND_V50_GET_BLEND_SETTING, readbackSetting);
            if (readbackBlend == null) {
                throw new IllegalStateException("Paste-blend setting readback returned null blendSetting");
            }
            final float actualWeight100 = (Float) extended.invoke(PASTE_BLEND_V50_GET_WEIGHT100, readbackBlend);
            if (Math.abs(actualWeight100 - targetWeight100) > WEIGHT100_EPSILON) {
                throw new IllegalStateException("Paste-blend setting readback mismatch: weight100=" + actualWeight100);
            }
            return new PasteBlendSettingsSnapshot(false, clampWeight(actualWeight100 / 100.0f), true, cubismVersion);
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: restore previous paste-blend config on failure
            try {
                extended.invoke(PASTE_BLEND_V50_SET_WEIGHT100, blendSetting, prevWeight100);
                extended.invoke(PASTE_BLEND_V50_SETTING_SAVE, setting);
            } catch (RuntimeException | Error rollbackFailure) {
                // @containment-exempt: fatal prioritized before rethrow
                throw FatalErrors.propagate(FatalErrors.mergeForCleanup(rollbackFailure, failure));
            }
            throw failure;
        }
    }

    private VerifiedMemberResolver requireExtendedResolver() {
        if (extendedCommandResolver == null) {
            throw new IllegalStateException("Verified extended command resolver is unavailable");
        }
        return extendedCommandResolver;
    }

    private static boolean hasV52PasteBlend(final VerifiedMemberResolver extended) {
        return extended.authorizesFeature(
                EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                PASTE_BLEND_V52_ALIASES);
    }

    private static boolean hasV50PasteBlend(final VerifiedMemberResolver extended) {
        return extended.authorizesFeature(
                EditorCommandExtendedVerificationManifest.ADAPTER_SLICE_ID,
                EditorCommandExtendedVerificationManifest.CAPABILITY_ID,
                PASTE_BLEND_V50_ALIASES);
    }

    private static float clampWeight(final float weight) {
        if (weight < 0.0f) {
            return 0.0f;
        }
        if (weight > 1.0f) {
            return 1.0f;
        }
        return weight;
    }

    private ModelingContext openModelingContext() {
        if (topMenuResolver == null) {
            throw new IllegalStateException("Verified top-menu resolver is unavailable for modeling context");
        }
        final Object app = topMenuResolver.invokeStatic(APP_INSTANCE);
        if (app == null) {
            throw new IllegalStateException("Cubism application controller is unavailable");
        }
        final Object viewContext = topMenuResolver.invoke(CANVAS_CURRENT_VIEW_CONTEXT, app);
        if (viewContext == null || !topMenuResolver.isInstance(CANVAS_MODELING_VIEW, viewContext)) {
            throw new IllegalStateException("No active modeling view context is open");
        }
        if (formAnimationViewClass().isInstance(viewContext)) {
            throw new IllegalStateException("Modeling session access is unavailable in Form Animation view");
        }
        final Object document = topMenuResolver.invoke(CANVAS_MODELING_DOC, viewContext);
        final Object editMode = topMenuResolver.invoke(CANVAS_EDIT_MODE, viewContext);
        if (document == null || editMode == null || !topMenuResolver.isInstance(CANVAS_EDIT_MODE_MAIN, editMode)) {
            throw new IllegalStateException("Active modeling document or edit mode is unavailable");
        }
        final Object modelSource = topMenuResolver.invoke(CANVAS_MODEL_SOURCE, document);
        final Object canvas = topMenuResolver.invoke(CANVAS_CANVAS, viewContext);
        final Object model = canvas == null ? null : topMenuResolver.invoke(CANVAS_MODEL, canvas);
        if (modelSource == null || model == null) {
            throw new IllegalStateException("Active model or model source is unavailable");
        }
        return new ModelingContext(document, editMode, modelSource, model);
    }

    private VerifiedClassCheck formAnimationViewClass() {
        VerifiedClassCheck check = formAnimationViewClass;
        if (check == null) {
            check = topMenuResolver.bindClass(CANVAS_FORM_ANIMATION_VIEW);
            formAnimationViewClass = check;
        }
        return check;
    }

    private void rollbackEdit(final Object editMode, final int undoPosBefore) {
        RuntimeException firstFailure = null;
        try {
            topMenuResolver.invokeStatic(CANVAS_END_EDIT_DEFAULT, editMode, false, null, 1, null);
        } catch (RuntimeException endFailure) {
            firstFailure = endFailure;
        }
        try {
            final Object undoManager = topMenuResolver.invoke(CANVAS_UNDO_MANAGER, editMode);
            final int posAfter = (Integer) topMenuResolver.invoke(CANVAS_UNDO_POS, undoManager);
            if (posAfter > undoPosBefore) {
                topMenuResolver.invoke(CANVAS_UNDO, undoManager);
            }
        } catch (RuntimeException undoFailure) {
            if (firstFailure == null) {
                firstFailure = undoFailure;
            } else {
                firstFailure.addSuppressed(undoFailure);
            }
        }
        if (firstFailure != null) {
            throw firstFailure;
        }
    }

    private record ModelingContext(Object document, Object editMode, Object modelSource, Object model) {}
}
