package dev.turboism.adapter.cubism.editor.object;

import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import java.util.Optional;

/** Resolves the generation-bound native source behind an SDK object view. */
public final class EditorNativeSources {

    private static final String UNBOUND_MESSAGE = " is not bound to the active Editor model generation.";

    /**
     * Returns the native source of a generation-bound view.
     *
     * @param view the SDK object view, nullable
     * @param label the view description reported when the view is unbound
     * @return the native source, or {@code null} when {@code view} is {@code null}
     * @throws IllegalStateException when the view is not bound to the active model generation
     */
    public static Object nativeSourceOf(final Object view, final String label) {
        if (view == null) {
            return null;
        }
        if (!(view instanceof EditorNativeObjectRef ref)) {
            throw new IllegalStateException("The " + label + UNBOUND_MESSAGE);
        }
        return ref.nativeSource();
    }

    /**
     * Resolves a target deformer parent reference for reparent lifecycle events without requiring
     * active deformer instances or throwing when optional deformer-list handles are absent.
     *
     * @param core editor object read core
     * @param identity document identity
     * @param modelSource model source
     * @param model live host model
     * @param target optional target deformer identifier
     * @return optional resolved parent reference
     */
    public static Optional<ModelObjectReference> resolveDeformerParentRef(
            final EditorObjectReadCore core,
            final String identity,
            final Object modelSource,
            final Object model,
            final Optional<DeformerId> target) {
        if (target.isEmpty()) {
            return Optional.empty();
        }
        final DeformerId targetId = target.get();
        final Object source = core.handles().hasModelSourceAllDeformers()
                ? core.deformerSourceById(identity, modelSource, model, targetId)
                : null;
        final ModelObjectKind parentKind = source != null
                        && core.handles().hasRotationSourceClass()
                        && core.handles().rotationSourceClass().isInstance(source)
                ? ModelObjectKind.ROTATION_DEFORMER
                : ModelObjectKind.WARP_DEFORMER;
        return Optional.of(new ModelObjectReference(parentKind, targetId.value()));
    }

    private EditorNativeSources() {}
}
