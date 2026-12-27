package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.adapter.cubism.editor.object.*;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Shared atomic native deformer morph creation, payload write, rollback, and Undo workflow. */
final class EditorDeformerMorphAccess {
    private static final Set<EditorRefreshRequirement> REFRESH_REQUIREMENTS = Set.of(
            EditorRefreshRequirement.MODEL_INSTANCES,
            EditorRefreshRequirement.DEFORMER_PALETTE,
            EditorRefreshRequirement.CANVAS,
            EditorRefreshRequirement.MARK_DIRTY);

    @FunctionalInterface
    interface StateReader<F, P> {
        EditorDeformerMorphState<F, P> read(
                VerifiedMemberResolver resolver, Object source, Object modelSource, Object model);
    }

    @FunctionalInterface
    interface PayloadWriter<P> {
        void write(VerifiedMemberResolver resolver, Object form, P payload);
    }

    record Spec<F, P>(
            String domain,
            String operationId,
            Consumer<VerifiedMemberResolver> authorize,
            StateReader<F, P> readState,
            BiConsumer<P, P> validatePayload,
            PayloadWriter<P> writePayload) {}

    static <F, P> void create(
            Spec<F, P> spec,
            VerifiedMemberResolver resolver,
            DeformerId id,
            Supplier<Object> currentSource,
            Object modelSource,
            Object model,
            ParameterId parameterId,
            float key,
            Float opacity,
            P payloadInput,
            Runnable requireTransaction,
            BooleanSupplier createdTargetRestored,
            Consumer<EditorUndoContribution> submit,
            Runnable refresh) {
        Objects.requireNonNull(parameterId, "parameterId");
        final String domain = spec.domain();
        if (opacity != null && (!Float.isFinite(opacity) || opacity < 0f || opacity > 1f))
            throw new IllegalArgumentException("invalid " + domain + " opacity morph");
        if (!Float.isFinite(key)) throw new IllegalArgumentException("finite morph key required");
        EditorHostThread.dispatch("create " + domain + " morph", () -> {
            requireTransaction.run();
            Object source = currentSource.get();
            Runnable current = () -> {
                spec.authorize().accept(resolver);
                if (currentSource.get() != source) throw new IllegalStateException("stale " + domain + " morph");
            };
            Supplier<EditorDeformerMorphState<F, P>> read = () -> {
                current.run();
                return spec.readState().read(resolver, source, modelSource, model);
            };
            var before = read.get();
            before.validate();
            String parameterGuid = before.parameters.entrySet().stream()
                    .filter(e -> e.getValue().id().equals(parameterId.value()))
                    .map(Map.Entry::getKey)
                    .findFirst()
                    .orElseThrow(() -> new NoSuchElementException("morph parameter does not exist"));
            var parameter = before.parameter(parameterGuid);
            EditorDeformerMorphState.validateKey(key, parameter);
            final F base = before.stored.get(before.baseGuid).form();
            final P basePayload = before.formPayload(base);
            final P targetPayload = payloadInput == null ? basePayload : payloadInput;
            final float targetOpacity = opacity == null ? before.formOpacity(base) : opacity;
            spec.validatePayload().accept(targetPayload, basePayload);
            if (before.keys.stream()
                            .anyMatch(k -> k.parameterGuid().equals(parameterGuid)
                                    && Math.abs(k.value() - key) <= parameter.epsilon())
                    || !Boolean.TRUE.equals(resolver.invoke(
                            "cubism.editor-model.morph-target-set.can-add-key",
                            before.targetSet,
                            parameter.source(),
                            key))) throw new IllegalArgumentException(domain + " morph parameter already has a key");
            var undo = new EditorArtMeshMorphUndo(resolver, source, before.forms, before.targetSet, current, refresh);
            Object[] created = new Object[1];
            Runnable unchanged = () -> {
                if (!before.same(read.get())) throw new IllegalStateException(domain + " morph state changed");
            };
            submit.accept(new EditorUndoContribution(
                    spec.operationId(),
                    id.value(),
                    "Create " + domain + " morph key",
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
                            throw new IllegalStateException("native " + domain + " morph creation was cancelled");
                        var seeded = read.get();
                        // Native creation may interpolate another key. Write the requested absolute payload.
                        if (!before.protectedSame(seeded) || seeded.keys.size() != before.keys.size() + 1)
                            throw new IllegalStateException("native " + domain + " morph membership differs");
                        Object form = seeded.formRefs.get(seeded.formRefs.size() - 1);
                        if (payloadInput != null) {
                            spec.writePayload().write(resolver, form, payloadInput);
                        }
                        resolver.invoke("cubism.editor-model.deformer-form.set-opacity", form, targetOpacity);
                        ExtendedInterpolationSync.rebuild(resolver, source);
                        // Verification reads stored forms and targets, not evaluated instances.
                        // Coalesce the expensive whole-model setup at the root commit.
                        // The Undo listener retains its immediate refresh for history replay.
                    },
                    () -> before.created(read.get(), parameterGuid, key, targetPayload, targetOpacity, created[0]),
                    () -> {
                        // Native root Undo can already remove a deformer created by this same root.
                        // The coordinator proves creation identity and recovery scope before bypassing reads.
                        if (createdTargetRestored.getAsBoolean()) return;
                        if (!before.protectedSame(read.get()))
                            throw new IllegalStateException(domain + " protection domain changed");
                        undo.restore();
                    },
                    () -> createdTargetRestored.getAsBoolean() || before.sameValues(read.get()),
                    REFRESH_REQUIREMENTS));
            return null;
        });
    }

    private EditorDeformerMorphAccess() {}
}
