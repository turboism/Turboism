package dev.turboism.adapter.cubism.optimization;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.ReviewedHostContract.Bound;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract.Candidate;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract.MethodShapeSpec;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract.MethodSignatureSpec;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract.Refused;
import dev.turboism.adapter.cubism.optimization.ReviewedHostContract.Resolution;
import dev.turboism.mapping.verification.BytecodeContractTable;
import dev.turboism.mapping.verification.CubismEditorReleaseDetector;
import dev.turboism.mapping.verification.HostIdentityProbe;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;

/**
 * Synthetic evidence tests for {@link ReviewedHostContract}: minimal jars carry a real
 * declaration class and reviewed target-class names, so repackaging, unknown declarations,
 * absent targets and ambiguity are exercised without a host.
 */
class ReviewedHostContractTest {

    private static final String ANCHOR = "com/live2d/cubism/CEAppCtrl.class";
    private static final String DECLARATION = "com/live2d/cubism/h.class";
    private static final String REVIEWED_VERSION = "5.3.02";
    private static final int REVIEWED_BUILD = 503020001;
    private static final String UNKNOWN_VERSION = "5.9.99";
    private static final int UNKNOWN_BUILD = 509990001;
    private static final String ZERO_DAY_VERSION = "5.3.06";
    private static final int ZERO_DAY_BUILD = 503060001;
    private static final String SHAPED_OWNER = "feature/Shaped";
    private static final String SHAPED_METHOD = "tick";
    private static final String SHAPED_DESCRIPTOR = "(II)I";

    @TempDir
    Path tempDir;

    @Test
    void reviewedDeclarationBindsDespiteResourceRepackaging() throws Exception {
        final List<Candidate<String>> candidates = List.of(candidate(REVIEWED_VERSION));
        final Path original = hostJar(REVIEWED_VERSION, REVIEWED_BUILD, targetClasses(), Map.of());
        final Path repacked = hostJar(
                REVIEWED_VERSION,
                REVIEWED_BUILD,
                targetClasses(),
                Map.of(
                        "META-INF/extra-resource.txt",
                        "resource".getBytes(),
                        "com/live2d/cubism/notes.txt",
                        "reordered".getBytes()));

        final Resolution<String> first = ReviewedHostContract.resolve(original, candidates);
        final Resolution<String> second = ReviewedHostContract.resolve(repacked, candidates);
        assertInstanceOf(Bound.class, first);
        assertInstanceOf(Bound.class, second);
        assertEquals(REVIEWED_VERSION, ((Bound<String>) second).sourceVersion());
        assertTrue(((Bound<String>) second).declaredRelease());
        assertFalse(((Bound<String>) first)
                .probe()
                .identity()
                .orElseThrow()
                .artifact()
                .equals(((Bound<String>) second)
                        .probe()
                        .identity()
                        .orElseThrow()
                        .artifact()));
    }

    @Test
    void declaredSelfConsistentUnknownVersionBindsUniqueContract() throws Exception {
        final Path jar = hostJar(UNKNOWN_VERSION, UNKNOWN_BUILD, targetClasses(), Map.of());
        final Resolution<String> resolution = ReviewedHostContract.resolve(jar, List.of(candidate(REVIEWED_VERSION)));
        final Bound<String> bound = assertInstanceOf(Bound.class, resolution);
        assertFalse(bound.declaredRelease());
        assertEquals(REVIEWED_VERSION, bound.sourceVersion());
        assertEquals(UNKNOWN_VERSION, bound.probe().identity().orElseThrow().version());
        assertEquals(UNKNOWN_BUILD, bound.probe().identity().orElseThrow().build());
    }

    @Test
    void unreviewedBuildBindsWhenTheReviewedMethodShapeIsUnchanged() throws Exception {
        final byte[] reviewed = shapedClassBytes(SHAPED_OWNER, "reviewed", false);
        final byte[] patched = shapedClassBytes(SHAPED_OWNER, "patched", false);
        final Path jar = hostJar(ZERO_DAY_VERSION, ZERO_DAY_BUILD, Map.of(SHAPED_OWNER + ".class", patched), Map.of());

        final Bound<String> bound =
                assertInstanceOf(Bound.class, ReviewedHostContract.resolve(jar, List.of(shapedCandidate(reviewed))));
        assertFalse(bound.declaredRelease());
        assertEquals("5.3.04", bound.sourceVersion());
        assertEquals(List.of("5.3.04"), bound.matchedVersions());
        assertEquals(ZERO_DAY_VERSION, bound.probe().identity().orElseThrow().version());
    }

    @Test
    void unreviewedBuildWithChangedTargetInstructionIsRefused() throws Exception {
        final byte[] reviewed = shapedClassBytes(SHAPED_OWNER, "reviewed", false);
        final byte[] changed = shapedClassBytes(SHAPED_OWNER, "changed", true);
        final Path jar = hostJar(ZERO_DAY_VERSION, ZERO_DAY_BUILD, Map.of(SHAPED_OWNER + ".class", changed), Map.of());

        final Refused<?> refused =
                assertInstanceOf(Refused.class, ReviewedHostContract.resolve(jar, List.of(shapedCandidate(reviewed))));
        assertTrue(refused.reason().contains("shape mismatch"), refused.reason());
    }

