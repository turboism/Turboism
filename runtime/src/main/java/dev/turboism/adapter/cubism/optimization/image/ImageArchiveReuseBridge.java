package dev.turboism.adapter.cubism.optimization.image;

import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import dev.turboism.sdk.plugin.Registration;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.LongAdder;
import java.util.function.BiFunction;
import java.util.function.Supplier;

/**
 * Loader-neutral, opt-in native PNG reuse callback. It only reads native resources while
 * their own monitor is held. Every callback failure returns to the unchanged native encoder.
 */
public final class ImageArchiveReuseBridge implements AutoCloseable {
    /** Startup opt-in and live disable switch; absent or non-true values disable reuse. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.imageArchiveReuse";
    /** JDK-only native callback slot. */
    public static final String CALLBACK_PROPERTY = "turboism.image-archive-reuse.callback";
    /** Read-only, payload-free counters for diagnostics and exact-host validation. */
    public static final String STATS_PROPERTY = "turboism.image-archive-reuse.stats";

    private static volatile boolean configuredDefault;

    /**
     * Sets the startup-configured default when the diagnostic system property is absent.
     *
     * @param enabled whether enabled is enabled
     */
    public static void setConfiguredDefault(final boolean enabled) {
        configuredDefault = enabled;
    }

    /**
     * True when enabled by diagnostic property or global startup configuration.
     *
     * @return {@code true} if enabled by preference succeeds
     */
    public static boolean enabledByPreference() {
        final String value = System.getProperty(ENABLE_PROPERTY);
        return value == null ? configuredDefault : Boolean.parseBoolean(value);
    }

    private static final String TABLE = "image-readback";

    private final PngArchiveReuseCache cache = new PngArchiveReuseCache(1024);
    private final Class<?> resourceClass;
    private final Class<?> imageClass;
    private final MethodHandle image;
    private final MethodHandle png;
    private final MethodHandle resourceType;
    private final HostHandles.HostField defaultType;
    private final MethodHandle pixels;
    private final MethodHandle width;
    private final MethodHandle height;
    private final MethodHandle imageType;
    private final AtomicBoolean active = new AtomicBoolean();
    private final LongAdder decoded = new LongAdder();
    private final LongAdder archiveChecks = new LongAdder();
    private final LongAdder reused = new LongAdder();
    private final LongAdder fallback = new LongAdder();
    private final LongAdder failures = new LongAdder();
    private final LongAdder decodedPixels = new LongAdder();
    private final LongAdder fallbackWithoutPng = new LongAdder();
    private final BiFunction<Object, Object, Object> callback = this::invoke;
    private final Supplier<Map<String, Long>> counters = this::snapshot;
    private Properties installedProperties;

