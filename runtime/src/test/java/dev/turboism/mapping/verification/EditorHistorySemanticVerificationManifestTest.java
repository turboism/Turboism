package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.mapping.verification.contract.HostArtifactFingerprint;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.contract.StaticVerificationReport;
import dev.turboism.mapping.verification.contract.StaticVerificationStatus;
import dev.turboism.mapping.verification.jar.StaticSelectorVerifier;
import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import org.junit.jupiter.api.Test;

class EditorHistorySemanticVerificationManifestTest {

    @Test
    void semanticFamiliesArePinnedFor5203And5302And5303() {
        final Set<String> semanticAliases = semanticAliases();

        assertTrue(EditorModelVerificationManifest.cubism52Capabilities()
                .contains(EditorHistorySemanticSelectorContract.CAPABILITY_ID));
        assertTrue(EditorModelVerificationManifest.CAPABILITY_IDS.contains(
                EditorHistorySemanticSelectorContract.CAPABILITY_ID));
        assertTrue(
                EditorModelVerificationManifest.cubism52Aliases().containsAll(semanticAliases),
                () -> "5.2.03 missing " + missing(EditorModelVerificationManifest.cubism52Aliases(), semanticAliases));
        assertTrue(
                EditorModelVerificationManifest.cubism5302Aliases().containsAll(semanticAliases),
                () -> "5.3.02 missing "
                        + missing(EditorModelVerificationManifest.cubism5302Aliases(), semanticAliases));

        assertTrue(EditorModelVerificationManifest.cubism5303Capabilities()
                .contains(EditorHistorySemanticSelectorContract.CAPABILITY_ID));
        assertTrue(
                EditorModelVerificationManifest.cubism5303Aliases().containsAll(semanticAliases),
                () -> "5.3.03 missing "
                        + missing(EditorModelVerificationManifest.cubism5303Aliases(), semanticAliases));
        final PinnedVerifiedResolverWorkflow.RuntimeScope runtimeScope =
                EditorModelVerificationManifest.cubism5303RuntimeScope();
        assertTrue(runtimeScope.capabilityIds().contains(EditorHistorySemanticSelectorContract.CAPABILITY_ID));
        assertTrue(
                runtimeScope.requiredAliases().containsAll(semanticAliases),
                () -> "5.3.03 runtime scope missing " + missing(runtimeScope.requiredAliases(), semanticAliases));
    }

    @Test
    void selectionProjectionAndGestureSelectorsRespectVersionPresence() {
        final Set<String> universalAliases = new LinkedHashSet<>();
        universalAliases.addAll(EditorHistorySemanticSelectorContract.SELECTION_PROJECTION_REQUIRED_ALIASES);
        universalAliases.addAll(EditorHistorySemanticSelectorContract.GESTURE_BASE_REQUIRED_ALIASES);
        universalAliases.addAll(EditorHistorySemanticSelectorContract.GESTURE_ACTIONS_REQUIRED_ALIASES);

        assertTrue(
                EditorHistorySemanticSelectorContract.REQUIRED_ALIASES.containsAll(universalAliases),
                () -> "REQUIRED_ALIASES missing "
                        + missing(EditorHistorySemanticSelectorContract.REQUIRED_ALIASES, universalAliases));
        assertTrue(
                EditorModelVerificationManifest.cubism52Aliases().containsAll(universalAliases),
                () -> "5.2.03 missing " + missing(EditorModelVerificationManifest.cubism52Aliases(), universalAliases));
        assertTrue(
                EditorModelVerificationManifest.cubism5302Aliases().containsAll(universalAliases),
                () -> "5.3.02 missing "
                        + missing(EditorModelVerificationManifest.cubism5302Aliases(), universalAliases));
        assertTrue(
                EditorModelVerificationManifest.cubism5303Aliases().containsAll(universalAliases),
                () -> "5.3.03 missing "
                        + missing(EditorModelVerificationManifest.cubism5303Aliases(), universalAliases));

        final Set<String> gestureActions = EditorHistorySemanticSelectorContract.GESTURE_ACTIONS_REQUIRED_ALIASES;
        assertFalse(gestureActions.isEmpty());
        assertTrue(
                EditorModelVerificationManifest.cubism52Aliases().containsAll(gestureActions),
                () -> "5.2.03 missing " + missing(EditorModelVerificationManifest.cubism52Aliases(), gestureActions));
        assertTrue(
                EditorModelVerificationManifest.cubism5302Aliases().containsAll(gestureActions),
                () -> "5.3.02 missing " + missing(EditorModelVerificationManifest.cubism5302Aliases(), gestureActions));
        assertTrue(
                EditorModelVerificationManifest.cubism5303Aliases().containsAll(gestureActions),
                () -> "5.3.03 missing " + missing(EditorModelVerificationManifest.cubism5303Aliases(), gestureActions));
        assertTrue(
                EditorModelVerificationManifest.cubism5303RuntimeScope()
                        .requiredAliases()
                        .containsAll(gestureActions),
                () -> "5.3.03 runtime scope missing "
                        + missing(
                                EditorModelVerificationManifest.cubism5303RuntimeScope()
                                        .requiredAliases(),
                                gestureActions));
    }

