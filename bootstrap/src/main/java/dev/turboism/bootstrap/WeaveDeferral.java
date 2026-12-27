package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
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
public final class WeaveDeferral {

    private static final ThreadLocal<Batch> CURRENT = new ThreadLocal<>();

    private WeaveDeferral() {}

    /**
     * Opens the batch of the calling thread without forbidding inline retransformation.
     *
     * @return the batch the caller closes when its binding pass ends
     */
    static Batch begin() {
        return begin(false);
    }

    /**
     * Opens the batch of the calling thread.
     *
     * @param forbidDirectRetransform when {@code true}, direct {@code retransformClasses} calls on
     *     {@link HookInstrumentation} fail closed so {@code defersWeave() == true} contributors
     *     cannot bypass deferred weaving
     * @return the batch the caller closes when its binding pass ends
     */
    static Batch begin(final boolean forbidDirectRetransform) {
        final Batch previous = CURRENT.get();
        final Batch batch = new Batch(previous, forbidDirectRetransform);
        CURRENT.set(batch);
        return batch;
    }

    /** @return the batch of the calling thread, or {@code null} when weaves run inline */
    static Batch current() {
        return CURRENT.get();
    }

    /**
     * @return {@code true} when the calling thread is inside a concurrent/deferred bind pass that
     *     forbids direct {@code retransformClasses} calls
     */
    static boolean isDirectRetransformForbidden() {
        final Batch batch = CURRENT.get();
        return batch != null && batch.forbidDirectRetransform;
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
    public static void afterWeave(final Runnable action) {
        final Batch batch = CURRENT.get();
        if (batch == null || batch.weaves.isEmpty()) {
            action.run();
            return;
        }
        batch.afterWeave.add(action);
    }

    /** The hooks one binding pass bound but did not weave. */
    static final class Batch implements AutoCloseable {

        private final Batch previous;
        private final boolean forbidDirectRetransform;
        private final AutoCloseable runtimeSinkScope;
        private final List<DeferredWeave> weaves = new ArrayList<>();
        private final List<VerifiedInstall<?>> verified = new ArrayList<>();
        private final List<Runnable> afterWeave = new ArrayList<>();

        private Batch(final Batch previous, final boolean forbidDirectRetransform) {
            this.previous = previous;
            this.forbidDirectRetransform = forbidDirectRetransform;
            this.runtimeSinkScope = BatchRetransform.openWeaveSink(new BatchRetransform.WeaveSink() {
                @Override
                public void defer(final BatchRetransform.Participant participant) {
                    weaves.add(DeferredWeave.of(participant));
                }

                @Override
                public void afterWeave(final Runnable action) {
                    if (weaves.isEmpty()) {
                        action.run();
                    } else {
                        afterWeave.add(action);
                    }
                }
            });
        }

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
            try {
                runtimeSinkScope.close();
            } catch (Exception ignored) {
                // Thread-local sink restoration never throws checked exceptions.
            }
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }
}
