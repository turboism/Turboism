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
import java.util.function.Supplier;

/**
 * Publishes {@link TextureAtlasLifecycleEvent} states for one texture-atlas producer.
 *
 * <p>A producer that receives no broker publishes nothing, so unit-level layout services stay usable
 * without a session event bus. Publication failures are contained: the atlas operation's own result
 * never depends on an observer.</p>
 */
public final class TextureAtlasLifecycleEvents {

    private static final ThreadLocal<Integer> ACTIVE_DEPTH = ThreadLocal.withInitial(() -> 0);

    private final AtomicLong semanticSequence = new AtomicLong();
    private volatile RuntimeEventBroker eventBroker;

    /**
     * Reports whether the current thread is already inside an active texture-atlas lifecycle scope.
     *
     * @return {@code true} when an outer lifecycle scope is active on this thread
     */
    public boolean isActiveOnCurrentThread() {
        return ACTIVE_DEPTH.get() > 0;
    }

    /**
     * Executes {@code action} inside a thread-local reentrancy scope so nested texture-atlas writes
     * on the same thread do not double-publish {@link TextureAtlasLifecycleEvent} phases.
     *
     * @param <T> return type of {@code action}
     * @param action work to execute inside the active scope
     * @return value returned by {@code action}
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
     * Attaches the session broker used for runtime-owned texture-atlas observations.
     *
     * @param broker the broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException("Texture-atlas lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Announces synchronously that one texture-atlas operation is starting.
     *
     * @param operation the operation
     * @param algorithmId the algorithm id
     */
    public void before(final TextureAtlasLifecycleEvent.Operation operation, final Optional<String> algorithmId) {
        publishSync(new TextureAtlasLifecycleEvent.Before(
                Objects.requireNonNull(operation, "operation"), Objects.requireNonNull(algorithmId, "algorithmId")));
    }

    /**
     * Announces that one texture-atlas operation took effect.
     *
     * @param operation the operation
     */
    public void on(final TextureAtlasLifecycleEvent.Operation operation) {
        publish(new TextureAtlasLifecycleEvent.On(Objects.requireNonNull(operation, "operation")));
    }

    /**
     * Consults the synchronous {@link TextureAtlasLifecycleEvent.BeforeVeto} state for one pending
     * texture-atlas operation.
     *
     * <p>The consult runs on the calling thread before the operation is announced or applied. A
     * retained reason means a subscriber keeps the current atlas layout, so the caller returns
     * without publishing {@code Before}, {@code On} or {@code After}. An unbound broker, an
     * unsupported host version or a subscriber failure always allows the host operation.</p>
     *
     * @param operation the operation that is about to run
     * @param algorithmId the selected layout algorithm, empty when the operation selects none
     * @return the retained cancellation reason, or empty when the operation may proceed
     */
    public Optional<String> veto(
            final TextureAtlasLifecycleEvent.Operation operation, final Optional<String> algorithmId) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(algorithmId, "algorithmId");
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return Optional.empty();
        }
        try {
            return broker.publishRuntimeCancellableScoped(TextureAtlasLifecycleEvent.BeforeVeto.class, () -> {
                final TextureAtlasLifecycleEvent.BeforeVeto.Callback callback =
                        TextureAtlasLifecycleEvent.BeforeVeto.openCallback(operation, algorithmId);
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

    /**
     * Announces that one texture-atlas operation settled.
     *
     * @param operation the operation
     * @param succeeded whether succeeded is enabled
     * @param algorithmId the algorithm id
     */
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
