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
import org.objectweb.asm.Opcodes;

/**
 * Static field-coverage gate across all 17 Cubism {@code *_forUndo} / {@code *_forundo} payload
 * classes registered in {@link BasicDataUndoDecoder}.
 *
 * <p>Always validates the declarative manifest invariants (all 17 classes covered, disjoint bound
 * and ignored field sets, non-empty ignore rationales). When {@code TURBOISM_CUBISM_REF} points to
 * Cubism host artifacts (e.g. all 21 releases 5.0.00-5.3.05), inspects every payload class in
 * every {@code Live2D_Cubism.jar} with ASM and fails if any declared instance field is neither
 * bound by a descriptor nor explicitly ignored with a documented rationale.</p>
 */
class BasicDataUndoFieldCoverageTest {

    private static final int EXPECTED_PAYLOAD_CLASS_COUNT = 17;

    @Test
    void fieldCoverageManifestCoversAllSeventeenPayloadClassesWithDisjointSets() {
        final Map<String, BasicDataUndoDecoder.PayloadFieldCoverage> manifest =
                BasicDataUndoDecoder.fieldCoverageManifest();
        assertEquals(
                EXPECTED_PAYLOAD_CLASS_COUNT,
                manifest.size(),
                "Expected all 17 registered *_forUndo / *_forundo payload classes in field coverage manifest");

        for (final Map.Entry<String, BasicDataUndoDecoder.PayloadFieldCoverage> entry : manifest.entrySet()) {
            final String alias = entry.getKey();
            final BasicDataUndoDecoder.PayloadFieldCoverage coverage = entry.getValue();
            assertFalse(
                    coverage.boundHostFields().isEmpty(),
                    "Payload class must declare at least one bound host field: " + alias);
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
    void everyDeclaredFieldAcrossAllAvailableCubismJarsIsClassified() throws IOException {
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
        final Map<String, BasicDataUndoDecoder.PayloadFieldCoverage> manifest =
                BasicDataUndoDecoder.fieldCoverageManifest();

        for (final String classAlias : manifest.keySet()) {
            assertTrue(
                    aliasToInternalName.containsKey(classAlias),
                    "Payload class alias missing from verification-src/editor-model.json: " + classAlias);
        }

        final List<String> unclassified = new ArrayList<>();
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
                    final Set<String> declaredFields = readInstanceFieldNames(jar, jarEntry);
                    final BasicDataUndoDecoder.PayloadFieldCoverage coverage = entry.getValue();
                    for (final String fieldName : declaredFields) {
                        if (!coverage.boundHostFields().contains(fieldName)
                                && !coverage.ignoredHostFields().containsKey(fieldName)) {
                            unclassified.add(version + " " + internalName + "." + fieldName);
                        }
                    }
                }
            }
        }

        assertTrue(checkedClasses > 0, "Expected to inspect at least one payload class across Cubism JARs");
        assertTrue(
                unclassified.isEmpty(),
                "Unclassified *_forUndo / *_forundo instance fields detected:\n" + String.join("\n", unclassified));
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

    private static Set<String> readInstanceFieldNames(final JarFile jar, final JarEntry entry) throws IOException {
        final Set<String> fields = new LinkedHashSet<>();
        try (InputStream in = jar.getInputStream(entry)) {
            final ClassReader reader = new ClassReader(in);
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
                                fields.add(name);
                            }
                            return null;
                        }
                    },
                    ClassReader.SKIP_CODE | ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        }
        return fields;
    }
}
