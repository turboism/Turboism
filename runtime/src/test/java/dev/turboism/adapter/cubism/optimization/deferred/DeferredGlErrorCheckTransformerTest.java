package dev.turboism.adapter.cubism.optimization.deferred;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.DeferredGlErrorAccessors;
import dev.turboism.adapter.cubism.optimization.SyntheticReferenceShapeExtension;
import dev.turboism.adapter.cubism.optimization.uniform.UniformLocationHookBridge;
import dev.turboism.adapter.cubism.weaving.ReviewedMethodShape;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Emission-level tests for the deferred GL error-check transform: the shader
 * site becomes a guarded {@code deferQuery} consult and every frame-method
 * {@code RETURN} consults the armed report. Bridge semantics are covered by
 * {@code UniformLocationHookBridgeTest}.
 */
@ExtendWith(SyntheticReferenceShapeExtension.class)
class DeferredGlErrorCheckTransformerTest {
    private static final Path ARTIFACT = Path.of("reviewed.jar").toAbsolutePath();
    private static int deferredQueries, reportConsults;
    private static Object deferredGl;
    private static String deferredContext;
    private static boolean deferredThrowing, failCallbacks, deferFallback;
    private static Object report;

    public static int deferQuery(Object gl, String context, boolean throwing) {
        deferredQueries++;
        deferredGl = gl;
        deferredContext = context;
        deferredThrowing = throwing;
        if (failCallbacks) throw new IllegalStateException();
        return deferFallback ? UniformLocationHookBridge.DEFERRED_FALLBACK : 0;
    }

    public static Object consumeReport() {
        reportConsults++;
        if (failCallbacks) throw new IllegalStateException();
        return report;
    }

    @AfterEach
    void cleanup() {
        System.getProperties().remove(UniformLocationHookBridge.DEFER_QUERY_PROPERTY);
        System.getProperties().remove(UniformLocationHookBridge.DEFER_REPORT_PROPERTY);
        deferredQueries = reportConsults = 0;
        deferredGl = null;
        deferredContext = null;
        deferredThrowing = failCallbacks = deferFallback = false;
        report = null;
    }

    private void deferredCallbacks() throws Exception {
        var lookup = MethodHandles.lookup();
        System.getProperties()
                .put(
                        UniformLocationHookBridge.DEFER_QUERY_PROPERTY,
                        lookup.findStatic(
                                getClass(),
                                "deferQuery",
                                MethodType.methodType(int.class, Object.class, String.class, boolean.class)));
        System.getProperties()
                .put(
                        UniformLocationHookBridge.DEFER_REPORT_PROPERTY,
                        lookup.findStatic(getClass(), "consumeReport", MethodType.methodType(Object.class)));
    }

    /** Without the bridge slot the checkpoint must run the real glGetError. */
    @Test
    void siteWithoutCallbackRunsTheNativeQuery() throws Exception {
        Fixture fixture = new Fixture();
        assertEquals(1282, fixture.runError());
        assertEquals(1, fixture.errorQueries);
        assertEquals(0, deferredQueries);
    }
    /**
     * With the slot present the checkpoint consults it and returns its value —
     * the deferred emission, not the native query, decides.
     */
    @Test
    void siteWithCallbackDefers() throws Exception {
        deferredCallbacks();
        Fixture fixture = new Fixture();
        assertEquals(0, fixture.runError());
        assertEquals(1, deferredQueries);
        assertEquals(0, fixture.errorQueries, "the native query must not run");
        assertSame(fixture.gl, deferredGl);
        assertEquals("draw", deferredContext);
        assertTrue(deferredThrowing);
    }
    /** A failing callback falls back to the real query — host semantics hold. */
    @Test
    void siteCallbackFailureFallsBackToNativeQuery() throws Exception {
        deferredCallbacks();
        failCallbacks = true;
        Fixture fixture = new Fixture();
        assertEquals(1282, fixture.runError());
        assertEquals(1, fixture.errorQueries);
    }
    /**
     * A callback returning {@code DEFERRED_FALLBACK} runs the real query
     * inline exactly once — the native result, not the sentinel, is what the
     * site returns.
     */
    @Test
    void deferFallbackRunsRealQueryInlineExactlyOnce() throws Exception {
        deferredCallbacks();
        deferFallback = true;
        Fixture fixture = new Fixture();
        assertEquals(1282, fixture.runError(), "the inline real query's result reaches the caller");
        assertEquals(1, deferredQueries, "the consult ran");
        assertEquals(1, fixture.errorQueries, "the real glGetError ran exactly once, inline");
    }

    @Test
    void realQueryFailureIsNeverRetriedOrSwallowed() throws Exception {
        for (int mode = 0; mode < 3; mode++) {
            for (Throwable failure : List.of(new IllegalStateException("native"), new LinkageError("driver"))) {
                cleanup();
                if (mode != 0) deferredCallbacks();
                failCallbacks = mode == 1;
                deferFallback = mode == 2;
                Fixture fixture = new Fixture();
                fixture.nativeFailure = failure;
                InvocationTargetException thrown = assertThrows(InvocationTargetException.class, fixture::runError);
                assertSame(failure, thrown.getCause(), "native throwable identity");
                assertEquals(1, fixture.errorQueries, "real query must execute exactly once");
            }
        }
    }

