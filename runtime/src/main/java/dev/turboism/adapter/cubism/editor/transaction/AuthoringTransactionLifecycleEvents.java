package dev.turboism.adapter.cubism.editor.transaction;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.AuthoringTransactionLifecycleEvent;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOutcome;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link AuthoringTransactionLifecycleEvent} states for
 * {@link EditorAuthoringTransactionCoordinator}.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level coordinators stay usable
 * without a session event bus. Publication failures are contained so transaction commit, rollback,
 * and {@code editScopeGate} release never depend on an observer.</p>
 */
public final class AuthoringTransactionLifecycleEvents {

    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches the session broker used for runtime-owned authoring-transaction observations and
     * vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException(
                        "Authoring-transaction lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Consults the synchronous {@link AuthoringTransactionLifecycleEvent.BeforeVeto} state before
     * acquiring {@code editScopeGate}.
     *
     * @param kind authoring transaction kind
     * @param pluginId initiating plugin identifier
     * @param label transaction label
     * @return veto reason if cancelled, or empty if admitted
     */
    public Optional<String> veto(
            final AuthoringTransactionLifecycleEvent.Kind kind, final String pluginId, final String label) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(pluginId, "pluginId");
        Objects.requireNonNull(label, "label");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(AuthoringTransactionLifecycleEvent.BeforeVeto.class, () -> {
                final AuthoringTransactionLifecycleEvent.BeforeVeto.Callback callback =
                        AuthoringTransactionLifecycleEvent.BeforeVeto.openCallback(kind, pluginId, label);
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public AuthoringTransactionLifecycleEvent.BeforeVeto event() {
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
     * Announces synchronously that an admitted authoring transaction has entered its scope.
     *
     * @param kind authoring transaction kind
     * @param pluginId initiating plugin identifier
     * @param label transaction label
     * @param transactionId assigned transaction identifier
     */
    public void before(
            final AuthoringTransactionLifecycleEvent.Kind kind,
            final String pluginId,
            final String label,
            final String transactionId) {
        publishSync(new AuthoringTransactionLifecycleEvent.Before(
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(pluginId, "pluginId"),
                Objects.requireNonNull(label, "label"),
                Objects.requireNonNull(transactionId, "transactionId")));
    }

    /**
     * Announces asynchronously that an authoring transaction reached its outcome.
     *
     * @param kind authoring transaction kind
     * @param pluginId initiating plugin identifier
     * @param label transaction label
     * @param transactionId assigned transaction identifier
     * @param outcome transaction outcome
     */
    public void on(
            final AuthoringTransactionLifecycleEvent.Kind kind,
            final String pluginId,
            final String label,
            final String transactionId,
            final AuthoringTransactionOutcome outcome) {
        publish(new AuthoringTransactionLifecycleEvent.On(
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(pluginId, "pluginId"),
                Objects.requireNonNull(label, "label"),
                Objects.requireNonNull(transactionId, "transactionId"),
                Objects.requireNonNull(outcome, "outcome")));
    }

    /**
     * Announces asynchronously that an authoring transaction settled and released its scope.
     *
     * @param kind authoring transaction kind
     * @param pluginId initiating plugin identifier
     * @param label transaction label
     * @param transactionId assigned transaction identifier
     * @param outcome transaction outcome
     * @param succeeded whether the transaction succeeded
     */
    public void after(
            final AuthoringTransactionLifecycleEvent.Kind kind,
            final String pluginId,
            final String label,
            final String transactionId,
            final AuthoringTransactionOutcome outcome,
            final boolean succeeded) {
        publish(new AuthoringTransactionLifecycleEvent.After(
                Objects.requireNonNull(kind, "kind"),
                Objects.requireNonNull(pluginId, "pluginId"),
                Objects.requireNonNull(label, "label"),
                Objects.requireNonNull(transactionId, "transactionId"),
                Objects.requireNonNull(outcome, "outcome"),
                succeeded));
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
