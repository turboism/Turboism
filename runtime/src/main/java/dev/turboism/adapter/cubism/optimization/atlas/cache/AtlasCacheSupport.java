package dev.turboism.adapter.cubism.optimization.atlas.cache;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.HashMix64;
import dev.turboism.adapter.cubism.optimization.OptimizationAtlasHostNames;
import dev.turboism.adapter.cubism.optimization.atlas.cache.AtlasCacheReuseDelegate.HostAccess;
import dev.turboism.adapter.cubism.optimization.atlas.cache.AtlasCacheReuseDelegate.SideHandles;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferInt;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.SoftReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Package-private host handle resolution, pixel digest, and value types extracted from
 * {@link AtlasCacheReuseDelegate}.
 */
final class AtlasCacheSupport {

    static final long MAX_PIXELS = 64L * 1024L * 1024L;
    private static final int AFFINE_MATRIX_LENGTH = 6;
    private static final int HEX_DIGITS_PER_LONG = 16;
    private static final int HEX_RADIX = 16;
    private static final int NIBBLE_BITS = 4;
    private static final int NIBBLE_MASK = 0xF;

    private static volatile HostAccess access;

    private AtlasCacheSupport() {}

    static BufferedImage bufferedImage(final HostAccess host, final Object resource) throws Throwable {
        final Object writable = host.resImage.invokeExact(resource);
        return writable == null ? null : bufferedImageFromWritable(host, writable);
    }

    static BufferedImage bufferedImageFromWritable(final HostAccess host, final Object writable) throws Throwable {
        final Object image = host.wiBuffered.invokeExact(writable);
        return image instanceof BufferedImage buffered ? buffered : null;
    }

    /** Builds a bit-exact canonical affine key without string allocation; returns null if unreadable. */
    static AffineKey matrixKey(final HostAccess host, final Object affine) throws Throwable {
        final Object matrix = host.affineMatrix.invokeExact(affine);
        if (!(matrix instanceof float[] m) || m.length != AFFINE_MATRIX_LENGTH) return null;
        return new AffineKey(
                Float.floatToIntBits(m[0]),
                Float.floatToIntBits(m[1]),
                Float.floatToIntBits(m[2]),
                Float.floatToIntBits(m[3]),
                Float.floatToIntBits(m[4]),
                Float.floatToIntBits(m[5]));
    }

    /**
     * Computes a deterministic 64-bit SplitMix64 digest over an image's ARGB int raster using the
     * {@link DataBufferInt} fast path when available.
     *
     * <p>Returns {@code null} for degenerate or over-budget pixel counts so uncomputable images
     * never act as comparable cache keys. Package-private for parity tests.</p>
     */
    static String pixelDigest(final BufferedImage image) {
        final Long digest = computePixelDigest(image);
        return digest == null ? null : formatHex64(digest);
    }

    static Long computePixelDigest(final BufferedImage image) {
        if (image == null) {
            return null;
        }
        final int width = image.getWidth();
        final int height = image.getHeight();
        final long pixels = (long) width * height;
        if (pixels <= 0 || pixels > MAX_PIXELS) return null;
        long hash = HashMix64.mix(
                HashMix64.SPLITMIX_GAMMA ^ (((long) width) << Integer.SIZE) ^ (height & HashMix64.LOW_INT_MASK));
        // Guard against concurrent in-place worker DirectEdgeFillOp writes on shared source images.
        synchronized (image) {
            final DataBuffer buffer = image.getRaster().getDataBuffer();
            if (buffer instanceof DataBufferInt ints && buffer.getSize() == width * height) {
                hash = HashMix64.fingerprintInts(hash, ints.getData());
            } else {
                final int[] row = new int[width];
                for (int y = 0; y < height; y++) {
                    image.getRGB(0, y, width, 1, row, 0, width);
                    hash = HashMix64.fingerprintInts(hash, row);
                }
            }
        }
        return hash;
    }