    @Test
    void absentTargetWithoutMethodShapeIsRefused() throws Exception {
        final Path jar = hostJar(
                ZERO_DAY_VERSION,
                ZERO_DAY_BUILD,
                Map.of("feature/Other.class", classBytes("feature/Other", "x")),
                Map.of());
        final Refused<?> refused = assertInstanceOf(
                Refused.class,
                ReviewedHostContract.resolve(jar, List.of(new Candidate<>("5.3.04", "shaped", List.of(SHAPED_OWNER)))));
        assertTrue(refused.reason().contains("absent"), refused.reason());
    }

    @Test
    void ambiguousMethodShapeMatchesRefuse() throws Exception {
        final byte[] reviewed = shapedClassBytes(SHAPED_OWNER, "reviewed", false);
        final byte[] patched = shapedClassBytes(SHAPED_OWNER, "patched", false);
        final List<String> targets = List.of(SHAPED_OWNER);
        final List<MethodShapeSpec> shapes = List.of(shapeSpec(reviewed));
        final List<Candidate<String>> candidates = List.of(
                new Candidate<>("5.3.03", "contract-a", targets, shapes),
                new Candidate<>("5.3.04", "contract-b", targets, shapes));
        final Path jar = hostJar(ZERO_DAY_VERSION, ZERO_DAY_BUILD, Map.of(SHAPED_OWNER + ".class", patched), Map.of());

        final Refused<?> refused = assertInstanceOf(Refused.class, ReviewedHostContract.resolve(jar, candidates));
        assertTrue(refused.reason().contains("ambiguous"), refused.reason());
    }

    @Test
    void reviewedReleaseCannotBorrowAnotherGenerationsContract() throws Exception {
        final Path jar = hostJar(REVIEWED_VERSION, REVIEWED_BUILD, targetClasses(), Map.of());
        final Refused<?> refused =
                assertInstanceOf(Refused.class, ReviewedHostContract.resolve(jar, List.of(candidate("5.2.03"))));
        assertTrue(refused.reason().contains("no reviewed target contract for declared release"));
    }

    @Test
    void artifactReplacementAfterIdentityProbeRefusesMatchingTargets() throws Exception {
        final Path original = hostJar(REVIEWED_VERSION, REVIEWED_BUILD, targetClasses(), Map.of());
        final Path replacement = hostJar(UNKNOWN_VERSION, UNKNOWN_BUILD, targetClasses(), Map.of());
        final HostIdentityProbe identity = CubismEditorReleaseDetector.probe(original);
        Files.copy(replacement, original, StandardCopyOption.REPLACE_EXISTING);

        final Refused<?> refused = assertInstanceOf(
                Refused.class,
                ReviewedHostContract.resolve(original, List.of(candidate(REVIEWED_VERSION)), ignored -> identity));
        assertTrue(refused.reason().contains("changed during contract inspection"));
    }

    @Test
    void installerCannotReuseAStaleBindingAfterRepackaging() throws Exception {
        final Path original = hostJar(REVIEWED_VERSION, REVIEWED_BUILD, targetClasses(), Map.of());
        final List<Candidate<String>> candidates = List.of(candidate(REVIEWED_VERSION));
        final Bound<?> bound = assertInstanceOf(Bound.class, ReviewedHostContract.resolve(original, candidates));
        bound.requireUnchanged(original);

        final Path repacked = hostJar(
                REVIEWED_VERSION, REVIEWED_BUILD, targetClasses(), Map.of("repacked-resource.txt", new byte[] {1}));
        Files.copy(repacked, original, StandardCopyOption.REPLACE_EXISTING);
        assertThrows(IllegalStateException.class, () -> bound.requireUnchanged(original));

        // A fresh probe admits the same release again; this guard pins a snapshot,
        // not the set of whole-archive hashes that the product accepts.
        final Bound<?> refreshed = assertInstanceOf(Bound.class, ReviewedHostContract.resolve(original, candidates));
        refreshed.requireUnchanged(original);
        assertEquals(REVIEWED_VERSION, refreshed.sourceVersion());
    }

    @Test
    void absentTargetRefusesOnlyTheAlteredContract() throws Exception {
        final Map<String, byte[]> altered = targetClasses();
        altered.remove("feature/Two.class");
        final Path jar = hostJar(REVIEWED_VERSION, REVIEWED_BUILD, altered, Map.of());

        final Resolution<String> refused = ReviewedHostContract.resolve(jar, List.of(candidate(REVIEWED_VERSION)));
        assertInstanceOf(Refused.class, refused);
        assertTrue(((Refused<String>) refused).reason().contains("altered"));

        // A sibling hook declaring only the present class still binds on the same jar.
        final List<Candidate<String>> sibling =
                List.of(new Candidate<>(REVIEWED_VERSION, "sibling", List.of("feature/One")));
        assertInstanceOf(Bound.class, ReviewedHostContract.resolve(jar, sibling));
    }

