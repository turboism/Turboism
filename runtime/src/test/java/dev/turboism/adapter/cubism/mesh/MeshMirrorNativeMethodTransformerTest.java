package dev.turboism.adapter.cubism.mesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class MeshMirrorNativeMethodTransformerTest {

    @Test
    void boundContractScopesOwnersBeforeTheLoaderIsAdmitted() throws Exception {
        final var profile = MeshMirrorHostProfile.reviewed52And53();
        final var paths = new PathHolder();
        final var loader = getClass().getClassLoader();
        final byte[] original = fixture(profile.meshEditorOwner(), profile);
        final var transformer = new MeshMirrorNativeMethodTransformer(
                profile,
                loader,
                paths.expected,
                null,
                null,
                java.util.Set.of(profile.meshEditorOwner()),
                ignored -> {});
        // An owner the bound contract does not declare is never inspected.
        assertNull(transformer.transform(
                null,
                loader,
                "com/live2d/cubism/view/context/undeclared",
                null,
                paths.domain(paths.expected),
                original));
        assertNull(transformer.admittedClassLoader());
        assertTrue(transformer.transformedOwners().isEmpty());

        assertNotNull(transformer.transform(
                null, loader, profile.meshEditorOwner(), null, paths.domain(paths.expected), original));

        transformer.deactivate();
        assertNull(transformer.transform(
                null, loader, profile.meshEditorOwner(), null, paths.domain(paths.expected), original));
        assertFalse(transformer.targetTransformed());
        assertEquals(java.util.Set.of(profile.meshEditorOwner()), transformer.transformedOwners());
    }

    @Test
    void rejectsWrongProtectionDomainAndLoaderAfterExactFirstAdmission() throws Exception {
        final MeshMirrorHostProfile profile = MeshMirrorHostProfile.reviewed52And53();
        final PathHolder paths = new PathHolder();
        final ClassLoader first = new ClassLoader() {};
        final ClassLoader second = new ClassLoader() {};
        final MeshMirrorNativeMethodTransformer transformer = new MeshMirrorNativeMethodTransformer(
                profile, null, paths.expected, null, null, java.util.Set.of(profile.meshEditorOwner()), ignored -> {});
        assertNotNull(transformer.transform(
                null,
                first,
                profile.meshEditorOwner(),
                null,
                paths.domain(paths.expected),
                fixture(profile.meshEditorOwner(), profile)));
        assertNull(transformer.transform(
                null,
                second,
                profile.mirrorWidgetOwner(),
                null,
                paths.domain(paths.expected),
                fixture(profile.mirrorWidgetOwner(), profile)));
        assertEquals(MeshMirrorNativeMethodTransformer.Outcome.LOADER_MISMATCH, transformer.outcome());
    }

    /**
     * Regression: the loader expectation must not be gated behind the artifact expectation.
     * Nesting them let a target skip a check its owner had declared.
     */
    @Test
    void enforcesTheExpectedLoaderEvenWithoutAnExpectedArtifact() throws Exception {
        final MeshMirrorHostProfile profile = MeshMirrorHostProfile.reviewed52And53();
        final List<String> diagnostics = new ArrayList<>();
        final ClassLoader expected = new ClassLoader() {};
        final MeshMirrorNativeMethodTransformer transformer =
                new MeshMirrorNativeMethodTransformer(profile, expected, null, null, null, diagnostics::add);

        assertNull(transformer.transform(
                null, new ClassLoader() {}, profile.mirrorWidgetOwner(), null, null, new byte[] {0}));
        assertEquals(MeshMirrorNativeMethodTransformer.Outcome.LOADER_MISMATCH, transformer.outcome());
        assertTrue(diagnostics.contains("MESH_MIRROR_LOADER_MISMATCH"));
        assertNull(transformer.admittedClassLoader());
    }

    /** The bootstrap loader can satisfy no exact expectation, so it is rejected outright. */
    @Test
    void rejectsTheBootstrapLoaderWheneverAnExactExpectationExists() throws Exception {
        final MeshMirrorHostProfile profile = MeshMirrorHostProfile.reviewed52And53();
        final List<String> diagnostics = new ArrayList<>();
        final MeshMirrorNativeMethodTransformer transformer = new MeshMirrorNativeMethodTransformer(
                profile, null, java.nio.file.Path.of("/tmp/mesh-mirror-expected.jar"), null, null, diagnostics::add);

        assertNull(transformer.transform(null, null, profile.mirrorWidgetOwner(), null, null, new byte[] {0}));
        assertEquals(MeshMirrorNativeMethodTransformer.Outcome.BOOTSTRAP_LOADER_REJECTED, transformer.outcome());
        assertTrue(diagnostics.contains("MESH_MIRROR_BOOTSTRAP_LOADER_REJECTED"));
    }

    @Test
    void rejectsWrongArtifactBeforeLoaderAdmission() throws Exception {
        final MeshMirrorHostProfile profile = MeshMirrorHostProfile.reviewed52And53();
        final PathHolder paths = new PathHolder();
        final List<String> diagnostics = new ArrayList<>();
        final MeshMirrorNativeMethodTransformer transformer =
                new MeshMirrorNativeMethodTransformer(profile, null, paths.expected, null, null, diagnostics::add);

        assertNull(transformer.transform(
                null,
                getClass().getClassLoader(),
                profile.meshEditorOwner(),
                null,
                paths.domain(java.nio.file.Path.of("/tmp/mesh-mirror-other.jar")),
                fixture(profile.meshEditorOwner(), profile)));
        assertEquals(MeshMirrorNativeMethodTransformer.Outcome.ARTIFACT_MISMATCH, transformer.outcome());
        assertNull(transformer.admittedClassLoader());
        assertTrue(diagnostics.contains("MESH_MIRROR_ARTIFACT_MISMATCH"));
    }

    private static final class PathHolder {
        final java.nio.file.Path expected = java.nio.file.Path.of("/tmp/mesh-mirror-expected.jar");

        java.security.ProtectionDomain domain(final java.nio.file.Path path) throws Exception {
            return new java.security.ProtectionDomain(
                    new java.security.CodeSource(path.toUri().toURL(), (java.security.cert.Certificate[]) null), null);
        }
    }

    @Test
    void replayAcceptsConstantPoolAndDebugChangesButRejectsChangesToUnrelatedHostCode() throws Exception {
        final var profile = MeshMirrorHostProfile.reviewed52And53();
        final var paths = new PathHolder();
        final String owner = profile.meshEditorOwner();
        final ClassWriter originalWriter = new ClassWriter(0);
        new ClassReader(fixture(owner, profile)).accept(originalWriter, 0);
        originalWriter.visitSource("MeshEditor.java", null);
        final byte[] original = originalWriter.toByteArray();
        final var loader = new FixtureLoader();
        final Class<?> target = loader.define(owner, original);
        final var domain = paths.domain(paths.expected);
        final var transformer = new MeshMirrorNativeMethodTransformer(
                profile, loader, paths.expected, null, null, java.util.Set.of(owner), ignored -> {});
        final byte[] initial = transformer.transform(null, loader, owner, null, domain, original);
        assertNotNull(initial);

        final ClassWriter replayWriter = new ClassWriter(0);
        replayWriter.newConst("unused JVM constant pool entry");
        new ClassReader(original).accept(replayWriter, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        final byte[] replay = replayWriter.toByteArray();
        assertFalse(java.util.Arrays.equals(original, replay), "the replay must actually differ from raw pin bytes");
        final byte[] replayed = transformer.transform(null, loader, owner, target, domain, replay);
        assertNotNull(replayed);
        assertEquals(bridgeCalls(initial), bridgeCalls(replayed));

        final ClassWriter tamperedWriter = new ClassWriter(0);
        new ClassReader(original)
                .accept(
                        new ClassVisitor(Opcodes.ASM9, tamperedWriter) {
                            @Override
                            public MethodVisitor visitMethod(
                                    int access, String name, String descriptor, String signature, String[] exceptions) {
                                final MethodVisitor delegate =
                                        super.visitMethod(access, name, descriptor, signature, exceptions);
                                if (!name.equals("unrelated")) return delegate;
                                return new MethodVisitor(Opcodes.ASM9, delegate) {
                                    @Override
                                    public void visitCode() {
                                        super.visitCode();
                                        visitInsn(Opcodes.NOP);
                                    }
                                };
                            }
                        },
                        0);
        // A replay must reproduce the admitted definition; a changed body refuses the replay.
        assertNull(transformer.transform(null, loader, owner, target, domain, tamperedWriter.toByteArray()));
        assertEquals(MeshMirrorNativeMethodTransformer.Outcome.CLASS_BYTES_MISMATCH, transformer.outcome());
        assertNotNull(transformer.transform(null, loader, owner, target, domain, replay));
    }

    private static final class FixtureLoader extends ClassLoader {
        Class<?> define(String owner, byte[] bytes) {
            return defineClass(owner.replace('/', '.'), bytes, 0, bytes.length);
        }
    }

    @Test
    void instrumentsOnlyTheExactVerifiedMethods() {
        final MeshMirrorHostProfile profile = MeshMirrorHostProfile.reviewed52And53();
        final MeshMirrorNativeMethodTransformer transformer = new MeshMirrorNativeMethodTransformer(profile, null);

        assertNull(transformer.transform(null, null, "fixture/Other", null, null, fixture("fixture/Other", profile)));

        final byte[] meshTransformed = transformer.transform(
                null, null, profile.meshEditorOwner(), null, null, fixture(profile.meshEditorOwner(), profile));
        final byte[] widgetTransformed = transformer.transform(
                null, null, profile.mirrorWidgetOwner(), null, null, fixture(profile.mirrorWidgetOwner(), profile));
        final byte[] drawTransformed = transformer.transform(
                null, null, profile.mirrorAxisDrawOwner(), null, null, fixture(profile.mirrorAxisDrawOwner(), profile));
        assertNotNull(meshTransformed);
        assertNotNull(widgetTransformed);
        assertNotNull(drawTransformed);
        assertEquals(List.of("adjustPoint", "adjustAxisPoint", "adjustHit"), bridgeCalls(meshTransformed));
        assertEquals(List.of("attachControl"), bridgeCalls(widgetTransformed));
        assertEquals(List.of("drawAxis"), bridgeCalls(drawTransformed));
    }

    @Test
    void exact52AddsTheToolEligibilityBridgeButExact53DoesNot() {
        final MeshMirrorHostProfile exact52 = MeshMirrorHostProfile.reviewed52();
        final byte[] transformed52 = new MeshMirrorNativeMethodTransformer(exact52, null)
                .transform(
                        null, null, exact52.meshEditorOwner(), null, null, fixture(exact52.meshEditorOwner(), exact52));
        assertNotNull(transformed52);
        assertEquals(
                List.of("adjustPoint", "adjustAxisPoint", "adjustHit", "adjustToolEligibility"),
                bridgeCalls(transformed52));

        final MeshMirrorHostProfile exact53 = MeshMirrorHostProfile.reviewed52And53();
        final byte[] transformed53 = new MeshMirrorNativeMethodTransformer(exact53, null)
                .transform(
                        null, null, exact53.meshEditorOwner(), null, null, fixture(exact53.meshEditorOwner(), exact53));
        assertNotNull(transformed53);
        assertEquals(List.of("adjustPoint", "adjustAxisPoint", "adjustHit"), bridgeCalls(transformed53));
    }

    @Test
    void exact52AddsTheSelectedMovementBridgeButExact53DoesNot() {
        final MeshMirrorHostProfile exact52 = MeshMirrorHostProfile.reviewed52();
        final byte[] transformed52 = new MeshMirrorNativeMethodTransformer(exact52, null)
                .transform(
                        null,
                        null,
                        exact52.selectedPointMove().owner(),
                        null,
                        null,
                        fixture(exact52.selectedPointMove().owner(), exact52));
        assertNotNull(transformed52);
        assertEquals(List.of("mirrorMoveSelected"), bridgeCalls(transformed52));

        final MeshMirrorHostProfile exact53 = MeshMirrorHostProfile.reviewed52And53();
        assertNull(exact53.selectedPointMove());
        assertNull(new MeshMirrorNativeMethodTransformer(exact53, null)
                .transform(
                        null,
                        null,
                        "com/live2d/cubism/view/context/action/action_meshEditor/d",
                        null,
                        null,
                        fixture("fixture/Other", exact53)));
    }

    @Test
    void legacyAxisDrawInterceptsOnlyTheConfiguredOrdinalCall() {
        final MeshMirrorHostProfile shared = MeshMirrorHostProfile.reviewed52And53();
        final String callDescriptor =
                "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;FFILjava/lang/Object;)V";
        for (final int ordinal : List.of(0, 1)) {
            final MeshMirrorHostProfile profile = new MeshMirrorHostProfile(
                    shared.meshEditorOwner(),
                    shared.mirrorPointMethod(),
                    shared.mirrorAxisPointMethod(),
                    shared.mirrorPointDescriptor(),
                    shared.mirrorHitMethod(),
                    shared.mirrorHitDescriptor(),
                    shared.mirrorWidgetOwner(),
                    shared.mirrorWidgetMethod(),
                    shared.mirrorWidgetDescriptor(),
                    null,
                    null,
                    null,
                    new MeshMirrorHostProfile.LegacyAxisDraw(
                            "fixture/Guide", "C", "()V", "fixture/Drawer", "draw", callDescriptor, ordinal),
                    null,
                    null,
                    null);
            final MeshMirrorNativeMethodTransformer transformer = new MeshMirrorNativeMethodTransformer(profile, null);
            final byte[] transformed =
                    transformer.transform(null, null, "fixture/Guide", null, null, legacyFixture(callDescriptor));
            assertNotNull(transformed, "ordinal=" + ordinal);
            assertEquals(
                    List.of("isLegacyAxisOverrideActive", "legacyAxisDraw"),
                    bridgeCalls(transformed),
                    "ordinal=" + ordinal);
            final List<String> remaining = drawerCalls(transformed, callDescriptor);
            assertEquals(List.of("draw", "draw"), remaining, "ordinal=" + ordinal);
        }
    }

    @Test
    void legacyAxisDrawFastPathBypassesBridgeWhenInactiveAndRoutesWhenActive() throws Exception {
        final String owner = "fixture/GuideFastPath";
        final String drawerOwner = LegacyFastPathDrawer.class.getName().replace('.', '/');
        final String callDescriptor =
                "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;FFILjava/lang/Object;)V";
        final MeshMirrorHostProfile shared = MeshMirrorHostProfile.reviewed52And53();
        final MeshMirrorHostProfile profile = new MeshMirrorHostProfile(
                shared.meshEditorOwner(),
                shared.mirrorPointMethod(),
                shared.mirrorAxisPointMethod(),
                shared.mirrorPointDescriptor(),
                shared.mirrorHitMethod(),
                shared.mirrorHitDescriptor(),
                shared.mirrorWidgetOwner(),
                shared.mirrorWidgetMethod(),
                shared.mirrorWidgetDescriptor(),
                null,
                null,
                null,
                new MeshMirrorHostProfile.LegacyAxisDraw(owner, "C", "()V", drawerOwner, "a", callDescriptor, 1),
                null,
                null,
                null);

        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        final MethodVisitor ctor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();

        final MethodVisitor pass = writer.visitMethod(Opcodes.ACC_PUBLIC, "C", "()V", null, null);
        pass.visitCode();
        for (int i = 0; i < 2; i++) {
            pass.visitFieldInsn(Opcodes.GETSTATIC, drawerOwner, "INSTANCE", "L" + drawerOwner + ";");
            pass.visitFieldInsn(Opcodes.GETSTATIC, drawerOwner, "START", "Ljava/lang/Object;");
            pass.visitFieldInsn(Opcodes.GETSTATIC, drawerOwner, "END", "Ljava/lang/Object;");
            pass.visitLdcInsn(i == 0 ? "first" : "axis");
            pass.visitLdcInsn(2.0f);
            pass.visitLdcInsn(3.0f);
            pass.visitIntInsn(Opcodes.BIPUSH, 7);
            pass.visitInsn(Opcodes.ACONST_NULL);
            pass.visitMethodInsn(Opcodes.INVOKESTATIC, drawerOwner, "a", callDescriptor, false);
        }
        pass.visitInsn(Opcodes.RETURN);
        pass.visitMaxs(0, 0);
        pass.visitEnd();
        writer.visitEnd();

        final MeshMirrorNativeMethodTransformer transformer = new MeshMirrorNativeMethodTransformer(profile, null);
        final byte[] transformed = transformer.transform(null, null, owner, null, null, writer.toByteArray());
        assertNotNull(transformed);

        final byte[] gVectorBytes = gVector2Fixture();
        final ClassLoader loader = new ClassLoader(getClass().getClassLoader()) {
            @Override
            protected Class<?> findClass(final String name) throws ClassNotFoundException {
                if (name.equals(owner.replace('/', '.'))) {
                    return defineClass(name, transformed, 0, transformed.length);
                }
                if (name.equals("com.live2d.graphics3d.type.GVector2")) {
                    return defineClass(name, gVectorBytes, 0, gVectorBytes.length);
                }
                return super.findClass(name);
            }
        };
        final Class<?> vectorClass = loader.loadClass("com.live2d.graphics3d.type.GVector2");
        LegacyFastPathDrawer.START =
                vectorClass.getConstructor(float.class, float.class).newInstance(0.0f, -100.0f);
        LegacyFastPathDrawer.END =
                vectorClass.getConstructor(float.class, float.class).newInstance(0.0f, 100.0f);
        final Object guide =
                loader.loadClass(owner.replace('/', '.')).getConstructor().newInstance();
        final java.lang.reflect.Method runPass = guide.getClass().getMethod("C");

        try {
            // 1. Bridge uninstalled: both calls go directly to native draw with original coordinates.
            LegacyFastPathDrawer.reset();
            runPass.invoke(guide);
            assertEquals(2, LegacyFastPathDrawer.calls.size());
            assertEquals(0.0f, LegacyFastPathDrawer.calls.get(1).startX(), 0.001f);
            assertEquals(-100.0f, LegacyFastPathDrawer.calls.get(1).startY(), 0.001f);

            // 2. Bridge disabled with non-zero angle: fast path still bypasses bridge.
            final RuntimeMeshMirrorAxisService disabledAxis = new RuntimeMeshMirrorAxisService();
            disabledAxis.setCurrentAngleDegrees(90.0f);
            NativeMeshMirrorBridge.install(disabledAxis, new RuntimeMeshEditUiService(), false);
            LegacyFastPathDrawer.reset();
            runPass.invoke(guide);
            assertEquals(2, LegacyFastPathDrawer.calls.size());
            assertEquals(0.0f, LegacyFastPathDrawer.calls.get(1).startX(), 0.001f);
            NativeMeshMirrorBridge.uninstall();

            // 3. Bridge enabled at 0° without handles: fast path bypasses bridge.
            final RuntimeMeshMirrorAxisService activeAxis = new RuntimeMeshMirrorAxisService();
            NativeMeshMirrorBridge.install(activeAxis, new RuntimeMeshEditUiService(), true);
            LegacyFastPathDrawer.reset();
            runPass.invoke(guide);
            assertEquals(2, LegacyFastPathDrawer.calls.size());
            assertEquals(0.0f, LegacyFastPathDrawer.calls.get(1).startX(), 0.001f);

            // 4. Bridge enabled at 90°: ordinal 1 routes through legacyAxisDraw and rotates segment;
            // ordinal 0 remains untouched.
            activeAxis.setCurrentAngleDegrees(90.0f);
            LegacyFastPathDrawer.reset();
            runPass.invoke(guide);
            assertEquals(2, LegacyFastPathDrawer.calls.size());
            assertEquals(0.0f, LegacyFastPathDrawer.calls.get(0).startX(), 0.001f);
            assertEquals(-100.0f, LegacyFastPathDrawer.calls.get(0).startY(), 0.001f);
            assertEquals(0.0f, LegacyFastPathDrawer.calls.get(1).startY(), 0.001f);
            assertEquals(0.0f, LegacyFastPathDrawer.calls.get(1).endY(), 0.001f);
            assertTrue(Math.abs(LegacyFastPathDrawer.calls.get(1).endX()
                            - LegacyFastPathDrawer.calls.get(1).startX())
                    > 1.0f);
        } finally {
            NativeMeshMirrorBridge.uninstall();
        }
    }

    private static byte[] gVector2Fixture() {
        final String name = "com/live2d/graphics3d/type/GVector2";
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, name, null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "x", "F", null, null)
                .visitEnd();
        writer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "y", "F", null, null)
                .visitEnd();
        final MethodVisitor ctor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(FF)V", null, null);
        ctor.visitCode();
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitVarInsn(Opcodes.FLOAD, 1);
        ctor.visitFieldInsn(Opcodes.PUTFIELD, name, "x", "F");
        ctor.visitVarInsn(Opcodes.ALOAD, 0);
        ctor.visitVarInsn(Opcodes.FLOAD, 2);
        ctor.visitFieldInsn(Opcodes.PUTFIELD, name, "y", "F");
        ctor.visitInsn(Opcodes.RETURN);
        ctor.visitMaxs(0, 0);
        ctor.visitEnd();
        for (String getter : List.of("getX", "getY")) {
            final MethodVisitor mv = writer.visitMethod(Opcodes.ACC_PUBLIC, getter, "()F", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ALOAD, 0);
            mv.visitFieldInsn(Opcodes.GETFIELD, name, getter.equals("getX") ? "x" : "y", "F");
            mv.visitInsn(Opcodes.FRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    public static final class LegacyFastPathDrawer {
        public static final LegacyFastPathDrawer INSTANCE = new LegacyFastPathDrawer();
        public static Object START;
        public static Object END;
        static final List<RecordedLegacyCall> calls = new ArrayList<>();

        static void reset() {
            calls.clear();
        }

        public static void a(
                final Object drawer,
                final Object start,
                final Object end,
                final Object color,
                final float first,
                final float second,
                final int flags,
                final Object defaults)
                throws Exception {
            final float sx = NativeMeshMirrorReflectionOps.vectorX(start);
            final float sy = NativeMeshMirrorReflectionOps.vectorY(start);
            final float ex = NativeMeshMirrorReflectionOps.vectorX(end);
            final float ey = NativeMeshMirrorReflectionOps.vectorY(end);
            calls.add(new RecordedLegacyCall(sx, sy, ex, ey, color, flags));
        }

        record RecordedLegacyCall(float startX, float startY, float endX, float endY, Object color, int flags) {}
    }

    @Test
    void legacyAxisDrawRejectsTheEnclosingClassWhenTheCallIsMissing() {
        final MeshMirrorHostProfile profile = MeshMirrorHostProfile.reviewed5051("fixture/Guide");
        final MeshMirrorNativeMethodTransformer transformer = new MeshMirrorNativeMethodTransformer(profile, null);
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "fixture/Guide", null, "java/lang/Object", null);
        final MethodVisitor pass = writer.visitMethod(Opcodes.ACC_PUBLIC, "C", "()V", null, null);
        pass.visitCode();
        pass.visitInsn(Opcodes.RETURN);
        pass.visitMaxs(0, 0);
        pass.visitEnd();
        writer.visitEnd();
        assertNull(transformer.transform(null, null, "fixture/Guide", null, null, writer.toByteArray()));
        assertEquals(MeshMirrorNativeMethodTransformer.Outcome.LEGACY_AXIS_DRAW_NOT_INJECTED, transformer.outcome());
    }

    @Test
    void legacyProfileSelectsTheGuideContextByGeneration() {
        assertEquals(
                "com/live2d/cubism/view/context/J",
                MeshMirrorHostProfile.forReviewedVersion("5.0.06")
                        .orElseThrow()
                        .legacyAxisDraw()
                        .enclosingOwner());
        assertEquals(
                "com/live2d/cubism/view/context/K",
                MeshMirrorHostProfile.forReviewedVersion("5.1.03")
                        .orElseThrow()
                        .legacyAxisDraw()
                        .enclosingOwner());
        assertNull(
                MeshMirrorHostProfile.forReviewedVersion("5.0.06").orElseThrow().mirrorAxisDrawOwner());
    }

    private static byte[] legacyFixture(final String callDescriptor) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "fixture/Guide", null, "java/lang/Object", null);
        final MethodVisitor pass = writer.visitMethod(Opcodes.ACC_PUBLIC, "C", "()V", null, null);
        pass.visitCode();
        for (int i = 0; i < 2; i++) {
            pass.visitInsn(Opcodes.ACONST_NULL);
            pass.visitInsn(Opcodes.ACONST_NULL);
            pass.visitInsn(Opcodes.ACONST_NULL);
            pass.visitInsn(Opcodes.ACONST_NULL);
            pass.visitInsn(Opcodes.FCONST_0);
            pass.visitInsn(Opcodes.FCONST_0);
            pass.visitInsn(Opcodes.ICONST_0);
            pass.visitInsn(Opcodes.ACONST_NULL);
            pass.visitMethodInsn(Opcodes.INVOKESTATIC, "fixture/Drawer", "draw", callDescriptor, false);
        }
        pass.visitInsn(Opcodes.RETURN);
        pass.visitMaxs(0, 0);
        pass.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static List<String> drawerCalls(final byte[] bytecode, final String callDescriptor) {
        final List<String> calls = new ArrayList<>();
        new ClassReader(bytecode)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String calledName,
                                            final String calledDescriptor,
                                            final boolean isInterface) {
                                        if (owner.equals("fixture/Drawer") && calledDescriptor.equals(callDescriptor)) {
                                            calls.add(calledName);
                                        }
                                    }
                                };
                            }
                        },
                        0);
        return calls;
    }

    @Test
    void selectedMovementInjectionExecutesBeforeTheUnmodifiedHostBody() throws Exception {
        final String owner = "fixture/SelectedPointMovementAction";
        final MeshMirrorHostProfile shared = MeshMirrorHostProfile.reviewed52And53();
        final MeshMirrorHostProfile profile = new MeshMirrorHostProfile(
                shared.meshEditorOwner(),
                shared.mirrorPointMethod(),
                shared.mirrorAxisPointMethod(),
                shared.mirrorPointDescriptor(),
                shared.mirrorHitMethod(),
                shared.mirrorHitDescriptor(),
                shared.mirrorWidgetOwner(),
                shared.mirrorWidgetMethod(),
                shared.mirrorWidgetDescriptor(),
                shared.mirrorAxisDrawOwner(),
                shared.mirrorAxisDrawMethod(),
                shared.mirrorAxisDrawDescriptor(),
                null,
                null,
                new MeshMirrorHostProfile.SelectedPointMove(owner, "c", "(Ljava/lang/Object;)V"),
                null);
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        final MethodVisitor constructor = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(Opcodes.ALOAD, 0);
        constructor.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(Opcodes.RETURN);
        constructor.visitMaxs(0, 0);
        constructor.visitEnd();
        final MethodVisitor movement = writer.visitMethod(Opcodes.ACC_PUBLIC, "c", "(Ljava/lang/Object;)V", null, null);
        movement.visitCode();
        movement.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                "dev/turboism/adapter/cubism/mesh/MeshMirrorNativeMethodTransformerTest$MovementRecorder",
                "hostBody",
                "()V",
                false);
        movement.visitInsn(Opcodes.RETURN);
        movement.visitMaxs(0, 0);
        movement.visitEnd();
        writer.visitEnd();

        final byte[] transformed = new MeshMirrorNativeMethodTransformer(profile, null)
                .transform(null, null, owner, null, null, writer.toByteArray());
        assertNotNull(transformed);
        final Class<?> type = new ClassLoader(getClass().getClassLoader()) {
            Class<?> define() {
                return defineClass(owner.replace('/', '.'), transformed, 0, transformed.length);
            }
        }.define();
        MovementRecorder.calls = 0;
        type.getMethod("c", Object.class).invoke(type.getDeclaredConstructor().newInstance(), new Object());
        assertEquals(1, MovementRecorder.calls);
    }

    public static final class MovementRecorder {
        static int calls;

        public static void hostBody() {
            calls++;
        }
    }

    @Test
    void transformedBytecodeRemainsJvmVerifiableWithFrames() throws Exception {
        final MeshMirrorHostProfile profile = MeshMirrorHostProfile.reviewed52And53();
        final MeshMirrorNativeMethodTransformer transformer = new MeshMirrorNativeMethodTransformer(profile, null);

        // A branching method forces stack-map frames; a frame-stale transform fails verification.
        final byte[] meshTransformed = transformer.transform(
                null,
                null,
                profile.meshEditorOwner(),
                null,
                null,
                branchingFixture(profile.meshEditorOwner(), profile));

        assertNotNull(meshTransformed);
        final Class<?> loaded = new ClassLoader() {
            Class<?> define() {
                return defineClass(
                        profile.meshEditorOwner().replace('/', '.'), meshTransformed, 0, meshTransformed.length);
            }
        }.define();
        assertEquals(profile.meshEditorOwner().replace('/', '.'), loaded.getName());
    }

    private static byte[] branchingFixture(final String owner, final MeshMirrorHostProfile profile) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        // mirrorPointMethod: (GVector2)GVector2 with a branch -> frames in the method body.
        final MethodVisitor point = writer.visitMethod(
                Opcodes.ACC_PUBLIC, profile.mirrorPointMethod(), profile.mirrorPointDescriptor(), null, null);
        point.visitCode();
        final org.objectweb.asm.Label branch = new org.objectweb.asm.Label();
        point.visitVarInsn(Opcodes.ALOAD, 1);
        point.visitJumpInsn(Opcodes.IFNULL, branch);
        point.visitInsn(Opcodes.ACONST_NULL);
        point.visitInsn(Opcodes.ARETURN);
        point.visitLabel(branch);
        point.visitFrame(Opcodes.F_SAME, 0, null, 0, null);
        point.visitInsn(Opcodes.ACONST_NULL);
        point.visitInsn(Opcodes.ARETURN);
        point.visitMaxs(1, 2);
        point.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    static byte[] fixture(final String owner, final MeshMirrorHostProfile profile) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        if (owner.equals(profile.meshEditorOwner())) {
            method(writer, profile.mirrorPointMethod(), profile.mirrorPointDescriptor(), Opcodes.ARETURN);
            method(writer, profile.mirrorAxisPointMethod(), profile.mirrorPointDescriptor(), Opcodes.ARETURN);
            method(writer, profile.mirrorHitMethod(), profile.mirrorHitDescriptor(), Opcodes.IRETURN);
            if (profile.toolEligibility() != null) {
                method(
                        writer,
                        profile.toolEligibility().method(),
                        profile.toolEligibility().descriptor(),
                        Opcodes.IRETURN);
            }
        }
        if (owner.equals(profile.mirrorWidgetOwner())) {
            method(writer, profile.mirrorWidgetMethod(), profile.mirrorWidgetDescriptor(), Opcodes.ARETURN);
        }
        if (owner.equals(profile.mirrorAxisDrawOwner())) {
            method(writer, profile.mirrorAxisDrawMethod(), profile.mirrorAxisDrawDescriptor(), Opcodes.RETURN);
        }
        if (profile.selectedPointMove() != null
                && owner.equals(profile.selectedPointMove().owner())) {
            method(
                    writer,
                    profile.selectedPointMove().method(),
                    profile.selectedPointMove().descriptor(),
                    Opcodes.RETURN);
        }
        method(writer, "unrelated", "()V", Opcodes.RETURN);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void method(
            final ClassWriter writer, final String name, final String descriptor, final int returnOpcode) {
        final MethodVisitor method = writer.visitMethod(Opcodes.ACC_PUBLIC, name, descriptor, null, null);
        method.visitCode();
        switch (returnOpcode) {
            case Opcodes.ARETURN -> method.visitInsn(Opcodes.ACONST_NULL);
            case Opcodes.IRETURN -> method.visitInsn(Opcodes.ICONST_0);
            default -> {}
        }
        method.visitInsn(returnOpcode);
        method.visitMaxs(0, 0);
        method.visitEnd();
    }

    private static List<String> bridgeCalls(final byte[] bytecode) {
        final List<String> calls = new ArrayList<>();
        new ClassReader(bytecode)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String calledName,
                                            final String calledDescriptor,
                                            final boolean isInterface) {
                                        if (owner.equals("dev/turboism/adapter/cubism/mesh/NativeMeshMirrorBridge")) {
                                            calls.add(calledName);
                                        }
                                    }
                                };
                            }
                        },
                        0);
        return calls;
    }
}
