package dev.turboism.adapter.cubism.archive;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.weaving.ReviewedHostContract;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Pure 21-JAR static verification for {@link DocumentArchiveHostProfile} and
 * {@link DocumentFormatCheckTransformer} across every reviewed Cubism Editor release (5.0.00–5.3.05).
 */
@ReviewedCubismArtifactTest
final class DocumentArchiveReviewedArtifactsTest {

    @Test
    void everyReviewedCubismArtifactHasAllArchiveHostTargetsMembersAndValidWeaving() throws Exception {
        final Path refRoot = resolveCubismRefRoot();
        Assumptions.assumeTrue(
                refRoot != null && Files.isDirectory(refRoot),
                "Set TURBOISM_CUBISM_REF_ROOT or TURBOISM_CUBISM_REF to run 21-JAR archive static verification");

        final List<HostArtifactDigest> reviewed = ReviewedHostArtifacts.all();
        assertTrue(!reviewed.isEmpty(), "Expected reviewed Cubism Editor artifacts");

        for (final HostArtifactDigest artifact : reviewed) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).orElseThrow();
            final Path jarPath = refRoot.resolve(version).resolve("Live2D_Cubism.jar");
            Assumptions.assumeTrue(Files.isRegularFile(jarPath), "Missing jar for " + version + ": " + jarPath);

            final DocumentArchiveHostProfile profile = DocumentArchiveHostProfile.forReviewedVersion(version)
                    .orElseThrow(() -> new AssertionError("Missing DocumentArchiveHostProfile for " + version));

