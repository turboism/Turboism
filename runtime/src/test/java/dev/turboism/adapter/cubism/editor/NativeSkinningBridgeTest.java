package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.adapter.cubism.optimization.HostArtifactTestLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

class NativeSkinningBridgeTest {
    private static final String CHECK_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/CModel;Ljava/util/List;)V";
    private static final String VALIDATE_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/CModel;Ljava/util/List;)Z";

    @Test
    void structuralVerificationAcceptsValidShapeAndRejectsMismatches() throws Exception {
        final byte[] valid = syntheticSkinningCore(NonInteractiveSkinningCore.OWNER, true);
        final byte[] generated = NonInteractiveSkinningCore.generate(valid);
        assertTrue(generated.length > 0);
        assertThrows(NoSuchMethodException.class, () -> NonInteractiveSkinningCore.generate(new byte[0]));
        assertThrows(
                NoSuchMethodException.class,
                () -> NonInteractiveSkinningCore.generate(syntheticSkinningCore("com/example/Other", true)));
        assertThrows(
                NoSuchMethodException.class,
                () -> NonInteractiveSkinningCore.generate(
                        syntheticSkinningCore(NonInteractiveSkinningCore.OWNER, false)));
    }

    private static byte[] syntheticSkinningCore(final String owner, final boolean includeValidate) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER, owner, null, "java/lang/Object", null);
        final MethodVisitor apply =
                writer.visitMethod(Opcodes.ACC_PUBLIC, "a", NonInteractiveSkinningCore.APPLY_DESCRIPTOR, null, null);
        apply.visitCode();
        apply.visitVarInsn(Opcodes.ALOAD, 0);
        apply.visitVarInsn(Opcodes.ALOAD, 1);
        apply.visitVarInsn(Opcodes.ALOAD, 3);
        apply.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, "b", CHECK_DESCRIPTOR, false);
        apply.visitInsn(Opcodes.RETURN);
        apply.visitMaxs(0, 0);
        apply.visitEnd();
        final MethodVisitor warn = writer.visitMethod(Opcodes.ACC_PRIVATE, "b", CHECK_DESCRIPTOR, null, null);
        warn.visitCode();
        warn.visitInsn(Opcodes.RETURN);
        warn.visitMaxs(0, 0);
        warn.visitEnd();
        if (includeValidate) {
            final MethodVisitor validate = writer.visitMethod(Opcodes.ACC_PUBLIC, "c", VALIDATE_DESCRIPTOR, null, null);
            validate.visitCode();
            validate.visitInsn(Opcodes.ICONST_1);
            validate.visitInsn(Opcodes.IRETURN);
            validate.visitMaxs(0, 0);
            validate.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void unavailableHostAndInvalidChainsNeverStartAnEdit() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(NativeSkinningBridge.inspect().available());
            assertThrows(IllegalArgumentException.class, () -> NativeSkinningBridge.apply("mesh", List.of("root")));
        });
    }

    @Test
    void reviewedArtifactsLinkTheNonInteractiveEntryWithoutHostInitialization() throws Exception {
        final String root = System.getenv("TURBOISM_CUBISM_REF_ROOT");
        assumeTrue(root != null);
        final Path archive = Path.of(root);
        for (String version : List.of("5.0.00", "5.2.00", "5.3.00", "5.3.03", "5.3.05")) {
            final Path directory = archive.resolve(version);
            assertTrue(Files.isDirectory(directory), version);
            try (var loader = HostArtifactTestLoader.open(
                    directory, HostArtifactTestLoader.reviewedJogl(archive).orElse(null))) {
                final Class<?> core = Class.forName(NonInteractiveSkinningCore.OWNER.replace('/', '.'), false, loader);
                final var entry = NonInteractiveSkinningCore.resolve(core);
                assertEquals(6, entry.getParameterCount(), version);
                assertTrue(entry.getDeclaringClass().isHidden(), version);
                assertSame(entry, NonInteractiveSkinningCore.resolve(core));
                assertThrows(NoSuchMethodException.class, () -> NonInteractiveSkinningCore.generate(new byte[0]));
            }
        }
    }
}
