package dev.turboism.kernel.lifecycle;

import dev.turboism.kernel.context.BoundaryPolicy;
import dev.turboism.kernel.context.CorePluginContext;
import dev.turboism.kernel.context.SdkBoundaryProxy;
import dev.turboism.sdk.plugin.PluginContext;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Per-generation admission gate wrapped around the {@link PluginContext} handed to entrypoints.
 *
 * <p>While the generation is live, every delegated SDK call is counted so retention can wait for
 * admitted work to settle. {@link #fence()} — invoked when a lifecycle deadline fences the
 * generation or teardown begins — makes every later call fail fast with {@link IllegalStateException},
 * including calls on service handles the plugin acquired earlier, because returned
 * {@code dev.turboism.sdk.*} interfaces are wrapped recursively by the shared
 * {@link SdkBoundaryProxy}.</p>
 *
 * <p>Two method classes bypass the fence:</p>
 * <ul>
 *   <li>Diagnostic accessors on the context ({@code descriptor}, {@code logger},
 *       {@code localization}, {@code permissions}, {@code diagnostics}) so fenced cleanup and
 *       operator-visible logging keep working.</li>
 *   <li>Terminal release operations ({@code close}, {@code cancel}, {@code dispose},
 *       {@code release}, {@code unregister}) on any wrapped interface. Terminal calls are still
 *       counted in-flight so retention waits for a slow close.</li>
 *   <li>{@code UiScheduler.runUiTeardown(Runnable, Duration)}, the only argument-taking
 *       exemption (exact declaring type and name), because plugin UI teardown always runs after
 *       the fence and needs a bounded synchronous EDT hop. It is counted in-flight too.</li>
 * </ul>
 *
 * <p>{@code disposableScope()} is gated here and additionally fenced by
 * {@code DisposableScope.seal()} for scopes obtained before the fence.</p>
 */
public final class PluginGenerationGuard {

    private final String pluginId;
    private final AtomicBoolean open = new AtomicBoolean(true);
    private final AtomicInteger inFlight = new AtomicInteger();
    private final Object drainLock = new Object();
    private final List<Runnable> drainCallbacks = new ArrayList<>();
    private volatile boolean hasDrainCallbacks;
    private final BoundaryPolicy.GenerationGate generationGate = new Gate();
    private final SdkBoundaryProxy boundaryProxy = new SdkBoundaryProxy(BoundaryPolicy.forGeneration(generationGate));

    /**
     * Creates a generation guard for {@code pluginId}.
     *
     * @param pluginId plugin identifier
     */
    public PluginGenerationGuard(final String pluginId) {
        this.pluginId = Objects.requireNonNull(pluginId, "pluginId");
    }

    /**
     * Returns the composable generation gate for sharing with {@link SdkBoundaryProxy}.
     *
     * @return composable generation gate
     */
    public BoundaryPolicy.GenerationGate generationGate() {
        return generationGate;
    }

    /**
     * Returns the gated single-layer plugin-facing view of one plugin context.
     *
     * @param delegate underlying plugin context
     * @return gated plugin context proxy
     */
    public PluginContext wrap(final PluginContext delegate) {
        Objects.requireNonNull(delegate, "delegate");
        if (delegate instanceof CorePluginContext coreContext) {
            final SdkBoundaryProxy contextProxy = coreContext.boundaryProxy();
            if (contextProxy.policy().generationGate() == generationGate) {
                return contextProxy.wrap(coreContext, PluginContext.class);
            }
            return new SdkBoundaryProxy(BoundaryPolicy.merge(boundaryProxy.policy(), contextProxy.policy()))
                    .wrap(coreContext, PluginContext.class);
        }
        return boundaryProxy.wrap(delegate, PluginContext.class);
    }

    /**
     * Test seam mirroring {@code CubismEditorApiAvailabilityInterceptor.wrapForTesting}.
     *
     * @param <T> SDK interface type
     * @param value target implementation
     * @param sdkInterface SDK interface class
     * @return wrapped SDK proxy
     */
    public <T> T wrapForTesting(final T value, final Class<T> sdkInterface) {
        return boundaryProxy.wrap(value, sdkInterface);
    }

    /**
     * Denies new SDK admission for this generation. In-flight calls and terminal release
     * operations finish normally; retention waits for them through {@link #drained()}.
     */
    public void fence() {
        open.set(false);
    }

    /**
     * Returns whether new SDK calls are fenced for this generation.
     *
     * @return {@code true} when fenced
     */
    public boolean isFenced() {
        return !open.get();
    }

    /**
     * Returns whether all admitted SDK calls have completed.
     *
     * @return {@code true} when no admitted SDK call is currently executing
     */
    public boolean drained() {
        return inFlight.get() == 0;
    }

    /**
     * Returns the current count of in-flight admitted SDK calls.
     *
     * @return in-flight call count
     */
    public int inFlightCalls() {
        return inFlight.get();
    }

    /**
     * Registers a one-shot callback invoked when no admitted SDK calls remain in flight.
     * If {@link #drained()} is already {@code true}, the callback runs immediately after
     * releasing internal state locks.
     *
     * @param callback drain notification callback
     */
    public void onDrained(final Runnable callback) {
        Objects.requireNonNull(callback, "callback");
        final List<Runnable> readyCallbacks;
        synchronized (drainLock) {
            drainCallbacks.add(callback);
            hasDrainCallbacks = true;
            if (inFlight.get() == 0) {
                readyCallbacks = new ArrayList<>(drainCallbacks);
                drainCallbacks.clear();
                hasDrainCallbacks = false;
            } else {
                readyCallbacks = List.of();
            }
        }
        for (final Runnable ready : readyCallbacks) {
            ready.run();
        }
    }

    private void enter() {
        if (!open.get()) {
            throw fenced();
        }
        inFlight.incrementAndGet();
        if (!open.get()) {
            releaseInFlight();
            throw fenced();
        }
    }

    private void enterTerminal() {
        inFlight.incrementAndGet();
    }

    private void exit() {
        releaseInFlight();
    }

    private void releaseInFlight() {
        if (inFlight.decrementAndGet() == 0 && hasDrainCallbacks) {
            notifyDrained();
        }
    }

    private void notifyDrained() {
        final List<Runnable> readyCallbacks;
        synchronized (drainLock) {
            if (drainCallbacks.isEmpty() || inFlight.get() != 0) {
                return;
            }
            readyCallbacks = new ArrayList<>(drainCallbacks);
            drainCallbacks.clear();
            hasDrainCallbacks = false;
        }
        for (final Runnable ready : readyCallbacks) {
            ready.run();
        }
    }

    private IllegalStateException fenced() {
        return new IllegalStateException("Plugin generation is closed for new work: " + pluginId);
    }

    private final class Gate implements BoundaryPolicy.GenerationGate {
        @Override
        public void enter() {
            PluginGenerationGuard.this.enter();
        }

        @Override
        public void enterTerminal() {
            PluginGenerationGuard.this.enterTerminal();
        }

        @Override
        public void exit() {
            PluginGenerationGuard.this.exit();
        }

        @Override
        public boolean isFenced() {
            return PluginGenerationGuard.this.isFenced();
        }
    }
}
