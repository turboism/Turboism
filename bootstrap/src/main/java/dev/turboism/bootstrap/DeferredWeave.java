package dev.turboism.bootstrap;

import dev.turboism.adapter.cubism.optimization.BatchRetransform;
import java.lang.instrument.Instrumentation;
import java.util.List;

/**
 * One bound weave that a hook phase schedules instead of running inline.
 *
 * <p>A phase decides batch eligibility, weave order and post-weave callbacks, and none of those
 * decisions reads the verified install protocol. The phase therefore schedules this contract:
 * {@link #of(VerifiedInstall) adapts} a verified handle, and a test supplies its own implementation
 * to run the schedule without a real {@link Instrumentation}.</p>
 */
interface DeferredWeave {

    /**
     * @return the instrumentation gateway this weave retransforms through, may be {@code null} when
     *     the handle carries none
     */
    Instrumentation instrumentation();

    /**
     * Reports whether this weave's read-only target preparation can safely run on a worker thread
     * before serial bridge publication and transformer registration.
     *
     * @return {@code true} when {@link #prepareReadOnly()} is safe to run concurrently
     */
    default boolean supportsParallelPrepare() {
        return false;
    }

    /**
     * Performs read-only target creation and modifiability checks without publishing bridges or
     * registering transformers. Implementations that return {@code true} from
     * {@link #supportsParallelPrepare()} must make this method safe for concurrent execution.
     *
     * @throws Exception when read-only target preparation fails
     */
    default void prepareReadOnly() throws Exception {}

    /**
     * Prepares reviewed targets, publishes the bridge, and registers transformers without
     * retransforming yet, so one phase can combine retransformations into one safepoint.
     *
     * @return distinct target classes the phase must retransform
     * @throws Exception when preparation or registration fails
     */
    List<Class<?>> prepareAndRegister() throws Exception;

    /**
     * Proves the weave after the retransformation that covered it.
     *
     * @throws Exception when the weave proof or a post-weave effect fails
     */
    void finishAfterRetransform() throws Exception;

    /**
     * Runs the whole weave on the calling thread.
     *
     * @throws Exception when registration, retransformation or the proof fails
     */
    void weave() throws Exception;

    /** Closes and resets this weave, so a failed batched retransform can replay it alone. */
    void resetAfterBatchRollback();

    /**
     * Registers a callback invoked if a lazy load-time target fails verification when first loaded.
     *
     * @param callback the capability revocation callback, or {@code null} to clear
     */
    default void setLazyFailureCallback(final Runnable callback) {}

    /**
     * Adapts a verified install handle to the phase scheduling contract.
     *
     * @param hook a bound handle that has not woven yet
     * @return the scheduling view of that handle
     */
    static DeferredWeave of(final VerifiedInstall<?> hook) {
        return new VerifiedWeave(hook);
    }

    /**
     * Adapts a {@code runtime}-module {@link BatchRetransform.Participant} to the phase scheduling
     * contract.
     *
     * @param participant a runtime installer weave unit
     * @return the scheduling view of that participant
     */
    static DeferredWeave of(final BatchRetransform.Participant participant) {
        return new ParticipantWeave(participant);
    }

    /**
     * Exposes a {@link VerifiedInstall} as a {@link BatchRetransform.Participant} when a caller
     * opens a {@link BatchRetransform#openWeaveSink(BatchRetransform.WeaveSink)} directly outside
     * {@link WeaveDeferral}.
     *
     * @param hook bound verified install handle
     * @return participant delegating weave lifecycle and lazy-failure callbacks to {@code hook}
     */
    static BatchRetransform.Participant asParticipant(final VerifiedInstall<?> hook) {
        return new BatchRetransform.Participant() {
            @Override
            public Instrumentation instrumentation() {
                return hook.context().instrumentation();
            }

            @Override
            public List<Class<?>> prepareAndRegister() throws Exception {
                return hook.prepareAndRegister();
            }

            @Override
            public void finishAfterRetransform() throws Exception {
                hook.finishAfterRetransform();
            }

            @Override
            public void weave() throws Exception {
                hook.weave();
            }

            @Override
            public void resetAfterBatchRollback() {
                hook.resetAfterBatchRollback();
            }

            @Override
            public void setLazyFailureCallback(final Runnable callback) {
                hook.setLazyFailureCallback(callback);
            }
        };
    }

    /** Runtime installer weave participant behind the scheduling contract. */
    record ParticipantWeave(BatchRetransform.Participant participant) implements DeferredWeave {

        @Override
        public Instrumentation instrumentation() {
            return participant.instrumentation();
        }

        @Override
        public List<Class<?>> prepareAndRegister() throws Exception {
            return participant.prepareAndRegister();
        }

        @Override
        public void finishAfterRetransform() throws Exception {
            participant.finishAfterRetransform();
        }

        @Override
        public void weave() throws Exception {
            participant.weave();
        }

        @Override
        public void resetAfterBatchRollback() {
            participant.resetAfterBatchRollback();
        }

        @Override
        public void setLazyFailureCallback(final Runnable callback) {
            participant.setLazyFailureCallback(callback);
        }
    }

    /**
     * Verified install handle behind the scheduling contract.
     *
     * @param hook the bound handle this weave schedules
     */
    record VerifiedWeave(VerifiedInstall<?> hook) implements DeferredWeave {

        @Override
        public Instrumentation instrumentation() {
            return hook.context().instrumentation();
        }

        @Override
        public boolean supportsParallelPrepare() {
            return hook.supportsParallelPrepare();
        }

        @Override
        public void prepareReadOnly() throws Exception {
            hook.prepareReadOnly();
        }

        @Override
        public List<Class<?>> prepareAndRegister() throws Exception {
            return hook.prepareAndRegister();
        }

        @Override
        public void finishAfterRetransform() throws Exception {
            hook.finishAfterRetransform();
        }

        @Override
        public void weave() throws Exception {
            hook.weave();
        }

        @Override
        public void resetAfterBatchRollback() {
            hook.resetAfterBatchRollback();
        }

        @Override
        public void setLazyFailureCallback(final Runnable callback) {
            hook.setLazyFailureCallback(callback);
        }
    }
}