    @Test
    void syntheticMutationOfHistoryClassMemberNameDescriptorOrVersionPresenceFailsVerification() throws Exception {
        final Path jar = jarContaining(FakeSnapshot.class, FakeBoxAction.class, FakeActionKind.class);
        final HostArtifactFingerprint fingerprint = HostArtifactFingerprint.from("5.3.05", jar);
        final String snapshotClass = internalName(FakeSnapshot.class);
        final String boxActionClass = internalName(FakeBoxAction.class);
        final String kindClass = internalName(FakeActionKind.class);

        final List<StaticSelector> valid = List.of(
                StaticSelector.classSelector("cubism.editor-history.semantic.selection-snapshot.class", snapshotClass),
                StaticSelector.field(
                        "cubism.editor-history.semantic.selection-snapshot.copy",
                        snapshotClass,
                        "c",
                        "Ljava/util/List;",
                        0),
                StaticSelector.classSelector("cubism.editor-history.gesture.box-action.class", boxActionClass),
                StaticSelector.field(
                        "cubism.editor-history.gesture.box-action.kind", boxActionClass, "b", "L" + kindClass + ";", 0),
                StaticSelector.method("cubism.editor-history.gesture.box-action-kind.code", kindClass, "a", "()I"));
        final StaticVerificationReport ok = new StaticSelectorVerifier().verify(jar, fingerprint, valid);
        assertTrue(ok.artifactMatched());
        assertTrue(ok.results().stream().allMatch(r -> r.status() == StaticVerificationStatus.VERIFIED_STATIC));

        // Mutated class name fails with CLASS_MISSING.
        final StaticVerificationReport badClass = new StaticSelectorVerifier()
                .verify(
                        jar,
                        fingerprint,
                        List.of(StaticSelector.classSelector(
                                "cubism.editor-history.gesture.box-action.class", boxActionClass + "$Missing")));
        assertEquals(
                StaticVerificationStatus.CLASS_MISSING,
                badClass.results().get(0).status());

        // Mutated member name fails with MEMBER_MISSING.
        final StaticVerificationReport badMember = new StaticSelectorVerifier()
                .verify(
                        jar,
                        fingerprint,
                        List.of(StaticSelector.field(
                                "cubism.editor-history.semantic.selection-snapshot.copy",
                                snapshotClass,
                                "z",
                                "Ljava/util/List;",
                                0)));
        assertEquals(
                StaticVerificationStatus.MEMBER_MISSING,
                badMember.results().get(0).status());

        // Mutated descriptor fails with DESCRIPTOR_MISMATCH.
        final StaticVerificationReport badDescriptor = new StaticSelectorVerifier()
                .verify(
                        jar,
                        fingerprint,
                        List.of(StaticSelector.method(
                                "cubism.editor-history.gesture.box-action-kind.code",
                                kindClass,
                                "a",
                                "()Ljava/lang/String;")));
        assertEquals(
                StaticVerificationStatus.DESCRIPTOR_MISMATCH,
                badDescriptor.results().get(0).status());

        // Mutated version presence: 5.2.03 must reject 5.3+ alias basic-data aliases.
        assertFalse(EditorModelVerificationManifest.cubism52Aliases()
                .containsAll(EditorHistorySemanticSelectorContract.ALIAS_BASIC_DATA_REQUIRED_ALIASES));
    }

