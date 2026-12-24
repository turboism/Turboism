package dev.turboism.adapter.cubism.optimization;

import java.util.WeakHashMap;

/**
 * Tracks completion of single-target structural bytecode patchers on a per-{@link ClassLoader}
 * basis using weak loader keys so unloaded class loaders are reclaimed automatically.
 *
 * <p>Once a patcher successfully rewrites its single host target under a non-null loader, every
 * subsequent candidate class with a different internal name under the same loader can be skipped
 * immediately without constructing an ASM {@code ClassReader}. Re-invocation for the same internal
 * name remains permitted so idempotency checks and explicit retransformation still work as
 * expected, while a {@code null} loader is never tracked so multi-release unit tests sharing
 * {@code null} stay isolated.</p>
 */
public final class SingleTargetPatchTracker {

    private final Object lock = new Object();
    private final WeakHashMap<ClassLoader, String> patchedByLoader = new WeakHashMap<>();

    /** Creates an empty per-loader completion tracker. */
    public SingleTargetPatchTracker() {}

    /**
     * Reports whether {@code internalName} can be skipped under {@code loader} because another
     * class already satisfied this single-target patcher in the same loader.
     *
     * @param loader defining class loader, or {@code null} when untracked
     * @param internalName JVM internal name of the candidate class
     * @return {@code true} when this candidate should be skipped without parsing bytecode
     */
    public boolean shouldSkip(final ClassLoader loader, final String internalName) {
        if (loader == null || internalName == null) {
            return false;
        }
        final String patchedTarget;
        synchronized (lock) {
            patchedTarget = patchedByLoader.get(loader);
        }
        return patchedTarget != null && !patchedTarget.equals(internalName);
    }

    /**
     * Records that {@code internalName} was successfully patched under {@code loader}.
     *
     * @param loader defining class loader, or {@code null} when untracked
     * @param internalName JVM internal name of the patched class
     */
    public void markPatched(final ClassLoader loader, final String internalName) {
        if (loader == null || internalName == null) {
            return;
        }
        synchronized (lock) {
            patchedByLoader.put(loader, internalName);
        }
    }

    /**
     * Reports whether this single-target patcher has already patched its target under
     * {@code loader}.
     *
     * @param loader defining class loader, or {@code null} when untracked
     * @return {@code true} when a target has been patched under {@code loader}
     */
    public boolean isCompleted(final ClassLoader loader) {
        if (loader == null) {
            return false;
        }
        synchronized (lock) {
            return patchedByLoader.containsKey(loader);
        }
    }
}
