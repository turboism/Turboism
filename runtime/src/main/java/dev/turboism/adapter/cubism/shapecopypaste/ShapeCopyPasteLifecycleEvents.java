package dev.turboism.adapter.cubism.shapecopypaste;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.event.RuntimeLifecycleEventPublisher;
import dev.turboism.sdk.cubism.event.ShapeCopyPasteLifecycleEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link ShapeCopyPasteLifecycleEvent} states for {@link VerifiedShapeCopyPasteService}.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class ShapeCopyPasteLifecycleEvents {

    private final RuntimeLifecycleEventPublisher publisher =
            new RuntimeLifecycleEventPublisher("Shape copy/paste lifecycle events");

    /**
     * Attaches the session broker used for runtime-owned shape copy/paste observations and vetoes.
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
     * Consults the synchronous {@link ShapeCopyPasteLifecycleEvent.BeforeVeto} state.
     *
     * @param operation shape copy/paste operation kind
     * @param detail optional operation detail
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final ShapeCopyPasteLifecycleEvent.Operation operation, final Optional<String> detail) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(detail, "detail");
        return publisher.veto(ShapeCopyPasteLifecycleEvent.BeforeVeto.class, () -> {
            final ShapeCopyPasteLifecycleEvent.BeforeVeto.Callback callback =
                    ShapeCopyPasteLifecycleEvent.BeforeVeto.openCallback(operation, detail);
            return new RuntimeEventBroker.CancellableCallback() {
                @Override
                public ShapeCopyPasteLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted shape copy/paste mutation is starting.
     *
     * @param operation shape copy/paste operation kind
     * @param detail optional operation detail
     */
    public void before(final ShapeCopyPasteLifecycleEvent.Operation operation, final Optional<String> detail) {
        publisher.publishSync(new ShapeCopyPasteLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a shape copy/paste mutation took effect.
     *
     * @param operation shape copy/paste operation kind
     * @param detail optional operation detail
     */
    public void on(final ShapeCopyPasteLifecycleEvent.Operation operation, final Optional<String> detail) {
        publisher.publish(new ShapeCopyPasteLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(detail, "detail")));
    }

    /**
     * Announces asynchronously that a shape copy/paste operation settled.
     *
     * @param operation shape copy/paste operation kind
     * @param detail optional operation detail
     * @param succeeded whether the operation completed successfully
     */
    public void after(
            final ShapeCopyPasteLifecycleEvent.Operation operation,
            final Optional<String> detail,
            final boolean succeeded) {
        publisher.publish(new ShapeCopyPasteLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(detail, "detail"), succeeded));
    }

    /**
     * Returns {@code Optional.of(value)} when {@code value} is non-null and non-blank, otherwise
     * {@link Optional#empty()}.
     *
     * @param value candidate string value
     * @return non-blank optional value
     */
    static Optional<String> nonBlankOptional(final String value) {
        return RuntimeLifecycleEventPublisher.nonBlankOptional(value);
    }
}