    static String formatHex64(final long value) {
        final char[] hex = new char[HEX_DIGITS_PER_LONG];
        long remaining = value;
        for (int i = HEX_DIGITS_PER_LONG - 1; i >= 0; i--) {
            hex[i] = Character.forDigit((int) (remaining & NIBBLE_MASK), HEX_RADIX);
            remaining >>>= NIBBLE_BITS;
        }
        return new String(hex);
    }

    record AtlasSignature(int width, int height, boolean privatePath, List<EntryTerm> entries) {}

    record EntryTerm(String guid, AffineKey transform, ModelImageTerm modelImage) {}

    record ModelImageTerm(Object version, int width, int height, long pixelDigest) {}

    record EntrySnapshot(
            String guid, AffineKey transform, Object version, int width, int height, BufferedImage pixels) {}

    record MetadataSnapshot(int width, int height, boolean privatePath, List<EntrySnapshot> entries) {}

    record PendingSinglePage(Class<?> atlasClass, Object atlas, boolean privatePath, MetadataSnapshot metadata) {
        boolean matches(final Class<?> targetClass, final Object targetAtlas, final boolean targetPrivate) {
            return this.atlasClass == targetClass && this.atlas == targetAtlas && this.privatePath == targetPrivate;
        }
    }

    record AffineKey(int m0, int m1, int m2, int m3, int m4, int m5) {}

    static HostAccess resolve(final Class<?> hostClass) {
        HostAccess resolved = access;
        if (resolved == null || resolved.atlasClass != hostClass) {
            synchronized (AtlasCacheReuseDelegate.class) {
                resolved = access;
                if (resolved == null || resolved.atlasClass != hostClass) {
                    resolved = load(hostClass);
                    access = resolved;
                }
            }
        }
        return resolved;
    }

    static HostAccess load(final Class<?> atlas) {
        final ClassLoader loader = atlas.getClassLoader();
        if (loader == null) {
            throw new IllegalStateException("atlas cache-reuse: patched class is bootstrap-loaded; host unreachable");
        }
        final SideHandles side = loadSideHandles(loader);
        final MethodHandles.Lookup lookup = MethodHandles.lookup();
        try {
            return new HostAccess(
                    atlas,
                    lookup.unreflectGetter(field(atlas, "cachedAtlasImage"))
                            .asType(MethodType.methodType(Object.class, Object.class)),
                    lookup.unreflectGetter(field(atlas, "width"))
                            .asType(MethodType.methodType(int.class, Object.class)),
                    lookup.unreflectGetter(field(atlas, "height"))
                            .asType(MethodType.methodType(int.class, Object.class)),
                    lookup.unreflectGetter(field(atlas, "modelImages"))
                            .asType(MethodType.methodType(Object.class, Object.class)),
                    lookup.unreflect(HostHandleBinder.publicMethod(
                                    atlas, hostSymbol("textureAtlas.setCachedAtlasImage"), side.resourceClass))
                            .asType(MethodType.methodType(void.class, Object.class, Object.class)),
                    lookup.unreflect(HostHandleBinder.publicMethod(
                                    atlas, hostSymbol("textureAtlas.setDirtyCachedAtlasImage"), boolean.class))
                            .asType(MethodType.methodType(void.class, Object.class, boolean.class)),
                    side);
        } catch (ReflectiveOperationException missing) {
            throw new IllegalStateException("atlas cache-reuse atlas member missing", missing);
        }
    }

