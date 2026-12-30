package dev.turboism.adapter.cubism.editor.physics;

import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.ADD_SOURCE;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_GRAVITY;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SETTING_FPS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_SOURCES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.GET_WIND;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.SETUP;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.SET_SETTING_FPS;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.UPDATE_MODEL_INSTANCES;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.asList;
import static dev.turboism.adapter.cubism.editor.physics.NativePhysicsSimulatorBridge.invoke;

import dev.turboism.adapter.cubism.editor.host.EditorHostThread;
import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * Unified write coordinator for native model physics-settings mutations.
 *
 * <p>Encapsulates the full four-phase {@link PhysicsSettingsLifecycleEvent} sequence
 * ({@code BeforeVeto} -> {@code Before} -> mutation -> {@code On} -> {@code After(succeeded)})
 * across both {@link NativePhysicsBridge#replace} and the {@code PhysicsSimulatorService}
 * model-physics write entry points. When a caller installs a deferred semantic scope via
 * {@link DeferredSemanticLifecycleScope#withDeferredSemantic}, the wrapper is entered only after
 * {@code BeforeVeto} admits the operation, ensuring a vetoed write emits zero derived semantic
 * lifecycle phases.</p>
 */
public final class PhysicsSettingsWriteCoordinator {

    private static final String CLEAR_SOURCE = "clearSource";
    private static final String SET_GRAVITY = "setGravity";
    private static final String SET_WIND = "setWind";

    private PhysicsSettingsWriteCoordinator() {}

    /**
     * Internal marker for {@link dev.turboism.sdk.cubism.physics.PhysicsSimulatorService}
     * delegates whose model-physics writes route through {@link #execute} and therefore support
     * deferred semantic wrapping via {@link DeferredSemanticLifecycleScope}.
     */
    public interface VetoGuardedPhysicsSimulator extends DeferredSemanticLifecycleScope.VetoGuarded {}

    /**
     * Executes one model physics-settings write through the unified lifecycle coordinator where
     * normal completion confirms the write.
     *
     * @param <T> return type of the write action
     * @param lifecycleEvents event publisher, or {@code null} when unbound (treated as a no-op)
     * @param operation typed physics-settings operation kind
     * @param modelIdentity logical model identity string
     * @param groupCount target physics group count ({@code >= 0})
     * @param settingFps target physics calculation FPS ({@code >= 0})
     * @param action mutation action executed only if {@code BeforeVeto} admits the write
     * @return the result returned by {@code action}
     * @throws IllegalArgumentException if {@code groupCount < 0} or {@code settingFps < 0}
     * @throws IllegalStateException if a {@code BeforeVeto} subscriber cancels the write
     */
    static <T> T execute(
            final PhysicsSettingsLifecycleEvents lifecycleEvents,
            final PhysicsSettingsLifecycleEvent.Operation operation,
            final String modelIdentity,
            final int groupCount,
            final int settingFps,
            final Supplier<T> action) {
        return execute(lifecycleEvents, operation, modelIdentity, groupCount, settingFps, action, ignored -> true);
    }

    /**
     * Executes one model physics-settings write through the unified lifecycle coordinator,
     * emitting {@code On} and {@code After(succeeded=true)} only when {@code reachedResult}
     * confirms the outcome.
     *
     * @param <T> return type of the write action
     * @param lifecycleEvents event publisher, or {@code null} when unbound (treated as a no-op)
     * @param operation typed physics-settings operation kind
     * @param modelIdentity logical model identity string
     * @param groupCount target physics group count ({@code >= 0})
     * @param settingFps target physics calculation FPS ({@code >= 0})
     * @param action mutation action executed only if {@code BeforeVeto} admits the write
     * @param reachedResult predicate deciding whether the returned result confirms a real write
     * @return the result returned by {@code action}
     * @throws IllegalArgumentException if {@code groupCount < 0} or {@code settingFps < 0}
     * @throws IllegalStateException if a {@code BeforeVeto} subscriber cancels the write
     */
    static <T> T execute(
            final PhysicsSettingsLifecycleEvents lifecycleEvents,
            final PhysicsSettingsLifecycleEvent.Operation operation,
            final String modelIdentity,
            final int groupCount,
            final int settingFps,
            final Supplier<T> action,
            final Predicate<T> reachedResult) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(modelIdentity, "modelIdentity");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(reachedResult, "reachedResult");
        if (groupCount < 0) {
            throw new IllegalArgumentException("groupCount must be >= 0: " + groupCount);
        }
        if (settingFps < 0) {
            throw new IllegalArgumentException("settingFps must be >= 0: " + settingFps);
        }
        final PhysicsSettingsLifecycleEvents events =
                lifecycleEvents != null ? lifecycleEvents : new PhysicsSettingsLifecycleEvents();

        final Optional<String> vetoReason = events.veto(operation, modelIdentity, groupCount, settingFps);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException(vetoMessage(operation, vetoReason.orElseThrow()));
        }

        final boolean[] confirmed = {false};
        final Supplier<T> admittedExecution = () -> {
            events.before(operation, modelIdentity, groupCount, settingFps);
            boolean succeeded = false;
            try {
                final T result = action.get();
                succeeded = reachedResult.test(result);
                confirmed[0] = succeeded;
                if (succeeded) {
                    events.on(operation, modelIdentity, groupCount, settingFps);
                }
                return result;
            } finally {
                events.after(operation, modelIdentity, groupCount, settingFps, succeeded);
            }
        };
        return DeferredSemanticLifecycleScope.enterIfPresent(admittedExecution, ignored -> confirmed[0]);
    }

    /**
     * Executes one asynchronous model physics-settings write through the unified lifecycle
     * coordinator, consulting {@code BeforeVeto} synchronously before entering the deferred
     * semantic scope and publishing {@code On}/{@code After} upon stage completion.
     *
     * @param <T> result type produced by the returned stage
     * @param lifecycleEvents event publisher, or {@code null} when unbound (treated as a no-op)
     * @param operation typed physics-settings operation kind
     * @param modelIdentity logical model identity string
     * @param groupCount target physics group count ({@code >= 0})
     * @param settingFps target physics calculation FPS ({@code >= 0})
     * @param action asynchronous write action initiated only if {@code BeforeVeto} admits the write
     * @param reachedResult predicate deciding whether the completed result confirms a real write
     * @return a completion stage completing with the underlying stage's outcome
     * @throws IllegalArgumentException if {@code groupCount < 0} or {@code settingFps < 0}
     * @throws IllegalStateException if a {@code BeforeVeto} subscriber cancels the write
     */
    static <T> CompletionStage<T> executeAsync(
            final PhysicsSettingsLifecycleEvents lifecycleEvents,
            final PhysicsSettingsLifecycleEvent.Operation operation,
            final String modelIdentity,
            final int groupCount,
            final int settingFps,
            final Supplier<? extends CompletionStage<T>> action,
            final Predicate<T> reachedResult) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(modelIdentity, "modelIdentity");
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(reachedResult, "reachedResult");
        if (groupCount < 0) {
            throw new IllegalArgumentException("groupCount must be >= 0: " + groupCount);
        }
        if (settingFps < 0) {
            throw new IllegalArgumentException("settingFps must be >= 0: " + settingFps);
        }
        final PhysicsSettingsLifecycleEvents events =
                lifecycleEvents != null ? lifecycleEvents : new PhysicsSettingsLifecycleEvents();

        final Optional<String> vetoReason = events.veto(operation, modelIdentity, groupCount, settingFps);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException(vetoMessage(operation, vetoReason.orElseThrow()));
        }

        final Supplier<CompletionStage<T>> admittedExecution = () -> {
            events.before(operation, modelIdentity, groupCount, settingFps);
            final CompletionStage<T> stage;
            try {
                stage = Objects.requireNonNull(action.get(), "stage");
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                events.after(operation, modelIdentity, groupCount, settingFps, false);
                throw failure;
            }
            final CompletableFuture<T> upstream = stage.toCompletableFuture();
            final CompletableFuture<T> wrapped = new CompletableFuture<>();
            upstream.whenComplete((result, failure) -> {
                final boolean succeeded = failure == null && reachedResult.test(result);
                try {
                    if (succeeded) {
                        events.on(operation, modelIdentity, groupCount, settingFps);
                    }
                } finally {
                    events.after(operation, modelIdentity, groupCount, settingFps, succeeded);
                }
                if (failure != null) {
                    wrapped.completeExceptionally(failure);
                } else {
                    wrapped.complete(result);
                }
            });
            wrapped.whenComplete((ignored, failure) -> {
                if (wrapped.isCancelled()) {
                    upstream.cancel(false);
                }
            });
            return wrapped;
        };
        return DeferredSemanticLifecycleScope.enterAsyncIfPresent(admittedExecution, reachedResult);
    }

    /** Captures a pre-veto snapshot of the active model and current physics settings spec on the host thread. */
    static TargetSnapshot snapshotCurrentSpec(final String operationLabel, final PhysicsAuthoringRuntime authoring) {
        return EditorHostThread.dispatch(operationLabel, () -> {
            final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
            final Object settingsSet = context.settingsSet();
            if (settingsSet == null) {
                throw new UnsupportedOperationException(NativePhysicsSimulatorBridge.UNAVAILABLE);
            }
            final String modelIdentity = NativePhysicsSimulatorBridge.resolveModelIdentity();
            authoring.requireCurrentModel(modelIdentity, context.model());
            final int groupCount = asList(invoke(settingsSet, GET_SOURCES)).size();
            final int settingFps = NativePhysicsSimulationEngine.effectiveFps(settingsSet, 0);
            return new TargetSnapshot(modelIdentity, context.model(), settingsSet, groupCount, settingFps);
        });
    }

    /**
     * Snapshots the current physics settings spec, executes the write through {@link #execute},
     * and revalidates the target model inside the host-thread mutation dispatch.
     */
    static <T> T executeOnCurrentSpec(
            final String operationLabel,
            final PhysicsSettingsLifecycleEvent.Operation operation,
            final Function<NativePhysicsSimulatorBridge.HostContext, T> mutation,
            final Predicate<T> reachedResult) {
        final PhysicsAuthoringRuntime authoring = NativePhysicsSimulatorBridge.requireAuthoringRuntime();
        final TargetSnapshot snapshot = snapshotCurrentSpec(operationLabel, authoring);
        return execute(
                NativePhysicsSimulatorBridge.lifecycleEvents(),
                operation,
                snapshot.modelIdentity(),
                snapshot.groupCount(),
                snapshot.settingFps(),
                () -> EditorHostThread.dispatch(operationLabel, () -> {
                    final NativePhysicsSimulatorBridge.HostContext context = NativePhysicsSimulatorBridge.hostContext();
                    revalidateTargetModel(authoring, snapshot, context);
                    return mutation.apply(context);
                }),
                reachedResult);
    }

    /**
     * Revalidates inside the mutation host-thread dispatch that the active model, settings set,
     * and model identity have not changed since the pre-veto snapshot was taken.
     */
    static void revalidateTargetModel(
            final PhysicsAuthoringRuntime authoring,
            final TargetSnapshot snapshot,
            final NativePhysicsSimulatorBridge.HostContext context) {
        Objects.requireNonNull(authoring, "authoring");
        revalidateTargetModel(authoring::requireCurrentModel, snapshot, context);
    }

    static void revalidateTargetModel(
            final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
            final TargetSnapshot snapshot,
            final NativePhysicsSimulatorBridge.HostContext context) {
        Objects.requireNonNull(snapshot, "snapshot");
        Objects.requireNonNull(context, "context");
        if (context.model() != snapshot.model() || context.settingsSet() != snapshot.settingsSet()) {
            throw new IllegalStateException("Active model changed between physics snapshot and mutation.");
        }
        final String currentIdentity = NativePhysicsSimulatorBridge.resolveModelIdentity();
        if (!Objects.equals(currentIdentity, snapshot.modelIdentity())) {
            throw new IllegalStateException("Active model identity changed between physics snapshot and mutation.");
        }
        if (modelGuard != null) {
            modelGuard.requireCurrent(snapshot.modelIdentity(), snapshot.model());
        }
    }

    /** Captures a shallow snapshot of a native {@code CPhysicsSettingsSourceSet} for compensation. */
    static SettingsBackup captureSettingsBackup(final Object settingsSet) {
        final Object gravity = invoke(settingsSet, GET_GRAVITY);
        final Object wind = invoke(settingsSet, GET_WIND);
        final Object rawFps = invoke(settingsSet, GET_SETTING_FPS);
        final Integer fps = rawFps instanceof Integer value ? value : null;
        final List<Object> sources = new ArrayList<>(asList(invoke(settingsSet, GET_SOURCES)));
        return new SettingsBackup(gravity, wind, fps, List.copyOf(sources));
    }

    /** Restores a previously captured {@link SettingsBackup} and refreshes the live model instances. */
    static void restoreSettingsBackup(
            final NativePhysicsSimulatorBridge.HostContext context, final SettingsBackup backup) {
        final Object settingsSet = context.settingsSet();
        if (backup.gravity() != null) {
            invoke(settingsSet, SET_GRAVITY, backup.gravity());
        } else if (invoke(settingsSet, GET_GRAVITY) != null) {
            invoke(settingsSet, SET_GRAVITY, new Object[] {null});
        }
        if (backup.wind() != null) {
            invoke(settingsSet, SET_WIND, backup.wind());
        } else if (invoke(settingsSet, GET_WIND) != null) {
            invoke(settingsSet, SET_WIND, new Object[] {null});
        }
        if (backup.fps() != null) {
            invoke(settingsSet, SET_SETTING_FPS, backup.fps());
        } else if (invoke(settingsSet, GET_SETTING_FPS) != null) {
            invoke(settingsSet, SET_SETTING_FPS, new Object[] {null});
        }
        invoke(settingsSet, CLEAR_SOURCE);
        int index = 0;
        for (final Object rawSource : backup.sources()) {
            invoke(settingsSet, ADD_SOURCE, rawSource, Integer.valueOf(index++));
        }
        refreshPhysics(context);
    }

    /** Verifies that a native {@code CPhysicsSettingsSourceSet} matches its captured backup. */
    static boolean verifySettingsBackup(final Object settingsSet, final SettingsBackup backup) {
        final Object currentGravity = invoke(settingsSet, GET_GRAVITY);
        final Object currentWind = invoke(settingsSet, GET_WIND);
        final Object rawFps = invoke(settingsSet, GET_SETTING_FPS);
        final Integer currentFps = rawFps instanceof Integer value ? value : null;
        final List<?> currentSources = asList(invoke(settingsSet, GET_SOURCES));
        if (!Objects.equals(currentGravity, backup.gravity())
                || !Objects.equals(currentWind, backup.wind())
                || !Objects.equals(currentFps, backup.fps())
                || currentSources.size() != backup.sources().size()) {
            return false;
        }
        for (int index = 0; index < currentSources.size(); index++) {
            if (currentSources.get(index) != backup.sources().get(index)) {
                return false;
            }
        }
        return true;
    }

    /** Rebuilds physics evaluation state and pushes the updated settings to live model instances. */
    static void refreshPhysics(final NativePhysicsSimulatorBridge.HostContext context) {
        invoke(context.settingsSet(), SETUP, context.source());
        invoke(context.source(), UPDATE_MODEL_INSTANCES);
        NativePhysicsWindowController.refreshOpenPhysicsPanel();
    }

    /** Shallow snapshot of a native {@code CPhysicsSettingsSourceSet}. */
    record SettingsBackup(Object gravity, Object wind, Integer fps, List<Object> sources) {}

    /** Pre-veto snapshot of the active model and target physics spec used to revalidate mutation dispatch. */
    record TargetSnapshot(String modelIdentity, Object model, Object settingsSet, int groupCount, int settingFps) {}

    private static String vetoMessage(final PhysicsSettingsLifecycleEvent.Operation operation, final String reason) {
        if (operation == PhysicsSettingsLifecycleEvent.Operation.REPLACE) {
            return "Physics settings replacement was vetoed: " + reason;
        }
        return "Physics settings operation " + operation.name() + " was vetoed: " + reason;
    }
}
