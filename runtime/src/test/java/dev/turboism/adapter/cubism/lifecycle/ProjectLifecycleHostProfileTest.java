package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.mapping.verification.ReviewedCubismArtifactRoots;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

@ReviewedCubismArtifactTest
class ProjectLifecycleHostProfileTest {

    private static final String CUBISM_JAR = "Live2D_Cubism.jar";
    private static final String CLASS_SUFFIX = ".class";

    @Test
    void exactLifecycleSelectorsExistInBothReviewedCubismArtifacts() throws Exception {
        final Map<String, Path> jars = discoverReviewedJars();
        assumeFalse(
                jars.isEmpty(),
                "reviewed Cubism reference archive is not staged on this machine; 21-JAR verification skips");
        assertEquals(
                ReviewedHostArtifacts.reviewedCubismVersions().size(),
                jars.size(),
                "expected all 21 reviewed Cubism Editor JARs");

        for (final Map.Entry<String, Path> entry : jars.entrySet()) {
            final String version = entry.getKey();
            final Path artifact = entry.getValue();
            final ProjectLifecycleHostProfile profile = ProjectLifecycleHostProfile.forArtifact(
                            HostArtifactDigest.from(artifact))
                    .orElseThrow(() -> new AssertionError("missing profile for reviewed Cubism " + version));
            assertEquals(7, profile.bindings().size());
            try (JarFile jar = new JarFile(artifact.toFile(), false)) {
                for (final ProjectLifecycleNativeMethodTransformer.Binding binding : profile.bindings()) {
                    final Set<String> declaredMethods = readDeclaredMethods(jar, binding.ownerInternalName());
                    assertTrue(
                            declaredMethods.contains(binding.methodName() + binding.descriptor()),
                            version + " missing selector " + binding);
                }
            }
        }
    }

    @Test
    void reviewedJarTypesSeparateProjectContentFromEditorDocuments() throws Exception {
        final Map<String, Path> jars = discoverReviewedJars();
        assumeFalse(
                jars.isEmpty(),
                "reviewed Cubism reference archive is not staged on this machine; 21-JAR verification skips");
        assertEquals(
                ReviewedHostArtifacts.reviewedCubismVersions().size(),
                jars.size(),
                "expected all 21 reviewed Cubism Editor JARs");

        final String document = "com/live2d/cubism/doc/IDocument";
        final String fileContent = "com/live2d/cubism/doc/IFileContent";
        final String model = "com/live2d/cubism/doc/modeling/CModelingDocument";
        final String scene = "com/live2d/cubism/doc/animation/CSceneDocument";
        final String animation = "com/live2d/cubism/doc/animation/CAnimationFileContent";
        final String imageDocument = "com/live2d/cubism/doc/resources/g";
        final String imageEntry = "com/live2d/cubism/doc/resources/CImageDocumentProjectEntry";

        for (final Map.Entry<String, Path> entry : jars.entrySet()) {
            final String version = entry.getKey();
            try (JarFile jar = new JarFile(entry.getValue().toFile(), false)) {
                assertTrue(isAssignableFrom(jar, document, model), version + " model implements IDocument");
                assertTrue(isAssignableFrom(jar, fileContent, model), version + " model implements IFileContent");
                assertTrue(isAssignableFrom(jar, document, scene), version + " scene implements IDocument");
                assertFalse(isAssignableFrom(jar, fileContent, scene), version + " scene is not IFileContent");
                assertTrue(
                        isAssignableFrom(jar, fileContent, animation), version + " animation implements IFileContent");
                assertFalse(isAssignableFrom(jar, document, animation), version + " animation is not IDocument");
                assertTrue(
                        isAssignableFrom(jar, document, imageDocument),
                        version + " imageDocument implements IDocument");
                assertFalse(
                        isAssignableFrom(jar, fileContent, imageDocument),
                        version + " imageDocument is not IFileContent");
                assertFalse(isAssignableFrom(jar, document, imageEntry), version + " imageEntry is not IDocument");
                assertFalse(
                        isAssignableFrom(jar, fileContent, imageEntry), version + " imageEntry is not IFileContent");
            }
        }
    }

    private static Map<String, Path> discoverReviewedJars() {
        final Path root = ReviewedCubismArtifactRoots.resolveOrDefault(
                Path.of(System.getProperty("user.home"), "cubism-host-artifacts"));
        if (!Files.isDirectory(root)) {
            return Map.of();
        }
        final Map<String, Path> jars = new LinkedHashMap<>();
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final Path candidate = root.resolve(version).resolve(CUBISM_JAR);
            if (Files.isRegularFile(candidate)) {
                jars.put(version, candidate);
            }
        }
        return jars;
    }

    private static Set<String> readDeclaredMethods(final JarFile jar, final String ownerInternalName)
            throws IOException {
        final byte[] bytes = readClassBytes(jar, ownerInternalName);
        assertNotNull(bytes, "missing class " + ownerInternalName + " in " + jar.getName());
        final Set<String> methods = new HashSet<>();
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
                                methods.add(name + descriptor);
                                return null;
                            }
                        },
                        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return methods;
    }

    private static boolean isAssignableFrom(
            final JarFile jar, final String targetInternalName, final String candidateInternalName) throws IOException {
        if (targetInternalName.equals(candidateInternalName)) {
            return true;
        }
        final Set<String> visited = new HashSet<>();
        final Deque<String> queue = new ArrayDeque<>();
        queue.add(candidateInternalName);
        while (!queue.isEmpty()) {
            final String current = queue.poll();
            if (!visited.add(current)) {
                continue;
            }
            final byte[] bytes = readClassBytes(jar, current);
            if (bytes == null) {
                continue;
            }
            final ClassReader reader = new ClassReader(bytes);
            final String superName = reader.getSuperName();
            if (superName != null) {
                if (targetInternalName.equals(superName)) {
                    return true;
                }
                if (!visited.contains(superName)) {
                    queue.add(superName);
                }
            }
            for (final String iface : reader.getInterfaces()) {
                if (targetInternalName.equals(iface)) {
                    return true;
                }
                if (!visited.contains(iface)) {
                    queue.add(iface);
                }
            }
        }
        return false;
    }

    private static byte[] readClassBytes(final JarFile jar, final String internalName) throws IOException {
        final JarEntry entry = jar.getJarEntry(internalName + CLASS_SUFFIX);
        if (entry == null) {
            return null;
        }
        try (InputStream in = jar.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }
}