    /**
     * Resolves every non-atlas handle. Call only after {@code CTextureAtlas} is fully
     * defined — {@code getMethod} on {@code ModelImageEntry} resolves its synthetic
     * constructor's signature, which references the enclosing atlas class.
     */
    static SideHandles loadSideHandles(final ClassLoader loader) {
        final MethodHandles.Lookup lookup = MethodHandles.lookup();
        final MethodType unaryObject = MethodType.methodType(Object.class, Object.class);
        try {
            final Class<?> entry = HostClassCache.load(
                    loader, "com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas$ModelImageEntry", false);
            final Class<?> guid = HostClassCache.load(loader, "com.live2d.type.Guid", false);
            final Class<?> affine = HostClassCache.load(loader, "com.live2d.type.CAffine", false);
            final Class<?> modelImage =
                    HostClassCache.load(loader, "com.live2d.cubism.doc.model.texture.modelImage.CModelImage", false);
            final Class<?> resource = HostClassCache.load(loader, "com.live2d.graphics.CImageResource", false);
            final Class<?> writable = HostClassCache.load(loader, "com.live2d.graphics.CWritableImage", false);
            final Class<?> colorType = HostClassCache.load(loader, OptimizationAtlasHostNames.COLOR_TYPE, false);
            final Field defaultColorTypeField =
                    HostHandleBinder.declaredField(resource, hostSymbol("imageResource.defaultColorType"));
            HostHandleBinder.open(defaultColorTypeField);
            final MethodHandle defaultColorTypeGetter =
                    lookup.unreflectGetter(defaultColorTypeField).asType(MethodType.methodType(Object.class));
            final Object defaultColorTypeValue;
            try {
                defaultColorTypeValue = defaultColorTypeGetter.invokeExact();
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException("atlas cache-reuse default color type unreadable", failure);
            }
            return new SideHandles(
                    lookup.unreflect(HostHandleBinder.publicMethod(
                                    entry, hostSymbol("modelImageEntry.getModelImageGuid")))
                            .asType(unaryObject),
                    lookup.unreflect(HostHandleBinder.publicMethod(guid, hostSymbol("guid.getUuidString")))
                            .asType(unaryObject),
                    lookup.unreflect(HostHandleBinder.publicMethod(
                                    entry, hostSymbol("modelImageEntry.calcModelImageLocalToAtlasTransform")))
                            .asType(unaryObject),
                    lookup.unreflect(HostHandleBinder.publicMethod(affine, hostSymbol("affine.getMatrix")))
                            .asType(unaryObject),
                    lookup.unreflect(HostHandleBinder.publicMethod(entry, hostSymbol("modelImageEntry.getModelImage")))
                            .asType(unaryObject),
                    lookup.unreflect(HostHandleBinder.publicMethod(
                                    modelImage, hostSymbol("modelImage.getModelImageVersion")))
                            .asType(unaryObject),
                    lookup.unreflect(HostHandleBinder.publicMethod(
                                    modelImage, hostSymbol("modelImage.getFilteredImage")))
                            .asType(unaryObject),
                    lookup.unreflect(HostHandleBinder.publicMethod(resource, hostSymbol("imageResource.getImage")))
                            .asType(unaryObject),
                    lookup.unreflect(HostHandleBinder.publicMethod(
                                    writable, hostSymbol("writableImage.getJBufferedImage")))
                            .asType(unaryObject),
                    lookup.unreflect(HostHandleBinder.publicMethod(
                                    writable, hostSymbol("writableImage.copyAs"), colorType, boolean.class))
                            .asType(MethodType.methodType(Object.class, Object.class, Object.class, boolean.class)),
                    lookup.unreflectConstructor(
                                    HostHandleBinder.publicConstructor(resource, writable, colorType, boolean.class))
                            .asType(MethodType.methodType(Object.class, Object.class, Object.class, boolean.class)),
                    defaultColorTypeValue,
                    resource);
        } catch (ReflectiveOperationException missing) {
            throw new IllegalStateException("atlas cache-reuse host member missing", missing);
        }
    }

    private static Field field(final Class<?> owner, final String name) throws NoSuchFieldException {
        final Field field = HostHandleBinder.declaredField(owner, name);
        HostHandleBinder.open(field);
        return field;
    }

    record VersionedDigest(Object version, int width, int height, long digest) {}

    record OutputSnapshot(String digest, Object image) {}

    enum SharedSignatureStatus {
        READY,
        UNREADABLE,
        EDT_BUDGET_EXCEEDED
    }

    record SharedSignatureResult(SharedSignatureStatus status, AtlasSignature signature, long uncachedPixels) {
        static SharedSignatureResult ready(final AtlasSignature signature, final long uncachedPixels) {
            return new SharedSignatureResult(SharedSignatureStatus.READY, signature, uncachedPixels);
        }

        static SharedSignatureResult unreadable() {
            return new SharedSignatureResult(SharedSignatureStatus.UNREADABLE, null, 0L);
        }

