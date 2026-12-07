package dev.turboism.bootstrap;

import java.util.ArrayList;
import java.util.List;

/**
 * Thread-scoped collection of hooks that bound their weave without performing it.
 *
 * <p>Bridge construction dominates host-resolved installation, because every hook resolves its own
 * host classes and member handles. That work is independent per hook, while the retransformation
 * that follows must stay sequential to keep hook order. A batch records the weave of each hook
 * bound inside it, so the phase weaves them afterwards in declaration order.</p>
 */
final class WeaveDeferral {

    private static final ThreadLocal<Batch> CURRENT = new ThreadLocal<>();

    private WeaveDeferral() {}

    /**
     * Opens the batch of the calling thread.
     *
     * @return the batch the caller closes when its binding pass ends
     */
    static Batch begin() {
        final Batch batch = new Batch();
        CURRENT.set(batch);
        return batch;
    }

    /** @return the batch of the calling thread, or {@code null} when weaves run inline */
    static Batch current() {
        return CURRENT.get();
    }

    /**
     * Records one bound hook for the phase that owns this batch.
     *
     * @param hook the bound weave that has not run yet
     */
    static void defer(final VerifiedInstall<?> hook) {
        final Batch batch = CURRENT.get();
        if (batch == null) {
            throw new IllegalStateException("weave deferral requires an open batch");
        }
        batch.hooks.add(hook);
    }

    /**
     * Runs a post-weave action immediately when no deferred weave is pending on this thread, or
     * queues it to run after deferred weaves complete.
     *
     * @param action post-weave callback that inspects woven target state
     */
    static void afterWeave(final Runnable action) {
        final Batch batch = CURRENT.get();
        if (batch == null || batch.hooks.isEmpty()) {
            action.run();
            return;
        }
        batch.afterWeave.add(action);
    }

    /** The hooks one binding pass bound but did not weave. */
    static final class Batch implements AutoCloseable {

        private final List<VerifiedInstall<?>> hooks = new ArrayList<>();
        private final List<Runnable> afterWeave = new ArrayList<>();

        private Batch() {}

        /** @return the bound hooks in bind order */
        List<VerifiedInstall<?>> hooks() {
            return List.copyOf(hooks);
        }

        /** @return queued post-weave callbacks in registration order */
        List<Runnable> afterWeave() {
            return List.copyOf(afterWeave);
        }

        @Override
        public void close() {
            CURRENT.remove();
        }
    }
}
