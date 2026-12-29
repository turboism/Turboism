package dev.turboism.ui.overlay;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;

/**
 * Loader-neutral {@link System#getProperties()} bridge for the canvas overlay scene-update,
 * pointer-action, and key-cancel hooks.
 *
 * <p>Transformed host bytecode never references {@code dev/turboism/**} classes; it reads
 * JDK-only functional interfaces ({@link BiConsumer}, {@link BiPredicate}, {@link Consumer})
 * from {@link System#getProperties()}. Missing, replaced, malformed, or throwing callbacks
 * fail open inside the transformed host methods.</p>
 */
public final class NativeCanvasOverlayBridge {

    /** Property key for the scene-update callback {@code BiConsumer(modelingView, glContext)}. */
    public static final String UPDATE_SCENE_PROPERTY = "turboism.canvas-overlay.update-scene";

    /** Property key for the pointer-action callback {@code BiPredicate(actionManager, actionPack)}. */
    public static final String MOUSE_ACTION_PROPERTY = "turboism.canvas-overlay.mouse-action";

    /** Property key for the key-pressed callback {@code BiPredicate(modelingView, actionPack)}. */
    public static final String KEY_PRESSED_PROPERTY = "turboism.canvas-overlay.key-pressed";

    /** Property key for the failure-reporting callback {@code Consumer(throwable)}. */
    public static final String FAILURE_PROPERTY = "turboism.canvas-overlay.failure";

    private static final long FAILURE_REPORT_INTERVAL_NANOS = 30_000_000_000L;
    private static final AtomicReference<Handler> HANDLER = new AtomicReference<>();
    private static final AtomicLong NEXT_GENERATION = new AtomicLong();
    private static final AtomicLong ACTIVE_GENERATION = new AtomicLong();
    private static final AtomicLong LAST_FAILURE_REPORT = new AtomicLong(Long.MIN_VALUE);

    private static final BiConsumer<Object, Object> STABLE_UPDATE_SCENE = (modelingView, glContext) -> {
        final Handler active = HANDLER.get();
        if (active != null && ACTIVE_GENERATION.get() != 0L) {
            active.onUpdateScene(modelingView, glContext);
        }
    };

    private static final BiPredicate<Object, Object> STABLE_MOUSE_ACTION = (actionManager, actionPack) -> {
        final Handler active = HANDLER.get();
        return active != null && ACTIVE_GENERATION.get() != 0L && active.onMouseAction(actionManager, actionPack);
    };

    private static final BiPredicate<Object, Object> STABLE_KEY_PRESSED = (modelingView, actionPack) -> {
        final Handler active = HANDLER.get();
        return active != null && ACTIVE_GENERATION.get() != 0L && active.onKeyPressed(modelingView, actionPack);
    };

    private static final Consumer<Object> STABLE_FAILURE = NativeCanvasOverlayBridge::reportFailure;

    private NativeCanvasOverlayBridge() {}