        static SharedSignatureResult edtBudgetExceeded() {
            return new SharedSignatureResult(SharedSignatureStatus.EDT_BUDGET_EXCEEDED, null, 0L);
        }
    }

    /**
     * One recorded build output: the produced pixels' digest plus a {@link SoftReference} to the
     * produced {@code CWritableImage} while retained. {@code imageRef} is cleared on byte-budget
     * eviction, per-page supersession, or GC memory pressure; the digest then still serves
     * content-verified reuse. A null digest means the produced image itself was uncomputable — it
     * can then only be {@code reuse:supplied} to a signature-matched instance, never
     * content-verified.
     */
    static final class Output {
        final String digest;
        final SoftReference<Object> imageRef;
        final long bytes;

        Output(final String digest, final Object image, final long bytes) {
            this.digest = digest;
            this.imageRef = image == null ? null : new SoftReference<>(image);
            this.bytes = image == null ? 0L : bytes;
        }

        Output(final String digest, final SoftReference<Object> imageRef, final long bytes) {
            this.digest = digest;
            this.imageRef = imageRef;
            this.bytes = imageRef == null ? 0L : bytes;
        }

        Object retainedImage() {
            return imageRef == null ? null : imageRef.get();
        }

        boolean hasImageRef() {
            return imageRef != null;
        }

        void clearImageRef() {
            if (imageRef != null) {
                imageRef.clear();
            }
        }
    }

    static final class BufferedImageKey {
        final BufferedImage image;
        private final int hash;

        BufferedImageKey(final BufferedImage image) {
            this.image = image;
            this.hash = System.identityHashCode(image);
        }

        @Override
        public int hashCode() {
            return hash;
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof BufferedImageKey that && this.image == that.image;
        }
    }

    /**
     * Captures lightweight structural metadata for an atlas page without accessing any pixel
     * raster arrays.
     */
    static MetadataSnapshot captureMetadata(final HostAccess host, final Object atlas, final boolean privatePath)
            throws Throwable {
        final int width = (int) host.width.invokeExact(atlas);
        final int height = (int) host.height.invokeExact(atlas);
        final Object entries = host.modelImages.invokeExact(atlas);
        if (!(entries instanceof Iterable<?> list)) return null;
        final List<EntrySnapshot> snapshots = new ArrayList<>();
        for (final Object entry : list) {
            if (entry == null) return null;
            final Object guid = host.entryGuid.invokeExact(entry);
            final String guidKey = guid == null ? null : String.valueOf(host.guidUuid.invokeExact(guid));
            final Object affine = host.entryTransform.invokeExact(entry);
            final AffineKey transform = affine == null ? null : matrixKey(host, affine);
            if (transform == null) return null;
            final Object modelImage = host.entryModelImage.invokeExact(entry);
            final EntrySnapshot snapshot;
            if (modelImage == null) {
                snapshot = new EntrySnapshot(guidKey, transform, null, 0, 0, null);
            } else {
                final Object resource = host.miFiltered.invokeExact(modelImage);
                if (resource == null) return null;
                final BufferedImage pixels = bufferedImage(host, resource);
                if (pixels == null) return null;
                final Object version = host.miVersion.invokeExact(modelImage);
                snapshot =
                        new EntrySnapshot(guidKey, transform, version, pixels.getWidth(), pixels.getHeight(), pixels);
            }
            snapshots.add(snapshot);
        }
        return new MetadataSnapshot(width, height, privatePath, List.copyOf(snapshots));
    }

    /**
     * Checks whether lightweight structural metadata matches a previously recorded signature
     * without scanning any source pixels.
     */
    static boolean metadataMatches(final MetadataSnapshot metadata, final AtlasSignature signature) {
        if (metadata.width != signature.width
                || metadata.height != signature.height
                || metadata.privatePath != signature.privatePath
                || metadata.entries.size() != signature.entries.size()) {
            return false;
        }
        for (int i = 0; i < metadata.entries.size(); i++) {
            final EntrySnapshot snap = metadata.entries.get(i);
            final EntryTerm term = signature.entries.get(i);
            if (!Objects.equals(snap.guid, term.guid) || !Objects.equals(snap.transform, term.transform)) {
                return false;
            }
            if (snap.pixels == null) {
                if (term.modelImage != null) {
                    return false;
                }
            } else {
                if (term.modelImage == null
                        || !Objects.equals(snap.version, term.modelImage.version)
                        || snap.width != term.modelImage.width
                        || snap.height != term.modelImage.height) {
                    return false;
                }
            }
        }
        return true;
    }

