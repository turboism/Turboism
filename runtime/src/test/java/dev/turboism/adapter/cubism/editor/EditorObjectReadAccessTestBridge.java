package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.object.EditorCurrentGuard;
import dev.turboism.adapter.cubism.editor.parameter.EditorMorphTargetAccess;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.sdk.cubism.model.Drawables;
import java.util.function.Supplier;

/** Test-only bridge exposing package-private {@link EditorObjectReadAccess} drawables view to subpackage tests. */
public final class EditorObjectReadAccessTestBridge {
    private EditorObjectReadAccessTestBridge() {}

    public static Drawables drawables(
            final VerifiedMemberResolver resolver,
            final EditorCurrentGuard guard,
            final EditorMorphTargetAccess morphTargetAccess,
            final EditorAuthoringTransactionCoordinator coordinator,
            final Supplier<EditorAuthoringTransactionCoordinator.Binding> bindingSupplier,
            final String identity,
            final Object source,
            final Object model) {
        return new EditorObjectReadAccess(
                        resolver, guard, morphTargetAccess, null, null, null, coordinator, bindingSupplier)
                .drawables(identity, source, model);
    }
}
