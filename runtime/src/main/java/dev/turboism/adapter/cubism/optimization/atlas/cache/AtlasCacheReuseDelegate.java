package dev.turboism.adapter.cubism.optimization.atlas.cache;

import static dev.turboism.mapping.verification.ReviewedResourceTable.hostSymbol;

import dev.turboism.adapter.cubism.optimization.HashMix64;
import dev.turboism.adapter.cubism.optimization.OptimizationAtlasHostNames;
import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferInt;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.ref.SoftReference;
import java.lang.reflect.Field;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Content-signature guard for {@code CTextureAtlas.updateTexture(boolean, boolean, a.a)}.
 *
 * <p>The host rebuilds the whole atlas page on every explicit {@code updateTexture(true, …)}
 * call — including the export path, which iterates the live document's texture atlases and
 * recomposites every page even when nothing has changed since the editor session already
 * built the same pixels. The host's own {@code isDirty_cachedAtlasImage} flag is only ever
 * set at construction/copy time; no mutation path marks it, so callers cannot use it to
 * avoid redundant rebuilds.</p>
 *
 * <p>This delegate derives a full input signature for the page composite —
 * {@code setupCacheImage$cubism} reads exactly: page width/height, the ordered
 * {@code modelImages} entry list (each entry's guid and
 * {@code calcModelImageLocalToAtlasTransform()}), each resolved {@code CModelImage}'s
 * {@code modelImageVersion} (incremented by {@code CModelImage.reset()}, the single
 * invalidation point for the filtered image), and the filtered image's pixels themselves.
 * Hashing the pixels — not just version counters — keeps the guard sound against any
 * in-place mutation path the invalidation analysis did not reach.</p>
 *
 * <p>A recorded signature is stored per atlas instance in a {@link WeakHashMap} together
 * with the identity of the {@code cachedAtlasImage} it was built for, and in a bounded
 * signature→output table retaining the produced {@code CWritableImage}. Fresh deep-copied
 * atlas instances arrive with no cache at all (the document template's cache stays
 * {@code null}), so for an unknown instance whose signature matches a recorded build the
 * delegate supplies a {@code copyAs} duplicate of the recorded output — the same deep
 * copy the host's own {@code reinit} performs — rather than rebuilding. {@link #tryReuse}
 * returns {@code true} only when the installed or supplied cache is provably the exact
 * output the current inputs would produce. Every failure, unknown shape, or uncomputable
 * input returns {@code false}, which simply runs the host's original rebuild — the guard
 * can only ever fall back to stock behavior.</p>
 *
 * <p>Semantics preserved on the skip path: {@code cachedImageManager.a(cachedAtlasImage)}
 * still runs (it lives in the patched caller's tail), {@code atlasVersion} is not
 * incremented — nothing external reads it — and {@code isDirty} stays false, matching the
 * post-build state the host itself would have produced.</p>
 *
 * <p>Because each {@code CTextureAtlas} instance is one atlas page, the guard also yields
 * per-page dirty tracking for free: an edit that only moves tiles on some pages leaves the
 * other pages' signatures intact, so only changed pages rebuild.</p>
 */
public final class AtlasCacheReuseDelegate {

    /** Bound on one filtered image's pixels for hashing; larger → fall back to rebuild. */
    private static final long MAX_PIXELS = 64L * 1024L * 1024L;

    /**
     * Per-instance record of the last build: the exact {@code cachedAtlasImage} object the
     * signature belongs to plus the signature itself. Weak keys keep atlas lifetime owned
     * by the host; the stored cache reference is one the atlas itself already retains.
     */
    private static final Map<Object, Record> RECORDS = Collections.synchronizedMap(new WeakHashMap<>());

    /**
     * Signature → produced-cache record, for atlas instances the record table has never
     * seen. Real-host runs showed editor re-opens hand {@code updateTexture} fresh
     * deep-copied atlas instances whose {@code cachedAtlasImage} is {@code null} — the
     * source copies' built images die with them. Retaining the produced
     * {@code CWritableImage} here lets a later instance whose draw signature matches a
     * recorded build receive a {@code CWritableImage.copyAs} duplicate of that exact
     * output (the same copy {@code CTextureAtlas.reinit} performs) instead of rebuilding.
     * Entries are bounded by count and by retained pixel bytes, eldest-evicted, and the
     * whole table is dropped with the document whose pages it holds
     * ({@link #releaseRetainedOutputs()}).
     */
    /** System property enabling optional validation evidence output. */
    static final String EVIDENCE_FILE_PROPERTY = "turboism.atlasCacheReuse.evidenceFile";

    /** System property overriding the retained atlas image byte budget. */
    static final String RETAINED_IMAGE_BYTES_PROPERTY = "turboism.atlasCacheReuse.retainedImageBytes";

    /** System property overriding the synchronous EDT pixel-scan protection threshold. */
    static final String EDT_SCAN_PIXELS_PROPERTY = "turboism.atlasCacheReuse.maxEdtScanPixels";

    private static final int MAX_OUTPUTS = 128;
    private static final int INITIAL_OUTPUTS_CAPACITY = 64;
    private static final float OUTPUTS_LOAD_FACTOR = 0.75f;
    private static final long DEFAULT_MAX_RETAINED_BYTES = 256L * 1024L * 1024L;
    private static final long MAX_HEAP_DIVISOR = 16L;
    private static final long DEFAULT_MAX_EDT_SCAN_PIXELS = 1024L * 1024L;
    private static final int AFFINE_MATRIX_LENGTH = 6;
    private static final int HEX_DIGITS_PER_LONG = 16;
    private static final int HEX_RADIX = 16;
    private static final int NIBBLE_BITS = 4;
    private static final int NIBBLE_MASK = 0xF;

    private static volatile long maxRetainedBytes = retainedBudget();
    private static volatile long maxEdtScanPixels = edtScanPixelBudget();
    private static final Map<Object, Output> OUTPUTS =
            new LinkedHashMap<>(INITIAL_OUTPUTS_CAPACITY, OUTPUTS_LOAD_FACTOR, true);
    private static final Map<Object, Object> PAGE_LATEST_SIGNATURES = new WeakHashMap<>();
    private static final Map<BufferedImage, VersionedDigest> DOCUMENT_SOURCE_DIGESTS = new WeakHashMap<>();
    private static long retainedBytes;

    private static volatile HostAccess access;

    private static final long BYTES_PER_PIXEL = 4L;
    private static final int MIN_ASYNC_RECORD_WORKERS = 2;
    private static final int MAX_ASYNC_RECORD_WORKERS = 8;
    private static final int ASYNC_RECORD_WORKERS = Math.max(
            MIN_ASYNC_RECORD_WORKERS,
            Math.min(MAX_ASYNC_RECORD_WORKERS, Runtime.getRuntime().availableProcessors()));
    private static final int ASYNC_RECORD_QUEUE_CAPACITY = 128;
    private static final int MIN_PIXEL_DIGEST_WORKERS = 2;
    private static final int MAX_PIXEL_DIGEST_WORKERS = 8;
    private static final int PIXEL_DIGEST_WORKERS = Math.max(
            MIN_PIXEL_DIGEST_WORKERS,
            Math.min(MAX_PIXEL_DIGEST_WORKERS, Runtime.getRuntime().availableProcessors()));
    private static final int PIXEL_DIGEST_QUEUE_CAPACITY = 256;
    private static final int MIN_PARALLEL_DIGEST_IMAGES = 2;
    private static final Duration WORKER_IDLE_KEEP_ALIVE = Duration.ofSeconds(30);
    private static final String ASYNC_RECORD_THREAD_PREFIX = RuntimeThreads.THREAD_NAME_PREFIX + "-atlas-cache-digest";
    private static final String PIXEL_DIGEST_THREAD_PREFIX =
            RuntimeThreads.THREAD_NAME_PREFIX + "-atlas-cache-digest-pixel";
    private static final Object UNCOMPUTABLE_DIGEST = new Object();
    private static final ThreadLocal<PreparedPageReuse> ACTIVE_PREPARED = new ThreadLocal<>();
    private static final ThreadLocal<PendingSinglePage> PENDING_SINGLE_PAGE = new ThreadLocal<>();
    private static final Map<Object, AtomicLong> GENERATIONS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final AtomicLong DOCUMENT_EPOCH = new AtomicLong();
    private static final Set<CompletableFuture<Void>> IN_FLIGHT_RECORDS = ConcurrentHashMap.newKeySet();
    private static final Map<Object, InFlightRecord> IN_FLIGHT_ATLAS_RECORDS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final ExecutorService ASYNC_RECORD_EXECUTOR = RuntimeThreads.boundedElasticLane(
            ASYNC_RECORD_WORKERS,
            ASYNC_RECORD_QUEUE_CAPACITY,
            WORKER_IDLE_KEEP_ALIVE,
            RuntimeThreads.daemonThreads(
                    ASYNC_RECORD_THREAD_PREFIX, RuntimeThreads.contextClassLoader(AtlasCacheReuseDelegate.class)));
    private static final ExecutorService PIXEL_DIGEST_EXECUTOR = RuntimeThreads.boundedElasticLane(
            PIXEL_DIGEST_WORKERS,
            PIXEL_DIGEST_QUEUE_CAPACITY,
            WORKER_IDLE_KEEP_ALIVE,
            RuntimeThreads.daemonThreads(
                    PIXEL_DIGEST_THREAD_PREFIX, RuntimeThreads.contextClassLoader(AtlasCacheReuseDelegate.class)));

    /**
     * Optional file mirror for verdicts; set once via {@link #EVIDENCE_FILE_PROPERTY}.
     */
    private static final String evidenceFile = System.getProperty(EVIDENCE_FILE_PROPERTY);

    private AtlasCacheReuseDelegate() {}

    /**
     * Creates a thread-safe per-batch pixel-digest memoization cache shared by the parallel workers.
     *
     * @return fresh batch digest cache
     */
    public static BatchDigestCache newBatchDigestCache() {
        return new BatchDigestCache();
    }

    /**
     * Evaluates atlas reuse eligibility and copies retained outputs off the owner thread while the
     * worker pool runs.
     *
     * @param hostClass patched {@code CTextureAtlas} class
     * @param atlas target atlas page instance
     * @param privatePath edge-fill flag controlling composite path
     * @param batchCache optional shared per-batch pixel-digest cache
     * @return prepared decision carrying pre-computed signature and any off-EDT copy, or {@code null}
     */
    public static PreparedPageReuse prepareReuseOffEdt(
            final Class<?> hostClass,
            final Object atlas,
            final boolean privatePath,
            final BatchDigestCache batchCache) {
        try {
            final long epoch = DOCUMENT_EPOCH.get();
            final HostAccess host = resolve(hostClass);
            final MetadataSnapshot metadata = captureMetadata(host, atlas, privatePath);
            if (metadata == null) {
                return PreparedPageReuse.miss(
                        hostClass, atlas, privatePath, PreparedPageReuse.Kind.UNREADABLE, null, null, batchCache);
            }
            final Object cache = host.cachedAtlasImage.invokeExact(atlas);
            final Record stored = resolveStoredRecord(atlas, cache, metadata);
            if (cache == null) {
                if (!hasOutputs()) {
                    return PreparedPageReuse.miss(
                            hostClass, atlas, privatePath, PreparedPageReuse.Kind.MISS, null, metadata, batchCache);
                }
                final AtlasSignature current = buildSignatureFromMetadata(metadata, batchCache);
                if (current == null) {
                    return PreparedPageReuse.miss(
                            hostClass, atlas, privatePath, PreparedPageReuse.Kind.UNREADABLE, null, null, batchCache);
                }
                publishSourceDigests(epoch, metadata, current);
                final OutputSnapshot output = output(current);
                if (output != null && output.image != null) {
                    final Object copy = copyWritableImage(host, output.image);
                    if (copy != null) {
                        return PreparedPageReuse.supplied(hostClass, atlas, privatePath, copy, current);
                    }
                }
                return PreparedPageReuse.miss(
                        hostClass, atlas, privatePath, PreparedPageReuse.Kind.MISS, current, metadata, batchCache);
            }
            if (stored != null) {
                if (stored.cache != cache || !metadataMatches(metadata, stored.signature)) {
                    return PreparedPageReuse.miss(
                            hostClass, atlas, privatePath, PreparedPageReuse.Kind.MISS, null, metadata, batchCache);
                }
                final AtlasSignature current = buildSignatureFromMetadata(metadata, batchCache);
                if (current == null) {
                    return PreparedPageReuse.miss(
                            hostClass, atlas, privatePath, PreparedPageReuse.Kind.UNREADABLE, null, null, batchCache);
                }
                publishSourceDigests(epoch, metadata, current);
                if (current.equals(stored.signature)) {
                    return PreparedPageReuse.verifiedHit(
                            hostClass, atlas, privatePath, PreparedPageReuse.Kind.HIT, cache, current);
                }
                return PreparedPageReuse.miss(
                        hostClass, atlas, privatePath, PreparedPageReuse.Kind.MISS, current, metadata, batchCache);
            }
            if (!hasOutputs()) {
                return PreparedPageReuse.miss(
                        hostClass, atlas, privatePath, PreparedPageReuse.Kind.MISS, null, metadata, batchCache);
            }
            final AtlasSignature current = buildSignatureFromMetadata(metadata, batchCache);
            if (current == null) {
                return PreparedPageReuse.miss(
                        hostClass, atlas, privatePath, PreparedPageReuse.Kind.UNREADABLE, null, null, batchCache);
            }
            publishSourceDigests(epoch, metadata, current);
            final OutputSnapshot output = output(current);
            if (output == null) {
                return PreparedPageReuse.miss(
                        hostClass, atlas, privatePath, PreparedPageReuse.Kind.MISS, current, metadata, batchCache);
            }
            if (output.digest != null) {
                final BufferedImage installed = bufferedImage(host, cache);
                final String installedDigest = installed == null ? null : pixelDigest(installed);
                if (output.digest.equals(installedDigest)) {
                    return PreparedPageReuse.verifiedHit(
                            hostClass, atlas, privatePath, PreparedPageReuse.Kind.VERIFIED, cache, current);
                }
            }
            if (output.image != null) {
                final Object copy = copyWritableImage(host, output.image);
                if (copy != null) {
                    return PreparedPageReuse.supplied(hostClass, atlas, privatePath, copy, current);
                }
            }
            return PreparedPageReuse.miss(
                    hostClass, atlas, privatePath, PreparedPageReuse.Kind.MISS, current, metadata, batchCache);
        } catch (final Throwable unreadable) {
            FatalErrors.rethrowIfFatal(unreadable);
            return null;
        }
    }

    /**
     * Binds a Phase-2 prepared reuse decision onto the current thread before Phase-3
     * {@code updateTexture} commit.
     *
     * @param prepared prepared page decision from {@link #prepareReuseOffEdt}
     */
    public static void beginPreparedCommit(final PreparedPageReuse prepared) {
        beginPreparedCommit(prepared, null);
    }

    /**
     * Binds a Phase-2 prepared reuse decision and optional batch-shared post-edge-fill digest cache
     * onto the current thread before Phase-3 {@code updateTexture} commit.
     *
     * @param prepared prepared page decision from {@link #prepareReuseOffEdt}
     * @param postEdgeFillDigestCache optional shared per-batch digest cache for async post-commit recording
     */
    public static void beginPreparedCommit(
            final PreparedPageReuse prepared, final BatchDigestCache postEdgeFillDigestCache) {
        if (prepared != null) {
            prepared.postDigestCache = postEdgeFillDigestCache;
        }
        ACTIVE_PREPARED.set(prepared);
    }

    /** Clears the current thread's bound Phase-2 prepared reuse decision after Phase-3 commit. */
    public static void endPreparedCommit() {
        ACTIVE_PREPARED.remove();
    }

    /**
     * Proves every host handle resolves through the loader that defined the patched class.
     *
     * @return {@code null} when all handles resolve, otherwise a diagnostic detail
     * @param hostLoader the host loader
     */
    public static String verifyHostAccess(final ClassLoader hostLoader) {
        // MUST NOT run inside a ClassFileTransformer callback: getMethod on a side class
        // resolves its method signature types, and ModelImageEntry's synthetic constructor
        // references CTextureAtlas — resolving it mid-transform recursively defines the
        // very class being patched; the nested definition bypasses the transformer, wins
        // registration, and the patched outer definition dies on a duplicate-class
        // LinkageError that then fails host admission. The same verification already runs
        // lazily in load() at the first updateTexture call, when the class is fully
        // defined; this entry point exists for tests only.
        try {
            loadSideHandles(hostLoader);
            return null;
        } catch (IllegalStateException unavailable) {
            return String.valueOf(unavailable.getMessage());
        }
    }

    /**
     * Called from the patched {@code updateTexture} before {@code setupCacheImage$cubism}.
     *
     * @return {@code true} only when the installed cache was built for exactly the inputs
     *         that would be drawn now — skipping the rebuild is then pixel-identical
     * @param hostClass the host class
     * @param atlas the atlas
     * @param privatePath whether private path is enabled
     */
    public static boolean tryReuse(final Class<?> hostClass, final Object atlas, final boolean privatePath) {
        PENDING_SINGLE_PAGE.remove();
        try {
            final HostAccess host = resolve(hostClass);
            final PreparedPageReuse prepared = ACTIVE_PREPARED.get();
            if (prepared != null && prepared.matches(hostClass, atlas, privatePath)) {
                final Boolean fastResult = tryPreparedReuse(host, atlas, prepared);
                if (fastResult != null) {
                    return fastResult;
                }
            }
            final long epoch = DOCUMENT_EPOCH.get();
            final MetadataSnapshot metadata = captureMetadata(host, atlas, privatePath);
            if (metadata == null) {
                nextGeneration(atlas);
                RECORDS.remove(atlas);
                return report(atlas, "miss:unreadable-signature");
            }
            final Object cache = host.cachedAtlasImage.invokeExact(atlas);
            final Record stored = resolveStoredRecord(atlas, cache, metadata);
            if (cache == null) {
                // Fresh deep copies arrive with no cache at all; when a recorded build
                // for the same inputs still retains its output image, install a copy of
                // it — the rebuild would reproduce those exact pixels.
                if (hasOutputs()) {
                    final SharedSignatureResult sigResult = buildSignatureWithSharedCache(metadata, epoch);
                    if (sigResult.status == SharedSignatureStatus.UNREADABLE) {
                        nextGeneration(atlas);
                        RECORDS.remove(atlas);
                        return report(atlas, "miss:unreadable-signature");
                    }
                    if (sigResult.status == SharedSignatureStatus.EDT_BUDGET_EXCEEDED) {
                        nextGeneration(atlas);
                        RECORDS.remove(atlas);
                        PENDING_SINGLE_PAGE.set(new PendingSinglePage(hostClass, atlas, privatePath, metadata));
                        return report(atlas, "miss:edt-pixel-budget");
                    }
                    final AtlasSignature current = sigResult.signature;
                    final OutputSnapshot output = output(current);
                    if (output != null && output.image != null && supply(host, atlas, output.image)) {
                        nextGeneration(atlas);
                        RECORDS.put(atlas, new Record(host.cachedAtlasImage.invokeExact(atlas), current));
                        return report(atlas, "reuse:supplied");
                    }
                }
                nextGeneration(atlas);
                RECORDS.remove(atlas);
                PENDING_SINGLE_PAGE.set(new PendingSinglePage(hostClass, atlas, privatePath, metadata));
                return report(atlas, stored == null ? "miss:no-cache" : "miss:cache-cleared");
            }
            if (stored != null) {
                if (stored.cache != cache) {
                    nextGeneration(atlas);
                    RECORDS.remove(atlas);
                    PENDING_SINGLE_PAGE.set(new PendingSinglePage(hostClass, atlas, privatePath, metadata));
                    return report(atlas, "miss:cache-replaced");
                }
                if (!metadataMatches(metadata, stored.signature)) {
                    nextGeneration(atlas);
                    RECORDS.remove(atlas);
                    PENDING_SINGLE_PAGE.set(new PendingSinglePage(hostClass, atlas, privatePath, metadata));
                    return report(atlas, "miss:signature-changed");
                }
                final SharedSignatureResult sigResult = buildSignatureWithSharedCache(metadata, epoch);
                if (sigResult.status == SharedSignatureStatus.UNREADABLE) {
                    nextGeneration(atlas);
                    RECORDS.remove(atlas);
                    return report(atlas, "miss:unreadable-signature");
                }
                if (sigResult.status == SharedSignatureStatus.EDT_BUDGET_EXCEEDED) {
                    nextGeneration(atlas);
                    RECORDS.remove(atlas);
                    PENDING_SINGLE_PAGE.set(new PendingSinglePage(hostClass, atlas, privatePath, metadata));
                    return report(atlas, "miss:edt-pixel-budget");
                }
                final AtlasSignature current = sigResult.signature;
                if (current.equals(stored.signature)) {
                    host.setDirty.invokeExact(atlas, false);
                    return report(atlas, "reuse");
                }
                nextGeneration(atlas);
                RECORDS.remove(atlas);
                PENDING_SINGLE_PAGE.set(new PendingSinglePage(hostClass, atlas, privatePath, metadata));
                return report(atlas, "miss:signature-changed");
            }
            // Unknown instance with an installed cache — a deep copy carrying the
            // source's pixels. Look up OUTPUTS first (matching prepareReuseOffEdt) so
            // an unrecorded build never pays for scanning the installed atlas page.
            if (hasOutputs()) {
                final SharedSignatureResult sigResult = buildSignatureWithSharedCache(metadata, epoch);
                if (sigResult.status == SharedSignatureStatus.UNREADABLE) {
                    nextGeneration(atlas);
                    return report(atlas, "miss:unreadable-signature");
                }
                if (sigResult.status == SharedSignatureStatus.EDT_BUDGET_EXCEEDED) {
                    nextGeneration(atlas);
                    PENDING_SINGLE_PAGE.set(new PendingSinglePage(hostClass, atlas, privatePath, metadata));
                    return report(atlas, "miss:edt-pixel-budget");
                }
                final AtlasSignature current = sigResult.signature;
                final OutputSnapshot output = output(current);
                if (output == null) {
                    nextGeneration(atlas);
                    PENDING_SINGLE_PAGE.set(new PendingSinglePage(hostClass, atlas, privatePath, metadata));
                    return report(atlas, "miss:first-build");
                }
                if (output.digest != null) {
                    final BufferedImage installed = bufferedImage(host, cache);
                    final long installedPixels =
                            installed == null ? 0L : (long) installed.getWidth() * installed.getHeight();
                    if (installed != null
                            && installedPixels > 0L
                            && sigResult.uncachedPixels + installedPixels > maxEdtScanPixels) {
                        nextGeneration(atlas);
                        PENDING_SINGLE_PAGE.set(new PendingSinglePage(hostClass, atlas, privatePath, metadata));
                        return report(atlas, "miss:edt-pixel-budget");
                    }
                    final String installedDigest = installed == null ? null : pixelDigest(installed);
                    if (output.digest.equals(installedDigest)) {
                        nextGeneration(atlas);
                        RECORDS.put(atlas, new Record(cache, current));
                        host.setDirty.invokeExact(atlas, false);
                        return report(atlas, "reuse:content");
                    }
                }
                if (output.image != null && supply(host, atlas, output.image)) {
                    nextGeneration(atlas);
                    RECORDS.put(atlas, new Record(host.cachedAtlasImage.invokeExact(atlas), current));
                    return report(atlas, "reuse:supplied");
                }
                nextGeneration(atlas);
                PENDING_SINGLE_PAGE.set(new PendingSinglePage(hostClass, atlas, privatePath, metadata));
                return report(atlas, "miss:cache-content-differs");
            }
            nextGeneration(atlas);
            PENDING_SINGLE_PAGE.set(new PendingSinglePage(hostClass, atlas, privatePath, metadata));
            return report(atlas, "miss:first-build");
        } catch (Throwable unreadable) {
            FatalErrors.rethrowIfFatal(unreadable);
            PENDING_SINGLE_PAGE.remove();
            return report(atlas, "miss:exception");
        }
    }

    /**
     * Called from the patched {@code updateTexture} immediately after
     * {@code setupCacheImage$cubism} returns normally, recording the signature the freshly
     * built cache was produced from. A failed rebuild never reaches this call, so no stale
     * signature can be recorded for an aborted build.
     *
     * @param hostClass the host class
     * @param atlas the atlas
     * @param privatePath whether private path is enabled
     */
    public static void rebuilt(final Class<?> hostClass, final Object atlas, final boolean privatePath) {
        final PendingSinglePage pending = PENDING_SINGLE_PAGE.get();
        PENDING_SINGLE_PAGE.remove();
        try {
            final HostAccess host = resolve(hostClass);
            final Object cache = host.cachedAtlasImage.invokeExact(atlas);
            final PreparedPageReuse prepared = ACTIVE_PREPARED.get();
            if (prepared != null && prepared.matches(hostClass, atlas, privatePath)) {
                if (cache == null) {
                    RECORDS.remove(atlas);
                    nextGeneration(atlas);
                    return;
                }
                rebuiltPrepared(host, atlas, cache, prepared);
                return;
            }
            RECORDS.remove(atlas);
            final long generation = nextGeneration(atlas);
            if (cache == null) {
                return;
            }
            final long epoch = DOCUMENT_EPOCH.get();
            final MetadataSnapshot metadata = pending != null && pending.matches(hostClass, atlas, privatePath)
                    ? pending.metadata
                    : captureMetadata(host, atlas, privatePath);
            if (metadata == null) {
                return;
            }
            if (privatePath) {
                invalidateSourceDigests(metadata);
            }
            final Object resWritable = host.resImage.invokeExact(cache);
            final BufferedImage produced = resWritable == null ? null : bufferedImageFromWritable(host, resWritable);
            submitAsyncRecord(
                    host,
                    atlas,
                    cache,
                    resWritable,
                    produced,
                    metadata,
                    null,
                    newBatchDigestCache(),
                    generation,
                    epoch);
        } catch (Throwable unrecordable) {
            FatalErrors.rethrowIfFatal(unrecordable);
            // Losing the record only loses reuse; the host rebuild stays correct.
        }
    }

    private static Boolean tryPreparedReuse(final HostAccess host, final Object atlas, final PreparedPageReuse prepared)
            throws Throwable {
        switch (prepared.kind) {
            case HIT -> {
                if (host.cachedAtlasImage.invokeExact(atlas) == prepared.expectedCache) {
                    host.setDirty.invokeExact(atlas, false);
                    return report(atlas, "reuse");
                }
                return null;
            }
            case VERIFIED -> {
                if (host.cachedAtlasImage.invokeExact(atlas) == prepared.expectedCache) {
                    nextGeneration(atlas);
                    RECORDS.put(atlas, new Record(prepared.expectedCache, prepared.signature));
                    host.setDirty.invokeExact(atlas, false);
                    return report(atlas, "reuse:content");
                }
                return null;
            }
            case SUPPLIED -> {
                final Object copy = prepared.takeSuppliedWritable();
                if (installSuppliedWritable(host, atlas, copy)) {
                    nextGeneration(atlas);
                    RECORDS.put(atlas, new Record(host.cachedAtlasImage.invokeExact(atlas), prepared.signature));
                    return report(atlas, "reuse:supplied");
                }
                return null;
            }
            case MISS -> {
                nextGeneration(atlas);
                RECORDS.remove(atlas);
                return report(atlas, "miss:prepared");
            }
            case UNREADABLE -> {
                nextGeneration(atlas);
                RECORDS.remove(atlas);
                return report(atlas, "miss:unreadable-signature");
            }
        }
        return null;
    }

    private static void rebuiltPrepared(
            final HostAccess host, final Object atlas, final Object cache, final PreparedPageReuse prepared)
            throws Throwable {
        final Object resWritable = host.resImage.invokeExact(cache);
        RECORDS.remove(atlas);
        final long generation = nextGeneration(atlas);
        if (prepared.kind == PreparedPageReuse.Kind.UNREADABLE) {
            return;
        }
        final long epoch = DOCUMENT_EPOCH.get();
        final MetadataSnapshot metadata =
                prepared.metadata != null ? prepared.metadata : captureMetadata(host, atlas, prepared.privatePath);
        final AtlasSignature reusableSignature = resolveReusableSignature(prepared, metadata);
        if (reusableSignature == null && metadata == null) {
            return;
        }
        final BufferedImage produced = resWritable == null ? null : bufferedImageFromWritable(host, resWritable);
        final BatchDigestCache digestCache =
                prepared.postDigestCache != null ? prepared.postDigestCache : newBatchDigestCache();
        if (reusableSignature == null && prepared.preDigestCache != null) {
            if (!prepared.privatePath) {
                digestCache.seedUnmodifiedFrom(prepared.preDigestCache, null);
            } else if (prepared.edgeFillTracked) {
                digestCache.seedUnmodifiedFrom(prepared.preDigestCache, prepared.edgeFillModifiedSources);
            }
        }
        if (prepared.privatePath) {
            if (prepared.edgeFillTracked) {
                invalidateSourceDigests(prepared.edgeFillModifiedSources);
            } else {
                invalidateSourceDigests(metadata);
            }
        }
        submitAsyncRecord(
                host, atlas, cache, resWritable, produced, metadata, reusableSignature, digestCache, generation, epoch);
    }

    private static AtlasSignature resolveReusableSignature(
            final PreparedPageReuse prepared, final MetadataSnapshot metadata) {
        if (prepared.signature == null) {
            return null;
        }
        if (!prepared.privatePath) {
            return prepared.signature;
        }
        if (!prepared.edgeFillTracked) {
            return null;
        }
        final Set<BufferedImage> modified = prepared.edgeFillModifiedSources;
        if (modified == null || modified.isEmpty()) {
            return prepared.signature;
        }
        if (metadata == null) {
            return null;
        }
        for (final EntrySnapshot entry : metadata.entries) {
            if (entry.pixels != null && modified.contains(entry.pixels)) {
                return null;
            }
        }
        return prepared.signature;
    }

    private static void submitAsyncRecord(
            final HostAccess host,
            final Object atlas,
            final Object cache,
            final Object resWritable,
            final BufferedImage produced,
            final MetadataSnapshot metadata,
            final AtlasSignature reusableSignature,
            final BatchDigestCache digestCache,
            final long generation,
            final long epoch) {
        final CompletableFuture<Void> completion = new CompletableFuture<>();
        final CompletableFuture<Record> recordFuture = new CompletableFuture<>();
        final InFlightRecord inFlight =
                new InFlightRecord(cache, generation, epoch, metadata, reusableSignature, recordFuture);
        IN_FLIGHT_RECORDS.add(completion);
        IN_FLIGHT_ATLAS_RECORDS.put(atlas, inFlight);
        try {
            ASYNC_RECORD_EXECUTOR.execute(() -> {
                Record committed = null;
                try {
                    committed = completeAsyncRecord(
                            host,
                            atlas,
                            cache,
                            resWritable,
                            produced,
                            metadata,
                            reusableSignature,
                            digestCache,
                            generation,
                            epoch);
                } catch (final Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                } finally {
                    removeInFlightIfSame(atlas, inFlight);
                    recordFuture.complete(committed);
                    IN_FLIGHT_RECORDS.remove(completion);
                    completion.complete(null);
                }
            });
        } catch (final RejectedExecutionException rejected) {
            removeInFlightIfSame(atlas, inFlight);
            recordFuture.complete(null);
            IN_FLIGHT_RECORDS.remove(completion);
            completion.complete(null);
        }
    }

    private static Record completeAsyncRecord(
            final HostAccess host,
            final Object atlas,
            final Object cache,
            final Object resWritable,
            final BufferedImage produced,
            final MetadataSnapshot metadata,
            final AtlasSignature reusableSignature,
            final BatchDigestCache digestCache,
            final long generation,
            final long epoch)
            throws Throwable {
        if (DOCUMENT_EPOCH.get() != epoch || currentGeneration(atlas) != generation) {
            return null;
        }
        final AtlasSignature signature =
                reusableSignature != null ? reusableSignature : buildSignatureFromMetadata(metadata, digestCache);
        if (signature == null) {
            return null;
        }
        if (DOCUMENT_EPOCH.get() != epoch || currentGeneration(atlas) != generation) {
            return null;
        }
        publishSourceDigests(epoch, metadata, signature);
        final String outputDigest = produced == null ? null : pixelDigest(produced);
        final long outputBytes =
                produced == null ? 0L : (long) produced.getWidth() * produced.getHeight() * BYTES_PER_PIXEL;
        synchronized (OUTPUTS) {
            if (DOCUMENT_EPOCH.get() != epoch || currentGeneration(atlas) != generation) {
                return null;
            }
            if (host.cachedAtlasImage.invokeExact(atlas) != cache) {
                return null;
            }
            final Record record = new Record(cache, signature);
            RECORDS.put(atlas, record);
            if (produced != null) {
                recordOutputLocked(atlas, signature, outputDigest, resWritable, outputBytes);
            }
            return record;
        }
    }

    private static Record resolveStoredRecord(final Object atlas, final Object cache, final MetadataSnapshot metadata) {
        final Record stored = RECORDS.get(atlas);
        if (cache == null || (stored != null && stored.cache == cache)) {
            return stored;
        }
        final InFlightRecord inFlight = IN_FLIGHT_ATLAS_RECORDS.get(atlas);
        if (inFlight == null) {
            // Re-check RECORDS in case completeAsyncRecord published and removed inFlight concurrently.
            final Record refreshed = RECORDS.get(atlas);
            return refreshed != null ? refreshed : stored;
        }
        if (inFlight.cache != cache
                || inFlight.epoch != DOCUMENT_EPOCH.get()
                || inFlight.generation != currentGeneration(atlas)
                || !inFlight.matchesMetadata(metadata)) {
            return stored;
        }
        final Record resolved = inFlight.future.join();
        if (resolved != null
                && resolved.cache == cache
                && inFlight.epoch == DOCUMENT_EPOCH.get()
                && inFlight.generation == currentGeneration(atlas)) {
            return resolved;
        }
        final Record refreshed = RECORDS.get(atlas);
        return refreshed != null ? refreshed : stored;
    }

    private static void removeInFlightIfSame(final Object atlas, final InFlightRecord expected) {
        synchronized (IN_FLIGHT_ATLAS_RECORDS) {
            if (IN_FLIGHT_ATLAS_RECORDS.get(atlas) == expected) {
                IN_FLIGHT_ATLAS_RECORDS.remove(atlas);
            }
        }
    }

    private static void cancelInFlightForAtlas(final Object atlas) {
        final InFlightRecord previous;
        synchronized (IN_FLIGHT_ATLAS_RECORDS) {
            previous = IN_FLIGHT_ATLAS_RECORDS.remove(atlas);
        }
        if (previous != null) {
            previous.future.complete(null);
        }
    }

    private static void cancelAllInFlightRecords() {
        final List<InFlightRecord> active;
        synchronized (IN_FLIGHT_ATLAS_RECORDS) {
            if (IN_FLIGHT_ATLAS_RECORDS.isEmpty()) {
                return;
            }
            active = new ArrayList<>(IN_FLIGHT_ATLAS_RECORDS.values());
            IN_FLIGHT_ATLAS_RECORDS.clear();
        }
        for (final InFlightRecord record : active) {
            record.future.complete(null);
        }
    }

    private static long nextGeneration(final Object atlas) {
        cancelInFlightForAtlas(atlas);
        synchronized (GENERATIONS) {
            return GENERATIONS
                    .computeIfAbsent(atlas, ignored -> new AtomicLong())
                    .incrementAndGet();
        }
    }

    private static long currentGeneration(final Object atlas) {
        synchronized (GENERATIONS) {
            final AtomicLong generation = GENERATIONS.get(atlas);
            return generation == null ? 0L : generation.get();
        }
    }

    /**
     * One bounded diagnostic per {@code updateTexture} decision. Calls are rare (one per
     * page per rebuild request), so the volume stays at a handful of lines per session.
     * Verdicts are written only to the opted-in {@code turboism.atlasCacheReuse.evidenceFile}
     * for validation runs. Production must not leak routine decisions into the native log.
     */
    private static boolean report(final Object atlas, final String verdict) {
        final String line = "[turboism] atlas-cache-reuse " + verdict
                + " atlas=" + Integer.toHexString(System.identityHashCode(atlas))
                + " loader="
                + Integer.toHexString(System.identityHashCode(atlas.getClass().getClassLoader()))
                + " thread=" + Thread.currentThread().getName();
        final String evidence = evidenceFile;
        if (evidence != null) {
            try {
                java.nio.file.Files.writeString(
                        java.nio.file.Path.of(evidence),
                        line + System.lineSeparator(),
                        java.nio.file.StandardOpenOption.CREATE,
                        java.nio.file.StandardOpenOption.APPEND);
            } catch (Throwable ignored) {
                FatalErrors.rethrowIfFatal(ignored);
                // Evidence capture must never affect the guard decision.
            }
        }
        return verdict.startsWith("reuse");
    }

    private static boolean hasOutputs() {
        synchronized (OUTPUTS) {
            return !OUTPUTS.isEmpty();
        }
    }

    private static OutputSnapshot output(final Object signature) {
        synchronized (OUTPUTS) {
            final Output found = OUTPUTS.get(signature);
            if (found == null) {
                return null;
            }
            final Object retained = found.retainedImage();
            if (found.hasImageRef() && retained == null) {
                retainedBytes = Math.max(0L, retainedBytes - found.bytes);
                OUTPUTS.put(signature, new Output(found.digest, (SoftReference<Object>) null, 0L));
            }
            return new OutputSnapshot(found.digest, retained);
        }
    }

    /**
     * Records the output a build produced while holding the {@link #OUTPUTS} monitor, retaining
     * a {@link SoftReference} to the {@code CWritableImage} so a later instance with the same
     * signature can be supplied a copy while still allowing GC reclamation under memory pressure.
     * Rebuilding the same atlas page with a new signature immediately releases that page's prior
     * retained image while preserving its lightweight digest. Retained bytes are bounded by
     * {@link #retainedBudget()} and evicted in LRU access order.
     */
    private static void recordOutputLocked(
            final Object atlas, final Object signature, final String digest, final Object image, final long bytes) {
        Object supersededSignature = null;
        if (atlas != null) {
            final Object previousSig = PAGE_LATEST_SIGNATURES.put(atlas, signature);
            if (previousSig != null
                    && !previousSig.equals(signature)
                    && !PAGE_LATEST_SIGNATURES.containsValue(previousSig)) {
                supersededSignature = previousSig;
            }
        }
        sweepOutputsLocked(supersededSignature);
        final Output previous = OUTPUTS.remove(signature);
        if (previous != null) {
            retainedBytes = Math.max(0L, retainedBytes - previous.bytes);
            previous.clearImageRef();
        }
        final long budget = maxRetainedBytes;
        final boolean retain = image != null && bytes <= budget;
        OUTPUTS.put(signature, new Output(digest, retain ? image : null, retain ? bytes : 0L));
        if (retain) {
            retainedBytes += bytes;
        }
        final Iterator<Map.Entry<Object, Output>> eldest = OUTPUTS.entrySet().iterator();
        while (retainedBytes > budget && eldest.hasNext()) {
            final Map.Entry<Object, Output> entry = eldest.next();
            final Output val = entry.getValue();
            if (!val.hasImageRef()) {
                continue;
            }
            retainedBytes = Math.max(0L, retainedBytes - val.bytes);
            val.clearImageRef();
            entry.setValue(new Output(val.digest, (SoftReference<Object>) null, 0L));
        }
        final Iterator<Map.Entry<Object, Output>> excess = OUTPUTS.entrySet().iterator();
        while (OUTPUTS.size() > MAX_OUTPUTS && excess.hasNext()) {
            final Map.Entry<Object, Output> entry = excess.next();
            final Output val = entry.getValue();
            if (val.hasImageRef()) {
                retainedBytes = Math.max(0L, retainedBytes - val.bytes);
                val.clearImageRef();
            }
            excess.remove();
        }
    }

    private static void sweepOutputsLocked(final Object releaseSignature) {
        for (final Map.Entry<Object, Output> entry : OUTPUTS.entrySet()) {
            final Output val = entry.getValue();
            if (!val.hasImageRef()) {
                continue;
            }
            if ((releaseSignature != null && releaseSignature.equals(entry.getKey())) || val.retainedImage() == null) {
                retainedBytes = Math.max(0L, retainedBytes - val.bytes);
                val.clearImageRef();
                entry.setValue(new Output(val.digest, (SoftReference<Object>) null, 0L));
            }
        }
    }

    /**
     * Installs a {@code CWritableImage.copyAs} duplicate of a recorded output as this
     * atlas's cache — the same deep copy {@code CTextureAtlas.reinit} performs
     * ({@code copyAs(null, true)} wrapped in {@code new CImageResource(image,
     * DEFAULT_COLOR_TYPE, false)}). A fresh copy is mandatory: the installed resource is
     * per-atlas mutable state and must never be aliased between instances.
     *
     * @return {@code true} when the supplied resource is installed
     */
    private static Object copyWritableImage(final HostAccess host, final Object image) {
        try {
            return host.wiCopyAs.invokeExact(image, (Object) null, true);
        } catch (Throwable uncopied) {
            FatalErrors.rethrowIfFatal(uncopied);
            return null;
        }
    }

    private static boolean installSuppliedWritable(final HostAccess host, final Object atlas, final Object copy) {
        if (copy == null) {
            return false;
        }
        try {
            final Object resource = host.resCtor.invokeExact(copy, host.defaultColorType, false);
            host.setCachedAtlasImage.invokeExact(atlas, resource);
            if (host.cachedAtlasImage.invokeExact(atlas) != resource) return false;
            // Post-build parity: setupCacheImage$cubism's tail clears the dirty flag
            // after installing the cache; the supplied output is that same end state.
            host.setDirty.invokeExact(atlas, false);
            return true;
        } catch (Throwable unsupplied) {
            FatalErrors.rethrowIfFatal(unsupplied);
            return false;
        }
    }

    private static boolean supply(final HostAccess host, final Object atlas, final Object image) {
        return installSuppliedWritable(host, atlas, copyWritableImage(host, image));
    }

    /**
     * Retained-pixel ceiling: an explicit {@code turboism.atlasCacheReuse.retainedImageBytes}
     * wins; otherwise one sixteenth of the maximum heap, capped at 256 MiB. The retained pages
     * only accelerate a rebuild that the host can always perform, so they must never be a
     * meaningful share of the heap the document itself needs.
     */
    static long retainedBudget() {
        final String override = System.getProperty(RETAINED_IMAGE_BYTES_PROPERTY);
        if (override != null) return Math.max(0L, Long.parseLong(override));
        return Math.min(DEFAULT_MAX_RETAINED_BYTES, Runtime.getRuntime().maxMemory() / MAX_HEAP_DIVISOR);
    }

    /**
     * Synchronous EDT pixel-scan protection threshold for single-page reuse:
     * an explicit {@code turboism.atlasCacheReuse.maxEdtScanPixels} wins; otherwise 1M pixels.
     */
    static long edtScanPixelBudget() {
        final String override = System.getProperty(EDT_SCAN_PIXELS_PROPERTY);
        if (override != null) return Math.max(0L, Long.parseLong(override));
        return DEFAULT_MAX_EDT_SCAN_PIXELS;
    }

    /**
     * Drops every retained page output and document-scoped source digest cache. Retained pixels
     * are per-document reuse state: the {@code CTextureAtlas} instances they were produced for are
     * reachable only from the open document, so keeping the copies afterwards pins a closed
     * document's images. Called when a model document closes and when the installation is closed;
     * the per-instance signature records stay, so an atlas that is still alive keeps hitting its
     * own cache.
     */
    public static void releaseRetainedOutputs() {
        synchronized (OUTPUTS) {
            DOCUMENT_EPOCH.incrementAndGet();
            OUTPUTS.clear();
            PAGE_LATEST_SIGNATURES.clear();
            retainedBytes = 0;
        }
        synchronized (DOCUMENT_SOURCE_DIGESTS) {
            DOCUMENT_SOURCE_DIGESTS.clear();
        }
        cancelAllInFlightRecords();
    }

    /** Test-only visibility into the record table size. */
    static int recordCount() {
        return RECORDS.size();
    }

    /** Test-only visibility into the output-digest table size. */
    static int outputCount() {
        synchronized (OUTPUTS) {
            return OUTPUTS.size();
        }
    }

    /** Test-only visibility into the currently tracked retained image byte total. */
    static long retainedBytes() {
        synchronized (OUTPUTS) {
            sweepOutputsLocked(null);
            return retainedBytes;
        }
    }

    /** Test-only visibility into how many outputs currently retain a live soft image reference. */
    static int retainedImageCount() {
        synchronized (OUTPUTS) {
            sweepOutputsLocked(null);
            int count = 0;
            for (final Output output : OUTPUTS.values()) {
                if (output.retainedImage() != null) {
                    count++;
                }
            }
            return count;
        }
    }

    /** Test-only visibility into the document-scoped source image digest cache size. */
    static int sourceDigestCacheSize() {
        synchronized (DOCUMENT_SOURCE_DIGESTS) {
            return DOCUMENT_SOURCE_DIGESTS.size();
        }
    }

    /** Test-only simulation of GC clearing all soft-referenced retained atlas images. */
    static void clearSoftImageRefsForTest() {
        synchronized (OUTPUTS) {
            for (final Output output : OUTPUTS.values()) {
                output.clearImageRef();
            }
        }
    }

    /** Test-only override of the retained image byte ceiling. */
    static void setMaxRetainedBytesForTest(final long bytes) {
        maxRetainedBytes = Math.max(0L, bytes);
    }

    /** Test-only override of the synchronous EDT pixel-scan threshold. */
    static void setMaxEdtScanPixelsForTest(final long pixels) {
        maxEdtScanPixels = Math.max(0L, pixels);
    }

    /** Test-only removal of all recorded signatures. */
    static void clearRecords() {
        RECORDS.clear();
        releaseRetainedOutputs();
        PENDING_SINGLE_PAGE.remove();
        maxRetainedBytes = retainedBudget();
        maxEdtScanPixels = edtScanPixelBudget();
    }

    /** Barrier waiting for all currently submitted async cache-record tasks to finish. */
    public static void awaitPendingAsyncRecords() {
        final List<CompletableFuture<Void>> snapshot = new ArrayList<>(IN_FLIGHT_RECORDS);
        if (snapshot.isEmpty()) {
            return;
        }
        CompletableFuture.allOf(snapshot.toArray(new CompletableFuture<?>[0])).join();
    }

    /** Test-only visibility into whether a single-page ThreadLocal snapshot is bound. */
    static boolean hasPendingSinglePage() {
        return PENDING_SINGLE_PAGE.get() != null;
    }

    /**
     * Captures lightweight structural metadata for an atlas page without accessing any pixel
     * raster arrays.
     */
    private static MetadataSnapshot captureMetadata(
            final HostAccess host, final Object atlas, final boolean privatePath) throws Throwable {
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
    private static boolean metadataMatches(final MetadataSnapshot metadata, final AtlasSignature signature) {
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

    private static boolean metadataMatches(final MetadataSnapshot current, final MetadataSnapshot recorded) {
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

    /**
     * Builds an input signature on single-page reuse paths by reusing the document-scoped
     * source image digest cache and bounding synchronous uncached pixel scans on the calling thread.
     */
    private static SharedSignatureResult buildSignatureWithSharedCache(
            final MetadataSnapshot metadata, final long epoch) {
        if (metadata == null) {
            return SharedSignatureResult.unreadable();
        }
        final Map<BufferedImage, Long> resolved = new IdentityHashMap<>(metadata.entries.size());
        final Map<BufferedImage, EntrySnapshot> uncached = new IdentityHashMap<>();
        long uncachedPixels = 0L;
        final long budget = maxEdtScanPixels;
        for (final EntrySnapshot snapshot : metadata.entries) {
            final BufferedImage img = snapshot.pixels;
            if (img == null || resolved.containsKey(img) || uncached.containsKey(img)) {
                continue;
            }
            final Long cached = lookupDocumentSourceDigest(img, snapshot.version, snapshot.width, snapshot.height);
            if (cached != null) {
                resolved.put(img, cached);
                continue;
            }
            final long pixels = (long) snapshot.width * snapshot.height;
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
            final BatchDigestCache localCache = newBatchDigestCache();
            for (final Map.Entry<BufferedImage, EntrySnapshot> entry : uncached.entrySet()) {
                final Long digest = localCache.digestOf(entry.getKey());
                if (digest == null) {
                    return SharedSignatureResult.unreadable();
                }
                resolved.put(entry.getKey(), digest);
            }
        }
        final List<EntryTerm> terms = new ArrayList<>(metadata.entries.size());
        for (final EntrySnapshot snapshot : metadata.entries) {
            final ModelImageTerm imageTerm;
            if (snapshot.pixels == null) {
                imageTerm = null;
            } else {
                final Long digest = resolved.get(snapshot.pixels);
                if (digest == null) {
                    return SharedSignatureResult.unreadable();
                }
                imageTerm = new ModelImageTerm(snapshot.version, snapshot.width, snapshot.height, digest);
            }
            terms.add(new EntryTerm(snapshot.guid, snapshot.transform, imageTerm));
        }
        final AtlasSignature signature =
                new AtlasSignature(metadata.width, metadata.height, metadata.privatePath, List.copyOf(terms));
        if (!uncached.isEmpty()) {
            publishSourceDigests(epoch, metadata, signature);
        }
        return SharedSignatureResult.ready(signature, uncachedPixels);
    }

    private static Long lookupDocumentSourceDigest(
            final BufferedImage image, final Object version, final int width, final int height) {
        synchronized (DOCUMENT_SOURCE_DIGESTS) {
            final VersionedDigest entry = DOCUMENT_SOURCE_DIGESTS.get(image);
            if (entry != null
                    && Objects.equals(entry.version, version)
                    && entry.width == width
                    && entry.height == height) {
                return entry.digest;
            }
            return null;
        }
    }

    private static void publishSourceDigests(
            final long epoch, final MetadataSnapshot metadata, final AtlasSignature signature) {
        if (metadata == null || signature == null || metadata.entries.size() != signature.entries.size()) {
            return;
        }
        synchronized (DOCUMENT_SOURCE_DIGESTS) {
            if (DOCUMENT_EPOCH.get() != epoch) {
                return;
            }
            for (int i = 0; i < metadata.entries.size(); i++) {
                final EntrySnapshot snap = metadata.entries.get(i);
                final EntryTerm term = signature.entries.get(i);
                if (snap.pixels != null && term.modelImage != null) {
                    DOCUMENT_SOURCE_DIGESTS.put(
                            snap.pixels,
                            new VersionedDigest(snap.version, snap.width, snap.height, term.modelImage.pixelDigest));
                }
            }
        }
    }

    private static void invalidateSourceDigests(final MetadataSnapshot metadata) {
        if (metadata == null || metadata.entries.isEmpty()) {
            return;
        }
        synchronized (DOCUMENT_SOURCE_DIGESTS) {
            for (final EntrySnapshot snapshot : metadata.entries) {
                if (snapshot.pixels != null) {
                    DOCUMENT_SOURCE_DIGESTS.remove(snapshot.pixels);
                }
            }
        }
    }

    private static void invalidateSourceDigests(final Set<BufferedImage> modifiedSources) {
        if (modifiedSources == null || modifiedSources.isEmpty()) {
            return;
        }
        synchronized (DOCUMENT_SOURCE_DIGESTS) {
            for (final BufferedImage img : modifiedSources) {
                if (img != null) {
                    DOCUMENT_SOURCE_DIGESTS.remove(img);
                }
            }
        }
    }

    /**
     * Computes full source-image pixel digests from a previously captured structural metadata
     * snapshot, deduplicating shared {@code BufferedImage} instances via {@code batchCache} and
     * hashing multiple uncached source textures in parallel across a bounded daemon worker pool.
     */
    private static AtlasSignature buildSignatureFromMetadata(
            final MetadataSnapshot metadata, final BatchDigestCache batchCache) {
        if (metadata == null) {
            return null;
        }
        final BatchDigestCache effectiveCache = batchCache != null ? batchCache : newBatchDigestCache();
        precomputeUncachedDigestsParallel(metadata.entries, effectiveCache);
        final List<EntryTerm> terms = new ArrayList<>(metadata.entries.size());
        for (final EntrySnapshot snapshot : metadata.entries) {
            final ModelImageTerm imageTerm;
            if (snapshot.pixels == null) {
                imageTerm = null;
            } else {
                final Long digest = effectiveCache.digestOf(snapshot.pixels);
                if (digest == null) {
                    return null;
                }
                imageTerm = new ModelImageTerm(snapshot.version, snapshot.width, snapshot.height, digest);
            }
            terms.add(new EntryTerm(snapshot.guid, snapshot.transform, imageTerm));
        }
        return new AtlasSignature(metadata.width, metadata.height, metadata.privatePath, List.copyOf(terms));
    }

    private static void precomputeUncachedDigestsParallel(
            final List<EntrySnapshot> entries, final BatchDigestCache cache) {
        if (entries.size() < MIN_PARALLEL_DIGEST_IMAGES || PIXEL_DIGEST_WORKERS <= 1) {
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
        if (uncached.size() < MIN_PARALLEL_DIGEST_IMAGES) {
            return;
        }
        final List<CompletableFuture<Void>> futures = new ArrayList<>(uncached.size());
        for (final BufferedImage img : uncached) {
            try {
                futures.add(CompletableFuture.runAsync(() -> cache.digestOf(img), PIXEL_DIGEST_EXECUTOR));
            } catch (final RejectedExecutionException saturated) {
                cache.digestOf(img);
            }
        }
        if (!futures.isEmpty()) {
            CompletableFuture.allOf(futures.toArray(new CompletableFuture<?>[0]))
                    .join();
        }
    }

    private static BufferedImage bufferedImage(final HostAccess host, final Object resource) throws Throwable {
        final Object writable = host.resImage.invokeExact(resource);
        return writable == null ? null : bufferedImageFromWritable(host, writable);
    }

    private static BufferedImage bufferedImageFromWritable(final HostAccess host, final Object writable)
            throws Throwable {
        final Object image = host.wiBuffered.invokeExact(writable);
        return image instanceof BufferedImage buffered ? buffered : null;
    }

    /** Builds a bit-exact canonical affine key without string allocation; returns null if unreadable. */
    private static AffineKey matrixKey(final HostAccess host, final Object affine) throws Throwable {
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

    private static Long computePixelDigest(final BufferedImage image) {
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

    private static String formatHex64(final long value) {
        final char[] hex = new char[HEX_DIGITS_PER_LONG];
        long remaining = value;
        for (int i = HEX_DIGITS_PER_LONG - 1; i >= 0; i--) {
            hex[i] = Character.forDigit((int) (remaining & NIBBLE_MASK), HEX_RADIX);
            remaining >>>= NIBBLE_BITS;
        }
        return new String(hex);
    }

    private record AtlasSignature(int width, int height, boolean privatePath, List<EntryTerm> entries) {}

    private record EntryTerm(String guid, AffineKey transform, ModelImageTerm modelImage) {}

    private record ModelImageTerm(Object version, int width, int height, long pixelDigest) {}

    private record EntrySnapshot(
            String guid, AffineKey transform, Object version, int width, int height, BufferedImage pixels) {}

    private record MetadataSnapshot(int width, int height, boolean privatePath, List<EntrySnapshot> entries) {}

    private record PendingSinglePage(
            Class<?> atlasClass, Object atlas, boolean privatePath, MetadataSnapshot metadata) {
        private boolean matches(final Class<?> targetClass, final Object targetAtlas, final boolean targetPrivate) {
            return this.atlasClass == targetClass && this.atlas == targetAtlas && this.privatePath == targetPrivate;
        }
    }

    private record AffineKey(int m0, int m1, int m2, int m3, int m4, int m5) {}

    private static HostAccess resolve(final Class<?> hostClass) {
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

    private static HostAccess load(final Class<?> atlas) {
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
    private static SideHandles loadSideHandles(final ClassLoader loader) {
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

    private static final class Record {
        private final Object cache;
        private final AtlasSignature signature;

        private Record(final Object cache, final AtlasSignature signature) {
            this.cache = cache;
            this.signature = signature;
        }
    }

    private static final class InFlightRecord {
        private final Object cache;
        private final long generation;
        private final long epoch;
        private final MetadataSnapshot metadata;
        private final AtlasSignature signature;
        private final CompletableFuture<Record> future;

        private InFlightRecord(
                final Object cache,
                final long generation,
                final long epoch,
                final MetadataSnapshot metadata,
                final AtlasSignature signature,
                final CompletableFuture<Record> future) {
            this.cache = cache;
            this.generation = generation;
            this.epoch = epoch;
            this.metadata = metadata;
            this.signature = signature;
            this.future = future;
        }

        private boolean matchesMetadata(final MetadataSnapshot current) {
            if (metadata != null) {
                return metadataMatches(current, metadata);
            }
            return signature != null && metadataMatches(current, signature);
        }
    }

    private record VersionedDigest(Object version, int width, int height, long digest) {}

    private record OutputSnapshot(String digest, Object image) {}

    private enum SharedSignatureStatus {
        READY,
        UNREADABLE,
        EDT_BUDGET_EXCEEDED
    }

    private record SharedSignatureResult(SharedSignatureStatus status, AtlasSignature signature, long uncachedPixels) {
        private static SharedSignatureResult ready(final AtlasSignature signature, final long uncachedPixels) {
            return new SharedSignatureResult(SharedSignatureStatus.READY, signature, uncachedPixels);
        }

        private static SharedSignatureResult unreadable() {
            return new SharedSignatureResult(SharedSignatureStatus.UNREADABLE, null, 0L);
        }

        private static SharedSignatureResult edtBudgetExceeded() {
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
    private static final class Output {
        private final String digest;
        private final SoftReference<Object> imageRef;
        private final long bytes;

        private Output(final String digest, final Object image, final long bytes) {
            this.digest = digest;
            this.imageRef = image == null ? null : new SoftReference<>(image);
            this.bytes = image == null ? 0L : bytes;
        }

        private Output(final String digest, final SoftReference<Object> imageRef, final long bytes) {
            this.digest = digest;
            this.imageRef = imageRef;
            this.bytes = imageRef == null ? 0L : bytes;
        }

        private Object retainedImage() {
            return imageRef == null ? null : imageRef.get();
        }

        private boolean hasImageRef() {
            return imageRef != null;
        }

        private void clearImageRef() {
            if (imageRef != null) {
                imageRef.clear();
            }
        }
    }

    /** Per-batch thread-safe single-flight memoization table avoiding duplicate pixel digest passes. */
    public static final class BatchDigestCache {
        private final ConcurrentHashMap<BufferedImageKey, Object> digests = new ConcurrentHashMap<>();

        private BatchDigestCache() {}

        private boolean contains(final BufferedImage image) {
            return image != null && digests.containsKey(new BufferedImageKey(image));
        }

        private void seedUnmodifiedFrom(final BatchDigestCache source, final Set<BufferedImage> modifiedSources) {
            if (source == null || source == this || source.digests.isEmpty()) {
                return;
            }
            for (final Map.Entry<BufferedImageKey, Object> entry : source.digests.entrySet()) {
                final BufferedImage img = entry.getKey().image;
                if (modifiedSources == null || !modifiedSources.contains(img)) {
                    digests.putIfAbsent(entry.getKey(), entry.getValue());
                }
            }
        }

        private Long digestOf(final BufferedImage image) {
            if (image == null) {
                return null;
            }
            final BufferedImageKey key = new BufferedImageKey(image);
            final Object chosen = digests.computeIfAbsent(key, k -> {
                final Long computed = computePixelDigest(k.image);
                return computed == null ? UNCOMPUTABLE_DIGEST : computed;
            });
            return chosen == UNCOMPUTABLE_DIGEST ? null : (Long) chosen;
        }
    }

    private static final class BufferedImageKey {
        private final BufferedImage image;
        private final int hash;

        private BufferedImageKey(final BufferedImage image) {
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
     * Off-EDT Phase-2 reuse screening result and optional worker-baked output digest carried into
     * Phase-3 sequential commit.
     */
    public static final class PreparedPageReuse {
        enum Kind {
            HIT,
            VERIFIED,
            SUPPLIED,
            MISS,
            UNREADABLE
        }

        private final Class<?> atlasClass;
        private final Object atlas;
        private final boolean privatePath;
        private final Kind kind;
        private final AtlasSignature signature;
        private final MetadataSnapshot metadata;
        private final BatchDigestCache preDigestCache;
        private BatchDigestCache postDigestCache;
        private boolean edgeFillTracked;
        private Set<BufferedImage> edgeFillModifiedSources;
        private final Object expectedCache;
        private Object suppliedWritable;

        private PreparedPageReuse(
                final Class<?> atlasClass,
                final Object atlas,
                final boolean privatePath,
                final Kind kind,
                final AtlasSignature signature,
                final MetadataSnapshot metadata,
                final BatchDigestCache preDigestCache,
                final Object expectedCache,
                final Object suppliedWritable) {
            this.atlasClass = atlasClass;
            this.atlas = atlas;
            this.privatePath = privatePath;
            this.kind = kind;
            this.signature = signature;
            this.metadata = metadata;
            this.preDigestCache = preDigestCache;
            this.expectedCache = expectedCache;
            this.suppliedWritable = suppliedWritable;
        }

        private static PreparedPageReuse verifiedHit(
                final Class<?> atlasClass,
                final Object atlas,
                final boolean privatePath,
                final Kind kind,
                final Object expectedCache,
                final AtlasSignature signature) {
            return new PreparedPageReuse(
                    atlasClass, atlas, privatePath, kind, signature, null, null, expectedCache, null);
        }

        private static PreparedPageReuse supplied(
                final Class<?> atlasClass,
                final Object atlas,
                final boolean privatePath,
                final Object suppliedWritable,
                final AtlasSignature signature) {
            return new PreparedPageReuse(
                    atlasClass, atlas, privatePath, Kind.SUPPLIED, signature, null, null, null, suppliedWritable);
        }

        private static PreparedPageReuse miss(
                final Class<?> atlasClass,
                final Object atlas,
                final boolean privatePath,
                final Kind kind,
                final AtlasSignature signature,
                final MetadataSnapshot metadata,
                final BatchDigestCache preDigestCache) {
            return new PreparedPageReuse(
                    atlasClass, atlas, privatePath, kind, signature, metadata, preDigestCache, null, null);
        }

        /**
         * Records the set of source images whose pixels were actually modified by edge-fill during
         * Phase-2 baking so post-commit async recording only re-hashes affected source images.
         *
         * @param modifiedSources batch-shared identity set of modified source images
         */
        public void recordEdgeFillMutations(final Set<BufferedImage> modifiedSources) {
            this.edgeFillTracked = true;
            this.edgeFillModifiedSources = modifiedSources;
        }

        /**
         * Reports whether this prepared page satisfies reuse without re-compositing tiles.
         *
         * @return {@code true} for hit, verified, or worker-copied reuse outcomes
         */
        public boolean isReuse() {
            return kind == Kind.HIT || kind == Kind.VERIFIED || kind == Kind.SUPPLIED;
        }

        /**
         * Returns and clears any unconsumed worker-cloned {@code CWritableImage}.
         *
         * @return cloned writable image, or {@code null} when already consumed or absent
         */
        public Object takeSuppliedWritable() {
            final Object copy = this.suppliedWritable;
            this.suppliedWritable = null;
            return copy;
        }

        private boolean matches(final Class<?> targetClass, final Object targetAtlas, final boolean targetPrivate) {
            return this.atlasClass == targetClass && this.atlas == targetAtlas && this.privatePath == targetPrivate;
        }
    }

    /** The host members the delegate reads; atlas fields bind the exact patched class. */
    private static final class HostAccess {
        private final Class<?> atlasClass;
        private final MethodHandle cachedAtlasImage;
        private final MethodHandle width;
        private final MethodHandle height;
        private final MethodHandle modelImages;
        private final MethodHandle entryGuid;
        private final MethodHandle guidUuid;
        private final MethodHandle entryTransform;
        private final MethodHandle affineMatrix;
        private final MethodHandle entryModelImage;
        private final MethodHandle miVersion;
        private final MethodHandle miFiltered;
        private final MethodHandle resImage;
        private final MethodHandle wiBuffered;
        private final MethodHandle wiCopyAs;
        private final MethodHandle resCtor;
        private final Object defaultColorType;
        private final MethodHandle setCachedAtlasImage;
        private final MethodHandle setDirty;

        private HostAccess(
                final Class<?> atlasClass,
                final MethodHandle cachedAtlasImage,
                final MethodHandle width,
                final MethodHandle height,
                final MethodHandle modelImages,
                final MethodHandle setCachedAtlasImage,
                final MethodHandle setDirty,
                final SideHandles side) {
            this.atlasClass = atlasClass;
            this.cachedAtlasImage = cachedAtlasImage;
            this.width = width;
            this.height = height;
            this.modelImages = modelImages;
            this.setCachedAtlasImage = setCachedAtlasImage;
            this.setDirty = setDirty;
            this.entryGuid = side.entryGuid;
            this.guidUuid = side.guidUuid;
            this.entryTransform = side.entryTransform;
            this.affineMatrix = side.affineMatrix;
            this.entryModelImage = side.entryModelImage;
            this.miVersion = side.miVersion;
            this.miFiltered = side.miFiltered;
            this.resImage = side.resImage;
            this.wiBuffered = side.wiBuffered;
            this.wiCopyAs = side.wiCopyAs;
            this.resCtor = side.resCtor;
            this.defaultColorType = side.defaultColorType;
        }
    }

    /** Non-atlas host handles, resolvable before the patched class is defined. */
    private static final class SideHandles {
        private final MethodHandle entryGuid;
        private final MethodHandle guidUuid;
        private final MethodHandle entryTransform;
        private final MethodHandle affineMatrix;
        private final MethodHandle entryModelImage;
        private final MethodHandle miVersion;
        private final MethodHandle miFiltered;
        private final MethodHandle resImage;
        private final MethodHandle wiBuffered;
        private final MethodHandle wiCopyAs;
        private final MethodHandle resCtor;
        private final Object defaultColorType;
        private final Class<?> resourceClass;

        private SideHandles(
                final MethodHandle entryGuid,
                final MethodHandle guidUuid,
                final MethodHandle entryTransform,
                final MethodHandle affineMatrix,
                final MethodHandle entryModelImage,
                final MethodHandle miVersion,
                final MethodHandle miFiltered,
                final MethodHandle resImage,
                final MethodHandle wiBuffered,
                final MethodHandle wiCopyAs,
                final MethodHandle resCtor,
                final Object defaultColorType,
                final Class<?> resourceClass) {
            this.entryGuid = entryGuid;
            this.guidUuid = guidUuid;
            this.entryTransform = entryTransform;
            this.affineMatrix = affineMatrix;
            this.entryModelImage = entryModelImage;
            this.miVersion = miVersion;
            this.miFiltered = miFiltered;
            this.resImage = resImage;
            this.wiBuffered = wiBuffered;
            this.wiCopyAs = wiCopyAs;
            this.resCtor = resCtor;
            this.defaultColorType = defaultColorType;
            this.resourceClass = resourceClass;
        }
    }
}
