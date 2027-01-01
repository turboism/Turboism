package dev.turboism.adapter.cubism.editor.part;

import dev.turboism.adapter.cubism.editor.host.EditorModelGuard;
import dev.turboism.adapter.cubism.editor.object.EditorObjectBindingReadAccess;
import dev.turboism.adapter.cubism.editor.object.EditorObjectHierarchyEditAccess;
import dev.turboism.adapter.cubism.editor.object.EditorObjectReadCore;
import dev.turboism.adapter.cubism.editor.object.EditorReviewedGeneration;
import dev.turboism.adapter.cubism.editor.object.InspectorIdRules;
import dev.turboism.adapter.cubism.editor.object.MorphTargetOwnerLookup;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.model.ModelObjectLifecycleEvents;
import dev.turboism.mapping.callsite.CallSiteScope;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorEditPartObjectSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartBasicSettingsSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartInspectorIdWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartInspectorSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartKeyformSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartNameSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartOpacityReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartOpacitySelectorContract;
import dev.turboism.mapping.verification.selector.EditorPartTreeSelectorContract;
import dev.turboism.sdk.cubism.model.Color;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/** Shared state, call-site routing, and feature authorization context for {@link EditorPartOpacityAccess}. */
final class EditorPartOpacityContext {

    static final CallSiteScope<GeneratedEditorPartCallSites> PART_CALL_SITES = new CallSiteScope<>(
            GeneratedEditorPartCallSites::bind,
            GeneratedEditorPartCallSites::isClosed,
            GeneratedEditorPartCallSites::close);

    static final String BASIC_SETTING_OPERATION_ID = "cubism.part.basic-setting-write";
    static final String INSPECTOR_OPERATION_ID = "cubism.part.inspector-write";
    static final String OPACITY_OPERATION_ID = "cubism.part.set-opacity";

    static final String ACTION_NAME = "Turboism: Set Part Opacity";
    static final String NAME_ACTION_NAME = "Turboism: Set Part Name";
    static final String SHORT_NAME_ACTION_NAME = "Turboism: Set Part Short Name";
    static final String VISIBILITY_ACTION_NAME = "Turboism: Set Part Visibility";
    static final String LOCK_ACTION_NAME = "Turboism: Set Part Lock";
    static final String COLOR_ACTION_NAME = "Turboism: Set Part Edit Color";
    static final String SKETCH_ACTION_NAME = "Turboism: Set Part Sketch";
    static final String ORDER_ACTION_NAME = "Turboism: Set Part Default Order";
    static final String ID_ACTION_NAME = "Turboism: Set Part ID";
    static final String MASK_ACTION_NAME = "Turboism: Set Part Clipping Masks";
    static final String ALPHA_ACTION_NAME = "Turboism: Set Part Alpha Composition";
    static final String COLOR_COMPOSITION_ACTION_NAME = "Turboism: Set Part Color Composition";
    static final String MULTIPLY_COLOR_ACTION_NAME = "Turboism: Set Part Multiply Color";
    static final String SCREEN_COLOR_ACTION_NAME = "Turboism: Set Part Screen Color";
    static final String USE_OFFSCREEN_ACTION_NAME = "Turboism: Set Part Use Offscreen";
    static final String INVERT_CLIPPING_MASK_ACTION_NAME = "Turboism: Set Part Invert Clipping Mask";
    static final String ENABLE_DRAW_ORDER_GROUP_ACTION_NAME = "Turboism: Set Part Enable Draw Order Group";

    private final VerifiedMemberResolver resolver;
    private final EditorModelGuard modelGuard;
    private final EditorPartStructureAccess structureAccess;
    private final MorphTargetOwnerLookup morphTargetAccess;
    private final EditorObjectHierarchyEditAccess hierarchyEditAccess;
    private final EditorAuthoringWriter authoringWriter;
    private final EditorObjectBindingReadAccess bindingReads;
    private volatile ModelObjectLifecycleEvents modelObjectLifecycleEvents;

