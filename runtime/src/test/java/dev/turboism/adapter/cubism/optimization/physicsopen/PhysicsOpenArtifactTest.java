package dev.turboism.adapter.cubism.optimization.physicsopen;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies the open-path rewrite against real reviewed Cubism jars.
 *
 * <p>The test proves three things on each available artifact: the reviewed constructor shape is found,
 * the rewrite removes the only render-wrapper construction, and the stored field and the class surface
 * are otherwise unchanged. It also proves that a reference the proof does not support is refused
 * instead of rewritten.</p>
 */
@ReviewedCubismArtifactTest
class PhysicsOpenArtifactTest {

    private static final String REF_DIR_PROPERTY = "turboism.test.cubismRefDir";
    private static final String CUBISM_JAR = "Live2D_Cubism.jar";
    private static final String APP_LIB = "app/lib";
    private static final String CLASS_EXTENSION = ".class";

    /** Reviewed generation the shared table row is read through. */
    private static final String REVIEWED_VERSION = "5.3.04";

    @Test
    void rewrittenHolderDropsTheUnreachableRenderWrapper() throws Exception {
        final List<Path> jars = cubismJars();
        assumeTrue(!jars.isEmpty(), "no Cubism jar available; set -D" + REF_DIR_PROPERTY);

        final PhysicsOpenTarget target = reviewedTarget();
        for (final Path jar : jars) {
            final byte[] reference = entryBytes(jar, target.previewHolderOwner() + CLASS_EXTENSION);
            final URLClassLoader loader =
                    new URLClassLoader(new URL[] {jar.toUri().toURL()}, null);
            try {
                final PhysicsOpenTransformer transformer = new PhysicsOpenTransformer(loader, jar, reference, target);
                final byte[] rewritten = PhysicsOpenTransformer.rewrite(
                        reference,
                        loader,
                        target.previewHolderOwner(),
                        target.unusedRenderWrapperOwner(),
                        target.unusedRenderWrapperField(),
                        target.unusedRenderWrapperFieldDescriptor(),
                        target.previewHolderConstructorDescriptor(),
                        target.unusedRenderWrapperConstructorDescriptor());
                assertNotNull(rewritten, jar.toString());
                assertEquals(0, transformer.matches());
                assertNull(transformer.failure());

                assertEquals(0, constructions(rewritten, target.unusedRenderWrapperOwner()), jar.toString());
                assertEquals(1, stores(rewritten, target), jar.toString());
                assertTrue(declaresWrapperField(rewritten, target), jar.toString());
                assertEquals(methodSurface(reference), methodSurface(rewritten), jar.toString());
            } finally {
                loader.close();
            }
        }
    }

    @Test
    void reviewedDigestResolvesTheSameContractAsTheGeneration() throws Exception {
        final List<Path> jars = cubismJars();
        assumeTrue(!jars.isEmpty(), "no Cubism jar available; set -D" + REF_DIR_PROPERTY);
        for (final Path jar : jars) {
            final HostArtifactDigest digest = HostArtifactDigestCache.cached(jar);
            final Optional<String> version =
                    dev.turboism.mapping.verification.contract.ReviewedHostArtifacts.cubismVersionOf(digest);
            if (version.isEmpty()) {
                continue;
            }
            final PhysicsOpenTarget target = PhysicsOpenTarget.of(digest).orElseThrow();
            assertEquals(version.orElseThrow(), target.version());
            assertEquals(reviewedTarget().previewHolderOwner(), target.previewHolderOwner());
        }
    }

    @Test
    void unsupportedReferenceIsRefusedNotRewritten() throws Exception {
        final List<Path> jars = cubismJars();
        assumeTrue(!jars.isEmpty(), "no Cubism jar available; set -D" + REF_DIR_PROPERTY);

        final PhysicsOpenTarget target = reviewedTarget();
        final Path jar = jars.get(0);
        final byte[] reference = entryBytes(jar, target.previewHolderOwner() + CLASS_EXTENSION);
        final URLClassLoader loader = new URLClassLoader(new URL[] {jar.toUri().toURL()}, null);
        try {
            assertNull(
                    PhysicsOpenTransformer.rewrite(
                            reference,
                            loader,
                            target.previewHolderOwner(),
                            target.unusedRenderWrapperOwner(),
                            target.unusedRenderWrapperField(),
                            target.unusedRenderWrapperFieldDescriptor(),
                            target.previewHolderConstructorDescriptor(),
                            "(L" + target.previewHolderOwner() + ";J)V"),
                    "a wrapper constructor the reference cannot contain must be refused");
            assertNull(
                    PhysicsOpenTransformer.rewrite(
                            reference,
                            loader,
                            target.previewHolderOwner(),
                            "com/live2d/unreviewed/AbsentWrapper",
                            target.unusedRenderWrapperField(),
                            target.unusedRenderWrapperFieldDescriptor(),
                            target.previewHolderConstructorDescriptor(),
                            target.unusedRenderWrapperConstructorDescriptor()),
                    "a wrapper the reference never constructs must be refused");
        } finally {
            loader.close();
        }
    }

