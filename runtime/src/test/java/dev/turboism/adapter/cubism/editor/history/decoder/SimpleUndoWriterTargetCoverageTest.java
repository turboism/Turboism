package dev.turboism.adapter.cubism.editor.history.decoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.adapter.cubism.editor.history.decoder.basicdata.SimpleUndoWriterTargetResolver;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Verifies the declarative {@code editor-history-writer-targets.json} catalog invariants offline
 * and validates 100% coverage of every {@code *_forUndo} / {@code *_forundo} class across all 21
 * reviewed Cubism Editor JARs (5.0.00–5.3.05, including {@code CAliasHandler$BasicData_forUndo}
 * in 5.3.00–5.3.05) when {@code TURBOISM_CUBISM_REF} is available.
 */
class SimpleUndoWriterTargetCoverageTest {

    private static final int EXPECTED_WRAPPER_COUNT = 17;
    private static final String ALIAS_HANDLER_INTERNAL_NAME =
            "com/live2d/cubism/doc/model/alias/CAliasHandler$BasicData_forUndo";

    @Test
    void catalogLoadsCleanlyMatchesAll17BasicDataPayloadClassesAndReferencesVerifiedAliases() throws IOException {
        assertTrue(
                SimpleUndoWriterTargetResolver.isLoaded(),
                "editor-history-writer-targets.json must load cleanly from classpath");
        final List<SimpleUndoWriterTargetResolver.WrapperTargetRule> rules = SimpleUndoWriterTargetResolver.rules();
        assertEquals(
                EXPECTED_WRAPPER_COUNT,
                rules.size(),
                "Catalog must cover all 17 *_forUndo / *_forundo wrapper payload families");

        final Set<String> catalogClassAliases = new LinkedHashSet<>();
        for (final SimpleUndoWriterTargetResolver.WrapperTargetRule rule : rules) {
            assertTrue(
                    catalogClassAliases.add(rule.classAlias()),
                    "Duplicate wrapper classAlias in catalog: " + rule.classAlias());
        }
        assertEquals(
                BasicDataUndoDecoder.fieldCoverageManifest().keySet(),
                catalogClassAliases,
                "editor-history-writer-targets.json must cover the exact same 17 payload class aliases as BasicDataUndoDecoder");

        final Map<String, SelectorEntry> editorModelSelectors = loadEditorModelSelectors();
        for (final SimpleUndoWriterTargetResolver.WrapperTargetRule rule : rules) {
            final SelectorEntry classSelector = editorModelSelectors.get(rule.classAlias());
            assertTrue(
                    classSelector != null && "class".equals(classSelector.kind()),
                    "Wrapper classAlias missing or not a class selector in editor-model.json: " + rule.classAlias());
            final SelectorEntry originalSelector = editorModelSelectors.get(rule.originalAlias());
            assertTrue(
                    originalSelector != null
                            && ("method".equals(originalSelector.kind()) || "field".equals(originalSelector.kind())),
                    "Wrapper originalAlias missing or not a member selector in editor-model.json: "
                            + rule.originalAlias());
            for (final SimpleUndoWriterTargetResolver.SecondaryLiveHost secondary : rule.secondaryLiveHosts()) {
                if (secondary.guardClassAlias() != null) {
                    final SelectorEntry guardSelector = editorModelSelectors.get(secondary.guardClassAlias());
                    assertTrue(
                            guardSelector != null && "class".equals(guardSelector.kind()),
                            "Secondary guardClassAlias missing or not a class selector in editor-model.json: "
                                    + secondary.guardClassAlias());
                }
                final SelectorEntry methodSelector = editorModelSelectors.get(secondary.methodAlias());
                assertTrue(
                        methodSelector != null && "method".equals(methodSelector.kind()),
                        "Secondary methodAlias missing or not a method selector in editor-model.json: "
                                + secondary.methodAlias());
            }
        }
    }

    @Test
    void parseCatalogRejectsMalformedOrDuplicateEntries() {
        final String wrongFormat = "{\"format\":\"wrong/v1\",\"schemaVersion\":1,\"wrappers\":[]}";
        assertThrows(
                IllegalArgumentException.class,
                () -> SimpleUndoWriterTargetResolver.parseCatalog(
                        new ByteArrayInputStream(wrongFormat.getBytes(StandardCharsets.UTF_8))));

        final String duplicateAlias = """
                {
                  "format": "turboism.editor-history-writer-targets/v1",
                  "schemaVersion": 1,
                  "wrappers": [
                    { "classAlias": "a.class", "originalAlias": "a.original" },
                    { "classAlias": "a.class", "originalAlias": "a.original" }
                  ]
                }
                """;
        assertThrows(
                IllegalArgumentException.class,
                () -> SimpleUndoWriterTargetResolver.parseCatalog(
                        new ByteArrayInputStream(duplicateAlias.getBytes(StandardCharsets.UTF_8))));
    }