    @Test
    void missingDeclarationRefusesEvenWhenTargetsExist() throws Exception {
        final Map<String, byte[]> entries = targetClasses();
        final Path jar = rawJar(entries, Map.of(), List.of());
        final Resolution<String> resolution = ReviewedHostContract.resolve(jar, List.of(candidate(REVIEWED_VERSION)));
        assertInstanceOf(Refused.class, resolution);
        assertTrue(((Refused<String>) resolution).reason().contains("DECLARATION_MISSING"));
    }

    @Test
    void malformedDeclarationRefusesEvenWhenTargetsExist() throws Exception {
        final Path jar = hostJarWithDeclarationBytes(new byte[] {0, 1, 2, 3}, targetClasses());
        final Resolution<String> resolution = ReviewedHostContract.resolve(jar, List.of(candidate(REVIEWED_VERSION)));
        assertInstanceOf(Refused.class, resolution);
        assertTrue(((Refused<String>) resolution).reason().contains("DECLARATION"));
    }

    @Test
    void conflictingDeclarationsRefuseEvenWhenTargetsExist() throws Exception {
        final Map<String, byte[]> classes = targetClasses();
        classes.put("com/live2d/cubism/a.class", declarationBytes("a", "5.3.02", 503020001));
        classes.put("com/live2d/cubism/b.class", declarationBytes("b", "5.3.03", 503030001));
        final Path jar = rawJar(classes, Map.of(), List.of());
        final Resolution<String> resolution = ReviewedHostContract.resolve(jar, List.of(candidate(REVIEWED_VERSION)));
        assertInstanceOf(Refused.class, resolution);
        assertTrue(((Refused<String>) resolution).reason().contains("DECLARATION_AMBIGUOUS"));
    }

    @Test
    void distinctMatchingContractsAreAmbiguousAndRefuse() throws Exception {
        final List<Candidate<String>> candidates = List.of(
                new Candidate<>("5.3.02", "contract-a", List.of("feature/One")),
                new Candidate<>("5.3.03", "contract-b", List.of("feature/Two")));
        final Path jar = hostJar(UNKNOWN_VERSION, UNKNOWN_BUILD, targetClasses(), Map.of());
        final Resolution<String> resolution = ReviewedHostContract.resolve(jar, candidates);
        assertInstanceOf(Refused.class, resolution);
        assertTrue(((Refused<String>) resolution).reason().contains("ambiguous"));
    }

    @Test
    void equalContractsBehindEqualTargetsMergeIntoOneBinding() throws Exception {
        final List<String> targets = List.of("feature/One", "feature/Two");
        final List<Candidate<String>> candidates =
                List.of(new Candidate<>("5.3.02", "shared", targets), new Candidate<>("5.3.03", "shared", targets));
        final Path jar = hostJar(UNKNOWN_VERSION, UNKNOWN_BUILD, targetClasses(), Map.of());
        final Resolution<String> resolution = ReviewedHostContract.resolve(jar, candidates);
        final Bound<String> bound = assertInstanceOf(Bound.class, resolution);
        assertEquals(List.of("5.3.02", "5.3.03"), bound.matchedVersions());
        assertEquals("shared", bound.contract());
    }

    @Test
    void nonCubismAndUnreadableArtifactsRefuseBeforeInspection() throws Exception {
        final Path foreign =
                rawJar(Map.of("other/Type.class", classBytes("other/Type", "x")), Map.of(), List.of(), false);
        final Refused<?> notCubism = assertInstanceOf(
                Refused.class, ReviewedHostContract.resolve(foreign, List.of(candidate(REVIEWED_VERSION))));
        assertTrue(notCubism.reason().contains("NOT_CUBISM"));
        final Refused<?> unreadable = assertInstanceOf(
                Refused.class,
                ReviewedHostContract.resolve(tempDir.resolve("absent.jar"), List.of(candidate(REVIEWED_VERSION))));
        assertTrue(unreadable.reason().contains("UNREADABLE"));
    }

    @Test
    void candidatesMustNameAtLeastOneTargetClass() {
        assertThrows(IllegalArgumentException.class, () -> new Candidate<>(REVIEWED_VERSION, "empty", List.of()));
    }

    @Test
    void absentTargetWithAnUnchangedMethodShapeStillBinds() throws Exception {
        final byte[] reviewed = shapedClassBytes(SHAPED_OWNER, "reviewed", false);
        final Candidate<String> candidate = new Candidate<>(
                "5.3.04", "shaped", List.of(SHAPED_OWNER, "feature/Absent"), List.of(shapeSpec(reviewed)));
        final Path jar = hostJar(ZERO_DAY_VERSION, ZERO_DAY_BUILD, Map.of(SHAPED_OWNER + ".class", reviewed), Map.of());

        final Refused<?> refused =
                assertInstanceOf(Refused.class, ReviewedHostContract.resolve(jar, List.of(candidate)));
        assertTrue(refused.reason().contains("feature/Absent absent"), refused.reason());
    }