    private static PhysicsOpenTarget reviewedTarget() {
        return PhysicsOpenTarget.forReviewedVersion(REVIEWED_VERSION)
                .orElseThrow(() -> new IllegalStateException("reviewed open-path contract is absent"));
    }

    private static int constructions(final byte[] bytes, final String wrapperOwner) {
        final int[] found = {0};
        new ClassReader(bytes)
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
                                    public void visitTypeInsn(final int opcode, final String type) {
                                        if (opcode == Opcodes.NEW && wrapperOwner.equals(type)) {
                                            found[0]++;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return found[0];
    }

    private static int stores(final byte[] bytes, final PhysicsOpenTarget target) {
        final int[] found = {0};
        new ClassReader(bytes)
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
                                    public void visitFieldInsn(
                                            final int opcode,
                                            final String owner,
                                            final String field,
                                            final String fieldDescriptor) {
                                        if (opcode == Opcodes.PUTFIELD
                                                && target.previewHolderOwner().equals(owner)
                                                && target.unusedRenderWrapperField()
                                                        .equals(field)
                                                && target.unusedRenderWrapperFieldDescriptor()
                                                        .equals(fieldDescriptor)) {
                                            found[0]++;
                                        }
                                    }
                                };
                            }
                        },
                        ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return found[0];
    }

    private static boolean declaresWrapperField(final byte[] bytes, final PhysicsOpenTarget target) {
        final boolean[] declared = {false};
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public FieldVisitor visitField(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final Object value) {
                                if (target.unusedRenderWrapperField().equals(name)
                                        && target.unusedRenderWrapperFieldDescriptor()
                                                .equals(descriptor)
                                        && (access & Opcodes.ACC_FINAL) != 0) {
                                    declared[0] = true;
                                }
                                return null;
                            }
                        },
                        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return declared[0];
    }

    private static List<String> methodSurface(final byte[] bytes) {
        final List<String> surface = new ArrayList<>();
        new ClassReader(bytes)
                .accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public MethodVisitor visitMethod(
                                    final int access,
                                    final String name,
                                    final String descriptor,
                                    final String signature,
                                    final String[] exceptions) {
                                surface.add(name + descriptor);
                                return null;
                            }
                        },
                        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return surface;
    }

    private static byte[] entryBytes(final Path jar, final String entryName) throws IOException {
        try (JarFile file = new JarFile(jar.toFile())) {
            final JarEntry entry = file.getJarEntry(entryName);
            assertNotNull(entry, entryName);
            try (InputStream stream = file.getInputStream(entry)) {
                return stream.readAllBytes();
            }
        }
    }

    /**
     * Collects every available reviewed jar.
     *
     * @return jar paths, empty when no evidence is supplied
     */
    static List<Path> cubismJars() throws IOException {
        final List<Path> jars = new ArrayList<>();
        final String refDir = System.getProperty(REF_DIR_PROPERTY);
        if (refDir != null && !refDir.isBlank()) {
            final Path direct = Path.of(refDir, CUBISM_JAR);
            if (Files.isRegularFile(direct)) {
                jars.add(direct.toAbsolutePath());
            }
            collectUnder(Path.of(refDir), jars);
        }
        return List.copyOf(jars);
    }

    private static void collectUnder(final Path root, final List<Path> jars) throws IOException {
        if (!Files.isDirectory(root)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(root, 3)) {
            walk.filter(path -> CUBISM_JAR.equals(path.getFileName().toString()))
                    .filter(Files::isRegularFile)
                    .filter(path -> !jars.contains(path.toAbsolutePath()))
                    .forEach(path -> jars.add(path.toAbsolutePath()));
        }
    }
}