    EditorPartOpacityContext(
            final VerifiedMemberResolver resolver,
            final EditorModelGuard modelGuard,
            final EditorPartStructureAccess structureAccess,
            final MorphTargetOwnerLookup morphTargetAccess,
            final EditorObjectHierarchyEditAccess hierarchyEditAccess,
            final EditorAuthoringWriter authoringWriter,
            final EditorObjectBindingReadAccess bindingReads) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.modelGuard = Objects.requireNonNull(modelGuard, "modelGuard");
        this.structureAccess = Objects.requireNonNull(structureAccess, "structureAccess");
        this.morphTargetAccess = Objects.requireNonNull(morphTargetAccess, "morphTargetAccess");
        this.hierarchyEditAccess = Objects.requireNonNull(hierarchyEditAccess, "hierarchyEditAccess");
        this.authoringWriter = Objects.requireNonNull(authoringWriter, "authoringWriter");
        this.bindingReads = bindingReads;
    }

    static <T> T withPartCallSites(
            final VerifiedMemberResolver targetResolver, final Function<GeneratedEditorPartCallSites, T> action) {
        return PART_CALL_SITES.withHandles(targetResolver, action);
    }

    <T> T part(final Function<GeneratedEditorPartCallSites, T> action) {
        return PART_CALL_SITES.withHandles(resolver, action);
    }

    VerifiedMemberResolver resolver() {
        return resolver;
    }

    EditorModelGuard modelGuard() {
        return modelGuard;
    }

    EditorPartStructureAccess structureAccess() {
        return structureAccess;
    }

    MorphTargetOwnerLookup morphTargetAccess() {
        return morphTargetAccess;
    }

    EditorObjectHierarchyEditAccess hierarchyEditAccess() {
        return hierarchyEditAccess;
    }

    EditorAuthoringWriter authoringWriter() {
        return authoringWriter;
    }

    EditorObjectBindingReadAccess bindingReads() {
        return bindingReads;
    }

    ModelObjectLifecycleEvents modelObjectLifecycleEvents() {
        return modelObjectLifecycleEvents;
    }

    void bindModelObjectLifecycleEvents(final ModelObjectLifecycleEvents events) {
        this.modelObjectLifecycleEvents = events;
    }

    EditorObjectReadCore.ReadSnapshotState activeReadSnapshot(
            final String identity, final Object source, final Object model) {
        return bindingReads == null ? null : bindingReads.activeReadSnapshot(identity, source, model);
    }

    boolean opacityAuthorized() {
        if (authoringOpacityGeneration()) {
            return opacityWriteAuthorized();
        }
        return resolver.authorizesFeature(
                EditorPartOpacityReadSelectorContract.ADAPTER_SLICE_ID,
                EditorPartOpacityReadSelectorContract.CAPABILITY_ID,
                EditorPartOpacityReadSelectorContract.REQUIRED_ALIASES);
    }

    boolean opacityWriteAuthorized() {
        return resolver.authorizesFeature(
                EditorPartOpacitySelectorContract.ADAPTER_SLICE_ID,
                EditorPartOpacitySelectorContract.CAPABILITY_ID,
                EditorPartOpacitySelectorContract.REQUIRED_ALIASES);
    }

    boolean recordDeclaresCapability(final String adapterSliceId, final String capabilityId) {
        return resolver.authorizesFeature(adapterSliceId, capabilityId, Set.of());
    }

    boolean authoringOpacityGeneration() {
        return recordDeclaresCapability(
                EditorPartOpacitySelectorContract.ADAPTER_SLICE_ID, EditorPartOpacitySelectorContract.CAPABILITY_ID);
    }

    boolean partInspectorCarries(final String alias) {
        return resolver.authorizesFeature(
                EditorPartInspectorSelectorContract.ADAPTER_SLICE_ID,
                EditorPartInspectorSelectorContract.CAPABILITY_ID,
                Set.of(alias));
    }

    boolean partExtendedReadCarries(final String alias) {
        return resolver.authorizesFeature(
                EditorEditPartObjectSelectorContract.ADAPTER_SLICE_ID,
                EditorEditPartObjectSelectorContract.GET_OBJECT_CAPABILITY_ID,
                Set.of(alias));
    }

    boolean partExtendedWriteAuthorized() {
        return resolver.authorizesFeature(
                EditorEditPartObjectSelectorContract.ADAPTER_SLICE_ID,
                EditorEditPartObjectSelectorContract.EDIT_PART_CAPABILITY_ID,
                EditorEditPartObjectSelectorContract.EDIT_PART_EXTENDED_ALIASES);
    }

    boolean partFloatColorReadAuthorized() {
        final Set<String> readAliases = Set.of(
                "cubism.editor-model.float-color.red",
                "cubism.editor-model.float-color.green",
                "cubism.editor-model.float-color.blue",
                "cubism.editor-model.float-color.alpha");
        return resolver.authorizesFeature(
                        EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                        EditorObjectReadSelectorContract.CAPABILITY_ID,
                        readAliases)
                || resolver.authorizesFeature(
                        EditorEditPartObjectSelectorContract.ADAPTER_SLICE_ID,
                        EditorEditPartObjectSelectorContract.EDIT_PART_CAPABILITY_ID,
                        readAliases);
    }

    boolean partFloatColorWriteAuthorized() {
        return resolver.authorizesFeature(
                EditorEditPartObjectSelectorContract.ADAPTER_SLICE_ID,
                EditorEditPartObjectSelectorContract.EDIT_PART_CAPABILITY_ID,
                Set.of(
                        "cubism.editor-model.float-color.red",
                        "cubism.editor-model.float-color.green",
                        "cubism.editor-model.float-color.blue",
                        "cubism.editor-model.float-color.alpha",
                        "cubism.editor-model.float-color.set-red",
                        "cubism.editor-model.float-color.set-green",
                        "cubism.editor-model.float-color.set-blue",
                        "cubism.editor-model.float-color.set-alpha"));
    }

    boolean nameAuthorized() {
        return resolver.authorizesFeature(
                EditorPartNameSelectorContract.ADAPTER_SLICE_ID,
                EditorPartNameSelectorContract.CAPABILITY_ID,
                EditorPartNameSelectorContract.REQUIRED_ALIASES);
    }

    boolean nameWriteAuthorized() {
        return resolver.authorizesFeature(
                EditorPartNameSelectorContract.ADAPTER_SLICE_ID,
                EditorPartNameSelectorContract.WRITE_CAPABILITY_ID,
                EditorPartNameSelectorContract.WRITE_REQUIRED_ALIASES);
    }

    boolean treeAuthorized() {
        return resolver.authorizesFeature(
                EditorPartTreeSelectorContract.ADAPTER_SLICE_ID,
                EditorPartTreeSelectorContract.CAPABILITY_ID,
                EditorPartTreeSelectorContract.REQUIRED_ALIASES);
    }

    boolean basicSettingsReadAuthorized() {
        return resolver.authorizesFeature(
                EditorPartBasicSettingsSelectorContract.ADAPTER_SLICE_ID,
                EditorPartBasicSettingsSelectorContract.READ_CAPABILITY_ID,
                EditorPartBasicSettingsSelectorContract.READ_REQUIRED_ALIASES);
    }

    boolean basicSettingsWriteAuthorized() {
        return resolver.authorizesFeature(
                EditorPartBasicSettingsSelectorContract.ADAPTER_SLICE_ID,
                EditorPartBasicSettingsSelectorContract.WRITE_CAPABILITY_ID,
                EditorPartBasicSettingsSelectorContract.WRITE_REQUIRED_ALIASES);
    }

    boolean partKeyformReadAuthorized() {
        return EditorReviewedGeneration.admits(resolver)
                && resolver.authorizesFeature(
                        EditorPartKeyformSelectorContract.ADAPTER_SLICE_ID,
                        EditorPartKeyformSelectorContract.CAPABILITY_ID,
                        EditorPartKeyformSelectorContract.READ_ALIASES);
    }

    boolean partKeyformWriteAuthorized() {
        return EditorReviewedGeneration.admits(resolver)
                && resolver.authorizesFeature(
                        EditorPartKeyformSelectorContract.ADAPTER_SLICE_ID,
                        EditorPartKeyformSelectorContract.CAPABILITY_ID,
                        EditorPartKeyformSelectorContract.REQUIRED_ALIASES);
    }

    void requireProjectionAuthorization() {
        if (!opacityAuthorized() && !nameAuthorized() && !treeAuthorized() && !basicSettingsReadAuthorized()) {
            throw new UnsupportedOperationException("Part access is unavailable without exact verified host evidence.");
        }
    }

    void requireTreeAuthorization() {
        if (!treeAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part index and tree reading are unavailable without exact verified host evidence.");
        }
    }

    void requireOpacityAuthorization() {
        if (!opacityAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part opacity reading is unavailable without exact verified host evidence.");
        }
    }

    void requireOpacityWriteAuthorization() {
        if (!opacityWriteAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part opacity writing is unavailable on this exact Cubism version.");
        }
    }

    void requireNameWriteAuthorization() {
        if (!nameWriteAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part display-name writing is unavailable without exact verified host evidence.");
        }
    }

    void requireBasicSettingsReadAuthorization() {
        if (!basicSettingsReadAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part basic-setting reading is unavailable without exact verified host evidence.");
        }
    }

    void requireBasicSettingsWriteAuthorization() {
        if (!basicSettingsWriteAuthorized()) {
            throw new UnsupportedOperationException(
                    "Part basic-setting writing is unavailable without exact verified host evidence.");
        }
    }

    void requirePartInspector5302Authorization() {
        if (!resolver.authorizesFeature(
                EditorPartInspectorSelectorContract.ADAPTER_SLICE_ID,
                EditorPartInspectorSelectorContract.CAPABILITY_ID,
                EditorPartInspectorSelectorContract.REQUIRED_ALIASES)) {
            throw new UnsupportedOperationException(
                    "Editor Part Inspector writes require exact verified host evidence.");
        }
    }

    void requirePartInspectorAuthorization() {
        final boolean authorized = recordDeclaresCapability(
                        EditorPartInspectorSelectorContract.ADAPTER_SLICE_ID,
                        EditorPartInspectorSelectorContract.CAPABILITY_ID)
                ? resolver.authorizesFeature(
                        EditorPartInspectorSelectorContract.ADAPTER_SLICE_ID,
                        EditorPartInspectorSelectorContract.CAPABILITY_ID,
                        EditorPartInspectorSelectorContract.REQUIRED_ALIASES)
                : resolver.authorizesFeature(
                        EditorPartInspectorIdWriteSelectorContract.ADAPTER_SLICE_ID,
                        EditorPartInspectorIdWriteSelectorContract.CAPABILITY_ID,
                        EditorPartInspectorIdWriteSelectorContract.REQUIRED_ALIASES);
        if (!authorized) {
            throw new UnsupportedOperationException(
                    "Editor Part Inspector writes require exact verified host evidence.");
        }
    }

    void verifyModel(final Object modelSource) {
        part(sites ->
                sites.modelSourceVerify().invokeStatic(modelSource, Boolean.TRUE, null, Integer.valueOf(2), null));
    }

    void refresh(final Object app) {
        final Object completePack =
                part(sites -> sites.appControllerCompletePack().invoke(app));
        part(sites -> sites.completePackUpdatePartPalette().invoke(completePack, Boolean.TRUE));
        part(sites -> sites.completePackRepaintCanvas().invoke(completePack, Boolean.TRUE));
    }

    void refreshBoth(final Object app) {
        final Object completePack =
                part(sites -> sites.appControllerCompletePack().invoke(app));
        part(sites -> sites.completePackUpdatePartPalette().invoke(completePack, Boolean.TRUE));
        part(sites -> sites.completePackUpdateDeformerPalette().invoke(completePack, Boolean.TRUE));
        part(sites -> sites.completePackRepaintCanvas().invoke(completePack, Boolean.TRUE));
    }

    static boolean isValidCubismId(final String id) {
        return InspectorIdRules.isValidCubismId(id);
    }

    static List<?> list(final Object value, final String label) {
        if (!(value instanceof List<?> values)) {
            throw new IllegalStateException(label + " is unavailable.");
        }
        return List.copyOf(values);
    }

    static String text(final Object value, final String label) {
        if (!(value instanceof String text)) {
            throw new IllegalStateException(label + " is invalid.");
        }
        return text;
    }

    static IllegalStateException unavailable(final String message) {
        return new IllegalStateException(message);
    }

    static void requireColorChannels(final Color color) {
        if (!Float.isFinite(color.red())
                || !Float.isFinite(color.green())
                || !Float.isFinite(color.blue())
                || !Float.isFinite(color.alpha())) {
            throw new IllegalArgumentException("color channels must be finite");
        }
    }
}
