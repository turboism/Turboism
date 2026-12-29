package dev.turboism.adapter.cubism.editor.texture;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent;
import dev.turboism.sdk.cubism.id.RawImageId;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * Publishes {@link PsdTextureReplaceLifecycleEvent} states for {@link EditorTexturePsdCoordinator}
 * and PSD re-import write boundaries.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class PsdTextureReplaceLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("PSD-replace lifecycle events");

    /**
     * Returns whether the current thread is already inside an outer PSD-replace lifecycle scope.
     *
     * @return {@code true} when an outer lifecycle publication scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Runs {@code action} inside an active lifecycle scope on the current thread so nested write
     * boundaries do not double-publish {@link PsdTextureReplaceLifecycleEvent} phases.
     *
     * @param action the work to execute
     * @param <T> the return type
     * @return the value returned by {@code action}
     */
    public <T> T runWithinActiveScope(final Supplier<T> action) {
        Objects.requireNonNull(action, "action");
        final int previous = ACTIVE_DEPTH.get();
        ACTIVE_DEPTH.set(previous + 1);
        try {
            return action.get();
        } finally {
            if (previous == 0) {
                ACTIVE_DEPTH.remove();
            } else {
                ACTIVE_DEPTH.set(previous);
            }
        }
    }

    /**
     * Runs {@code action} inside an active lifecycle scope on the current thread so nested write
     * boundaries do not double-publish {@link PsdTextureReplaceLifecycleEvent} phases.
     *
     * @param action the work to execute
     */
    public void runWithinActiveScope(final Runnable action) {
        Objects.requireNonNull(action, "action");
        runWithinActiveScope(() -> {
            action.run();
            return null;
        });
    }

    /**
     * Attaches the session broker used for runtime-owned PSD-replace observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        publisher.attachEventBroker(broker);
    }

    /**
     * Disconnects the currently attached session broker on session close or detach.
     */
    public void detachEventBroker() {
        publisher.detachEventBroker();
    }

    /**
     * Consults the synchronous {@link PsdTextureReplaceLifecycleEvent.BeforeVeto} state.
     *
     * @param operation PSD texture replace operation kind
     * @param modelIdentity active model identity
     * @param targetRawImage target raw image identifier
     * @param sourceFileName staged PSD file name
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final PsdTextureReplaceLifecycleEvent.Operation operation,
            final String modelIdentity,
            final RawImageId targetRawImage,
            final String sourceFileName) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(modelIdentity, "modelIdentity");
        Objects.requireNonNull(targetRawImage, "targetRawImage");
        Objects.requireNonNull(sourceFileName, "sourceFileName");
        return publisher.veto(PsdTextureReplaceLifecycleEvent.BeforeVeto.class, () -> {
            final PsdTextureReplaceLifecycleEvent.BeforeVeto.Callback callback =
                    PsdTextureReplaceLifecycleEvent.BeforeVeto.openCallback(
                            operation, modelIdentity, targetRawImage, sourceFileName);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public PsdTextureReplaceLifecycleEvent.BeforeVeto event() {
                    return callback.event();
                }

                @Override
                public void close() {
                    callback.close();
                }
            };
        });
    }

    /**
     * Announces synchronously that an admitted PSD texture replacement is starting.
     *
     * @param operation PSD texture replace operation kind
     * @param modelIdentity active model identity
     * @param targetRawImage target raw image identifier
     * @param sourceFileName staged PSD file name
     */
    public void before(
            final PsdTextureReplaceLifecycleEvent.Operation operation,
            final String modelIdentity,
            final RawImageId targetRawImage,
            final String sourceFileName) {
        publisher.publishSync(new PsdTextureReplaceLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(targetRawImage, "targetRawImage"),
                Objects.requireNonNull(sourceFileName, "sourceFileName")));
    }

    /**
     * Announces asynchronously that a PSD texture replacement took effect.
     *
     * @param operation PSD texture replace operation kind
     * @param modelIdentity active model identity
     * @param targetRawImage target raw image identifier
     * @param sourceFileName staged PSD file name
     * @param replacedRawImage optional replaced raw image identifier
     */
    public void on(
            final PsdTextureReplaceLifecycleEvent.Operation operation,
            final String modelIdentity,
            final RawImageId targetRawImage,
            final String sourceFileName,
            final Optional<RawImageId> replacedRawImage) {
        publisher.publish(new PsdTextureReplaceLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(targetRawImage, "targetRawImage"),
                Objects.requireNonNull(sourceFileName, "sourceFileName"),
                Objects.requireNonNull(replacedRawImage, "replacedRawImage")));
    }

    /**
     * Announces asynchronously that a PSD texture replacement settled.
     *
     * @param operation PSD texture replace operation kind
     * @param modelIdentity active model identity
     * @param targetRawImage target raw image identifier
     * @param sourceFileName staged PSD file name
     * @param succeeded whether the replacement succeeded
     * @param statusCode settlement status code
     */
    public void after(
            final PsdTextureReplaceLifecycleEvent.Operation operation,
            final String modelIdentity,
            final RawImageId targetRawImage,
            final String sourceFileName,
            final boolean succeeded,
            final String statusCode) {
        publisher.publish(new PsdTextureReplaceLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(targetRawImage, "targetRawImage"),
                Objects.requireNonNull(sourceFileName, "sourceFileName"),
                succeeded,
                Objects.requireNonNull(statusCode, "statusCode")));
    }
}