            try (JarFile jar = new JarFile(jarPath.toFile())) {
                // 1. Every externalized target class must exist in the JAR.
                for (final String internalName : profile.targetClasses()) {
                    assertNotNull(
                            jar.getJarEntry(internalName + ".class"),
                            version + " missing target class " + internalName);
                }

                // 2. Every required method must exist with matching descriptor.
                for (final ReviewedHostContract.MethodSignatureSpec ref : profile.requiredMethods()) {
                    final Set<String> methods = readMethods(jar, ref.owner(), version);
                    assertTrue(
                            methods.contains(ref.method() + ref.descriptor()),
                            version + " missing required method " + ref.owner() + "#" + ref.method()
                                    + ref.descriptor());
                }

                // 3. Every required field must exist with matching descriptor.
                for (final DocumentArchiveHostProfile.FieldSignatureSpec ref : profile.requiredFields()) {
                    final Set<String> fields = readFields(jar, ref.owner(), version);
                    assertTrue(
                            fields.contains(ref.field() + ":" + ref.descriptor()),
                            version + " missing required field " + ref.owner() + "." + ref.field() + ":"
                                    + ref.descriptor());
                }

                // 4. DocumentFormatCheckTransformer must weave real formatCheckOwner bytecode cleanly.
                final byte[] rawBytes = readEntryBytes(jar, profile.formatCheckOwner() + ".class", version);
                final List<String> diagnostics = new ArrayList<>();
                final DocumentFormatCheckTransformer transformer = new DocumentFormatCheckTransformer(
                        profile, getClass().getClassLoader(), null, diagnostics::add);
                final byte[] woven = transformer.transform(
                        null, getClass().getClassLoader(), profile.formatCheckOwner(), null, null, rawBytes);
                assertNotNull(woven, version + " failed to weave formatCheckOwner; diagnostics=" + diagnostics);
                assertTrue(!Arrays.equals(rawBytes, woven), version + " woven bytecode must differ from raw");
                assertEquals(
                        DocumentFormatCheckTransformer.Outcome.TARGET_TRANSFORMED,
                        transformer.outcome(),
                        version + " unexpected transformer outcome");
                assertEquals(1, transformer.transformedCount(), version + " expected transformedCount=1");

                // 5. Woven bytecode must parse cleanly and retain all 3 woven methods.
                final Set<String> wovenMethods = new HashSet<>();
                new ClassReader(woven)
                        .accept(
                                new ClassVisitor(Opcodes.ASM9) {
                                    @Override
                                    public MethodVisitor visitMethod(
                                            final int access,
                                            final String name,
                                            final String descriptor,
                                            final String signature,
                                            final String[] exceptions) {
                                        wovenMethods.add(name + descriptor);
                                        return null;
                                    }
                                },
                                0);
                assertTrue(
                        wovenMethods.contains(profile.formatCheckProjectMethod() + profile.formatCheckDescriptor()),
                        version + " missing woven isProjectFile");
                assertTrue(
                        wovenMethods.contains(profile.formatCheckModelMethod() + profile.formatCheckDescriptor()),
                        version + " missing woven isModelFile");
                assertTrue(
                        wovenMethods.contains(profile.formatCheckAnimationMethod() + profile.formatCheckDescriptor()),
                        version + " missing woven isAnimationFile");

                // 6. Negative fail-closed check: wrong ClassLoader must never transform.
                final ClassLoader wrongLoader = new ClassLoader(getClass().getClassLoader()) {};
                final byte[] rejectedByLoader =
                        transformer.transform(null, wrongLoader, profile.formatCheckOwner(), null, null, rawBytes);
                assertNull(rejectedByLoader, version + " wrong ClassLoader must be rejected fail-closed");
                assertEquals(
                        DocumentFormatCheckTransformer.Outcome.LOADER_MISMATCH,
                        transformer.outcome(),
                        version + " expected LOADER_MISMATCH");

                // 7. Negative fail-closed check: mismatched expectedArtifact must never transform.
                final Path bogusArtifact = Files.createTempFile("unreviewed-archive-check-", ".jar");
                try {
                    final DocumentFormatCheckTransformer artifactBound = new DocumentFormatCheckTransformer(
                            profile, getClass().getClassLoader(), bogusArtifact, diagnostics::add);
                    final byte[] rejectedByArtifact = artifactBound.transform(
                            null,
                            getClass().getClassLoader(),
                            profile.formatCheckOwner(),
                            null,
                            getClass().getProtectionDomain(),
                            rawBytes);
                    assertNull(rejectedByArtifact, version + " mismatched artifact must be rejected fail-closed");
                    assertEquals(
                            DocumentFormatCheckTransformer.Outcome.ARTIFACT_MISMATCH,
                            artifactBound.outcome(),
                            version + " expected ARTIFACT_MISMATCH");
                } finally {
                    Files.deleteIfExists(bogusArtifact);
                }
            }
        }
    }

    private static Path resolveCubismRefRoot() {
        for (final String candidate : List.of(
                System.getProperty("turboism.cubismRefRoot", ""),
                System.getProperty("turboism.test.cubismRefDir", ""),
                System.getenv("TURBOISM_CUBISM_REF_ROOT") == null ? "" : System.getenv("TURBOISM_CUBISM_REF_ROOT"),
                System.getenv("TURBOISM_CUBISM_REF") == null ? "" : System.getenv("TURBOISM_CUBISM_REF"))) {
            if (!candidate.isBlank()) {
                return Path.of(candidate.trim());
            }
        }
        return null;
    }

    private static Set<String> readMethods(final JarFile jar, final String internalName, final String version)
            throws Exception {
        final byte[] bytes = readEntryBytes(jar, internalName + ".class", version);
        final Set<String> result = new HashSet<>();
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
                                result.add(name + descriptor);
                                return null;
                            }
                        },
                        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return result;
    }

    private static Set<String> readFields(final JarFile jar, final String internalName, final String version)
            throws Exception {
        final byte[] bytes = readEntryBytes(jar, internalName + ".class", version);
        final Set<String> result = new HashSet<>();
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
                                result.add(name + ":" + descriptor);
                                return null;
                            }
                        },
                        ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return result;
    }

    private static byte[] readEntryBytes(final JarFile jar, final String entryName, final String version)
            throws Exception {
        final JarEntry entry = jar.getJarEntry(entryName);
        assertNotNull(entry, version + " missing JAR entry " + entryName);
        try (InputStream in = jar.getInputStream(entry)) {
            return in.readAllBytes();
        }
    }
}
