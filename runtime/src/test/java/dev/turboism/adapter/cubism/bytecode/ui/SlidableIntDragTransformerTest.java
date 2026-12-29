package dev.turboism.adapter.cubism.bytecode.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.event.MouseMotionListener;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import javax.swing.JLabel;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Label;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies {@link SlidableIntDragTransformer} against synthetic slidable drag behavior and
 * reviewed Cubism host archives.
 */
final class SlidableIntDragTransformerTest {

    private static final String BASE_OWNER = "com/live2d/ui/control/a/a/b";
    private static final String BASE_DESC = "L" + BASE_OWNER + ";";
    private static final String INT_OWNER = "com/live2d/ui/control/a/a/k";
    private static final String FLOAT_OWNER = "com/live2d/ui/control/a/a/e";
    private static final String LISTENER_OWNER = "com/live2d/ui/control/a/a/h";
    private static final String LEGACY_LISTENER_OWNER = "com/live2d/ui/control/a/a/g";
    private static final String LEGACY_INT_OWNER = "com/live2d/ui/control/a/a/j";
    private static final String MOUSE_EVENT_OWNER = "java/awt/event/MouseEvent";
    private static final String MOUSE_EVENT_DESC = "L" + MOUSE_EVENT_OWNER + ";";
    private static final String MOUSE_MOTION_OWNER = "java/awt/event/MouseMotionListener";
    private static final String JLABEL_OWNER = "javax/swing/JLabel";
    private static final String JLABEL_DESC = "L" + JLABEL_OWNER + ";";
    private static final int WARP_MOUSE_SPEED = 13;
    private static final int INITIAL_X = 10;
    private static final int DRAG_STEPS_39_PX = 39;

    @Test
    void integerFieldPreservesSubStepPixelsAndStepsEveryMouseSpeedPixels() throws Exception {
        final byte[] baseBytes = generateSyntheticBaseClass();
        final byte[] intBytes = generateSyntheticSubclass(INT_OWNER);
        final byte[] floatBytes = generateSyntheticSubclass(FLOAT_OWNER);
        final byte[] rawListenerBytes = generateSyntheticListenerClass();

        final SyntheticHostLoader untransformedLoader =
                new SyntheticHostLoader(baseBytes, intBytes, floatBytes, rawListenerBytes);
        final Object rawIntField = instantiateField(untransformedLoader, INT_OWNER, WARP_MOUSE_SPEED);
        final MouseMotionListener rawListener = instantiateListener(untransformedLoader, rawIntField);
        dragByOnePixelSteps(rawListener, INITIAL_X, DRAG_STEPS_39_PX, 1);
        // Without the fix, cycle 1 fires +1 at 13px, then every 12-event cycle truncates 12/13 to 0 and resets base.
        assertEquals(1, readIntSum(rawIntField));

        final SyntheticHostLoader probeLoader =
                new SyntheticHostLoader(baseBytes, intBytes, floatBytes, rawListenerBytes);
        final SlidableIntDragTransformer transformer =
                new SlidableIntDragTransformer(LISTENER_OWNER, INT_OWNER, probeLoader);
        final byte[] transformedListenerBytes =
                transformer.transform(null, probeLoader, LISTENER_OWNER, null, null, rawListenerBytes);
        assertNotNull(transformedListenerBytes);
        assertNull(transformer.failure());
        assertEquals(1, transformer.guardSites());
        assertEquals(1, transformer.repaintSites());

        final SyntheticHostLoader fixedLoader =
                new SyntheticHostLoader(baseBytes, intBytes, floatBytes, transformedListenerBytes);
        final Object fixedIntField = instantiateField(fixedLoader, INT_OWNER, WARP_MOUSE_SPEED);
        final TrackingLabel label = new TrackingLabel();
        setLabel(fixedIntField, label);
        final MouseMotionListener fixedListener = instantiateListener(fixedLoader, fixedIntField);

        dragByOnePixelSteps(fixedListener, INITIAL_X, DRAG_STEPS_39_PX, 1);
        assertEquals(3, readIntSum(fixedIntField));
        assertEquals(0, readZeroDeltaCount(fixedIntField));
        assertEquals(3, label.paintImmediatelyCalls);

        // Negative 1px drag steps accumulate cleanly too.
        resetDragState(fixedIntField, INITIAL_X + DRAG_STEPS_39_PX);
        dragByOnePixelSteps(fixedListener, INITIAL_X + DRAG_STEPS_39_PX, WARP_MOUSE_SPEED * 2, -1);
        assertEquals(1, readIntSum(fixedIntField));
        assertEquals(0, readZeroDeltaCount(fixedIntField));
        assertEquals(5, label.paintImmediatelyCalls);

        // Float slidable fields are unaffected and still receive fractional sub-integer deltas.
        final Object floatField = instantiateField(fixedLoader, FLOAT_OWNER, WARP_MOUSE_SPEED);
        final MouseMotionListener floatListener = instantiateListener(fixedLoader, floatField);
        dragByOnePixelSteps(floatListener, INITIAL_X, 12, 1);
        dragByOnePixelSteps(floatListener, INITIAL_X + 12, 1, 1);
        assertTrue(readFloatSum(floatField) > 0.9f);
    }

