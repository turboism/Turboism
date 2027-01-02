package dev.turboism.sdk.cubism.history;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class HistoryVocabularyTest {

    @Test
    void standardVocabularyLoadsAllDeclaredCategoriesAndIsCached() {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        assertSame(vocabulary, HistoryVocabulary.standard());

        assertTrue(vocabulary.targets().size() >= 68, "expected at least 68 targets (53+ structured and 15 SWING.*)");
        assertTrue(vocabulary.properties().size() >= 64, "expected at least 64 properties");
        assertTrue(vocabulary.degradations().size() >= 47, "expected at least 47 degradation codes");

        final long swingTier1Count = vocabulary.targets().values().stream()
                .filter(entry -> "SWING_TIER1".equals(entry.category()))
                .count();
        assertEquals(16, swingTier1Count, "expected all 16 SWING.* Tier-1 domain targets");

        final long swingDegradationCount = vocabulary.degradations().keySet().stream()
                .filter(code -> code.startsWith("history.swing."))
                .count();
        assertEquals(42, swingDegradationCount, "expected all 42 history.swing.* degradation codes");

        assertTrue(vocabulary.target("ROTATE_3D").isPresent());
        assertTrue(vocabulary.target("WARP_BEZIER_EXTENSION").isPresent());
        assertTrue(vocabulary.target("MESH_GENERATE_SETTING").isPresent());
        assertTrue(vocabulary.target("SWING.PHYSICS").isPresent());
        assertTrue(vocabulary.target("SWING.MANAGER").isPresent());
        assertTrue(
                vocabulary.degradation("history.swing.legacy-ui.opaque-value").isPresent());
        assertTrue(vocabulary.property("atlasIndex").isPresent());
        assertTrue(vocabulary.property("trackIndex").isPresent());
        assertTrue(vocabulary.property("bezierDivision").isPresent());
        assertTrue(vocabulary.property("meshGenerateSetting").isPresent());
        assertTrue(vocabulary.property("vertexBindings").isPresent());
        assertTrue(vocabulary.property("keyformValuesBatch").isPresent());
        assertTrue(vocabulary.property("keyformDrawOrdersBatch").isPresent());
        assertTrue(vocabulary.property("keyformControlPoints").isPresent());
        assertTrue(vocabulary.property("parameterBinding").isPresent());
        assertTrue(vocabulary.property("physicsEnabled").isPresent());
        assertTrue(vocabulary.property("physicsInputs").isPresent());
        assertTrue(vocabulary.property("physicsOutputs").isPresent());
        assertTrue(vocabulary.property("physicsVertices").isPresent());
        assertTrue(vocabulary.property("physicsTotalAngle").isPresent());
        assertTrue(vocabulary.property("physicsPositionNormalization").isPresent());
        assertTrue(vocabulary.property("physicsAngleNormalization").isPresent());
        assertTrue(vocabulary.valueToken("PHYSICS_NORMALIZATION_RANGE").isPresent());
        assertTrue(vocabulary.valueToken("UNSET").isPresent());
        assertTrue(vocabulary.valueToken("TEXTURE_INPUT_NONE").isPresent());
        assertTrue(vocabulary.valueToken("TEXTURE_INPUT_MODEL_IMAGE").isPresent());
        assertTrue(vocabulary.valueToken("TEXTURE_INPUT_MODEL_IMAGE_ID").isPresent());
        assertTrue(vocabulary.valueToken("TEXTURE_INPUT_ATLAS_ID").isPresent());
        assertTrue(vocabulary.valueToken("PARAMETER_KEYS_SUMMARY").isPresent());
        assertTrue(vocabulary.valueToken("PARAMETER_BINDING_KEYS").isPresent());
        assertTrue(vocabulary.valueToken("DOMAIN_EDIT_LEVEL").isPresent());
        assertTrue(vocabulary.valueToken("DOMAIN_BEZIER_COL").isPresent());
        assertTrue(vocabulary.valueToken("DOMAIN_BEZIER_ROW").isPresent());
        assertTrue(vocabulary.valueToken("DOMAIN_OUTER_DENSITY").isPresent());
        assertTrue(vocabulary.valueToken("DOMAIN_INNER_DENSITY").isPresent());
        assertTrue(vocabulary.valueToken("DOMAIN_MARGIN").isPresent());
        assertTrue(vocabulary.valueToken("DOMAIN_INNER_MARGIN").isPresent());
        assertTrue(vocabulary.valueToken("DOMAIN_MIN_MARGIN").isPresent());
        assertTrue(vocabulary.valueToken("DOMAIN_DENSITY_SCALE").isPresent());
        assertTrue(vocabulary.valueToken("DOMAIN_MIN_BOUNDS_PT").isPresent());
        assertTrue(vocabulary.valueToken("DOMAIN_THRESHOLD_ALPHA").isPresent());
        assertTrue(vocabulary
                .degradation("history.swing.tier1-projected")
                .map(HistoryVocabulary.DegradationEntry::preferDomainTarget)
                .orElse(false));
        assertTrue(vocabulary.valueTokens().size() >= 25, "expected declared structured value tokens");
        assertTrue(vocabulary.subEditorDomains().size() >= 19, "expected Swing and native sub-editor domains");
        assertTrue(vocabulary.valueToken("BOOL_TRUE").isPresent());
        assertTrue(vocabulary.valueToken("REVERSED").isPresent());
        assertTrue(vocabulary.valueToken("IMAGE_SIZE").isPresent());
        assertTrue(vocabulary.valueToken("FORM_ANIMATION_ALL_FRAMES").isPresent());
        assertTrue(vocabulary.valueToken("SUMMARY_LIST").isPresent());
        assertEquals(
                "SWING.PHYSICS",
                vocabulary
                        .subEditorDomainForTarget("PHYSICS_SETTINGS")
                        .orElseThrow()
                        .domain());
        assertEquals(
                "MOTION_SYNC",
                vocabulary.subEditorDomainForTarget("MOTION_SYNC").orElseThrow().domain());
        assertEquals(
                "ANIMATION",
                vocabulary
                        .subEditorDomainForTarget("ANIMATION_TRACK")
                        .orElseThrow()
                        .domain());
        assertEquals(
                "BLEND_SHAPE",
                vocabulary
                        .subEditorDomainForTarget("BLEND_SHAPE_BINDING")
                        .orElseThrow()
                        .domain());
        assertEquals(
                "AUTO_YURE",
                vocabulary.subEditorDomainForTarget("AUTO_YURE").orElseThrow().domain());
        assertEquals(
                "DEFORM_PATH",
                vocabulary.subEditorDomainForTarget("DEFORM_PATH").orElseThrow().domain());
        assertFalse(vocabulary.requiredI18nKeys().isEmpty());
        for (final HistoryVocabulary.ValueTokenEntry token :
                vocabulary.valueTokens().values()) {
            assertTrue(
                    vocabulary.requiredI18nKeys().contains(token.i18nKey()),
                    "requiredI18nKeys missing valueToken key: " + token.i18nKey());
        }
        for (final HistoryVocabulary.SubEditorDomainEntry domain :
                vocabulary.subEditorDomains().values()) {
            assertTrue(
                    vocabulary.requiredI18nKeys().contains(domain.i18nKey()),
                    "requiredI18nKeys missing subEditorDomain key: " + domain.i18nKey());
        }
    }

    @Test
    void valueTokenEncodeAndParseRoundTripsNestedAndEscapedArguments() {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();

        assertEquals("@hv:BOOL_TRUE", HistoryVocabulary.encodeBoolean(true));
        assertEquals("@hv:BOOL_FALSE", HistoryVocabulary.encodeBoolean(false));

        final HistoryVocabulary.ParsedValueToken boolTrue = vocabulary
                .parseValueToken(HistoryVocabulary.encodeBoolean(true))
                .orElseThrow();
        assertEquals("BOOL_TRUE", boolTrue.entry().name());
        assertTrue(boolTrue.arguments().isEmpty());

        final String itemCount = HistoryVocabulary.encodeValueToken("ITEM_COUNT", "3");
        final String reversed = HistoryVocabulary.encodeValueToken("REVERSED", itemCount);
        final HistoryVocabulary.ParsedValueToken parsedReversed =
                vocabulary.parseValueToken(reversed).orElseThrow();
        assertEquals("REVERSED", parsedReversed.entry().name());
        assertEquals(java.util.List.of(itemCount), parsedReversed.arguments());
        final HistoryVocabulary.ParsedValueToken parsedInner =
                vocabulary.parseValueToken(parsedReversed.arguments().get(0)).orElseThrow();
        assertEquals("ITEM_COUNT", parsedInner.entry().name());
        assertEquals(java.util.List.of("3"), parsedInner.arguments());

        final String escaped = HistoryVocabulary.encodeValueToken("AUTO_YURE_PARAM", "Param(A,B)\\1");
        final HistoryVocabulary.ParsedValueToken parsedEscaped =
                vocabulary.parseValueToken(escaped).orElseThrow();
        assertEquals(java.util.List.of("Param(A,B)\\1"), parsedEscaped.arguments());

        final String keysSummary = HistoryVocabulary.encodeValueToken("PARAMETER_KEYS_SUMMARY", "64", "-30.0", "30.0");
        final String bindingKeys =
                HistoryVocabulary.encodeValueToken("PARAMETER_BINDING_KEYS", "ParamAngleX", keysSummary);
        final HistoryVocabulary.ParsedValueToken parsedBinding =
                vocabulary.parseValueToken(bindingKeys).orElseThrow();
        assertEquals("PARAMETER_BINDING_KEYS", parsedBinding.entry().name());
        assertEquals(java.util.List.of("ParamAngleX", keysSummary), parsedBinding.arguments());
        final HistoryVocabulary.ParsedValueToken parsedSummary =
                vocabulary.parseValueToken(parsedBinding.arguments().get(1)).orElseThrow();
        assertEquals("PARAMETER_KEYS_SUMMARY", parsedSummary.entry().name());
        assertEquals(java.util.List.of("64", "-30.0", "30.0"), parsedSummary.arguments());

        assertEquals("@hv:UNSET", HistoryVocabulary.encodeValueToken("UNSET"));
        assertEquals("@hv:TEXTURE_INPUT_NONE", HistoryVocabulary.encodeValueToken("TEXTURE_INPUT_NONE"));
        assertEquals("@hv:TEXTURE_INPUT_MODEL_IMAGE", HistoryVocabulary.encodeValueToken("TEXTURE_INPUT_MODEL_IMAGE"));
        assertEquals(
                java.util.List.of("img-1"),
                vocabulary
                        .parseValueToken(HistoryVocabulary.encodeValueToken("TEXTURE_INPUT_MODEL_IMAGE_ID", "img-1"))
                        .orElseThrow()
                        .arguments());
        assertEquals(
                java.util.List.of("atlas-1"),
                vocabulary
                        .parseValueToken(HistoryVocabulary.encodeValueToken("TEXTURE_INPUT_ATLAS_ID", "atlas-1"))
                        .orElseThrow()
                        .arguments());

        assertEquals(
                java.util.List.of("-1.0", "0.0", "1.0"),
                vocabulary
                        .parseValueToken(
                                HistoryVocabulary.encodeValueToken("PHYSICS_NORMALIZATION_RANGE", "-1.0", "0.0", "1.0"))
                        .orElseThrow()
                        .arguments());
        assertThrows(
                IllegalArgumentException.class,
                () -> HistoryVocabulary.encodeValueToken("PHYSICS_NORMALIZATION_RANGE", "-1.0", "0.0"));

        assertTrue(vocabulary.parseValueToken("plain text").isEmpty());
        assertTrue(vocabulary.parseValueToken("@hv:UNKNOWN_TOKEN").isEmpty());
        assertTrue(vocabulary.parseValueToken("@hv:IMAGE_SIZE(1024)").isEmpty());
        assertTrue(vocabulary.parseValueToken("@hv:IMAGE_SIZE(1024,1024").isEmpty());
        assertThrows(IllegalArgumentException.class, () -> HistoryVocabulary.encodeValueToken("UNDECLARED_TOKEN"));
        assertThrows(IllegalArgumentException.class, () -> HistoryVocabulary.encodeValueToken("IMAGE_SIZE", "1024"));
    }

    @Test
    void viewsAreUnmodifiable() {
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        assertThrows(
                UnsupportedOperationException.class, () -> vocabulary.targets().clear());
        assertThrows(
                UnsupportedOperationException.class,
                () -> vocabulary.properties().clear());
        assertThrows(
                UnsupportedOperationException.class,
                () -> vocabulary.degradations().clear());
        assertThrows(
                UnsupportedOperationException.class,
                () -> vocabulary.valueTokens().clear());
        assertThrows(
                UnsupportedOperationException.class,
                () -> vocabulary.subEditorDomains().clear());
        assertThrows(
                UnsupportedOperationException.class,
                () -> vocabulary.requiredI18nKeys().clear());
    }

    @Test
    void rejectsMalformedOrUnsupportedVocabularyJson() {
        assertThrows(IllegalArgumentException.class, () -> HistoryVocabulary.parse("{}"));
        assertThrows(
                IllegalArgumentException.class,
                () -> HistoryVocabulary.parse(
                        "{\"format\":\"wrong\",\"schemaVersion\":1,\"targets\":[],\"properties\":[],\"degradations\":[]}"));
        assertThrows(
                IllegalArgumentException.class,
                () -> HistoryVocabulary.parse(
                        "{\"format\":\"turboism.history-vocabulary/v1\",\"schemaVersion\":2,\"targets\":[],\"properties\":[],\"degradations\":[]}"));
    }
}
