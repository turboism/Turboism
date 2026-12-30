package dev.turboism.adapter.cubism.warpalt;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.LifecycleOperationVetoedException;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.modeling.ArtMeshMirrorLifecycleEvent;
import dev.turboism.sdk.cubism.mesh.ArtMeshMirrorService;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/** Session policy for ArtMesh mirroring, independent of Warp Deformer participation. */
public final class RuntimeArtMeshMirrorService
        implements ArtMeshMirrorService, DeferredSemanticLifecycleScope.VetoGuarded {

    /** Optional semantic operation lifecycle runner for admitted ArtMesh mirror writes. */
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

    /** Pluggable bridge operations for deterministic unit testing. */
    interface BridgeOps {
        void setMode(int mode);

        boolean isEnabled();

        void resetAxes();

        boolean nativeMirrorActive();

        BridgeOps NATIVE = new BridgeOps() {
            @Override
            public void setMode(final int mode) {
                NativeArtMeshSymmetryBridge.setMode(mode);
            }

            @Override
            public boolean isEnabled() {
                return NativeArtMeshSymmetryBridge.isEnabled();
            }

            @Override
            public void resetAxes() {
                NativeArtMeshSymmetryBridge.resetAxes();
            }

            @Override
            public boolean nativeMirrorActive() {
                return NativeWarpAltMirrorBridge.active();
            }
        };
    }

    private final AtomicInteger participants;
    private final ArtMeshMirrorLifecycleEvents lifecycleEvents;
    private final SemanticLifecycleRunner semanticLifecycle;
    private final BridgeOps bridgeOps;

    /** Creates a standalone ArtMesh mirror service without a session event broker. */
    public RuntimeArtMeshMirrorService() {
        this(new AtomicInteger(), ArtMeshMirrorLifecycleEvents.disabled(), null, BridgeOps.NATIVE);
    }

    /**
     * Creates a session-scoped ArtMesh mirror service sharing participant state with {@code shared}.
     *
     * @param shared shared base service whose participant counter is reused
     * @param lifecycleEvents session-scoped lifecycle event publisher
     * @param semanticLifecycle optional semantic operation runner
     * @return a session-bound service sharing participant state
     */
    public static RuntimeArtMeshMirrorService forSession(
            final RuntimeArtMeshMirrorService shared,
            final ArtMeshMirrorLifecycleEvents lifecycleEvents,
            final SemanticLifecycleRunner semanticLifecycle) {
        Objects.requireNonNull(shared, "shared");
        return new RuntimeArtMeshMirrorService(
                shared.participants, lifecycleEvents, semanticLifecycle, BridgeOps.NATIVE);
    }

    RuntimeArtMeshMirrorService(
            final AtomicInteger participants,
            final ArtMeshMirrorLifecycleEvents lifecycleEvents,
            final SemanticLifecycleRunner semanticLifecycle,
            final BridgeOps bridgeOps) {
        this.participants = Objects.requireNonNull(participants, "participants");
        this.lifecycleEvents = Objects.requireNonNull(lifecycleEvents, "lifecycleEvents");
        this.semanticLifecycle = semanticLifecycle;
        this.bridgeOps = Objects.requireNonNull(bridgeOps, "bridgeOps");
    }

    @Override
    public Registration participate() {
        participants.incrementAndGet();
        return new Registration() {
            private boolean closed;

            @Override
            public synchronized void close() {
                if (closed) return;
                closed = true;
                if (participants.updateAndGet(count -> Math.max(0, count - 1)) == 0) {
                    try {
                        setEnabled(false);
                    } catch (final LifecycleOperationVetoedException ignored) {
                        // Teardown must not abort Registration.close() when a subscriber vetoes auto-disable.
                    }
                }
            }
        };
    }

    @Override
    public void setEnabled(final boolean enabled) {
        executeVetoGuardedWrite(
                ArtMeshMirrorLifecycleEvent.Operation.SET_ENABLED, Optional.of(enabled), Optional.empty(), () -> {
                    bridgeOps.setMode(enabled ? 2 : 0);
                    return Boolean.TRUE;
                });
    }

    @Override
    public boolean isEnabled() {
        return bridgeOps.isEnabled();
    }

    @Override
    public void resetAxis() {
        executeVetoGuardedWrite(
                ArtMeshMirrorLifecycleEvent.Operation.RESET_AXIS, Optional.empty(), Optional.empty(), () -> {
                    bridgeOps.resetAxes();
                    return Boolean.TRUE;
                });
    }

    @Override
    public boolean nativeMirrorActive() {
        return bridgeOps.nativeMirrorActive();
    }

    boolean hasParticipants() {
        return participants.get() > 0;
    }

    void resetSession() {
        participants.set(0);
        NativeArtMeshSymmetryBridge.reset();
    }

    private void executeVetoGuardedWrite(
            final ArtMeshMirrorLifecycleEvent.Operation operation,
            final Optional<Boolean> targetEnabled,
            final Optional<String> detail,
            final Supplier<Boolean> hostWrite) {
        if (lifecycleEvents.isActiveOnCurrentThread()) {
            final Boolean unused = hostWrite.get();
            return;
        }
        final Supplier<Boolean> guardedAction = () -> {
            final Optional<String> vetoReason = lifecycleEvents.veto(operation, targetEnabled, detail);
            if (vetoReason.isPresent()) {
                throw new LifecycleOperationVetoedException("artMeshMirror." + operation.name(), vetoReason.get());
            }
            return DeferredSemanticLifecycleScope.enterIfPresent(
                    () -> {
                        lifecycleEvents.before(operation, targetEnabled, detail);
                        boolean succeeded = false;
                        try {
                            final boolean result = Boolean.TRUE.equals(lifecycleEvents.runWithinActiveScope(hostWrite));
                            succeeded = result;
                            if (succeeded) {
                                lifecycleEvents.on(operation, targetEnabled, detail);
                            }
                            return succeeded;
                        } finally {
                            lifecycleEvents.after(operation, targetEnabled, detail, succeeded);
                        }
                    },
                    Boolean::booleanValue);
        };
        if (semanticLifecycle != null) {
            final Boolean unused = DeferredSemanticLifecycleScope.withDeferredSemantic(
                    admittedOutcome -> semanticLifecycle.run(
                            CubismOperation.UPDATE_ART_MESH_MIRROR,
                            CubismOperationOrigin.TURBOISM_API,
                            Optional.empty(),
                            admittedOutcome),
                    guardedAction);
            return;
        }
        final Boolean unused = guardedAction.get();
    }
}
