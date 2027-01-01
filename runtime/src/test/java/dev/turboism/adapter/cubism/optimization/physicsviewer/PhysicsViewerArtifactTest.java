package dev.turboism.adapter.cubism.optimization.physicsviewer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies the physics-viewer weave against every reviewed Cubism artifact present in the configured
 * reference directory: both owners are rewritten, the render-rate cap lands immediately above the
 * panel setter, the attribute-panel loop keeps its repaint, and woven bytes are refused when offered
 * again.
 */
@ReviewedCubismArtifactTest
final class PhysicsViewerArtifactTest {

    private static final String REF_DIR_PROPERTY = "turboism.test.cubismRefDir";
    private static final String REF_DIR_ENV = "TURBOISM_CUBISM_REF";
    private static final String ARCH_REFERENCE_SUFFIX = ".local/share/cubism-reference";
    private static final String USER_HOME_PROPERTY = "user.home";
    private static final String CUBISM_JAR = "Live2D_Cubism.jar";
    private static final String JAR_EXTENSION = ".jar";
    private static final String CLASS_EXTENSION = ".class";
    private static final int MAX_WALK_DEPTH = 10;
    private static final int APPLIED_SITES_PER_OWNER = 1;
    private static final String MIN_CALL = "java/lang/Math/min";

    @Test
    void everyConfiguredReviewedArtifactIsRewrittenAndRefusesWovenBytes() throws Exception {
        final Path root = referenceRoot();
        int presentArtifacts = 0;
        int expectedRewritten = 0;
        int skippedEmptyTarget = 0;
        int rewritten = 0;
        for (final String version : ReviewedHostArtifacts.reviewedCubismVersions()) {
            final Path artifact = resolveVersionArtifact(root, version);
            if (artifact == null) {
                continue;
            }
            presentArtifacts++;
            final var resolved = PhysicsViewerTarget.of(HostArtifactDigest.from(artifact));
            if (resolved.isEmpty()) {
                skippedEmptyTarget++;
                continue;
            }
            expectedRewritten++;
            final PhysicsViewerTarget target = resolved.orElseThrow();
            final Map<String, byte[]> references = new LinkedHashMap<>();
            for (final String owner : target.rewrittenOwners()) {
                references.put(owner, readClassBytes(artifact, owner));
            }
            try (URLClassLoader loader = hostLoader(artifact.getParent());
                    URLClassLoader wrongLoader = hostLoader(artifact.getParent())) {
                final PhysicsViewerTransformer transformer =
                        new PhysicsViewerTransformer(loader, artifact, references, target);
                final ProtectionDomain domain = protectionDomain(artifact);

                for (final String owner : target.rewrittenOwners()) {
                    final byte[] bytes = references.get(owner);
                    assertNull(
                            transformer.transform(null, wrongLoader, owner, null, domain, bytes),
                            version + ": " + owner);
                    final byte[] woven = transformer.transform(null, loader, owner, null, domain, bytes);
                    assertNotNull(woven, version + ": " + owner + " " + transformer.failure());
                    assertNull(transformer.failure(), version + ": " + owner);
                    assertEquals(APPLIED_SITES_PER_OWNER, transformer.matchesFor(owner), version + ": " + owner);
                    new ClassReader(woven).accept(new ClassVisitor(Opcodes.ASM9) {}, 0);
                    final PhysicsViewerTransformer repeat =
                            new PhysicsViewerTransformer(loader, artifact, references, target);
                    assertEquals(
                            null,
                            repeat.transform(null, loader, owner, null, domain, woven),
                            version + ": woven bytes must be refused");
                    assertNotNull(repeat.failure(), version + ": " + owner);
                }
                assertEquals(PhysicsViewerTarget.EXPECTED_MATCHES, transformer.matches(), version);
                assertEquals(PhysicsViewerTarget.EXPECTED_TOTAL_SITES, transformer.sites(), version);

                final PhysicsViewerTransformer second =
                        new PhysicsViewerTransformer(loader, artifact, references, target);
                assertFpsCapPrecedesThePanelSetter(
                        second.transform(
                                null, loader, target.viewerOwner(), null, domain, references.get(target.viewerOwner())),
                        target,
                        version);
                assertPanelLoopRepaintsOnlyAfterTheChangeCheck(
                        second.transform(
                                null,
                                loader,
                                target.attributePanelOwner(),
                                null,
                                domain,
                                references.get(target.attributePanelOwner())),
                        target,
                        version);
                rewritten++;
            }
        }
        assertTrue(expectedRewritten > 0, "reference directory resolved no configured physics-viewer artifact");
        assertEquals(
                expectedRewritten,
                rewritten,
                "every configured reviewed artifact present in the reference directory must be rewritten");
        if (presentArtifacts == ReviewedHostArtifacts.reviewedCubismVersions().size()) {
            assertTrue(
                    skippedEmptyTarget > 0,
                    "expected reviewed artifacts without a physics-viewer target to be skipped");
        }
    }

