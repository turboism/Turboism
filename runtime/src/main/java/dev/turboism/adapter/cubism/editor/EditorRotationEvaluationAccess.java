package dev.turboism.adapter.cubism.editor;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorDefaultKeyformLockReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorObjectReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorRotationAuthoringSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationEvaluationSnapshot;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import javax.swing.SwingUtilities;

/** Reads evaluated Rotation Deformer transforms in calculated and interpolated space. */
final class EditorRotationEvaluationAccess {

    private static final String CALCULATED_FORM = "cubism.editor-model.parameter-controllable.calculated-form";
    private static final String INTERPOLATED_FORM = "cubism.editor-model.parameter-controllable.interpolated-form";
    private static final String CURRENT_KEYFORM = "cubism.editor-model.deformer.current-keyform";
    private static final String DEFAULT_KEYFORM = "cubism.editor-model.parameter-controllable-source.default-key-form";
    private static final String ROTATION_BASE_ANGLE = "cubism.editor-model.rotation-source.base-angle";
    private static final String ROTATION_KEYFORMS = "cubism.editor-model.rotation-source.keyforms";
    private static final String ROTATION_ANGLE = "cubism.editor-model.rotation-form.angle";
    private static final String ROTATION_ORIGIN_X = "cubism.editor-model.rotation-form.origin-x";
    private static final String ROTATION_ORIGIN_Y = "cubism.editor-model.rotation-form.origin-y";
    private static final String ROTATION_SCALE = "cubism.editor-model.rotation-form.scale";
    private static final String ROTATION_REFLECT_X = "cubism.editor-model.rotation-form.reflect-x";
    private static final String ROTATION_REFLECT_Y = "cubism.editor-model.rotation-form.reflect-y";
    private static final String DEFORMER_SOURCE_GUID = "cubism.editor-model.deformer-source.guid";
    private static final String GUID_VALUE = "cubism.editor-model.guid.value";
    private static final String FORM_GUID = "cubism.editor-history.semantic.form.guid";
    private static final String FORM_GUID_VALUE = "cubism.editor-model.form-guid.value";
    private static final String MORPH_TARGET_SET = "cubism.editor-model.parameter-controllable.morph-target-set";
    private static final String MORPH_TARGETS = "cubism.editor-model.morph-target-set.morph-targets";
    private static final String DEFAULT_KEYFORM_LOCKED = "cubism.editor-model.model-source.default-keyform-locked";

    private static final Set<String> READ_ALIASES = Set.of(
            CALCULATED_FORM,
            INTERPOLATED_FORM,
            CURRENT_KEYFORM,
            DEFAULT_KEYFORM,
            ROTATION_BASE_ANGLE,
            ROTATION_KEYFORMS,
            ROTATION_ANGLE,
            ROTATION_ORIGIN_X,
            ROTATION_ORIGIN_Y,
            ROTATION_SCALE,
            ROTATION_REFLECT_X,
            ROTATION_REFLECT_Y);

    private static final Set<String> SOURCE_GUID_ALIASES = Set.of(DEFORMER_SOURCE_GUID, GUID_VALUE);
    private static final Set<String> FORM_GUID_ALIASES = Set.of(FORM_GUID, FORM_GUID_VALUE);
    private static final Set<String> MORPH_ALIASES = Set.of(MORPH_TARGET_SET, MORPH_TARGETS);

    private final VerifiedMemberResolver resolver;

