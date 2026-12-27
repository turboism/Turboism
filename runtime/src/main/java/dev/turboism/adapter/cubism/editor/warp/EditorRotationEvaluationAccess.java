package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerEvaluationSupport.DeformerEvaluationMetadata;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorRotationAuthoringSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationEvaluationSnapshot;
import java.util.Objects;
import java.util.Set;

/** Reads evaluated Rotation Deformer transforms in calculated and interpolated space. */
final class EditorRotationEvaluationAccess {

    private static final String DEFORMER_LABEL = "Rotation";

    private static final String ROTATION_BASE_ANGLE = "cubism.editor-model.rotation-source.base-angle";
    private static final String ROTATION_KEYFORMS = "cubism.editor-model.rotation-source.keyforms";
    private static final String ROTATION_ANGLE = "cubism.editor-model.rotation-form.angle";
    private static final String ROTATION_ORIGIN_X = "cubism.editor-model.rotation-form.origin-x";
    private static final String ROTATION_ORIGIN_Y = "cubism.editor-model.rotation-form.origin-y";
    private static final String ROTATION_SCALE = "cubism.editor-model.rotation-form.scale";
    private static final String ROTATION_REFLECT_X = "cubism.editor-model.rotation-form.reflect-x";
    private static final String ROTATION_REFLECT_Y = "cubism.editor-model.rotation-form.reflect-y";

    private static final Set<String> READ_ALIASES = Set.of(
            EditorDeformerEvaluationSupport.CALCULATED_FORM,
            EditorDeformerEvaluationSupport.INTERPOLATED_FORM,
            EditorDeformerEvaluationSupport.CURRENT_KEYFORM,
            EditorDeformerEvaluationSupport.DEFAULT_KEYFORM,
            ROTATION_BASE_ANGLE,
            ROTATION_KEYFORMS,
            ROTATION_ANGLE,
            ROTATION_ORIGIN_X,
            ROTATION_ORIGIN_Y,
            ROTATION_SCALE,
            ROTATION_REFLECT_X,
            ROTATION_REFLECT_Y);

    private final VerifiedMemberResolver resolver;

    EditorRotationEvaluationAccess(final VerifiedMemberResolver resolver) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
    }

    RotationEvaluationSnapshot read(
            final DeformerId id, final Object source, final Object instance, final Object modelSource) {
        EditorDeformerEvaluationSupport.requireEditorThread(DEFORMER_LABEL);
        EditorDeformerEvaluationSupport.requireReadAuthorized(resolver, READ_ALIASES, DEFORMER_LABEL);
        final float baseAngle = number(resolver.invoke(ROTATION_BASE_ANGLE, source), "Rotation base angle");
        final Object calculated = resolver.invoke(EditorDeformerEvaluationSupport.CALCULATED_FORM, instance);
        final Object interpolated = resolver.invoke(EditorDeformerEvaluationSupport.INTERPOLATED_FORM, instance);
        if (calculated == null || interpolated == null) {
            throw new UnsupportedOperationException("Calculated or interpolated Rotation form is unavailable");
        }
        final RotationDeformerForm calculatedForm = readForm(calculated);
        final RotationDeformerForm interpolatedForm = readForm(interpolated);

        final DeformerEvaluationMetadata metadata = EditorDeformerEvaluationSupport.readMetadata(
                resolver,
                EditorRotationAuthoringSelectorContract.ADAPTER_SLICE_ID,
                ROTATION_KEYFORMS,
                id,
                source,
                instance,
                modelSource);

        return new RotationEvaluationSnapshot(
                id,
                metadata.sourceGuid(),
                baseAngle,
                calculatedForm,
                interpolatedForm,
                metadata.currentKeyformGuid(),
                metadata.currentKeyformStored(),
                metadata.currentKeyformIsDefault(),
                metadata.defaultKeyformLocked(),
                metadata.hasMorphTargets());
    }

    private RotationDeformerForm readForm(final Object form) {
        return new RotationDeformerForm(
                number(resolver.invoke(ROTATION_ANGLE, form), "Rotation angle"),
                number(resolver.invoke(ROTATION_ORIGIN_X, form), "Rotation originX"),
                number(resolver.invoke(ROTATION_ORIGIN_Y, form), "Rotation originY"),
                number(resolver.invoke(ROTATION_SCALE, form), "Rotation scale"),
                EditorAuthoringCoercions.requireBoolean(
                        resolver.invoke(ROTATION_REFLECT_X, form),
                        () -> new IllegalStateException("Rotation reflectX is not a boolean")),
                EditorAuthoringCoercions.requireBoolean(
                        resolver.invoke(ROTATION_REFLECT_Y, form),
                        () -> new IllegalStateException("Rotation reflectY is not a boolean")));
    }

    private static float number(final Object raw, final String label) {
        return EditorAuthoringCoercions.requireFiniteFloat(
                raw, () -> new IllegalStateException(label + " is not a finite float"));
    }
}
