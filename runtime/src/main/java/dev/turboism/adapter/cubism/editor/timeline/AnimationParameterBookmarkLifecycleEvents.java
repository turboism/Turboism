package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.AnimationParameterBookmarkLifecycleEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link AnimationParameterBookmarkLifecycleEvent} states for
 * {@link NativeAnimationParameterBookmarkService}.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class AnimationParameterBookmarkLifecycleEvents {

    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches the session broker used for runtime-owned animation parameter bookmark observations
     * and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException(
                        "Animation parameter bookmark lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Consults the synchronous {@link AnimationParameterBookmarkLifecycleEvent.BeforeVeto} state.
     *
     * @param operation animation parameter bookmark operation kind
     * @param targetId optional target label or track identifier
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final AnimationParameterBookmarkLifecycleEvent.Operation operation, final Optional<String> targetId) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(targetId, "targetId");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(
                    AnimationParameterBookmarkLifecycleEvent.BeforeVeto.class, () -> {
                        final AnimationParameterBookmarkLifecycleEvent.BeforeVeto.Callback callback =
                                AnimationParameterBookmarkLifecycleEvent.BeforeVeto.openCallback(operation, targetId);
                        return new RuntimeEventBroker.CancellableCallback() {
                            @Override
                            public AnimationParameterBookmarkLifecycleEvent.BeforeVeto event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    });
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
    }

    /**
     * Announces synchronously that an admitted animation parameter bookmark mutation is starting.
     *
     * @param operation animation parameter bookmark operation kind
     * @param targetId optional target label or track identifier
     */
    public void before(
            final AnimationParameterBookmarkLifecycleEvent.Operation operation, final Optional<String> targetId) {
        publishSync(new AnimationParameterBookmarkLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(targetId, "targetId")));
    }

    /**
     * Announces asynchronously that an animation parameter bookmark mutation took effect.
     *
     * @param operation animation parameter bookmark operation kind
     * @param targetId optional target label or track identifier
     */
    public void on(
            final AnimationParameterBookmarkLifecycleEvent.Operation operation, final Optional<String> targetId) {
        publish(new AnimationParameterBookmarkLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(targetId, "targetId")));
    }

    /**
     * Announces asynchronously that an animation parameter bookmark operation settled.
     *
     * @param operation animation parameter bookmark operation kind
     * @param targetId optional target label or track identifier
     * @param succeeded whether the operation completed successfully
     */
    public void after(
            final AnimationParameterBookmarkLifecycleEvent.Operation operation,
            final Optional<String> targetId,
            final boolean succeeded) {
        publish(new AnimationParameterBookmarkLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(targetId, "targetId"),
                succeeded));
    }

    /**
     * Returns {@code Optional.of(value)} when {@code value} is non-null and non-blank, otherwise
     * {@link Optional#empty()}.
     *
     * @param value candidate string value
     * @return non-blank optional value
     */
    static Optional<String> nonBlankOptional(final String value) {
        return value == null || value.isBlank() ? Optional.empty() : Optional.of(value);
    }

    private void publish(final dev.turboism.sdk.event.TurboismEvent event) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntime(event);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void publishSync(final dev.turboism.sdk.event.TurboismEvent event) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntimeSync(event);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }
}
