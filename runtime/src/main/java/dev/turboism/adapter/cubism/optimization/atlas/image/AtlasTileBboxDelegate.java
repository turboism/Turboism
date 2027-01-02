package dev.turboism.adapter.cubism.optimization.atlas.image;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.cubism.optimization.OptimizationRuntimeSignals;
import dev.turboism.adapter.cubism.optimization.atlas.DirectArgbTileBlitter;
import dev.turboism.adapter.cubism.optimization.atlas.DirectEdgeFillOp;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.contract.BytecodeContractTable;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Bbox-bounded delegate replacing the body of the Cubism private per-image alpha workaround —
 * {@code com/live2d/util/f/g.a(BufferedImage, Graphics2D, BufferedImage, int, int)} on 5.3.x,
 * the same kernel under {@code com/live2d/util/e/g} on 5.2.03.
 *
 * <p>Semantics identical to the original page-size pipeline — proven pixel-identical on the
 * real 5.3.03 host on both the editor-open and export paths (page SHA-256 digests equal, all
 * six pages) and offline across thousands of randomized cases. The page-size scratch buffers,
 * the alpha merge loop and the SrcOver composite are shrunk to the transformed-tile bounding
 * box clipped to the page; every heavy helper is the REAL host one (UtCache pool,
 * jp.noids.graphics.f raster ops, h.a edge fill, i.a/b/c hint sets — byte-identical across
 * 5.2.03 and 5.3.03) so every non-size-related behavior is bit-identical.</p>
 *
 * <p>This class lives inside the agent jar, which the manifest places on Boot-Class-Path:
 * it is therefore bootstrap-loaded and cannot hold symbolic references to {@code jp.noids.*}
 * host types (the bootstrap loader cannot see the application classpath). The patched call
 * site passes the patched class object itself — resolved in the host class's own loader
 * context — and every host helper is invoked reflectively through that loader. The ten
 * Method handles resolve once per loader and are cached; {@link #verifyHostAccess} lets the
 * transformer prove they exist before committing patched bytes, so a missing helper can only
 * ever decline the patch, never fail inside a draw call.</p>
 *
 * <p>When the clipped bounding box is empty (or cannot be computed due to a NaN transform),
 * the delegate returns immediately before copying the source raster, running edge fill, or
 * splitting the alpha mask, while still releasing pooled scratch buffers in host order.</p>
 */
public final class AtlasTileBboxDelegate {

    private static final String CONTRACT_ID = "atlas-tile-bbox";
    private static final BytecodeContractTable.BytecodeContract CONTRACT = BytecodeContractTable.load(CONTRACT_ID);

    private static final int TYPE_BYTE_GRAY = BufferedImage.TYPE_BYTE_GRAY;
    private static final long PARALLEL_TRANSFORM_PIXELS = 65_536L;
    private static final int MIN_MASK_WORKERS = 1;
    private static final int MAX_MASK_WORKERS = 4;
    private static final int MASK_QUEUE_CAPACITY = 32;
    private static final Duration MASK_IDLE_KEEP_ALIVE = Duration.ofSeconds(30);
    private static final String MASK_WORKER_PREFIX = RuntimeThreads.THREAD_NAME_PREFIX + "-atlas-tile-mask";
    private static final int PUBLIC_STATIC_FLAGS = Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC;
    private static final String CLASS_RESOURCE_SUFFIX = ".class";
    private static final String BOOTSTRAP_UNREACHABLE =
            "atlas tile-bbox: patched class is bootstrap-loaded; host unreachable";
    private static final String MISSING_HELPER_PREFIX = "atlas tile-bbox host helper missing: ";

    /** Host helper owners and members, as the reviewed atlas-tile-bbox table declares them. */
    private static final Map<String, Set<String>> REQUIRED_HELPER_SIGNATURES = requiredHelperSignatures();

    private static volatile Helpers helpers;
    private static volatile ExecutorService maskWorkerPoolOverrideForTesting;

    private static final class MaskPoolHolder {
        private static final ExecutorService INSTANCE = OptimizationRuntimeSignals.WorkerPools.boundedElastic(
                OptimizationRuntimeSignals.WorkerPools.clampWorkers(MIN_MASK_WORKERS, MAX_MASK_WORKERS),
                MASK_QUEUE_CAPACITY,
                MASK_IDLE_KEEP_ALIVE,
                MASK_WORKER_PREFIX,
                AtlasTileBboxDelegate.class);
    }

    static ExecutorService maskWorkerPool() {
        final ExecutorService override = maskWorkerPoolOverrideForTesting;
        return override != null ? override : MaskPoolHolder.INSTANCE;
    }

    static void setMaskWorkerPoolForTesting(final ExecutorService executor) {
        maskWorkerPoolOverrideForTesting = executor;
    }

    private AtlasTileBboxDelegate() {}

    /**
     * Verifies all host helper methods exist on {@code hostLoader} without defining host classes.
     *
     * <p>Reads {@code .class} resources directly so {@code ClassFileTransformer} callbacks never
     * trigger reentrant class loading that would bypass peer transformers.</p>
     *
     * @param hostLoader loader defining the patched host class
     * @return {@code null} when all ten helper methods exist, otherwise a diagnostic detail
     */
    public static String verifyHostAccess(final ClassLoader hostLoader) {
        if (hostLoader == null) {
            return BOOTSTRAP_UNREACHABLE;
        }
        for (final Map.Entry<String, Set<String>> entry : REQUIRED_HELPER_SIGNATURES.entrySet()) {
            final String internalName = entry.getKey();
            final String failure = verifyHelperClass(hostLoader, internalName, entry.getValue());
            if (failure != null) {
                return failure;
            }
        }
        return null;
    }

    private static String verifyHelperClass(
            final ClassLoader loader, final String internalName, final Set<String> required) {
        final String resource = internalName + CLASS_RESOURCE_SUFFIX;
        try (InputStream stream = loader.getResourceAsStream(resource)) {
            if (stream == null) {
                return MISSING_HELPER_PREFIX + internalName;
            }
            final Set<String> remaining = new HashSet<>(required);
            AdapterBytecode.newClassReader(stream.readAllBytes())
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public MethodVisitor visitMethod(
                                        final int access,
                                        final String name,
                                        final String descriptor,
                                        final String signature,
                                        final String[] exceptions) {
                                    if ((access & PUBLIC_STATIC_FLAGS) == PUBLIC_STATIC_FLAGS) {
                                        remaining.remove(name + descriptor);
                                    }
                                    return null;
                                }
                            },
                            ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            if (!remaining.isEmpty()) {
                return MISSING_HELPER_PREFIX + internalName + " " + remaining;
            }
            return null;
        } catch (IOException | IllegalArgumentException unreadable) {
            return MISSING_HELPER_PREFIX + internalName + " (" + unreadable.getMessage() + ")";
        }
    }

    /**
     * Replacement body for the patched host method; {@code hostClass} is the patched class.
     *
     * @param hostClass the host class
     * @param dst the dst
     * @param pageG the page g
     * @param src the src
     * @param x the x-coordinate
     * @param y the y-coordinate
     */
    public static void draw(
            final Class<?> hostClass,
            final BufferedImage dst,
            final Graphics2D pageG,
            final BufferedImage src,
            final int x,
            final int y) {
        final Helpers host = resolve(hostClass.getClassLoader());
        // s7: src copy target, same size/type as src — mirrors original.
        final BufferedImage s7 = host.poolGet(src.getWidth(), src.getHeight(), src.getType());
        BufferedImage s8 = null;
        BufferedImage s9 = null;
        BufferedImage s10 = null;
        Graphics2D g16 = null;
        Future<?> maskTask = null;
        try {
            s8 = host.poolGet(s7.getWidth(), s7.getHeight(), TYPE_BYTE_GRAY);

            // bbox of the transformed tile in page space, clipped to page. The host pool
            // may return images larger than requested (type-keyed, >= w/h, <= 9x area), so
            // the box is computed from the union of the REAL s7/s8 bounds — matching the
            // original, whose draws cover each scratch's full extent.
            final AffineTransform pageT = pageG.getTransform();
            final Rectangle2D realRect = new Rectangle2D.Double(x, y, s7.getWidth(), s7.getHeight());
            Rectangle2D.union(realRect, new Rectangle2D.Double(x, y, s8.getWidth(), s8.getHeight()), realRect);
            final Rectangle2D tr = pageT.createTransformedShape(realRect).getBounds2D();
            int bx;
            int by;
            int bw;
            int bh;
            if (Double.isNaN(tr.getX())
                    || Double.isNaN(tr.getY())
                    || Double.isNaN(tr.getWidth())
                    || Double.isNaN(tr.getHeight())) {
                bx = by = bw = bh = 0;
            } else {
                bx = (int) Math.floor(tr.getX()) - 1;
                by = (int) Math.floor(tr.getY()) - 1;
                bw = (int) Math.ceil(tr.getMaxX()) + 1 - bx;
                bh = (int) Math.ceil(tr.getMaxY()) + 1 - by;
            }
            if (bx < 0) {
                bw += bx;
                bx = 0;
            }
            if (by < 0) {
                bh += by;
                by = 0;
            }
            if (bw > dst.getWidth() - bx) bw = dst.getWidth() - bx;
            if (bh > dst.getHeight() - by) bh = dst.getHeight() - by;

            if (bw <= 0 || bh <= 0) {
                return;
            }

            // When the compositor already pre-applied edgeFill(3) to this exact non-downscaling
            // source image, skip the redundant scanline edge fill while preserving s7/s8 split.
            host.rasterCopy(src, s7, 0); // raw raster copy
            if (!DirectEdgeFillOp.isPreEdgeFilledSource(src)) {
                host.edgeFill(s7, 3); // scanline edge fill, a<=3 threshold
            }

            final byte[] b11 = host.byteRaster(s8);
            final int[] i12 = host.intRaster(s7);
            final int srcW = src.getWidth();
            final int srcH = src.getHeight();
            final int stride7 = s7.getWidth();
            final int stride8 = s8.getWidth();
            for (int j = 0; j < srcH; j++) {
                final int row7 = j * stride7;
                final int row8 = j * stride8;
                for (int i = 0; i < srcW; i++) {
                    b11[i + row8] = (byte) ((i12[i + row7] >>> 24) & 255);
                    i12[i + row7] |= 0xFF000000;
                }
            }
            // Only clear the 1-pixel transparent border outside [0, srcW) x [0, srcH) needed
            // by bilinear edge sampling, avoiding full clears on up to 9x oversized pooled s8.
            final int logicalSrcW = Math.min(stride8, srcW + 1);
            final int logicalSrcH = Math.min(s8.getHeight(), srcH + 1);
            if (srcW < stride8) {
                for (int j = 0; j < srcH; j++) {
                    b11[j * stride8 + srcW] = 0;
                }
            }
            if (srcH < s8.getHeight()) {
                final int bottomRow = srcH * stride8;
                Arrays.fill(b11, bottomRow, bottomRow + logicalSrcW, (byte) 0);
            }

            s9 = host.poolGet(bw, bh, dst.getType());
            s10 = host.poolGet(bw, bh, TYPE_BYTE_GRAY);

            final int[] i13 = host.intRaster(s9);
            final byte[] b14 = host.byteRaster(s10);
            if (i13 != null) {
                clearIntRect(i13, s9.getWidth(), bw, bh);
            } else {
                host.rasterFill(s9, 0);
            }

            final AffineTransform shifted = new AffineTransform(pageT);
            shifted.preConcatenate(AffineTransform.getTranslateInstance(-bx, -by));

            g16 = s9.createGraphics();
            g16.setClip(0, 0, bw, bh);
            g16.setTransform(shifted);
            host.hintsQuality(g16); // quality set, BICUBIC

            final int clipW = bw;
            final int clipH = bh;
            if ((long) clipW * clipH >= PARALLEL_TRANSFORM_PIXELS) {
                final BufferedImage maskDst = s10;
                final BufferedImage maskSrc = s8;
                final Runnable maskResample = () -> {
                    if (!DirectArgbTileBlitter.tryResampleByteGrayBilinear(
                            maskDst, clipW, clipH, shifted, maskSrc, x, y, logicalSrcW, logicalSrcH)) {
                        drawMaskFallback(
                                host, maskDst, b14, clipW, clipH, shifted, maskSrc, x, y, logicalSrcW, logicalSrcH);
                    }
                };
                try {
                    maskTask = maskWorkerPool().submit(maskResample);
                } catch (RejectedExecutionException saturated) {
                    maskTask = null;
                }
                if (maskTask != null) {
                    try {
                        g16.drawImage(s7, x, y, null);
                    } catch (Throwable drawFailure) {
                        // @containment-exempt: awaits maskTask before UtCache release and rethrows with fatal
                        // prioritized
                        final Throwable maskError = awaitMaskFailureQuietly(maskTask);
                        maskTask = null;
                        throw FatalErrors.propagate(FatalErrors.mergeForCleanup(drawFailure, maskError));
                    }
                    final Future<?> completedTask = maskTask;
                    maskTask = null;
                    awaitMaskCompletion(completedTask);
                } else {
                    g16.drawImage(s7, x, y, null);
                    maskResample.run();
                }
            } else {
                g16.drawImage(s7, x, y, null);
                if (!DirectArgbTileBlitter.tryResampleByteGrayBilinear(
                        s10, bw, bh, shifted, s8, x, y, logicalSrcW, logicalSrcH)) {
                    drawMaskFallback(host, s10, b14, bw, bh, shifted, s8, x, y, logicalSrcW, logicalSrcH);
                }
            }

            final AffineTransform oldT = pageG.getTransform();
            pageG.setTransform(new AffineTransform());
            try {
                if (!DirectArgbTileBlitter.tryCompositeOpaqueRgbAndByteAlpha(dst, pageG, bx, by, bw, bh, s9, s10)) {
                    // Merge only the requested bbox: s9/s10 may be pooled oversize images whose
                    // real widths differ, so each raster is indexed by its own stride.
                    for (int j = 0; j <= bh - 1; j++) {
                        final int row9 = j * s9.getWidth();
                        final int row10 = j * s10.getWidth();
                        for (int i = 0; i <= bw - 1; i++) {
                            i13[i + row9] = ((b14[i + row10] & 255) << 24) | (i13[i + row9] & 0xFFFFFF);
                        }
                    }

                    final RenderingHints oldH = pageG.getRenderingHints();
                    try {
                        host.hintsSpeed(pageG); // speed set, NEAREST
                        pageG.drawImage(s9, bx, by, bx + bw, by + bh, 0, 0, bw, bh, null);
                    } finally {
                        pageG.setRenderingHints(oldH);
                    }
                }
            } finally {
                pageG.setTransform(oldT);
            }
        } finally {
            try {
                if (maskTask != null) {
                    awaitMaskFailureQuietly(maskTask);
                }
            } finally {
                try {
                    if (g16 != null) {
                        g16.dispose();
                    }
                } finally {
                    // Release mirrors host order.
                    if (s7 != null) host.poolRelease(s7);
                    if (s8 != null) host.poolRelease(s8);
                    if (s9 != null) host.poolRelease(s9);
                    if (s10 != null) host.poolRelease(s10);
                }
            }
        }
    }

    private static void awaitMaskCompletion(final Future<?> maskTask) {
        final Throwable failure = awaitMaskFailureQuietly(maskTask);
        if (failure != null) {
            throw FatalErrors.propagate(failure);
        }
    }

    private static Throwable awaitMaskFailureQuietly(final Future<?> maskTask) {
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    maskTask.get();
                    return null;
                } catch (InterruptedException interruptedWait) {
                    interrupted = true;
                } catch (ExecutionException executionFailure) {
                    return executionFailure.getCause() != null ? executionFailure.getCause() : executionFailure;
                } catch (Throwable unexpected) {
                    // @containment-exempt: caller merges/propagates with fatal priority after UtCache safety
                    return unexpected;
                }
            }
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static void drawMaskFallback(
            final Helpers host,
            final BufferedImage maskDst,
            final byte[] maskDstBytes,
            final int bw,
            final int bh,
            final AffineTransform shifted,
            final BufferedImage maskSrc,
            final int x,
            final int y,
            final int logicalSrcW,
            final int logicalSrcH) {
        if (maskDstBytes != null) {
            clearByteRect(maskDstBytes, maskDst.getWidth(), bw, bh);
        } else {
            host.rasterFill(maskDst, 0);
        }
        final Graphics2D g15 = maskDst.createGraphics();
        try {
            g15.setClip(0, 0, bw, bh);
            g15.setTransform(shifted);
            host.hintsMask(g15); // quality set, BILINEAR
            if (logicalSrcW == maskSrc.getWidth() && logicalSrcH == maskSrc.getHeight()) {
                g15.drawImage(maskSrc, x, y, null);
            } else {
                g15.drawImage(maskSrc, x, y, x + logicalSrcW, y + logicalSrcH, 0, 0, logicalSrcW, logicalSrcH, null);
            }
        } finally {
            g15.dispose();
        }
    }

    private static void clearIntRect(final int[] data, final int stride, final int width, final int height) {
        if (stride == width) {
            Arrays.fill(data, 0, width * height, 0);
            return;
        }
        for (int j = 0; j < height; j++) {
            final int rowStart = j * stride;
            Arrays.fill(data, rowStart, rowStart + width, 0);
        }
    }

    private static void clearByteRect(final byte[] data, final int stride, final int width, final int height) {
        if (stride == width) {
            Arrays.fill(data, 0, width * height, (byte) 0);
            return;
        }
        for (int j = 0; j < height; j++) {
            final int rowStart = j * stride;
            Arrays.fill(data, rowStart, rowStart + width, (byte) 0);
        }
    }

    private static Helpers resolve(final ClassLoader loader) {
        Helpers resolved = helpers;
        if (resolved == null || resolved.loader != loader) {
            synchronized (AtlasTileBboxDelegate.class) {
                resolved = helpers;
                if (resolved == null || resolved.loader != loader) {
                    resolved = load(loader);
                    helpers = resolved;
                }
            }
        }
        return resolved;
    }

    private static Helpers load(final ClassLoader loader) {
        if (loader == null) {
            throw new IllegalStateException(BOOTSTRAP_UNREACHABLE);
        }
        try {
            final HostTableHandleBinder binder = HostTableHandleBinder.forLoader("atlas-tile-bbox", loader);
            final MethodType hintShape = MethodType.methodType(void.class, Graphics.class);
            return new Helpers(
                    loader,
                    binder.staticCall(
                            "poolGet", MethodType.methodType(BufferedImage.class, int.class, int.class, int.class)),
                    binder.staticCall("poolRelease", MethodType.methodType(void.class, Object.class)),
                    binder.staticCall(
                            "rasterCopy",
                            MethodType.methodType(void.class, BufferedImage.class, BufferedImage.class, int.class)),
                    binder.staticCall("rasterFill", MethodType.methodType(void.class, BufferedImage.class, int.class)),
                    binder.staticCall("rasterInt", MethodType.methodType(int[].class, BufferedImage.class)),
                    binder.staticCall("rasterByte", MethodType.methodType(byte[].class, BufferedImage.class)),
                    binder.staticCall("edgeFill", MethodType.methodType(void.class, BufferedImage.class, int.class)),
                    binder.staticCall("hintsQuality", hintShape),
                    binder.staticCall("hintsSpeed", hintShape),
                    binder.staticCall("hintsMask", hintShape));
        } catch (HostHandles.HostMemberRefused missing) {
            throw new IllegalStateException("atlas tile-bbox host helper missing", missing);
        }
    }

    /**
     * @return the helper owners and members the reviewed table declares, keyed for the
     *     existence probe and for the reflective resolution
     */
    private static Map<String, Set<String>> requiredHelperSignatures() {
        final Map<String, Set<String>> required = new java.util.LinkedHashMap<>();
        required.put(
                AtlasTileBboxPatcher.POOL_OWNER,
                Set.of(
                        AtlasTileBboxPatcher.POOL_GET_MEMBER + AtlasTileBboxPatcher.POOL_GET_DESC,
                        AtlasTileBboxPatcher.POOL_RELEASE_MEMBER + AtlasTileBboxPatcher.POOL_RELEASE_DESC));
        required.put(
                AtlasTileBboxPatcher.RASTER_OWNER,
                Set.of(
                        AtlasTileBboxPatcher.RASTER_COPY_MEMBER + AtlasTileBboxPatcher.RASTER_COPY_DESC,
                        AtlasTileBboxPatcher.RASTER_FILL_MEMBER + AtlasTileBboxPatcher.RASTER_FILL_DESC,
                        AtlasTileBboxPatcher.RASTER_INT_MEMBER + AtlasTileBboxPatcher.RASTER_INT_DESC,
                        AtlasTileBboxPatcher.RASTER_BYTE_MEMBER + AtlasTileBboxPatcher.RASTER_BYTE_DESC));
        required.put(
                AtlasTileBboxPatcher.EDGE_OWNER,
                Set.of(AtlasTileBboxPatcher.EDGE_FILL_MEMBER + AtlasTileBboxPatcher.EDGE_FILL_DESC));
        required.put(
                AtlasTileBboxPatcher.HINTS_OWNER,
                Set.of(
                        AtlasTileBboxPatcher.HINTS_QUALITY_MEMBER + AtlasTileBboxPatcher.HINT_DESC,
                        AtlasTileBboxPatcher.HINTS_SPEED_MEMBER + AtlasTileBboxPatcher.HINT_DESC,
                        AtlasTileBboxPatcher.HINTS_MASK_MEMBER + AtlasTileBboxPatcher.HINT_DESC));
        return java.util.Collections.unmodifiableMap(required);
    }

    private static RuntimeException propagateHelperFailure(final Throwable failure) {
        if (failure instanceof Error error) {
            throw error;
        }
        if (failure instanceof RuntimeException runtime) {
            return runtime;
        }
        return new IllegalStateException("atlas tile-bbox host helper failed", failure);
    }

    /** The host helpers the delegate invokes, resolved against the host class loader. */
    private static final class Helpers {
        private final ClassLoader loader;
        private final MethodHandle poolGet;
        private final MethodHandle poolRelease;
        private final MethodHandle rasterCopy;
        private final MethodHandle rasterFill;
        private final MethodHandle intRaster;
        private final MethodHandle byteRaster;
        private final MethodHandle edgeFill;
        private final MethodHandle hintsQuality;
        private final MethodHandle hintsSpeed;
        private final MethodHandle hintsMask;

        private Helpers(
                final ClassLoader loader,
                final MethodHandle poolGet,
                final MethodHandle poolRelease,
                final MethodHandle rasterCopy,
                final MethodHandle rasterFill,
                final MethodHandle intRaster,
                final MethodHandle byteRaster,
                final MethodHandle edgeFill,
                final MethodHandle hintsQuality,
                final MethodHandle hintsSpeed,
                final MethodHandle hintsMask) {
            this.loader = loader;
            this.poolGet = poolGet;
            this.poolRelease = poolRelease;
            this.rasterCopy = rasterCopy;
            this.rasterFill = rasterFill;
            this.intRaster = intRaster;
            this.byteRaster = byteRaster;
            this.edgeFill = edgeFill;
            this.hintsQuality = hintsQuality;
            this.hintsSpeed = hintsSpeed;
            this.hintsMask = hintsMask;
        }

        private BufferedImage poolGet(final int width, final int height, final int type) {
            try {
                return (BufferedImage) poolGet.invokeExact(width, height, type);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagateHelperFailure(failure);
            }
        }

        private void poolRelease(final Object image) {
            try {
                poolRelease.invokeExact(image);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagateHelperFailure(failure);
            }
        }

        private void rasterCopy(final BufferedImage src, final BufferedImage dst, final int mode) {
            try {
                rasterCopy.invokeExact(src, dst, mode);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagateHelperFailure(failure);
            }
        }

        private void rasterFill(final BufferedImage image, final int value) {
            try {
                rasterFill.invokeExact(image, value);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagateHelperFailure(failure);
            }
        }

        private int[] intRaster(final BufferedImage image) {
            try {
                return (int[]) intRaster.invokeExact(image);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagateHelperFailure(failure);
            }
        }

        private byte[] byteRaster(final BufferedImage image) {
            try {
                return (byte[]) byteRaster.invokeExact(image);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagateHelperFailure(failure);
            }
        }

        private void edgeFill(final BufferedImage image, final int threshold) {
            try {
                edgeFill.invokeExact(image, threshold);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagateHelperFailure(failure);
            }
        }

        private void hintsQuality(final Graphics graphics) {
            try {
                hintsQuality.invokeExact(graphics);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagateHelperFailure(failure);
            }
        }

        private void hintsSpeed(final Graphics graphics) {
            try {
                hintsSpeed.invokeExact(graphics);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagateHelperFailure(failure);
            }
        }

        private void hintsMask(final Graphics graphics) {
            try {
                hintsMask.invokeExact(graphics);
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw propagateHelperFailure(failure);
            }
        }
    }
}