    /** A wrong-shaped slot is ignored the same way: real query, no consult. */
    @Test
    void siteWrongSlotShapeRunsNativeQuery() throws Exception {
        System.getProperties().put(UniformLocationHookBridge.DEFER_QUERY_PROPERTY, "wrong");
        Fixture fixture = new Fixture();
        assertEquals(1282, fixture.runError());
        assertEquals(1, fixture.errorQueries);
    }
    /** Frame RETURN consults the armed report; null means a normal return. */
    @Test
    void frameReturnConsultsArmedReport() throws Exception {
        deferredCallbacks();
        Fixture fixture = new Fixture();
        fixture.runFrame();
        assertEquals(1, reportConsults);
        assertEquals(1, fixture.frameCalls());
    }
    /** A non-null armed report is rethrown through the frame exit. */
    @Test
    void frameReturnRethrowsArmedReport() throws Exception {
        deferredCallbacks();
        Fixture fixture = new Fixture();
        RuntimeException armed = new IllegalStateException("deferred");
        report = armed;
        InvocationTargetException thrown = assertThrows(InvocationTargetException.class, fixture::runFrame);
        assertSame(armed, thrown.getCause());
        assertEquals(1, reportConsults);
    }
    /** The composed (uniform-transformed) body is admitted only when registered. */
    @Test
    void composedErrorBodyRequiresRegisteredShape() throws Exception {
        Fixture fixture = new Fixture();
        ProtectionDomain domain = fixture.domain;
        byte[] composed = fixture.composedError();
        assertNotNull(composed);
        var transformer = fixture.transformer();
        assertNull(transformer.transform(
                null, fixture.loader, DeferredGlErrorCheckTarget.ERROR_OWNER, null, domain, composed));
        assertNotNull(transformer.failure());
        List<String> shape = ReviewedMethodShape.read(
                composed,
                DeferredGlErrorCheckTarget.ERROR_OWNER,
                DeferredGlErrorCheckTarget.ERROR_METHOD,
                DeferredGlErrorCheckTarget.ERROR_DESCRIPTOR);
        var admitted = fixture.transformer();
        admitted.acceptComposedShape(DeferredGlErrorCheckTarget.ERROR_OWNER, shape);
        assertNotNull(
                admitted.transform(
                        null, fixture.loader, DeferredGlErrorCheckTarget.ERROR_OWNER, null, domain, composed),
                admitted.failure());
    }
    /** A method body without the reviewed call site fails closed. */
    @Test
    void missingErrorSiteIsRejected() throws Exception {
        Fixture fixture = new Fixture();
        ClassWriter writer = empty(DeferredGlErrorCheckTarget.ERROR_OWNER);
        MethodVisitor method =
                writer.visitMethod(Opcodes.ACC_PUBLIC, "a", DeferredGlErrorCheckTarget.ERROR_DESCRIPTOR, null, null);
        method.visitCode();
        method.visitInsn(Opcodes.ICONST_0);
        method.visitInsn(Opcodes.IRETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
        writer.visitEnd();
        byte[] drifted = writer.toByteArray();
        var transformer = fixture.transformer();
        assertNull(transformer.transform(
                null, fixture.loader, DeferredGlErrorCheckTarget.ERROR_OWNER, null, fixture.domain, drifted));
        assertNotNull(transformer.failure());
    }

    @Test
    void standaloneFrameScopeDefersChecksPerFrameReportsErrorAndFeedsUploadElision() throws Exception {
        String priorEnabled = System.getProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY);
        System.setProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY, "true");
        try {
            var errors = new java.util.ArrayList<Integer>();
            var uploadGl = new java.util.concurrent.atomic.AtomicReference<Object>();
            System.getProperties()
                    .put(
                            dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionBridge
                                    .ERROR_PROPERTY,
                            (java.util.function.BiConsumer<Object, Integer>) (gl, err) -> {
                                uploadGl.set(gl);
                                errors.add(err);
                            });

            var nextCode = new java.util.concurrent.atomic.AtomicInteger(0);
            var nativeQueries = new java.util.concurrent.atomic.AtomicInteger(0);
            var loader = new Loader();

            ClassWriter glInterface = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            glInterface.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                    "com/jogamp/opengl/GL",
                    null,
                    "java/lang/Object",
                    null);
            glInterface
                    .visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "glGetError", "()I", null, null)
                    .visitEnd();
            glInterface.visitEnd();
            Class<?> glType = loader.define("com/jogamp/opengl/GL", glInterface.toByteArray());
            Object gl = Proxy.newProxyInstance(loader, new Class<?>[] {glType}, (proxy, method, args) -> {
                nativeQueries.incrementAndGet();
                return nextCode.get();
            });

            ClassWriter frameArgWriter = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
            frameArgWriter.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER,
                    "com/live2d/graphics3d/a",
                    null,
                    "java/lang/Object",
                    null);
            MethodVisitor ctor = frameArgWriter.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
            ctor.visitCode();
            ctor.visitVarInsn(Opcodes.ALOAD, 0);
            ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
            ctor.visitInsn(Opcodes.RETURN);
            ctor.visitMaxs(0, 0);
            ctor.visitEnd();
            frameArgWriter.visitEnd();
            Class<?> frameArgType = loader.define("com/live2d/graphics3d/a", frameArgWriter.toByteArray());
            Object frameArg = frameArgType.getDeclaredConstructor().newInstance();

            ClassWriter errorWriter = empty(DeferredGlErrorCheckTarget.ERROR_OWNER);
            MethodVisitor errorMv = errorWriter.visitMethod(
                    Opcodes.ACC_PUBLIC, "a", DeferredGlErrorCheckTarget.ERROR_DESCRIPTOR, null, null);
            errorMv.visitCode();
            errorMv.visitVarInsn(Opcodes.ALOAD, 1);
            errorMv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "com/jogamp/opengl/GL", "glGetError", "()I", true);
            errorMv.visitInsn(Opcodes.IRETURN);
            errorMv.visitMaxs(0, 0);
            errorMv.visitEnd();
            errorWriter.visitEnd();
            byte[] errorRef = errorWriter.toByteArray();

            ClassWriter frameWriter = empty(DeferredGlErrorCheckTarget.FRAME_OWNER);
            frameWriter
                    .visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "errorOwner", "Ljava/lang/Object;", null, null)
                    .visitEnd();
            frameWriter
                    .visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "glInstance", "Ljava/lang/Object;", null, null)
                    .visitEnd();
            MethodVisitor frameMv = frameWriter.visitMethod(
                    Opcodes.ACC_PUBLIC, "render3d", DeferredGlErrorCheckTarget.FRAME_DESCRIPTOR, null, null);
            frameMv.visitCode();
            for (int call = 0; call < 2; call++) {
                frameMv.visitFieldInsn(
                        Opcodes.GETSTATIC, DeferredGlErrorCheckTarget.FRAME_OWNER, "errorOwner", "Ljava/lang/Object;");
                frameMv.visitTypeInsn(Opcodes.CHECKCAST, DeferredGlErrorCheckTarget.ERROR_OWNER);
                frameMv.visitFieldInsn(
                        Opcodes.GETSTATIC, DeferredGlErrorCheckTarget.FRAME_OWNER, "glInstance", "Ljava/lang/Object;");
                frameMv.visitTypeInsn(Opcodes.CHECKCAST, "com/jogamp/opengl/GL");
                frameMv.visitLdcInsn("draw-" + call);
                frameMv.visitInsn(Opcodes.ICONST_1);
                frameMv.visitMethodInsn(
                        Opcodes.INVOKEVIRTUAL,
                        DeferredGlErrorCheckTarget.ERROR_OWNER,
                        "a",
                        DeferredGlErrorCheckTarget.ERROR_DESCRIPTOR,
                        false);
                frameMv.visitInsn(Opcodes.POP);
            }
            frameMv.visitInsn(Opcodes.RETURN);
            frameMv.visitMaxs(0, 0);
            frameMv.visitEnd();
            frameWriter.visitEnd();
            byte[] frameRef = frameWriter.toByteArray();

            ProtectionDomain domain =
                    new ProtectionDomain(new CodeSource(ARTIFACT.toUri().toURL(), (Certificate[]) null), null);
            var target = DeferredGlErrorCheckTarget.of(ReviewedHostArtifacts.CUBISM_5_3_03)
                    .orElseThrow();
            var transformer = new DeferredGlErrorCheckTransformer(loader, ARTIFACT, errorRef, frameRef, target, true);
            Class<?> errorClass = loader.define(
                    DeferredGlErrorCheckTarget.ERROR_OWNER,
                    transformer.transform(
                            null, loader, DeferredGlErrorCheckTarget.ERROR_OWNER, null, domain, errorRef));
            Class<?> frameClass = loader.define(
                    DeferredGlErrorCheckTarget.FRAME_OWNER,
                    transformer.transform(
                            null, loader, DeferredGlErrorCheckTarget.FRAME_OWNER, null, domain, frameRef));
            frameClass
                    .getField("errorOwner")
                    .set(null, errorClass.getDeclaredConstructor().newInstance());
            frameClass.getField("glInstance").set(null, gl);
            Object frameInstance = frameClass.getDeclaredConstructor().newInstance();

            Object context = new Object();
            var frameAccessors =
                    new dev.turboism.adapter.cubism.optimization.DeferredGlErrorReporter.FrameContextAccessors(
                            MethodHandles.dropArguments(MethodHandles.constant(Object.class, gl), 0, Object.class),
                            MethodHandles.dropArguments(MethodHandles.constant(Object.class, context), 0, Object.class),
                            MethodHandles.constant(Object.class, context),
                            MethodHandles.dropArguments(MethodHandles.constant(boolean.class, false), 0, Object.class),
                            MethodHandles.dropArguments(MethodHandles.constant(boolean.class, true), 0, Object.class));
            var logged = new java.util.ArrayList<String>();
            var deferredAccessors = new DeferredGlErrorAccessors(
                    MethodHandles.lookup()
                            .findVirtual(glType, "glGetError", MethodType.methodType(int.class))
                            .asType(MethodType.methodType(int.class, Object.class)),
                    new Object(),
                    MethodHandles.dropArguments(
                                    MethodHandles.dropArguments(
                                            MethodHandles.insertArguments(
                                                    MethodHandles.lookup()
                                                            .findVirtual(
                                                                    java.util.List.class,
                                                                    "add",
                                                                    MethodType.methodType(boolean.class, Object.class)),
                                                    0,
                                                    logged),
                                            0,
                                            Object.class),
                                    2,
                                    boolean.class,
                                    String.class,
                                    int.class,
                                    Object.class)
                            .asType(MethodType.methodType(
                                    void.class,
                                    Object.class,
                                    Object.class,
                                    boolean.class,
                                    String.class,
                                    int.class,
                                    Object.class)),
                    null);

            try (var bridge = new DeferredGlErrorCheckBridge(frameAccessors, deferredAccessors, null)) {
                bridge.install();
                var render3d = frameClass.getMethod("render3d", frameArgType);
                render3d.invoke(frameInstance, frameArg);
                // Two in-frame shader checks must trigger only one frame-end native glGetError.
                assertEquals(1, nativeQueries.get());
                assertEquals(List.of(0), errors);
                assertSame(gl, uploadGl.get());

                nextCode.set(1282);
                var thrown =
                        assertThrows(InvocationTargetException.class, () -> render3d.invoke(frameInstance, frameArg));
                assertTrue(thrown.getCause().getMessage().contains("draw-0: glError GL_INVALID_OPERATION"));
                assertEquals(2, nativeQueries.get());
                assertEquals(List.of(0, 1282), errors);
            }
        } finally {
            System.getProperties()
                    .remove(
                            dev.turboism.adapter.cubism.optimization.uploadelision.SkippedFrameUploadElisionBridge
                                    .ERROR_PROPERTY);
            if (priorEnabled == null) System.clearProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY);
            else System.setProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY, priorEnabled);
        }
    }

    private static final class Loader extends ClassLoader {
        Class<?> define(String name, byte[] bytes) {
            return defineClass(name.replace('/', '.'), bytes, 0, bytes.length);
        }
    }

    private static ClassWriter empty(String owner) {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, owner, null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "calls", "I", null, null)
                .visitEnd();
        MethodVisitor init = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        return writer;
    }

    private final class Fixture {
        final Loader loader = new Loader();
        final ProtectionDomain domain;
        final Class<?> errorType, frameType;
        final Object errorInstance, frameInstance, gl;
        final byte[] errorReference, frameReference;
        int errorQueries;
        Throwable nativeFailure;

        Fixture() throws Exception {
            // The GL owner must be an interface for the invokeinterface to link.
            ClassWriter glInterface = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            glInterface.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                    "com/jogamp/opengl/GL",
                    null,
                    "java/lang/Object",
                    null);
            glInterface
                    .visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "glGetError", "()I", null, null)
                    .visitEnd();
            glInterface.visitEnd();
            Class<?> glType = loader.define("com/jogamp/opengl/GL", glInterface.toByteArray());
            gl = Proxy.newProxyInstance(loader, new Class<?>[] {glType}, (proxy, invoked, args) -> {
                errorQueries++;
                if (nativeFailure != null) throw nativeFailure;
                return 1282;
            });

            ClassWriter argWriter = empty("com/live2d/graphics3d/a");
            argWriter.visitEnd();
            loader.define("com/live2d/graphics3d/a", argWriter.toByteArray());

            // shader/A.a(GL,String,Z)I: the reviewed site sequence
            // aload_1 ; invokeinterface glGetError ; ireturn — plus enough
            // locals so context (2) and throwing (3) are real parameters.
            ClassWriter errorWriter = empty(DeferredGlErrorCheckTarget.ERROR_OWNER);
            MethodVisitor error = errorWriter.visitMethod(
                    Opcodes.ACC_PUBLIC, "a", DeferredGlErrorCheckTarget.ERROR_DESCRIPTOR, null, null);
            error.visitCode();
            error.visitVarInsn(Opcodes.ALOAD, 1);
            error.visitMethodInsn(Opcodes.INVOKEINTERFACE, "com/jogamp/opengl/GL", "glGetError", "()I", true);
            error.visitInsn(Opcodes.IRETURN);
            error.visitMaxs(0, 0);
            error.visitEnd();
            errorWriter.visitEnd();
            errorReference = errorWriter.toByteArray();

            // SGFramework/g.render3d(a)V: a minimal body with one RETURN.
            ClassWriter frameWriter = empty(DeferredGlErrorCheckTarget.FRAME_OWNER);
            MethodVisitor frame = frameWriter.visitMethod(
                    Opcodes.ACC_PUBLIC, "render3d", DeferredGlErrorCheckTarget.FRAME_DESCRIPTOR, null, null);
            frame.visitCode();
            frame.visitFieldInsn(Opcodes.GETSTATIC, DeferredGlErrorCheckTarget.FRAME_OWNER, "calls", "I");
            frame.visitInsn(Opcodes.ICONST_1);
            frame.visitInsn(Opcodes.IADD);
            frame.visitFieldInsn(Opcodes.PUTSTATIC, DeferredGlErrorCheckTarget.FRAME_OWNER, "calls", "I");
            frame.visitInsn(Opcodes.RETURN);
            frame.visitMaxs(0, 0);
            frame.visitEnd();
            frameWriter.visitEnd();
            frameReference = frameWriter.toByteArray();

            domain = new ProtectionDomain(new CodeSource(ARTIFACT.toUri().toURL(), (Certificate[]) null), null);
            var transformer = transformer();
            byte[] errorOut = transformer.transform(
                    null, loader, DeferredGlErrorCheckTarget.ERROR_OWNER, null, domain, errorReference);
            assertNotNull(errorOut, transformer.failure());
            byte[] frameOut = transformer.transform(
                    null, loader, DeferredGlErrorCheckTarget.FRAME_OWNER, null, domain, frameReference);
            assertNotNull(frameOut, transformer.failure());
            errorType = loader.define(DeferredGlErrorCheckTarget.ERROR_OWNER, errorOut);
            frameType = loader.define(DeferredGlErrorCheckTarget.FRAME_OWNER, frameOut);
            errorInstance = errorType.getDeclaredConstructor().newInstance();
            frameInstance = frameType.getDeclaredConstructor().newInstance();
        }

        DeferredGlErrorCheckTransformer transformer() {
            return new DeferredGlErrorCheckTransformer(
                    loader,
                    ARTIFACT,
                    errorReference,
                    frameReference,
                    DeferredGlErrorCheckTarget.of(ReviewedHostArtifacts.CUBISM_5_3_03)
                            .orElseThrow());
        }

        int runError() throws Exception {
            return runError(gl, "draw", true);
        }

        int runError(final boolean throwing) throws Exception {
            return runError(gl, "draw", throwing);
        }

        int runError(final Object targetGl) throws Exception {
            return runError(targetGl, "draw", true);
        }

        int runError(final Object targetGl, final String context, final boolean throwing) throws Exception {
            return (int) errorType
                    .getMethod("a", gl.getClass().getInterfaces()[0], String.class, boolean.class)
                    .invoke(errorInstance, targetGl, context, throwing);
        }

        Object newAlternateGl(final java.util.concurrent.atomic.AtomicInteger alternateQueries) {
            return Proxy.newProxyInstance(loader, new Class<?>[] {gl.getClass().getInterfaces()[0]}, (p, m, a) -> {
                alternateQueries.incrementAndGet();
                return 1281;
            });
        }

        void runFrame() throws Exception {
            frameType
                    .getMethod("render3d", Class.forName("com.live2d.graphics3d.a", false, loader))
                    .invoke(frameInstance, new Object[] {null});
        }

        int frameCalls() throws Exception {
            return frameType.getField("calls").getInt(null);
        }
        /** The body the upstream uniform ERROR transform produces on the reference. */
        byte[] composedError() {
            var upstream = new dev.turboism.adapter.cubism.optimization.uniform.UniformLocationLifecycleTransformer(
                    loader,
                    ARTIFACT,
                    errorReference,
                    dev.turboism.adapter.cubism.optimization.uniform.UniformLocationLifecycleTransformer.Role.ERROR,
                    dev.turboism.mapping.verification.contract.ReviewedHostArtifacts.CUBISM_5_3_03);
            return upstream.transform(
                    null, loader, DeferredGlErrorCheckTarget.ERROR_OWNER, null, domain, errorReference);
        }
    }

    @Test
    void deferredActiveCondyFastPathSkipsMethodHandleAndFallsBackWhenClearedOrWrongType() throws Exception {
        final var active = new java.util.concurrent.atomic.AtomicReference<Object>();
        final var queries = new java.util.concurrent.atomic.AtomicInteger();
        System.getProperties().put(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY, active);
        System.getProperties()
                .put(
                        UniformLocationHookBridge.DEFER_QUERY_PROPERTY,
                        java.lang.invoke.MethodHandles.lookup()
                                .findStatic(
                                        DeferredGlErrorCheckTransformerTest.class,
                                        "countFallbackDeferQuery",
                                        java.lang.invoke.MethodType.methodType(
                                                int.class,
                                                java.util.concurrent.atomic.AtomicInteger.class,
                                                Object.class,
                                                String.class,
                                                boolean.class))
                                .bindTo(queries));
        try {
            final Fixture fastHost = new Fixture();
            active.set(new Object[] {Thread.currentThread(), fastHost.gl, Boolean.TRUE});
            assertEquals(0, fastHost.runError());
            assertEquals(0, fastHost.runError(false));
            assertEquals(0, fastHost.errorQueries, "matching {thread, gl, TRUE} must bypass native glGetError");
            assertEquals(0, queries.get(), "matching {thread, gl, TRUE} must bypass DEFER_QUERY_PROPERTY MethodHandle");

            // When throwing is not yet armed (arr[2] == null), throwing=false stays on the fast path
            // while throwing=true must bypass the fast path to notify DEFER_QUERY_PROPERTY.
            active.set(new Object[] {Thread.currentThread(), fastHost.gl, null});
            assertEquals(0, fastHost.runError(false));
            assertEquals(0, fastHost.errorQueries, "throwing=false with null arr[2] must bypass native glGetError");
            assertEquals(0, queries.get(), "throwing=false with null arr[2] must bypass DEFER_QUERY_PROPERTY");
            assertEquals(1282, fastHost.runError(true));
            assertEquals(1, queries.get(), "throwing=true with null arr[2] must fall through to DEFER_QUERY_PROPERTY");
            assertEquals(1, fastHost.errorQueries, "fallback sentinel must run real glGetError");

            // Restore armed state for alternate GL and concurrent thread checks.
            active.set(new Object[] {Thread.currentThread(), fastHost.gl, Boolean.TRUE});

            // Alternate GL instance on the owning thread must fall back to real glGetError.
            final var altQueries = new java.util.concurrent.atomic.AtomicInteger();
            final Object altGl = fastHost.newAlternateGl(altQueries);
            assertEquals(1281, fastHost.runError(altGl));
            assertEquals(2, queries.get(), "alternate GL on owning thread must fall back through DEFER_QUERY_PROPERTY");
            assertEquals(1, altQueries.get(), "alternate GL must run its own real glGetError");
            assertEquals(1, fastHost.errorQueries, "owning GL must not be queried for alternate GL");

            // Concurrent thread calling shader/A.a with the owning GL must fall back to real glGetError.
            final var otherResult = new java.util.concurrent.atomic.AtomicInteger();
            final var otherFailure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
            final Thread otherThread = new Thread(() -> {
                try {
                    otherResult.set(fastHost.runError());
                } catch (Throwable failure) {
                    otherFailure.set(failure);
                }
            });
            otherThread.start();
            otherThread.join(5_000L);
            assertNull(otherFailure.get(), "concurrent thread invocation must not throw");
            assertEquals(1282, otherResult.get(), "concurrent thread must run real glGetError");
            assertEquals(3, queries.get(), "concurrent thread must fall back through DEFER_QUERY_PROPERTY");
            assertEquals(2, fastHost.errorQueries, "concurrent thread must invoke native glGetError");

            // Non-array, short arrays (1- and 2-element), and null values inside AtomicReference must fail closed.
            active.set("not-an-array");
            assertEquals(1282, fastHost.runError());
            assertEquals(4, queries.get());
            assertEquals(3, fastHost.errorQueries);

            active.set(new Object[] {Thread.currentThread()});
            assertEquals(1282, fastHost.runError());
            assertEquals(5, queries.get());
            assertEquals(4, fastHost.errorQueries);

            active.set(new Object[] {Thread.currentThread(), fastHost.gl});
            assertEquals(1282, fastHost.runError());
            assertEquals(6, queries.get(), "2-element array must fail closed to slow path");
            assertEquals(5, fastHost.errorQueries);

            active.set(null);
            assertEquals(1282, fastHost.runError());
            assertEquals(7, queries.get(), "cleared AtomicReference must fall back through DEFER_QUERY_PROPERTY");
            assertEquals(6, fastHost.errorQueries, "fallback sentinel must run real glGetError");

            System.getProperties().put(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY, "wrong-type");
            final Fixture mistypedHost = new Fixture();
            assertEquals(1282, mistypedHost.runError());
            assertEquals(8, queries.get(), "mistyped active slot must fail closed to slow path");
            assertEquals(1, mistypedHost.errorQueries);
        } finally {
            System.getProperties().remove(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY);
            System.getProperties().remove(UniformLocationHookBridge.DEFER_QUERY_PROPERTY);
        }
    }

    @Test
    void standaloneBridgeIsolatesReportsAndPreservesActiveScopeOnConcurrentOrNestedBegin() throws Exception {
        final String priorEnabled = System.getProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY);
        System.setProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY, "true");
        try {
            final Object ctx = new Object();
            final var nextError = new java.util.concurrent.atomic.AtomicInteger(0);
            final var logged = new java.util.ArrayList<Object>();
            final Object gl = new Object();
            final Object altGl = new Object();

            final var frameAccessors =
                    new dev.turboism.adapter.cubism.optimization.DeferredGlErrorReporter.FrameContextAccessors(
                            MethodHandles.identity(Object.class),
                            MethodHandles.dropArguments(MethodHandles.constant(Object.class, ctx), 0, Object.class),
                            MethodHandles.constant(Object.class, ctx),
                            MethodHandles.dropArguments(MethodHandles.constant(boolean.class, false), 0, Object.class),
                            MethodHandles.dropArguments(MethodHandles.constant(boolean.class, true), 0, Object.class));
            final var deferredAccessors = new DeferredGlErrorAccessors(
                    MethodHandles.dropArguments(
                            MethodHandles.lookup()
                                    .findVirtual(
                                            java.util.concurrent.atomic.AtomicInteger.class,
                                            "get",
                                            MethodType.methodType(int.class))
                                    .bindTo(nextError),
                            0,
                            Object.class),
                    new Object(),
                    MethodHandles.dropArguments(
                                    MethodHandles.dropArguments(
                                            MethodHandles.insertArguments(
                                                    MethodHandles.lookup()
                                                            .findVirtual(
                                                                    java.util.List.class,
                                                                    "add",
                                                                    MethodType.methodType(boolean.class, Object.class)),
                                                    0,
                                                    logged),
                                            0,
                                            Object.class),
                                    2,
                                    boolean.class,
                                    String.class,
                                    int.class,
                                    Object.class)
                            .asType(MethodType.methodType(
                                    void.class,
                                    Object.class,
                                    Object.class,
                                    boolean.class,
                                    String.class,
                                    int.class,
                                    Object.class)),
                    MethodHandles.lookup()
                            .findConstructor(RuntimeException.class, MethodType.methodType(void.class, String.class))
                            .asType(MethodType.methodType(Throwable.class, String.class)));

            try (var bridge = new DeferredGlErrorCheckBridge(frameAccessors, deferredAccessors, null)) {
                bridge.install();
                @SuppressWarnings("unchecked")
                final var activeSlot = (java.util.concurrent.atomic.AtomicReference<Object[]>)
                        System.getProperties().get(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY);
                assertNotNull(activeSlot);
                assertNull(activeSlot.get());

                // Open frame and activate deferral.
                final long scope = bridge.begin(gl);
                assertTrue(scope != 0L);
                assertEquals(0, bridge.deferQuery(gl, "draw-1", true));
                final Object[] state = activeSlot.get();
                assertNotNull(state);
                assertEquals(3, state.length);
                assertSame(Thread.currentThread(), state[0]);
                assertSame(gl, state[1]);
                assertEquals(Boolean.TRUE, state[2]);

                // Nested begin() on the same thread must return 0L without clearing deferredActive.
                assertEquals(0L, bridge.begin(gl));
                assertSame(state, activeSlot.get(), "nested begin() must preserve active fast-path state");

                // Concurrent begin() on another thread must return 0L without clearing deferredActive.
                final var concurrentScope = new java.util.concurrent.atomic.AtomicLong(-1L);
                final Thread other = new Thread(() -> concurrentScope.set(bridge.begin(altGl)));
                other.start();
                other.join(5_000L);
                assertEquals(0L, concurrentScope.get(), "concurrent begin() must return 0L");
                assertSame(state, activeSlot.get(), "concurrent begin() must preserve active fast-path state");

                // End frame with error -> arms report on owning thread.
                nextError.set(1282);
                bridge.end(scope);
                assertNull(activeSlot.get(), "end() must clear deferredActive");

                // Another thread opening and closing a frame must not consume or disarm this thread's report.
                final var otherReport = new java.util.concurrent.atomic.AtomicReference<Object>("sentinel");
                final Thread worker = new Thread(() -> {
                    nextError.set(0);
                    final long workerScope = bridge.begin(altGl);
                    assertTrue(workerScope != 0L);
                    otherReport.set(bridge.consumeReport());
                    bridge.end(workerScope);
                });
                worker.start();
                worker.join(5_000L);
                assertNull(otherReport.get(), "other thread must not see owning thread's armed report");

                final Object ownReport = bridge.consumeReport();
                assertNotNull(ownReport, "owning thread's armed report must survive another thread's begin()");
                assertTrue(ownReport instanceof RuntimeException);
                assertNull(bridge.consumeReport(), "consumeReport() must clear only the calling thread's report");
            }
        } finally {
            if (priorEnabled == null) System.clearProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY);
            else System.setProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY, priorEnabled);
        }
    }

    @Test
    void standaloneMixedCheckpointsPromoteThrowStateAndUseFastPath() throws Exception {
        final String priorEnabled = System.getProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY);
        System.setProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY, "true");
        try {
            final Fixture host = new Fixture();
            final Object ctx = new Object();
            final var nextError = new java.util.concurrent.atomic.AtomicInteger(1282);
            final var logged = new java.util.ArrayList<Object>();
            final var frameAccessors =
                    new dev.turboism.adapter.cubism.optimization.DeferredGlErrorReporter.FrameContextAccessors(
                            MethodHandles.dropArguments(MethodHandles.constant(Object.class, host.gl), 0, Object.class),
                            MethodHandles.dropArguments(MethodHandles.constant(Object.class, ctx), 0, Object.class),
                            MethodHandles.constant(Object.class, ctx),
                            MethodHandles.dropArguments(MethodHandles.constant(boolean.class, false), 0, Object.class),
                            MethodHandles.dropArguments(MethodHandles.constant(boolean.class, true), 0, Object.class));
            final var deferredAccessors = new DeferredGlErrorAccessors(
                    MethodHandles.dropArguments(
                            MethodHandles.lookup()
                                    .findVirtual(
                                            java.util.concurrent.atomic.AtomicInteger.class,
                                            "get",
                                            MethodType.methodType(int.class))
                                    .bindTo(nextError),
                            0,
                            Object.class),
                    new Object(),
                    MethodHandles.dropArguments(
                                    MethodHandles.dropArguments(
                                            MethodHandles.insertArguments(
                                                    MethodHandles.lookup()
                                                            .findVirtual(
                                                                    java.util.List.class,
                                                                    "add",
                                                                    MethodType.methodType(boolean.class, Object.class)),
                                                    0,
                                                    logged),
                                            0,
                                            Object.class),
                                    2,
                                    boolean.class,
                                    String.class,
                                    int.class,
                                    Object.class)
                            .asType(MethodType.methodType(
                                    void.class,
                                    Object.class,
                                    Object.class,
                                    boolean.class,
                                    String.class,
                                    int.class,
                                    Object.class)),
                    MethodHandles.lookup()
                            .findConstructor(RuntimeException.class, MethodType.methodType(void.class, String.class))
                            .asType(MethodType.methodType(Throwable.class, String.class)));

            try (var bridge = new DeferredGlErrorCheckBridge(frameAccessors, deferredAccessors, null)) {
                bridge.install();
                @SuppressWarnings("unchecked")
                final var activeSlot = (java.util.concurrent.atomic.AtomicReference<Object[]>)
                        System.getProperties().get(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY);

                // Frame 1: false -> false (fast path) -> true (promotes) -> true (fast path).
                long scope = bridge.begin(host.gl);
                assertEquals(0, host.runError(host.gl, "non-throw-1", false));
                assertEquals(1L, bridge.statistics().get("deferredChecks"));
                assertNull(activeSlot.get()[2]);

                assertEquals(0, host.runError(host.gl, "non-throw-2", false));
                assertEquals(1L, bridge.statistics().get("deferredChecks"), "second non-throwing call hits fast path");

                assertEquals(0, host.runError(host.gl, "throw-1", true));
                assertEquals(2L, bridge.statistics().get("deferredChecks"), "first throwing call bypasses fast path");
                assertEquals(Boolean.TRUE, activeSlot.get()[2]);

                assertEquals(0, host.runError(host.gl, "throw-2", true));
                assertEquals(2L, bridge.statistics().get("deferredChecks"), "subsequent throwing call hits fast path");

                bridge.end(scope);
                final Object promotedReport = bridge.consumeReport();
                assertNotNull(promotedReport, "promoted throwing checkpoint must arm report on frame-end error");
                assertTrue(
                        ((Throwable) promotedReport).getMessage().contains("throw-1: glError GL_INVALID_OPERATION"),
                        "report context must come from the promoting throwing checkpoint");

                // Frame 2: true -> false (never downgrades throw state or replaces context).
                scope = bridge.begin(host.gl);
                assertEquals(0, host.runError(host.gl, "throw-first", true));
                assertEquals(3L, bridge.statistics().get("deferredChecks"));
                assertEquals(Boolean.TRUE, activeSlot.get()[2]);

                assertEquals(0, host.runError(host.gl, "non-throw-after", false));
                assertEquals(
                        3L, bridge.statistics().get("deferredChecks"), "non-throwing call after throw hits fast path");
                // Also verify direct bridge call cannot downgrade throw state.
                assertEquals(0, bridge.deferQuery(host.gl, "direct-non-throw", false));
                assertEquals(Boolean.TRUE, activeSlot.get()[2]);

                bridge.end(scope);
                final Object preservedReport = bridge.consumeReport();
                assertNotNull(preservedReport, "throwing state must never downgrade to non-throwing");
                assertTrue(
                        ((Throwable) preservedReport)
                                .getMessage()
                                .contains("throw-first: glError GL_INVALID_OPERATION"),
                        "original throwing checkpoint context must be preserved");
                assertEquals(0, host.errorQueries, "inline glGetError must never run during deferred frames");
            }
        } finally {
            if (priorEnabled == null) System.clearProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY);
            else System.setProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY, priorEnabled);
        }
    }

    @Test
    void standaloneExceptionalExitConsumesArmedReportAsSuppressedAndPreservesNormalReturnThrows() throws Exception {
        final String priorEnabled = System.getProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY);
        System.setProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY, "true");
        try {
            final var nextCode = new java.util.concurrent.atomic.AtomicInteger(0);
            final var loader = new Loader();

            final ClassWriter glInterface = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            glInterface.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                    "com/jogamp/opengl/GL",
                    null,
                    "java/lang/Object",
                    null);
            glInterface
                    .visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "glGetError", "()I", null, null)
                    .visitEnd();
            glInterface.visitEnd();
            final Class<?> glType = loader.define("com/jogamp/opengl/GL", glInterface.toByteArray());
            final Object gl =
                    Proxy.newProxyInstance(loader, new Class<?>[] {glType}, (proxy, method, args) -> nextCode.get());

            final ClassWriter frameArgWriter = empty("com/live2d/graphics3d/a");
            frameArgWriter.visitEnd();
            final Class<?> frameArgType = loader.define("com/live2d/graphics3d/a", frameArgWriter.toByteArray());
            final Object frameArg = frameArgType.getDeclaredConstructor().newInstance();

            final ClassWriter errorWriter = empty(DeferredGlErrorCheckTarget.ERROR_OWNER);
            final MethodVisitor errorMv = errorWriter.visitMethod(
                    Opcodes.ACC_PUBLIC, "a", DeferredGlErrorCheckTarget.ERROR_DESCRIPTOR, null, null);
            errorMv.visitCode();
            errorMv.visitVarInsn(Opcodes.ALOAD, 1);
            errorMv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "com/jogamp/opengl/GL", "glGetError", "()I", true);
            errorMv.visitInsn(Opcodes.IRETURN);
            errorMv.visitMaxs(0, 0);
            errorMv.visitEnd();
            errorWriter.visitEnd();
            final byte[] errorRef = errorWriter.toByteArray();

            final ClassWriter frameWriter = empty(DeferredGlErrorCheckTarget.FRAME_OWNER);
            frameWriter
                    .visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "errorOwner", "Ljava/lang/Object;", null, null)
                    .visitEnd();
            frameWriter
                    .visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "glInstance", "Ljava/lang/Object;", null, null)
                    .visitEnd();
            frameWriter
                    .visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                            "failureToThrow",
                            "Ljava/lang/RuntimeException;",
                            null,
                            null)
                    .visitEnd();
            final MethodVisitor frameMv = frameWriter.visitMethod(
                    Opcodes.ACC_PUBLIC, "render3d", DeferredGlErrorCheckTarget.FRAME_DESCRIPTOR, null, null);
            frameMv.visitCode();
            frameMv.visitFieldInsn(
                    Opcodes.GETSTATIC, DeferredGlErrorCheckTarget.FRAME_OWNER, "errorOwner", "Ljava/lang/Object;");
            frameMv.visitTypeInsn(Opcodes.CHECKCAST, DeferredGlErrorCheckTarget.ERROR_OWNER);
            frameMv.visitFieldInsn(
                    Opcodes.GETSTATIC, DeferredGlErrorCheckTarget.FRAME_OWNER, "glInstance", "Ljava/lang/Object;");
            frameMv.visitTypeInsn(Opcodes.CHECKCAST, "com/jogamp/opengl/GL");
            frameMv.visitLdcInsn("draw-0");
            frameMv.visitInsn(Opcodes.ICONST_1);
            frameMv.visitMethodInsn(
                    Opcodes.INVOKEVIRTUAL,
                    DeferredGlErrorCheckTarget.ERROR_OWNER,
                    "a",
                    DeferredGlErrorCheckTarget.ERROR_DESCRIPTOR,
                    false);
            frameMv.visitInsn(Opcodes.POP);
            final var normalReturn = new org.objectweb.asm.Label();
            frameMv.visitFieldInsn(
                    Opcodes.GETSTATIC,
                    DeferredGlErrorCheckTarget.FRAME_OWNER,
                    "failureToThrow",
                    "Ljava/lang/RuntimeException;");
            frameMv.visitInsn(Opcodes.DUP);
            frameMv.visitJumpInsn(Opcodes.IFNULL, normalReturn);
            frameMv.visitInsn(Opcodes.ATHROW);
            frameMv.visitLabel(normalReturn);
            frameMv.visitInsn(Opcodes.POP);
            frameMv.visitInsn(Opcodes.RETURN);
            frameMv.visitMaxs(0, 0);
            frameMv.visitEnd();
            frameWriter.visitEnd();
            final byte[] frameRef = frameWriter.toByteArray();

            final ProtectionDomain domain =
                    new ProtectionDomain(new CodeSource(ARTIFACT.toUri().toURL(), (Certificate[]) null), null);
            final var target = DeferredGlErrorCheckTarget.of(ReviewedHostArtifacts.CUBISM_5_3_03)
                    .orElseThrow();
            final var transformer =
                    new DeferredGlErrorCheckTransformer(loader, ARTIFACT, errorRef, frameRef, target, true);
            final Class<?> errorClass = loader.define(
                    DeferredGlErrorCheckTarget.ERROR_OWNER,
                    transformer.transform(
                            null, loader, DeferredGlErrorCheckTarget.ERROR_OWNER, null, domain, errorRef));
            final Class<?> frameClass = loader.define(
                    DeferredGlErrorCheckTarget.FRAME_OWNER,
                    transformer.transform(
                            null, loader, DeferredGlErrorCheckTarget.FRAME_OWNER, null, domain, frameRef));
            frameClass
                    .getField("errorOwner")
                    .set(null, errorClass.getDeclaredConstructor().newInstance());
            frameClass.getField("glInstance").set(null, gl);
            final Object frameInstance = frameClass.getDeclaredConstructor().newInstance();

            final Object context = new Object();
            final var frameAccessors =
                    new dev.turboism.adapter.cubism.optimization.DeferredGlErrorReporter.FrameContextAccessors(
                            MethodHandles.dropArguments(MethodHandles.constant(Object.class, gl), 0, Object.class),
                            MethodHandles.dropArguments(MethodHandles.constant(Object.class, context), 0, Object.class),
                            MethodHandles.constant(Object.class, context),
                            MethodHandles.dropArguments(MethodHandles.constant(boolean.class, false), 0, Object.class),
                            MethodHandles.dropArguments(MethodHandles.constant(boolean.class, true), 0, Object.class));
            final var logged = new java.util.ArrayList<String>();
            final var deferredAccessors = new DeferredGlErrorAccessors(
                    MethodHandles.lookup()
                            .findVirtual(glType, "glGetError", MethodType.methodType(int.class))
                            .asType(MethodType.methodType(int.class, Object.class)),
                    new Object(),
                    MethodHandles.dropArguments(
                                    MethodHandles.dropArguments(
                                            MethodHandles.insertArguments(
                                                    MethodHandles.lookup()
                                                            .findVirtual(
                                                                    java.util.List.class,
                                                                    "add",
                                                                    MethodType.methodType(boolean.class, Object.class)),
                                                    0,
                                                    logged),
                                            0,
                                            Object.class),
                                    2,
                                    boolean.class,
                                    String.class,
                                    int.class,
                                    Object.class)
                            .asType(MethodType.methodType(
                                    void.class,
                                    Object.class,
                                    Object.class,
                                    boolean.class,
                                    String.class,
                                    int.class,
                                    Object.class)),
                    null);

            try (var bridge = new DeferredGlErrorCheckBridge(frameAccessors, deferredAccessors, null)) {
                bridge.install();
                final var render3d = frameClass.getMethod("render3d", frameArgType);
                final var stateField = DeferredGlErrorCheckBridge.class.getDeclaredField("frameState");
                stateField.setAccessible(true);
                final var frameState =
                        (dev.turboism.adapter.cubism.optimization.DeferredGlFrameState) stateField.get(bridge);
                final var reportsField =
                        dev.turboism.adapter.cubism.optimization.DeferredGlFrameState.class.getDeclaredField(
                                "deferredReports");
                reportsField.setAccessible(true);
                final var reportsSlot = (ThreadLocal<?>) reportsField.get(frameState);

                // Exceptional exit with an armed GL error consumes the report and attaches it as suppressed.
                final RuntimeException renderAbort = new IllegalStateException("render aborted");
                frameClass.getField("failureToThrow").set(null, renderAbort);
                nextCode.set(1282);
                final var aborted =
                        assertThrows(InvocationTargetException.class, () -> render3d.invoke(frameInstance, frameArg));
                assertSame(renderAbort, aborted.getCause(), "original exception must propagate unchanged");
                assertEquals(1, renderAbort.getSuppressed().length, "armed GL report must attach as suppressed");
                assertTrue(
                        renderAbort.getSuppressed()[0].getMessage().contains("draw-0: glError GL_INVALID_OPERATION"));
                assertNull(bridge.consumeReport(), "exceptional exit must consume the armed report");
                assertNull(reportsSlot.get(), "deferredReports ThreadLocal must be cleared after exceptional exit");
                reportsSlot.remove();

                // Normal return error throw remains unchanged.
                frameClass.getField("failureToThrow").set(null, null);
                nextCode.set(1282);
                final var normalThrown =
                        assertThrows(InvocationTargetException.class, () -> render3d.invoke(frameInstance, frameArg));
                assertTrue(normalThrown.getCause().getMessage().contains("draw-0: glError GL_INVALID_OPERATION"));
                assertEquals(0, normalThrown.getCause().getSuppressed().length);
                assertNull(reportsSlot.get(), "deferredReports ThreadLocal must be cleared after normal error throw");
                reportsSlot.remove();

                // Unconsumed report from a terminated thread must not strongly retain the Thread instance.
                final var threadRef =
                        new java.util.concurrent.atomic.AtomicReference<java.lang.ref.WeakReference<Thread>>();
                Thread worker = new Thread(() -> {
                    final long scope = bridge.begin(frameArg);
                    assertEquals(0, bridge.deferQuery(gl, "aborted-worker", true));
                    nextCode.set(1282);
                    bridge.end(scope);
                });
                threadRef.set(new java.lang.ref.WeakReference<>(worker));
                worker.start();
                worker.join(5_000L);
                worker = null;
                for (int attempt = 0; attempt < 50 && threadRef.get().get() != null; attempt++) {
                    System.gc();
                    Thread.sleep(10L);
                }
                assertNull(threadRef.get().get(), "terminated thread must not be strongly retained by deferredReports");
                assertNull(bridge.consumeReport());
            }
        } finally {
            if (priorEnabled == null) System.clearProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY);
            else System.setProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY, priorEnabled);
            DeferredGlErrorCheckTransformer.refreshEnabled();
        }
    }

    @Test
    void standaloneExceptionalExitGuardsSelfSuppressionAndCallbackFailure() throws Exception {
        deferredCallbacks();
        System.getProperties()
                .put(
                        UniformLocationHookBridge.BEGIN_PROPERTY,
                        MethodHandles.dropArguments(MethodHandles.constant(long.class, 1L), 0, Object.class));
        System.getProperties()
                .put(
                        UniformLocationHookBridge.END_PROPERTY,
                        MethodHandles.dropArguments(
                                MethodHandles.empty(MethodType.methodType(void.class)), 0, long.class));
        try {
            final var loader = new Loader();
            final ClassWriter glInterface = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
            glInterface.visit(
                    Opcodes.V17,
                    Opcodes.ACC_PUBLIC | Opcodes.ACC_INTERFACE | Opcodes.ACC_ABSTRACT,
                    "com/jogamp/opengl/GL",
                    null,
                    "java/lang/Object",
                    null);
            glInterface
                    .visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_ABSTRACT, "glGetError", "()I", null, null)
                    .visitEnd();
            glInterface.visitEnd();
            loader.define("com/jogamp/opengl/GL", glInterface.toByteArray());

            final ClassWriter frameArgWriter = empty("com/live2d/graphics3d/a");
            frameArgWriter.visitEnd();
            final Class<?> frameArgType = loader.define("com/live2d/graphics3d/a", frameArgWriter.toByteArray());

            final ClassWriter errorWriter = empty(DeferredGlErrorCheckTarget.ERROR_OWNER);
            final MethodVisitor errorMv = errorWriter.visitMethod(
                    Opcodes.ACC_PUBLIC, "a", DeferredGlErrorCheckTarget.ERROR_DESCRIPTOR, null, null);
            errorMv.visitCode();
            errorMv.visitVarInsn(Opcodes.ALOAD, 1);
            errorMv.visitMethodInsn(Opcodes.INVOKEINTERFACE, "com/jogamp/opengl/GL", "glGetError", "()I", true);
            errorMv.visitInsn(Opcodes.IRETURN);
            errorMv.visitMaxs(0, 0);
            errorMv.visitEnd();
            errorWriter.visitEnd();
            final byte[] errorRef = errorWriter.toByteArray();

            final ClassWriter frameWriter = empty(DeferredGlErrorCheckTarget.FRAME_OWNER);
            frameWriter
                    .visitField(
                            Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC,
                            "failureToThrow",
                            "Ljava/lang/RuntimeException;",
                            null,
                            null)
                    .visitEnd();
            final MethodVisitor frameMv = frameWriter.visitMethod(
                    Opcodes.ACC_PUBLIC, "render3d", DeferredGlErrorCheckTarget.FRAME_DESCRIPTOR, null, null);
            frameMv.visitCode();
            final var normalReturn = new org.objectweb.asm.Label();
            frameMv.visitFieldInsn(
                    Opcodes.GETSTATIC,
                    DeferredGlErrorCheckTarget.FRAME_OWNER,
                    "failureToThrow",
                    "Ljava/lang/RuntimeException;");
            frameMv.visitInsn(Opcodes.DUP);
            frameMv.visitJumpInsn(Opcodes.IFNULL, normalReturn);
            frameMv.visitInsn(Opcodes.ATHROW);
            frameMv.visitLabel(normalReturn);
            frameMv.visitInsn(Opcodes.POP);
            frameMv.visitInsn(Opcodes.RETURN);
            frameMv.visitMaxs(0, 0);
            frameMv.visitEnd();
            frameWriter.visitEnd();
            final byte[] frameRef = frameWriter.toByteArray();

            final ProtectionDomain domain =
                    new ProtectionDomain(new CodeSource(ARTIFACT.toUri().toURL(), (Certificate[]) null), null);
            final var target = DeferredGlErrorCheckTarget.of(ReviewedHostArtifacts.CUBISM_5_3_03)
                    .orElseThrow();
            final var transformer =
                    new DeferredGlErrorCheckTransformer(loader, ARTIFACT, errorRef, frameRef, target, true);
            final Class<?> frameClass = loader.define(
                    DeferredGlErrorCheckTarget.FRAME_OWNER,
                    transformer.transform(
                            null, loader, DeferredGlErrorCheckTarget.FRAME_OWNER, null, domain, frameRef));
            final Object frameInstance = frameClass.getDeclaredConstructor().newInstance();
            final var render3d = frameClass.getMethod("render3d", frameArgType);

            // Self-suppression: consumeReport() returning the same Throwable instance must not throw IAE.
            final RuntimeException sameInstance = new IllegalStateException("same-instance");
            frameClass.getField("failureToThrow").set(null, sameInstance);
            report = sameInstance;
            final var selfThrown = assertThrows(
                    InvocationTargetException.class, () -> render3d.invoke(frameInstance, new Object[] {null}));
            assertSame(sameInstance, selfThrown.getCause());
            assertEquals(0, sameInstance.getSuppressed().length, "self-suppression must be skipped");
            assertEquals(1, reportConsults);

            // Callback failure: consumeReport() throwing must leave original exception unchanged.
            final RuntimeException callbackErrorCase = new IllegalStateException("callback-failure");
            frameClass.getField("failureToThrow").set(null, callbackErrorCase);
            failCallbacks = true;
            report = new RuntimeException("never-attached");
            final var failedCallbackThrown = assertThrows(
                    InvocationTargetException.class, () -> render3d.invoke(frameInstance, new Object[] {null}));
            assertSame(callbackErrorCase, failedCallbackThrown.getCause());
            assertEquals(0, callbackErrorCase.getSuppressed().length);
            assertEquals(2, reportConsults);

            // Non-Throwable report value must be ignored without masking original exception.
            final RuntimeException nonThrowableCase = new IllegalStateException("non-throwable");
            frameClass.getField("failureToThrow").set(null, nonThrowableCase);
            failCallbacks = false;
            report = "not-a-throwable";
            final var nonThrowableThrown = assertThrows(
                    InvocationTargetException.class, () -> render3d.invoke(frameInstance, new Object[] {null}));
            assertSame(nonThrowableCase, nonThrowableThrown.getCause());
            assertEquals(0, nonThrowableCase.getSuppressed().length);
            assertEquals(3, reportConsults);
        } finally {
            System.getProperties().remove(UniformLocationHookBridge.BEGIN_PROPERTY);
            System.getProperties().remove(UniformLocationHookBridge.END_PROPERTY);
        }
    }

    @Test
    void standaloneBridgeReusesSnapshotsZeroAllocAndUsesCachedPreferences() throws Exception {
        final String priorEnabled = System.getProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY);
        System.setProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY, "true");
        DeferredGlErrorCheckTransformer.refreshEnabled();
        try {
            final Object ctx = new Object();
            final Object gl = new Object();
            final var frameAccessors =
                    new dev.turboism.adapter.cubism.optimization.DeferredGlErrorReporter.FrameContextAccessors(
                            MethodHandles.identity(Object.class),
                            MethodHandles.dropArguments(MethodHandles.constant(Object.class, ctx), 0, Object.class),
                            MethodHandles.constant(Object.class, ctx),
                            MethodHandles.dropArguments(MethodHandles.constant(boolean.class, false), 0, Object.class),
                            MethodHandles.dropArguments(MethodHandles.constant(boolean.class, true), 0, Object.class));
            final var deferredAccessors = new DeferredGlErrorAccessors(
                    MethodHandles.dropArguments(MethodHandles.constant(int.class, 0), 0, Object.class),
                    new Object(),
                    MethodHandles.empty(MethodType.methodType(
                            void.class,
                            Object.class,
                            Object.class,
                            boolean.class,
                            String.class,
                            int.class,
                            Object.class)),
                    null);

            try (var bridge = new DeferredGlErrorCheckBridge(frameAccessors, deferredAccessors, null)) {
                bridge.install();
                final var activeSlot = (java.util.concurrent.atomic.AtomicReference<?>)
                        System.getProperties().get(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY);

                // Frame 1 establishes cached non-throwing and throwing snapshots.
                long scope = bridge.begin(gl);
                assertEquals(0, bridge.deferQuery(gl, "non-throw", false));
                final Object[] firstNonThrow = (Object[]) activeSlot.get();
                assertEquals(0, bridge.deferQuery(gl, "throw", true));
                final Object[] firstThrow = (Object[]) activeSlot.get();
                bridge.end(scope);
                assertNull(bridge.consumeReport());

                // Frame 2 reuses the exact same Object[3] snapshot instances.
                scope = bridge.begin(gl);
                assertEquals(0, bridge.deferQuery(gl, "non-throw", false));
                assertSame(firstNonThrow, activeSlot.get(), "steady-state non-throwing snapshot must be reused");
                assertEquals(0, bridge.deferQuery(gl, "throw", true));
                assertSame(firstThrow, activeSlot.get(), "steady-state throwing snapshot must be reused");
                bridge.end(scope);
                assertNull(bridge.consumeReport());

                // Steady-state zero allocation across repeated frames (warm up MethodHandle LambdaForms first).
                for (int i = 0; i < 4096; i++) {
                    final long warm = bridge.begin(gl);
                    assertEquals(0, bridge.deferQuery(gl, "warm", false));
                    assertEquals(0, bridge.deferQuery(gl, "warm-throw", true));
                    bridge.end(warm);
                    assertNull(bridge.consumeReport());
                }
                final var mx = java.lang.management.ManagementFactory.getThreadMXBean();
                if (mx instanceof com.sun.management.ThreadMXBean counters
                        && counters.isThreadAllocatedMemorySupported()) {
                    final boolean wasEnabled = counters.isThreadAllocatedMemoryEnabled();
                    if (!wasEnabled) counters.setThreadAllocatedMemoryEnabled(true);
                    try {
                        // Warm up the ThreadMXBean counter itself before measuring steady-state frames.
                        counters.getCurrentThreadAllocatedBytes();
                        long minAllocated = Long.MAX_VALUE;
                        for (int pass = 0; pass < 3; pass++) {
                            final long before = counters.getCurrentThreadAllocatedBytes();
                            for (int i = 0; i < 1000; i++) {
                                final long s = bridge.begin(gl);
                                final int r1 = bridge.deferQuery(gl, "steady", false);
                                final int r2 = bridge.deferQuery(gl, "steady", true);
                                bridge.end(s);
                                final Object rep = bridge.consumeReport();
                                if (s == 0L || r1 != 0 || r2 != 0 || rep != null) {
                                    throw new AssertionError("unexpected steady-state frame outcome");
                                }
                            }
                            final long allocated = counters.getCurrentThreadAllocatedBytes() - before;
                            if (allocated < minAllocated) {
                                minAllocated = allocated;
                            }
                        }
                        assertEquals(0L, minAllocated, "steady-state frames must allocate zero heap bytes");
                    } finally {
                        if (!wasEnabled) counters.setThreadAllocatedMemoryEnabled(false);
                    }
                }

                // Event-driven preference caching: mutating property without refreshEnabled() is NOT polled.
                System.setProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY, "false");
                scope = bridge.begin(gl);
                assertEquals(
                        0,
                        bridge.deferQuery(gl, "still-cached-enabled", true),
                        "property mutation without refreshEnabled() must not be polled per frame");
                bridge.end(scope);

                // Calling refreshEnabled() propagates immediately.
                assertFalse(DeferredGlErrorCheckTransformer.refreshEnabled());
                scope = bridge.begin(gl);
                assertEquals(
                        UniformLocationHookBridge.DEFERRED_FALLBACK,
                        bridge.deferQuery(gl, "now-disabled", true),
                        "refreshEnabled() must propagate disabled preference immediately");
                bridge.end(scope);
            }
        } finally {
            if (priorEnabled == null) System.clearProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY);
            else System.setProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY, priorEnabled);
            DeferredGlErrorCheckTransformer.refreshEnabled();
        }
    }

    @Test
    void standaloneBridgeHandlesConcurrentCloseInterleavingFailClosed() throws Exception {
        final String priorEnabled = System.getProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY);
        System.setProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY, "true");
        DeferredGlErrorCheckTransformer.refreshEnabled();
        try {
            final Object ctx = new Object();
            final Object gl = new Object();
            final var frameAccessors =
                    new dev.turboism.adapter.cubism.optimization.DeferredGlErrorReporter.FrameContextAccessors(
                            MethodHandles.identity(Object.class),
                            MethodHandles.dropArguments(MethodHandles.constant(Object.class, ctx), 0, Object.class),
                            MethodHandles.constant(Object.class, ctx),
                            MethodHandles.dropArguments(MethodHandles.constant(boolean.class, false), 0, Object.class),
                            MethodHandles.dropArguments(MethodHandles.constant(boolean.class, true), 0, Object.class));
            final var deferredAccessors = new DeferredGlErrorAccessors(
                    MethodHandles.dropArguments(MethodHandles.constant(int.class, 0), 0, Object.class),
                    new Object(),
                    MethodHandles.empty(MethodType.methodType(
                            void.class,
                            Object.class,
                            Object.class,
                            boolean.class,
                            String.class,
                            int.class,
                            Object.class)),
                    null);

            for (int round = 0; round < 32; round++) {
                final var bridge = new DeferredGlErrorCheckBridge(frameAccessors, deferredAccessors, null);
                bridge.install();
                final var activeSlot = (java.util.concurrent.atomic.AtomicReference<?>)
                        System.getProperties().get(UniformLocationHookBridge.DEFER_ACTIVE_PROPERTY);
                final var startGate = new java.util.concurrent.CountDownLatch(1);
                final var failureRef = new java.util.concurrent.atomic.AtomicReference<Throwable>();
                final Thread closer = new Thread(() -> {
                    try {
                        startGate.await();
                        Thread.yield();
                        bridge.close();
                    } catch (Throwable t) {
                        failureRef.compareAndSet(null, t);
                    }
                });
                closer.start();
                startGate.countDown();
                for (int i = 0; i < 64; i++) {
                    final long scope = bridge.begin(gl);
                    bridge.deferQuery(gl, "race", true);
                    bridge.end(scope);
                    bridge.consumeReport();
                }
                closer.join(5_000L);
                assertNull(failureRef.get(), "concurrent close must not throw");
                assertNull(activeSlot.get(), "deferredActive must remain null after close()");
                assertEquals(
                        UniformLocationHookBridge.DEFERRED_FALLBACK,
                        bridge.deferQuery(gl, "post-close", true),
                        "deferQuery after close() must fail closed");
                assertNull(activeSlot.get(), "deferredActive must stay null after post-close deferQuery");
            }
        } finally {
            if (priorEnabled == null) System.clearProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY);
            else System.setProperty(DeferredGlErrorCheckTransformer.ENABLE_PROPERTY, priorEnabled);
            DeferredGlErrorCheckTransformer.refreshEnabled();
        }
    }

    private static int countFallbackDeferQuery(
            final java.util.concurrent.atomic.AtomicInteger counter,
            final Object gl,
            final String context,
            final boolean throwing) {
        counter.incrementAndGet();
        return UniformLocationHookBridge.DEFERRED_FALLBACK;
    }
}