    /**
     * Binds only the two exact classes previously attested by the bootstrap installer.
     *
     * @param resourceClass the resource class
     * @param imageClass the image class
     * @throws java.lang.ReflectiveOperationException if an error occurs
     */
    public ImageArchiveReuseBridge(final Class<?> resourceClass, final Class<?> imageClass)
            throws ReflectiveOperationException {
        this.resourceClass = Objects.requireNonNull(resourceClass);
        this.imageClass = Objects.requireNonNull(imageClass);
        if (!resourceClass.getName().equals("com.live2d.graphics.CImageResource")
                || !imageClass.getName().equals("com.live2d.graphics.CWritableImage")
                || resourceClass.getClassLoader() != imageClass.getClassLoader()) {
            throw new IllegalArgumentException("image archive classes do not match the attested profile");
        }
        final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, resourceClass.getClassLoader());
        final MethodType objectUnary = MethodType.methodType(Object.class, Object.class);
        final MethodType intUnary = MethodType.methodType(int.class, Object.class);
        image = binder.getter(resourceClass, "imageResource.image", objectUnary);
        png = binder.getter(
                resourceClass, "imageResource.imageFileBuf", MethodType.methodType(byte[].class, Object.class));
        resourceType = binder.getter(resourceClass, "imageResource.type", objectUnary);
        defaultType = binder.field(resourceClass, "imageResource.defaultColorType");
        pixels = binder.virtual(
                imageClass, "writableImage.getIntBuffer", MethodType.methodType(int[].class, Object.class));
        width = binder.virtual(imageClass, "writableImage.getWidth", intUnary);
        height = binder.virtual(imageClass, "writableImage.getHeight", intUnary);
        imageType = binder.virtual(imageClass, "writableImage.getType", objectUnary);
    }

    /**
     * Installs this callback once, rejecting any occupied slot rather than replacing it.
     *
     * @return the install
     */
    public synchronized Registration install() {
        if (active.get()) throw new IllegalStateException("image archive bridge already installed");
        final Properties properties = HostSlotRegistry.backingProperties();
        synchronized (properties) {
            if (properties.containsKey(CALLBACK_PROPERTY) || properties.containsKey(STATS_PROPERTY)) {
                throw new IllegalStateException("image archive callback slot is occupied");
            }
            try {
                HostSlotRegistry.put(properties, CALLBACK_PROPERTY, callback);
                HostSlotRegistry.put(properties, STATS_PROPERTY, counters);
                installedProperties = properties;
                active.set(true);
            } catch (RuntimeException | Error failure) {
                HostSlotRegistry.remove(properties, CALLBACK_PROPERTY, callback);
                HostSlotRegistry.remove(properties, STATS_PROPERTY, counters);
                throw failure;
            }
        }
        return this::close;
    }

    private Object invoke(final Object resource, final Object archiveImage) {
        if (!active.get() || !enabledByPreference()) return null;
        try {
            if (resource == null || resource.getClass() != resourceClass || !Thread.holdsLock(resource)) return null;
            final Object currentImage = image.invokeExact(resource);
            if (currentImage == null
                    || currentImage.getClass() != imageClass
                    || (archiveImage != null && archiveImage != currentImage)) return null;
            final Object format = defaultType.get(null);
            if (format == null
                    || resourceType.invokeExact(resource) != format
                    || imageType.invokeExact(currentImage) != format) return null;
            final byte[] encoded = (byte[]) png.invokeExact(resource);
            final int[] argb = (int[]) pixels.invokeExact(currentImage);
            final int w = (int) width.invokeExact(currentImage), h = (int) height.invokeExact(currentImage);
            if (archiveImage == null) {
                decoded.increment();
                cache.remember(resource, currentImage, encoded, w, h, argb);
                decodedPixels.add(argb.length);
                if (!active.get()) cache.clear();
                return null;
            }
            archiveChecks.increment();
            final byte[] result = cache.reusable(resource, currentImage, encoded, w, h, argb);
            if (result != null && active.get() && enabledByPreference()) {
                reused.increment();
                return result;
            }
            if (encoded == null) fallbackWithoutPng.increment();
            fallback.increment();
            return null;
        } catch (Throwable rejected) {
            FatalErrors.rethrowIfFatal(rejected);
            failures.increment();
            return null;
        }
    }

    /**
     * Returns counts only; this does not enumerate, retain or expose native image payloads.
     *
     * @return the snapshot
     */
    public Map<String, Long> snapshot() {
        return Map.of(
                "active",
                active.get() ? 1L : 0L,
                "decodeObservations",
                decoded.sum(),
                "archiveChecks",
                archiveChecks.sum(),
                "reused",
                reused.sum(),
                "fallback",
                fallback.sum(),
                "failures",
                failures.sum(),
                "trackedProofs",
                (long) cache.size(),
                "decodePixelsObserved",
                decodedPixels.sum(),
                "fallbackWithoutPng",
                fallbackWithoutPng.sum());
    }

    /** Makes callbacks inert, identity-removes this installation's slots and releases proofs. */
    @Override
    public synchronized void close() {
        active.set(false);
        final Properties properties = installedProperties;
        installedProperties = null;
        if (properties != null)
            synchronized (properties) {
                HostSlotRegistry.remove(properties, CALLBACK_PROPERTY, callback);
                HostSlotRegistry.remove(properties, STATS_PROPERTY, counters);
            }
        cache.clear();
    }
}
