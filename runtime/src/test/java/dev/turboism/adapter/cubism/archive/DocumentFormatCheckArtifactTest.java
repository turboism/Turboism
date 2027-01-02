package dev.turboism.adapter.cubism.archive;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import dev.turboism.mapping.verification.jar.HostArtifactDigestCache;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.CodeSource;
import java.security.ProtectionDomain;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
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
 * 21-JAR real Cubism host static weaving and idempotent re-weave rejection tests for
 * {@link DocumentFormatCheckTransformer}.
 */
@ReviewedCubismArtifactTest
final class DocumentFormatCheckArtifactTest {

    private static final String BRIDGE_OWNER = "dev/turboism/adapter/cubism/archive/NativeDocumentArchiveBridge";

    @Test
    void weavesAll21ReviewedCubismHostJarsAndIdempotentlyRejectsReWeaving() throws Exception {
        final Path refRoot = resolveRefRoot();
        Assumptions.assumeTrue(
                refRoot != null && Files.isDirectory(refRoot),
                "TURBOISM_CUBISM_REF_ROOT / TURBOISM_CUBISM_REF not configured");

        final List<HostArtifactDigest> reviewed = ReviewedHostArtifacts.all();
        assertTrue(!reviewed.isEmpty(), "expected reviewed Cubism Editor releases");

        int verifiedCount = 0;
        for (final HostArtifactDigest expectedDigest : reviewed) {
            final String version =
                    ReviewedHostArtifacts.cubismVersionOf(expectedDigest).orElseThrow();
            final Path jarPath = refRoot.resolve(version).resolve("Live2D_Cubism.jar");
            assertTrue(Files.isRegularFile(jarPath), "missing reviewed JAR for " + version + ": " + jarPath);

            final HostArtifactDigest actualDigest = HostArtifactDigestCache.cached(jarPath);
            final DocumentArchiveHostProfile profile =
                    DocumentArchiveHostProfile.forArtifact(actualDigest).orElseThrow();
            assertEquals(version, profile.editorVersion());

            final String owner = profile.formatCheckOwner();
            final byte[] originalBytes = readClassBytes(jarPath, owner);
            final ProtectionDomain validDomain = protectionDomainOf(jarPath);
            final ProtectionDomain wrongDomain = protectionDomainOf(jarPath.resolveSibling("Other.jar"));

            try (URLClassLoader hostLoader = new URLClassLoader(
                            new URL[] {jarPath.toUri().toURL()}, getClass().getClassLoader());
                    URLClassLoader wrongLoader = new URLClassLoader(
                            new URL[] {jarPath.toUri().toURL()}, getClass().getClassLoader())) {
                final List<String> diagnostics = new ArrayList<>();
                final DocumentFormatCheckTransformer transformer =
                        new DocumentFormatCheckTransformer(profile, hostLoader, jarPath, diagnostics::add);

                // Wrong ClassLoader must be rejected fail-closed.
                assertNull(
                        transformer.transform(null, wrongLoader, owner, null, validDomain, originalBytes),
                        "wrong loader must be rejected on " + version);
                assertTrue(
                        diagnostics.stream().anyMatch(d -> d.contains("DOCUMENT_ARCHIVE_FORMAT_LOADER_MISMATCH")),
                        "expected loader mismatch diagnostic on " + version + ": " + diagnostics);
                diagnostics.clear();

                // Wrong artifact ProtectionDomain must be rejected fail-closed.
                assertNull(
                        transformer.transform(null, hostLoader, owner, null, wrongDomain, originalBytes),
                        "wrong artifact path must be rejected on " + version);
                assertTrue(
                        diagnostics.stream().anyMatch(d -> d.contains("DOCUMENT_ARCHIVE_FORMAT_ARTIFACT_MISMATCH")),
                        "expected artifact mismatch diagnostic on " + version + ": " + diagnostics);
                diagnostics.clear();

                // Real host bytecode weaves cleanly.
                final byte[] woven = transformer.transform(null, hostLoader, owner, null, validDomain, originalBytes);
                assertNotNull(woven, "expected woven bytecode on " + version + "; diagnostics=" + diagnostics);
                assertTrue(diagnostics.isEmpty(), "unexpected diagnostics on " + version + ": " + diagnostics);

                final Set<String> bridgeCalls = collectBridgeInvocations(woven);
                assertEquals(
                        Set.of("isStandaloneProjectFile", "isStandaloneModelFile", "isStandaloneAnimationFile"),
                        bridgeCalls,
                        "expected all three standalone format bridge calls on " + version);

                // Idempotent re-weave rejection: already-woven bytes must fail the expectedShapeSha256 gate.
                final byte[] reWoven = transformer.transform(null, hostLoader, owner, null, validDomain, woven);
                assertNull(reWoven, "re-weaving already-woven bytes must be rejected on " + version);
                assertTrue(
                        diagnostics.stream()
                                .anyMatch(d -> d.contains("DOCUMENT_ARCHIVE_FORMAT_CONTRACT_SHAPE_MISMATCH")),
                        "expected shape mismatch diagnostic on re-weave for " + version + ": " + diagnostics);
                diagnostics.clear();

                // Deactivation must suppress further transformations.
                transformer.deactivate();
                assertNull(
                        transformer.transform(null, hostLoader, owner, null, validDomain, originalBytes),
                        "deactivated transformer must not transform on " + version);
                assertTrue(diagnostics.isEmpty());
            }
            verifiedCount++;
        }
        assertEquals(reviewed.size(), verifiedCount, "expected all reviewed Cubism JARs to be verified");
    }

    private static Path resolveRefRoot() {
        for (final String candidate : new String[] {
            System.getProperty("turboism.cubismRefRoot"),
            System.getenv("TURBOISM_CUBISM_REF_ROOT"),
            System.getenv("TURBOISM_CUBISM_REF")
        }) {
            if (candidate != null && !candidate.isBlank()) {
                return Path.of(candidate.trim());
            }
        }
        return null;
    }

    private static byte[] readClassBytes(final Path jarPath, final String internalName) throws IOException {
        try (JarFile jar = new JarFile(jarPath.toFile())) {
            final JarEntry entry = jar.getJarEntry(internalName + ".class");
            assertNotNull(entry, "missing class " + internalName + " in " + jarPath);
            try (InputStream in = jar.getInputStream(entry)) {
                return in.readAllBytes();
            }
        }
    }

    private static ProtectionDomain protectionDomainOf(final Path jarPath) throws Exception {
        final CodeSource source = new CodeSource(jarPath.toUri().toURL(), (Certificate[]) null);
        return new ProtectionDomain(source, null);
    }

    private static Set<String> collectBridgeInvocations(final byte[] classBytes) {
        final Set<String> invoked = new LinkedHashSet<>();
        new ClassReader(classBytes)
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
                                            final String desc,
                                            final boolean isInterface) {
                                        if (opcode == Opcodes.INVOKESTATIC && BRIDGE_OWNER.equals(owner)) {
                                            invoked.add(methodName);
                                        }
                                    }
                                };
                            }
                        },
                        0);
        return invoked;
    }
}
