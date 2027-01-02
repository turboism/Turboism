package dev.turboism.adapter.cubism.performance;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.weaving.HashMix64;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import java.lang.reflect.Method;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.function.Consumer;
import java.util.function.LongConsumer;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Loader-neutral bridge for the measurement-only clipping-mask probe. The woven
 * bytes consult JDK functional-interface slots in {@link System#getProperties()},
 * so no runtime type has to be visible from the host loader and no host control
 * flow is touched:
 *
 * <ul>
 *   <li>{@link #FRAME_PROPERTY} - {@code Runnable} at {@code CEViewContext.renderScene_exe}
 *   entry; closes the previous frame's per-frame counters;</li>
 *   <li>{@link #MASK_DISPATCH_ENTER_PROPERTY}/{@link #MASK_DISPATCH_EXIT_PROPERTY} -
 *   {@code LongSupplier} and {@code LongConsumer} around the render system's mask
 *   dispatch {@code a(AGRenderer, a, CRect)};</li>
 *   <li>{@link #MASK_SET_PROPERTY} - {@code Consumer<Object>} on the {@code GClipping}
 *   receiver of {@code getClippingVaildMasks()}, which the render system calls exactly
 *   once per real mask pass;</li>
 *   <li>{@link #BIND_PROPERTY} - {@code Consumer<Object>} on the {@code GRenderTexture}
 *   receiver of {@code bind(a)}, classified by the pass in flight;</li>
 *   <li>{@link #GROUP_ENTER_PROPERTY}/{@link #GROUP_EXIT_PROPERTY} -
 *   {@code LongSupplier} and {@code LongConsumer} around {@code GGroupRenderer.render};</li>
 *   <li>{@link #STATS_PROPERTY} - {@code Supplier<Map<String, Long>>} read by the
 *   workload after each leg and by {@link PerformanceProbeReportWriter}.</li>
 * </ul>
 *
 * <p>Every callback swallows its own failures and counts them, so a probe defect can
 * never change what the host renders - it only stops measuring. Nothing is elided,
 * reordered or cached.</p>
 */
public final class ClipMaskProbeBridge implements AutoCloseable {

    /** {@code Runnable} frame-boundary slot. */
    public static final String FRAME_PROPERTY = "turboism.clip-mask-probe.frame";

    /** {@code LongSupplier} mask-dispatch entry slot. */
    public static final String MASK_DISPATCH_ENTER_PROPERTY = "turboism.clip-mask-probe.mask-dispatch-enter";

    /** {@code LongConsumer} mask-dispatch exit slot. */
    public static final String MASK_DISPATCH_EXIT_PROPERTY = "turboism.clip-mask-probe.mask-dispatch-exit";

    /** {@code Consumer<Object>} mask-set slot. */
    public static final String MASK_SET_PROPERTY = "turboism.clip-mask-probe.mask-set";

    /** {@code Consumer<Object>} render-texture bind slot. */
    public static final String BIND_PROPERTY = "turboism.clip-mask-probe.bind";

    /** {@code LongSupplier} group-render entry slot. */
    public static final String GROUP_ENTER_PROPERTY = "turboism.clip-mask-probe.group-enter";

    /** {@code LongConsumer} group-render exit slot. */
    public static final String GROUP_EXIT_PROPERTY = "turboism.clip-mask-probe.group-exit";

    /** {@code Supplier<Map<String,Long>>} statistics slot. */
    public static final String STATS_PROPERTY = "turboism.clip-mask-probe.stats";

    private static final long MASK_COUNT_MIX_PRIME = 31L;

    private static volatile ClipMaskProbeBridge current;

    private final Class<?> clippingType;
    private final Method clippingMasks;
    private final Method textureWidth;
    private final Method textureHeight;
    private final ClipMaskProbeCounters counters = new ClipMaskProbeCounters();
    private final Runnable frame = this::onFrame;
    private final LongSupplier maskEnter = this::onMaskEnter;
    private final LongConsumer maskExit = this::onMaskExit;
    private final Consumer<Object> maskSet = this::onMaskSet;
    private final Consumer<Object> bind = this::onBind;
    private final LongSupplier groupEnter = this::onGroupEnter;
    private final LongConsumer groupExit = this::onGroupExit;
    private final Supplier<Map<String, Long>> statistics = counters::snapshot;
    private Properties installed;
    private volatile boolean active;

    /**
     * @param loader the admitted host class loader, used only to resolve the two
     *     reviewed read-only accessors the probe reports sizes from
     * @throws ReflectiveOperationException when a reviewed accessor is absent
     */
    public ClipMaskProbeBridge(final ClassLoader loader) throws ReflectiveOperationException {
        clippingType = HostClassCache.load(loader, ClipMaskProbeTargets.MASK_SET_OWNER.replace('/', '.'), false);
        clippingMasks = HostHandleBinder.publicMethod(clippingType, "getClippingMasks");
        final Class<?> texture = HostClassCache.load(loader, ClipMaskProbeTargets.BIND_OWNER.replace('/', '.'), false);
        textureWidth = HostHandleBinder.publicMethod(texture, hostSymbol("gTexture.getWidth"));
        textureHeight = HostHandleBinder.publicMethod(texture, hostSymbol("gTexture.getHeight"));
    }

    /**
     * @return the installed bridge, or {@code null} when the probe is not installed
     */
    public static ClipMaskProbeBridge installed() {
        return current;
    }

    /**
     * @return the installed probe's counters, or an empty map when it is not installed
     */
    public static Map<String, Long> installedSnapshot() {
        final ClipMaskProbeBridge bridge = current;
        return bridge == null ? Map.of() : bridge.counters.snapshot();
    }

    /** Occupies every slot; refuses to replace another installation. */
    public synchronized void install() {
        if (active) throw new IllegalStateException("clip mask probe already installed");
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            for (String key : List.of(
                    FRAME_PROPERTY,
                    MASK_DISPATCH_ENTER_PROPERTY,
                    MASK_DISPATCH_EXIT_PROPERTY,
                    MASK_SET_PROPERTY,
                    BIND_PROPERTY,
                    GROUP_ENTER_PROPERTY,
                    GROUP_EXIT_PROPERTY,
                    STATS_PROPERTY)) {
                if (properties.containsKey(key)) throw new IllegalStateException("clip mask probe slots occupied");
            }
            try {
                HostSlotRegistry.put(properties, FRAME_PROPERTY, frame);
                HostSlotRegistry.put(properties, MASK_DISPATCH_ENTER_PROPERTY, maskEnter);
                HostSlotRegistry.put(properties, MASK_DISPATCH_EXIT_PROPERTY, maskExit);
                HostSlotRegistry.put(properties, MASK_SET_PROPERTY, maskSet);
                HostSlotRegistry.put(properties, BIND_PROPERTY, bind);
                HostSlotRegistry.put(properties, GROUP_ENTER_PROPERTY, groupEnter);
                HostSlotRegistry.put(properties, GROUP_EXIT_PROPERTY, groupExit);
                HostSlotRegistry.put(properties, STATS_PROPERTY, statistics);
            } catch (RuntimeException | Error failure) {
                removeSlots(properties);
                throw failure;
            }
            installed = properties;
            active = true;
        }
        current = this;
    }

    /** @return a reading of every counter */
    public Map<String, Long> snapshot() {
        return counters.snapshot();
    }

    @Override
    public synchronized void close() {
        if (!active) return;
        active = false;
        if (installed != null) removeSlots(installed);
        installed = null;
        if (current == this) current = null;
    }

    private void removeSlots(final Properties properties) {
        HostSlotRegistry.remove(properties, FRAME_PROPERTY, frame);
        HostSlotRegistry.remove(properties, MASK_DISPATCH_ENTER_PROPERTY, maskEnter);
        HostSlotRegistry.remove(properties, MASK_DISPATCH_EXIT_PROPERTY, maskExit);
        HostSlotRegistry.remove(properties, MASK_SET_PROPERTY, maskSet);
        HostSlotRegistry.remove(properties, BIND_PROPERTY, bind);
        HostSlotRegistry.remove(properties, GROUP_ENTER_PROPERTY, groupEnter);
        HostSlotRegistry.remove(properties, GROUP_EXIT_PROPERTY, groupExit);
        HostSlotRegistry.remove(properties, STATS_PROPERTY, statistics);
    }

    private void onFrame() {
        if (!active) return;
        try {
            counters.frame();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            counters.fail();
        }
    }

    private long onMaskEnter() {
        if (!active) return 0L;
        try {
            counters.enterMaskDispatch();
            return 1L;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            counters.fail();
            return 0L;
        }
    }

    private void onMaskExit(final long started) {
        if (!active || started == 0L) return;
        try {
            counters.exitMaskDispatch();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            counters.fail();
        }
    }

    private void onMaskSet(final Object clipping) {
        if (!active) return;
        try {
            final List<?> masks = masksOf(clipping);
            counters.maskPass(digestOf(masks), masks.size());
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            counters.fail();
        }
    }

    private void onBind(final Object texture) {
        if (!active) return;
        try {
            counters.bind(
                    ((Number) HostHandleBinder.invokeMethod(textureWidth, texture)).intValue(),
                    ((Number) HostHandleBinder.invokeMethod(textureHeight, texture)).intValue());
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            counters.fail();
        }
    }

    private long onGroupEnter() {
        if (!active) return 0L;
        try {
            counters.enterGroupRender();
            return 1L;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            counters.fail();
            return 0L;
        }
    }

    private void onGroupExit(final long started) {
        if (!active || started == 0L) return;
        try {
            counters.exitGroupRender();
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            counters.fail();
        }
    }

    private List<?> masksOf(final Object clipping) throws ReflectiveOperationException {
        if (!clippingType.isInstance(clipping)) return List.of();
        final Object value = HostHandleBinder.invokeMethod(clippingMasks, clipping);
        return value instanceof List<?> list ? list : List.of();
    }

    /**
     * Order-sensitive digest of the mask entities' identities: two clipped renderers
     * with the same mask entities in the same order render identical mask content in
     * one frame, so an equal digest is the same-frame dedupe key.
     *
     * <p>The digest is built from {@code getClippingMasks()}, the un-trimmed list, because
     * the probe is consulted at the entry of the trimmed accessor and re-entering it would
     * recurse. {@code GRemovableClipping} trims invisible entities from a copy, so two
     * removable clippings whose lists differ only in invisible members can hash equal - a
     * bounded undercount of distinct sets, never an effect on host rendering.</p>
     */
    static long digestOf(final List<?> masks) {
        long digest = HashMix64.SPLITMIX_GAMMA;
        for (final Object mask : masks) {
            digest = HashMix64.fnv1a(digest, System.identityHashCode(mask));
        }
        return (digest * MASK_COUNT_MIX_PRIME) + masks.size();
    }

    /**
     * @param stats a reading from {@link #snapshot()}
     * @return the close-marker fragment for the reviewed counters
     */
    public static String report(final Map<String, Long> stats) {
        final StringBuilder text = new StringBuilder();
        for (final Map.Entry<String, Long> entry : new LinkedHashMap<>(stats).entrySet()) {
            if ("active".equals(entry.getKey())) continue;
            text.append(' ').append(entry.getKey()).append('=').append(entry.getValue());
        }
        return text.toString();
    }
}
