package dev.turboism.adapter.cubism.optimization.interpolation;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import java.util.ArrayList;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.*;

final class MeshInterpolationTransformerTest {
    static byte[] fixture(String owner, String method, String descriptor) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        MethodVisitor mv = writer.visitMethod(Opcodes.ACC_PUBLIC, method, descriptor, null, null);
        mv.visitCode();
        mv.visitLdcInsn("official-body");
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 6);
        mv.visitEnd();
        mv = writer.visitMethod(Opcodes.ACC_PRIVATE, "updateInterpolatedForms_exe", "(Z)Z", null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitMethodInsn(Opcodes.INVOKEVIRTUAL, owner, "getAllExtendedKeyforms", "()Ljava/util/List;", false);
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(1, 2);
        mv.visitEnd();
        mv = writer.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL,
                StructureLookupPatch.SETUP,
                StructureLookupPatch.SETUP_DESC,
                null,
                null);
        mv.visitCode();
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 3);
        mv.visitEnd();
        mv = writer.visitMethod(
                Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC,
                StructureLookupPatch.FIND,
                StructureLookupPatch.FIND_DESC,
                null,
                null);
        mv.visitCode();
        mv.visitInsn(Opcodes.ACONST_NULL);
        mv.visitInsn(Opcodes.ARETURN);
        mv.visitMaxs(1, 3);
        mv.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void patchAddsConditionalBridgeAndPreservesOfficialBody() {
        byte[] bytes = fixture(
                MeshInterpolationTransformer.OWNER,
                MeshInterpolationTransformer.METHOD,
                MeshInterpolationTransformer.DESC);
        byte[] patched = MeshInterpolationTransformer.patch(bytes);
        var calls = new ArrayList<String>();
        var literals = new ArrayList<Object>();
        var jumps = new ArrayList<Integer>();
        new ClassReader(patched)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    int access, String name, String desc, String signature, String[] exceptions) {
                                if (!name.equals(MeshInterpolationTransformer.METHOD)) return null;
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            int opcode, String owner, String method, String descriptor, boolean iface) {
                                        calls.add(owner + "." + method + descriptor);
                                    }

                                    @Override
                                    public void visitLdcInsn(Object value) {
                                        literals.add(value);
                                    }

                                    @Override
                                    public void visitJumpInsn(int opcode, Label label) {
                                        jumps.add(opcode);
                                    }
                                };
                            }
                        },
                        0);
        assertEquals(1, calls.size());
        assertEquals(
                "dev/turboism/adapter/cubism/optimization/interpolation/NativeMeshInterpolationBridge.tryUpdate(Ljava/lang/Object;Ljava/util/List;Ljava/util/List;Ljava/util/List;Ljava/lang/Object;F)Z",
                calls.get(0));
        assertEquals(java.util.List.of(Opcodes.IFEQ), jumps);
        assertEquals(java.util.List.of("official-body"), literals);
    }

    @Test
    void onlyFirstInspectionAvoidsFullConcatenation() {
        byte[] patched = MeshInterpolationTransformer.patch(fixture(
                MeshInterpolationTransformer.OWNER,
                MeshInterpolationTransformer.METHOD,
                MeshInterpolationTransformer.DESC));
        var calls = new ArrayList<String>();
        new ClassReader(patched)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    int access, String name, String desc, String signature, String[] exceptions) {
                                if (!name.equals("updateInterpolatedForms_exe")) return null;
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            int opcode, String owner, String method, String desc, boolean itf) {
                                        calls.add(method);
                                    }
                                };
                            }
                        },
                        0);
        assertEquals(
                java.util.List.of("getNormalExtendedKeyforms", "getMorphTargetExtendedKeyforms", "firstInspectionBank"),
                calls);
    }

    @Test
    void wrongOwnerMethodOrDescriptorCannotPatch() {
        assertThrows(
                IllegalArgumentException.class,
                () -> MeshInterpolationTransformer.patch(fixture(
                        "other/Owner", MeshInterpolationTransformer.METHOD, MeshInterpolationTransformer.DESC)));
        assertThrows(
                IllegalArgumentException.class,
                () -> MeshInterpolationTransformer.patch(
                        fixture(MeshInterpolationTransformer.OWNER, "other", MeshInterpolationTransformer.DESC)));
        assertThrows(
                IllegalArgumentException.class,
                () -> MeshInterpolationTransformer.patch(
                        fixture(MeshInterpolationTransformer.OWNER, MeshInterpolationTransformer.METHOD, "()V")));
    }

    @Test
    void unreviewedBytesAndRedefinitionsAreNeverTransformed() throws Exception {
        var reports = new ArrayList<String>();
        var transformer = new MeshInterpolationTransformer(reports::add);
        byte[] bytes = fixture(
                MeshInterpolationTransformer.OWNER,
                MeshInterpolationTransformer.METHOD,
                MeshInterpolationTransformer.DESC);
        var source = new java.security.CodeSource(
                java.net.URI.create("file:/tmp/unreviewed.jar").toURL(), (java.security.cert.Certificate[]) null);
        var domain = new java.security.ProtectionDomain(source, null);
        assertNull(transformer.transform(
                getClass().getClassLoader(), MeshInterpolationTransformer.OWNER, null, domain, bytes));
        assertEquals(java.util.List.of("MESH_INTERPOLATION_DECLINED_SHAPE_OR_SOURCE"), reports);
        assertFalse(transformer.patched());
        assertNull(transformer.transform(
                getClass().getClassLoader(), MeshInterpolationTransformer.OWNER, Object.class, domain, bytes));
    }

    @Test
    @ReviewedCubismArtifactTest
    void realJarBytesDeclareTheTargetClassAndTransformOnEveryReviewedVersion() throws Exception {
        final var targets = dev.turboism.adapter.cubism.weaving.TargetClassTable.load("mesh-interpolation");
        for (String version :
                dev.turboism.mapping.verification.contract.ReviewedHostArtifacts.reviewedCubismVersions()) {
            java.nio.file.Path jar;
            try {
                jar = dev.turboism.mapping.verification.EditorSelectorContractTestPaths.artifact(version);
            } catch (IllegalStateException unavailable) {
                // Clean CI checkouts carry no proprietary Cubism jars; skip rather than fail there.
                org.junit.jupiter.api.Assumptions.abort(unavailable.getMessage());
                return;
            }
            byte[] bytes;
            try (var zf = new java.util.zip.ZipFile(jar.toFile())) {
                var entry = zf.getEntry(MeshInterpolationTransformer.OWNER + ".class");
                assertNotNull(entry, version + " must contain interpolation extension class");
                try (var in = zf.getInputStream(entry)) {
                    bytes = in.readAllBytes();
                }
            }
            assertTrue(
                    targets.get(version).contains(MeshInterpolationTransformer.OWNER),
                    version + " must declare the interpolation extension class");

            var reports = new ArrayList<String>();
            var transformer = new MeshInterpolationTransformer(reports::add);
            var source = new java.security.CodeSource(jar.toUri().toURL(), (java.security.cert.Certificate[]) null);
            var domain = new java.security.ProtectionDomain(source, null);

            byte[] patched = transformer.transform(
                    getClass().getClassLoader(), MeshInterpolationTransformer.OWNER, null, domain, bytes);
            assertNotNull(patched, version + " must transform cleanly");
            assertTrue(transformer.patched(), version + " must report patched");
            String tag = version.replace(".", "");
            assertEquals(java.util.List.of("MESH_INTERPOLATION_PATCHED_" + tag), reports, version);

            var calls = new ArrayList<String>();
            new ClassReader(patched)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public MethodVisitor visitMethod(
                                        int access, String name, String desc, String signature, String[] exceptions) {
                                    if (!name.equals(MeshInterpolationTransformer.METHOD)) return null;
                                    return new MethodVisitor(Opcodes.ASM9) {
                                        @Override
                                        public void visitMethodInsn(
                                                int opcode,
                                                String owner,
                                                String method,
                                                String descriptor,
                                                boolean itf) {
                                            calls.add(owner + "." + method + descriptor);
                                        }
                                    };
                                }
                            },
                            0);
            assertTrue(
                    calls.contains(
                            "dev/turboism/adapter/cubism/optimization/interpolation/NativeMeshInterpolationBridge.tryUpdate"
                                    + "(Ljava/lang/Object;Ljava/util/List;Ljava/util/List;Ljava/util/List;Ljava/lang/Object;F)Z"),
                    version + " patched bytecode must call tryUpdate");
        }
    }
}
