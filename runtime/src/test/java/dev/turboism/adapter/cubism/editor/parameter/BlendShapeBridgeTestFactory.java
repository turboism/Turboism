package dev.turboism.adapter.cubism.editor.parameter;

import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.BlendShapeOperations;
import dev.turboism.sdk.cubism.model.ParameterBindingTarget;
import java.util.function.Supplier;

/** Test-only factory exposing package-private {@link NativeBlendShapeBridge} to sibling test packages. */
public final class BlendShapeBridgeTestFactory {
    private BlendShapeBridgeTestFactory() {}

    public static BlendShapeOperations create(
            final VerifiedMemberResolver resolver,
            final ParameterBindingTarget target,
            final ParameterId parameterId,
            final Object source,
            final Object parameter,
            final Object modelSource,
            final Object model,
            final Runnable current,
            final EditorAuthoringWriter writer,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> binding) {
        return new NativeBlendShapeBridge(
                resolver,
                target,
                parameterId,
                source,
                parameter,
                modelSource,
                model,
                current,
                writer,
                coordinator,
                binding);
    }
}
