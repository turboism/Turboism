package dev.turboism.adapter.cubism.editor.history.decoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
 * Static field-coverage and {@code reinit} bytecode gate across all 17 Cubism
 * {@code *_forUndo} / {@code *_forundo} payload classes registered in {@link BasicDataUndoDecoder}
 * and the 2 parameter snapshot classes ({@code CParameterSource}, {@code CParameterGroup})
 * registered in {@link ParameterSnapshotUndoDecoder}.
 *
 * <p>Always validates the declarative manifest invariants (all 19 classes covered, disjoint bound
 * and ignored field sets, non-empty ignore rationales) and the {@code reinit} gate logic itself.
 * When {@code TURBOISM_CUBISM_REF} points to Cubism host artifacts (e.g. all 21 releases
 * 5.0.00-5.3.05), inspects every snapshot class in every {@code Live2D_Cubism.jar} with ASM and
 * fails if:
 * <ul>
 *   <li>any declared instance field is neither bound nor explicitly ignored with a rationale, or</li>
 *   <li>any instance field read via {@code GETFIELD} inside {@code reinit(...)} is listed in
 *       {@code ignoredHostFields} unless it is in the explicit non-user-state allowlist.</li>
 * </ul>
 */
class BasicDataUndoFieldCoverageTest {

    private static final int EXPECTED_BASIC_DATA_PAYLOAD_CLASS_COUNT = 17;
    private static final int EXPECTED_PARAMETER_SNAPSHOT_CLASS_COUNT = 2;

    /**
     * Explicit non-user-state fields that Cubism's {@code reinit(...)} may read via
     * {@code GETFIELD} without being decoded as user-visible history properties.
     *
     * <p>Every other field read by {@code reinit(...)} MUST be bound in the decoder manifest;
     * placing a {@code reinit}-read field into {@code ignoredHostFields} fails the gate.</p>
     */
    private static final Map<String, String> REINIT_NON_USER_STATE_ALLOWLIST = Map.of(
            "originalData", "Target host object reference used to locate the mutated model element",
            "guid", "Immutable internal host GUID used for identity, not a user-editable property",
            "editableMesh", "Internal editor mesh helper buffer on ArtMeshTopology_forUndo",
            "cached_bindVertexIndices", "Derived runtime vertex-binding cache on GlueSourceData_forUndo",
            "isDirty_cached_bindVertexIndices", "Derived runtime cache dirty flag on GlueSourceData_forUndo",
            "_modelSource", "Parent model source back-reference on CParameterSource / CParameterGroup");

    @Test
    void fieldCoverageManifestCoversAllPayloadAndParameterSnapshotClassesWithDisjointSets() {
        final Map<String, BasicDataUndoDecoder.PayloadFieldCoverage> basicManifest =
                BasicDataUndoDecoder.fieldCoverageManifest();
        assertEquals(
                EXPECTED_BASIC_DATA_PAYLOAD_CLASS_COUNT,
                basicManifest.size(),
                "Expected all 17 registered *_forUndo / *_forundo payload classes in field coverage manifest");

        final Map<String, BasicDataUndoDecoder.PayloadFieldCoverage> paramManifest =
                ParameterSnapshotUndoDecoder.fieldCoverageManifest();
        assertEquals(
                EXPECTED_PARAMETER_SNAPSHOT_CLASS_COUNT,
                paramManifest.size(),
                "Expected CParameterSource and CParameterGroup in parameter snapshot coverage manifest");

        final Map<String, BasicDataUndoDecoder.PayloadFieldCoverage> combined = combinedManifest();
        for (final Map.Entry<String, BasicDataUndoDecoder.PayloadFieldCoverage> entry : combined.entrySet()) {
            final String alias = entry.getKey();
            final BasicDataUndoDecoder.PayloadFieldCoverage coverage = entry.getValue();
            assertFalse(
                    coverage.boundHostFields().isEmpty(),
                    "Snapshot class must declare at least one bound host field: " + alias);
            for (final Map.Entry<String, String> ignored :
                    coverage.ignoredHostFields().entrySet()) {
                assertFalse(ignored.getKey().isBlank(), "Ignored field name must not be blank on " + alias);
                assertFalse(
                        ignored.getValue().isBlank(),
                        "Ignored field must document a rationale on " + alias + "." + ignored.getKey());
                assertFalse(
                        coverage.boundHostFields().contains(ignored.getKey()),
                        "Field cannot be both bound and ignored on " + alias + "." + ignored.getKey());
            }
        }
    }