    @Test
    void eachDecoderFamilyRetainsAnIndependentAuthorizationSet() {
        final List<Set<String>> baseFamilies = List.of(
                EditorHistorySemanticSelectorContract.GROUP_REQUIRED_ALIASES,
                EditorHistorySemanticSelectorContract.PROPERTY_REQUIRED_ALIASES,
                EditorHistorySemanticSelectorContract.SIMPLE_REQUIRED_ALIASES,
                EditorHistorySemanticSelectorContract.LIST_REQUIRED_ALIASES,
                EditorHistorySemanticSelectorContract.ADD_REMOVE_REQUIRED_ALIASES);
        for (int left = 0; left < baseFamilies.size(); left++) {
            for (int right = left + 1; right < baseFamilies.size(); right++) {
                assertTrue(
                        java.util.Collections.disjoint(baseFamilies.get(left), baseFamilies.get(right)),
                        "decoder base families must not share authorization aliases");
            }
        }
        assertFalse(EditorHistorySemanticSelectorContract.ADD_REMOVE_PARAMETER_REQUIRED_ALIASES.isEmpty());
        assertFalse(EditorHistorySemanticSelectorContract.ADD_REMOVE_PART_REQUIRED_ALIASES.isEmpty());
        assertFalse(EditorHistorySemanticSelectorContract.ADD_REMOVE_DRAWABLE_REQUIRED_ALIASES.isEmpty());
        assertFalse(EditorHistorySemanticSelectorContract.ADD_REMOVE_DEFORMER_REQUIRED_ALIASES.isEmpty());
        assertFalse(EditorHistorySemanticSelectorContract.ADD_REMOVE_PARAMETER_GROUP_REQUIRED_ALIASES.isEmpty());
        assertTrue(EditorHistorySemanticSelectorContract.ART_MESH_FORM_REQUIRED_ALIASES.containsAll(Set.of(
                "cubism.editor-history.semantic.art-mesh-form.class",
                "cubism.editor-model.drawable-form.multiply-color")));
        // 5.3.00+ alias payload selectors must remain independently authorized and excluded from REQUIRED_ALIASES
        // so Cubism 5.0.00-5.2.03 remain authorized for cubism.editor-history.semantic-read.
        assertFalse(EditorHistorySemanticSelectorContract.ALIAS_BASIC_DATA_REQUIRED_ALIASES.isEmpty());
        final Set<String> aliasSpecific5300 = Set.of(
                "cubism.editor-history.semantic.basic-data.alias.class",
                "cubism.editor-history.semantic.basic-data.alias.reference-object-guid",
                "cubism.editor-history.semantic.basic-data.alias.use-offscreen",
                "cubism.editor-history.semantic.basic-data.alias.invert-clipping-mask",
                "cubism.editor-history.semantic.basic-data.alias.color-composition",
                "cubism.editor-history.semantic.basic-data.alias.alpha-composition",
                "cubism.editor-model.alias-source.class",
                "cubism.editor-model.alias-source.reference-object-guid",
                "cubism.editor-model.alias-source.use-offscreen",
                "cubism.editor-model.alias-source.invert-clipping-mask",
                "cubism.editor-model.alias-source.color-composition",
                "cubism.editor-model.alias-source.alpha-composition");
        assertTrue(
                EditorHistorySemanticSelectorContract.ALIAS_BASIC_DATA_REQUIRED_ALIASES.containsAll(aliasSpecific5300));
        assertTrue(
                java.util.Collections.disjoint(
                        EditorHistorySemanticSelectorContract.REQUIRED_ALIASES, aliasSpecific5300),
                "5.3.00+ alias-specific selectors must not be included in REQUIRED_ALIASES");
        assertTrue(
                java.util.Collections.disjoint(EditorModelVerificationManifest.cubism52Aliases(), aliasSpecific5300),
                "5.2.03 manifest must not require 5.3.00+ alias selectors");
        assertTrue(
                EditorModelVerificationManifest.cubism5302Aliases()
                        .containsAll(EditorHistorySemanticSelectorContract.ALIAS_BASIC_DATA_REQUIRED_ALIASES),
                "5.3.02 manifest must admit ALIAS_BASIC_DATA_REQUIRED_ALIASES");
        assertTrue(
                EditorModelVerificationManifest.cubism5303Aliases()
                        .containsAll(EditorHistorySemanticSelectorContract.ALIAS_BASIC_DATA_REQUIRED_ALIASES),
                "5.3.03 manifest must admit ALIAS_BASIC_DATA_REQUIRED_ALIASES");
    }

