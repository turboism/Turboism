package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyResult;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutFailureCode;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import java.util.Objects;
import java.util.Optional;

/** Session-owned serial authority for texture-atlas authoring access. */
public final class TextureAtlasLayoutCoordinator implements AutoCloseable {

    private static final System.Logger LOG = System.getLogger(TextureAtlasLayoutCoordinator.class.getName());

    private final TextureAtlasLifecycleEvents lifecycleEvents = new TextureAtlasLifecycleEvents();
    private TextureAtlasLayoutProvider provider;
    private dev.turboism.core.event.RuntimeEventBroker attachedBroker;
    private long generation;
    private boolean connectedOnce;
    private TextureAtlasAuthoringState lastObservedState;
    private String lastObservedAtlasId;
    private boolean closed;

    /** Returns the session-scoped lifecycle event publisher owned by this coordinator. */
    public TextureAtlasLifecycleEvents lifecycleEvents() {
        return lifecycleEvents;
    }

    /** Evaluates {@link TextureAtlasLifecycleEvent.BeforeVeto} for native automatic layout. */
    public boolean vetoNativeAutoLayout() {
        return lifecycleEvents
                .beforeVeto(
                        TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT,
                        Optional.of(
                                dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSelection.NATIVE_ALGORITHM_ID))
                .isPresent();
    }

    /** Attaches the session broker used for runtime-owned texture-atlas observations. */
    public synchronized void attachEventBroker(final dev.turboism.core.event.RuntimeEventBroker broker) {
        lifecycleEvents.attachEventBroker(broker);
        attachedBroker = Objects.requireNonNull(broker, "broker");
        if (provider != null) {
            provider.attachEventBroker(attachedBroker);
        }
    }

    /**
     * Attaches the layout provider that subsequent reads and applies will target.
     *
     * <p>Bumps the generation, so any plan prepared against the previously connected provider
     * is thereafter rejected as stale rather than applied to the new one. Reconnecting over an
     * existing provider is allowed.
     *
     * <p>Host binding connects the provider before the session broker exists. Such a provider
     * receives the broker from the later {@link #attachEventBroker} call instead.
     *
     * @param provider the authoring provider to serve; must not be null
     * @throws NullPointerException if {@code provider} is null
     * @throws IllegalStateException if this coordinator has been closed
     */
    public synchronized void connect(final TextureAtlasLayoutProvider provider) {
        requireOpen();
        this.provider = Objects.requireNonNull(provider, "provider");
        if (attachedBroker != null) {
            provider.attachEventBroker(attachedBroker);
        }
        generation++;
        final boolean reinitialized = connectedOnce;
        connectedOnce = true;
        final Optional<String> atlasSubject = Optional.ofNullable(lastObservedAtlasId);
        lastObservedState = null;
        if (reinitialized) {
            lifecycleEvents.reinitializeTextureAtlas(atlasSubject);
        }
    }

    /**
     * Detaches the current provider, leaving the coordinator open but without a capability.
     *
     * <p>Bumps the generation so plans prepared against the detached provider can never be
     * applied. Applies attempted afterwards report
     * {@code TextureAtlasLayoutFailureCode.CAPABILITY_UNAVAILABLE} instead of throwing. A no-op
     * once closed.
     */
    public synchronized void deactivate() {
        if (closed) return;
        provider = null;
        lastObservedState = null;
        generation++;
    }

    synchronized Optional<Snapshot> current() {
        if (closed || provider == null) return Optional.empty();
        try {
            final Optional<TextureAtlasAuthoringState> state =
                    Objects.requireNonNull(provider.current(), "provider.current()");
            state.ifPresent(this::observeAtlasState);
            return state.map(value -> new Snapshot(generation, value));
        } catch (Error error) {
            deactivateAfterProviderFailure();
            throw error;
        } catch (RuntimeException exception) {
            LOG.log(System.Logger.Level.WARNING, "Texture atlas snapshot provider failed", exception);
            return Optional.empty();
        }
    }

    private void observeAtlasState(final TextureAtlasAuthoringState state) {
        final TextureAtlasAuthoringState previous = lastObservedState;
        lastObservedState = state;
        lastObservedAtlasId = state.atlasId();
        if (previous == null) {
            return;
        }
        final boolean sameModel = previous.documentId().equals(state.documentId())
                && previous.modelId().equals(state.modelId());
        if (sameModel && (!previous.atlasId().equals(state.atlasId()) || state.revision() < previous.revision())) {
            lifecycleEvents.reinitializeTextureAtlas(Optional.of(state.atlasId()));
        }
    }

