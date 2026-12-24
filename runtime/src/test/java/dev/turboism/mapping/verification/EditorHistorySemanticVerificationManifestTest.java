package dev.turboism.mapping.verification;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.selector.EditorHistorySemanticSelectorContract;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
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
        return Set.copyOf(aliases);
    }

    private static Set<String> missing(final Set<String> actual, final Set<String> expected) {
        final LinkedHashSet<String> result = new LinkedHashSet<>(expected);
        result.removeAll(actual);
        return Set.copyOf(result);
    }
}
