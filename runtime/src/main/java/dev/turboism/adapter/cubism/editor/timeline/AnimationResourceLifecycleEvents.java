package dev.turboism.adapter.cubism.editor.timeline;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.AnimationResourceLifecycleEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link AnimationResourceLifecycleEvent} states for animation model replacement and
 * resource-tree edits.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class AnimationResourceLifecycleEvents {

    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches the session broker used for runtime-owned animation-resource observations and
     * vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException(
                        "Animation-resource lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Consults the synchronous {@link AnimationResourceLifecycleEvent.BeforeVeto} state.
     *
     * @param operation animation-resource operation kind
     * @param entryGuid target resource or group GUID when known
     * @param targetGroupGuid parent or destination group GUID when applicable
     * @param targetName requested display name or replacement file name when applicable
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final AnimationResourceLifecycleEvent.Operation operation,
            final Optional<String> entryGuid,
            final Optional<String> targetGroupGuid,
            final Optional<String> targetName) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(entryGuid, "entryGuid");
        Objects.requireNonNull(targetGroupGuid, "targetGroupGuid");
        Objects.requireNonNull(targetName, "targetName");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(AnimationResourceLifecycleEvent.BeforeVeto.class, () -> {
                final AnimationResourceLifecycleEvent.BeforeVeto.Callback callback =
                        AnimationResourceLifecycleEvent.BeforeVeto.openCallback(
                                operation, entryGuid, targetGroupGuid, targetName);
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public AnimationResourceLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted animation-resource mutation is starting.
     *
     * @param operation animation-resource operation kind
     * @param entryGuid target resource or group GUID when known
     * @param targetGroupGuid parent or destination group GUID when applicable
     * @param targetName requested display name or replacement file name when applicable
     */
    public void before(
            final AnimationResourceLifecycleEvent.Operation operation,
            final Optional<String> entryGuid,
            final Optional<String> targetGroupGuid,
            final Optional<String> targetName) {
        publishSync(new AnimationResourceLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(entryGuid, "entryGuid"),
                Objects.requireNonNull(targetGroupGuid, "targetGroupGuid"),
                Objects.requireNonNull(targetName, "targetName")));
    }

    /**
     * Announces asynchronously that an animation-resource mutation took effect.
     *
     * @param operation animation-resource operation kind
     * @param entryGuid target or newly created resource/group GUID when known
     * @param targetGroupGuid parent or destination group GUID when applicable
     * @param targetName display name or replacement file name when applicable
     */
    public void on(
            final AnimationResourceLifecycleEvent.Operation operation,
            final Optional<String> entryGuid,
            final Optional<String> targetGroupGuid,
            final Optional<String> targetName) {
        publish(new AnimationResourceLifecycleEvent.On(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(entryGuid, "entryGuid"),
                Objects.requireNonNull(targetGroupGuid, "targetGroupGuid"),
                Objects.requireNonNull(targetName, "targetName")));
    }

    /**
     * Announces asynchronously that an animation-resource operation settled.
     *
     * @param operation animation-resource operation kind
     * @param entryGuid target or newly created resource/group GUID when known
     * @param targetGroupGuid parent or destination group GUID when applicable
     * @param targetName display name or replacement file name when applicable
     * @param succeeded whether the operation completed successfully
     */
    public void after(
            final AnimationResourceLifecycleEvent.Operation operation,
            final Optional<String> entryGuid,
            final Optional<String> targetGroupGuid,
            final Optional<String> targetName,
            final boolean succeeded) {
        publish(new AnimationResourceLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(entryGuid, "entryGuid"),
                Objects.requireNonNull(targetGroupGuid, "targetGroupGuid"),
                Objects.requireNonNull(targetName, "targetName"),
                succeeded));
    }

    /**
     * Consults {@link #veto} when {@code events} is non-null and throws
     * {@link AnimationResourceVetoedException} if any subscriber vetoes the operation.
     *
     * @param events nullable lifecycle publisher
     * @param operation animation-resource operation kind
     * @param entryGuid target resource or group GUID when known
     * @param targetGroupGuid parent or destination group GUID when applicable
     * @param targetName requested display name or replacement file name when applicable
     * @param label human-readable operation label for the exception message
     */
    static void vetoOrThrow(
            final AnimationResourceLifecycleEvents events,
            final AnimationResourceLifecycleEvent.Operation operation,
            final Optional<String> entryGuid,
            final Optional<String> targetGroupGuid,
            final Optional<String> targetName,
            final String label) {
        if (events == null) {
            return;
        }
        final Optional<String> vetoReason = events.veto(operation, entryGuid, targetGroupGuid, targetName);
        if (vetoReason.isPresent()) {
            throw new AnimationResourceVetoedException(label, vetoReason.get());
        }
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
