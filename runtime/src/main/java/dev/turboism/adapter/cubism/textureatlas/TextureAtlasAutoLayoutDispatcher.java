package dev.turboism.adapter.cubism.textureatlas;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyResult;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlanner;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSelection;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutService;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSnapshot;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutPlanner;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutService;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan;
import java.util.Objects;
import java.util.Optional;
import java.util.function.BooleanSupplier;

/**
 * Runtime-owned dispatch of the native texture-atlas automatic-layout entry.
 *
 * <p>{@link #dispatch()} is invoked by the verified host hook inside the
 * {@link TextureAtlasNativeInvocationCoordinator} invocation scope — the same thread,
 * with the native session open. It resolves the runtime-owned selection against the
 * runtime registry, runs the selected planner on the issued current-page snapshot, and
 * applies the plan through the layout service. Every non-fatal unsafe outcome — no selection, an
 * unregistered or unloaded algorithm, a {@code null} planner, a planner that throws a containable
 * failure or returns {@code null}, a registration revoked or replaced mid-flight, or a rejected
 * apply — returns {@code false} so the coordinator restores the native session and the
 * host proceeds with its own packing. Fatal JVM errors rethrow so the fatal condition escapes.</p>
 */
public final class TextureAtlasAutoLayoutDispatcher {

    private final RuntimeTextureAtlasLayoutAlgorithmRegistry algorithms;
    private final TextureAtlasAutoLayoutSelection selection;
    private final TextureAtlasLayoutService layouts;
    private final TextureAtlasLifecycleEvents lifecycleEvents;

    /**
     * Creates a new {@code TextureAtlasAutoLayoutDispatcher} instance.
     *
     * @param algorithms the algorithms
     * @param selection the selection
     * @param layouts the layouts
     */
    public TextureAtlasAutoLayoutDispatcher(
            final RuntimeTextureAtlasLayoutAlgorithmRegistry algorithms,
            final TextureAtlasAutoLayoutSelection selection,
            final TextureAtlasLayoutService layouts) {
        this(algorithms, selection, layouts, new TextureAtlasLifecycleEvents());
    }

    /**
     * Creates a new {@code TextureAtlasAutoLayoutDispatcher} instance.
     *
     * @param algorithms the algorithms
     * @param selection the selection
     * @param layouts the layouts
     * @param lifecycleEvents the lifecycle events
     */
    public TextureAtlasAutoLayoutDispatcher(
            final RuntimeTextureAtlasLayoutAlgorithmRegistry algorithms,
            final TextureAtlasAutoLayoutSelection selection,
            final TextureAtlasLayoutService layouts,
            final TextureAtlasLifecycleEvents lifecycleEvents) {
        this.algorithms = Objects.requireNonNull(algorithms, "algorithms");
        this.selection = Objects.requireNonNull(selection, "selection");
        this.layouts = Objects.requireNonNull(layouts, "layouts");
        this.lifecycleEvents = Objects.requireNonNull(lifecycleEvents, "lifecycleEvents");
    }

    /**
     * Attaches the session broker used for runtime-owned texture-atlas observations.
     *
     * @param broker the broker
     */
    public void attachEventBroker(final dev.turboism.core.event.RuntimeEventBroker broker) {
        lifecycleEvents.attachEventBroker(broker);
    }

    /** @return the dispatch callback the verified hook wraps in the native invocation scope. */
    public BooleanSupplier callback() {
        return this::dispatch;
    }

