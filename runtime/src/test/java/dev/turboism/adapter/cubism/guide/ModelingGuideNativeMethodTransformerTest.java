package dev.turboism.adapter.cubism.guide;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

final class ModelingGuideNativeMethodTransformerTest {

    @Test
    void weavesGuideDrawSnapDragAndInputHooks() {
        final ModelingGuideHostProfile profile =
                ModelingGuideHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final ClassLoader loader = getClass().getClassLoader();
        final ModelingGuideNativeMethodTransformer transformer =
                new ModelingGuideNativeMethodTransformer(profile, loader, null, ignored -> {});

        final byte[] guideOwner =
                transformer.transform(null, loader, profile.guideOwner(), null, null, guideOwnerFixture(profile));
        assertNotNull(guideOwner);
        assertContains(guideOwner, "contextAttached");
        assertContains(guideOwner, "beforeGuidePass");
        assertContains(guideOwner, "hasAngleOverrides");
        assertContains(guideOwner, "guideLineDraw");

        final int[] hasOverridesCalls = {0};
        final int[] bridgeDrawCalls = {0};
        final int[] nativeDrawCalls = {0};
        new ClassReader(guideOwner)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!name.equals(profile.guideDrawMethod())
                                        || !descriptor.equals(profile.guideDrawDescriptor())) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String methodName,
                                            final String methodDescriptor,
                                            final boolean isInterface) {
                                        if (opcode == Opcodes.INVOKESTATIC
                                                && owner.equals(
                                                        "dev/turboism/adapter/cubism/guide/NativeModelingGuideBridge")
                                                && methodName.equals("hasAngleOverrides")
                                                && methodDescriptor.equals("()Z")) {
                                            hasOverridesCalls[0]++;
                                        } else if (opcode == Opcodes.INVOKESTATIC
                                                && owner.equals(
                                                        "dev/turboism/adapter/cubism/guide/NativeModelingGuideBridge")
                                                && methodName.equals("guideLineDraw")) {
                                            bridgeDrawCalls[0]++;
                                        } else if (opcode == Opcodes.INVOKESTATIC
                                                && owner.equals(profile.drawerClass())
                                                && methodName.equals(profile.drawLineMethod())
                                                && methodDescriptor.equals(profile.drawLineDescriptor())) {
                                            nativeDrawCalls[0]++;
                                        }
                                    }
                                };
                            }
                        },
                        0);
        assertEquals(2, hasOverridesCalls[0], "each drawLine call site checks hasAngleOverrides()");
        assertEquals(2, bridgeDrawCalls[0], "each drawLine call site retains the bridge slow path");
        assertEquals(2, nativeDrawCalls[0], "each drawLine call site preserves the native fast path");

        final byte[] snapOwner =
                transformer.transform(null, loader, profile.snapOwner(), null, null, snapFixture(profile));
        assertNotNull(snapOwner);
        assertContains(snapOwner, "snapToAngledGuides");

        final byte[] dragOwner =
                transformer.transform(null, loader, profile.dragDeltaOwner(), null, null, dragFixture(profile));
        assertNotNull(dragOwner);
        assertContains(dragOwner, "constrainDelta");

        final byte[] settingsPanel = transformer.transform(
                null, loader, ModelingGuideHostProfile.settingsPanelClass(), null, null, settingsFixture());
        assertNotNull(settingsPanel);
        assertContains(settingsPanel, "GuideSettingsAngleColumn");

        assertEquals(ModelingGuideNativeMethodTransformer.Outcome.TARGET_TRANSFORMED, transformer.outcome());
        assertEquals(
                java.util.Set.of(
                        profile.guideOwner(),
                        profile.snapOwner(),
                        profile.dragDeltaOwner(),
                        ModelingGuideHostProfile.settingsPanelClass()),
                transformer.transformedOwners());
    }

    @Test
    void guideDrawBypassesBridgeWhenNoAngleOverridesExistAndRoutesWhenActive() throws Exception {
        final ModelingGuideHostProfile profile =
                ModelingGuideHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final RuntimeModelingGuideState state = RuntimeModelingGuideState.shared();
        state.resetSession();
        final InMemoryClassLoader hostLoader =
                new InMemoryClassLoader(getClass().getClassLoader());
        final String vectorClass = "com/live2d/graphics3d/type/GVector2";
        final String colorClass = "com/live2d/type/CColor";
        hostLoader.register(vectorClass, simpleClass(vectorClass));
        hostLoader.register(colorClass, simpleClass(colorClass));
        hostLoader.register(
                "com/live2d/cubism/doc/modeling/CModelingDocument",
                simpleClass("com/live2d/cubism/doc/modeling/CModelingDocument"));
        hostLoader.register("com/live2d/cubism/doc/model/CModel", simpleClass("com/live2d/cubism/doc/model/CModel"));
        hostLoader.register(
                "com/live2d/cubism/pack/CECompletePack", simpleClass("com/live2d/cubism/pack/CECompletePack"));
        hostLoader.register(profile.guideModelingClass(), simpleClass(profile.guideModelingClass()));
        hostLoader.register(
                profile.drawerClass(),
                countingDrawerFixture(profile.drawerClass(), profile.drawLineMethod(), profile.drawLineDescriptor()));

        final byte[] rawOwner = executableGuideOwnerFixture(profile, vectorClass, colorClass);
        final ModelingGuideNativeMethodTransformer transformer =
                new ModelingGuideNativeMethodTransformer(profile, hostLoader, null, ignored -> {});
        final byte[] transformedOwner =
                transformer.transform(null, hostLoader, profile.guideOwner(), null, null, rawOwner);
        assertNotNull(transformedOwner);
        hostLoader.register(profile.guideOwner(), transformedOwner);

        final Class<?> ownerClass = hostLoader.loadClass(profile.guideOwner().replace('/', '.'));
        final Class<?> drawerClass = hostLoader.loadClass(profile.drawerClass().replace('/', '.'));
        final Class<?> guideClass =
                hostLoader.loadClass(profile.guideModelingClass().replace('/', '.'));
        final Object owner = ownerClass.getDeclaredConstructor().newInstance();
        final Object drawer = drawerClass.getDeclaredConstructor().newInstance();
        final Object guide = guideClass.getDeclaredConstructor().newInstance();
        final Method drawMethod = ownerClass.getDeclaredMethod(
                profile.guideDrawMethod(), ownerClass, drawerClass, guideClass, boolean.class);
        drawMethod.setAccessible(true);

        try {
            NativeModelingGuideBridge.install(profile, state);

            // Zero overrides: bytecode jumps directly to native drawLine without entering guideLineDraw.
            drawMethod.invoke(null, owner, drawer, guide, Boolean.FALSE);
            assertEquals(2, drawerClass.getField("drawCount").getInt(null));
            assertEquals(0, ownerClass.getField("viewLookups").getInt(owner));

            // Active override: bytecode enters guideLineDraw, which queries owner view and invokes drawLine via handle.
            state.storeAngle("other-model", "g1", 30.0f);
            drawMethod.invoke(null, owner, drawer, guide, Boolean.FALSE);
            assertEquals(4, drawerClass.getField("drawCount").getInt(null));
            assertEquals(2, ownerClass.getField("viewLookups").getInt(owner));

            // Clearing overrides restores the zero-override native fast path.
            state.clearAngleOverrides();
            drawMethod.invoke(null, owner, drawer, guide, Boolean.FALSE);
            assertEquals(6, drawerClass.getField("drawCount").getInt(null));
            assertEquals(2, ownerClass.getField("viewLookups").getInt(owner));
        } finally {
            NativeModelingGuideBridge.uninstall();
        }
    }

    @Test
    void rejectsAnUnreviewedMethodShapeWithoutPartialTransformation() {
        final ModelingGuideHostProfile profile =
                ModelingGuideHostProfile.forReviewedVersion("5.3.05").orElseThrow();
        final ClassLoader loader = getClass().getClassLoader();
        final ModelingGuideNativeMethodTransformer transformer =
                new ModelingGuideNativeMethodTransformer(profile, loader, null, ignored -> {});
        assertNull(
                transformer.transform(null, loader, profile.snapOwner(), null, null, emptyClass(profile.snapOwner())));
        assertEquals(ModelingGuideNativeMethodTransformer.Outcome.METHOD_SHAPE_MISMATCH, transformer.outcome());
        assertTrue(transformer.transformedOwners().isEmpty());
    }

    private static byte[] guideOwnerFixture(final ModelingGuideHostProfile profile) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(
                Opcodes.V1_8,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                profile.guideOwner(),
                null,
                "java/lang/Object",
                null);
        final String contextDescriptor = profile.contextAttachDescriptor();
        final MethodVisitor attach =
                writer.visitMethod(Opcodes.ACC_PUBLIC, profile.contextAttachMethod(), contextDescriptor, null, null);
        attach.visitCode();
        attach.visitInsn(Opcodes.RETURN);
        attach.visitMaxs(0, 0);
        attach.visitEnd();

        final MethodVisitor pass =
                writer.visitMethod(Opcodes.ACC_PRIVATE, profile.guidePassMethod(), "()V", null, null);
        pass.visitCode();
        pass.visitInsn(Opcodes.RETURN);
        pass.visitMaxs(0, 0);
        pass.visitEnd();

        final MethodVisitor draw = writer.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                profile.guideDrawMethod(),
                profile.guideDrawDescriptor(),
                null,
                null);
        draw.visitCode();
        emitDrawCall(draw, profile);
        emitDrawCall(draw, profile);
        draw.visitInsn(Opcodes.RETURN);
        draw.visitMaxs(0, 0);
        draw.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void emitDrawCall(final MethodVisitor visitor, final ModelingGuideHostProfile profile) {
        visitor.visitVarInsn(Opcodes.ALOAD, 1);
        visitor.visitInsn(Opcodes.ACONST_NULL);
        visitor.visitInsn(Opcodes.ACONST_NULL);
        visitor.visitInsn(Opcodes.ACONST_NULL);
        visitor.visitInsn(Opcodes.FCONST_0);
        visitor.visitInsn(Opcodes.FCONST_0);
        visitor.visitInsn(Opcodes.ICONST_0);
        visitor.visitInsn(Opcodes.ACONST_NULL);
        visitor.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                profile.drawerClass(),
                profile.drawLineMethod(),
                profile.drawLineDescriptor(),
                false);
    }

    private static byte[] snapFixture(final ModelingGuideHostProfile profile) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, profile.snapOwner(), null, "java/lang/Object", null);
        final MethodVisitor visitor =
                writer.visitMethod(Opcodes.ACC_PUBLIC, profile.snapMethod(), profile.snapDescriptor(), null, null);
        visitor.visitCode();
        visitor.visitInsn(Opcodes.RETURN);
        visitor.visitMaxs(0, 0);
        visitor.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] dragFixture(final ModelingGuideHostProfile profile) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, profile.dragDeltaOwner(), null, "java/lang/Object", null);
        final MethodVisitor visitor = writer.visitMethod(
                Opcodes.ACC_PUBLIC, profile.dragDeltaMethod(), profile.dragDeltaDescriptor(), null, null);
        visitor.visitCode();
        visitor.visitInsn(Opcodes.ACONST_NULL);
        visitor.visitInsn(Opcodes.ARETURN);
        visitor.visitMaxs(0, 0);
        visitor.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] settingsFixture() {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(
                Opcodes.V1_8,
                Opcodes.ACC_PUBLIC,
                ModelingGuideHostProfile.settingsPanelClass(),
                null,
                "java/lang/Object",
                null);
        final MethodVisitor visitor = writer.visitMethod(
                Opcodes.ACC_PRIVATE, ModelingGuideHostProfile.settingsRebuildMethod(), "()V", null, null);
        visitor.visitCode();
        visitor.visitInsn(Opcodes.RETURN);
        visitor.visitMaxs(0, 0);
        visitor.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] emptyClass(final String internalName) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void assertContains(final byte[] bytes, final String marker) {
        assertTrue(new String(bytes, StandardCharsets.ISO_8859_1).contains(marker), marker);
    }

    private static byte[] simpleClass(final String internalName) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        final MethodVisitor init = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] countingDrawerFixture(
            final String internalName, final String drawMethod, final String drawDescriptor) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V1_8, Opcodes.ACC_PUBLIC, internalName, null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "drawCount", "I", null, null)
                .visitEnd();
        final MethodVisitor init = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor draw =
                writer.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, drawMethod, drawDescriptor, null, null);
        draw.visitCode();
        draw.visitFieldInsn(Opcodes.GETSTATIC, internalName, "drawCount", "I");
        draw.visitInsn(Opcodes.ICONST_1);
        draw.visitInsn(Opcodes.IADD);
        draw.visitFieldInsn(Opcodes.PUTSTATIC, internalName, "drawCount", "I");
        draw.visitInsn(Opcodes.RETURN);
        draw.visitMaxs(0, 0);
        draw.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] executableGuideOwnerFixture(
            final ModelingGuideHostProfile profile, final String vectorClass, final String colorClass) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS | ClassWriter.COMPUTE_FRAMES);
        writer.visit(
                Opcodes.V1_8,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                profile.guideOwner(),
                null,
                "java/lang/Object",
                null);
        writer.visitField(Opcodes.ACC_PUBLIC, "viewLookups", "I", null, null).visitEnd();

        final MethodVisitor init = writer.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        // Owner view getter a()Ljava/lang/Object; increments viewLookups and returns null so guideLineDraw falls back.
        final MethodVisitor viewGetter =
                writer.visitMethod(Opcodes.ACC_PUBLIC, "a", "()Ljava/lang/Object;", null, null);
        viewGetter.visitCode();
        viewGetter.visitVarInsn(Opcodes.ALOAD, 0);
        viewGetter.visitInsn(Opcodes.DUP);
        viewGetter.visitFieldInsn(Opcodes.GETFIELD, profile.guideOwner(), "viewLookups", "I");
        viewGetter.visitInsn(Opcodes.ICONST_1);
        viewGetter.visitInsn(Opcodes.IADD);
        viewGetter.visitFieldInsn(Opcodes.PUTFIELD, profile.guideOwner(), "viewLookups", "I");
        viewGetter.visitInsn(Opcodes.ACONST_NULL);
        viewGetter.visitInsn(Opcodes.ARETURN);
        viewGetter.visitMaxs(0, 0);
        viewGetter.visitEnd();

        final MethodVisitor attach = writer.visitMethod(
                Opcodes.ACC_PUBLIC, profile.contextAttachMethod(), profile.contextAttachDescriptor(), null, null);
        attach.visitCode();
        attach.visitInsn(Opcodes.RETURN);
        attach.visitMaxs(0, 0);
        attach.visitEnd();

        final MethodVisitor pass =
                writer.visitMethod(Opcodes.ACC_PRIVATE, profile.guidePassMethod(), "()V", null, null);
        pass.visitCode();
        pass.visitInsn(Opcodes.RETURN);
        pass.visitMaxs(0, 0);
        pass.visitEnd();

        final MethodVisitor draw = writer.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                profile.guideDrawMethod(),
                profile.guideDrawDescriptor(),
                null,
                null);
        draw.visitCode();
        emitExecutableDrawCall(draw, profile, vectorClass, colorClass);
        emitExecutableDrawCall(draw, profile, vectorClass, colorClass);
        draw.visitInsn(Opcodes.RETURN);
        draw.visitMaxs(0, 0);
        draw.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void emitExecutableDrawCall(
            final MethodVisitor visitor,
            final ModelingGuideHostProfile profile,
            final String vectorClass,
            final String colorClass) {
        visitor.visitVarInsn(Opcodes.ALOAD, 1);
        visitor.visitTypeInsn(Opcodes.NEW, vectorClass);
        visitor.visitInsn(Opcodes.DUP);
        visitor.visitMethodInsn(Opcodes.INVOKESPECIAL, vectorClass, "<init>", "()V", false);
        visitor.visitTypeInsn(Opcodes.NEW, vectorClass);
        visitor.visitInsn(Opcodes.DUP);
        visitor.visitMethodInsn(Opcodes.INVOKESPECIAL, vectorClass, "<init>", "()V", false);
        visitor.visitTypeInsn(Opcodes.NEW, colorClass);
        visitor.visitInsn(Opcodes.DUP);
        visitor.visitMethodInsn(Opcodes.INVOKESPECIAL, colorClass, "<init>", "()V", false);
        visitor.visitInsn(Opcodes.FCONST_1);
        visitor.visitInsn(Opcodes.FCONST_0);
        visitor.visitInsn(Opcodes.ICONST_0);
        visitor.visitInsn(Opcodes.ACONST_NULL);
        visitor.visitMethodInsn(
                Opcodes.INVOKESTATIC,
                profile.drawerClass(),
                profile.drawLineMethod(),
                profile.drawLineDescriptor(),
                false);
    }

    private static final class InMemoryClassLoader extends ClassLoader {
        private final Map<String, byte[]> classes = new HashMap<>();

        InMemoryClassLoader(final ClassLoader parent) {
            super(parent);
        }

        void register(final String internalName, final byte[] bytecode) {
            classes.put(internalName.replace('/', '.'), bytecode);
        }

        @Override
        protected Class<?> loadClass(final String name, final boolean resolve) throws ClassNotFoundException {
            synchronized (getClassLoadingLock(name)) {
                Class<?> loaded = findLoadedClass(name);
                if (loaded == null && classes.containsKey(name)) {
                    final byte[] bytes = classes.get(name);
                    loaded = defineClass(name, bytes, 0, bytes.length);
                }
                if (loaded == null) {
                    return super.loadClass(name, resolve);
                }
                if (resolve) {
                    resolveClass(loaded);
                }
                return loaded;
            }
        }
    }
}