    @Test
    void reinitGateRejectsIgnoredUserFieldReadByReinitMethod() throws IOException {
        final String internalName = SyntheticReinitSnapshot.class.getName().replace('.', '/');
        final ClassFieldInspection inspection;
        try (InputStream in = SyntheticReinitSnapshot.class.getResourceAsStream("/" + internalName + ".class")) {
            assertTrue(in != null, "Expected bytecode resource for SyntheticReinitSnapshot");
            inspection = inspectClassFieldsAndReinit(in, internalName);
        }
        assertTrue(inspection.declaredInstanceFields().contains("userProp"));
        assertTrue(inspection.declaredInstanceFields().contains("originalData"));
        assertTrue(inspection.reinitReadFields().contains("userProp"));
        assertTrue(inspection.reinitReadFields().contains("originalData"));

        final BasicDataUndoDecoder.PayloadFieldCoverage leakyCoverage = new BasicDataUndoDecoder.PayloadFieldCoverage(
                Set.of("otherProp"),
                Map.of(
                        "originalData", "Target reference",
                        "userProp", "Mistakenly ignored user property"));
        final List<String> violations = findReinitViolations("test", internalName, inspection, leakyCoverage);
        assertEquals(1, violations.size(), "Expected exactly one reinit violation: " + violations);
        assertTrue(violations.get(0).contains("userProp"), "Expected violation for userProp: " + violations);

        final BasicDataUndoDecoder.PayloadFieldCoverage cleanCoverage = new BasicDataUndoDecoder.PayloadFieldCoverage(
                Set.of("otherProp", "userProp"), Map.of("originalData", "Target reference"));
        assertTrue(
                findReinitViolations("test", internalName, inspection, cleanCoverage)
                        .isEmpty(),
                "Bound userProp and allowlisted originalData must pass reinit gate");
    }

    @Test
    void everyDeclaredFieldAndReinitReadAcrossAllAvailableCubismJarsIsClassifiedAndBound() throws IOException {
        final String refEnv = System.getenv("TURBOISM_CUBISM_REF");
        if (refEnv == null || refEnv.isBlank()) {
            return;
        }
        final Path refRoot = Path.of(refEnv);
        if (!Files.isDirectory(refRoot)) {
            return;
        }
        final List<Path> jars = findCubismJars(refRoot);
        assertFalse(jars.isEmpty(), "TURBOISM_CUBISM_REF is set but contains no Live2D_Cubism.jar: " + refRoot);

        final Map<String, String> aliasToInternalName = loadPayloadInternalNames();
        final Map<String, BasicDataUndoDecoder.PayloadFieldCoverage> manifest = combinedManifest();

        for (final String classAlias : manifest.keySet()) {
            assertTrue(
                    aliasToInternalName.containsKey(classAlias),
                    "Snapshot class alias missing from verification-src/editor-model.json: " + classAlias);
        }

        final List<String> unclassified = new ArrayList<>();
        final List<String> reinitViolations = new ArrayList<>();
        int checkedClasses = 0;
        for (final Path jarPath : jars) {
            final String version = jarPath.getParent().getFileName().toString();
            try (JarFile jar = new JarFile(jarPath.toFile())) {
                for (final Map.Entry<String, BasicDataUndoDecoder.PayloadFieldCoverage> entry : manifest.entrySet()) {
                    final String classAlias = entry.getKey();
                    final String internalName = aliasToInternalName.get(classAlias);
                    final JarEntry jarEntry = jar.getJarEntry(internalName + ".class");
                    if (jarEntry == null) {
                        continue;
                    }
                    checkedClasses++;
                    final ClassFieldInspection inspection;
                    try (InputStream in = jar.getInputStream(jarEntry)) {
                        inspection = inspectClassFieldsAndReinit(in, internalName);
                    }
                    final BasicDataUndoDecoder.PayloadFieldCoverage coverage = entry.getValue();
                    for (final String fieldName : inspection.declaredInstanceFields()) {
                        if (!coverage.boundHostFields().contains(fieldName)
                                && !coverage.ignoredHostFields().containsKey(fieldName)) {
                            unclassified.add(version + " " + internalName + "." + fieldName);
                        }
                    }
                    reinitViolations.addAll(findReinitViolations(version, internalName, inspection, coverage));
                }
            }
        }

        assertTrue(checkedClasses > 0, "Expected to inspect at least one snapshot class across Cubism JARs");
        assertTrue(
                unclassified.isEmpty(),
                "Unclassified snapshot instance fields detected:\n" + String.join("\n", unclassified));
        assertTrue(
                reinitViolations.isEmpty(),
                "Fields read in reinit(...) must be bound (not ignored) unless explicitly allowlisted as non-user state:\n"
                        + String.join("\n", reinitViolations));
    }

