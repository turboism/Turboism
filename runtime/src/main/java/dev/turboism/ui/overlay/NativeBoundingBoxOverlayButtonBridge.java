package dev.turboism.ui.overlay;

import dev.turboism.sdk.plugin.Registration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import java.util.function.Consumer;

/**
 * Loader-neutral System-properties ingress for the exact bounding-box update augmentation.
 *
 * <p>Transformed host bytecode never references Turboism classes; it reads a JDK-only
 * {@link BiFunction} (custom button entities) and a JDK-only {@link Consumer} (bounded
 * diagnostics) from {@link System#getProperties()}. Missing, replaced, malformed or
 * throwing callbacks fail open inside the transformed host code.</p>
 */
public final class NativeBoundingBoxOverlayButtonBridge {

    /** Property key publishing the custom-button setup callback; host bytecode reads it by name. */
    public static final String SETUP_PROPERTY = "turboism.bounding-box-overlay.buttons";
    /** Property key publishing the setup-failure reporter; host bytecode reads it by name. */
    public static final String FAILURE_PROPERTY = "turboism.bounding-box-overlay.setup-failure";

    private static final Object[] EMPTY_BUTTONS = new Object[0];
    private static final AtomicLong LAST_FAILURE_REPORT = new AtomicLong(Long.MIN_VALUE);
    private static final BiFunction<Object, Object, Object> STABLE_SETUP =
            NativeBoundingBoxOverlayButtonBridge::dispatchStableSetup;
    private static final Consumer<Object> STABLE_FAILURE = NativeBoundingBoxOverlayButtonBridge::reportSetupFailure;
    private static final OverlayHostSlotBridge<SetupHandler> BRIDGE = new OverlayHostSlotBridge<>(
            "bounding-box overlay",
            "overlay-button",
            "Bounding-box overlay augmentation failed safely: ",
            LAST_FAILURE_REPORT,
            List.of(
                    new OverlayHostSlotBridge.Slot(SETUP_PROPERTY, STABLE_SETUP),
                    new OverlayHostSlotBridge.Slot(FAILURE_PROPERTY, STABLE_FAILURE)));

    private NativeBoundingBoxOverlayButtonBridge() {}

    /**
     * Installs stable hook-scoped dispatcher slots into {@link System#getProperties()} before
     * host bytecode is woven so {@code ConstantDynamic} never caches a transient {@code null}
     * before a plugin registers custom buttons.
     *
     * @return the install stable slots
     */
    public static Registration installStableSlots() {
        return BRIDGE.installStableSlots();
    }

    /**
     * Installs the JDK-only callback properties and returns a registration whose close
     * identity-removes only this installation's property values.
     */
    static Registration install(final SetupHandler handler) {
        return BRIDGE.install(handler, (requested, generation) -> {
            final BiFunction<Object, Object, Object> setup = (overlay, scene) ->
                    isGenerationActive(generation) ? requested.customButtonEntities(overlay, scene) : EMPTY_BUTTONS;
            final Consumer<Object> failure = NativeBoundingBoxOverlayButtonBridge::reportSetupFailure;
            return List.of(
                    new OverlayHostSlotBridge.Slot(SETUP_PROPERTY, setup),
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

    private static Object dispatchStableSetup(final Object overlay, final Object scene) {
        final SetupHandler active = BRIDGE.activeHandler();
        return active != null && BRIDGE.activeGeneration() != 0L
                ? active.customButtonEntities(overlay, scene)
                : EMPTY_BUTTONS;
    }

    /** Rate-limited structured diagnostics for augmentation/setup failures. */
    private static void reportSetupFailure(final Object throwable) {
        BRIDGE.reportFailure(throwable);
    }

    /**
     * Overflow-safe first/burst/later report decision: the sentinel {@code Long.MIN_VALUE}
     * always reports, and later comparisons use unsigned elapsed-time arithmetic so a
     * {@code nanoTime} wrap cannot suppress a report. Package-private deterministic seam.
     */
    static boolean shouldReport(final long now, final long previous) {
        return OverlayHostSlotBridge.shouldReport(now, previous);
    }

    /** Callback invoked while the host builds the bounding-box overlay scene. */
    @FunctionalInterface
    public interface SetupHandler {
        /**
         * @param overlay the host overlay object being set up
         * @param sceneGraph the host scene graph the overlay draws into
         * @return the custom button entities to add; empty when none
         */
        Object[] customButtonEntities(Object overlay, Object sceneGraph);
    }
}
