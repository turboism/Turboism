package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.warp.EditorDeformerEvaluationSupport.DeformerEvaluationMetadata;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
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
        return EditorDeformerEvaluationSupport.withWarpSites(resolver, sites -> {
            final float baseAngle = number(sites.rotationSourceBaseAngle().invoke(source), "Rotation base angle");
            final Object calculated =
                    sites.parameterControllableCalculatedForm().invoke(instance);
            final Object interpolated =
                    sites.parameterControllableInterpolatedForm().invoke(instance);
            if (calculated == null || interpolated == null) {
                throw new UnsupportedOperationException("Calculated or interpolated Rotation form is unavailable");
            }
            final RotationDeformerForm calculatedForm = readForm(sites, calculated);
            final RotationDeformerForm interpolatedForm = readForm(sites, interpolated);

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
        });
    }

    private RotationDeformerForm readForm(final GeneratedEditorWarpCallSites sites, final Object form) {
        return new RotationDeformerForm(
                number(sites.rotationFormAngle().invoke(form), "Rotation angle"),
                number(sites.rotationFormOriginX().invoke(form), "Rotation originX"),
                number(sites.rotationFormOriginY().invoke(form), "Rotation originY"),
                number(sites.rotationFormScale().invoke(form), "Rotation scale"),
                EditorAuthoringCoercions.requireBoolean(
                        sites.rotationFormReflectX().invoke(form),
                        () -> new IllegalStateException("Rotation reflectX is not a boolean")),
                EditorAuthoringCoercions.requireBoolean(
                        sites.rotationFormReflectY().invoke(form),
                        () -> new IllegalStateException("Rotation reflectY is not a boolean")));
    }

    private static float number(final Object raw, final String label) {
        return EditorAuthoringCoercions.requireFiniteFloat(
                raw, () -> new IllegalStateException(label + " is not a finite float"));
    }
}
