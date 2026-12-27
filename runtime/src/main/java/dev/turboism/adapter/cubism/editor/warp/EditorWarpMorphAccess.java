package dev.turboism.adapter.cubism.editor.warp;

import dev.turboism.adapter.cubism.editor.transaction.EditorUndoContribution;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpMorphSnapshot;
import java.util.List;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Atomic native creation plus absolute geometry or opacity write, with captured member-aware Undo. */
final class EditorWarpMorphAccess {
    private static final EditorDeformerMorphAccess.Spec<WarpMorphSnapshot.Form, List<Point2>> SPEC =
            new EditorDeformerMorphAccess.Spec<>(
                    "Warp",
                    "cubism.warp.create-morph-keyform",
                    EditorWarpMorphState::authorize,
                    EditorWarpMorphState::new,
                    (targetPoints, basePoints) -> {
                        if (targetPoints.size() != basePoints.size())
                            throw new IllegalArgumentException("Warp control count differs");
                    },
                    (resolver, form, input) -> {
                        float[] values = new float[input.size() * 2];
                        for (int i = 0; i < input.size(); i++) {
                            values[i * 2] = input.get(i).x();
                            values[i * 2 + 1] = input.get(i).y();
                        }
                        resolver.invoke("cubism.editor-model.warp-form.set-positions", form, values);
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
            List<Point2> controls,
            Runnable requireTransaction,
            BooleanSupplier createdTargetRestored,
            Consumer<EditorUndoContribution> submit,
            Runnable refresh) {
        Objects.requireNonNull(parameterId, "parameterId");
        final var input = controls == null ? null : List.copyOf(controls);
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
                input,
                requireTransaction,
                createdTargetRestored,
                submit,
                refresh);
    }

    private EditorWarpMorphAccess() {}
}