    synchronized TextureAtlasLayoutApplyResult apply(
            final long expectedGeneration,
            final TextureAtlasAuthoringState expected,
            final TextureAtlasLayoutPlan plan) {
        if (closed) return failed(TextureAtlasLayoutFailureCode.RUNTIME_CLOSED, "Texture atlas runtime is closed.");
        if (provider == null) {
            return failed(
                    TextureAtlasLayoutFailureCode.CAPABILITY_UNAVAILABLE,
                    "Texture atlas layout capability is unavailable.");
        }
        if (generation != expectedGeneration) {
            return failed(TextureAtlasLayoutFailureCode.TARGET_STALE, "The texture atlas target is stale.");
        }
        final Optional<TextureAtlasAuthoringState> current;
        try {
            current = Objects.requireNonNull(provider.current(), "provider.current()");
        } catch (Error error) {
            deactivateAfterProviderFailure();
            throw error;
        } catch (RuntimeException exception) {
            return failed(TextureAtlasLayoutFailureCode.PROVIDER_FAILED, "Texture atlas provider failed safely.");
        }
        if (current.isEmpty() || !samePlanningState(expected, current.orElseThrow())) {
            return failed(TextureAtlasLayoutFailureCode.TARGET_STALE, "The texture atlas target is stale.");
        }
        final Optional<String> vetoReason =
                lifecycleEvents.beforeVeto(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, Optional.empty());
        if (vetoReason.isPresent()) {
            return failed(
                    TextureAtlasLayoutFailureCode.PROVIDER_REJECTED,
                    vetoReason.orElseThrow().isEmpty()
                            ? "Texture atlas layout apply was vetoed."
                            : vetoReason.orElseThrow());
        }
        lifecycleEvents.before(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, Optional.empty());
        try {
            final TextureAtlasLayoutProvider.ApplyOutcome outcome =
                    Objects.requireNonNull(provider.apply(current.orElseThrow(), plan), "provider.apply()");
            final TextureAtlasLayoutApplyResult result =
                    switch (outcome) {
                        case APPLIED -> TextureAtlasLayoutApplyResult.applied();
                        case NO_CHANGE -> TextureAtlasLayoutApplyResult.noChange();
                        case REJECTED ->
                            failed(
                                    TextureAtlasLayoutFailureCode.PROVIDER_REJECTED,
                                    "Texture atlas provider rejected the validated plan.");
                    };
            if (outcome != TextureAtlasLayoutProvider.ApplyOutcome.REJECTED) {
                lifecycleEvents.on(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT);
            }
            lifecycleEvents.after(
                    TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT,
                    result.status().isPresent(),
                    Optional.empty());
            return result;
        } catch (Error error) {
            lifecycleEvents.after(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, false, Optional.empty());
            deactivateAfterProviderFailure();
            throw error;
        } catch (RuntimeException exception) {
            lifecycleEvents.after(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, false, Optional.empty());
            return failed(TextureAtlasLayoutFailureCode.PROVIDER_FAILED, "Texture atlas provider failed safely.");
        }
    }

    /**
     * Whether a provider is currently attached: {@code false} before the first
     * {@link #connect}, after {@link #deactivate}, after a provider failure, and
     * once closed.
     */
    synchronized boolean hasProvider() {
        return !closed && provider != null;
    }

    synchronized long generation() {
        return generation;
    }

    synchronized boolean isClosed() {
        return closed;
    }

    private boolean samePlanningState(
            final TextureAtlasAuthoringState expected, final TextureAtlasAuthoringState current) {
        return expected.equals(current);
    }

    private void deactivateAfterProviderFailure() {
        provider = null;
        lastObservedState = null;
        generation++;
    }

    private void requireOpen() {
        if (closed) throw new IllegalStateException("Texture atlas coordinator is closed.");
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        provider = null;
        lastObservedState = null;
        lastObservedAtlasId = null;
        generation++;
        closed = true;
    }

    private static TextureAtlasLayoutApplyResult failed(
            final TextureAtlasLayoutFailureCode code, final String message) {
        return TextureAtlasLayoutApplyResult.failed(code, message);
    }

    record Snapshot(long generation, TextureAtlasAuthoringState state) {
        Snapshot {
            state = Objects.requireNonNull(state, "state");
        }
    }
}