    @Test
    void everyForUndoWrapperClassAcrossAll21ReviewedCubismJarsIsCoveredByCatalog() throws IOException {
        final String refEnv = System.getenv("TURBOISM_CUBISM_REF");
        if (refEnv == null || refEnv.isBlank()) {
            return;
        }
        final Path refRoot = Path.of(refEnv);
        if (!Files.isDirectory(refRoot)) {
            return;
        }

        final List<String> reviewedVersions = loadReviewedReleaseVersions();
        assertEquals(21, reviewedVersions.size(), "Expected all 21 reviewed Cubism releases (5.0.00–5.3.05)");

        final Map<String, SelectorEntry> editorModelSelectors = loadEditorModelSelectors();
        final Map<String, SimpleUndoWriterTargetResolver.WrapperTargetRule> rulesByInternalName = new LinkedHashMap<>();
        for (final SimpleUndoWriterTargetResolver.WrapperTargetRule rule : SimpleUndoWriterTargetResolver.rules()) {
            final SelectorEntry classSelector = editorModelSelectors.get(rule.classAlias());
            assertTrue(classSelector != null, "Missing class selector for " + rule.classAlias());
            for (final String owner : classSelector.allOwners()) {
                rulesByInternalName.put(owner, rule);
            }
        }

        final List<String> uncoveredClasses = new ArrayList<>();
        final List<String> missingSelectors = new ArrayList<>();
        int aliasVersionCount = 0;

        for (final String version : reviewedVersions) {
            final Path jarPath = refRoot.resolve(version).resolve("Live2D_Cubism.jar");
            assertTrue(Files.isRegularFile(jarPath), "Missing reviewed Cubism JAR: " + jarPath);
            try (JarFile jar = new JarFile(jarPath.toFile())) {
                final Set<String> jarForUndoClasses = new LinkedHashSet<>();
                final Enumeration<JarEntry> entries = jar.entries();
                while (entries.hasMoreElements()) {
                    final JarEntry entry = entries.nextElement();
                    final String name = entry.getName();
                    if (name.endsWith(".class") && name.toLowerCase(Locale.ROOT).contains("_forundo")) {
                        jarForUndoClasses.add(name.substring(0, name.length() - ".class".length()));
                    }
                }
                assertFalse(jarForUndoClasses.isEmpty(), "Expected *_forUndo classes in Cubism " + version);
                if (jarForUndoClasses.contains(ALIAS_HANDLER_INTERNAL_NAME)) {
                    aliasVersionCount++;
                }
                for (final String internalName : jarForUndoClasses) {
                    final SimpleUndoWriterTargetResolver.WrapperTargetRule rule = rulesByInternalName.get(internalName);
                    if (rule == null) {
                        uncoveredClasses.add(version + " " + internalName);
                        continue;
                    }
                    final SelectorEntry originalSelector = editorModelSelectors.get(rule.originalAlias());
                    if (!verifyMemberPresentInHierarchy(jar, internalName, originalSelector)) {
                        missingSelectors.add(version + " " + internalName + " -> " + rule.originalAlias());
                    }
                    for (final SimpleUndoWriterTargetResolver.SecondaryLiveHost secondary : rule.secondaryLiveHosts()) {
                        final SelectorEntry methodSelector = editorModelSelectors.get(secondary.methodAlias());
                        if (!verifySelectorOwnerHasMember(jar, methodSelector)) {
                            missingSelectors.add(version + " " + internalName + " -> " + secondary.methodAlias());
                        }
                        if (secondary.guardClassAlias() != null) {
                            final SelectorEntry guardSelector = editorModelSelectors.get(secondary.guardClassAlias());
                            if (!verifyAnyOwnerClassExists(jar, guardSelector)) {
                                missingSelectors.add(
                                        version + " " + internalName + " -> " + secondary.guardClassAlias());
                            }
                        }
                    }
                }
            }
        }

        assertEquals(
                6,
                aliasVersionCount,
                "Expected CAliasHandler$BasicData_forUndo in all 6 Cubism 5.3.00–5.3.05 releases");
        assertTrue(
                uncoveredClasses.isEmpty(),
                "Uncovered *_forUndo / *_forundo classes across reviewed Cubism JARs:\n"
                        + String.join("\n", uncoveredClasses));
        assertTrue(
                missingSelectors.isEmpty(),
                "Unwrap/secondary selectors missing in reviewed Cubism JARs:\n" + String.join("\n", missingSelectors));
    }

    private static boolean verifyAnyOwnerClassExists(final JarFile jar, final SelectorEntry selector) {
        if (selector == null) {
            return false;
        }
        for (final String owner : selector.allOwners()) {
            if (jar.getJarEntry(owner + ".class") != null) {
                return true;
            }
        }
        return false;
    }

    private static boolean verifySelectorOwnerHasMember(final JarFile jar, final SelectorEntry selector)
            throws IOException {
        if (selector == null) {
            return false;
        }
        for (final MemberTarget target : selector.memberTargets()) {
            if (verifyMemberPresentInHierarchy(jar, target.owner(), selector)) {
                return true;
            }
        }
        return false;
    }

