package dev.turboism.adapter.cubism.modeling;

import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.plugin.Registration;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Loader-neutral {@link HostSlotRegistry} bridge connecting instrumented
 * {@code CEViewContext_ModelingView} solo exit hooks to {@link EditorModelingSoloAccess}.
 *
 * <p>Only JDK functional interfaces ({@link Consumer}) are published into system properties so
 * woven Cubism bytecode remains strictly loader-neutral and never references
 * {@code dev.turboism.*} types.</p>
 */
public final class NativeModelingSoloBridge {

    /** System property key storing the {@code Consumer<Object>} exit callback for modeling solo updates. */
    public static final String ON_SOLO_STATE_UPDATED_PROPERTY = "turboism.modeling-solo.on-state-updated";

    /**
     * System property key storing the {@code Consumer<Object>} entry callback for pre-mutation
     * modeling solo baseline capture.
     */
    public static final String ON_SOLO_STATE_BEFORE_UPDATE_PROPERTY = "turboism.modeling-solo.on-before-state-update";

    private static final String LOG_COMPONENT = "modeling-solo";
    private static final AtomicReference<Handler> ACTIVE_HANDLER = new AtomicReference<>();
    private static final AtomicLong NEXT_GENERATION = new AtomicLong();
    private static final AtomicLong ACTIVE_GENERATION = new AtomicLong();

    private NativeModelingSoloBridge() {}

    /**
     * Installs the loader-neutral callback slots and returns a fenced registration that removes
     * them on close.
     *
     * @param handler callback handler notified before and after solo state updates on a modeling view
     * @return registration closing the installed bridge slots
     */
    public static Registration install(final Handler handler) {
        final Handler requested = Objects.requireNonNull(handler, "handler");
        final long generation =
                NEXT_GENERATION.updateAndGet(previous -> previous == Long.MAX_VALUE ? 1L : previous + 1L);
        if (!ACTIVE_HANDLER.compareAndSet(null, requested)) {
            throw new IllegalStateException("modeling solo bridge is already installed");
        }
        final Consumer<Object> onBeforeUpdate = modelingView -> {
            if (isGenerationActive(generation) && modelingView != null) {
                contain(() -> requested.onBeforeSoloStateUpdate(modelingView));
            }
        };
        final Consumer<Object> onUpdated = modelingView -> {
            if (isGenerationActive(generation) && modelingView != null) {
                contain(() -> requested.onSoloStateUpdated(modelingView));
            }
        };
        final Properties properties = HostSlotRegistry.backingProperties();
        try {
            synchronized (properties) {
                if (properties.containsKey(ON_SOLO_STATE_UPDATED_PROPERTY)
                        || properties.containsKey(ON_SOLO_STATE_BEFORE_UPDATE_PROPERTY)) {
                    throw new IllegalStateException("modeling solo bridge callback property already exists");
                }
                HostSlotRegistry.put(properties, ON_SOLO_STATE_BEFORE_UPDATE_PROPERTY, onBeforeUpdate);
                HostSlotRegistry.put(properties, ON_SOLO_STATE_UPDATED_PROPERTY, onUpdated);
                ACTIVE_GENERATION.set(generation);
            }
        } catch (RuntimeException | Error installFailure) {
            // @containment-exempt: cleans up partially installed bridge properties before rethrowing
            ACTIVE_GENERATION.compareAndSet(generation, 0L);
            Throwable toThrow = installFailure;
            synchronized (properties) {
                toThrow = removeExpected(properties, ON_SOLO_STATE_UPDATED_PROPERTY, onUpdated, toThrow);
                toThrow = removeExpected(properties, ON_SOLO_STATE_BEFORE_UPDATE_PROPERTY, onBeforeUpdate, toThrow);
            }
            ACTIVE_HANDLER.compareAndSet(requested, null);
            throw FatalErrors.propagate(toThrow);
        }
        return () -> {
            ACTIVE_GENERATION.compareAndSet(generation, 0L);
            Throwable cleanupFailure = null;
            synchronized (properties) {
                cleanupFailure = removeExpected(properties, ON_SOLO_STATE_UPDATED_PROPERTY, onUpdated, cleanupFailure);
                cleanupFailure = removeExpected(
                        properties, ON_SOLO_STATE_BEFORE_UPDATE_PROPERTY, onBeforeUpdate, cleanupFailure);
            }
            ACTIVE_HANDLER.compareAndSet(requested, null);
            if (cleanupFailure != null) {
                throw FatalErrors.propagate(cleanupFailure);
            }
        };
    }

    private static boolean isGenerationActive(final long generation) {
        return generation != 0L && ACTIVE_GENERATION.get() == generation;
    }

    private static void contain(final Runnable callback) {
        try {
            callback.run();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            RuntimeDiagnostics.warn(
                    LOG_COMPONENT,
                    "Modeling solo bridge callback failed safely: "
                            + failure.getClass().getSimpleName());
        }
    }

    private static Throwable removeExpected(
            final Properties properties, final String key, final Object expected, final Throwable priorFailure) {
        try {
            HostSlotRegistry.remove(properties, key, expected);
            return priorFailure;
        } catch (Throwable failure) {
            // @containment-exempt: merges cleanup failure into priorFailure for caller rethrow via
            // FatalErrors.mergeForCleanup
            return priorFailure == null ? failure : FatalErrors.mergeForCleanup(priorFailure, failure);
        }
    }

    /** Receiver invoked when a hooked modeling view mutates solo state. */
    @FunctionalInterface
    public interface Handler {
        /**
         * Called on method entry of a hooked solo mutator before host fields are modified,
         * allowing an initial baseline snapshot to be recorded if none exists yet.
         *
         * @param modelingView the host {@code CEViewContext_ModelingView} instance
         */
        default void onBeforeSoloStateUpdate(final Object modelingView) {}

        /**
         * Called on normal exit of {@code CEViewContext_ModelingView#updateSoloState()},
         * {@code setSoloMaskColor(CColor)}, or a Cubism 5.3.00+ solo display-control setter.
         *
         * @param modelingView the host {@code CEViewContext_ModelingView} instance
         */
        void onSoloStateUpdated(Object modelingView);
    }
}
