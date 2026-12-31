package dev.turboism.adapter.cubism.preview;

import dev.turboism.core.reflect.HostClassCache;
import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.reflect.ReflectCaches;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.preview.PreviewRawFrame;
import dev.turboism.sdk.io.LosslessPngEncoder;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentSampleModel;
import java.awt.image.DataBuffer;
import java.awt.image.DataBufferByte;
import java.awt.image.DataBufferInt;
import java.awt.image.Raster;
import java.awt.image.SinglePixelPackedSampleModel;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.invoke.MethodHandle;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;

/**
 * Reads the preview framebuffer on its own JOGL context; never captures the desktop.
 *
 * <p>Caches JOGL {@link MethodHandle}s and the {@code GLRunnable} proxy factory per concrete
 * drawable class so a session can reuse one {@code AWTGLReadBufferUtil} and one proxy callback
 * across frames without per-frame reflection lookup or off-heap buffer churn.</p>
 */
final class PreviewFramebufferCapture implements RuntimePreviewSurfaceRegistry.CaptureSession {

    private static final AtomicLong BINDING_INITS = new AtomicLong();

    private static final ReflectCaches.PerClassCache<JoglBindings> JOGL_BINDINGS = ReflectCaches.perClass(type -> {
        BINDING_INITS.incrementAndGet();
        return JoglBindings.bind(type);
    });

    private final Object drawable;
    private final boolean includeAlpha;
    private final JoglBindings bindings;
    private final Object reader;
    private final Object runnableProxy;
    private final AtomicReference<GlAction> pendingAction = new AtomicReference<>();
    private final AtomicReference<Exception> pendingFailure = new AtomicReference<>();
    private final AtomicBoolean closed = new AtomicBoolean();

    static PreviewFramebufferCapture open(final Object panel) throws Exception {
        return open(panel, true);
    }

    static PreviewFramebufferCapture open(final Object panel, final boolean includeAlpha) throws Exception {
        final Object wrapper = resolveViewPanel(panel);
        return new PreviewFramebufferCapture(wrapper, resolveDrawable(wrapper), includeAlpha);
    }

    PreviewFramebufferCapture(final Object wrapper, final Object drawable) throws Exception {
        this(wrapper, drawable, true);
    }

    PreviewFramebufferCapture(final Object wrapper, final Object drawable, final boolean includeAlpha)
            throws Exception {
        this.drawable = Objects.requireNonNull(drawable, "drawable");
        this.includeAlpha = includeAlpha;
        this.bindings = JOGL_BINDINGS.get(drawable.getClass()).requireReady();
        final Object profile = invoke(wrapper, "getGlProfile");
        this.reader = bindings.newReader(profile, includeAlpha);
        this.runnableProxy = bindings.newRunnableProxy(this::handleRunnableCallback);
    }

    @Override
    public boolean includesAlpha() {
        return includeAlpha;
    }

    @Override
    public Object drawable() {
        return drawable;
    }

    @Override
    public BufferedImage capture() throws Exception {
        if (closed.get()) {
            throw new IllegalStateException("Preview framebuffer capture is closed");
        }
        final AtomicReference<BufferedImage> pixels = new AtomicReference<>();
        withContext(gl -> pixels.set(bindings.readPixelsToBufferedImage(reader, gl)));
        final BufferedImage image = pixels.get();
        if (image == null) {
            throw new IllegalStateException("Preview framebuffer unavailable");
        }
        return image;
    }

    @Override
    public PreviewRawFrame captureRaw() throws Exception {
        return toRawFrame(capture());
    }

    @Override
    public void close() throws Exception {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        withContext(gl -> bindings.disposeReader(reader, gl));
    }

    private Object handleRunnableCallback(
            final Object proxy, final java.lang.reflect.Method method, final Object[] arguments) {
        final String name = method.getName();
        if ("run".equals(name)) {
            final GlAction action = pendingAction.get();
            if (action != null) {
                try {
                    final Object gl = bindings.getGl(arguments[0]);
                    action.run(gl);
                } catch (Exception failure) {
                    pendingFailure.set(failure);
                } catch (Throwable failure) {
                    FatalErrors.rethrowIfFatal(failure);
                    pendingFailure.set(new IllegalStateException("Preview GL callback failed", failure));
                }
            }
            return Boolean.TRUE;
        }
        if ("toString".equals(name)) {
            return "Turboism preview capture";
        }
        if ("hashCode".equals(name)) {
            return System.identityHashCode(proxy);
        }
        return arguments != null && arguments.length == 1 && proxy == arguments[0];
    }