    @Test
    void rejectsUnsupportedListenerOwnerFailClosed() {
        final ClassLoader loader = getClass().getClassLoader();
        final SlidableIntDragTransformer mismatched =
                new SlidableIntDragTransformer("fixture/WrongListener", INT_OWNER, loader);
        assertNull(mismatched.transform(
                null, loader, "fixture/WrongListener", null, null, generateSyntheticListenerClass()));
        assertNotNull(mismatched.failure());
    }

    @Test
    @ReviewedCubismArtifactTest
    void transformsEveryReviewedCubismArtifactCleanly() throws Exception {
        final String refRootEnv = System.getenv("TURBOISM_CUBISM_REF_ROOT");
        Assumptions.assumeTrue(
                refRootEnv != null && !refRootEnv.isBlank() && Files.isDirectory(Path.of(refRootEnv)),
                "TURBOISM_CUBISM_REF_ROOT not configured");

        final List<Path> jars = new ArrayList<>();
        try (Stream<Path> dirs = Files.list(Path.of(refRootEnv))) {
            dirs.filter(Files::isDirectory).sorted().forEach(dir -> {
                final Path jar = dir.resolve("Live2D_Cubism.jar");
                if (Files.isRegularFile(jar)) {
                    jars.add(jar);
                }
            });
        }
        Assumptions.assumeFalse(jars.isEmpty(), "No Live2D_Cubism.jar archives found under TURBOISM_CUBISM_REF_ROOT");

        for (final Path jarPath : jars) {
            try (JarFile jar = new JarFile(jarPath.toFile());
                    URLClassLoader hostLoader = new URLClassLoader(
                            new URL[] {jarPath.toUri().toURL()}, getClass().getClassLoader())) {
                final JarEntry hEntry = jar.getJarEntry(LISTENER_OWNER + ".class");
                final boolean usesModern = hEntry != null && implementsMouseMotion(jar, hEntry);
                final String listenerOwner = usesModern ? LISTENER_OWNER : LEGACY_LISTENER_OWNER;
                final String intOwner = usesModern ? INT_OWNER : LEGACY_INT_OWNER;
                final JarEntry listenerEntry = jar.getJarEntry(listenerOwner + ".class");
                assertNotNull(listenerEntry, "Missing listener entry in " + jarPath);
                final byte[] originalBytes;
                try (InputStream in = jar.getInputStream(listenerEntry)) {
                    originalBytes = in.readAllBytes();
                }

                final SlidableIntDragTransformer transformer =
                        new SlidableIntDragTransformer(listenerOwner, intOwner, hostLoader);
                final byte[] transformed =
                        transformer.transform(null, hostLoader, listenerOwner, null, null, originalBytes);
                assertNotNull(transformed, "Transform rejected for " + jarPath + ": " + transformer.failure());
                assertNull(transformer.failure(), "Unexpected failure for " + jarPath);
                assertEquals(1, transformer.guardSites(), "Guard site mismatch for " + jarPath);
                assertEquals(1, transformer.repaintSites(), "Repaint site mismatch for " + jarPath);
                // Ensure the rewritten classfile parses cleanly with valid frames.
                new ClassReader(transformed).accept(new ClassWriter(0), ClassReader.EXPAND_FRAMES);
            }
        }
    }

