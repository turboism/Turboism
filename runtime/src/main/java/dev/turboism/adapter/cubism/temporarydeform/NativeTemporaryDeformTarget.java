package dev.turboism.adapter.cubism.temporarydeform;

import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformContext;

/** Common lifecycle contract for native-backed temporary deform targets. */
interface NativeTemporaryDeformTarget {

    /** Returns the underlying native model source object (used for native Undo registration). */
    Object source();

    /** Binds the active stroke action context used to resolve the editable keyform. */
    void setActionContext(Object actionContext);

    /** Binds or clears the active per-frame model-update batch coordinator. */
    default void setFrameBatch(final TemporaryDeformFrameBatch batch) {}

    /** Captures baseline geometry/transform before a drag stroke begins. */
    void snapshotStrokeBaseline();

    /** Clears transient per-stroke baselines after pointer release or deactivation. */
    void clearStrokeBaseline();

    /** Returns this target as its public SDK {@link TemporaryDeformContext.DeformTarget} handle. */
    TemporaryDeformContext.DeformTarget asSdkTarget();
}
