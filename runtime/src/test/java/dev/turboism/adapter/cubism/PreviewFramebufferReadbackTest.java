package dev.turboism.adapter.cubism;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.jogamp.opengl.GL;
import com.jogamp.opengl.GL2ES3;
import dev.turboism.adapter.cubism.preview.PreviewSurfaceRegistryTestSupport;
import dev.turboism.adapter.cubism.workspace.PreviewCaptureHostOperations;
import dev.turboism.sdk.cubism.preview.PreviewRawFrame;
import java.awt.image.BufferedImage;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class PreviewFramebufferReadbackTest {
    @Test
    void readsTheFullPhysicalCanvasAtHighDpi() throws Exception {
        final BufferedImage image = new ReadbackFixture(7, 8).read();
        assertNotNull(image);
        assertEquals(3, image.getWidth());
        assertEquals(3, image.getHeight());
    }

    @Test
    void readsResolvedPixelsBeforeDeletingTheFramebuffer() throws Exception {
        final ReadbackFixture fixture = new ReadbackFixture(7, 8);

        final BufferedImage image = fixture.read();

        assertNotNull(image);
        assertEquals(0xFF804020, image.getRGB(0, 0));
        assertEquals(List.of("read:11", "delete:11"), fixture.operations);
        assertEquals(7, fixture.drawFramebuffer);
        assertEquals(8, fixture.readFramebuffer);
        assertEquals(42, fixture.texture);
    }

    @Test
    void readsTheDefaultFramebufferOnlyOnceAndRestoresItsReadBuffer() throws Exception {
        final ReadbackFixture fixture = new ReadbackFixture(0, 0);

        assertNotNull(fixture.read());

        assertEquals(List.of("read:0"), fixture.operations);
        assertEquals(0x0404, fixture.readBuffer);
    }

    @Test
    void restoresBindingsAndDeletesTemporaryObjectsWhenReadbackFails() throws Exception {
        final ReadbackFixture fixture = new ReadbackFixture(7, 8);
        fixture.failRead = true;

        assertNull(fixture.read());

        assertEquals(List.of("read:11", "delete:11"), fixture.operations);
        assertEquals(7, fixture.drawFramebuffer);
        assertEquals(8, fixture.readFramebuffer);
        assertEquals(42, fixture.texture);
    }

    @Test
    void bindsDrawableAndGlClassesOnceAcrossRepeatedDefaultAndMsaaReadbacks() throws Exception {
        // Warm both default framebuffer and MSAA FBO resolve branches once.
        final ReadbackFixture warmDefault = new ReadbackFixture(0, 0);
        assertNotNull(warmDefault.read());
        final ReadbackFixture warmMsaa = new ReadbackFixture(7, 8);
        assertNotNull(warmMsaa.read());

        final long glInitsAfterWarm = bindingInitCount("glBindingInitCount");
        final long drawableInitsAfterWarm = bindingInitCount("drawableBindingInitCount");

        // Repeated invocations on the same Drawable and GL proxy classes must reuse ClassValue bindings
        // without re-resolving any handles across both default-framebuffer and MSAA resolve paths.
        for (int i = 0; i < 5; i++) {
            final ReadbackFixture defaultFixture = new ReadbackFixture(0, 0);
            final BufferedImage defaultImage = defaultFixture.read();
            assertNotNull(defaultImage);
            assertEquals(0xFF804020, defaultImage.getRGB(0, 0));
            assertEquals(List.of("read:0"), defaultFixture.operations);
            assertEquals(0x0404, defaultFixture.readBuffer);

            final ReadbackFixture msaaFixture = new ReadbackFixture(7, 8);
            final BufferedImage msaaImage = msaaFixture.read();
            assertNotNull(msaaImage);
            assertEquals(0xFF804020, msaaImage.getRGB(0, 0));
            assertEquals(List.of("read:11", "delete:11"), msaaFixture.operations);
            assertEquals(7, msaaFixture.drawFramebuffer);
            assertEquals(8, msaaFixture.readFramebuffer);
            assertEquals(42, msaaFixture.texture);
        }

        assertEquals(
                glInitsAfterWarm,
                bindingInitCount("glBindingInitCount"),
                "GL readback bindings must initialize once per GL class");
        assertEquals(
                drawableInitsAfterWarm,
                bindingInitCount("drawableBindingInitCount"),
                "Drawable bindings must initialize once per drawable class");
    }

    @Test
    void reusesSingleAwtGlReadBufferUtilAndCachesHandlesAcrossRawAndBufferedCaptures() throws Exception {
        FakeJoglHook.reset();
        final BufferedImage rgbImage = new BufferedImage(2, 1, BufferedImage.TYPE_3BYTE_BGR);
        rgbImage.setRGB(0, 0, 0xFF112233);
        rgbImage.setRGB(1, 0, 0xFF445566);
        FakeJoglHook.NEXT_IMAGE.set(rgbImage);

        final FakeJoglLoader loader = new FakeJoglLoader();
        final Object panel = loader.newPanel();

        try (var capture = PreviewSurfaceRegistryTestSupport.openCapture(panel)) {
            final long initsAfterFirstOpen = PreviewSurfaceRegistryTestSupport.framebufferCaptureBindingInitCount();

            final PreviewRawFrame first = capture.captureRaw();
            assertEquals(2, first.width());
            assertEquals(1, first.height());
            assertEquals(PreviewRawFrame.PixelFormat.RGB, first.format());
            assertEquals(6, first.pixels().length);
            assertEquals((byte) 0x11, first.pixels()[0]);
            assertEquals((byte) 0x22, first.pixels()[1]);
            assertEquals((byte) 0x33, first.pixels()[2]);
            assertEquals((byte) 0x44, first.pixels()[3]);
            assertEquals((byte) 0x55, first.pixels()[4]);
            assertEquals((byte) 0x66, first.pixels()[5]);

            final BufferedImage rgbaImage = new BufferedImage(1, 1, BufferedImage.TYPE_4BYTE_ABGR);
            rgbaImage.setRGB(0, 0, 0x80AABBCC);
            FakeJoglHook.NEXT_IMAGE.set(rgbaImage);

            final PreviewRawFrame second = capture.captureRaw();
            assertEquals(PreviewRawFrame.PixelFormat.RGBA, second.format());
            assertEquals((byte) 0xAA, second.pixels()[0]);
            assertEquals((byte) 0xBB, second.pixels()[1]);
            assertEquals((byte) 0xCC, second.pixels()[2]);
            assertEquals((byte) 0x80, second.pixels()[3]);

            final BufferedImage third = capture.capture();
            assertNotNull(third);

            assertEquals(
                    1, FakeJoglHook.READER_INITS.get(), "AWTGLReadBufferUtil must be constructed once per session");
            assertEquals(0, FakeJoglHook.READER_DISPOSES.get(), "reader must stay alive while session is open");
            assertEquals(3, FakeJoglHook.DRAWABLE_INVOKES.get(), "each frame triggers exactly 1 GLAutoDrawable.invoke");
            assertEquals(3, FakeJoglHook.READ_CALLS.get());
            assertEquals(
                    initsAfterFirstOpen,
                    PreviewSurfaceRegistryTestSupport.framebufferCaptureBindingInitCount(),
                    "JOGL MethodHandles and proxy factory must initialize once per drawable class");
        }

        assertEquals(1, FakeJoglHook.READER_DISPOSES.get(), "closing the session disposes AWTGLReadBufferUtil once");
        assertEquals(4, FakeJoglHook.DRAWABLE_INVOKES.get(), "close triggers one final GLAutoDrawable.invoke");

        // Opening a second session on the same drawable class reuses the cached MethodHandles/proxy factory.
        final long initsBeforeSecondSession = PreviewSurfaceRegistryTestSupport.framebufferCaptureBindingInitCount();
        try (var secondSession = PreviewSurfaceRegistryTestSupport.openCapture(panel)) {
            assertNotNull(secondSession.captureRaw());
        }
        assertEquals(
                initsBeforeSecondSession,
                PreviewSurfaceRegistryTestSupport.framebufferCaptureBindingInitCount(),
                "second session on same drawable class must reuse cached MethodHandle bindings");
        assertEquals(2, FakeJoglHook.READER_INITS.get());
        assertEquals(2, FakeJoglHook.READER_DISPOSES.get());
    }

    /** Public static hook invoked by bytecode-generated fake JOGL classes in {@link FakeJoglLoader}. */
    public static final class FakeJoglHook {
        static final AtomicInteger READER_INITS = new AtomicInteger();
        static final AtomicInteger READER_DISPOSES = new AtomicInteger();
        static final AtomicInteger DRAWABLE_INVOKES = new AtomicInteger();
        static final AtomicInteger READ_CALLS = new AtomicInteger();
        static final AtomicReference<BufferedImage> NEXT_IMAGE = new AtomicReference<>();

        static void reset() {
            READER_INITS.set(0);
            READER_DISPOSES.set(0);
            DRAWABLE_INVOKES.set(0);
            READ_CALLS.set(0);
            NEXT_IMAGE.set(null);
        }

        public static void onReaderInit() {
            READER_INITS.incrementAndGet();
        }

        public static BufferedImage onReadPixels(final boolean awflip) {
            if (!awflip) {
                throw new IllegalArgumentException("awflip must remain true to preserve vertical flip orientation");
            }
            READ_CALLS.incrementAndGet();
            return NEXT_IMAGE.get();
        }

        public static void onDispose() {
            READER_DISPOSES.incrementAndGet();
        }

        public static void onDrawableInvoke() {
            DRAWABLE_INVOKES.incrementAndGet();
        }
    }

    /** Child-first test loader providing minimal JOGL stubs so PreviewFramebufferCapture runs without native GL. */
    private static final class FakeJoglLoader extends ClassLoader {
        private static final String HOOK = FakeJoglHook.class.getName().replace('.', '/');
        private final Map<String, byte[]> bytecode = new HashMap<>();

        FakeJoglLoader() {
            super(PreviewFramebufferReadbackTest.class.getClassLoader());
            bytecode.put("com.jogamp.opengl.GL", emptyInterface("com/jogamp/opengl/GL"));
            bytecode.put("com.jogamp.opengl.GLProfile", simpleClass("com/jogamp/opengl/GLProfile"));
            bytecode.put("com.jogamp.opengl.GLRunnable", glRunnableInterface());
            bytecode.put("com.jogamp.opengl.GLAutoDrawable", glAutoDrawableInterface());
            bytecode.put("com.jogamp.opengl.util.awt.AWTGLReadBufferUtil", awtGlReadBufferUtilClass());
            bytecode.put("com.jogamp.opengl.FakeGL", implClass("com/jogamp/opengl/FakeGL", "com/jogamp/opengl/GL"));
            bytecode.put("com.jogamp.opengl.FakeDrawable", fakeDrawableClass());
        }

        Object newPanel() throws Exception {
            final Object profile =
                    loadClass("com.jogamp.opengl.GLProfile").getConstructor().newInstance();
            final Object gl =
                    loadClass("com.jogamp.opengl.FakeGL").getConstructor().newInstance();
            final Object drawable = loadClass("com.jogamp.opengl.FakeDrawable")
                    .getConstructor(loadClass("com.jogamp.opengl.GL"))
                    .newInstance(gl);
            final Object wrapper = new Object() {
                public Object getRaw_glJPanel() {
                    return drawable;
                }

                public Object getGlProfile() {
                    return profile;
                }
            };
            return new Object() {
                public Object getViewPanel() {
                    return wrapper;
                }
            };
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            final byte[] bytes = bytecode.get(name);
            if (bytes != null) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null) {
                    loaded = defineClass(name, bytes, 0, bytes.length);
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
            return super.loadClass(name, resolve);
        }

        private static byte[] emptyInterface(final String internalName) {
            final ClassWriter cw = new ClassWriter(0);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                    internalName,
                    null,
                    "java/lang/Object",
                    null);
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] simpleClass(final String internalName) {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] implClass(final String internalName, final String iface) {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", new String[] {iface});
            final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] glRunnableInterface() {
            final ClassWriter cw = new ClassWriter(0);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                    "com/jogamp/opengl/GLRunnable",
                    null,
                    "java/lang/Object",
                    null);
            cw.visitMethod(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT,
                            "run",
                            "(Lcom/jogamp/opengl/GLAutoDrawable;)Z",
                            null,
                            null)
                    .visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] glAutoDrawableInterface() {
            final ClassWriter cw = new ClassWriter(0);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT | Opcodes.ACC_INTERFACE,
                    "com/jogamp/opengl/GLAutoDrawable",
                    null,
                    "java/lang/Object",
                    null);
            cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "getGL", "()Lcom/jogamp/opengl/GL;", null, null)
                    .visitEnd();
            cw.visitMethod(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT,
                            "invoke",
                            "(ZLcom/jogamp/opengl/GLRunnable;)Z",
                            null,
                            null)
                    .visitEnd();
            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] fakeDrawableClass() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC,
                    "com/jogamp/opengl/FakeDrawable",
                    null,
                    "java/lang/Object",
                    new String[] {"com/jogamp/opengl/GLAutoDrawable"});
            cw.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "gl", "Lcom/jogamp/opengl/GL;", null, null)
                    .visitEnd();
            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Lcom/jogamp/opengl/GL;)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitVarInsn(Opcodes.ALOAD, 1);
            init.visitFieldInsn(Opcodes.PUTFIELD, "com/jogamp/opengl/FakeDrawable", "gl", "Lcom/jogamp/opengl/GL;");
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor getGl =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "getGL", "()Lcom/jogamp/opengl/GL;", null, null);
            getGl.visitCode();
            getGl.visitVarInsn(Opcodes.ALOAD, 0);
            getGl.visitFieldInsn(Opcodes.GETFIELD, "com/jogamp/opengl/FakeDrawable", "gl", "Lcom/jogamp/opengl/GL;");
            getGl.visitInsn(Opcodes.ARETURN);
            getGl.visitMaxs(0, 0);
            getGl.visitEnd();

            final MethodVisitor invoke =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "invoke", "(ZLcom/jogamp/opengl/GLRunnable;)Z", null, null);
            invoke.visitCode();
            invoke.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK, "onDrawableInvoke", "()V", false);
            invoke.visitVarInsn(Opcodes.ALOAD, 2);
            invoke.visitVarInsn(Opcodes.ALOAD, 0);
            invoke.visitMethodInsn(
                    Opcodes.INVOKEINTERFACE,
                    "com/jogamp/opengl/GLRunnable",
                    "run",
                    "(Lcom/jogamp/opengl/GLAutoDrawable;)Z",
                    true);
            invoke.visitInsn(Opcodes.IRETURN);
            invoke.visitMaxs(0, 0);
            invoke.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }

        private static byte[] awtGlReadBufferUtilClass() {
            final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            cw.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC,
                    "com/jogamp/opengl/util/awt/AWTGLReadBufferUtil",
                    null,
                    "java/lang/Object",
                    null);
            final MethodVisitor init =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(Lcom/jogamp/opengl/GLProfile;Z)V", null, null);
            init.visitCode();
            init.visitVarInsn(Opcodes.ALOAD, 0);
            init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            init.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK, "onReaderInit", "()V", false);
            init.visitInsn(Opcodes.RETURN);
            init.visitMaxs(0, 0);
            init.visitEnd();

            final MethodVisitor read = cw.visitMethod(
                    Opcodes.ACC_PUBLIC,
                    "readPixelsToBufferedImage",
                    "(Lcom/jogamp/opengl/GL;Z)Ljava/awt/image/BufferedImage;",
                    null,
                    null);
            read.visitCode();
            read.visitVarInsn(Opcodes.ILOAD, 2);
            read.visitMethodInsn(
                    Opcodes.INVOKESTATIC, HOOK, "onReadPixels", "(Z)Ljava/awt/image/BufferedImage;", false);
            read.visitInsn(Opcodes.ARETURN);
            read.visitMaxs(0, 0);
            read.visitEnd();

            final MethodVisitor dispose =
                    cw.visitMethod(Opcodes.ACC_PUBLIC, "dispose", "(Lcom/jogamp/opengl/GL;)V", null, null);
            dispose.visitCode();
            dispose.visitMethodInsn(Opcodes.INVOKESTATIC, HOOK, "onDispose", "()V", false);
            dispose.visitInsn(Opcodes.RETURN);
            dispose.visitMaxs(0, 0);
            dispose.visitEnd();

            cw.visitEnd();
            return cw.toByteArray();
        }
    }

    private static long bindingInitCount(final String methodName) throws Exception {
        final var method = PreviewCaptureHostOperations.class.getDeclaredMethod(methodName);
        method.setAccessible(true);
        return (Long) method.invoke(null);
    }

    public static final class Drawable {
        private final GL gl;

        Drawable(final GL gl) {
            this.gl = gl;
        }

        public GL getGL() {
            return gl;
        }

        public int getSurfaceWidth() {
            return 3;
        }

        public int getSurfaceHeight() {
            return 3;
        }
    }

    private static final class ReadbackFixture {
        private int drawFramebuffer;
        private int readFramebuffer;
        private int texture = 42;
        private int readBuffer = 0x0404;
        private boolean failRead;
        private boolean resolved;
        private final List<String> operations = new ArrayList<>();

        ReadbackFixture(final int drawFramebuffer, final int readFramebuffer) {
            this.drawFramebuffer = drawFramebuffer;
            this.readFramebuffer = readFramebuffer;
        }

        BufferedImage read() throws Exception {
            final GL gl = (GL) Proxy.newProxyInstance(
                    getClass().getClassLoader(), new Class<?>[] {GL2ES3.class}, (proxy, method, arguments) -> {
                        switch (method.getName()) {
                            case "glGetIntegerv" ->
                                ((int[]) arguments[1])[(Integer) arguments[2]] = switch ((Integer) arguments[0]) {
                                    case 0x8CA6 -> drawFramebuffer;
                                    case 0x8CAA -> readFramebuffer;
                                    case 0x8069 -> texture;
                                    case 0x0C02 -> readBuffer;
                                    default -> 0;
                                };
                            case "glBindFramebuffer" -> {
                                final int target = (Integer) arguments[0];
                                if (target == 0x8D40 || target == 0x8CA9) drawFramebuffer = (Integer) arguments[1];
                                if (target == 0x8D40 || target == 0x8CA8) readFramebuffer = (Integer) arguments[1];
                            }
                            case "glGenFramebuffers" -> ((int[]) arguments[1])[0] = 11;
                            case "glGenTextures" -> ((int[]) arguments[1])[0] = 12;
                            case "glBindTexture" -> texture = (Integer) arguments[1];
                            case "glReadBuffer" -> readBuffer = (Integer) arguments[0];
                            case "glBlitFramebuffer" -> resolved = readFramebuffer == 7 && drawFramebuffer == 11;
                            case "glReadPixels" -> {
                                operations.add("read:" + readFramebuffer);
                                if (failRead) throw new IllegalStateException("read failed");
                                final ByteBuffer pixels = (ByteBuffer) arguments[6];
                                final int color =
                                        (readFramebuffer == 11 && resolved) || readFramebuffer == 0 ? 0xFF204080 : 0;
                                for (int offset = 0; offset < pixels.capacity(); offset += 4)
                                    pixels.putInt(offset, color);
                            }
                            case "glDeleteFramebuffers" -> operations.add("delete:" + ((int[]) arguments[1])[0]);
                            case "glCheckFramebufferStatus" -> {
                                return 0x8CD5;
                            }
                            case "glGetError" -> {
                                return 0;
                            }
                            default -> {}
                        }
                        return null;
                    });
            final var read = PreviewCaptureHostOperations.class.getDeclaredMethod(
                    "readJogl", Object.class, int.class, int.class);
            read.setAccessible(true);
            return (BufferedImage) read.invoke(null, new Drawable(gl), 2, 2);
        }
    }
}
