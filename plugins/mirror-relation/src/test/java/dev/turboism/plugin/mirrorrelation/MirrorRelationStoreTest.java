package dev.turboism.plugin.mirrorrelation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorBoundParameterInfo;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterMode;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationHealthStatus;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectStatus;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class MirrorRelationStoreTest {

    @Test
    void roundTripsPersistedMirrorRelationsAndIcons() {
        final MirrorRelationDefinition def = new MirrorRelationDefinition(
                "rel-eye-1",
                "model-guid-1",
                "左眼 <-> 右眼",
                MirrorObjectKind.ART_MESH,
                "guid-left",
                "guid-right",
                "ArtMesh_EyeL",
                "ArtMesh_EyeR",
                Optional.of(new PartId("Part_Eye")),
                MirrorAxisSpec.custom(12.5f, -4.0f, Math.toRadians(85.0)).withMirrorPosition(false),
                List.of(1, 0, 3, 2),
                List.of(
                        MirrorParameterRule.existingCounterpart("ParamEyeLOpen", "ParamEyeROpen", false, false),
                        MirrorParameterRule.sameParameter("ParamAngleX", true, false)),
                MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                true,
                new MirrorSyncChannels(true, true, false, true),
                true);

        final String json = MirrorRelationStore.serialize(List.of(def));
        final List<MirrorRelationDefinition> parsed = MirrorRelationStore.parse(json);
        assertEquals(1, parsed.size());
        assertEquals(def, parsed.get(0));

        assertEquals(
                16,
                MirrorRelationIcons.forStatus(PartsTreeCustomObjectStatus.ACTIVE)
                        .width());
        assertEquals(
                16,
                MirrorRelationIcons.forStatus(PartsTreeCustomObjectStatus.ERROR).height());

        final MirrorBoundParameterInfo eyeL =
                new MirrorBoundParameterInfo("ParamEyeLOpen", "g1", "左眼 开合", 0f, 1f, 1f, false, List.of(0f, 1f));
        final MirrorParameterRule suggested = MirrorRelationParameterSuggestion.suggestInitialRule(
                eyeL, List.of(eyeL), MirrorAxisSpec.canvasVertical(), true);
        assertEquals(MirrorParameterMode.CREATE_COUNTERPART, suggested.mode());
        assertEquals("ParamEyeROpen", suggested.targetParameterId());
        assertEquals("右眼 开合", suggested.newParameterName());
        assertNotNull(MirrorRelationStore.storagePathForModel("model-guid-1"));
        assertTrue(MirrorRelationParameterSuggestion.suggestMirroredObjectName("左眉")
                .contains("右"));

        final PluginLocalization i18n = new PluginLocalization() {
            @Override
            public Locale locale() {
                return Locale.ENGLISH;
            }

            @Override
            public String text(final String key) {
                return key;
            }

            @Override
            public String format(final String key, final Object... args) {
                return key;
            }

            @Override
            public boolean contains(final String key) {
                return true;
            }
        };
        final PanelView inspector =
                MirrorRelationInspectorView.build(def, MirrorRelationHealthStatus.HEALTHY, "", "左眼", "右眼", i18n);
        assertTrue(inspector instanceof PanelView.Column col && col.children().size() == 6);

        final Set<PartId> validParts = Set.of(new PartId("PartArmL"), new PartId("PartArmR"));
        assertEquals(
                Optional.of(new PartId("PartArmL")),
                MirrorRelationPlugin.selectNearestParentPart(
                        Optional.of(new PartId("PartArmL")), Optional.of(new PartId("PartArmR")), validParts));
        assertEquals(
                Optional.of(new PartId("PartArmR")),
                MirrorRelationPlugin.selectNearestParentPart(
                        Optional.empty(), Optional.of(new PartId("PartArmR")), validParts));
        assertEquals(
                Optional.empty(),
                MirrorRelationPlugin.selectNearestParentPart(
                        Optional.of(new PartId("__RootPart__")), Optional.empty(), validParts));
    }
}