    static boolean metadataMatches(final MetadataSnapshot current, final MetadataSnapshot recorded) {
        if (current == null || recorded == null) {
            return false;
        }
        if (current.width != recorded.width
                || current.height != recorded.height
                || current.privatePath != recorded.privatePath
                || current.entries.size() != recorded.entries.size()) {
            return false;
        }
        for (int i = 0; i < current.entries.size(); i++) {
            final EntrySnapshot snap = current.entries.get(i);
            final EntrySnapshot prev = recorded.entries.get(i);
            if (!Objects.equals(snap.guid, prev.guid) || !Objects.equals(snap.transform, prev.transform)) {
                return false;
            }
            if (snap.pixels == null) {
                if (prev.pixels != null) {
                    return false;
                }
            } else {
                if (prev.pixels == null
                        || !Objects.equals(snap.version, prev.version)
                        || snap.width != prev.width
                        || snap.height != prev.height) {
                    return false;
                }
            }
        }
        return true;
    }

    static void precomputeUncachedDigestsParallel(
            final List<EntrySnapshot> entries,
            final AtlasCacheReuseDelegate.BatchDigestCache cache,
            final int minParallelDigestImages,
            final int pixelDigestWorkers,
            final ExecutorService executor) {
        if (entries.size() < minParallelDigestImages || pixelDigestWorkers <= 1) {
            return;
        }
        final Map<BufferedImage, Boolean> seen = new IdentityHashMap<>(entries.size());
        final List<BufferedImage> uncached = new ArrayList<>();
        for (final EntrySnapshot snapshot : entries) {
            final BufferedImage img = snapshot.pixels;
            if (img != null && seen.putIfAbsent(img, Boolean.TRUE) == null && !cache.contains(img)) {
                uncached.add(img);
            }
        }
        if (uncached.size() < minParallelDigestImages) {
            return;
        }
        final List<CompletableFuture<Void>> futures = new ArrayList<>(uncached.size());
        for (final BufferedImage img : uncached) {
            try {
                futures.add(CompletableFuture.runAsync(() -> cache.digestOf(img), executor));
            } catch (final RejectedExecutionException saturated) {
                cache.digestOf(img);
            }
        }
        if (!futures.isEmpty()) {
            CompletableFuture.allOf(futures.toArray(new CompletableFuture<?>[0]))
                    .join();
        }
    }