    private static boolean verifyMemberPresentInHierarchy(
            final JarFile jar, final String startOwner, final SelectorEntry selector) throws IOException {
        if (selector == null) {
            return false;
        }
        String current = startOwner;
        int hops = 0;
        while (current != null && !current.equals("java/lang/Object") && hops < 16) {
            hops++;
            final JarEntry entry = jar.getJarEntry(current + ".class");
            if (entry == null) {
                return false;
            }
            final ClassMemberInfo info = inspectClassMembers(jar, entry);
            for (final MemberTarget target : selector.memberTargets()) {
                if ("method".equals(selector.kind()) && info.methods().contains(target.name() + target.descriptor())) {
                    return true;
                }
                if ("field".equals(selector.kind())
                        && info.fields().contains(target.name() + ":" + target.descriptor())) {
                    return true;
                }
            }
            current = info.superName();
        }
        return false;
    }

    private static ClassMemberInfo inspectClassMembers(final JarFile jar, final JarEntry entry) throws IOException {
        final Set<String> methods = new LinkedHashSet<>();
        final Set<String> fields = new LinkedHashSet<>();
        final String[] superHolder = new String[1];
        try (InputStream in = jar.getInputStream(entry)) {
            new ClassReader(in)
                    .accept(
                            new ClassVisitor(Opcodes.ASM9) {
                                @Override
                                public void visit(
                                        final int version,
                                        final int access,
                                        final String name,
                                        final String signature,
                                        final String superName,
                                        final String[] interfaces) {
                                    superHolder[0] = superName;
                                }

                                @Override
                                public FieldVisitor visitField(
                                        final int access,
                                        final String name,
                                        final String descriptor,
                                        final String signature,
                                        final Object value) {
                                    fields.add(name + ":" + descriptor);
                                    return null;
                                }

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
        return new ClassMemberInfo(superHolder[0], methods, fields);
    }

    private static List<String> loadReviewedReleaseVersions() throws IOException {
        final Path releasesPath = Path.of("../compatibility/cubism/reviewed-releases.json");
        assertTrue(Files.isRegularFile(releasesPath), "Missing reviewed-releases.json at " + releasesPath);
        final JsonNode root = RuntimeJson.strict().readTree(Files.readString(releasesPath));
        final List<String> versions = new ArrayList<>();
        for (final JsonNode release : root.path("releases")) {
            final String version = release.path("version").asText();
            if (!version.isBlank()) {
                versions.add(version);
            }
        }
        return versions;
    }

    private static Map<String, SelectorEntry> loadEditorModelSelectors() throws IOException {
        final Path modelJson = Path.of("../compatibility/cubism/verification-src/editor-model.json");
        assertTrue(Files.isRegularFile(modelJson), "Missing editor-model.json at " + modelJson.toAbsolutePath());
        final JsonNode root = RuntimeJson.strict().readTree(Files.readString(modelJson));
        final Map<String, SelectorEntry> result = new LinkedHashMap<>();
        for (final JsonNode selector : root.path("selectors")) {
            final JsonNode base = selector.path("base");
            final String alias = base.path("alias").asText();
            final String kind = base.path("kind").asText();
            final Set<String> owners = new LinkedHashSet<>();
            final List<MemberTarget> memberTargets = new ArrayList<>();

            final String baseOwner = base.path("ownerInternalName").asText("");
            final String baseName = base.path("memberName").asText("");
            final String baseDesc = base.path("descriptor").asText("");
            if (!baseOwner.isEmpty()) {
                owners.add(baseOwner);
                if (!baseName.isEmpty()) {
                    memberTargets.add(new MemberTarget(baseOwner, baseName, baseDesc));
                }
            }
            for (final JsonNode override : selector.path("overrides")) {
                final String overrideOwner = override.path("ownerInternalName").asText(baseOwner);
                final String overrideName = override.path("memberName").asText(baseName);
                final String overrideDesc = override.path("descriptor").asText(baseDesc);
                if (!overrideOwner.isEmpty()) {
                    owners.add(overrideOwner);
                    if (!overrideName.isEmpty()) {
                        memberTargets.add(new MemberTarget(overrideOwner, overrideName, overrideDesc));
                    }
                }
            }
            final SelectorEntry existing = result.get(alias);
            if (existing == null) {
                result.put(alias, new SelectorEntry(kind, owners, memberTargets));
            } else {
                existing.allOwners().addAll(owners);
                existing.memberTargets().addAll(memberTargets);
            }
        }
        return result;
    }

    private record MemberTarget(String owner, String name, String descriptor) {}

    private record SelectorEntry(String kind, Set<String> allOwners, List<MemberTarget> memberTargets) {}

    private record ClassMemberInfo(String superName, Set<String> methods, Set<String> fields) {}
}
