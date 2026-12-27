package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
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
                    (resolver, form, formInput) -> {
                        resolver.invoke("cubism.editor-model.rotation-form.set-angle", form, formInput.angle());
                        resolver.invoke("cubism.editor-model.rotation-form.set-origin-x", form, formInput.originX());
                        resolver.invoke("cubism.editor-model.rotation-form.set-origin-y", form, formInput.originY());
                        resolver.invoke("cubism.editor-model.rotation-form.set-scale", form, formInput.scale());
                        resolver.invoke(
                                "cubism.editor-model.rotation-form.set-reflect-x", form, formInput.reflectedX());
                        resolver.invoke(
                                "cubism.editor-model.rotation-form.set-reflect-y", form, formInput.reflectedY());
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
