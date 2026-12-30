package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.host.EditorCallSiteScope;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorDefaultKeyformLockReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;
import javax.swing.SwingUtilities;

/** Shared EDT checks, read authorization diagnostics, and evaluation metadata readers for deformers. */
final class EditorDeformerEvaluationSupport {

    static final EditorCallSiteScope<GeneratedEditorWarpCallSites> WARP_CALL_SITES = new EditorCallSiteScope<>(
            GeneratedEditorWarpCallSites::bind,
            GeneratedEditorWarpCallSites::isClosed,
            GeneratedEditorWarpCallSites::close);

    static <T> T withWarpSites(
            final VerifiedMemberResolver resolver, final Function<GeneratedEditorWarpCallSites, T> action) {
        return WARP_CALL_SITES.withHandles(resolver, action);
    }

    static void runWithWarpSites(
            final VerifiedMemberResolver resolver, final Consumer<GeneratedEditorWarpCallSites> action) {
        WARP_CALL_SITES.withHandles(resolver, sites -> {
            action.accept(sites);
            return null;
        });
    }

    static final String CALCULATED_FORM = "cubism.editor-model.parameter-controllable.calculated-form";
    static final String INTERPOLATED_FORM = "cubism.editor-model.parameter-controllable.interpolated-form";
    static final String CURRENT_KEYFORM = "cubism.editor-model.deformer.current-keyform";
    static final String DEFAULT_KEYFORM = "cubism.editor-model.parameter-controllable-source.default-key-form";
    static final String DEFAULT_KEYFORM_LOCKED = "cubism.editor-model.model-source.default-keyform-locked";

    private static final String DEFORMER_SOURCE_GUID = "cubism.editor-model.deformer-source.guid";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";
    private static final String FORM_GUID = "cubism.editor-history.semantic.form.guid";
    private static final String FORM_GUID_VALUE = "cubism.editor-model.form-guid.value";
    private static final String MORPH_TARGET_SET = "cubism.editor-model.parameter-controllable.morph-target-set";
    private static final String MORPH_TARGETS = "cubism.editor-model.morph-target-set.morph-targets";

    static final Set<String> SOURCE_GUID_ALIASES = Set.of(DEFORMER_SOURCE_GUID, GUID_VALUE);
    static final Set<String> FORM_GUID_ALIASES = Set.of(FORM_GUID, FORM_GUID_VALUE);
    static final Set<String> MORPH_ALIASES = Set.of(MORPH_TARGET_SET, MORPH_TARGETS);

    /** Immutable deformer evaluation metadata computed from native source, instance, and model state. */
    record DeformerEvaluationMetadata(
            String sourceGuid,
            Optional<String> currentKeyformGuid,
            boolean currentKeyformStored,
            boolean currentKeyformIsDefault,
            boolean defaultKeyformLocked,
            boolean hasMorphTargets) {
        DeformerEvaluationMetadata {
            Objects.requireNonNull(sourceGuid, "sourceGuid");
            Objects.requireNonNull(currentKeyformGuid, "currentKeyformGuid");
        }
    }

    private EditorDeformerEvaluationSupport() {}