    static SharedSignatureResult buildSignatureWithSharedCache(
            final MetadataSnapshot metadata,
            final long epoch,
            final long budget,
            final Map<BufferedImage, VersionedDigest> documentSourceDigests,
            final AtomicLong documentEpoch) {
        if (metadata == null) {
            return SharedSignatureResult.unreadable();
        }
        final Map<BufferedImage, Long> resolved =
                new IdentityHashMap<>(metadata.entries().size());
        final Map<BufferedImage, EntrySnapshot> uncached = new IdentityHashMap<>();
        long uncachedPixels = 0L;
        for (final EntrySnapshot snapshot : metadata.entries()) {
            final BufferedImage img = snapshot.pixels();
            if (img == null || resolved.containsKey(img) || uncached.containsKey(img)) {
                continue;
            }
            final Long cached = lookupDocumentSourceDigest(
                    documentSourceDigests, img, snapshot.version(), snapshot.width(), snapshot.height());
            if (cached != null) {
                resolved.put(img, cached);
                continue;
            }
            final long pixels = (long) snapshot.width() * snapshot.height();
            if (pixels <= 0L || pixels > MAX_PIXELS) {
                return SharedSignatureResult.unreadable();
            }
            uncachedPixels += pixels;
            if (uncachedPixels > budget) {
                return SharedSignatureResult.edtBudgetExceeded();
            }
            uncached.put(img, snapshot);
        }
        if (!uncached.isEmpty()) {
            final AtlasCacheReuseDelegate.BatchDigestCache localCache = AtlasCacheReuseDelegate.newBatchDigestCache();
            for (final Map.Entry<BufferedImage, EntrySnapshot> entry : uncached.entrySet()) {
                final Long digest = localCache.digestOf(entry.getKey());
                if (digest == null) {
                    return SharedSignatureResult.unreadable();
                }
                resolved.put(entry.getKey(), digest);
            }
        }
        final List<EntryTerm> terms = new ArrayList<>(metadata.entries().size());
        for (final EntrySnapshot snapshot : metadata.entries()) {
            final ModelImageTerm imageTerm;
            if (snapshot.pixels() == null) {
                imageTerm = null;
            } else {
                final Long digest = resolved.get(snapshot.pixels());
                if (digest == null) {
                    return SharedSignatureResult.unreadable();
                }
                imageTerm = new ModelImageTerm(snapshot.version(), snapshot.width(), snapshot.height(), digest);
            }
            terms.add(new EntryTerm(snapshot.guid(), snapshot.transform(), imageTerm));
        }
        final AtlasSignature signature =
                new AtlasSignature(metadata.width(), metadata.height(), metadata.privatePath(), List.copyOf(terms));
        if (!uncached.isEmpty()) {
            publishSourceDigests(documentSourceDigests, documentEpoch, epoch, metadata, signature);
        }
        return SharedSignatureResult.ready(signature, uncachedPixels);
    }

    static Long lookupDocumentSourceDigest(
            final Map<BufferedImage, VersionedDigest> documentSourceDigests,
            final BufferedImage image,
            final Object version,
            final int width,
            final int height) {
        synchronized (documentSourceDigests) {
            final VersionedDigest entry = documentSourceDigests.get(image);
            if (entry != null
                    && Objects.equals(entry.version(), version)
                    && entry.width() == width
                    && entry.height() == height) {
                return entry.digest();
            }
            return null;
        }
    }

    static void publishSourceDigests(
            final Map<BufferedImage, VersionedDigest> documentSourceDigests,
            final AtomicLong documentEpoch,
            final long epoch,
            final MetadataSnapshot metadata,
            final AtlasSignature signature) {
        if (metadata == null
                || signature == null
                || metadata.entries().size() != signature.entries().size()) {
            return;
        }
        synchronized (documentSourceDigests) {
            if (documentEpoch.get() != epoch) {
                return;
            }
            for (int i = 0; i < metadata.entries().size(); i++) {
                final EntrySnapshot snap = metadata.entries().get(i);
                final EntryTerm term = signature.entries().get(i);
                if (snap.pixels() != null && term.modelImage() != null) {
                    documentSourceDigests.put(
                            snap.pixels(),
                            new VersionedDigest(
                                    snap.version(),
                                    snap.width(),
                                    snap.height(),
                                    term.modelImage().pixelDigest()));
                }
            }
        }
    }

    static void invalidateSourceDigests(
            final Map<BufferedImage, VersionedDigest> documentSourceDigests, final MetadataSnapshot metadata) {
        if (metadata == null || metadata.entries().isEmpty()) {
            return;
        }
        synchronized (documentSourceDigests) {
            for (final EntrySnapshot snapshot : metadata.entries()) {
                if (snapshot.pixels() != null) {
                    documentSourceDigests.remove(snapshot.pixels());
                }
            }
        }
    }

    static void invalidateSourceDigests(
            final Map<BufferedImage, VersionedDigest> documentSourceDigests, final Set<BufferedImage> modifiedSources) {
        if (modifiedSources == null || modifiedSources.isEmpty()) {
            return;
        }
        synchronized (documentSourceDigests) {
            for (final BufferedImage img : modifiedSources) {
                if (img != null) {
                    documentSourceDigests.remove(img);
                }
            }
        }
    }
}