    private static Map<String, BasicDataUndoDecoder.PayloadFieldCoverage> combinedManifest() {
        final Map<String, BasicDataUndoDecoder.PayloadFieldCoverage> combined = new LinkedHashMap<>();
        combined.putAll(BasicDataUndoDecoder.fieldCoverageManifest());
        combined.putAll(ParameterSnapshotUndoDecoder.fieldCoverageManifest());
        return Collections.unmodifiableMap(combined);
    }

    private static List<String> findReinitViolations(
            final String version,
            final String internalName,
            final ClassFieldInspection inspection,
            final BasicDataUndoDecoder.PayloadFieldCoverage coverage) {
        final List<String> violations = new ArrayList<>();
        for (final String fieldName : inspection.reinitReadFields()) {
            if (REINIT_NON_USER_STATE_ALLOWLIST.containsKey(fieldName)) {
                continue;
            }
            if (coverage.ignoredHostFields().containsKey(fieldName)) {
                violations.add(version
                        + " "
                        + internalName
                        + "."
                        + fieldName
                        + " (read in reinit but listed in ignoredHostFields: "
                        + coverage.ignoredHostFields().get(fieldName)
                        + ")");
            } else if (!coverage.boundHostFields().contains(fieldName)) {
                violations.add(version
                        + " "
                        + internalName
                        + "."
                        + fieldName
                        + " (read in reinit but not in boundHostFields)");
            }
        }
        return violations;
    }

    private static List<Path> findCubismJars(final Path refRoot) throws IOException {
        try (Stream<Path> walk = Files.walk(refRoot, 3)) {
            return walk.filter(Files::isRegularFile)
                    .filter(p -> p.getFileName().toString().equals("Live2D_Cubism.jar"))
                    .sorted()
                    .toList();
        }
    }

    private static Map<String, String> loadPayloadInternalNames() throws IOException {
        final Path modelJson = Path.of("../compatibility/cubism/verification-src/editor-model.json");
        assertTrue(Files.isRegularFile(modelJson), "Missing editor-model.json at " + modelJson.toAbsolutePath());
        final JsonNode root = RuntimeJson.strict().readTree(Files.readString(modelJson));
        final Map<String, String> result = new LinkedHashMap<>();
        for (final JsonNode selector : root.path("selectors")) {
            final JsonNode base = selector.path("base");
            if ("class".equals(base.path("kind").asText())) {
                result.put(
                        base.path("alias").asText(),
                        base.path("ownerInternalName").asText());
            }
        }
        return Collections.unmodifiableMap(result);
    }

    private static ClassFieldInspection inspectClassFieldsAndReinit(
            final InputStream classBytes, final String expectedInternalName) throws IOException {
        final Set<String> declaredFields = new LinkedHashSet<>();
        final Set<String> reinitReadFields = new LinkedHashSet<>();
        final ClassReader reader = new ClassReader(classBytes);
        reader.accept(
                new ClassVisitor(Opcodes.ASM9) {
                    @Override
                    public FieldVisitor visitField(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final Object value) {
                        final boolean isStatic = (access & Opcodes.ACC_STATIC) != 0;
                        final boolean isSynthetic = (access & Opcodes.ACC_SYNTHETIC) != 0;
                        if (!isStatic && !isSynthetic) {
                            declaredFields.add(name);
                        }
                        return null;
                    }

                    @Override
                    public MethodVisitor visitMethod(
                            final int access,
                            final String name,
                            final String descriptor,
                            final String signature,
                            final String[] exceptions) {
                        if (!"reinit".equals(name)) {
                            return null;
                        }
                        return new MethodVisitor(Opcodes.ASM9) {
                            @Override
                            public void visitFieldInsn(
                                    final int opcode,
                                    final String owner,
                                    final String fieldName,
                                    final String fieldDescriptor) {
                                if (opcode == Opcodes.GETFIELD && expectedInternalName.equals(owner)) {
                                    reinitReadFields.add(fieldName);
                                }
                            }
                        };
                    }
                },
                ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        return new ClassFieldInspection(
                Collections.unmodifiableSet(declaredFields), Collections.unmodifiableSet(reinitReadFields));
    }

    private record ClassFieldInspection(Set<String> declaredInstanceFields, Set<String> reinitReadFields) {}

    @SuppressWarnings("unused")
    private static final class SyntheticReinitSnapshot {
        Object originalData;
        String userProp;
        String otherProp;

        void reinit(final SyntheticReinitSnapshot other) {
            this.originalData = other.originalData;
            this.userProp = other.userProp;
        }
    }
}
