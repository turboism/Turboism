package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Atomic native Rotation morph creation plus absolute form or opacity write, with captured member-aware Undo. */
final class EditorRotationMorphAccess {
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
            java.util.function.BooleanSupplier createdTargetRestored,
            Consumer<EditorUndoContribution> submit,
            Runnable refresh) {
        Objects.requireNonNull(parameterId, "parameterId");
        if (opacity != null && (!Float.isFinite(opacity) || opacity < 0f || opacity > 1f))
            throw new IllegalArgumentException("invalid Rotation opacity morph");
        if (!Float.isFinite(key)) throw new IllegalArgumentException("finite morph key required");
        EditorHostThread.dispatch("create Rotation morph", () -> {
            requireTransaction.run();
            Object source = currentSource.get();
            Runnable current = () -> {
                EditorRotationMorphState.authorize(resolver);
                if (currentSource.get() != source) throw new IllegalStateException("stale Rotation morph");
            };
            Supplier<EditorRotationMorphState> read = () -> {
                current.run();
                return new EditorRotationMorphState(resolver, source, modelSource, model);
            };
            var before = read.get();
            before.validate();
            String parameterGuid = before.parameters.entrySet().stream()
                    .filter(e -> e.getValue().id().equals(parameterId.value()))
                    .map(java.util.Map.Entry::getKey)
                    .findFirst()
                    .orElseThrow(() -> new java.util.NoSuchElementException("morph parameter does not exist"));
            var parameter = before.parameter(parameterGuid);
            EditorRotationMorphState.validateKey(key, parameter);
            final var base = before.stored.get(before.baseGuid).form();
            final var targetForm = formInput == null ? base.form() : formInput;
            final float targetOpacity = opacity == null ? base.opacity() : opacity;
            if (before.keys.stream()
                            .anyMatch(k -> k.parameterGuid().equals(parameterGuid)
                                    && Math.abs(k.value() - key) <= parameter.epsilon())
                    || !Boolean.TRUE.equals(resolver.invoke(
                            "cubism.editor-model.morph-target-set.can-add-key",
                            before.targetSet,
                            parameter.source(),
                            key))) throw new IllegalArgumentException("Rotation morph parameter already has a key");
            var undo = new EditorArtMeshMorphUndo(resolver, source, before.forms, before.targetSet, current, refresh);
            Object[] created = new Object[1];
            Runnable unchanged = () -> {
                if (!before.same(read.get())) throw new IllegalStateException("Rotation morph state changed");
            };
            submit.accept(new EditorUndoContribution(
                    "cubism.rotation.create-morph-keyform",
                    id.value(),
                    "Create Rotation morph key",
                    (edit, label) -> {
                        unchanged.run();
                        undo.admit(edit, label);
                    },
                    () -> {
                        unchanged.run();
                        Object guid = resolver.invoke("cubism.editor-model.parameter-source.guid", parameter.source());
                        Object utils = resolver.readStaticField("cubism.editor-model.morph-authoring-utils.instance");
                        created[0] = resolver.invoke(
                                "cubism.editor-model.morph-authoring-utils.create-key",
                                utils,
                                model,
                                source,
                                key,
                                guid,
                                null);
                        if (created[0] == null)
                            throw new IllegalStateException("native Rotation morph creation was cancelled");
                        var seeded = read.get();
                        if (!before.protectedSame(seeded) || seeded.keys.size() != before.keys.size() + 1)
                            throw new IllegalStateException("native Rotation morph membership differs");
                        Object form = seeded.formRefs.get(seeded.formRefs.size() - 1);
                        if (formInput != null) {
                            resolver.invoke("cubism.editor-model.rotation-form.set-angle", form, formInput.angle());
                            resolver.invoke(
                                    "cubism.editor-model.rotation-form.set-origin-x", form, formInput.originX());
                            resolver.invoke(
                                    "cubism.editor-model.rotation-form.set-origin-y", form, formInput.originY());
                            resolver.invoke("cubism.editor-model.rotation-form.set-scale", form, formInput.scale());
                            resolver.invoke(
                                    "cubism.editor-model.rotation-form.set-reflect-x", form, formInput.reflectedX());
                            resolver.invoke(
                                    "cubism.editor-model.rotation-form.set-reflect-y", form, formInput.reflectedY());
                        }
                        resolver.invoke("cubism.editor-model.deformer-form.set-opacity", form, targetOpacity);
                        ExtendedInterpolationSync.rebuild(resolver, source);
                    },
                    () -> before.created(read.get(), parameterGuid, key, targetForm, targetOpacity, created[0]),
                    () -> {
                        if (createdTargetRestored.getAsBoolean()) return;
                        if (!before.protectedSame(read.get()))
                            throw new IllegalStateException("Rotation protection domain changed");
                        undo.restore();
                    },
                    () -> createdTargetRestored.getAsBoolean() || before.sameValues(read.get()),
                    Set.of(
                            EditorRefreshRequirement.MODEL_INSTANCES,
                            EditorRefreshRequirement.DEFORMER_PALETTE,
                            EditorRefreshRequirement.CANVAS,
                            EditorRefreshRequirement.MARK_DIRTY)));
            return null;
        });
    }

    private EditorRotationMorphAccess() {}
}