    private static boolean implementsMouseMotion(final JarFile jar, final JarEntry entry) throws IOException {
        try (InputStream in = jar.getInputStream(entry)) {
            final ClassReader reader = new ClassReader(in.readAllBytes());
            for (final String iface : reader.getInterfaces()) {
                if (MOUSE_MOTION_OWNER.equals(iface)) {
                    return true;
                }
            }
            return false;
        }
    }

    private static void dragByOnePixelSteps(
            final MouseMotionListener listener, final int startX, final int steps, final int direction) {
        final JLabel source = new JLabel();
        for (int i = 1; i <= steps; i++) {
            final int x = startX + i * direction;
            final MouseEvent event =
                    new MouseEvent(source, MouseEvent.MOUSE_DRAGGED, i, 0, x, 5, 0, false, MouseEvent.BUTTON1);
            listener.mouseDragged(event);
        }
    }

    private static Object instantiateField(final ClassLoader loader, final String owner, final int mouseSpeed)
            throws Exception {
        final Class<?> cls = loader.loadClass(owner.replace('/', '.'));
        final Object instance = cls.getDeclaredConstructor().newInstance();
        cls.getField("mouseSpeed").setInt(instance, mouseSpeed);
        cls.getField("baselineX").setInt(instance, INITIAL_X);
        cls.getField("lastX").setInt(instance, INITIAL_X);
        cls.getField("dragCount").setInt(instance, 0);
        return instance;
    }

    private static MouseMotionListener instantiateListener(final ClassLoader loader, final Object field)
            throws Exception {
        final Class<?> listenerCls = loader.loadClass(LISTENER_OWNER.replace('/', '.'));
        final Class<?> baseCls = loader.loadClass(BASE_OWNER.replace('/', '.'));
        return (MouseMotionListener) listenerCls.getDeclaredConstructor(baseCls).newInstance(field);
    }

    private static void resetDragState(final Object field, final int x) throws Exception {
        field.getClass().getField("baselineX").setInt(field, x);
        field.getClass().getField("lastX").setInt(field, x);
        field.getClass().getField("dragCount").setInt(field, 0);
    }

    private static void setLabel(final Object field, final JLabel label) throws Exception {
        field.getClass().getField("label").set(field, label);
    }

    private static int readIntSum(final Object field) throws Exception {
        return field.getClass().getField("intSum").getInt(field);
    }

    private static int readZeroDeltaCount(final Object field) throws Exception {
        return field.getClass().getField("zeroDeltaCount").getInt(field);
    }

    private static float readFloatSum(final Object field) throws Exception {
        return field.getClass().getField("floatSum").getFloat(field);
    }

