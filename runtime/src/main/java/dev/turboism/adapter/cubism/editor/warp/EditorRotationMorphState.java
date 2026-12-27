package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorObjectWriteSelectorContract;
import dev.turboism.mapping.verification.selector.EditorRotationAuthoringSelectorContract;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationMorphSnapshot;

/** Hierarchy-aware Rotation Deformer morph domain mirroring {@link EditorWarpMorphState}. */
final class EditorRotationMorphState
        extends EditorDeformerMorphState<RotationMorphSnapshot.Form, RotationDeformerForm> {
    private static final Contract CONTRACT = new Contract(
            "Rotation morph requires EDT",
            EditorRotationAuthoringSelectorContract.ADAPTER_SLICE_ID,
            EditorRotationAuthoringSelectorContract.WRITE_CAPABILITY_ID,
            EditorObjectWriteSelectorContract.ROTATION_REQUIRED_ALIASES,
            EditorRotationAuthoringSelectorContract.CAPABILITY_IDS,
            EditorRotationAuthoringSelectorContract.READ_ALIASES,
            "cubism.editor-model.rotation-source.keyforms",
            EditorRotationMorphState::unsupported);

    final float baseAngle;

    static void authorize(VerifiedMemberResolver r) {
        EditorDeformerMorphState.authorize(r, CONTRACT);
    }

    EditorRotationMorphState(VerifiedMemberResolver r, Object source, Object modelSource, Object model) {
        super(
                r,
                source,
                modelSource,
                model,
                CONTRACT,
                (resolver, src) -> number(
                        call(resolver, "cubism.editor-model.rotation-source.base-angle", src),
                        EditorRotationMorphState::unsupported),
                ignored -> 1L,
                EditorRotationMorphState::parseForm);
        this.baseAngle = metadata(Float.class);
    }

    private static RotationMorphSnapshot.Form parseForm(
            VerifiedMemberResolver r, Object form, String id, Float ignored) {
        var rotationForm = new RotationDeformerForm(
                number(call(r, "cubism.editor-model.rotation-form.angle", form), EditorRotationMorphState::unsupported),
                number(
                        call(r, "cubism.editor-model.rotation-form.origin-x", form),
                        EditorRotationMorphState::unsupported),
                number(
                        call(r, "cubism.editor-model.rotation-form.origin-y", form),
                        EditorRotationMorphState::unsupported),
                number(call(r, "cubism.editor-model.rotation-form.scale", form), EditorRotationMorphState::unsupported),
                bool(
                        call(r, "cubism.editor-model.rotation-form.reflect-x", form),
                        EditorRotationMorphState::unsupported),
                bool(
                        call(r, "cubism.editor-model.rotation-form.reflect-y", form),
                        EditorRotationMorphState::unsupported));
        return new RotationMorphSnapshot.Form(
                id,
                rotationForm,
                number(
                        call(r, "cubism.editor-model.deformer-form.opacity", form),
                        EditorRotationMorphState::unsupported));
    }

    RotationMorphSnapshot snapshot(DeformerId id) {
        validate();
        return new RotationMorphSnapshot(
                id,
                sourceGuid,
                stored.get(baseGuid).form(),
                keys.stream()
                        .map(k -> new RotationMorphSnapshot.Key(
                                k.parameterGuid(),
                                k.value(),
                                stored.get(k.formGuid()).form()))
                        .toList());
    }

    @Override
    float formOpacity(RotationMorphSnapshot.Form form) {
        return form.opacity();
    }

    @Override
    RotationDeformerForm formPayload(RotationMorphSnapshot.Form form) {
        return form.form();
    }

    static UnsupportedOperationException unsupported() {
        return new UnsupportedOperationException("unsupported Rotation morph domain");
    }
}
