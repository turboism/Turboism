package dev.turboism.adapter.cubism.bytecode.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.bytecode.AdapterBytecode;
import dev.turboism.adapter.ui.OffCanvasBackgroundHostAccess;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies {@link HostDefaultsReadyMethodTransformer} fail-closed behavior and static bytecode
 * contracts across every reviewed Cubism Editor JAR.
 */
final class HostDefaultsReadyMethodTransformerTest {

    private static final String NOTIFY_OWNER = "dev/turboism/ui/appearance/SwingFlatLafHostOperations";
    private static final String NOTIFY_METHOD = "notifyHostDefaultsReady";
    private static final String NOTIFY_DESCRIPTOR = "()V";

    @Test
    void failsClosedForWrongLoaderNonStaticOrMissingMethod() {
        final OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget target =
                new OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget("example/Theme", "setup", "()Z");
        final ClassLoader expectedLoader = new ClassLoader(getClass().getClassLoader()) {};
        final ClassLoader otherLoader = new ClassLoader(getClass().getClassLoader()) {};
        final HostDefaultsReadyMethodTransformer transformer =
                new HostDefaultsReadyMethodTransformer(List.of(target), expectedLoader, null);

        final byte[] nonStaticBytes = generateMethod(target.ownerInternalName(), "setup", "()Z", Opcodes.ACC_PUBLIC);
        assertNull(transformer.transform(null, expectedLoader, target.ownerInternalName(), null, null, nonStaticBytes));

        final byte[] staticBytes =
                generateMethod(target.ownerInternalName(), "setup", "()Z", Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC);
        assertNull(transformer.transform(null, otherLoader, target.ownerInternalName(), null, null, staticBytes));
        assertNull(transformer.transform(null, expectedLoader, "example/Other", null, null, staticBytes));

        final byte[] woven =
                transformer.transform(null, expectedLoader, target.ownerInternalName(), null, null, staticBytes);
        assertNotNull(woven);
        assertTrue(invokesNotifyHostDefaultsReady(woven));
        assertEquals(1, transformer.matches());
    }

    @Test
    @ReviewedCubismArtifactTest
    void confirmsStaticSetupSignatureAndWeavingAcrossAllReviewedCubismJars() throws Exception {
        final String refRootEnv =
                System.getProperty("turboism.cubismRefRoot", System.getenv("TURBOISM_CUBISM_REF_ROOT"));
        Assumptions.assumeTrue(
                refRootEnv != null && !refRootEnv.isBlank() && Files.isDirectory(Path.of(refRootEnv)),
                "TURBOISM_CUBISM_REF_ROOT not configured");
        final Path refRoot = Path.of(refRootEnv);

        int verified = 0;
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final Path jarPath = refRoot.resolve(version).resolve("Live2D_Cubism.jar");
            assertTrue(Files.isRegularFile(jarPath), "Missing reviewed Cubism JAR: " + jarPath);

            final List<OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget> targets =
                    OffCanvasBackgroundHostAccess.defaultsReadyTargets(version);
            assertEquals(2, targets.size(), version);

            try (URLClassLoader loader = new URLClassLoader(
                            new URL[] {jarPath.toUri().toURL()}, getClass().getClassLoader());
                    JarFile jarFile = new JarFile(jarPath.toFile())) {
                final HostDefaultsReadyMethodTransformer transformer =
                        new HostDefaultsReadyMethodTransformer(targets, loader, null);
                for (final OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget target : targets) {
                    final JarEntry entry = jarFile.getJarEntry(target.ownerInternalName() + ".class");
                    assertNotNull(entry, "Missing " + target.ownerInternalName() + " in " + version);
                    final byte[] original;
                    try (InputStream in = jarFile.getInputStream(entry)) {
                        original = in.readAllBytes();
                    }
                    assertTrue(
                            hasStaticSetupReturningBoolean(original, target),
                            "Expected static " + target.methodName() + target.methodDescriptor() + " on "
                                    + target.ownerInternalName() + " in " + version);
                    final byte[] woven =
                            transformer.transform(null, loader, target.ownerInternalName(), null, null, original);
                    assertNotNull(woven, "Failed to weave " + target.ownerInternalName() + " in " + version);
                    assertTrue(
                            invokesNotifyHostDefaultsReady(woven),
                            "Woven " + target.ownerInternalName() + " must invoke notifyHostDefaultsReady in "
                                    + version);
                }
                assertEquals(2, transformer.matches(), version);
            }
            verified++;
        }
        assertEquals(ReviewedHostArtifacts.all().size(), verified);
    }

    private static byte[] generateMethod(
            final String owner, final String name, final String descriptor, final int access) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, owner, null, "java/lang/Object", null);
        final MethodVisitor method = writer.visitMethod(access, name, descriptor, null, null);
        method.visitCode();
        method.visitInsn(Opcodes.ICONST_1);
        method.visitInsn(Opcodes.IRETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static boolean hasStaticSetupReturningBoolean(
            final byte[] classBytes, final OffCanvasBackgroundHostAccess.DefaultsReadyHookTarget target) {
        final AtomicBoolean found = new AtomicBoolean();
        AdapterBytecode.newClassReader(classBytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                if (!target.methodName().equals(name)
                                        || !target.methodDescriptor().equals(descriptor)
                                        || (access & Opcodes.ACC_STATIC) == 0) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitInsn(final int opcode) {
                                        if (opcode == Opcodes.IRETURN) {
                                            found.set(true);
                                        }
                                    }
                                };
                            }
                        },
                        0);
        return found.get();
    }

    private static boolean invokesNotifyHostDefaultsReady(final byte[] classBytes) {
        final AtomicBoolean invoked = new AtomicBoolean();
        AdapterBytecode.newClassReader(classBytes)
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
                                            final String methodName,
                                            final String methodDescriptor,
                                            final boolean isInterface) {
                                        if (opcode == Opcodes.INVOKESTATIC
                                                && NOTIFY_OWNER.equals(owner)
                                                && NOTIFY_METHOD.equals(methodName)
                                                && NOTIFY_DESCRIPTOR.equals(methodDescriptor)) {
                                            invoked.set(true);
                                        }
                                    }
                                };
                            }
                        },
                        0);
        return invoked.get();
    }
}
