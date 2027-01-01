package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.RotationMorphSnapshot;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Atomic native Rotation morph creation plus absolute form or opacity write, with captured member-aware Undo. */
final class EditorRotationMorphAccess {
    private static final EditorDeformerMorphAccess.Spec<RotationMorphSnapshot.Form, RotationDeformerForm> SPEC =
            new EditorDeformerMorphAccess.Spec<>(
                    "Rotation",
                    "cubism.rotation.create-morph-keyform",
                    EditorRotationMorphState::authorize,
                    EditorRotationMorphState::new,
                    (target, base) -> {},
                    (sites, form, formInput) -> {
                        sites.rotationFormSetAngle().invoke(form, formInput.angle());
                        sites.rotationFormSetOriginX().invoke(form, formInput.originX());
                        sites.rotationFormSetOriginY().invoke(form, formInput.originY());
                        sites.rotationFormSetScale().invoke(form, formInput.scale());
                        sites.rotationFormSetReflectX().invoke(form, formInput.reflectedX());
                        sites.rotationFormSetReflectY().invoke(form, formInput.reflectedY());
                    });

    static void create(
            VerifiedMemberResolver resolver,
            DeformerId id,
            Supplier<Object> currentSource,
            Object modelSource,
            Object model,
            ParameterId parameterId,
            float key,
            Float opacity,
            RotationDeformerForm formInput,
            Runnable requireTransaction,
            BooleanSupplier createdTargetRestored,
            Consumer<EditorUndoContribution> submit,
            Runnable refresh) {
        EditorDeformerMorphAccess.create(
                SPEC,
                resolver,
                id,
                currentSource,
                modelSource,
                model,
                parameterId,
                key,
                opacity,
                formInput,
                requireTransaction,
                createdTargetRestored,
                submit,
                refresh);
    }

    private EditorRotationMorphAccess() {}
}
