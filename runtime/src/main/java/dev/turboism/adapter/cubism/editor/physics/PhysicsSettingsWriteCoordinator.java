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

import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * Unified write coordinator for native model physics-settings mutations.
 *
 * <p>Encapsulates the full four-phase {@link PhysicsSettingsLifecycleEvent} sequence
 * ({@code BeforeVeto} -> {@code Before} -> mutation -> {@code On} -> {@code After(succeeded)})
 * across both {@link NativePhysicsBridge#replace} and the {@code PhysicsSimulatorService}
 * model-physics write entry points. When a caller installs a deferred semantic wrapper via
 * {@link #withDeferredSemanticWrapper}, the wrapper is entered only after {@code BeforeVeto}
 * admits the operation, ensuring a vetoed write emits zero derived semantic lifecycle phases.</p>
 */
public final class PhysicsSettingsWriteCoordinator {

    private static final String CLEAR_SOURCE = "clearSource";
    private static final String SET_GRAVITY = "setGravity";
    private static final String SET_WIND = "setWind";

    private static final ThreadLocal<DeferredSemanticScope> DEFERRED_SEMANTIC_SCOPE = new ThreadLocal<>();

    private PhysicsSettingsWriteCoordinator() {}

    /**
     * Internal marker for {@link dev.turboism.sdk.cubism.physics.PhysicsSimulatorService}
     * delegates whose model-physics writes route through {@link #execute} and therefore support
     * deferred semantic wrapping via {@link #withDeferredSemanticWrapper}.
     */
    public interface VetoGuardedPhysicsSimulator {}

    /**
     * Installs a deferred semantic wrapper for the current thread so that
     * {@link #execute} enters it only after {@code PhysicsSettingsLifecycleEvent.BeforeVeto}
     * admits the operation.
     *
     * @param <T> return type of the physics write
     * @param wrapper operator that wraps the admitted execution supplier (for example with
     *     {@code SemanticOperationLifecycleCoordinator.runWithOutcome})
     * @param action physics write entry point that will invoke {@link #execute}
     * @return the result returned by {@code action}
     */
    public static <T> T withDeferredSemanticWrapper(
            final Function<Supplier<Object>, Object> wrapper, final Supplier<T> action) {
        Objects.requireNonNull(wrapper, "wrapper");
        Objects.requireNonNull(action, "action");
        final DeferredSemanticScope previous = DEFERRED_SEMANTIC_SCOPE.get();
        DEFERRED_SEMANTIC_SCOPE.set(new DeferredSemanticScope(wrapper));
        try {
            return action.get();
        } finally {
            if (previous == null) {
                DEFERRED_SEMANTIC_SCOPE.remove();
            } else {
                DEFERRED_SEMANTIC_SCOPE.set(previous);
            }
        }
    }

    /**
     * Executes one model physics-settings write through the unified lifecycle coordinator.
     *
     * @param <T> return type of the write action
     * @param lifecycleEvents event publisher, or {@code null} when unbound (treated as a no-op)
     * @param operation typed physics-settings operation kind
     * @param modelIdentity logical model identity string
     * @param groupCount target physics group count ({@code >= 0})
     * @param settingFps target physics calculation FPS ({@code >= 0})
     * @param action mutation action executed only if {@code BeforeVeto} admits the write
     * @return the result returned by {@code action}
     * @throws IllegalStateException if a {@code BeforeVeto} subscriber cancels the write
     */
    static <T> T execute(
            final PhysicsSettingsLifecycleEvents lifecycleEvents,
            final PhysicsSettingsLifecycleEvent.Operation operation,
            final String modelIdentity,
            final int groupCount,
            final int settingFps,
            final Supplier<T> action) {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(modelIdentity, "modelIdentity");
        Objects.requireNonNull(action, "action");
        final PhysicsSettingsLifecycleEvents events =
                lifecycleEvents != null ? lifecycleEvents : new PhysicsSettingsLifecycleEvents();
        final int safeGroupCount = Math.max(0, groupCount);
        final int safeSettingFps = Math.max(0, settingFps);

        final Optional<String> vetoReason = events.veto(operation, modelIdentity, safeGroupCount, safeSettingFps);
        if (vetoReason.isPresent()) {
            throw new IllegalStateException(vetoMessage(operation, vetoReason.orElseThrow()));
        }

        final DeferredSemanticScope scope = claimDeferredSemanticScope();
        final Supplier<T> admittedExecution = () -> {
            events.before(operation, modelIdentity, safeGroupCount, safeSettingFps);
            boolean succeeded = false;
            try {
                final T result = action.get();
                succeeded = true;
                events.on(operation, modelIdentity, safeGroupCount, safeSettingFps);
                return result;
            } finally {
                events.after(operation, modelIdentity, safeGroupCount, safeSettingFps, succeeded);
            }
        };
        if (scope != null) {
            final AtomicReference<T> resultRef = new AtomicReference<>();
            scope.wrap(() -> {
                final T result = admittedExecution.get();
                resultRef.set(result);
                return result;
            });
            return resultRef.get();
        }
        return admittedExecution.get();
    }

    /**
     * Executes a void model physics-settings write through the unified lifecycle coordinator.
     */
    static void executeVoid(
            final PhysicsSettingsLifecycleEvents lifecycleEvents,
            final PhysicsSettingsLifecycleEvent.Operation operation,
            final String modelIdentity,
            final int groupCount,
            final int settingFps,
            final Runnable action) {
        Objects.requireNonNull(action, "action");
        execute(lifecycleEvents, operation, modelIdentity, groupCount, settingFps, () -> {
            action.run();
            return null;
        });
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
        }
        if (backup.wind() != null) {
            invoke(settingsSet, SET_WIND, backup.wind());
        }
        if (backup.fps() != null) {
            invoke(settingsSet, SET_SETTING_FPS, backup.fps());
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
        final Object rawFps = invoke(settingsSet, GET_SETTING_FPS);
        final Integer currentFps = rawFps instanceof Integer value ? value : null;
        final List<?> currentSources = asList(invoke(settingsSet, GET_SOURCES));
        if (!Objects.equals(currentFps, backup.fps())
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
    }

    /** Shallow snapshot of a native {@code CPhysicsSettingsSourceSet}. */
    record SettingsBackup(Object gravity, Object wind, Integer fps, List<Object> sources) {}

    private static DeferredSemanticScope claimDeferredSemanticScope() {
        final DeferredSemanticScope scope = DEFERRED_SEMANTIC_SCOPE.get();
        if (scope == null || !scope.claim()) {
            return null;
        }
        return scope;
    }

    private static String vetoMessage(final PhysicsSettingsLifecycleEvent.Operation operation, final String reason) {
        if (operation == PhysicsSettingsLifecycleEvent.Operation.REPLACE) {
            return "Physics settings replacement was vetoed: " + reason;
        }
        return "Physics settings operation " + operation.name() + " was vetoed: " + reason;
    }

    private static final class DeferredSemanticScope {
        private final Function<Supplier<Object>, Object> wrapper;
        private boolean claimed;

        private DeferredSemanticScope(final Function<Supplier<Object>, Object> wrapper) {
            this.wrapper = wrapper;
        }

        private boolean claim() {
            if (claimed) {
                return false;
            }
            claimed = true;
            return true;
        }

        private void wrap(final Supplier<Object> action) {
            final Object unused = wrapper.apply(action);
            if (unused == null) {
                return;
            }
        }
    }
}
