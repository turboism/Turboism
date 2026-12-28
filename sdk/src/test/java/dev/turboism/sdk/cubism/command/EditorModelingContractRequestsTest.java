package dev.turboism.sdk.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.AutoDeformerSlot;
import dev.turboism.sdk.cubism.model.YureDeformConfig;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class EditorModelingContractRequestsTest {

    @Test
    void autoCreateDeformersSupportsLegacyAndExplicitSlotAssignments() {
        var legacy = new EditorAutoCreateDeformersRequest("  Head  ", true);
        assertEquals("Head", legacy.rootDeformerName());
        assertTrue(legacy.includeHiddenObjects());
        assertTrue(legacy.slotAssignments().isEmpty());
        assertEquals(EditorParameterizedCommand.AUTO_CREATE_DEFORMERS, legacy.command());

        var slots = Map.of(new ArtMeshId("ArtMesh_0"), AutoDeformerSlot.FACE);
        var explicit = new EditorAutoCreateDeformersRequest("Body", false, slots);
        assertEquals(slots, explicit.slotAssignments());

        var nullSlots = new EditorAutoCreateDeformersRequest("Body", false, null);
        assertTrue(nullSlots.slotAssignments().isEmpty());

        assertThrows(NullPointerException.class, () -> new EditorAutoCreateDeformersRequest(null, false));
        assertThrows(IllegalArgumentException.class, () -> new EditorAutoCreateDeformersRequest("   ", false));
    }

    @Test
    void createYureSupportsLegacyParameterTargetedAndFullConfigs() {
        var legacy = new EditorCreateYureRequest(true, "TOP", false);
        assertTrue(legacy.syncLeftRight());
        assertEquals("TOP", legacy.rootDirection());
        assertFalse(legacy.flip());
        assertNull(legacy.parameterId());
        assertNull(legacy.leftConfig());
        assertNull(legacy.rightConfig());
        assertEquals(EditorParameterizedCommand.CREATE_YURE, legacy.command());

        var targeted = new EditorCreateYureRequest(false, "LEFT", true, "  ParamHair  ");
        assertEquals("ParamHair", targeted.parameterId());

        var left = new YureDeformConfig.Spec(10f, 20f, 0.2f, 0.5);
        var right = new YureDeformConfig.Spec(15f, 25f, 0.3f, 0.6);
        var full = new EditorCreateYureRequest(false, "BOTTOM", false, "ParamHair", left, right);
        assertEquals(left, full.leftConfig());
        assertEquals(right, full.rightConfig());

        assertThrows(NullPointerException.class, () -> new EditorCreateYureRequest(true, null, false));
        assertThrows(IllegalArgumentException.class, () -> new EditorCreateYureRequest(true, "  ", false));
        assertThrows(IllegalArgumentException.class, () -> new EditorCreateYureRequest(true, "TOP", false, "   "));
    }

    @Test
    void autoBlend4CornerSupportsLegacyAndExplicitParametersAndCorners() {
        var legacy = new EditorAutoBlend4CornerRequest(true, false, true, false);
        assertTrue(legacy.blendMesh());
        assertFalse(legacy.blendDeformer());
        assertTrue(legacy.blendOpacity());
        assertFalse(legacy.blendDrawOrder());
        assertNull(legacy.parameter1Id());
        assertNull(legacy.parameter2Id());
        assertTrue(legacy.applyTopLeft());
        assertTrue(legacy.applyTopRight());
        assertTrue(legacy.applyBottomLeft());
        assertTrue(legacy.applyBottomRight());
        assertEquals(EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT, legacy.targetScope());
        assertEquals(EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM, legacy.baseType());
        assertFalse(legacy.ignoreLocked());
        assertFalse(legacy.ignoreInvisible());
        assertEquals(EditorParameterizedCommand.AUTO_BLEND_4_CORNER, legacy.command());

        var sixArg = new EditorAutoBlend4CornerRequest(true, true, false, false, " ParamAngleX ", " ParamAngleY ");
        assertEquals("ParamAngleX", sixArg.parameter1Id());
        assertEquals("ParamAngleY", sixArg.parameter2Id());
        assertEquals(EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT, sixArg.targetScope());
        assertEquals(EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM, sixArg.baseType());
        assertFalse(sixArg.ignoreLocked());
        assertFalse(sixArg.ignoreInvisible());

        var explicit = new EditorAutoBlend4CornerRequest(
                false, false, true, true, " ParamAngleX ", " ParamAngleY ", true, false, false, true);
        assertEquals("ParamAngleX", explicit.parameter1Id());
        assertEquals("ParamAngleY", explicit.parameter2Id());
        assertTrue(explicit.applyTopLeft());
        assertFalse(explicit.applyTopRight());
        assertFalse(explicit.applyBottomLeft());
        assertTrue(explicit.applyBottomRight());
        assertEquals(EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT, explicit.targetScope());
        assertEquals(EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM, explicit.baseType());
        assertFalse(explicit.ignoreLocked());
        assertFalse(explicit.ignoreInvisible());

        var full = new EditorAutoBlend4CornerRequest(
                true,
                true,
                true,
                false,
                "ParamAngleX",
                "ParamAngleY",
                true,
                true,
                false,
                false,
                EditorAutoBlend4CornerRequest.TargetType.ALL_OBJECT,
                EditorAutoBlend4CornerRequest.BaseType.USE_CENTER_OF_PARAM,
                true,
                true);
        assertEquals(EditorAutoBlend4CornerRequest.TargetType.ALL_OBJECT, full.targetScope());
        assertEquals(EditorAutoBlend4CornerRequest.BaseType.USE_CENTER_OF_PARAM, full.baseType());
        assertTrue(full.ignoreLocked());
        assertTrue(full.ignoreInvisible());

        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorAutoBlend4CornerRequest(
                        true, true, false, false, "   ", "ParamAngleY", true, true, true, true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorAutoBlend4CornerRequest(
                        true, true, false, false, "ParamAngleX", "  ", true, true, true, true));
        assertThrows(
                NullPointerException.class,
                () -> new EditorAutoBlend4CornerRequest(
                        true,
                        true,
                        false,
                        false,
                        "ParamAngleX",
                        "ParamAngleY",
                        true,
                        true,
                        true,
                        true,
                        null,
                        EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                        false,
                        false));
        assertThrows(
                NullPointerException.class,
                () -> new EditorAutoBlend4CornerRequest(
                        true,
                        true,
                        false,
                        false,
                        "ParamAngleX",
                        "ParamAngleY",
                        true,
                        true,
                        true,
                        true,
                        EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT,
                        null,
                        false,
                        false));
    }

    @Test
    void textureAtlasSupportsLegacyByNameAndByIndexTargeting() {
        var legacy = new EditorTextureAtlasRequest(2048, 1024, "MainAtlas");
        assertEquals(2048, legacy.width());
        assertEquals(1024, legacy.height());
        assertEquals("MainAtlas", legacy.atlasName());
        assertNull(legacy.targetAtlasName());
        assertNull(legacy.targetAtlasIndex());
        assertEquals(EditorParameterizedCommand.TEXTURE_ATLAS, legacy.command());

        var byName = EditorTextureAtlasRequest.byName(" Texture_01 ", 4096, 2048, "HairAtlas");
        assertEquals("Texture_01", byName.targetAtlasName());
        assertNull(byName.targetAtlasIndex());

        var byIndex = EditorTextureAtlasRequest.byIndex(2, 1024, 1024, "PropsAtlas");
        assertNull(byIndex.targetAtlasName());
        assertEquals(2, byIndex.targetAtlasIndex());

        assertThrows(IllegalArgumentException.class, () -> EditorTextureAtlasRequest.byName("  ", 1024, 1024, "Atlas"));
        assertThrows(IllegalArgumentException.class, () -> EditorTextureAtlasRequest.byIndex(-1, 1024, 1024, "Atlas"));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorTextureAtlasRequest(1024, 1024, "Atlas", "Texture_01", 1));
    }

    @Test
    void inversionOfMovementSupportsLegacySingleMultiParamDeduplicationAndOptions() {
        var legacy = new EditorInversionOfMovementRequest("  ParamAngleX  ", true, false);
        assertEquals("ParamAngleX", legacy.parameterId());
        assertEquals(List.of("ParamAngleX"), legacy.parameterIds());
        assertTrue(legacy.invertHorizontal());
        assertFalse(legacy.invertVertical());
        assertFalse(legacy.skipSetupCulling());
        assertEquals(Optional.empty(), legacy.reflectRotDeformerPosition());
        assertEquals(EditorParameterizedCommand.INVERSION_OF_MOVEMENT, legacy.command());

        var multi = new EditorInversionOfMovementRequest(
                List.of(" ParamAngleX ", "ParamBodyAngleX", "ParamAngleX"), true, true, true, Optional.of(false));
        assertEquals("ParamAngleX", multi.parameterId());
        assertEquals(List.of("ParamAngleX", "ParamBodyAngleX"), multi.parameterIds());
        assertTrue(multi.invertHorizontal());
        assertTrue(multi.invertVertical());
        assertTrue(multi.skipSetupCulling());
        assertEquals(Optional.of(false), multi.reflectRotDeformerPosition());

        var nullOption = new EditorInversionOfMovementRequest(List.of("ParamAngleX"), false, true, false, null);
        assertEquals(Optional.empty(), nullOption.reflectRotDeformerPosition());

        assertThrows(
                NullPointerException.class, () -> new EditorInversionOfMovementRequest((String) null, true, false));
        assertThrows(
                NullPointerException.class,
                () -> new EditorInversionOfMovementRequest((List<String>) null, true, false, false, Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> new EditorInversionOfMovementRequest("   ", true, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorInversionOfMovementRequest(List.of(), true, false, false, Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorInversionOfMovementRequest(List.of("ParamAngleX", "  "), true, false));
        assertThrows(
                NullPointerException.class,
                () -> new EditorInversionOfMovementRequest(Arrays.asList("ParamAngleX", null), true, false));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorInversionOfMovementRequest(List.of("ParamAngleX"), false, false));
    }
}
