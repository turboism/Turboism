package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorDefaultKeyformLockReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import javax.swing.SwingUtilities;

/** Shared EDT checks, read authorization diagnostics, and evaluation metadata readers for deformers. */
final class EditorDeformerEvaluationSupport {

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
        final Object currentForm = resolver.invoke(CURRENT_KEYFORM, instance);
        final Object defaultForm = resolver.invoke(DEFAULT_KEYFORM, source);
        final List<?> storedForms = EditorAuthoringCoercions.copyList(
                resolver.invoke(keyformsAlias, source), () -> new IllegalStateException("Expected native list"));
        final boolean currentStored =
                currentForm != null && storedForms.stream().anyMatch(stored -> stored == currentForm);
        final boolean currentIsDefault = currentForm != null && currentForm == defaultForm;
        final Optional<String> currentGuid =
                currentStored ? readFormGuid(resolver, adapterSliceId, currentForm) : Optional.empty();
        final String sourceGuid = readSourceGuid(resolver, adapterSliceId, source, id);
        final boolean defaultLocked = readDefaultKeyformLocked(resolver, modelSource);
        final boolean hasMorphs = readHasMorphTargets(resolver, adapterSliceId, source);
        return new DeformerEvaluationMetadata(
                sourceGuid, currentGuid, currentStored, currentIsDefault, defaultLocked, hasMorphs);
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
        return EditorAuthoringCoercions.requireBoolean(
                resolver.invoke(DEFAULT_KEYFORM_LOCKED, modelSource),
                () -> new IllegalStateException("Default keyform locked flag is not a boolean"));
    }

    private static String readSourceGuid(
            final VerifiedMemberResolver resolver,
            final String adapterSliceId,
            final Object source,
            final DeformerId fallbackId) {
        if (!resolver.authorizesFeature(adapterSliceId, "cubism.editor-model.objects.read", SOURCE_GUID_ALIASES)) {
            return fallbackId.value();
        }
        final Object guid = resolver.invoke(DEFORMER_SOURCE_GUID, source);
        final Object value = guid == null ? null : resolver.invoke(GUID_VALUE, guid);
        return (value instanceof String text && !text.isBlank()) ? text : fallbackId.value();
    }

    private static Optional<String> readFormGuid(
            final VerifiedMemberResolver resolver, final String adapterSliceId, final Object form) {
        if (!resolver.authorizesFeature(adapterSliceId, "cubism.editor-history.semantic-read", FORM_GUID_ALIASES)) {
            return Optional.empty();
        }
        final Object guid = resolver.invoke(FORM_GUID, form);
        final Object value = guid == null ? null : resolver.invoke(FORM_GUID_VALUE, guid);
        return (value instanceof String text && !text.isBlank()) ? Optional.of(text) : Optional.empty();
    }

    private static boolean readHasMorphTargets(
            final VerifiedMemberResolver resolver, final String adapterSliceId, final Object source) {
        if (!resolver.authorizesFeature(adapterSliceId, "cubism.editor-model.morph-target.read", MORPH_ALIASES)) {
            return false;
        }
        final Object morphSet = resolver.invoke(MORPH_TARGET_SET, source);
        return morphSet != null
                && !EditorAuthoringCoercions.copyList(
                                resolver.invoke(MORPH_TARGETS, morphSet),
                                () -> new IllegalStateException("Expected native list"))
                        .isEmpty();
    }

    private static boolean readDefaultKeyformLocked(final VerifiedMemberResolver resolver, final Object modelSource) {
        if (!resolver.authorizesFeature(
                EditorDefaultKeyformLockReadSelectorContract.ADAPTER_SLICE_ID,
                EditorDefaultKeyformLockReadSelectorContract.CAPABILITY_ID,
                Set.of(DEFAULT_KEYFORM_LOCKED))) {
            return false;
        }
        return EditorAuthoringCoercions.requireBoolean(
                resolver.invoke(DEFAULT_KEYFORM_LOCKED, modelSource),
                () -> new IllegalStateException("Default keyform locked flag is not a boolean"));
    }
}