    /**
     * Routes one native automatic-layout invocation to the selected algorithm.
     *
     * @return true only when the plan was applied (the coordinator additionally requires
     *     the invocation to be marked handled and still current); false defers to the
     *     host's native packing after the session is restored
     */
    public boolean dispatch() {
        final TextureAtlasLayoutSelection selected = selection.selection();
        final String algorithmId = selected.algorithmId();
        // Unset and the reserved explicit-native id both defer to the host.
        if (algorithmId == null || TextureAtlasLayoutSelection.NATIVE_ALGORITHM_ID.equals(algorithmId)) {
            return false;
        }
        final RuntimeTextureAtlasLayoutAlgorithmRegistry.RegisteredAlgorithm lease = algorithms.acquire(algorithmId);
        if (lease == null) {
            return false;
        }
        final java.util.Optional<String> selectedAlgorithm = java.util.Optional.of(algorithmId);
        // A locked atlas layout refuses the plugin algorithm before any phase is published, so the
        // selection produces neither a Before nor a settled After for this invocation.
        if (lifecycleEvents
                .veto(TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT, selectedAlgorithm)
                .isPresent()) {
            algorithms.release(lease);
            return false;
        }
        lifecycleEvents.before(TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT, selectedAlgorithm);
        try {
            final boolean applied = invoke(lease, selected.parallel());
            // On reports that the layout provably took effect, so a rejected, missing, or
            // failed plan settles as Before -> After(succeeded=false) without an On phase.
            if (applied) {
                lifecycleEvents.on(TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT);
            }
            lifecycleEvents.after(TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT, applied, selectedAlgorithm);
            return applied;
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
            lifecycleEvents.after(TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT, false, selectedAlgorithm);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "texture-atlas", "Texture-atlas automatic-layout dispatch failed safely", failure);
            return false;
        } finally {
            algorithms.release(lease);
        }
    }

    private boolean invoke(
            final RuntimeTextureAtlasLayoutAlgorithmRegistry.RegisteredAlgorithm lease, final boolean parallel) {
        final TextureAtlasLayoutPlanner planner = lease.algorithm().planner();
        if (planner == null) {
            return false;
        }
        if (planner instanceof TextureAtlasPolygonLayoutPlanner polygonPlanner) {
            return invokePolygon(lease, polygonPlanner, parallel);
        }
        final Optional<TextureAtlasLayoutSnapshot> current = layouts.current();
        if (current.isEmpty()) {
            return false;
        }
        final TextureAtlasLayoutSnapshot snapshot = current.orElseThrow();
        final TextureAtlasLayoutPlan plan;
        final ClassLoader ownerLoader = lease.ownerLoader();
        final Thread thread = Thread.currentThread();
        final ClassLoader previousLoader = thread.getContextClassLoader();
        try {
            if (ownerLoader != null && ownerLoader != previousLoader) {
                thread.setContextClassLoader(ownerLoader);
            }
            try {
                plan = planner.plan(snapshot.items(), snapshot.constraints(), parallel);
            } finally {
                thread.setContextClassLoader(previousLoader);
            }
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
            dev.turboism.runtime.log.RuntimeDiagnostics.error(
                    "texture-atlas", "Texture-atlas layout planner failed safely", failure);
            return false;
        }
        if (plan == null) {
            dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                    "texture-atlas", "Texture-atlas layout planner returned no plan; using native packing");
            return false;
        }
        // The commit gate serializes the current-check with revocation: a registration
        // removed, replaced, or owner-dead by the time its plan completes is never
        // allowed to write back a stale result. The gate is never held across plan().
        synchronized (lease.commitGate()) {
            if (!algorithms.isCurrent(lease)) {
                return false;
            }
            final TextureAtlasLayoutApplyResult result;
            try {
                result = layouts.apply(snapshot.target(), plan);
            } catch (RuntimeException | Error failure) {
                FatalErrors.rethrowIfFatal(failure);
                dev.turboism.runtime.log.RuntimeDiagnostics.error(
                        "texture-atlas", "Texture-atlas layout apply failed safely", failure);
                return false;
            }
            return result != null && result.status().isPresent();
        }
    }

    private boolean invokePolygon(
            final RuntimeTextureAtlasLayoutAlgorithmRegistry.RegisteredAlgorithm lease,
            final TextureAtlasPolygonLayoutPlanner planner,
            final boolean parallel) {
        if (!(layouts instanceof TextureAtlasPolygonLayoutService polygons)) {
            return false;
        }
        final var current = polygons.currentPolygon();
        if (current.isEmpty()) {
            return false;
        }
        final var snapshot = current.orElseThrow();
        final TextureAtlasPolygonPlan plan;
        final Thread thread = Thread.currentThread();
        final ClassLoader previousLoader = thread.getContextClassLoader();
        try {
            if (lease.ownerLoader() != null) {
                thread.setContextClassLoader(lease.ownerLoader());
            }
            plan = planner.planPolygon(snapshot, parallel);
        } finally {
            thread.setContextClassLoader(previousLoader);
        }
        if (plan == null) {
            return false;
        }
        synchronized (lease.commitGate()) {
            if (!algorithms.isCurrent(lease)) {
                return false;
            }
            final var result = polygons.apply(snapshot.target(), plan);
            if (result != null && result.failureCode().isPresent()) {
                dev.turboism.runtime.log.RuntimeDiagnostics.warn(
                        "texture-atlas",
                        "Polygon layout rejected: " + result.failureCode().orElseThrow() + " "
                                + result.message().orElse(""));
            }
            return result != null && result.status().isPresent();
        }
    }
}