    @Test
    void methodShapeOwnerMustBeADeclaredTargetClass() {
        assertThrows(
                IllegalArgumentException.class,
                () -> new Candidate<>(
                        REVIEWED_VERSION,
                        "mismatched",
                        List.of("feature/One"),
                        List.of(new MethodShapeSpec(
                                SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR, List.of("op:96")))));
        assertThrows(
                IllegalArgumentException.class,
                () -> new Candidate<>(
                        REVIEWED_VERSION,
                        "mismatched-method",
                        List.of("feature/One"),
                        List.of(),
                        List.of(new MethodSignatureSpec(SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR))));
    }

    @Test
    void requiredMethodSignaturesDisambiguateStructuralCollisions() throws Exception {
        final byte[] shaped = shapedClassBytes(SHAPED_OWNER, "v2", false);
        final byte[] collision = classBytes("feature/Other", "collision");
        final Path jar = hostJar(
                ZERO_DAY_VERSION,
                ZERO_DAY_BUILD,
                Map.of(SHAPED_OWNER + ".class", shaped, "feature/Other.class", collision),
                Map.of());
        final List<Candidate<String>> candidates = List.of(
                new Candidate<>(
                        "5.2.03",
                        "legacy",
                        List.of("feature/Other"),
                        List.of(),
                        List.of(new MethodSignatureSpec("feature/Other", SHAPED_METHOD, SHAPED_DESCRIPTOR))),
                new Candidate<>(
                        "5.3.05",
                        "modern",
                        List.of(SHAPED_OWNER),
                        List.of(),
                        List.of(new MethodSignatureSpec(SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR))));

        final Bound<String> bound = assertInstanceOf(Bound.class, ReviewedHostContract.resolve(jar, candidates));
        assertEquals("5.3.05", bound.sourceVersion());
        assertEquals("modern", bound.contract());
    }

    @Test
    void equivalentContractsBehindEqualTargetsMergeInStructuralBinding() throws Exception {
        final record VersionedContract(String version, String selector)
                implements EquivalentContract<VersionedContract> {
            @Override
            public boolean sameContract(final VersionedContract other) {
                return other != null && selector.equals(other.selector);
            }
        }
        final List<String> targets = List.of("feature/One", "feature/Two");
        final List<Candidate<VersionedContract>> candidates = List.of(
                new Candidate<>("5.3.04", new VersionedContract("5.3.04", "shared-selector"), targets),
                new Candidate<>("5.3.05", new VersionedContract("5.3.05", "shared-selector"), targets));
        final Path jar = hostJar(ZERO_DAY_VERSION, ZERO_DAY_BUILD, targetClasses(), Map.of());

        final Bound<VersionedContract> bound =
                assertInstanceOf(Bound.class, ReviewedHostContract.resolve(jar, candidates));
        assertEquals(List.of("5.3.04", "5.3.05"), bound.matchedVersions());
        assertEquals("shared-selector", bound.contract().selector());
    }

    private Candidate<String> candidate(final String version) {
        return new Candidate<>(version, "feature-" + version, List.of("feature/One", "feature/Two"));
    }

    private static Candidate<String> shapedCandidate(final byte[] reviewed) {
        return new Candidate<>("5.3.04", "shaped", List.of(SHAPED_OWNER), List.of(shapeSpec(reviewed)));
    }

    private static MethodShapeSpec shapeSpec(final byte[] reviewed) {
        final List<String> shape = ReviewedMethodShape.read(reviewed, SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR);
        return new MethodShapeSpec(SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR, shape);
    }

    private static Map<String, byte[]> targetClasses() {
        final Map<String, byte[]> classes = new LinkedHashMap<>();
        classes.put("feature/One.class", classBytes("feature/One", "one"));
        classes.put("feature/Two.class", classBytes("feature/Two", "two"));
        return classes;
    }

    private Path hostJar(
            final String version,
            final int build,
            final Map<String, byte[]> classes,
            final Map<String, byte[]> resources)
            throws IOException {
        return rawJar(classes, resources, List.of(declarationBytes("h", version, build)));
    }

    private Path hostJarWithDeclarationBytes(final byte[] declaration, final Map<String, byte[]> classes)
            throws IOException {
        final Path jar = Files.createTempFile(tempDir, "host-", ".jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            put(out, ANCHOR, classBytes("com/live2d/cubism/CEAppCtrl", "anchor"));
            put(out, DECLARATION, declaration);
            for (final Map.Entry<String, byte[]> entry : classes.entrySet()) {
                put(out, entry.getKey(), entry.getValue());
            }
        }
        return jar;
    }