    private void withContext(final GlAction action) throws Exception {
        pendingFailure.set(null);
        pendingAction.set(action);
        try {
            bindings.invokeDrawable(drawable, runnableProxy);
        } finally {
            pendingAction.set(null);
        }
        final Exception failure = pendingFailure.getAndSet(null);
        if (failure != null) {
            throw failure;
        }
    }

    static PreviewRawFrame toRawFrame(final BufferedImage image) {
        Objects.requireNonNull(image, "image");
        final int width = image.getWidth();
        final int height = image.getHeight();
        final boolean hasAlpha = image.getColorModel().hasAlpha();
        final PreviewRawFrame.PixelFormat format =
                hasAlpha ? PreviewRawFrame.PixelFormat.RGBA : PreviewRawFrame.PixelFormat.RGB;
        final long expectedBytes = (long) width * (long) height * format.bytesPerPixel();
        if (expectedBytes > PreviewRawFrame.MAX_PIXEL_BYTES) {
            throw new IllegalArgumentException(
                    "Preview frame size " + expectedBytes + " exceeds maximum " + PreviewRawFrame.MAX_PIXEL_BYTES);
        }
        final byte[] out = new byte[(int) expectedBytes];
        final DataBuffer buffer = image.getRaster().getDataBuffer();
        if (image.getType() == BufferedImage.TYPE_3BYTE_BGR && buffer instanceof DataBufferByte byteBuf) {
            final byte[] src = byteBuf.getData();
            for (int i = 0; i < out.length; i += 3) {
                out[i] = src[i + 2];
                out[i + 1] = src[i + 1];
                out[i + 2] = src[i];
            }
        } else if (image.getType() == BufferedImage.TYPE_4BYTE_ABGR && buffer instanceof DataBufferByte byteBuf) {
            final byte[] src = byteBuf.getData();
            for (int i = 0; i < out.length; i += 4) {
                out[i] = src[i + 3];
                out[i + 1] = src[i + 2];
                out[i + 2] = src[i + 1];
                out[i + 3] = src[i];
            }
        } else if (image.getType() == BufferedImage.TYPE_INT_RGB && buffer instanceof DataBufferInt intBuf) {
            final int[] src = intBuf.getData();
            int dst = 0;
            for (int argb : src) {
                out[dst++] = (byte) ((argb >>> 16) & 0xFF);
                out[dst++] = (byte) ((argb >>> 8) & 0xFF);
                out[dst++] = (byte) (argb & 0xFF);
            }
        } else if (image.getType() == BufferedImage.TYPE_INT_ARGB && buffer instanceof DataBufferInt intBuf) {
            final int[] src = intBuf.getData();
            int dst = 0;
            for (int argb : src) {
                out[dst++] = (byte) ((argb >>> 16) & 0xFF);
                out[dst++] = (byte) ((argb >>> 8) & 0xFF);
                out[dst++] = (byte) (argb & 0xFF);
                out[dst++] = (byte) ((argb >>> 24) & 0xFF);
            }
        } else {
            final int[] argb = image.getRGB(0, 0, width, height, null, 0, width);
            int dst = 0;
            if (hasAlpha) {
                for (int pixel : argb) {
                    out[dst++] = (byte) ((pixel >>> 16) & 0xFF);
                    out[dst++] = (byte) ((pixel >>> 8) & 0xFF);
                    out[dst++] = (byte) (pixel & 0xFF);
                    out[dst++] = (byte) ((pixel >>> 24) & 0xFF);
                }
            } else {
                for (int pixel : argb) {
                    out[dst++] = (byte) ((pixel >>> 16) & 0xFF);
                    out[dst++] = (byte) ((pixel >>> 8) & 0xFF);
                    out[dst++] = (byte) (pixel & 0xFF);
                }
            }
        }
        return new PreviewRawFrame(width, height, format, out);
    }

