package dev.turboism.adapter.cubism.optimization.atlas.cache;

import dev.turboism.adapter.cubism.optimization.HashMix64;
import dev.turboism.adapter.cubism.optimization.OptimizationHostNames;
import dev.turboism.core.reflect.ReflectAccess;
import dev.turboism.core.runtime.work.FatalErrors;
import java.awt.image.BufferedImage;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferInt;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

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

    private static final int MAX_OUTPUTS = 128;
    private static final int INITIAL_OUTPUTS_CAPACITY = 64;
    private static final float OUTPUTS_LOAD_FACTOR = 0.75f;
    private static final long DEFAULT_MAX_RETAINED_BYTES = 1024L * 1024L * 1024L;
    private static final long MAX_HEAP_DIVISOR = 8L;
    private static final int AFFINE_MATRIX_LENGTH = 6;
    private static final int SHORT_DIGEST_LENGTH = 8;
    private static final int HEX_DIGITS_PER_LONG = 16;
    private static final int HEX_RADIX = 16;
    private static final int NIBBLE_BITS = 4;
    private static final int NIBBLE_MASK = 0xF;

    private static final long MAX_RETAINED_BYTES = retainedBudget();
    private static final Map<Object, Output> OUTPUTS =
            new LinkedHashMap<>(INITIAL_OUTPUTS_CAPACITY, OUTPUTS_LOAD_FACTOR, false);
    private static long retainedBytes;

    private static volatile HostAccess access;

    private static final long BYTES_PER_PIXEL = 4L;
    private static final Object UNCOMPUTABLE_DIGEST = new Object();
    private static final ThreadLocal<PreparedPageReuse> ACTIVE_PREPARED = new ThreadLocal<>();
    private static final ThreadLocal<PendingSinglePage> PENDING_SINGLE_PAGE = new ThreadLocal<>();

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
            final HostAccess host = resolve(hostClass);
            final CapturedSignature captured = captureSignature(host, atlas, privatePath, batchCache);
            if (captured == null) {
                return PreparedPageReuse.miss(
                        hostClass, atlas, privatePath, PreparedPageReuse.Kind.UNREADABLE, null, null);
            }
            final AtlasSignature current = captured.signature;
            final Object cache = host.cachedAtlasImage.invokeExact(atlas);
            final Record stored = RECORDS.get(atlas);
            if (cache == null) {
                final Output output = output(current);
                if (output != null && output.image != null) {
                    final Object copy = copyWritableImage(host, output.image);
                    if (copy != null) {
                        return PreparedPageReuse.supplied(hostClass, atlas, privatePath, copy, current);
                    }
                }
                return PreparedPageReuse.miss(
                        hostClass, atlas, privatePath, PreparedPageReuse.Kind.MISS, current, captured.entries);
            }
            if (stored != null) {
                if (stored.cache == cache && current.equals(stored.signature)) {
                    return PreparedPageReuse.verifiedHit(
                            hostClass, atlas, privatePath, PreparedPageReuse.Kind.HIT, cache, current);
                }
                return PreparedPageReuse.miss(
                        hostClass, atlas, privatePath, PreparedPageReuse.Kind.MISS, current, captured.entries);
            }
            final Output output = output(current);
            if (output == null) {
                return PreparedPageReuse.miss(
                        hostClass, atlas, privatePath, PreparedPageReuse.Kind.MISS, current, captured.entries);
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
                    hostClass, atlas, privatePath, PreparedPageReuse.Kind.MISS, current, captured.entries);
        } catch (final Throwable unreadable) {
            FatalErrors.rethrowIfFatal(unreadable);
            return null;
        }
    }

    /**
     * Computes the produced output page digest on a Phase-2 worker thread so Phase-3
     * owner commit records the build without hashing on the EDT.
     *
     * @param hostClass patched {@code CTextureAtlas} class
     * @param prepared prepared decision from {@link #prepareReuseOffEdt}
     * @param bakedWritable worker-composited {@code CWritableImage}
     */
    public static void prepareBakedOutputOffEdt(
            final Class<?> hostClass, final PreparedPageReuse prepared, final Object bakedWritable) {
        prepareBakedOutputOffEdt(hostClass, prepared, bakedWritable, newBatchDigestCache());
    }

    /**
     * Computes the produced output page digest on a Phase-2 worker thread and, when edge fill ran,
     * refreshes the input signature using the shared post-edge-fill {@link BatchDigestCache} and
     * pre-captured entry snapshots without re-traversing {@code atlas.modelImages}.
     *
     * @param hostClass patched {@code CTextureAtlas} class
     * @param prepared prepared decision from {@link #prepareReuseOffEdt}
     * @param bakedWritable worker-composited {@code CWritableImage}
     * @param postEdgeFillDigestCache optional shared per-batch post-edge-fill pixel-digest cache
     */
    public static void prepareBakedOutputOffEdt(
            final Class<?> hostClass,
            final PreparedPageReuse prepared,
            final Object bakedWritable,
            final BatchDigestCache postEdgeFillDigestCache) {
        if (prepared == null || prepared.signature == null || bakedWritable == null) {
            return;
        }
        try {
            final HostAccess host = resolve(hostClass);
            AtlasSignature effectiveSignature = prepared.signature;
            if (prepared.privatePath) {
                // Re-hash inputs after Phase-2 worker edge fill so recorded signatures match post-edge-fill pixels.
                final BatchDigestCache refreshCache =
                        postEdgeFillDigestCache != null ? postEdgeFillDigestCache : newBatchDigestCache();
                final AtlasSignature refreshed = prepared.entrySnapshots != null
                        ? refreshSignature(prepared.signature, prepared.entrySnapshots, refreshCache)
                        : signature(host, prepared.atlas, prepared.privatePath, refreshCache);
                if (refreshed != null) {
                    effectiveSignature = refreshed;
                }
            }
            final Object image = host.wiBuffered.invokeExact(bakedWritable);
            if (image instanceof BufferedImage produced) {
                prepared.attachBaked(
                        bakedWritable,
                        effectiveSignature,
                        pixelDigest(produced),
                        (long) produced.getWidth() * produced.getHeight() * BYTES_PER_PIXEL);
            }
        } catch (final Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Binds a Phase-2 prepared reuse decision onto the current thread before Phase-3
     * {@code updateTexture} commit.
     *
     * @param prepared prepared page decision from {@link #prepareReuseOffEdt}
     */
    public static void beginPreparedCommit(final PreparedPageReuse prepared) {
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
            final CapturedSignature captured = captureSignature(host, atlas, privatePath, newBatchDigestCache());
            if (captured == null) return report(atlas, "miss:unreadable-signature");
            final AtlasSignature current = captured.signature;
            final Object cache = host.cachedAtlasImage.invokeExact(atlas);
            final Record stored = RECORDS.get(atlas);
            if (cache == null) {
                // Fresh deep copies arrive with no cache at all; when a recorded build
                // for the same inputs still retains its output image, install a copy of
                // it — the rebuild would reproduce those exact pixels.
                final Output output = output(current);
                if (output != null && output.image != null && supply(host, atlas, output.image)) {
                    RECORDS.put(atlas, new Record(host.cachedAtlasImage.invokeExact(atlas), current));
                    return report(atlas, "reuse:supplied");
                }
                PENDING_SINGLE_PAGE.set(new PendingSinglePage(hostClass, atlas, privatePath, captured));
                return report(atlas, stored == null ? "miss:no-cache" : "miss:cache-cleared");
            }
            if (stored != null) {
                if (stored.cache != cache) {
                    PENDING_SINGLE_PAGE.set(new PendingSinglePage(hostClass, atlas, privatePath, captured));
                    return report(atlas, "miss:cache-replaced");
                }
                if (current.equals(stored.signature)) {
                    host.setDirty.invokeExact(atlas, false);
                    return report(atlas, "reuse");
                }
                PENDING_SINGLE_PAGE.set(new PendingSinglePage(hostClass, atlas, privatePath, captured));
                return report(atlas, "miss:signature-changed");
            }
            // Unknown instance with an installed cache — a deep copy carrying the
            // source's pixels. Reuse when the installed pixels already equal the
            // recorded output; when they differ the recorded output is still the
            // correct result for these inputs, so a supplied copy is equally sound.
            final BufferedImage installed = bufferedImage(host, cache);
            final String installedDigest = installed == null ? null : pixelDigest(installed);
            final Output output = output(current);
            if (output == null) {
                PENDING_SINGLE_PAGE.set(new PendingSinglePage(hostClass, atlas, privatePath, captured));
                return report(atlas, "miss:first-build installed=" + shortDigest(installedDigest));
            }
            if (output.digest != null && output.digest.equals(installedDigest)) {
                RECORDS.put(atlas, new Record(cache, current));
                host.setDirty.invokeExact(atlas, false);
                return report(atlas, "reuse:content");
            }
            if (output.image != null && supply(host, atlas, output.image)) {
                RECORDS.put(atlas, new Record(host.cachedAtlasImage.invokeExact(atlas), current));
                return report(atlas, "reuse:supplied installed=" + shortDigest(installedDigest));
            }
            PENDING_SINGLE_PAGE.set(new PendingSinglePage(hostClass, atlas, privatePath, captured));
            return report(atlas, "miss:cache-content-differs installed=" + shortDigest(installedDigest));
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
     */
    public static void rebuilt(final Class<?> hostClass, final Object atlas, final boolean privatePath) {
        final PendingSinglePage pending = PENDING_SINGLE_PAGE.get();
        PENDING_SINGLE_PAGE.remove();
        try {
            final HostAccess host = resolve(hostClass);
            final Object cache = host.cachedAtlasImage.invokeExact(atlas);
            if (cache == null) return;
            final PreparedPageReuse prepared = ACTIVE_PREPARED.get();
            if (prepared != null && prepared.matches(hostClass, atlas, privatePath)) {
                rebuiltPrepared(host, atlas, cache, prepared);
                return;
            }
            final AtlasSignature signature;
            if (pending != null && pending.matches(hostClass, atlas, privatePath)) {
                signature = privatePath
                        ? refreshSignature(pending.captured.signature, pending.captured.entries, newBatchDigestCache())
                        : pending.captured.signature;
            } else {
                signature = signature(host, atlas, privatePath, newBatchDigestCache());
            }
            if (signature != null) {
                RECORDS.put(atlas, new Record(cache, signature));
                final BufferedImage produced = bufferedImage(host, cache);
                if (produced != null) {
                    recordOutput(
                            signature,
                            pixelDigest(produced),
                            host.resImage.invokeExact(cache),
                            (long) produced.getWidth() * produced.getHeight() * BYTES_PER_PIXEL);
                }
            }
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
                    RECORDS.put(atlas, new Record(prepared.expectedCache, prepared.signature));
                    host.setDirty.invokeExact(atlas, false);
                    return report(atlas, "reuse:content");
                }
                return null;
            }
            case SUPPLIED -> {
                final Object copy = prepared.takeSuppliedWritable();
                if (installSuppliedWritable(host, atlas, copy)) {
                    RECORDS.put(atlas, new Record(host.cachedAtlasImage.invokeExact(atlas), prepared.signature));
                    return report(atlas, "reuse:supplied");
                }
                return null;
            }
            case MISS -> {
                return report(atlas, "miss:prepared");
            }
            case UNREADABLE -> {
                return report(atlas, "miss:unreadable-signature");
            }
        }
        return null;
    }

    private static void rebuiltPrepared(
            final HostAccess host, final Object atlas, final Object cache, final PreparedPageReuse prepared)
            throws Throwable {
        final AtlasSignature signature = prepared.signature;
        if (signature == null) {
            RECORDS.remove(atlas);
            return;
        }
        RECORDS.put(atlas, new Record(cache, signature));
        final Object resWritable = host.resImage.invokeExact(cache);
        if (prepared.bakedAttached && resWritable == prepared.bakedWritable) {
            recordOutput(signature, prepared.bakedDigest, resWritable, prepared.bakedBytes);
            return;
        }
        final BufferedImage produced = bufferedImage(host, cache);
        if (produced != null) {
            recordOutput(
                    signature,
                    pixelDigest(produced),
                    resWritable,
                    (long) produced.getWidth() * produced.getHeight() * BYTES_PER_PIXEL);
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

    /** First 8 hex chars of a digest for bounded verdict diagnostics. */
    private static String shortDigest(final String digest) {
        if (digest == null) return "null";
        return digest.length() <= SHORT_DIGEST_LENGTH ? digest : digest.substring(0, SHORT_DIGEST_LENGTH);
    }

    private static Output output(final Object signature) {
        synchronized (OUTPUTS) {
            return OUTPUTS.get(signature);
        }
    }

    /**
     * Records the output a build produced, retaining the {@code CWritableImage} so a
     * later instance with the same signature can be supplied a copy. Retained bytes are
     * bounded by {@link #retainedBudget()}; an image that alone exceeds the budget is
     * not retained (its digest still is).
     */
    private static void recordOutput(
            final Object signature, final String digest, final Object image, final long bytes) {
        synchronized (OUTPUTS) {
            final Output previous = OUTPUTS.remove(signature);
            if (previous != null) retainedBytes -= previous.bytes;
            final boolean retain = image != null && bytes <= MAX_RETAINED_BYTES;
            OUTPUTS.put(signature, new Output(digest, retain ? image : null, retain ? bytes : 0));
            if (retain) retainedBytes += bytes;
            final Iterator<Map.Entry<Object, Output>> eldest =
                    OUTPUTS.entrySet().iterator();
            while (retainedBytes > MAX_RETAINED_BYTES && eldest.hasNext()) {
                final Map.Entry<Object, Output> entry = eldest.next();
                if (entry.getValue().image == null) continue;
                retainedBytes -= entry.getValue().bytes;
                entry.setValue(new Output(entry.getValue().digest, null, 0));
            }
            final Iterator<Map.Entry<Object, Output>> excess =
                    OUTPUTS.entrySet().iterator();
            while (OUTPUTS.size() > MAX_OUTPUTS && excess.hasNext()) {
                retainedBytes -= excess.next().getValue().bytes;
                excess.remove();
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
     * wins; otherwise one eighth of the maximum heap, capped at 1 GiB. The retained pages
     * only accelerate a rebuild that the host can always perform, so they must never be a
     * meaningful share of the heap the document itself needs.
     */
    static long retainedBudget() {
        final String override = System.getProperty(RETAINED_IMAGE_BYTES_PROPERTY);
        if (override != null) return Math.max(0L, Long.parseLong(override));
        return Math.min(DEFAULT_MAX_RETAINED_BYTES, Runtime.getRuntime().maxMemory() / MAX_HEAP_DIVISOR);
    }

    /**
     * Drops every retained page output. Retained pixels are per-document reuse state: the
     * {@code CTextureAtlas} instances they were produced for are reachable only from the open
     * document, so keeping the copies afterwards pins a closed document's images. Called
     * when a model document closes and when the installation is closed; the per-instance
     * signature records stay, so an atlas that is still alive keeps hitting its own cache.
     */
    public static void releaseRetainedOutputs() {
        synchronized (OUTPUTS) {
            OUTPUTS.clear();
            retainedBytes = 0;
        }
    }

    /** Test-only visibility into the record table size. */
    static int recordCount() {
        return RECORDS.size();
    }

    /** Test-only visibility into the output-digest table size. */
    static int outputCount() {
        return OUTPUTS.size();
    }

    /** Test-only removal of all recorded signatures. */
    static void clearRecords() {
        RECORDS.clear();
        releaseRetainedOutputs();
        PENDING_SINGLE_PAGE.remove();
    }

    /** Test-only visibility into whether a single-page ThreadLocal snapshot is bound. */
    static boolean hasPendingSinglePage() {
        return PENDING_SINGLE_PAGE.get() != null;
    }

    /**
     * Builds the complete draw-input signature, or returns {@code null} when any component is
     * unreadable so the caller safely falls back to a host rebuild.
     */
    private static AtlasSignature signature(
            final HostAccess host, final Object atlas, final boolean privatePath, final BatchDigestCache batchCache)
            throws Throwable {
        final CapturedSignature captured = captureSignature(host, atlas, privatePath, batchCache);
        return captured == null ? null : captured.signature;
    }

    /**
     * Captures the complete draw-input signature together with resolved entry snapshots so
     * post-edge-fill signature refreshes can re-hash only the resolved {@link BufferedImage}
     * instances without re-traversing {@code atlas.modelImages}.
     */
    private static CapturedSignature captureSignature(
            final HostAccess host, final Object atlas, final boolean privatePath, final BatchDigestCache batchCache)
            throws Throwable {
        final int width = (int) host.width.invokeExact(atlas);
        final int height = (int) host.height.invokeExact(atlas);
        final Object entries = host.modelImages.invokeExact(atlas);
        if (!(entries instanceof Iterable<?> list)) return null;
        final List<EntryTerm> terms = new ArrayList<>();
        final List<EntrySnapshot> snapshots = new ArrayList<>();
        for (final Object entry : list) {
            if (entry == null) return null;
            final Object guid = host.entryGuid.invokeExact(entry);
            final String guidKey = guid == null ? null : String.valueOf(host.guidUuid.invokeExact(guid));
            final Object affine = host.entryTransform.invokeExact(entry);
            final AffineKey transform = affine == null ? null : matrixKey(host, affine);
            if (transform == null) return null;
            final Object modelImage = host.entryModelImage.invokeExact(entry);
            final ModelImageTerm imageTerm;
            final EntrySnapshot snapshot;
            if (modelImage == null) {
                imageTerm = null;
                snapshot = new EntrySnapshot(guidKey, transform, null, 0, 0, null);
            } else {
                final Object resource = host.miFiltered.invokeExact(modelImage);
                if (resource == null) return null;
                final BufferedImage pixels = bufferedImage(host, resource);
                if (pixels == null) return null;
                final Long digest = batchCache == null ? computePixelDigest(pixels) : batchCache.digestOf(pixels);
                if (digest == null) return null;
                final Object version = host.miVersion.invokeExact(modelImage);
                final int pixelWidth = pixels.getWidth();
                final int pixelHeight = pixels.getHeight();
                imageTerm = new ModelImageTerm(version, pixelWidth, pixelHeight, digest);
                snapshot = new EntrySnapshot(guidKey, transform, version, pixelWidth, pixelHeight, pixels);
            }
            terms.add(new EntryTerm(guidKey, transform, imageTerm));
            snapshots.add(snapshot);
        }
        return new CapturedSignature(
                new AtlasSignature(width, height, privatePath, List.copyOf(terms)), List.copyOf(snapshots));
    }

    /**
     * Rebuilds an {@link AtlasSignature} from previously captured entry snapshots by refreshing
     * only the source image pixel digests through {@code batchCache}.
     */
    private static AtlasSignature refreshSignature(
            final AtlasSignature base, final List<EntrySnapshot> snapshots, final BatchDigestCache batchCache) {
        if (base == null || snapshots == null) {
            return null;
        }
        final List<EntryTerm> refreshedTerms = new ArrayList<>(snapshots.size());
        for (final EntrySnapshot snapshot : snapshots) {
            final ModelImageTerm imageTerm;
            if (snapshot.pixels == null) {
                imageTerm = null;
            } else {
                final Long digest =
                        batchCache == null ? computePixelDigest(snapshot.pixels) : batchCache.digestOf(snapshot.pixels);
                if (digest == null) {
                    return null;
                }
                imageTerm = new ModelImageTerm(snapshot.version, snapshot.width, snapshot.height, digest);
            }
            refreshedTerms.add(new EntryTerm(snapshot.guid, snapshot.transform, imageTerm));
        }
        return new AtlasSignature(base.width, base.height, base.privatePath, List.copyOf(refreshedTerms));
    }

    private static BufferedImage bufferedImage(final HostAccess host, final Object resource) throws Throwable {
        final Object writable = host.resImage.invokeExact(resource);
        if (writable == null) return null;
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

    private record CapturedSignature(AtlasSignature signature, List<EntrySnapshot> entries) {}

    private record PendingSinglePage(
            Class<?> atlasClass, Object atlas, boolean privatePath, CapturedSignature captured) {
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
                    lookup.unreflect(atlas.getMethod("setCachedAtlasImage", side.resourceClass))
                            .asType(MethodType.methodType(void.class, Object.class, Object.class)),
                    lookup.unreflect(atlas.getMethod("setDirty_cachedAtlasImage", boolean.class))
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
            final Class<?> entry = Class.forName(
                    "com.live2d.cubism.doc.model.texture.textureAtlas.CTextureAtlas$ModelImageEntry", false, loader);
            final Class<?> guid = Class.forName("com.live2d.type.Guid", false, loader);
            final Class<?> affine = Class.forName("com.live2d.type.CAffine", false, loader);
            final Class<?> modelImage =
                    Class.forName("com.live2d.cubism.doc.model.texture.modelImage.CModelImage", false, loader);
            final Class<?> resource = Class.forName("com.live2d.graphics.CImageResource", false, loader);
            final Class<?> writable = Class.forName("com.live2d.graphics.CWritableImage", false, loader);
            final Class<?> colorType = Class.forName(OptimizationHostNames.COLOR_TYPE, false, loader);
            final Field defaultColorTypeField = resource.getDeclaredField("DEFAULT_COLOR_TYPE");
            ReflectAccess.open(defaultColorTypeField);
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
                    lookup.unreflect(entry.getMethod("getModelImageGuid")).asType(unaryObject),
                    lookup.unreflect(guid.getMethod("getUuidString")).asType(unaryObject),
                    lookup.unreflect(entry.getMethod("calcModelImageLocalToAtlasTransform"))
                            .asType(unaryObject),
                    lookup.unreflect(affine.getMethod("getMatrix")).asType(unaryObject),
                    lookup.unreflect(entry.getMethod("getModelImage")).asType(unaryObject),
                    lookup.unreflect(modelImage.getMethod("getModelImageVersion"))
                            .asType(unaryObject),
                    lookup.unreflect(modelImage.getMethod("getFilteredImage")).asType(unaryObject),
                    lookup.unreflect(resource.getMethod("getImage")).asType(unaryObject),
                    lookup.unreflect(writable.getMethod("getJBufferedImage")).asType(unaryObject),
                    lookup.unreflect(writable.getMethod("copyAs", colorType, boolean.class))
                            .asType(MethodType.methodType(Object.class, Object.class, Object.class, boolean.class)),
                    lookup.unreflectConstructor(resource.getConstructor(writable, colorType, boolean.class))
                            .asType(MethodType.methodType(Object.class, Object.class, Object.class, boolean.class)),
                    defaultColorTypeValue,
                    resource);
        } catch (ReflectiveOperationException missing) {
            throw new IllegalStateException("atlas cache-reuse host member missing", missing);
        }
    }

    private static Field field(final Class<?> owner, final String name) throws NoSuchFieldException {
        final Field field = owner.getDeclaredField(name);
        ReflectAccess.open(field);
        return field;
    }

    private static final class Record {
        private final Object cache;
        private final Object signature;

        private Record(final Object cache, final Object signature) {
            this.cache = cache;
            this.signature = signature;
        }
    }

    /**
     * One recorded build output: the produced pixels' digest plus the produced
     * {@code CWritableImage} while retained. {@code image} is nulled on byte-budget
     * eviction; the digest then still serves content-verified reuse. A null digest
     * means the produced image itself was uncomputable — it can then only be
     * {@code reuse:supplied} to a signature-matched instance, never content-verified.
     */
    private static final class Output {
        private final String digest;
        private final Object image;
        private final long bytes;

        private Output(final String digest, final Object image, final long bytes) {
            this.digest = digest;
            this.image = image;
            this.bytes = bytes;
        }
    }

    /** Per-batch thread-safe single-flight memoization table avoiding duplicate pixel digest passes. */
    public static final class BatchDigestCache {
        private final ConcurrentHashMap<BufferedImageKey, Object> digests = new ConcurrentHashMap<>();

        private BatchDigestCache() {}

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
        private AtlasSignature signature;
        private List<EntrySnapshot> entrySnapshots;
        private final Object expectedCache;
        private Object suppliedWritable;
        private boolean bakedAttached;
        private Object bakedWritable;
        private String bakedDigest;
        private long bakedBytes;

        private PreparedPageReuse(
                final Class<?> atlasClass,
                final Object atlas,
                final boolean privatePath,
                final Kind kind,
                final AtlasSignature signature,
                final List<EntrySnapshot> entrySnapshots,
                final Object expectedCache,
                final Object suppliedWritable) {
            this.atlasClass = atlasClass;
            this.atlas = atlas;
            this.privatePath = privatePath;
            this.kind = kind;
            this.signature = signature;
            this.entrySnapshots = entrySnapshots;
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
            return new PreparedPageReuse(atlasClass, atlas, privatePath, kind, signature, null, expectedCache, null);
        }

        private static PreparedPageReuse supplied(
                final Class<?> atlasClass,
                final Object atlas,
                final boolean privatePath,
                final Object suppliedWritable,
                final AtlasSignature signature) {
            return new PreparedPageReuse(
                    atlasClass, atlas, privatePath, Kind.SUPPLIED, signature, null, null, suppliedWritable);
        }

        private static PreparedPageReuse miss(
                final Class<?> atlasClass,
                final Object atlas,
                final boolean privatePath,
                final Kind kind,
                final AtlasSignature signature,
                final List<EntrySnapshot> entrySnapshots) {
            return new PreparedPageReuse(atlasClass, atlas, privatePath, kind, signature, entrySnapshots, null, null);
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

        private void attachBaked(
                final Object writable, final AtlasSignature refreshedSignature, final String digest, final long bytes) {
            this.bakedAttached = true;
            this.bakedWritable = writable;
            this.signature = refreshedSignature;
            this.entrySnapshots = null;
            this.bakedDigest = digest;
            this.bakedBytes = bytes;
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