    @Test
    void editorModelVerificationSourceHasNoDuplicateExactSemanticHistoryClassAliases() throws Exception {
        final Path editorModelJson = Path.of("../compatibility/cubism/verification-src/editor-model.json");
        assertTrue(
                Files.isRegularFile(editorModelJson),
                "Missing editor-model.json at " + editorModelJson.toAbsolutePath());

        final JsonNode root = RuntimeJson.strict().readTree(Files.readString(editorModelJson));
        final Map<String, List<String>> aliasesByOwner = new LinkedHashMap<>();
        final Set<String> removedObsoleteAliases = Set.of(
                "cubism.editor-history.semantic.add-remove-extension.class",
                "cubism.editor-history.semantic.add-morph-target.class",
                "cubism.editor-history.semantic.change-morph-target-param.class",
                "cubism.editor-history.semantic.auto-yure-undoable.class",
                "cubism.editor-history.semantic.add-remove-track.class",
                "cubism.editor-history.semantic.form-animation-undo.class",
                "cubism.editor-history.semantic.form-animation-undo-all.class");

        for (final JsonNode selector : root.path("selectors")) {
            final JsonNode base = selector.path("base");
            final String alias = base.path("alias").asText("");
            assertFalse(
                    removedObsoleteAliases.contains(alias),
                    "Obsolete duplicate semantic history alias must remain removed: " + alias);
            if (!alias.startsWith("cubism.editor-history.semantic.")
                    || !"class".equals(base.path("kind").asText(""))) {
                continue;
            }
            final String baseOwner = base.path("ownerInternalName").asText("");
            if (!baseOwner.isEmpty()) {
                aliasesByOwner
                        .computeIfAbsent(baseOwner, ignored -> new ArrayList<>())
                        .add(alias);
            }
            final JsonNode overrides = selector.path("overrides");
            if (overrides.isObject()) {
                final var fields = overrides.fields();
                while (fields.hasNext()) {
                    final var entry = fields.next();
                    final String overrideOwner =
                            entry.getValue().path("ownerInternalName").asText("");
                    if (!overrideOwner.isEmpty() && !overrideOwner.equals(baseOwner)) {
                        aliasesByOwner
                                .computeIfAbsent(overrideOwner, ignored -> new ArrayList<>())
                                .add(alias + "@" + entry.getKey());
                    }
                }
            }
        }

        final List<String> conflicts = new ArrayList<>();
        for (final Map.Entry<String, List<String>> entry : aliasesByOwner.entrySet()) {
            if (entry.getValue().size() > 1) {
                conflicts.add(entry.getKey() + " -> " + entry.getValue());
            }
        }
        assertTrue(
                conflicts.isEmpty(),
                "Duplicate cubism.editor-history.semantic.*.class selectors detected in editor-model.json: "
                        + conflicts);
    }

