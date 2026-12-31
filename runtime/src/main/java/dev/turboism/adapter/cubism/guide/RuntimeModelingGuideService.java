package dev.turboism.adapter.cubism.guide;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.core.event.PluginEventOwnerKey;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.modeling.ModelingGuideLifecycleEvent;
import dev.turboism.sdk.cubism.guide.GuideId;
import dev.turboism.sdk.cubism.guide.ModelingGuide;
import dev.turboism.sdk.cubism.guide.ModelingGuideService;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.ui.host.EdtDispatch;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Plugin-facing facade over the verified native modeling-guide bridge. */
public final class RuntimeModelingGuideService
        implements ModelingGuideService, DeferredSemanticLifecycleScope.VetoGuarded {

    private static final String SNAPSHOT_LABEL = "modeling guide snapshot";
    private static final String ANGLE_LABEL = "modeling guide angle";

    /** Optional semantic operation lifecycle runner for admitted modeling guide writes. */
    @FunctionalInterface
    public interface SemanticLifecycleRunner {
        /**
         * Runs one admitted semantic operation and reports whether it succeeded.
         *
         * @param operation semantic operation identity
         * @param origin operation origin
         * @param subjectId optional subject identifier
         * @param admittedOutcome admitted write returning {@code true} on success
         * @return {@code true} when the operation succeeded
         */
        boolean run(
                CubismOperation operation,
                CubismOperationOrigin origin,
                Optional<String> subjectId,
                BooleanSupplier admittedOutcome);
    }

    /** Pluggable bridge operations for deterministic unit testing without native host bytecode. */
    interface BridgeOps {
        boolean isAvailable();

        List<ModelingGuide> currentGuides();

        boolean setGuideAngle(GuideId id, float normalizedAngle);

        void resetGuideAngles();

        void setDirectionConstraintEnabled(boolean enabled);

        boolean isDirectionConstraintEnabled();

        BridgeOps NATIVE = new BridgeOps() {
            @Override
            public boolean isAvailable() {
                return NativeModelingGuideBridge.installed();
            }

            @Override
            public List<ModelingGuide> currentGuides() {
                return EdtDispatch.call(SNAPSHOT_LABEL, NativeModelingGuideBridge::currentGuides);
            }

            @Override
            public boolean setGuideAngle(final GuideId id, final float normalizedAngle) {
                return EdtDispatch.call(
                        ANGLE_LABEL, () -> NativeModelingGuideBridge.setGuideAngle(id, normalizedAngle));
            }

            @Override
            public void resetGuideAngles() {
                EdtDispatch.call("modeling guide reset", () -> {
                    NativeModelingGuideBridge.resetGuideAngles();
                    return null;
                });
            }

            @Override
            public void setDirectionConstraintEnabled(final boolean enabled) {
                NativeModelingGuideBridge.setDirectionConstraintEnabled(enabled);
            }

            @Override
            public boolean isDirectionConstraintEnabled() {
                return NativeModelingGuideBridge.isDirectionConstraintEnabled();
            }
        };
    }

    private final RuntimeModelingGuideState state;
    private final RuntimeEventBroker eventBroker;
    private final PluginEventOwnerKey pluginEventOwner;
    private final ModelingGuideLifecycleEvents lifecycleEvents;
    private final SemanticLifecycleRunner semanticLifecycle;
    private final BridgeOps bridgeOps;

    /** Creates a facade bound to the shared runtime guide state. */
    public RuntimeModelingGuideService() {
        this(
                RuntimeModelingGuideState.shared(),
                null,
                null,
                ModelingGuideLifecycleEvents.disabled(),
                null,
                BridgeOps.NATIVE);
    }

    /**
     * Creates a plugin-scoped facade bound to the shared runtime guide state, routing
     * {@link #observe(Consumer)} directly to {@code pluginEventOwner}'s asynchronous broker
     * mailbox.
     *
     * @param eventBroker session runtime event broker owning {@code pluginEventOwner}
     * @param pluginEventOwner plugin event owner key
     */
    public RuntimeModelingGuideService(
            final RuntimeEventBroker eventBroker, final PluginEventOwnerKey pluginEventOwner) {
        this(
                RuntimeModelingGuideState.shared(),
                eventBroker,
                Objects.requireNonNull(pluginEventOwner, "pluginEventOwner"),
                ModelingGuideLifecycleEvents.disabled(),
                null,
                BridgeOps.NATIVE);
    }

    /**
     * Creates a facade bound to the shared runtime guide state, session lifecycle publisher, and
     * optional semantic operation runner.
     *
     * @param lifecycleEvents session-scoped lifecycle event publisher
     * @param semanticLifecycle optional semantic operation runner
     */
    public RuntimeModelingGuideService(
            final ModelingGuideLifecycleEvents lifecycleEvents, final SemanticLifecycleRunner semanticLifecycle) {
        this(RuntimeModelingGuideState.shared(), null, null, lifecycleEvents, semanticLifecycle, BridgeOps.NATIVE);
    }

    /**
     * Creates a plugin-scoped facade bound to the shared runtime guide state, owner-isolated
     * observer broker, session lifecycle publisher, and optional semantic operation runner.
     *
     * @param eventBroker session runtime event broker owning {@code pluginEventOwner}
     * @param pluginEventOwner plugin event owner key
     * @param lifecycleEvents session-scoped lifecycle event publisher
     * @param semanticLifecycle optional semantic operation runner
     */
    public RuntimeModelingGuideService(
            final RuntimeEventBroker eventBroker,
            final PluginEventOwnerKey pluginEventOwner,
            final ModelingGuideLifecycleEvents lifecycleEvents,
            final SemanticLifecycleRunner semanticLifecycle) {
        this(
                RuntimeModelingGuideState.shared(),
                eventBroker,
                Objects.requireNonNull(pluginEventOwner, "pluginEventOwner"),
                lifecycleEvents,
                semanticLifecycle,
                BridgeOps.NATIVE);
    }

    RuntimeModelingGuideService(final RuntimeModelingGuideState state) {
        this(state, null, null, ModelingGuideLifecycleEvents.disabled(), null, BridgeOps.NATIVE);
    }

    RuntimeModelingGuideService(
            final RuntimeModelingGuideState state,
            final RuntimeEventBroker eventBroker,
            final PluginEventOwnerKey pluginEventOwner) {
        this(state, eventBroker, pluginEventOwner, ModelingGuideLifecycleEvents.disabled(), null, BridgeOps.NATIVE);
    }

    RuntimeModelingGuideService(
            final RuntimeModelingGuideState state,
            final ModelingGuideLifecycleEvents lifecycleEvents,
            final SemanticLifecycleRunner semanticLifecycle,
            final BridgeOps bridgeOps) {
        this(state, null, null, lifecycleEvents, semanticLifecycle, bridgeOps);
    }

    RuntimeModelingGuideService(
            final RuntimeModelingGuideState state,
            final RuntimeEventBroker eventBroker,
            final PluginEventOwnerKey pluginEventOwner,
            final ModelingGuideLifecycleEvents lifecycleEvents,
            final SemanticLifecycleRunner semanticLifecycle,
            final BridgeOps bridgeOps) {
        this.state = Objects.requireNonNull(state, "state");
        this.eventBroker = eventBroker;
        this.pluginEventOwner = pluginEventOwner;
        this.lifecycleEvents = Objects.requireNonNull(lifecycleEvents, "lifecycleEvents");
        this.semanticLifecycle = semanticLifecycle;
        this.bridgeOps = Objects.requireNonNull(bridgeOps, "bridgeOps");
    }

    @Override
    public List<ModelingGuide> guides() {
        if (!isAvailable()) {
            return List.of();
        }
        try {
            return bridgeOps.currentGuides();
        } catch (RuntimeException failure) {
            return List.of();
        }
    }

    @Override
    public boolean setGuideAngle(final GuideId id, final float angleDegrees) {
        Objects.requireNonNull(id, "id");
        final float normalized = ModelingGuide.normalizeAngleDegrees(angleDegrees);
        if (!isAvailable()) {
            return false;
        }
        return executeVetoGuardedWrite(
                ModelingGuideLifecycleEvent.Operation.SET_ANGLE,
                Optional.of(id),
                Optional.of(normalized),
                Optional.empty(),
                Optional.empty(),
                Optional.of(id.value()),
                () -> {
                    try {
                        return bridgeOps.setGuideAngle(id, normalized);
                    } catch (RuntimeException failure) {
                        return false;
                    }
                },
                Boolean::booleanValue);
    }

    @Override
    public void resetGuideAngles() {
        if (!isAvailable()) {
            throw new UnsupportedOperationException("modelingGuideService service is not available");
        }
        executeVetoGuardedWrite(
                ModelingGuideLifecycleEvent.Operation.RESET_ANGLES,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                () -> {
                    try {
                        bridgeOps.resetGuideAngles();
                        return Boolean.TRUE;
                    } catch (RuntimeException failure) {
                        // Fail closed without surfacing a host-thread failure to plugin teardown.
                        return Boolean.FALSE;
                    }
                },
                Boolean::booleanValue);
    }

    @Override
    public void setDirectionConstraintEnabled(final boolean enabled) {
        if (!isAvailable()) {
            throw new UnsupportedOperationException("modelingGuideService service is not available");
        }
        executeVetoGuardedWrite(
                ModelingGuideLifecycleEvent.Operation.SET_DIRECTION_CONSTRAINT,
                Optional.empty(),
                Optional.empty(),
                Optional.of(enabled),
                Optional.empty(),
                Optional.empty(),
                () -> {
                    bridgeOps.setDirectionConstraintEnabled(enabled);
                    return Boolean.TRUE;
                },
                Boolean::booleanValue);
    }

    @Override
    public boolean isDirectionConstraintEnabled() {
        return isAvailable() && bridgeOps.isDirectionConstraintEnabled();
    }

    @Override
    public Registration observe(final Consumer<List<ModelingGuide>> listener) {
        Objects.requireNonNull(listener, "listener");
        if (pluginEventOwner != null) {
            if (eventBroker == null || state.attachedEventBroker() == eventBroker) {
                return state.observe(pluginEventOwner, listener);
            }
            return state.observe(eventBroker, pluginEventOwner, listener);
        }
        return state.observe(listener);
    }

    @Override
    public boolean isAvailable() {
        return bridgeOps.isAvailable();
    }

    private <T> T executeVetoGuardedWrite(
            final ModelingGuideLifecycleEvent.Operation operation,
            final Optional<GuideId> guideId,
            final Optional<Float> angleDegrees,
            final Optional<Boolean> directionConstraintEnabled,
            final Optional<String> detail,
            final Optional<String> semanticSubjectId,
            final Supplier<T> hostWrite,
            final Predicate<T> succeededPredicate) {
        if (lifecycleEvents.isActiveOnCurrentThread()) {
            return hostWrite.get();
        }
        final Supplier<T> guardedAction = () -> {
            final Optional<String> vetoReason =
                    lifecycleEvents.veto(operation, guideId, angleDegrees, directionConstraintEnabled, detail);
            if (vetoReason.isPresent()) {
                throw new LifecycleOperationVetoedException("modelingGuide." + operation.name(), vetoReason.get());
            }
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        lifecycleEvents.before(operation, guideId, angleDegrees, directionConstraintEnabled, detail);
                        boolean succeeded = false;
                        try {
                            final T result = lifecycleEvents.runWithinActiveScope(hostWrite);
                            succeeded = succeededPredicate.test(result);
                            if (succeeded) {
                                lifecycleEvents.on(
                                        operation, guideId, angleDegrees, directionConstraintEnabled, detail);
                            }
                            return result;
                        } finally {
                            lifecycleEvents.after(
                                    operation, guideId, angleDegrees, directionConstraintEnabled, detail, succeeded);
                        }
                    },
                    succeededPredicate);
        };
        if (semanticLifecycle != null) {
            return DeferredSemanticLifecycleScope.withDeferredSemantic(
                    admittedOutcome -> semanticLifecycle.run(
                            CubismOperation.UPDATE_MODELING_GUIDE,
                            CubismOperationOrigin.TURBOISM_API,
                            semanticSubjectId,
                            admittedOutcome),
                    guardedAction);
        }
        return guardedAction.get();
    }
}