    private static byte[] generateSyntheticBaseClass() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, BASE_OWNER, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PUBLIC, "mouseSpeed", "I", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "dragCount", "I", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "baselineX", "I", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "lastX", "I", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "intSum", "I", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "zeroDeltaCount", "I", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "floatSum", "F", null, null).visitEnd();
        cw.visitField(Opcodes.ACC_PUBLIC, "label", JLABEL_DESC, null, null).visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        // n()F -> 1.0f
        emitFloatConstMethod(cw, "n", 1.0f);
        // u()F -> 1.0f
        emitFloatConstMethod(cw, "u", 1.0f);
        // q()I -> baselineX
        emitIntGetter(cw, "q", "baselineX");
        // a(I)V -> baselineX = arg
        emitIntSetter(cw, "a", "baselineX");
        // s()I -> dragCount
        emitIntGetter(cw, "s", "dragCount");
        // c(I)V -> dragCount = arg
        emitIntSetter(cw, "c", "dragCount");
        // t()I -> mouseSpeed
        emitIntGetter(cw, "t", "mouseSpeed");

        // o()Ljavax/swing/JLabel; -> label
        final MethodVisitor o = cw.visitMethod(Opcodes.ACC_PUBLIC, "o", "()" + JLABEL_DESC, null, null);
        o.visitCode();
        o.visitVarInsn(Opcodes.ALOAD, 0);
        o.visitFieldInsn(Opcodes.GETFIELD, BASE_OWNER, "label", JLABEL_DESC);
        o.visitInsn(Opcodes.ARETURN);
        o.visitMaxs(0, 0);
        o.visitEnd();

        // d(F)F -> returns arg unchanged
        final MethodVisitor d = cw.visitMethod(Opcodes.ACC_PUBLIC, "d", "(F)F", null, null);
        d.visitCode();
        d.visitVarInsn(Opcodes.FLOAD, 1);
        d.visitInsn(Opcodes.FRETURN);
        d.visitMaxs(0, 0);
        d.visitEnd();

        // static a(b)I -> b.lastX
        final MethodVisitor getLastX =
                cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "a", "(" + BASE_DESC + ")I", null, null);
        getLastX.visitCode();
        getLastX.visitVarInsn(Opcodes.ALOAD, 0);
        getLastX.visitFieldInsn(Opcodes.GETFIELD, BASE_OWNER, "lastX", "I");
        getLastX.visitInsn(Opcodes.IRETURN);
        getLastX.visitMaxs(0, 0);
        getLastX.visitEnd();

        // static a(b, I)V -> b.lastX = arg
        final MethodVisitor setLastX =
                cw.visitMethod(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, "a", "(" + BASE_DESC + "I)V", null, null);
        setLastX.visitCode();
        setLastX.visitVarInsn(Opcodes.ALOAD, 0);
        setLastX.visitVarInsn(Opcodes.ILOAD, 1);
        setLastX.visitFieldInsn(Opcodes.PUTFIELD, BASE_OWNER, "lastX", "I");
        setLastX.visitInsn(Opcodes.RETURN);
        setLastX.visitMaxs(0, 0);
        setLastX.visitEnd();

        // a(FZZ)V -> accumulates floatSum and (int) delta into intSum, counting zero-int deltas
        final MethodVisitor fire = cw.visitMethod(Opcodes.ACC_PUBLIC, "a", "(FZZ)V", null, null);
        fire.visitCode();
        fire.visitVarInsn(Opcodes.ALOAD, 0);
        fire.visitVarInsn(Opcodes.ALOAD, 0);
        fire.visitFieldInsn(Opcodes.GETFIELD, BASE_OWNER, "floatSum", "F");
        fire.visitVarInsn(Opcodes.FLOAD, 1);
        fire.visitInsn(Opcodes.FADD);
        fire.visitFieldInsn(Opcodes.PUTFIELD, BASE_OWNER, "floatSum", "F");
        fire.visitVarInsn(Opcodes.FLOAD, 1);
        fire.visitInsn(Opcodes.F2I);
        fire.visitVarInsn(Opcodes.ISTORE, 4);
        final Label nonZero = new Label();
        fire.visitVarInsn(Opcodes.ILOAD, 4);
        fire.visitJumpInsn(Opcodes.IFNE, nonZero);
        fire.visitVarInsn(Opcodes.ALOAD, 0);
        fire.visitVarInsn(Opcodes.ALOAD, 0);
        fire.visitFieldInsn(Opcodes.GETFIELD, BASE_OWNER, "zeroDeltaCount", "I");
        fire.visitInsn(Opcodes.ICONST_1);
        fire.visitInsn(Opcodes.IADD);
        fire.visitFieldInsn(Opcodes.PUTFIELD, BASE_OWNER, "zeroDeltaCount", "I");
        fire.visitLabel(nonZero);
        fire.visitVarInsn(Opcodes.ALOAD, 0);
        fire.visitVarInsn(Opcodes.ALOAD, 0);
        fire.visitFieldInsn(Opcodes.GETFIELD, BASE_OWNER, "intSum", "I");
        fire.visitVarInsn(Opcodes.ILOAD, 4);
        fire.visitInsn(Opcodes.IADD);
        fire.visitFieldInsn(Opcodes.PUTFIELD, BASE_OWNER, "intSum", "I");
        fire.visitInsn(Opcodes.RETURN);
        fire.visitMaxs(0, 0);
        fire.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] generateSyntheticSubclass(final String owner) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, BASE_OWNER, null);
        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, BASE_OWNER, "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();
        cw.visitEnd();
        return cw.toByteArray();
    }

    private static byte[] generateSyntheticListenerClass() {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        cw.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                LISTENER_OWNER,
                null,
                "java/lang/Object",
                new String[] {MOUSE_MOTION_OWNER});
        cw.visitField(Opcodes.ACC_FINAL, "a", BASE_DESC, null, null).visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "(" + BASE_DESC + ")V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitVarInsn(Opcodes.ALOAD, 1);
        init.visitFieldInsn(Opcodes.PUTFIELD, LISTENER_OWNER, "a", BASE_DESC);
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(0, 0);
        init.visitEnd();

        final MethodVisitor moved =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "mouseMoved", "(" + MOUSE_EVENT_DESC + ")V", null, null);
        moved.visitCode();
        moved.visitInsn(Opcodes.RETURN);
        moved.visitMaxs(0, 0);
        moved.visitEnd();

        // Mirrors Cubism's exact mouseDragged flow: count to t(), reset to 1, compute delta, call d(F)F -> fstore 6,
        // call a(FZZ)V, then reset baselineX and lastX to x.
        final MethodVisitor dragged =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "mouseDragged", "(" + MOUSE_EVENT_DESC + ")V", null, null);
        dragged.visitCode();
        dragged.visitVarInsn(Opcodes.ALOAD, 1);
        dragged.visitMethodInsn(Opcodes.INVOKEVIRTUAL, MOUSE_EVENT_OWNER, "getX", "()I", false);
        dragged.visitVarInsn(Opcodes.ISTORE, 2);

        final Label xChanged = new Label();
        dragged.visitVarInsn(Opcodes.ALOAD, 0);
        dragged.visitFieldInsn(Opcodes.GETFIELD, LISTENER_OWNER, "a", BASE_DESC);
        dragged.visitMethodInsn(Opcodes.INVOKESTATIC, BASE_OWNER, "a", "(" + BASE_DESC + ")I", false);
        dragged.visitVarInsn(Opcodes.ILOAD, 2);
        dragged.visitJumpInsn(Opcodes.IF_ICMPNE, xChanged);
        dragged.visitInsn(Opcodes.RETURN);
        dragged.visitLabel(xChanged);

        dragged.visitVarInsn(Opcodes.ALOAD, 0);
        dragged.visitFieldInsn(Opcodes.GETFIELD, LISTENER_OWNER, "a", BASE_DESC);
        dragged.visitVarInsn(Opcodes.ILOAD, 2);
        dragged.visitMethodInsn(Opcodes.INVOKESTATIC, BASE_OWNER, "a", "(" + BASE_DESC + "I)V", false);

        dragged.visitVarInsn(Opcodes.ALOAD, 0);
        dragged.visitFieldInsn(Opcodes.GETFIELD, LISTENER_OWNER, "a", BASE_DESC);
        dragged.visitInsn(Opcodes.DUP);
        dragged.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BASE_OWNER, "s", "()I", false);
        dragged.visitInsn(Opcodes.ICONST_1);
        dragged.visitInsn(Opcodes.IADD);
        dragged.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BASE_OWNER, "c", "(I)V", false);

        final Label ready = new Label();
        dragged.visitVarInsn(Opcodes.ALOAD, 0);
        dragged.visitFieldInsn(Opcodes.GETFIELD, LISTENER_OWNER, "a", BASE_DESC);
        dragged.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BASE_OWNER, "s", "()I", false);
        dragged.visitVarInsn(Opcodes.ALOAD, 0);
        dragged.visitFieldInsn(Opcodes.GETFIELD, LISTENER_OWNER, "a", BASE_DESC);
        dragged.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BASE_OWNER, "t", "()I", false);
        dragged.visitJumpInsn(Opcodes.IF_ICMPGE, ready);
        dragged.visitInsn(Opcodes.RETURN);
        dragged.visitLabel(ready);

        // Cubism resets dragCount to 1 (not 0), causing subsequent batches to hold 12 events.
        dragged.visitVarInsn(Opcodes.ALOAD, 0);
        dragged.visitFieldInsn(Opcodes.GETFIELD, LISTENER_OWNER, "a", BASE_DESC);
        dragged.visitInsn(Opcodes.ICONST_1);
        dragged.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BASE_OWNER, "c", "(I)V", false);

        dragged.visitVarInsn(Opcodes.ALOAD, 0);
        dragged.visitFieldInsn(Opcodes.GETFIELD, LISTENER_OWNER, "a", BASE_DESC);
        dragged.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BASE_OWNER, "n", "()F", false);
        dragged.visitVarInsn(Opcodes.FSTORE, 3);

        dragged.visitVarInsn(Opcodes.ILOAD, 2);
        dragged.visitVarInsn(Opcodes.ALOAD, 0);
        dragged.visitFieldInsn(Opcodes.GETFIELD, LISTENER_OWNER, "a", BASE_DESC);
        dragged.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BASE_OWNER, "q", "()I", false);
        dragged.visitInsn(Opcodes.ISUB);
        dragged.visitInsn(Opcodes.I2F);
        dragged.visitVarInsn(Opcodes.FLOAD, 3);
        dragged.visitInsn(Opcodes.FDIV);
        dragged.visitInsn(Opcodes.F2I);
        dragged.visitVarInsn(Opcodes.ISTORE, 4);

        final Label done = new Label();
        dragged.visitVarInsn(Opcodes.ILOAD, 4);
        dragged.visitJumpInsn(Opcodes.IFEQ, done);

        dragged.visitVarInsn(Opcodes.ILOAD, 4);
        dragged.visitInsn(Opcodes.I2F);
        dragged.visitVarInsn(Opcodes.ALOAD, 0);
        dragged.visitFieldInsn(Opcodes.GETFIELD, LISTENER_OWNER, "a", BASE_DESC);
        dragged.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BASE_OWNER, "u", "()F", false);
        dragged.visitInsn(Opcodes.FMUL);
        dragged.visitVarInsn(Opcodes.ALOAD, 0);
        dragged.visitFieldInsn(Opcodes.GETFIELD, LISTENER_OWNER, "a", BASE_DESC);
        dragged.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BASE_OWNER, "t", "()I", false);
        dragged.visitInsn(Opcodes.I2F);
        dragged.visitInsn(Opcodes.FDIV);
        dragged.visitVarInsn(Opcodes.FSTORE, 5);

        dragged.visitVarInsn(Opcodes.ALOAD, 0);
        dragged.visitFieldInsn(Opcodes.GETFIELD, LISTENER_OWNER, "a", BASE_DESC);
        dragged.visitVarInsn(Opcodes.FLOAD, 5);
        dragged.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BASE_OWNER, "d", "(F)F", false);
        dragged.visitVarInsn(Opcodes.FSTORE, 6);

        dragged.visitVarInsn(Opcodes.ALOAD, 0);
        dragged.visitFieldInsn(Opcodes.GETFIELD, LISTENER_OWNER, "a", BASE_DESC);
        dragged.visitVarInsn(Opcodes.FLOAD, 6);
        dragged.visitInsn(Opcodes.ICONST_1);
        dragged.visitInsn(Opcodes.ICONST_1);
        dragged.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BASE_OWNER, "a", "(FZZ)V", false);

        dragged.visitVarInsn(Opcodes.ALOAD, 0);
        dragged.visitFieldInsn(Opcodes.GETFIELD, LISTENER_OWNER, "a", BASE_DESC);
        dragged.visitVarInsn(Opcodes.ILOAD, 2);
        dragged.visitMethodInsn(Opcodes.INVOKEVIRTUAL, BASE_OWNER, "a", "(I)V", false);

        dragged.visitVarInsn(Opcodes.ALOAD, 0);
        dragged.visitFieldInsn(Opcodes.GETFIELD, LISTENER_OWNER, "a", BASE_DESC);
        dragged.visitVarInsn(Opcodes.ILOAD, 2);
        dragged.visitMethodInsn(Opcodes.INVOKESTATIC, BASE_OWNER, "a", "(" + BASE_DESC + "I)V", false);

        dragged.visitLabel(done);
        dragged.visitInsn(Opcodes.RETURN);
        dragged.visitMaxs(0, 0);
        dragged.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static void emitFloatConstMethod(final ClassWriter cw, final String name, final float value) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, name, "()F", null, null);
        mv.visitCode();
        mv.visitLdcInsn(value);
        mv.visitInsn(Opcodes.FRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitIntGetter(final ClassWriter cw, final String method, final String field) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, method, "()I", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, BASE_OWNER, field, "I");
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static void emitIntSetter(final ClassWriter cw, final String method, final String field) {
        final MethodVisitor mv = cw.visitMethod(Opcodes.ACC_PUBLIC, method, "(I)V", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitFieldInsn(Opcodes.PUTFIELD, BASE_OWNER, field, "I");
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
    }

    private static final class TrackingLabel extends JLabel {
        int paintImmediatelyCalls;

        @Override
        public boolean isShowing() {
            return true;
        }

        @Override
        public Rectangle getVisibleRect() {
            return new Rectangle(0, 0, 30, 20);
        }

        @Override
        public void paintImmediately(final Rectangle rect) {
            paintImmediatelyCalls++;
        }
    }

    private static final class SyntheticHostLoader extends ClassLoader {
        private final byte[] baseBytes;
        private final byte[] intBytes;
        private final byte[] floatBytes;
        private final byte[] listenerBytes;

        SyntheticHostLoader(
                final byte[] baseBytes, final byte[] intBytes, final byte[] floatBytes, final byte[] listenerBytes) {
            super(SlidableIntDragTransformerTest.class.getClassLoader());
            this.baseBytes = baseBytes;
            this.intBytes = intBytes;
            this.floatBytes = floatBytes;
            this.listenerBytes = listenerBytes;
        }

        @Override
        protected Class<?> findClass(final String name) throws ClassNotFoundException {
            final String internal = name.replace('.', '/');
            final byte[] bytes =
                    switch (internal) {
                        case BASE_OWNER -> baseBytes;
                        case INT_OWNER -> intBytes;
                        case FLOAT_OWNER -> floatBytes;
                        case LISTENER_OWNER -> listenerBytes;
                        default -> null;
                    };
            if (bytes == null) {
                throw new ClassNotFoundException(name);
            }
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
