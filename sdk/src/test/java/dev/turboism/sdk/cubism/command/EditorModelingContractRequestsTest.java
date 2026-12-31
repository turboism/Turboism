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
        assertFalse(full.blendMultiplyColor());
        assertFalse(full.blendScreenColor());

        var withColors = new EditorAutoBlend4CornerRequest(
                false,
                false,
                false,
                false,
                "ParamAngleX",
                "ParamAngleY",
                true,
                false,
                true,
                false,
                EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT,
                EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                false,
                false,
                true,
                true);
        assertTrue(withColors.blendMultiplyColor());
        assertTrue(withColors.blendScreenColor());

        var screenColorOnly = new EditorAutoBlend4CornerRequest(
                false,
                false,
                false,
                false,
                null,
                null,
                true,
                true,
                true,
                true,
                EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT,
                EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                false,
                false,
                false,
                true);
        assertFalse(screenColorOnly.blendMultiplyColor());
        assertTrue(screenColorOnly.blendScreenColor());

        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorAutoBlend4CornerRequest(
                        false,
                        false,
                        false,
                        false,
                        null,
                        null,
                        true,
                        true,
                        true,
                        true,
                        EditorAutoBlend4CornerRequest.TargetType.SELECTED_OBJECT,
                        EditorAutoBlend4CornerRequest.BaseType.USE_DEFAULT_VALUE_OF_PARAM,
                        false,
                        false,
                        false,
                        false));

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

        for (int validDim : new int[] {32, 64, 128, 256, 512, 1024, 2048, 4096, 8192, 16_384}) {
            var req = new EditorTextureAtlasRequest(validDim, validDim, "Atlas_" + validDim);
            assertEquals(validDim, req.width());
            assertEquals(validDim, req.height());
        }
        for (int invalidDim : new int[] {-64, 0, 16, 31, 33, 100, 1000, 3000, 32_768}) {
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new EditorTextureAtlasRequest(invalidDim, 1024, "BadWidth"),
                    "width=" + invalidDim + " must be rejected");
            assertThrows(
                    IllegalArgumentException.class,
                    () -> new EditorTextureAtlasRequest(1024, invalidDim, "BadHeight"),
                    "height=" + invalidDim + " must be rejected");
        }

        // Backward-compatible defaults on legacy 3-arg and 5-arg constructors.
        assertEquals(EditorTextureAtlasRequest.AutoInsertType.VISIBLE, legacy.autoInsertType());
        assertEquals(EditorTextureAtlasRequest.AutoLayoutConfig.defaults(), legacy.autoLayout());
        assertTrue(legacy.autoLayout().enabled());
        assertNull(legacy.autoLayout().margin());
        assertNull(legacy.autoLayout().allowRotation());
        assertNull(legacy.autoLayout().useModelImageBounds());
        assertNull(legacy.autoLayout().scale());

        var legacyFiveArg = new EditorTextureAtlasRequest(2048, 1024, "MainAtlas", null, 0);
        assertEquals(EditorTextureAtlasRequest.AutoInsertType.VISIBLE, legacyFiveArg.autoInsertType());
        assertEquals(EditorTextureAtlasRequest.AutoLayoutConfig.defaults(), legacyFiveArg.autoLayout());

        // Null autoInsertType / autoLayout normalize to VISIBLE / defaults.
        var normalized = new EditorTextureAtlasRequest(2048, 2048, "NormAtlas", null, null, null, null);
        assertEquals(EditorTextureAtlasRequest.AutoInsertType.VISIBLE, normalized.autoInsertType());
        assertEquals(EditorTextureAtlasRequest.AutoLayoutConfig.defaults(), normalized.autoLayout());

        // Explicit creation options with overrides.
        var customLayout = EditorTextureAtlasRequest.AutoLayoutConfig.of(8, Boolean.FALSE, Boolean.TRUE, 0.75);
        var createdAll = EditorTextureAtlasRequest.forCreation(
                2048, 2048, "AllAtlas", EditorTextureAtlasRequest.AutoInsertType.ALL, customLayout);
        assertEquals(EditorTextureAtlasRequest.AutoInsertType.ALL, createdAll.autoInsertType());
        assertEquals(customLayout, createdAll.autoLayout());
        assertEquals(8, createdAll.autoLayout().margin());
        assertEquals(Boolean.FALSE, createdAll.autoLayout().allowRotation());
        assertEquals(Boolean.TRUE, createdAll.autoLayout().useModelImageBounds());
        assertEquals(0.75, createdAll.autoLayout().scale());

        // Margin 0 is valid; NONE with defaults or disabled auto-layout is valid.
        var zeroMargin = EditorTextureAtlasRequest.AutoLayoutConfig.of(0, null, null, null);
        assertEquals(0, zeroMargin.margin());
        var noneDefault = EditorTextureAtlasRequest.forCreation(
                1024, 1024, "EmptyAtlas", EditorTextureAtlasRequest.AutoInsertType.NONE, null);
        assertEquals(EditorTextureAtlasRequest.AutoInsertType.NONE, noneDefault.autoInsertType());
        var noneDisabled = EditorTextureAtlasRequest.forCreation(
                1024,
                1024,
                "EmptyAtlas2",
                EditorTextureAtlasRequest.AutoInsertType.NONE,
                EditorTextureAtlasRequest.AutoLayoutConfig.disabled());
        assertFalse(noneDisabled.autoLayout().enabled());

        // Invalid AutoLayoutConfig values are rejected upfront.
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorTextureAtlasRequest.AutoLayoutConfig.of(-1, null, null, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorTextureAtlasRequest.AutoLayoutConfig.of(null, null, null, 0.0));
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorTextureAtlasRequest.AutoLayoutConfig.of(null, null, null, -0.5));
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorTextureAtlasRequest.AutoLayoutConfig.of(null, null, null, Double.NaN));
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorTextureAtlasRequest.AutoLayoutConfig.of(null, null, null, Double.POSITIVE_INFINITY));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorTextureAtlasRequest.AutoLayoutConfig(false, 4, null, null, null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorTextureAtlasRequest.AutoLayoutConfig(false, null, true, null, null));

        // Conflicting combinations with NONE or existing-atlas targeting are rejected.
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorTextureAtlasRequest.forCreation(
                        1024, 1024, "BadNone", EditorTextureAtlasRequest.AutoInsertType.NONE, customLayout));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorTextureAtlasRequest(
                        1024,
                        1024,
                        "BadTargetName",
                        "Texture_00",
                        null,
                        EditorTextureAtlasRequest.AutoInsertType.ALL,
                        null));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorTextureAtlasRequest(
                        1024,
                        1024,
                        "BadTargetIndex",
                        null,
                        1,
                        EditorTextureAtlasRequest.AutoInsertType.VISIBLE,
                        EditorTextureAtlasRequest.AutoLayoutConfig.disabled()));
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

    @Test
    void editReverseAllKeysSupportsLegacySingleAndMultiParamDeduplication() {
        var legacy = new EditorEditReverseAllKeysRequest("  ParamAngleX  ");
        assertEquals("ParamAngleX", legacy.parameterId());
        assertEquals(List.of("ParamAngleX"), legacy.parameterIds());
        assertEquals(EditorParameterizedCommand.EDIT_REVERSE_ALL_KEYS, legacy.command());

        var multi = new EditorEditReverseAllKeysRequest(
                List.of(" ParamAngleX ", "ParamAngleY", "ParamAngleX", " ParamBlendA "));
        assertEquals("ParamAngleX", multi.parameterId());
        assertEquals(List.of("ParamAngleX", "ParamAngleY", "ParamBlendA"), multi.parameterIds());

        assertThrows(NullPointerException.class, () -> new EditorEditReverseAllKeysRequest((String) null));
        assertThrows(NullPointerException.class, () -> new EditorEditReverseAllKeysRequest((List<String>) null));
        assertThrows(IllegalArgumentException.class, () -> new EditorEditReverseAllKeysRequest("   "));
        assertThrows(IllegalArgumentException.class, () -> new EditorEditReverseAllKeysRequest(List.of()));
        assertThrows(
                IllegalArgumentException.class, () -> new EditorEditReverseAllKeysRequest(List.of("ParamAngleX", " ")));
        assertThrows(
                NullPointerException.class,
                () -> new EditorEditReverseAllKeysRequest(Arrays.asList("ParamAngleX", null)));
    }

    @Test
    void editMultiKeySupportsLegacyExpandedModesColorsKeyFiltersAndValidation() {
        var legacy = new EditorEditMultiKeyRequest(Optional.of(0.75f), Optional.of(420));
        assertEquals(Optional.of(0.75f), legacy.opacity());
        assertEquals(Optional.of(420), legacy.drawOrder());
        assertEquals(EditorEditMultiKeyRequest.MultiKeyValueMode.ABSOLUTE, legacy.opacityMode());
        assertEquals(EditorEditMultiKeyRequest.MultiKeyValueMode.ABSOLUTE, legacy.drawOrderMode());
        assertEquals(Optional.empty(), legacy.multiplyColor());
        assertEquals(EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE, legacy.multiplyColorMode());
        assertEquals(Optional.empty(), legacy.screenColor());
        assertEquals(EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE, legacy.screenColorMode());
        assertTrue(legacy.normalParameterKeys().isEmpty());
        assertTrue(legacy.blendShapeParameterKeys().isEmpty());
        assertEquals(EditorEditMultiKeyRequest.UnfilteredKeyScope.ALL_KEYFORMS, legacy.unfilteredKeyScope());
        assertEquals(EditorParameterizedCommand.EDIT_MULTIKEY, legacy.command());

        var colorMul = new EditorEditMultiKeyRequest.MultiKeyColor(0.5f, 0.25f, 1.0f);
        var colorScr = new EditorEditMultiKeyRequest.MultiKeyColor(0.1f, 0.2f, 0.3f);
        var normalSel = new EditorEditMultiKeyRequest.ParameterKeySelection(" ParamAngleX ", List.of(-30.0f, 30.0f));
        assertEquals("ParamAngleX", normalSel.parameterId());
        var morphSel = new EditorEditMultiKeyRequest.ParameterKeySelection("ParamBlendA", List.of(0.0f, 1.0f));

        var relativeAndColors = new EditorEditMultiKeyRequest(
                Optional.of(-0.25f),
                Optional.of(-150),
                EditorEditMultiKeyRequest.MultiKeyValueMode.RELATIVE,
                EditorEditMultiKeyRequest.MultiKeyValueMode.RELATIVE,
                Optional.of(colorMul),
                EditorEditMultiKeyRequest.MultiKeyColorBlendMode.MULTIPLY,
                Optional.of(colorScr),
                EditorEditMultiKeyRequest.MultiKeyColorBlendMode.SCREEN,
                List.of(normalSel),
                List.of(morphSel),
                EditorEditMultiKeyRequest.UnfilteredKeyScope.CURRENT_KEYFORM);
        assertEquals(Optional.of(-0.25f), relativeAndColors.opacity());
        assertEquals(Optional.of(-150), relativeAndColors.drawOrder());
        assertEquals(EditorEditMultiKeyRequest.MultiKeyValueMode.RELATIVE, relativeAndColors.opacityMode());
        assertEquals(EditorEditMultiKeyRequest.MultiKeyValueMode.RELATIVE, relativeAndColors.drawOrderMode());
        assertEquals(Optional.of(colorMul), relativeAndColors.multiplyColor());
        assertEquals(EditorEditMultiKeyRequest.MultiKeyColorBlendMode.MULTIPLY, relativeAndColors.multiplyColorMode());
        assertEquals(Optional.of(colorScr), relativeAndColors.screenColor());
        assertEquals(EditorEditMultiKeyRequest.MultiKeyColorBlendMode.SCREEN, relativeAndColors.screenColorMode());
        assertEquals(1, relativeAndColors.normalParameterKeys().size());
        assertEquals(1, relativeAndColors.blendShapeParameterKeys().size());
        assertEquals(
                EditorEditMultiKeyRequest.UnfilteredKeyScope.CURRENT_KEYFORM, relativeAndColors.unfilteredKeyScope());

        // Color-only request is valid even when opacity and drawOrder are empty.
        var colorOnly = new EditorEditMultiKeyRequest(
                Optional.empty(),
                Optional.empty(),
                EditorEditMultiKeyRequest.MultiKeyValueMode.ABSOLUTE,
                EditorEditMultiKeyRequest.MultiKeyValueMode.ABSOLUTE,
                Optional.of(colorMul),
                EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE,
                Optional.empty(),
                EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE,
                List.of(),
                List.of(),
                EditorEditMultiKeyRequest.UnfilteredKeyScope.ALL_KEYFORMS);
        assertEquals(Optional.of(colorMul), colorOnly.multiplyColor());

        // Validation failures.
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditMultiKeyRequest(Optional.empty(), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditMultiKeyRequest(Optional.of(-0.1f), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditMultiKeyRequest(Optional.of(1.1f), Optional.empty()));
        assertThrows(
                IllegalArgumentException.class, () -> new EditorEditMultiKeyRequest(Optional.empty(), Optional.of(-1)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditMultiKeyRequest(Optional.empty(), Optional.of(1001)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditMultiKeyRequest(
                        Optional.of(-1.1f),
                        Optional.empty(),
                        EditorEditMultiKeyRequest.MultiKeyValueMode.RELATIVE,
                        EditorEditMultiKeyRequest.MultiKeyValueMode.ABSOLUTE,
                        Optional.empty(),
                        EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE,
                        Optional.empty(),
                        EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE,
                        List.of(),
                        List.of(),
                        EditorEditMultiKeyRequest.UnfilteredKeyScope.ALL_KEYFORMS));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditMultiKeyRequest(
                        Optional.empty(),
                        Optional.of(1001),
                        EditorEditMultiKeyRequest.MultiKeyValueMode.ABSOLUTE,
                        EditorEditMultiKeyRequest.MultiKeyValueMode.RELATIVE,
                        Optional.empty(),
                        EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE,
                        Optional.empty(),
                        EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE,
                        List.of(),
                        List.of(),
                        EditorEditMultiKeyRequest.UnfilteredKeyScope.ALL_KEYFORMS));
        assertThrows(
                IllegalArgumentException.class, () -> new EditorEditMultiKeyRequest.MultiKeyColor(-0.01f, 0.5f, 0.5f));
        assertThrows(
                IllegalArgumentException.class, () -> new EditorEditMultiKeyRequest.MultiKeyColor(0.5f, 1.01f, 0.5f));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditMultiKeyRequest.ParameterKeySelection("  ", List.of(0.0f)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditMultiKeyRequest.ParameterKeySelection("ParamAngleX", List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditMultiKeyRequest.ParameterKeySelection("ParamAngleX", List.of(Float.NaN)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditMultiKeyRequest(
                        Optional.of(0.5f),
                        Optional.empty(),
                        EditorEditMultiKeyRequest.MultiKeyValueMode.ABSOLUTE,
                        EditorEditMultiKeyRequest.MultiKeyValueMode.ABSOLUTE,
                        Optional.empty(),
                        EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE,
                        Optional.empty(),
                        EditorEditMultiKeyRequest.MultiKeyColorBlendMode.REPLACE,
                        List.of(
                                new EditorEditMultiKeyRequest.ParameterKeySelection("ParamAngleX", List.of(0.0f)),
                                new EditorEditMultiKeyRequest.ParameterKeySelection("ParamAngleX", List.of(1.0f))),
                        List.of(),
                        EditorEditMultiKeyRequest.UnfilteredKeyScope.ALL_KEYFORMS));
    }

    @Test
    void editMultiKeyForArtPathSupportsProjectionOptionsAndRejectsLegacyOpacityDrawOrder() {
        var normalSel = new EditorEditMultiKeyRequest.ParameterKeySelection("ParamAngleX", List.of(-30.0f, 30.0f));
        var morphSel = new EditorEditMultiKeyRequest.ParameterKeySelection("ParamBlendA", List.of(1.0f));

        var defaults = new EditorEditMultiKeyForArtPathRequest(List.of(normalSel), List.of());
        assertEquals(Optional.empty(), defaults.opacity());
        assertEquals(Optional.empty(), defaults.drawOrder());
        assertEquals(List.of(normalSel), defaults.normalParameterKeys());
        assertTrue(defaults.blendShapeParameterKeys().isEmpty());
        assertTrue(defaults.addMissingKeys());
        assertTrue(defaults.projectSelectedControlPointsOnly());
        assertEquals(EditorParameterizedCommand.EDIT_MULTIKEY_FOR_ARTPATH, defaults.command());

        var explicit = new EditorEditMultiKeyForArtPathRequest(List.of(normalSel), List.of(morphSel), false, false);
        assertEquals(List.of(normalSel), explicit.normalParameterKeys());
        assertEquals(List.of(morphSel), explicit.blendShapeParameterKeys());
        assertFalse(explicit.addMissingKeys());
        assertFalse(explicit.projectSelectedControlPointsOnly());

        assertThrows(
                IllegalArgumentException.class, () -> new EditorEditMultiKeyForArtPathRequest(List.of(), List.of()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditMultiKeyForArtPathRequest(
                        Optional.of(0.5f), Optional.empty(), List.of(normalSel), List.of(), true, true));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorEditMultiKeyForArtPathRequest(
                        Optional.empty(), Optional.of(500), List.of(normalSel), List.of(), true, true));
    }

    @Test
    @SuppressWarnings("deprecation")
    void changeAllMeshDrawOrderModelsAutoAndManualStepModesAndNativeTable() {
        var auto = EditorChangeAllMeshDrawOrderRequest.autoStep();
        assertTrue(auto.isAutoStep());
        assertEquals(EditorChangeAllMeshDrawOrderRequest.StepMode.AUTO, auto.stepMode());
        assertEquals(Optional.empty(), auto.stepValue());
        assertEquals(500, auto.drawOrder());
        assertEquals(EditorParameterizedCommand.CHANGE_ALL_MESH_DRAW_ORDER, auto.command());

        var defaultCtor = new EditorChangeAllMeshDrawOrderRequest();
        assertEquals(auto, defaultCtor);

        var legacyCtor = new EditorChangeAllMeshDrawOrderRequest(650);
        assertTrue(legacyCtor.isAutoStep());
        assertEquals(Optional.empty(), legacyCtor.stepValue());
        assertEquals(650, legacyCtor.drawOrder());

        var manual = EditorChangeAllMeshDrawOrderRequest.manualStep(15);
        assertFalse(manual.isAutoStep());
        assertEquals(EditorChangeAllMeshDrawOrderRequest.StepMode.MANUAL, manual.stepMode());
        assertEquals(Optional.of(15), manual.stepValue());
        assertEquals(15, manual.resolveStepValue(500));

        var manualZero = EditorChangeAllMeshDrawOrderRequest.manualStep(0);
        assertEquals(0, manualZero.resolveStepValue(10));

        var manualMax = EditorChangeAllMeshDrawOrderRequest.manualStep(100);
        assertEquals(100, manualMax.resolveStepValue(10));

        // Cubism native piecewise auto-step table boundaries:
        // <80 -> 10, <160 -> 5, <400 -> 2, <800 -> 1, >=800 -> 0
        assertEquals(10, EditorChangeAllMeshDrawOrderRequest.resolveAutoStep(0));
        assertEquals(10, EditorChangeAllMeshDrawOrderRequest.resolveAutoStep(1));
        assertEquals(10, EditorChangeAllMeshDrawOrderRequest.resolveAutoStep(79));
        assertEquals(5, EditorChangeAllMeshDrawOrderRequest.resolveAutoStep(80));
        assertEquals(5, EditorChangeAllMeshDrawOrderRequest.resolveAutoStep(159));
        assertEquals(2, EditorChangeAllMeshDrawOrderRequest.resolveAutoStep(160));
        assertEquals(2, EditorChangeAllMeshDrawOrderRequest.resolveAutoStep(399));
        assertEquals(1, EditorChangeAllMeshDrawOrderRequest.resolveAutoStep(400));
        assertEquals(1, EditorChangeAllMeshDrawOrderRequest.resolveAutoStep(799));
        assertEquals(0, EditorChangeAllMeshDrawOrderRequest.resolveAutoStep(800));
        assertEquals(0, EditorChangeAllMeshDrawOrderRequest.resolveAutoStep(1200));
        assertEquals(10, auto.resolveStepValue(79));
        assertEquals(5, auto.resolveStepValue(80));

        // Native centered start value formula: 500 + (count / 2) * step
        assertEquals(500, EditorChangeAllMeshDrawOrderRequest.computeCenteredStartValue(0, 10));
        assertEquals(500, EditorChangeAllMeshDrawOrderRequest.computeCenteredStartValue(1, 10));
        assertEquals(510, EditorChangeAllMeshDrawOrderRequest.computeCenteredStartValue(2, 10));
        assertEquals(510, EditorChangeAllMeshDrawOrderRequest.computeCenteredStartValue(3, 10));
        assertEquals(520, EditorChangeAllMeshDrawOrderRequest.computeCenteredStartValue(4, 10));
        assertEquals(500, EditorChangeAllMeshDrawOrderRequest.computeCenteredStartValue(800, 0));
        assertEquals(1250, EditorChangeAllMeshDrawOrderRequest.computeCenteredStartValue(30, 50));

        // Validation guards
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorChangeAllMeshDrawOrderRequest(
                        -1, EditorChangeAllMeshDrawOrderRequest.StepMode.AUTO, Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorChangeAllMeshDrawOrderRequest(
                        1001, EditorChangeAllMeshDrawOrderRequest.StepMode.AUTO, Optional.empty()));
        assertThrows(
                NullPointerException.class, () -> new EditorChangeAllMeshDrawOrderRequest(500, null, Optional.empty()));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorChangeAllMeshDrawOrderRequest(
                        EditorChangeAllMeshDrawOrderRequest.StepMode.AUTO, Optional.of(5)));
        assertThrows(
                IllegalArgumentException.class,
                () -> new EditorChangeAllMeshDrawOrderRequest(
                        EditorChangeAllMeshDrawOrderRequest.StepMode.MANUAL, Optional.empty()));
        assertThrows(IllegalArgumentException.class, () -> EditorChangeAllMeshDrawOrderRequest.manualStep(-1));
        assertThrows(IllegalArgumentException.class, () -> EditorChangeAllMeshDrawOrderRequest.manualStep(101));
        assertThrows(IllegalArgumentException.class, () -> EditorChangeAllMeshDrawOrderRequest.resolveAutoStep(-1));
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorChangeAllMeshDrawOrderRequest.computeCenteredStartValue(-1, 10));
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorChangeAllMeshDrawOrderRequest.computeCenteredStartValue(10, -1));
        assertThrows(
                IllegalArgumentException.class,
                () -> EditorChangeAllMeshDrawOrderRequest.computeCenteredStartValue(10, 101));
    }

    @Test
    void changeMeshDrawOrderValidatesStartValueAndStepValueBounds() {
        var explicit = EditorChangeMeshDrawOrderRequest.of(600, 10);
        assertEquals(600, explicit.startValue());
        assertEquals(600, explicit.drawOrder());
        assertEquals(10, explicit.stepValue());
        assertEquals(EditorParameterizedCommand.CHANGE_MESH_DRAW_ORDER, explicit.command());

        var alignZero = new EditorChangeMeshDrawOrderRequest(500, 0);
        assertEquals(500, alignZero.startValue());
        assertEquals(0, alignZero.stepValue());

        var legacy = new EditorChangeMeshDrawOrderRequest(550);
        assertEquals(550, legacy.startValue());
        assertEquals(0, legacy.stepValue());

        var bounds = new EditorChangeMeshDrawOrderRequest(0, 100);
        assertEquals(0, bounds.startValue());
        assertEquals(100, bounds.stepValue());

        var upperStart = new EditorChangeMeshDrawOrderRequest(1000, 0);
        assertEquals(1000, upperStart.startValue());

        assertThrows(IllegalArgumentException.class, () -> new EditorChangeMeshDrawOrderRequest(-1, 0));
        assertThrows(IllegalArgumentException.class, () -> new EditorChangeMeshDrawOrderRequest(1001, 0));
        assertThrows(IllegalArgumentException.class, () -> new EditorChangeMeshDrawOrderRequest(500, -1));
        assertThrows(IllegalArgumentException.class, () -> new EditorChangeMeshDrawOrderRequest(500, 101));
    }
}