    /**
     * Installs stable hook-scoped dispatcher slots into {@link System#getProperties()} before
     * host bytecode is woven so {@code ConstantDynamic} never caches a transient {@code null}.
     *
     * @return registration removing the stable slots on close
     */
    public static Registration installStableSlots() {
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            HostSlotRegistry.putIfAbsent(properties, UPDATE_SCENE_PROPERTY, STABLE_UPDATE_SCENE);
            HostSlotRegistry.putIfAbsent(properties, MOUSE_ACTION_PROPERTY, STABLE_MOUSE_ACTION);
            HostSlotRegistry.putIfAbsent(properties, KEY_PRESSED_PROPERTY, STABLE_KEY_PRESSED);
            HostSlotRegistry.putIfAbsent(properties, FAILURE_PROPERTY, STABLE_FAILURE);
        }
        return () -> {
            synchronized (properties) {
                HostSlotRegistry.remove(properties, UPDATE_SCENE_PROPERTY, STABLE_UPDATE_SCENE);
                HostSlotRegistry.remove(properties, MOUSE_ACTION_PROPERTY, STABLE_MOUSE_ACTION);
                HostSlotRegistry.remove(properties, KEY_PRESSED_PROPERTY, STABLE_KEY_PRESSED);
                HostSlotRegistry.remove(properties, FAILURE_PROPERTY, STABLE_FAILURE);
            }
        };
    }

    /**
     * Installs the active runtime handler behind the loader-neutral slots.
     *
     * @param handler active runtime handler
     * @return registration that deactivates and removes only this installation
     */
    static Registration install(final Handler handler) {
        final Handler requested = Objects.requireNonNull(handler, "handler");
        final long generation =
                NEXT_GENERATION.updateAndGet(previous -> previous == Long.MAX_VALUE ? 1L : previous + 1L);
        if (!HANDLER.compareAndSet(null, requested)) {
            throw new IllegalStateException("canvas overlay bridge is already installed");
        }
        final Properties properties = HostSlotRegistry.backingProperties();
        final boolean usingStableSlots;
        synchronized (properties) {
            usingStableSlots = properties.get(UPDATE_SCENE_PROPERTY) == STABLE_UPDATE_SCENE
                    && properties.get(MOUSE_ACTION_PROPERTY) == STABLE_MOUSE_ACTION
                    && properties.get(KEY_PRESSED_PROPERTY) == STABLE_KEY_PRESSED
                    && properties.get(FAILURE_PROPERTY) == STABLE_FAILURE;
            if (usingStableSlots) {
                ACTIVE_GENERATION.set(generation);
            }
        }
        if (usingStableSlots) {
            return () -> {
                ACTIVE_GENERATION.compareAndSet(generation, 0L);
                HANDLER.compareAndSet(requested, null);
            };
        }
        final BiConsumer<Object, Object> updateScene = (modelingView, glContext) -> {
            if (isGenerationActive(generation)) {
                requested.onUpdateScene(modelingView, glContext);
            }
        };
        final BiPredicate<Object, Object> mouseAction = (actionManager, actionPack) ->
                isGenerationActive(generation) && requested.onMouseAction(actionManager, actionPack);
        final BiPredicate<Object, Object> keyPressed = (modelingView, actionPack) ->
                isGenerationActive(generation) && requested.onKeyPressed(modelingView, actionPack);
        final Consumer<Object> failure = NativeCanvasOverlayBridge::reportFailure;
        try {
            synchronized (properties) {
                if (properties.containsKey(UPDATE_SCENE_PROPERTY)
                        || properties.containsKey(MOUSE_ACTION_PROPERTY)
                        || properties.containsKey(KEY_PRESSED_PROPERTY)
                        || properties.containsKey(FAILURE_PROPERTY)) {
                    throw new IllegalStateException("canvas overlay callback property is already installed");
                }
                HostSlotRegistry.put(properties, UPDATE_SCENE_PROPERTY, updateScene);
                HostSlotRegistry.put(properties, MOUSE_ACTION_PROPERTY, mouseAction);
                HostSlotRegistry.put(properties, KEY_PRESSED_PROPERTY, keyPressed);
                HostSlotRegistry.put(properties, FAILURE_PROPERTY, failure);
                ACTIVE_GENERATION.set(generation);
            }
        } catch (RuntimeException | Error installFailure) {
            // @containment-exempt: cleans up installed properties and rethrows with fatal prioritized
            ACTIVE_GENERATION.compareAndSet(generation, 0L);
            Throwable toThrow = installFailure;
            synchronized (properties) {
                toThrow = removeExpected(properties, UPDATE_SCENE_PROPERTY, updateScene, toThrow);
                toThrow = removeExpected(properties, MOUSE_ACTION_PROPERTY, mouseAction, toThrow);
                toThrow = removeExpected(properties, KEY_PRESSED_PROPERTY, keyPressed, toThrow);
                toThrow = removeExpected(properties, FAILURE_PROPERTY, failure, toThrow);
            }
            HANDLER.compareAndSet(requested, null);
            throw FatalErrors.propagate(toThrow);
        }
        return () -> {
            ACTIVE_GENERATION.compareAndSet(generation, 0L);
            Throwable cleanupFailure = null;
            synchronized (properties) {
                cleanupFailure = removeExpected(properties, UPDATE_SCENE_PROPERTY, updateScene, cleanupFailure);
                cleanupFailure = removeExpected(properties, MOUSE_ACTION_PROPERTY, mouseAction, cleanupFailure);
                cleanupFailure = removeExpected(properties, KEY_PRESSED_PROPERTY, keyPressed, cleanupFailure);
                cleanupFailure = removeExpected(properties, FAILURE_PROPERTY, failure, cleanupFailure);
            }
            HANDLER.compareAndSet(requested, null);
            rethrowCleanupFailure(cleanupFailure);
        };
    }

    /** Makes installed callbacks inert before host-bytecode restoration. */
    public static void deactivateCallbacks() {
        ACTIVE_GENERATION.set(0L);
    }

    static long activeGeneration() {
        return ACTIVE_GENERATION.get();
    }

    static boolean isGenerationActive(final long generation) {
        return generation != 0L && ACTIVE_GENERATION.get() == generation;
    }

    private static Throwable removeExpected(
            final Properties properties, final String key, final Object expected, final Throwable prior) {
        try {
            HostSlotRegistry.remove(properties, key, expected);
            return prior;
        } catch (RuntimeException | Error failure) {
            // @containment-exempt: property cleanup failure is merged and rethrown by rethrowCleanupFailure with fatal
            // prioritized
            return FatalErrors.mergeForCleanup(prior, failure);
        }
    }

    private static void rethrowCleanupFailure(final Throwable failure) {
        if (failure instanceof RuntimeException runtimeFailure) {
            throw runtimeFailure;
        }
        if (failure instanceof Error error) {
            throw error;
        }
    }

    private static void reportFailure(final Object throwable) {
        final long now = System.nanoTime();
        final long previous = LAST_FAILURE_REPORT.get();
        if (!shouldReport(now, previous) || !LAST_FAILURE_REPORT.compareAndSet(previous, now)) {
            return;
        }
        final String detail = throwable == null
                ? "unknown"
                : throwable.getClass().getName()
                        + (throwable instanceof Throwable t && t.getMessage() != null ? ": " + t.getMessage() : "");
        dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                "canvas-overlay", "Canvas overlay hook failed safely: " + detail);
    }

    static boolean shouldReport(final long now, final long previous) {
        return previous == Long.MIN_VALUE || Long.compareUnsigned(now - previous, FAILURE_REPORT_INTERVAL_NANOS) >= 0;
    }

    /** Runtime handler receiving event-driven canvas overlay callbacks from the woven host hooks. */
    public interface Handler {

        /**
         * Invoked during {@code CEViewContext_ModelingView.updateScene} after native scene setup.
         *
         * @param modelingView host modeling view instance
         * @param glContext host GL context argument
         */
        void onUpdateScene(Object modelingView, Object glContext);

        /**
         * Invoked at entry to {@code CEActionManager.mouseAction}.
         *
         * @param actionManager host action manager instance
         * @param actionPack host action pack argument
         * @return {@code true} when an overlay consumed the pointer event and native tools must not run
         */
        boolean onMouseAction(Object actionManager, Object actionPack);

        /**
         * Invoked at entry to {@code CEViewContext_ModelingView.keyPressed}.
         *
         * @param modelingView host modeling view instance
         * @param actionPack host action pack argument
         * @return {@code true} when an overlay consumed the key event (for example Escape cancel)
         */
        boolean onKeyPressed(Object modelingView, Object actionPack);
    }
}