    @Test
    void listUndoSelectorsBindToDeepCopySnapshotsAndPreserveLiveTarget() throws Exception {
        final Path editorModelJson = Path.of("../compatibility/cubism/verification-src/editor-model.json");
        assertTrue(
                Files.isRegularFile(editorModelJson),
                "Missing editor-model.json at " + editorModelJson.toAbsolutePath());

        final JsonNode root = RuntimeJson.strict().readTree(Files.readString(editorModelJson));
        final Map<String, JsonNode> byAlias = new LinkedHashMap<>();
        for (final JsonNode selector : root.path("selectors")) {
            final String alias = selector.path("base").path("alias").asText("");
            if ("cubism.editor-history.semantic.list.undo".equals(alias)
                    || "cubism.editor-history.semantic.list.redo".equals(alias)
                    || "cubism.editor-history.semantic.list.target".equals(alias)) {
                byAlias.put(alias, selector);
            }
        }

        assertEquals(3, byAlias.size(), "Expected list.undo, list.redo, and list.target in editor-model.json");
        assertListSelector(
                byAlias.get("cubism.editor-history.semantic.list.undo"),
                "getDeepCopiedEntriesForUndo",
                "()Ljava/util/List;");
        assertListSelector(
                byAlias.get("cubism.editor-history.semantic.list.redo"),
                "getDeepCopiedEntriesForRedo",
                "()Ljava/util/List;");
        assertListSelector(
                byAlias.get("cubism.editor-history.semantic.list.target"), "getTargetList", "()Ljava/util/ArrayList;");
    }

    private static void assertListSelector(
            final JsonNode selector, final String expectedMemberName, final String expectedDescriptor) {
        final JsonNode base = selector.path("base");
        assertEquals("method", base.path("kind").asText());
        assertEquals("com/live2d/undo/ListUndo", base.path("ownerInternalName").asText());
        assertEquals(expectedMemberName, base.path("memberName").asText());
        assertEquals(expectedDescriptor, base.path("descriptor").asText());
        assertEquals(17, base.path("requiredAccessFlags").asInt());
        assertEquals(8, base.path("forbiddenAccessFlags").asInt());
        assertEquals("VERIFIED_STATIC", base.path("status").asText());
        assertEquals("5.0.00-", selector.path("versions").asText());
    }

    private static Set<String> semanticAliases() {
        final LinkedHashSet<String> aliases = new LinkedHashSet<>();
        aliases.addAll(EditorHistorySemanticSelectorContract.GROUP_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.PROPERTY_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.SIMPLE_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.LIST_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.ADD_REMOVE_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.ADD_REMOVE_PARAMETER_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.ADD_REMOVE_PART_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.ADD_REMOVE_DRAWABLE_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.ADD_REMOVE_DEFORMER_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.ADD_REMOVE_PARAMETER_GROUP_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.PART_MEMBERSHIP_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.ART_MESH_FORM_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.WARP_FORM_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.ROTATION_FORM_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.BASIC_DATA_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.ART_PATH_BRUSH_UNDO_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.SCENE_BASIC_DATA_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.SCENE_SELECTION_INFO_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.TRACK_BASIC_DATA_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.TRACK_FORM_ANIMATION_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.SELECTION_PROJECTION_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.GESTURE_BASE_REQUIRED_ALIASES);
        aliases.addAll(EditorHistorySemanticSelectorContract.GESTURE_ACTIONS_REQUIRED_ALIASES);
        return Set.copyOf(aliases);
    }

    private static Set<String> missing(final Set<String> actual, final Set<String> expected) {
        final LinkedHashSet<String> result = new LinkedHashSet<>(expected);
        result.removeAll(actual);
        return Set.copyOf(result);
    }

    private static String internalName(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static Path jarContaining(final Class<?>... types) throws Exception {
        final Path jar = Files.createTempFile("history-selector-mutation-", ".jar");
        jar.toFile().deleteOnExit();
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            for (final Class<?> type : types) {
                final String resource = internalName(type) + ".class";
                out.putNextEntry(new JarEntry(resource));
                try (InputStream in = type.getClassLoader().getResourceAsStream(resource)) {
                    in.transferTo(out);
                }
                out.closeEntry();
            }
        }
        return jar;
    }

    static final class FakeSnapshot {
        private List<?> c;
    }

    static final class FakeActionKind {
        int a() {
            return 100;
        }
    }

    static final class FakeBoxAction {
        private FakeActionKind b;
    }
}