    static byte[] encodePng(final BufferedImage image) throws IOException {
        final int width = image.getWidth();
        final int height = image.getHeight();
        final Raster raster = image.getRaster();
        final boolean packedOrigin = width > 0
                && height > 0
                && raster.getMinX() == 0
                && raster.getMinY() == 0
                && raster.getSampleModelTranslateX() == 0
                && raster.getSampleModelTranslateY() == 0
                && raster.getWidth() == width
                && raster.getHeight() == height;
        if (packedOrigin
                && raster.getDataBuffer() instanceof DataBufferInt intBuf
                && intBuf.getNumBanks() == 1
                && intBuf.getOffset() == 0
                && raster.getSampleModel() instanceof SinglePixelPackedSampleModel sp
                && sp.getScanlineStride() == width
                && (long) width * height <= intBuf.getData().length) {
            final int[] masks = sp.getBitMasks();
            if (image.getType() == BufferedImage.TYPE_INT_ARGB
                    && masks.length == 4
                    && masks[0] == 0x00FF0000
                    && masks[1] == 0x0000FF00
                    && masks[2] == 0x000000FF
                    && masks[3] == 0xFF000000) {
                return LosslessPngEncoder.encodeArgb(intBuf.getData(), width, height);
            }
            if (image.getType() == BufferedImage.TYPE_INT_RGB
                    && masks.length == 3
                    && masks[0] == 0x00FF0000
                    && masks[1] == 0x0000FF00
                    && masks[2] == 0x000000FF) {
                final ByteArrayOutputStream encoded = new ByteArrayOutputStream();
                LosslessPngEncoder.writeRgb(intBuf.getData(), width, height, encoded);
                return encoded.toByteArray();
            }
        }
        if (packedOrigin
                && raster.getDataBuffer() instanceof DataBufferByte byteBuf
                && byteBuf.getNumBanks() == 1
                && byteBuf.getOffset() == 0
                && raster.getSampleModel() instanceof ComponentSampleModel cm) {
            final int pixelCount = width * height;
            final byte[] src = byteBuf.getData();
            if (image.getType() == BufferedImage.TYPE_4BYTE_ABGR
                    && cm.getPixelStride() == 4
                    && cm.getScanlineStride() == width * 4
                    && src.length >= pixelCount * 4) {
                final int[] argb = new int[pixelCount];
                for (int i = 0, s = 0; i < pixelCount; i++, s += 4) {
                    argb[i] = ((src[s] & 0xFF) << 24)
                            | ((src[s + 3] & 0xFF) << 16)
                            | ((src[s + 2] & 0xFF) << 8)
                            | (src[s + 1] & 0xFF);
                }
                return LosslessPngEncoder.encodeArgb(argb, width, height);
            }
            if (image.getType() == BufferedImage.TYPE_3BYTE_BGR
                    && cm.getPixelStride() == 3
                    && cm.getScanlineStride() == width * 3
                    && src.length >= pixelCount * 3) {
                final int[] rgb = new int[pixelCount];
                for (int i = 0, s = 0; i < pixelCount; i++, s += 3) {
                    rgb[i] = ((src[s + 2] & 0xFF) << 16) | ((src[s + 1] & 0xFF) << 8) | (src[s] & 0xFF);
                }
                final ByteArrayOutputStream encoded = new ByteArrayOutputStream();
                LosslessPngEncoder.writeRgb(rgb, width, height, encoded);
                return encoded.toByteArray();
            }
        }
        final ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", encoded)) {
            throw new IllegalStateException("PNG encoder unavailable");
        }
        return encoded.toByteArray();
    }

    static Object resolveViewPanel(final Object panel) throws Exception {
        return invoke(panel, "getViewPanel");
    }

    static Object resolveDrawable(final Object wrapper) throws Exception {
        return invoke(wrapper, "getRaw_glJPanel");
    }

    static Object invoke(final Object target, final String name) throws Exception {
        final var candidates = HostHandleBinder.declaredCandidates(target.getClass(), name, 0);
        if (candidates.isEmpty()) {
            throw new NoSuchMethodException(target.getClass().getName() + "#" + name);
        }
        return candidates.get(0).invoke(target);
    }

    /** Cold-init count of per-class JOGL readback bindings (for unit tests). */
    static long bindingInitCount() {
        return BINDING_INITS.get();
    }

    @FunctionalInterface
    private interface GlAction {
        void run(Object gl) throws Exception;
    }

    private static final class JoglBindings {
        private final MethodHandle drawableInvoke;
        private final MethodHandle drawableGetGl;
        private final MethodHandle readerConstructor;
        private final MethodHandle readPixelsToBufferedImage;
        private final MethodHandle disposeReader;
        private final MethodHandle runnableProxyFactory;
        private final Exception failure;

        private JoglBindings(
                final MethodHandle drawableInvoke,
                final MethodHandle drawableGetGl,
                final MethodHandle readerConstructor,
                final MethodHandle readPixelsToBufferedImage,
                final MethodHandle disposeReader,
                final MethodHandle runnableProxyFactory,
                final Exception failure) {
            this.drawableInvoke = drawableInvoke;
            this.drawableGetGl = drawableGetGl;
            this.readerConstructor = readerConstructor;
            this.readPixelsToBufferedImage = readPixelsToBufferedImage;
            this.disposeReader = disposeReader;
            this.runnableProxyFactory = runnableProxyFactory;
            this.failure = failure;
        }

        static JoglBindings bind(final Class<?> drawableClass) {
            try {
                final ClassLoader loader = drawableClass.getClassLoader();
                final Class<?> runnableType = HostClassCache.load(loader, "com.jogamp.opengl.GLRunnable", false);
                final Class<?> drawableType = HostClassCache.load(loader, "com.jogamp.opengl.GLAutoDrawable", false);
                final Class<?> glType = HostClassCache.load(loader, "com.jogamp.opengl.GL", false);
                final Class<?> profileType = HostClassCache.load(loader, "com.jogamp.opengl.GLProfile", false);
                final Class<?> readerType =
                        HostClassCache.load(loader, "com.jogamp.opengl.util.awt.AWTGLReadBufferUtil", true);

                final MethodHandle invokeHandle =
                        HostHandleBinder.method(drawableType, "invoke", boolean.class, runnableType);
                final MethodHandle getGlHandle = HostHandleBinder.method(drawableType, "getGL");
                final MethodHandle readerCtor = HostHandleBinder.constructor(readerType, profileType, boolean.class);
                final MethodHandle readPixelsHandle =
                        HostHandleBinder.method(readerType, "readPixelsToBufferedImage", glType, boolean.class);
                final MethodHandle disposeHandle = HostHandleBinder.method(readerType, "dispose", glType);

                final InvocationHandler seed = (proxy, method, args) -> Boolean.TRUE;
                final Class<?> proxyClass = Proxy.newProxyInstance(
                                runnableType.getClassLoader(), new Class<?>[] {runnableType}, seed)
                        .getClass();
                final MethodHandle proxyFactory = HostHandleBinder.constructor(proxyClass, InvocationHandler.class);

                return new JoglBindings(
                        invokeHandle, getGlHandle, readerCtor, readPixelsHandle, disposeHandle, proxyFactory, null);
            } catch (Exception failure) {
                return new JoglBindings(null, null, null, null, null, null, failure);
            }
        }

        JoglBindings requireReady() throws Exception {
            if (failure != null) {
                throw failure;
            }
            return this;
        }

        Object newReader(final Object profile, final boolean includeAlpha) throws Exception {
            try {
                return readerConstructor.invoke(profile, includeAlpha);
            } catch (Exception failure) {
                throw failure;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException("Failed to construct AWTGLReadBufferUtil", failure);
            }
        }

        Object newRunnableProxy(final InvocationHandler handler) throws Exception {
            try {
                return runnableProxyFactory.invoke(handler);
            } catch (Exception failure) {
                throw failure;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException("Failed to instantiate GLRunnable proxy", failure);
            }
        }

        void invokeDrawable(final Object drawable, final Object callback) throws Exception {
            try {
                drawableInvoke.invoke(drawable, true, callback);
            } catch (Exception failure) {
                throw failure;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException("GLAutoDrawable.invoke failed", failure);
            }
        }

        Object getGl(final Object drawable) throws Exception {
            try {
                return drawableGetGl.invoke(drawable);
            } catch (Exception failure) {
                throw failure;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException("GLAutoDrawable.getGL failed", failure);
            }
        }

        BufferedImage readPixelsToBufferedImage(final Object reader, final Object gl) throws Exception {
            try {
                return (BufferedImage) readPixelsToBufferedImage.invoke(reader, gl, true);
            } catch (Exception failure) {
                throw failure;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException("AWTGLReadBufferUtil.readPixelsToBufferedImage failed", failure);
            }
        }

        void disposeReader(final Object reader, final Object gl) throws Exception {
            try {
                disposeReader.invoke(reader, gl);
            } catch (Exception failure) {
                throw failure;
            } catch (Throwable failure) {
                FatalErrors.rethrowIfFatal(failure);
                throw new IllegalStateException("AWTGLReadBufferUtil.dispose failed", failure);
            }
        }
    }
}
