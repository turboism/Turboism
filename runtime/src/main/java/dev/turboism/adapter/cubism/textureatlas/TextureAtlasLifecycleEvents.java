package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Publishes {@link TextureAtlasLifecycleEvent} states for one texture-atlas producer.
 *
 * <p>A producer that receives no broker publishes nothing, so unit-level layout services stay usable
 * without a session event bus. Publication failures are contained: the atlas operation's own result
 * never depends on an observer.</p>
 */
public final class TextureAtlasLifecycleEvents {

    private final AtomicLong semanticSequence = new AtomicLong();
    private volatile RuntimeEventBroker eventBroker;

    /** Attaches the session broker used for runtime-owned texture-atlas observations. */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value) {
                throw new IllegalStateException("Texture-atlas lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /** Returns whether an event broker is attached to this publisher. */
    boolean hasBroker() {
        return eventBroker != null;
    }

    /**
     * Publishes a synchronous cancellable {@link TextureAtlasLifecycleEvent.BeforeVeto} event.
     *
     * <p>Fail-open: returns {@link Optional#empty()} when no broker is attached or when publication
     * throws a non-fatal exception.
     */
    public Optional<String> beforeVeto(
            final TextureAtlasLifecycleEvent.Operation operation, final Optional<String> algorithmId) {
        final TextureAtlasLifecycleEvent.Operation op = Objects.requireNonNull(operation, "operation");
        final Optional<String> algo = Objects.requireNonNull(algorithmId, "algorithmId");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(TextureAtlasLifecycleEvent.BeforeVeto.class, () -> {
                final TextureAtlasLifecycleEvent.BeforeVeto.Callback callback =
                        TextureAtlasLifecycleEvent.BeforeVeto.openCallback(op, algo);
                return new RuntimeEventBroker.CancellableCallback() {
                    @Override
                    public TextureAtlasLifecycleEvent.BeforeVeto event() {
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

    /** Announces synchronously that one texture-atlas operation is starting. */
    public void before(final TextureAtlasLifecycleEvent.Operation operation, final Optional<String> algorithmId) {
        publishSync(new TextureAtlasLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(algorithmId, "algorithmId")));
    }

    /** Announces that one texture-atlas operation took effect. */
    public void on(final TextureAtlasLifecycleEvent.Operation operation) {
        publish(new TextureAtlasLifecycleEvent.On(Objects.requireNonNull(operation, "operation")));
    }

    /** Announces that one texture-atlas operation settled. */
    public void after(
            final TextureAtlasLifecycleEvent.Operation operation,
            final boolean succeeded,
            final Optional<String> algorithmId) {
        publish(new TextureAtlasLifecycleEvent.After(
                Objects.requireNonNull(operation, "operation"),
                succeeded,
                Objects.requireNonNull(algorithmId, "algorithmId")));
    }

    /**
     * Claims the single {@link TextureAtlasLifecycleEvent.Operation#OPEN_EDITOR} announcement of
     * the attached session.
     *
     * <p>The data-model capture and the editor view bind can both witness the atlas editor becoming
     * observable, and the host may report either one first. The claim lets exactly one of them
     * announce the complete trio, so one editor opening never publishes a duplicate or orphaned
     * {@code OPEN_EDITOR} phase. The claim is session-scoped observation state, so a producer
     * attached to no broker claims nothing and publishes nothing.</p>
     *
     * @return {@code true} only for the first producer that claims the announcement in this session
     */
    public boolean claimOpenEditorAnnouncement() {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return false;
        }
        return broker.observationBaseline(TextureAtlasLifecycleEvents.class).compareAndSet(null, this);
    }

    /**
     * Announces a host-observed texture-atlas reinitialization transition.
     *
     * @param atlasId optional identifier of the reinitialized texture atlas
     */
    public void reinitializeTextureAtlas(final Optional<String> atlasId) {
        final CubismOperationEvent event = new CubismOperationEvent(
                semanticSequence.incrementAndGet(),
                CubismOperation.REINITIALIZE_TEXTURE_ATLAS,
                CubismOperationOrigin.HOST_UI,
                Objects.requireNonNull(atlasId, "atlasId"),
                Optional.empty());
        publish(new CubismOperationLifecycleEvent.On(event));
        publish(new CubismOperationLifecycleEvent.After(event, true));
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
