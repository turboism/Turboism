package dev.turboism.adapter.cubism.editor.texture;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent;
import dev.turboism.sdk.cubism.id.RawImageId;
import java.util.Objects;
import java.util.Optional;

/**
 * Publishes {@link PsdTextureReplaceLifecycleEvent} states for {@link EditorTexturePsdCoordinator}.
 *
 * <p>When no broker is attached, publication is a no-op so unit-level tests stay usable without a
 * session event bus. Publication failures are contained.</p>
 */
public final class PsdTextureReplaceLifecycleEvents {

    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches the session broker used for runtime-owned PSD-replace observations and vetoes.
     *
     * @param broker the session event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException("PSD-replace lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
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
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(PsdTextureReplaceLifecycleEvent.BeforeVeto.class, () -> {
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
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
            return Optional.empty();
        }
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
        publishSync(new PsdTextureReplaceLifecycleEvent.Before(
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
        publish(new PsdTextureReplaceLifecycleEvent.On(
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
        publish(new PsdTextureReplaceLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(modelIdentity, "modelIdentity"),
                Objects.requireNonNull(targetRawImage, "targetRawImage"),
                Objects.requireNonNull(sourceFileName, "sourceFileName"),
                succeeded,
                Objects.requireNonNull(statusCode, "statusCode")));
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