    static void requireEditorThread(final String deformerLabel) {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Evaluated " + deformerLabel + " reads require the Editor thread");
        }
    }

    static void requireReadAuthorized(
            final VerifiedMemberResolver resolver, final Set<String> readAliases, final String deformerLabel) {
        final boolean admitted = EditorReviewedGeneration.admits(resolver);
        final boolean authorized = resolver.authorizesFeature(
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectReadSelectorContract.CAPABILITY_ID,
                readAliases);
        if (!admitted || !authorized) {
            final List<String> missing = readAliases.stream()
                    .filter(alias -> !resolver.authorizesFeature(
                            EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                            EditorObjectReadSelectorContract.CAPABILITY_ID,
                            Set.of(alias)))
                    .sorted()
                    .toList();
            throw new UnsupportedOperationException("Verified evaluated "
                    + deformerLabel
                    + " reads are unavailable (admitted="
                    + admitted
                    + ", compat="
                    + resolver.isCompatibilityBinding()
                    + ", version="
                    + resolver.cubismVersion()
                    + ", missing="
                    + missing
                    + ")");
        }
    }

    static DeformerEvaluationMetadata readMetadata(
            final VerifiedMemberResolver resolver,
            final String adapterSliceId,
            final String keyformsAlias,
            final DeformerId id,
            final Object source,
            final Object instance,
            final Object modelSource) {
        return withWarpSites(resolver, sites -> {
            final Object currentForm = sites.deformerCurrentKeyform().invoke(instance);
            final Object defaultForm =
                    sites.parameterControllableSourceDefaultKeyForm().invoke(source);
            final Object rawStoredForms =
                    switch (keyformsAlias) {
                        case "cubism.editor-model.warp-source.keyforms" ->
                            sites.warpSourceKeyforms().invoke(source);
                        case "cubism.editor-model.rotation-source.keyforms" ->
                            sites.rotationSourceKeyforms().invoke(source);
                        default -> throw new IllegalArgumentException("Unsupported keyforms alias: " + keyformsAlias);
                    };
            final List<?> storedForms = EditorAuthoringCoercions.copyList(
                    rawStoredForms, () -> new IllegalStateException("Expected native list"));
            final boolean currentStored =
                    currentForm != null && storedForms.stream().anyMatch(stored -> stored == currentForm);
            final boolean currentIsDefault = currentForm != null && currentForm == defaultForm;
            final Optional<String> currentGuid =
                    currentStored ? readFormGuid(resolver, sites, adapterSliceId, currentForm) : Optional.empty();
            final String sourceGuid = readSourceGuid(resolver, sites, adapterSliceId, source, id);
            final boolean defaultLocked = readDefaultKeyformLocked(resolver, sites, modelSource);
            final boolean hasMorphs = readHasMorphTargets(resolver, sites, adapterSliceId, source);
            return new DeformerEvaluationMetadata(
                    sourceGuid, currentGuid, currentStored, currentIsDefault, defaultLocked, hasMorphs);
        });
    }

    /**
     * Fail-closed default keyform lock check for write paths. Returns {@code true} when the lock
     * selector contract is not authorized so writes to the default keyform are blocked.
     */
    static boolean readDefaultKeyformLockedFailClosed(final VerifiedMemberResolver resolver, final Object modelSource) {
        if (!resolver.authorizesFeature(
                EditorDefaultKeyformLockReadSelectorContract.ADAPTER_SLICE_ID,
                EditorDefaultKeyformLockReadSelectorContract.CAPABILITY_ID,
                Set.of(DEFAULT_KEYFORM_LOCKED))) {
            return true;
        }
        return withWarpSites(
                resolver,
                sites -> EditorAuthoringCoercions.requireBoolean(
                        sites.modelSourceDefaultKeyformLocked().invoke(modelSource),
                        () -> new IllegalStateException("Default keyform locked flag is not a boolean")));
    }

    private static String readSourceGuid(
            final VerifiedMemberResolver resolver,
            final GeneratedEditorWarpCallSites sites,
            final String adapterSliceId,
            final Object source,
            final DeformerId fallbackId) {
        if (!resolver.authorizesFeature(adapterSliceId, "cubism.editor-model.objects.read", SOURCE_GUID_ALIASES)) {
            return fallbackId.value();
        }
        final Object guid = sites.deformerSourceGuid().invoke(source);
        final Object value = guid == null ? null : sites.guidValue().invoke(guid);
        return (value instanceof String text && !text.isBlank()) ? text : fallbackId.value();
    }

    private static Optional<String> readFormGuid(
            final VerifiedMemberResolver resolver,
            final GeneratedEditorWarpCallSites sites,
            final String adapterSliceId,
            final Object form) {
        if (!resolver.authorizesFeature(adapterSliceId, "cubism.editor-history.semantic-read", FORM_GUID_ALIASES)) {
            return Optional.empty();
        }
        final Object guid = sites.formGuid().invoke(form);
        final Object value = guid == null ? null : sites.formGuidValue().invoke(guid);
        return (value instanceof String text && !text.isBlank()) ? Optional.of(text) : Optional.empty();
    }

    private static boolean readHasMorphTargets(
            final VerifiedMemberResolver resolver,
            final GeneratedEditorWarpCallSites sites,
            final String adapterSliceId,
            final Object source) {
        if (!resolver.authorizesFeature(adapterSliceId, "cubism.editor-model.morph-target.read", MORPH_ALIASES)) {
            return false;
        }
        final Object morphSet = sites.parameterControllableMorphTargetSet().invoke(source);
        return morphSet != null
                && !EditorAuthoringCoercions.copyList(
                                sites.morphTargetSetMorphTargets().invoke(morphSet),
                                () -> new IllegalStateException("Expected native list"))
                        .isEmpty();
    }

    private static boolean readDefaultKeyformLocked(
            final VerifiedMemberResolver resolver, final GeneratedEditorWarpCallSites sites, final Object modelSource) {
        if (!resolver.authorizesFeature(
                EditorDefaultKeyformLockReadSelectorContract.ADAPTER_SLICE_ID,
                EditorDefaultKeyformLockReadSelectorContract.CAPABILITY_ID,
                Set.of(DEFAULT_KEYFORM_LOCKED))) {
            return false;
        }
        return EditorAuthoringCoercions.requireBoolean(
                sites.modelSourceDefaultKeyformLocked().invoke(modelSource),
                () -> new IllegalStateException("Default keyform locked flag is not a boolean"));
    }

    static Object deformerFormOpacity(final VerifiedMemberResolver resolver, final Object form) {
        return withWarpSites(resolver, sites -> sites.deformerFormOpacity().invoke(form));
    }

    static Object deformerFormMultiplyColor(final VerifiedMemberResolver resolver, final Object form) {
        return withWarpSites(
                resolver, sites -> sites.deformerFormMultiplyColor().invoke(form));
    }

    static Object deformerFormScreenColor(final VerifiedMemberResolver resolver, final Object form) {
        return withWarpSites(resolver, sites -> sites.deformerFormScreenColor().invoke(form));
    }

    static Object rotationSourceBaseAngle(final VerifiedMemberResolver resolver, final Object source) {
        return withWarpSites(resolver, sites -> sites.rotationSourceBaseAngle().invoke(source));
    }

    static void setRotationSourceBaseAngle(
            final VerifiedMemberResolver resolver, final Object source, final float angle) {
        runWithWarpSites(resolver, sites -> sites.rotationSourceSetBaseAngle().invoke(source, Float.valueOf(angle)));
    }
}
