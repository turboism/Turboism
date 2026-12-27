package dev.turboism.adapter.cubism.bytecode.ow;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.ow.OwPreviewCameraScaleCallbackBridge;
import dev.turboism.adapter.cubism.editor.ow.OwPreviewCameraScaleHookTarget;
import dev.turboism.core.reflect.HostSlotRegistry;
import dev.turboism.sdk.plugin.Registration;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class OwPreviewCameraScaleMethodTransformerTest {

    private static final String WIDGET_INTERNAL = "synthetic/ow/FakePreviewWidget";
    private static final String SET_METHOD = "setOnCameraScaleChanged";
    private static final String SET_DESC = "(Ljava/lang/Object;)V";

    @Test
    void weavesEntryGuardWithoutExtraLocalSlotsAndPreservesTurboismProxy() throws Exception {
        final OwPreviewCameraScaleHookTarget target = new OwPreviewCameraScaleHookTarget(
                "5.3.04", WIDGET_INTERNAL, SET_METHOD, SET_DESC, List.of(WIDGET_INTERNAL));
        final ByteArrayLoader loader = new ByteArrayLoader();
        final Path expectedJar =
                Path.of("/tmp/fake-ow-cubism.jar").toAbsolutePath().normalize();
        final ProtectionDomain domain =
                new ProtectionDomain(new CodeSource(expectedJar.toUri().toURL(), (Certificate[]) null), null);
        final OwPreviewCameraScaleMethodTransformer transformer =
                new OwPreviewCameraScaleMethodTransformer(target, loader, expectedJar);

        final byte[] original = generateSyntheticWidgetClass(false);
        final int originalMaxLocals = readMaxLocals(original, SET_METHOD, SET_DESC);

        final byte[] transformed = transformer.transform(null, loader, WIDGET_INTERNAL, null, domain, original);
        assertNotNull(transformed);
        assertEquals(1, transformer.matches());
        assertEquals(
                originalMaxLocals,
                readMaxLocals(transformed, SET_METHOD, SET_DESC),
                "entry guard must not introduce extra local scratch slots");
        final String bytesAsAscii = new String(transformed, StandardCharsets.ISO_8859_1);
        assertFalse(
                bytesAsAscii.contains("dev/turboism/"),
                "emitted OW preview callback bytecode must remain loader-neutral with zero dev/turboism/ references");
        assertTrue(
                bytesAsAscii.contains("java/util/function/BiFunction"),
                "expected loader-neutral BiFunction slot lookup in woven bytecode");

        final Class<?> widgetClass = loader.define(WIDGET_INTERNAL.replace('/', '.'), transformed);
        final Object widget = widgetClass.getDeclaredConstructor().newInstance();
        final Method setter = widgetClass.getMethod(SET_METHOD, Object.class);
        final Method getter = widgetClass.getMethod("getStoredCallback");

        final Object turboismProxy = new Object();
        final Object hostCallback1 = new Object();
        final Object hostCallback2 = new Object();
        final Object hostCallbackAfterTeardown = new Object();

        try (Registration bridgeReg = OwPreviewCameraScaleCallbackBridge.install()) {
            assertTrue(
                    HostSlotRegistry.containsKey(
                            OwPreviewCameraScaleCallbackBridge.ON_SET_CAMERA_SCALE_CHANGED_PROPERTY),
                    "bridge slot must be published while installed");
            OwPreviewCameraScaleCallbackBridge.registerProxy(widget, turboismProxy);
            try {
                setter.invoke(widget, hostCallback1);
                assertSame(turboismProxy, getter.invoke(widget), "host rebind must keep Turboism proxy active");
                assertSame(
                        hostCallback1, OwPreviewCameraScaleCallbackBridge.currentHostDelegate(widget, turboismProxy));

                setter.invoke(widget, hostCallback2);
                assertSame(turboismProxy, getter.invoke(widget));
                assertSame(
                        hostCallback2, OwPreviewCameraScaleCallbackBridge.currentHostDelegate(widget, turboismProxy));

                final Object toRestore = OwPreviewCameraScaleCallbackBridge.unregisterProxy(widget, turboismProxy);
                assertSame(hostCallback2, toRestore);
                OwPreviewCameraScaleCallbackBridge.runRestoring(widget, () -> {
                    try {
                        setter.invoke(widget, toRestore);
                    } catch (final Exception failure) {
                        throw new AssertionError(failure);
                    }
                });
                assertSame(
                        hostCallback2,
                        getter.invoke(widget),
                        "restoring after last close must reinstate host callback");
            } finally {
                OwPreviewCameraScaleCallbackBridge.unregisterProxy(widget, turboismProxy);
            }
        }
        assertFalse(
                HostSlotRegistry.containsKey(OwPreviewCameraScaleCallbackBridge.ON_SET_CAMERA_SCALE_CHANGED_PROPERTY),
                "closing bridge registration must remove the published host slot");
        setter.invoke(widget, hostCallbackAfterTeardown);
        assertSame(
                hostCallbackAfterTeardown,
                getter.invoke(widget),
                "woven setter must pass through cleanly after slot teardown");
    }

    @Test
    void failsClosedOnWrongLoaderWrongCodeSourceAndStaticMethod() throws Exception {
        final OwPreviewCameraScaleHookTarget target = new OwPreviewCameraScaleHookTarget(
                "5.3.04", WIDGET_INTERNAL, SET_METHOD, SET_DESC, List.of(WIDGET_INTERNAL));
        final ByteArrayLoader loader = new ByteArrayLoader();
        final Path expectedJar =
                Path.of("/tmp/fake-ow-cubism.jar").toAbsolutePath().normalize();
        final ProtectionDomain rightDomain =
                new ProtectionDomain(new CodeSource(expectedJar.toUri().toURL(), (Certificate[]) null), null);
        final ProtectionDomain wrongDomain = new ProtectionDomain(
                new CodeSource(Path.of("/tmp/other.jar").toUri().toURL(), (Certificate[]) null), null);
        final OwPreviewCameraScaleMethodTransformer transformer =
                new OwPreviewCameraScaleMethodTransformer(target, loader, expectedJar);

        final byte[] valid = generateSyntheticWidgetClass(false);
        assertNull(transformer.transform(null, getClass().getClassLoader(), WIDGET_INTERNAL, null, rightDomain, valid));
        assertNull(transformer.transform(null, loader, WIDGET_INTERNAL, null, wrongDomain, valid));
        assertNull(transformer.transform(
                null, loader, WIDGET_INTERNAL, null, rightDomain, generateSyntheticWidgetClass(true)));
        assertEquals(0, transformer.matches());
    }

    private static int readMaxLocals(final byte[] bytes, final String name, final String desc) {
        final int[] maxLocals = {-1};
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String methodName,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if (name.equals(methodName) && desc.equals(descriptor)) {
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitMaxs(final int maxStack, final int locals) {
                                            maxLocals[0] = locals;
                                        }
                                    };
                                }
                                return null;
                            }
                        },
                        0);
        if (maxLocals[0] < 0) {
            throw new AssertionError("method not found: " + name + desc);
        }
        return maxLocals[0];
    }

    private static byte[] generateSyntheticWidgetClass(final boolean staticSetter) {
        final ClassWriter cw = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        cw.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, WIDGET_INTERNAL, null, "java/lang/Object", null);
        cw.visitField(Opcodes.ACC_PRIVATE, "stored", "Ljava/lang/Object;", null, null)
                .visitEnd();

        final MethodVisitor init = cw.visitMethod(Opcodes.ACC_PUBLIC, "<init>", "()V", null, null);
        init.visitCode();
        init.visitVarInsn(Opcodes.ALOAD, 0);
        init.visitMethodInsn(Opcodes.INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        init.visitInsn(Opcodes.RETURN);
        init.visitMaxs(1, 1);
        init.visitEnd();

        final int access = staticSetter ? (Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC) : Opcodes.ACC_PUBLIC;
        final MethodVisitor setter = cw.visitMethod(access, SET_METHOD, SET_DESC, null, null);
        setter.visitCode();
        if (!staticSetter) {
            setter.visitVarInsn(Opcodes.ALOAD, 0);
            setter.visitVarInsn(Opcodes.ALOAD, 1);
            setter.visitFieldInsn(Opcodes.PUTFIELD, WIDGET_INTERNAL, "stored", "Ljava/lang/Object;");
        }
        setter.visitInsn(Opcodes.RETURN);
        setter.visitMaxs(2, 2);
        setter.visitEnd();

        final MethodVisitor getter =
                cw.visitMethod(Opcodes.ACC_PUBLIC, "getStoredCallback", "()Ljava/lang/Object;", null, null);
        getter.visitCode();
        getter.visitVarInsn(Opcodes.ALOAD, 0);
        getter.visitFieldInsn(Opcodes.GETFIELD, WIDGET_INTERNAL, "stored", "Ljava/lang/Object;");
        getter.visitInsn(Opcodes.ARETURN);
        getter.visitMaxs(1, 1);
        getter.visitEnd();

        cw.visitEnd();
        return cw.toByteArray();
    }

    private static final class ByteArrayLoader extends ClassLoader {
        ByteArrayLoader() {
            super(OwPreviewCameraScaleMethodTransformerTest.class.getClassLoader());
        }

        Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name, bytes, 0, bytes.length);
        }
    }
}
