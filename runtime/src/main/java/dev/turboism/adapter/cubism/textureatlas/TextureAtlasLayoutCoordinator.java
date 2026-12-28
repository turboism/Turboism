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

    /**
     * Returns the lifecycle publisher this coordinator owns.
     *
     * <p>The native-entry dispatcher shares this instance, so one broker attachment serves the
     * automatic-layout phases, the apply phases and the synchronous native-entry veto.</p>
     *
     * @return the session texture-atlas lifecycle publisher, never {@code null}
     */
    public TextureAtlasLifecycleEvents lifecycleEvents() {
        return lifecycleEvents;
    }

    /**
     * Returns the synchronous veto the verified native automatic-layout entry consults before the
     * host packs the atlas.
     *
     * <p>The verified host hook publishes this predicate into its loader-neutral slot. A
     * {@code TextureAtlasLifecycleEvent.BeforeVeto} subscriber that cancels keeps the current UV
     * arrangement: the entry returns without laying out, so neither a plugin algorithm nor the
     * host's own packing runs. The entry reports {@code AUTO_LAYOUT} without an algorithm because
     * the host entry itself selects none; the layout dispatcher reports the selected algorithm
     * when a plugin algorithm is in play.</p>
     *
     * @return the native-entry veto, never {@code null}
     */
    public java.util.function.Predicate<Object> nativeLayoutVeto() {
        return ignored -> lifecycleEvents
                .veto(TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT, Optional.empty())
                .isPresent();
    }

    /**
     * Attaches the session broker used for runtime-owned texture-atlas observations.
     *
     * @param broker the broker
     */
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
        final TextureAtlasLayoutProvider incoming = Objects.requireNonNull(provider, "provider");
        final TextureAtlasLayoutProvider outgoing = this.provider;
        this.provider = incoming;
        if (outgoing != null && outgoing != incoming) {
            outgoing.onDeactivate();
        }
        if (attachedBroker != null) {
            incoming.attachEventBroker(attachedBroker);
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
        final TextureAtlasLayoutProvider outgoing = provider;
        provider = null;
        lastObservedState = null;
        generation++;
        if (outgoing != null) {
            outgoing.onDeactivate();
        }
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
        final VerifiedTextureAtlasLayoutProvider verifiedProvider =
                provider instanceof VerifiedTextureAtlasLayoutProvider verified ? verified : null;
        final Optional<VerifiedTextureAtlasLayoutProviderEngine.PreparedApply> prepared;
        final Optional<TextureAtlasAuthoringState> current;
        try {
            if (verifiedProvider != null) {
                prepared = Objects.requireNonNull(verifiedProvider.prepareApply(), "provider.prepareApply()");
                current = prepared.map(VerifiedTextureAtlasLayoutProviderEngine.PreparedApply::state);
            } else {
                prepared = Optional.empty();
                current = Objects.requireNonNull(provider.current(), "provider.current()");
            }
        } catch (Error error) {
            deactivateAfterProviderFailure();
            throw error;
        } catch (RuntimeException exception) {
            return failed(TextureAtlasLayoutFailureCode.PROVIDER_FAILED, "Texture atlas provider failed safely.");
        }
        if (current.isEmpty() || !samePlanningState(expected, current.orElseThrow())) {
            return failed(TextureAtlasLayoutFailureCode.TARGET_STALE, "The texture atlas target is stale.");
        }
        if (lifecycleEvents
                .veto(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, Optional.empty())
                .isPresent()) {
            return failed(
                    TextureAtlasLayoutFailureCode.VETOED,
                    "A subscriber locked the texture atlas layout for this invocation.");
        }
        lifecycleEvents.before(TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT, Optional.empty());
        try {
            final TextureAtlasLayoutProvider.ApplyOutcome outcome = verifiedProvider != null
                    ? Objects.requireNonNull(
                            verifiedProvider.applyPrepared(prepared.orElseThrow(), plan), "provider.applyPrepared()")
                    : Objects.requireNonNull(
                            provider.applyVerified(expected, current.orElseThrow(), plan), "provider.applyVerified()");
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
        final TextureAtlasLayoutProvider outgoing = provider;
        provider = null;
        lastObservedState = null;
        generation++;
        if (outgoing != null) {
            outgoing.onDeactivate();
        }
    }

    private void requireOpen() {
        if (closed) throw new IllegalStateException("Texture atlas coordinator is closed.");
    }

    @Override
    public synchronized void close() {
        if (closed) return;
        final TextureAtlasLayoutProvider outgoing = provider;
        provider = null;
        lastObservedState = null;
        lastObservedAtlasId = null;
        generation++;
        closed = true;
        if (outgoing != null) {
            outgoing.onDeactivate();
        }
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