    private Path rawJar(
            final Map<String, byte[]> classes, final Map<String, byte[]> resources, final List<byte[]> declarations)
            throws IOException {
        return rawJar(classes, resources, declarations, true);
    }

    private Path rawJar(
            final Map<String, byte[]> classes,
            final Map<String, byte[]> resources,
            final List<byte[]> declarations,
            final boolean cubismAnchor)
            throws IOException {
        final Path jar = Files.createTempFile(tempDir, "host-", ".jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            if (cubismAnchor) {
                put(out, ANCHOR, classBytes("com/live2d/cubism/CEAppCtrl", "anchor"));
            }
            for (final byte[] declaration : declarations) {
                put(out, DECLARATION, declaration);
            }
            for (final Map.Entry<String, byte[]> entry : classes.entrySet()) {
                put(out, entry.getKey(), entry.getValue());
            }
            for (final Map.Entry<String, byte[]> entry : resources.entrySet()) {
                put(out, entry.getKey(), entry.getValue());
            }
        }
        return jar;
    }

    private static void put(final JarOutputStream out, final String name, final byte[] bytes) throws IOException {
        out.putNextEntry(new JarEntry(name));
        out.write(bytes);
        out.closeEntry();
    }

    private static byte[] declarationBytes(final String internalName, final String version, final int build) {
        final ClassWriter writer = new ClassWriter(0);
        writer.visit(
                Opcodes.V17,
                Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL,
                "com/live2d/cubism/" + internalName,
                null,
                "java/lang/Object",
                null);
        writer.visitField(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                        "PRODUCT",
                        "Ljava/lang/String;",
                        null,
                        "Live2D Cubism Editor")
                .visitEnd();
        writer.visitField(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                        "VERSION",
                        "Ljava/lang/String;",
                        null,
                        version)
                .visitEnd();
        writer.visitField(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                        "DATE",
                        "Ljava/lang/String;",
                        null,
                        "2026/06/16")
                .visitEnd();
        writer.visitField(Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL, "BUILD", "I", null, build)
                .visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] classBytes(final String internalName, final String marker) {
        final ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, internalName, null, "java/lang/Object", null);
        writer.visitField(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                        "MARKER",
                        "Ljava/lang/String;",
                        null,
                        marker)
                .visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] shapedClassBytes(
            final String internalName, final String marker, final boolean alteredInstruction) {
        final ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_FINAL, internalName, null, "java/lang/Object", null);
        writer.visitField(
                        Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
                        "MARKER",
                        "Ljava/lang/String;",
                        null,
                        marker)
                .visitEnd();
        final var method = writer.visitMethod(
                Opcodes.ACC_PUBLIC | Opcodes.ACC_STATIC, SHAPED_METHOD, SHAPED_DESCRIPTOR, null, null);
        method.visitCode();
        method.visitVarInsn(Opcodes.ILOAD, 0);
        method.visitVarInsn(Opcodes.ILOAD, 1);
        method.visitInsn(alteredInstruction ? Opcodes.ISUB : Opcodes.IADD);
        method.visitInsn(Opcodes.IRETURN);
        method.visitMaxs(2, 2);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void jsonBytecodeContractFeedsMethodShapeSpecsIntoHostResolution() throws Exception {
        final byte[] reviewed = shapedClassBytes(SHAPED_OWNER, "reviewed", false);
        final byte[] patched = shapedClassBytes(SHAPED_OWNER, "patched", false);
        final byte[] changed = shapedClassBytes(SHAPED_OWNER, "changed", true);

        final List<String> shape = ReviewedMethodShape.read(reviewed, SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR);
        final String shapeJson = shape.stream()
                .map(s -> "\"" + s + "\"")
                .reduce((a, b) -> a + ", " + b)
                .orElse("");
        final String contractJson = """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "synthetic-shaped",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.04",
                  "methods": {
                    "tick": {
                      "owner": "%s",
                      "method": "%s",
                      "descriptor": "%s",
                      "expectedShape": [%s]
                    }
                  }
                }
                """.formatted(SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR, shapeJson);

        final BytecodeContractTable.BytecodeContract contract =
                BytecodeContractTable.parse(contractJson, "synthetic-shaped");
        final List<MethodShapeSpec> specs = ReviewedMethodShape.methodShapeSpecs(contract, "5.3.04");
        assertEquals(1, specs.size());
        assertEquals(SHAPED_OWNER, specs.get(0).owner());

        final Candidate<String> candidate = new Candidate<>("5.3.04", "contract-5.3.04", List.of(SHAPED_OWNER), specs);

        final Path matchingJar =
                hostJar(ZERO_DAY_VERSION, ZERO_DAY_BUILD, Map.of(SHAPED_OWNER + ".class", patched), Map.of());
        final Bound<String> bound =
                assertInstanceOf(Bound.class, ReviewedHostContract.resolve(matchingJar, List.of(candidate)));
        assertEquals("5.3.04", bound.sourceVersion());

        final Path alteredJar =
                hostJar(ZERO_DAY_VERSION, ZERO_DAY_BUILD, Map.of(SHAPED_OWNER + ".class", changed), Map.of());
        final Refused<?> refused =
                assertInstanceOf(Refused.class, ReviewedHostContract.resolve(alteredJar, List.of(candidate)));
        assertTrue(refused.reason().contains("shape mismatch"), refused.reason());
    }

    @Test
    void resolveExpectedEnforcesDeclaredBaseAndOverrideShapesAndRejectsTamperedReference() {
        final byte[] baseBytes = shapedClassBytes(SHAPED_OWNER, "base", false);
        final byte[] overrideBytes = shapedClassBytes(SHAPED_OWNER, "override", true);
        final ClassWriter tamperedWriter = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        tamperedWriter.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, SHAPED_OWNER, null, "java/lang/Object", null);
        final var mv = tamperedWriter.visitMethod(Opcodes.ACC_PUBLIC, SHAPED_METHOD, SHAPED_DESCRIPTOR, null, null);
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ILOAD, 1);
        mv.visitVarInsn(Opcodes.ILOAD, 2);
        mv.visitInsn(Opcodes.IMUL);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(0, 0);
        mv.visitEnd();
        tamperedWriter.visitEnd();
        final byte[] tamperedBytes = tamperedWriter.toByteArray();

        final List<String> baseShape =
                ReviewedMethodShape.read(baseBytes, SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR);
        final List<String> overrideShape =
                ReviewedMethodShape.read(overrideBytes, SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR);
        final String baseJson = baseShape.stream()
                .map(s -> "\"" + s + "\"")
                .reduce((a, b) -> a + ", " + b)
                .orElse("");
        final String overrideJson = overrideShape.stream()
                .map(s -> "\"" + s + "\"")
                .reduce((a, b) -> a + ", " + b)
                .orElse("");
        final String contractJson =
                """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "synthetic-resolve-expected",
                  "status": "VERIFIED",
                  "cubismVersion": "5.0-5.3",
                  "methods": {
                    "tick": {
                      "owner": "%s",
                      "method": "%s",
                      "descriptor": "%s",
                      "expectedShape": [%s],
                      "overrides": {
                        "5.0.00..5.0.06": {
                          "expectedShape": [%s]
                        }
                      }
                    }
                  }
                }
                """.formatted(SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR, baseJson, overrideJson);

        final BytecodeContractTable.MethodContract contract = BytecodeContractTable.parse(
                        contractJson, "synthetic-resolve-expected")
                .method("tick");

        assertEquals(
                baseShape,
                ReviewedMethodShape.resolveExpected(
                        contract, baseBytes, SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR));
        assertEquals(
                overrideShape,
                ReviewedMethodShape.resolveExpected(
                        contract, overrideBytes, SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR));
        assertEquals(
                null,
                ReviewedMethodShape.resolveExpected(
                        contract, tamperedBytes, SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR));

        final BytecodeContractTable.MethodContract pinnedLegacy = contract.forVersion("5.0.03");
        assertEquals(
                overrideShape,
                ReviewedMethodShape.resolveExpected(
                        pinnedLegacy, overrideBytes, SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR));
        assertEquals(
                null,
                ReviewedMethodShape.resolveExpected(
                        pinnedLegacy, baseBytes, SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR));
    }

    @Test
    void firstMethodShapeMismatchReadsEachOwnerEntryOnce() throws Exception {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, SHAPED_OWNER, null, "java/lang/Object", null);
        for (final String methodName : List.of("alpha", "beta", "gamma")) {
            final var mv = writer.visitMethod(Opcodes.ACC_PUBLIC, methodName, "(II)I", null, null);
            mv.visitCode();
            mv.visitVarInsn(Opcodes.ILOAD, 1);
            mv.visitVarInsn(Opcodes.ILOAD, 2);
            mv.visitInsn(Opcodes.IADD);
            mv.visitInsn(Opcodes.IRETURN);
            mv.visitMaxs(0, 0);
            mv.visitEnd();
        }
        writer.visitEnd();
        final byte[] multiMethodBytes = writer.toByteArray();

        final ReviewedMethodShape.ClassShapes refShapes =
                ReviewedMethodShape.inspectClass(multiMethodBytes, SHAPED_OWNER);
        final List<MethodShapeSpec> specs = List.of(
                new MethodShapeSpec(SHAPED_OWNER, "alpha", "(II)I", refShapes.read("alpha", "(II)I")),
                new MethodShapeSpec(SHAPED_OWNER, "beta", "(II)I", refShapes.read("beta", "(II)I")),
                new MethodShapeSpec(SHAPED_OWNER, "gamma", "(II)I", refShapes.read("gamma", "(II)I")));
        final Candidate<String> candidate = new Candidate<>("5.3.04", "multi-method", List.of(SHAPED_OWNER), specs);

        final Path jarPath =
                hostJar(ZERO_DAY_VERSION, ZERO_DAY_BUILD, Map.of(SHAPED_OWNER + ".class", multiMethodBytes), Map.of());
        final Map<String, Integer> entryReads = new HashMap<>();
        try (JarFile countingJar = new JarFile(jarPath.toFile()) {
            @Override
            public synchronized InputStream getInputStream(final ZipEntry ze) throws IOException {
                entryReads.merge(ze.getName(), 1, Integer::sum);
                return super.getInputStream(ze);
            }
        }) {
            ReviewedMethodShape.clearCacheForTests();
            final long fingerprintsBefore = ReviewedMethodShape.fingerprintCountForTests();
            assertEquals(null, ReviewedHostContract.firstMethodShapeMismatch(countingJar, candidate));
            assertEquals(1, entryReads.getOrDefault(SHAPED_OWNER + ".class", 0));
            assertEquals(1L, ReviewedMethodShape.fingerprintCountForTests() - fingerprintsBefore);
        }
    }

    @Test
    void digestOnlyBytecodeContractFeedsMethodShapeSpecsAndEnforcesResolveExpected() throws Exception {
        final byte[] reviewed = shapedClassBytes(SHAPED_OWNER, "reviewed", false);
        final byte[] patched = shapedClassBytes(SHAPED_OWNER, "patched", false);
        final byte[] changed = shapedClassBytes(SHAPED_OWNER, "changed", true);

        final List<String> shape = ReviewedMethodShape.read(reviewed, SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR);
        final String digest = ReviewedMethodShape.digest(shape);
        final String contractJson = """
                {
                  "format": "turboism.bytecode.contract",
                  "schemaVersion": 1,
                  "contractId": "synthetic-digest-only",
                  "status": "VERIFIED",
                  "cubismVersion": "5.3.04",
                  "methods": {
                    "tick": {
                      "owner": "%s",
                      "method": "%s",
                      "descriptor": "%s",
                      "expectedShapeSha256": "%s"
                    }
                  }
                }
                """.formatted(SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR, digest);

        final BytecodeContractTable.BytecodeContract contract =
                BytecodeContractTable.parse(contractJson, "synthetic-digest-only");
        final BytecodeContractTable.MethodContract methodContract = contract.method("tick");
        assertEquals(
                shape,
                ReviewedMethodShape.resolveExpected(
                        methodContract, reviewed, SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR));
        assertEquals(
                null,
                ReviewedMethodShape.resolveExpected(
                        methodContract, changed, SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR));
        assertEquals(
                null,
                ReviewedMethodShape.resolveExpected(
                        methodContract, null, SHAPED_OWNER, SHAPED_METHOD, SHAPED_DESCRIPTOR));

        final List<MethodShapeSpec> specs = ReviewedMethodShape.methodShapeSpecs(contract, "5.3.04");
        assertEquals(1, specs.size());
        assertEquals(digest, specs.get(0).expectedShapeSha256());
        assertTrue(specs.get(0).expectedShape().isEmpty());

        final Candidate<String> candidate = new Candidate<>("5.3.04", "digest-5.3.04", List.of(SHAPED_OWNER), specs);

        final Path matchingJar =
                hostJar(ZERO_DAY_VERSION, ZERO_DAY_BUILD, Map.of(SHAPED_OWNER + ".class", patched), Map.of());
        final Bound<String> bound =
                assertInstanceOf(Bound.class, ReviewedHostContract.resolve(matchingJar, List.of(candidate)));
        assertEquals("5.3.04", bound.sourceVersion());

        final Path alteredJar =
                hostJar(ZERO_DAY_VERSION, ZERO_DAY_BUILD, Map.of(SHAPED_OWNER + ".class", changed), Map.of());
        final Refused<?> refused =
                assertInstanceOf(Refused.class, ReviewedHostContract.resolve(alteredJar, List.of(candidate)));
        assertTrue(refused.reason().contains("shape mismatch"), refused.reason());
    }

    @Test
    void requiredMethodsGroupByOwnerAndReuseSessionCacheWithFailClosedOwnerCheck() throws Exception {
        final String owner = "feature/GroupedOwner";
        final ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, owner, null, "java/lang/Object", null);
        for (final String method : List.of("alpha", "beta", "gamma")) {
            final var mv = writer.visitMethod(Opcodes.ACC_PUBLIC, method, "()V", null, null);
            mv.visitCode();
            mv.visitInsn(Opcodes.RETURN);
            mv.visitMaxs(0, 1);
            mv.visitEnd();
        }
        writer.visitEnd();

        final Path jar = hostJar(
                REVIEWED_VERSION, REVIEWED_BUILD, Map.of(owner + ".class", writer.toByteArray()), Map.of());
        final List<MethodSignatureSpec> requiredMethods = List.of(
                new MethodSignatureSpec(owner, "alpha", "()V"),
                new MethodSignatureSpec(owner, "beta", "()V"),
                new MethodSignatureSpec(owner, "gamma", "()V"));
        final Candidate<String> candidate =
                new Candidate<>(REVIEWED_VERSION, "grouped", List.of(owner), List.of(), requiredMethods);

        ReviewedHostContract.clearResolutionsForTests();
        try (var session = dev.turboism.mapping.verification.ArtifactJarSession.open();
                var handle = dev.turboism.mapping.verification.ArtifactJarSession.openJar(jar)) {
            final Bound<String> bound =
                    assertInstanceOf(Bound.class, ReviewedHostContract.resolve(jar, List.of(candidate)));
            assertEquals(REVIEWED_VERSION, bound.sourceVersion());
            assertTrue(
                    dev.turboism.mapping.verification.ArtifactJarSession.metadataCache(handle.jar())
                            .containsKey(owner),
                    "firstMissingRequiredMethod must populate session metadataCache for owner");
        }

        // Tampered class entry whose internal name does not match the JAR entry path must fail closed.
        final ClassWriter mismatchedWriter = new ClassWriter(0);
        mismatchedWriter.visit(Opcodes.V17, Opcodes.ACC_PUBLIC, "feature/Impostor", null, "java/lang/Object", null);
        final var mv = mismatchedWriter.visitMethod(Opcodes.ACC_PUBLIC, "alpha", "()V", null, null);
        mv.visitCode();
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(0, 1);
        mv.visitEnd();
        mismatchedWriter.visitEnd();

        final Path tamperedJar = hostJar(
                REVIEWED_VERSION, REVIEWED_BUILD, Map.of(owner + ".class", mismatchedWriter.toByteArray()), Map.of());
        final Refused<?> tamperedRefused = assertInstanceOf(
                Refused.class,
                ReviewedHostContract.resolve(
                        tamperedJar,
                        List.of(new Candidate<>(
                                REVIEWED_VERSION,
                                "grouped",
                                List.of(owner),
                                List.of(),
                                List.of(new MethodSignatureSpec(owner, "alpha", "()V"))))));
        assertTrue(tamperedRefused.reason().contains("absent"), tamperedRefused.reason());
    }

    @Test
    void resolutionsCacheHandlesConcurrentBindingAndBoundedEviction() throws Exception {
        ReviewedHostContract.clearResolutionsForTests();
        final Path jar = hostJar(REVIEWED_VERSION, REVIEWED_BUILD, targetClasses(), Map.of());
        final List<Candidate<String>> immutableCandidates = List.of(candidate(REVIEWED_VERSION));

        // Concurrent bindings against the same artifact and immutable candidate list.
        final int threads = 8;
        final var pool = java.util.concurrent.Executors.newFixedThreadPool(threads);
        final var gate = new java.util.concurrent.CountDownLatch(1);
        final List<java.util.concurrent.Future<Resolution<String>>> futures = new java.util.ArrayList<>(threads);
        try {
            for (int i = 0; i < threads; i++) {
                futures.add(pool.submit(() -> {
                    gate.await();
                    return ReviewedHostContract.resolve(jar, immutableCandidates);
                }));
            }
            gate.countDown();
            for (final var future : futures) {
                final Bound<String> bound = assertInstanceOf(
                        Bound.class, future.get(10, java.util.concurrent.TimeUnit.SECONDS));
                assertEquals(REVIEWED_VERSION, bound.sourceVersion());
            }
        } finally {
            pool.shutdownNow();
        }
        assertEquals(1, ReviewedHostContract.cachedResolutionCountForTests());

        // Mutable candidate lists must be defensively copied so subsequent mutation does not alias cache keys.
        final List<Candidate<String>> mutable = new java.util.ArrayList<>(immutableCandidates);
        final Bound<String> fromMutable = assertInstanceOf(Bound.class, ReviewedHostContract.resolve(jar, mutable));
        assertEquals(REVIEWED_VERSION, fromMutable.sourceVersion());
        mutable.clear();
        assertInstanceOf(Refused.class, ReviewedHostContract.resolve(jar, mutable));

        // Exceeding MAX_CACHED_RESOLUTIONS must bound the cache size cleanly.
        final int limit = ReviewedHostContract.maxCachedResolutionsForTests();
        for (int i = 0; i < limit + 32; i++) {
            final List<Candidate<String>> distinct =
                    List.of(new Candidate<>(REVIEWED_VERSION, "contract-" + i, List.of("feature/One", "feature/Two")));
            final Bound<String> bound = assertInstanceOf(Bound.class, ReviewedHostContract.resolve(jar, distinct));
            assertEquals("contract-" + i, bound.contract());
        }
        assertTrue(
                ReviewedHostContract.cachedResolutionCountForTests() <= limit,
                "RESOLUTIONS cache must stay bounded by MAX_CACHED_RESOLUTIONS: "
                        + ReviewedHostContract.cachedResolutionCountForTests());
    }
}
