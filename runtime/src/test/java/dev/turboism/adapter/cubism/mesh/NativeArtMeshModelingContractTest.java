package dev.turboism.adapter.cubism.mesh;

import static dev.turboism.mapping.verification.contract.ReviewedResourceTable.hostSymbol;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Statically verifies every externalized ArtMesh modeling selector against all reviewed Cubism
 * Editor JARs in {@code TURBOISM_CUBISM_REF} (5.0.00 through 5.3.05).
 */
class NativeArtMeshModelingContractTest {

    private static final String EDITABLE_MESH_CLASS = "com/live2d/graphics3d/editableMesh/GEditableMesh2.class";
    private static final String MESH_GENERATE_SETTING_CLASS =
            "com/live2d/cubism/doc/model/extension/meshGenerator/MeshGenerateSetting.class";

    @Test
    @ReviewedCubismArtifactTest
    void externalizedModelingSelectorsExistAcrossAllReviewedCubismJars() throws IOException {
        final String refRoot = System.getenv("TURBOISM_CUBISM_REF");
        Assumptions.assumeTrue(
                refRoot != null && !refRoot.isBlank() && Files.isDirectory(Path.of(refRoot)),
                "TURBOISM_CUBISM_REF is not configured");
        final List<Path> jars = findCubismJars(Path.of(refRoot));
        assertFalse(jars.isEmpty(), "Expected at least one Live2D_Cubism.jar under " + refRoot);

        final String generatorEntry = hostSymbol("meshGeneratorExtension.class").replace('.', '/') + ".class";
        final String getSetting = hostSymbol("meshGeneratorExtension.getSetting");
        final String updateMesh = hostSymbol("meshGeneratorExtension.updateMesh");
        final List<String> settingSetters = List.of(
                hostSymbol("meshGenerateSetting.setOuterDensity") + "(I)V",
                hostSymbol("meshGenerateSetting.setInnerDensity") + "(I)V",
                hostSymbol("meshGenerateSetting.setMargin") + "(I)V",
                hostSymbol("meshGenerateSetting.setInnerMargin") + "(I)V",
                hostSymbol("meshGenerateSetting.setMinMargin") + "(I)V",
                hostSymbol("meshGenerateSetting.setDensityScale") + "(F)V",
                hostSymbol("meshGenerateSetting.setMinBoundsPt") + "(I)V",
                hostSymbol("meshGenerateSetting.setThresholdAlpha") + "(I)V");
        final String autoConnectDefault = hostSymbol("editableMesh.autoConnectDefault");
        final String setEdgeUpdated = hostSymbol("editableMesh.setEdgeUpdated");
        final String getPoints = hostSymbol("editableMesh.getPoints");

        for (final Path jarPath : jars) {
            final String version = jarPath.getParent().getFileName().toString();
            try (JarFile jar = new JarFile(jarPath.toFile())) {
                final Set<String> generatorMethods = readMethods(jar, generatorEntry);
                assertTrue(
                        generatorMethods.stream().anyMatch(m -> m.startsWith(getSetting + "()")),
                        version + ": missing " + getSetting);
                assertTrue(
                        generatorMethods.stream().anyMatch(m -> m.startsWith(updateMesh + "(")),
                        version + ": missing " + updateMesh);

                final Set<String> settingMethods = readMethods(jar, MESH_GENERATE_SETTING_CLASS);
                for (final String setter : settingSetters) {
                    assertTrue(settingMethods.contains(setter), version + ": MeshGenerateSetting missing " + setter);
                }

                final Set<String> editableMeshMethods = readMethods(jar, EDITABLE_MESH_CLASS);
                assertTrue(
                        editableMeshMethods.stream().anyMatch(m -> m.startsWith(autoConnectDefault + "(")),
                        version + ": GEditableMesh2 missing " + autoConnectDefault);
                assertTrue(
                        editableMeshMethods.stream().anyMatch(m -> m.startsWith(setEdgeUpdated + "()")),
                        version + ": GEditableMesh2 missing " + setEdgeUpdated);
                assertTrue(
                        editableMeshMethods.stream().anyMatch(m -> m.startsWith(getPoints + "()")),
                        version + ": GEditableMesh2 missing " + getPoints);
            }
        }
    }

    private static List<Path> findCubismJars(final Path root) throws IOException {
        final List<Path> jars = new ArrayList<>();
        try (var stream = Files.list(root)) {
            stream.filter(Files::isDirectory)
                    .sorted(Comparator.comparing(p -> p.getFileName().toString()))
                    .forEach(dir -> {
                        final Path jar = dir.resolve("Live2D_Cubism.jar");
                        if (Files.isRegularFile(jar)) {
                            jars.add(jar);
                        }
                    });
        }
        return jars;
    }

    private static Set<String> readMethods(final JarFile jar, final String entryName) throws IOException {
        final JarEntry entry = jar.getJarEntry(entryName);
        assertTrue(entry != null, "Missing class entry " + entryName + " in " + jar.getName());
        final Set<String> methods = new HashSet<>();
        try (InputStream in = jar.getInputStream(entry)) {
            new ClassReader(in)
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
        }
        return methods;
    }
}