    private static void assertFpsCapPrecedesThePanelSetter(
            final byte[] woven, final PhysicsViewerTarget target, final String version) {
        assertNotNull(woven, version + ": " + "viewer weave refused");
        final int[] setterCalls = {0};
        final int[] cappedCalls = {0};
        final String[] previousCall = {null};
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
                                if (!target.fpsApplyMethod().equals(name)
                                        || !PhysicsViewerTarget.FPS_APPLY_DESCRIPTOR.equals(descriptor)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String method,
                                            final String callDescriptor,
                                            final boolean isInterface) {
                                        if (opcode == Opcodes.INVOKEVIRTUAL
                                                && PhysicsViewerTarget.GL_PANEL_OWNER.equals(owner)
                                                && PhysicsViewerTarget.GL_FPS_SETTER_METHOD.equals(method)) {
                                            setterCalls[0]++;
                                            if (MIN_CALL.equals(previousCall[0])) {
                                                cappedCalls[0]++;
                                            }
                                        }
                                        previousCall[0] = owner + "/" + method;
                                    }
                                };
                            }
                        },
                        0);
        assertEquals(1, setterCalls[0], version + ": the panel setter must be called once");
        assertEquals(1, cappedCalls[0], version + ": the setter argument must pass through the cap");
    }

    private static void assertPanelLoopRepaintsOnlyAfterTheChangeCheck(
            final byte[] woven, final PhysicsViewerTarget target, final String version) {
        assertNotNull(woven, version + ": " + "attribute panel weave refused");
        final boolean[] readsRows = {false};
        final boolean[] readsBorderPane = {false};
        final boolean[] comparesValues = {false};
        final boolean[] repaints = {false};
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
                                if (!target.parameterMapMethod().equals(name)
                                        || !PhysicsViewerTarget.PARAMETER_MAP_DESCRIPTOR.equals(descriptor)) {
                                    return null;
                                }
                                return new MethodVisitor(Opcodes.ASM9) {
                                    @Override
                                    public void visitFieldInsn(
                                            final int opcode,
                                            final String owner,
                                            final String fieldName,
                                            final String desc) {
                                        if (!target.attributePanelOwner().equals(owner)) {
                                            return;
                                        }
                                        if (target.parameterRowsField().equals(fieldName)) {
                                            readsRows[0] = true;
                                        }
                                        if (target.borderPaneField().equals(fieldName)) {
                                            readsBorderPane[0] = true;
                                        }
                                    }

                                    @Override
                                    public void visitInsn(final int opcode) {
                                        if (opcode == Opcodes.FCMPG) {
                                            comparesValues[0] = true;
                                        }
                                    }

                                    @Override
                                    public void visitMethodInsn(
                                            final int opcode,
                                            final String owner,
                                            final String method,
                                            final String callDescriptor,
                                            final boolean isInterface) {
                                        if (opcode == Opcodes.INVOKEVIRTUAL
                                                && PhysicsViewerTarget.BORDER_PANE_OWNER.equals(owner)
                                                && PhysicsViewerTarget.REPAINT_METHOD.equals(method)) {
                                            repaints[0] = true;
                                        }
                                    }
                                };
                            }
                        },
                        0);
        assertTrue(readsRows[0], version + ": the fast path must iterate the reviewed row list");
        assertTrue(comparesValues[0], version + ": the fast path must compare the incoming value");
        assertTrue(readsBorderPane[0], version + ": the trailing repaint must read the reviewed pane");
        assertTrue(repaints[0], version + ": the trailing repaint must survive");
    }

    private static Path referenceRoot() {
        final String configured =
                System.getProperty(REF_DIR_PROPERTY, System.getenv().getOrDefault(REF_DIR_ENV, ""));
        assumeTrue(!configured.isBlank(), "exact Cubism reference directory not configured");
        final Path root = Path.of(configured);
        assumeTrue(Files.isDirectory(root), "reference directory absent: " + root);
        return root;
    }

    private static Path resolveVersionArtifact(final Path root, final String version) throws IOException {
        final Path direct = root.resolve(version).resolve(CUBISM_JAR);
        if (Files.isRegularFile(direct)) {
            return direct;
        }
        final Path referenceBase = Path.of(System.getProperty(USER_HOME_PROPERTY), ARCH_REFERENCE_SUFFIX, version);
        if (!Files.isDirectory(referenceBase)) {
            return null;
        }
        try (var stream = Files.walk(referenceBase, MAX_WALK_DEPTH)) {
            return stream.filter(path -> Files.isRegularFile(path)
                            && CUBISM_JAR.equals(path.getFileName().toString()))
                    .findFirst()
                    .orElse(null);
        }
    }

    private static URLClassLoader hostLoader(final Path jarDir) throws IOException {
        final List<URL> urls = new ArrayList<>();
        try (var files = Files.walk(jarDir, 2)) {
            for (final Path file : files.toList()) {
                if (Files.isRegularFile(file) && file.toString().endsWith(JAR_EXTENSION)) {
                    urls.add(file.toUri().toURL());
                }
            }
        }
        return new URLClassLoader(urls.toArray(URL[]::new), ClassLoader.getPlatformClassLoader());
    }

    private static byte[] readClassBytes(final Path jarPath, final String internalName) throws IOException {
        final String entryName = internalName + CLASS_EXTENSION;
        try (JarFile jarFile = new JarFile(jarPath.toFile(), false)) {
            final JarEntry entry = jarFile.getJarEntry(entryName);
            assertNotNull(entry, "missing class entry " + entryName + " in " + jarPath);
            try (InputStream in = jarFile.getInputStream(entry)) {
                return in.readAllBytes();
            }
        }
    }

    private static ProtectionDomain protectionDomain(final Path artifact) throws IOException {
        final URL url = artifact.toAbsolutePath().normalize().toUri().toURL();
        return new ProtectionDomain(new CodeSource(url, (Certificate[]) null), null);
    }
}