    EditorRotationEvaluationAccess(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    RotationEvaluationSnapshot read(
            final DeformerId id, final Object source, final Object instance, final Object modelSource) {
        if (!SwingUtilities.isEventDispatchThread()) {
            throw new IllegalStateException("Evaluated Rotation reads require the Editor thread");
        }
        requireReadAuthorized();
        final float baseAngle = number(resolver.invoke(ROTATION_BASE_ANGLE, source), "Rotation base angle");
        final Object calculated = resolver.invoke(CALCULATED_FORM, instance);
        final Object interpolated = resolver.invoke(INTERPOLATED_FORM, instance);
        if (calculated == null || interpolated == null) {
            throw new UnsupportedOperationException("Calculated or interpolated Rotation form is unavailable");
        }
        final RotationDeformerForm calculatedForm = readForm(calculated);
        final RotationDeformerForm interpolatedForm = readForm(interpolated);

        final Object currentForm = resolver.invoke(CURRENT_KEYFORM, instance);
        final Object defaultForm = resolver.invoke(DEFAULT_KEYFORM, source);
        final List<?> storedForms = list(resolver.invoke(ROTATION_KEYFORMS, source));
        final boolean currentStored =
                currentForm != null && storedForms.stream().anyMatch(stored -> stored == currentForm);
        final boolean currentIsDefault = currentForm != null && currentForm == defaultForm;
        final Optional<String> currentGuid = currentStored ? readFormGuid(currentForm) : Optional.empty();
        final String sourceGuid = readSourceGuid(source, id);
        final boolean defaultLocked = readDefaultKeyformLocked(modelSource);
        final boolean hasMorphs = readHasMorphTargets(source);

        return new RotationEvaluationSnapshot(
                id,
                sourceGuid,
                baseAngle,
                calculatedForm,
                interpolatedForm,
                currentGuid,
                currentStored,
                currentIsDefault,
                defaultLocked,
                hasMorphs);
    }

    private RotationDeformerForm readForm(final Object form) {
        return new RotationDeformerForm(
                number(resolver.invoke(ROTATION_ANGLE, form), "Rotation angle"),
                number(resolver.invoke(ROTATION_ORIGIN_X, form), "Rotation originX"),
                number(resolver.invoke(ROTATION_ORIGIN_Y, form), "Rotation originY"),
                number(resolver.invoke(ROTATION_SCALE, form), "Rotation scale"),
                flag(resolver.invoke(ROTATION_REFLECT_X, form), "Rotation reflectX"),
                flag(resolver.invoke(ROTATION_REFLECT_Y, form), "Rotation reflectY"));
    }

    private String readSourceGuid(final Object source, final DeformerId fallbackId) {
        if (!resolver.authorizesFeature(
                EditorRotationAuthoringSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-model.objects.read",
                SOURCE_GUID_ALIASES)) {
            return fallbackId.value();
        }
        final Object guid = resolver.invoke(DEFORMER_SOURCE_GUID, source);
        final Object value = guid == null ? null : resolver.invoke(GUID_VALUE, guid);
        return (value instanceof String text && !text.isBlank()) ? text : fallbackId.value();
    }

    private Optional<String> readFormGuid(final Object form) {
        if (!resolver.authorizesFeature(
                EditorRotationAuthoringSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-history.semantic-read",
                FORM_GUID_ALIASES)) {
            return Optional.empty();
        }
        final Object guid = resolver.invoke(FORM_GUID, form);
        final Object value = guid == null ? null : resolver.invoke(FORM_GUID_VALUE, guid);
        return (value instanceof String text && !text.isBlank()) ? Optional.of(text) : Optional.empty();
    }

    private boolean readHasMorphTargets(final Object source) {
        if (!resolver.authorizesFeature(
                EditorRotationAuthoringSelectorContract.ADAPTER_SLICE_ID,
                "cubism.editor-model.morph-target.read",
                MORPH_ALIASES)) {
            return false;
        }
        final Object morphSet = resolver.invoke(MORPH_TARGET_SET, source);
        return morphSet != null
                && !list(resolver.invoke(MORPH_TARGETS, morphSet)).isEmpty();
    }

    private boolean readDefaultKeyformLocked(final Object modelSource) {
        if (!resolver.authorizesFeature(
                EditorDefaultKeyformLockReadSelectorContract.ADAPTER_SLICE_ID,
                EditorDefaultKeyformLockReadSelectorContract.CAPABILITY_ID,
                Set.of(DEFAULT_KEYFORM_LOCKED))) {
            return false;
        }
        return flag(resolver.invoke(DEFAULT_KEYFORM_LOCKED, modelSource), "Default keyform locked flag");
    }

    private void requireReadAuthorized() {
        final boolean admitted = EditorReviewedGeneration.admits(resolver);
        final boolean authorized = resolver.authorizesFeature(
                EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                EditorObjectReadSelectorContract.CAPABILITY_ID,
                READ_ALIASES);
        if (!admitted || !authorized) {
            final List<String> missing = READ_ALIASES.stream()
                    .filter(alias -> !resolver.authorizesFeature(
                            EditorObjectReadSelectorContract.ADAPTER_SLICE_ID,
                            EditorObjectReadSelectorContract.CAPABILITY_ID,
                            Set.of(alias)))
                    .sorted()
                    .toList();
            throw new UnsupportedOperationException("Verified evaluated Rotation reads are unavailable (admitted="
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

    private static float number(final Object raw, final String label) {
        return EditorAuthoringCoercions.requireFiniteFloat(
                raw, () -> new IllegalStateException(label + " is not a finite float"));
    }

    private static boolean flag(final Object raw, final String label) {
        if (raw instanceof Boolean value) {
            return value;
        }
        throw new IllegalStateException(label + " is not a boolean");
    }

    private static List<?> list(final Object raw) {
        if (raw instanceof List<?> items) {
            return List.copyOf(items);
        }
        throw new IllegalStateException("Expected native list");
    }
}
