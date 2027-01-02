package dev.turboism.ui.overlay;

import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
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

    private static final AtomicLong LAST_FAILURE_REPORT = new AtomicLong(Long.MIN_VALUE);
    private static final BiConsumer<Object, Object> STABLE_UPDATE_SCENE =
            NativeCanvasOverlayBridge::dispatchStableUpdateScene;
    private static final BiPredicate<Object, Object> STABLE_MOUSE_ACTION =
            NativeCanvasOverlayBridge::dispatchStableMouseAction;
    private static final BiPredicate<Object, Object> STABLE_KEY_PRESSED =
            NativeCanvasOverlayBridge::dispatchStableKeyPressed;
    private static final Consumer<Object> STABLE_FAILURE = NativeCanvasOverlayBridge::reportFailure;
    private static final OverlayHostSlotBridge<Handler> BRIDGE = new OverlayHostSlotBridge<>(
            "canvas overlay",
            "canvas-overlay",
            "Canvas overlay hook failed safely: ",
            LAST_FAILURE_REPORT,
            List.of(
                    new OverlayHostSlotBridge.Slot(UPDATE_SCENE_PROPERTY, STABLE_UPDATE_SCENE),
                    new OverlayHostSlotBridge.Slot(MOUSE_ACTION_PROPERTY, STABLE_MOUSE_ACTION),
                    new OverlayHostSlotBridge.Slot(KEY_PRESSED_PROPERTY, STABLE_KEY_PRESSED),
                    new OverlayHostSlotBridge.Slot(FAILURE_PROPERTY, STABLE_FAILURE)));

    private NativeCanvasOverlayBridge() {}

    /**
     * Installs stable hook-scoped dispatcher slots into {@link System#getProperties()} before
     * host bytecode is woven so {@code ConstantDynamic} never caches a transient {@code null}.
     *
     * @return registration removing the stable slots on close
     */
    public static Registration installStableSlots() {
        return BRIDGE.installStableSlots();
    }

    /**
     * Installs the active runtime handler behind the loader-neutral slots.
     *
     * @param handler active runtime handler
     * @return registration that deactivates and removes only this installation
     */
    static Registration install(final Handler handler) {
        return BRIDGE.install(handler, (requested, generation) -> {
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
            return List.of(
                    new OverlayHostSlotBridge.Slot(UPDATE_SCENE_PROPERTY, updateScene),
                    new OverlayHostSlotBridge.Slot(MOUSE_ACTION_PROPERTY, mouseAction),
                    new OverlayHostSlotBridge.Slot(KEY_PRESSED_PROPERTY, keyPressed),
                    new OverlayHostSlotBridge.Slot(FAILURE_PROPERTY, failure));
        });
    }

    /** Makes installed callbacks inert before host-bytecode restoration. */
    public static void deactivateCallbacks() {
        BRIDGE.deactivateCallbacks();
    }

    static long activeGeneration() {
        return BRIDGE.activeGeneration();
    }

    static boolean isGenerationActive(final long generation) {
        return BRIDGE.isGenerationActive(generation);
    }

    private static void dispatchStableUpdateScene(final Object modelingView, final Object glContext) {
        final Handler active = BRIDGE.activeHandler();
        if (active != null && BRIDGE.activeGeneration() != 0L) {
            active.onUpdateScene(modelingView, glContext);
        }
    }

    private static boolean dispatchStableMouseAction(final Object actionManager, final Object actionPack) {
        final Handler active = BRIDGE.activeHandler();
        return active != null && BRIDGE.activeGeneration() != 0L && active.onMouseAction(actionManager, actionPack);
    }

    private static boolean dispatchStableKeyPressed(final Object modelingView, final Object actionPack) {
        final Handler active = BRIDGE.activeHandler();
        return active != null && BRIDGE.activeGeneration() != 0L && active.onKeyPressed(modelingView, actionPack);
    }

    private static void reportFailure(final Object throwable) {
        BRIDGE.reportFailure(throwable);
    }

    static boolean shouldReport(final long now, final long previous) {
        return OverlayHostSlotBridge.shouldReport(now, previous);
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
