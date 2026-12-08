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
     * Records one bound weave for the phase that owns this batch.
     *
     * @param weave the bound weave that has not run yet
     */
    static void defer(final DeferredWeave weave) {
        open().weaves.add(weave);
    }

    /**
     * Records one bound verified install for the phase that owns this batch.
     *
     * @param hook the verified install that has not woven yet
     */
    static void defer(final VerifiedInstall<?> hook) {
        final Batch batch = open();
        batch.weaves.add(DeferredWeave.of(hook));
        batch.verified.add(hook);
    }

    private static Batch open() {
        final Batch batch = CURRENT.get();
        if (batch == null) {
            throw new IllegalStateException("weave deferral requires an open batch");
        }
        return batch;
    }

    /**
     * Runs a post-weave action immediately when no deferred weave is pending on this thread, or
     * queues it to run after deferred weaves complete.
     *
     * @param action post-weave callback that inspects woven target state
     */
    static void afterWeave(final Runnable action) {
        final Batch batch = CURRENT.get();
        if (batch == null || batch.weaves.isEmpty()) {
            action.run();
            return;
        }
        batch.afterWeave.add(action);
    }

    /** The hooks one binding pass bound but did not weave. */
    static final class Batch implements AutoCloseable {

        private final List<DeferredWeave> weaves = new ArrayList<>();
        private final List<VerifiedInstall<?>> verified = new ArrayList<>();
        private final List<Runnable> afterWeave = new ArrayList<>();

        private Batch() {}

        /** @return the bound weaves in bind order, the view the phase schedules */
        List<DeferredWeave> weaves() {
            return List.copyOf(weaves);
        }

        /** @return the verified installs in bind order, the typed view of {@link #weaves()} */
        List<VerifiedInstall<?>> hooks() {
            return List.copyOf(verified);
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
