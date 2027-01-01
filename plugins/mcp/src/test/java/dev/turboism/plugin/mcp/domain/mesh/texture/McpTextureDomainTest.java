package dev.turboism.plugin.mcp.domain.mesh.texture;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.artpath.McpGlueDomain;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.ArtMeshTextureInputs;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.ModelImageEntry;
import dev.turboism.sdk.cubism.model.ModelImageGroup;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.RawTexture;
import dev.turboism.sdk.cubism.model.TextureInputBinding;
import dev.turboism.sdk.json.Json;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class McpTextureDomainTest {

    // ---- catalog / schema --------------------------------------------------

    @Test
    void catalogsReadAndWriteToolsWithReadEffectAndUndoableWriteEffect() {
        final TextureHarness harness = TextureHarness.create();
        final McpToolCatalog tools = new McpTextureDomain(harness.facade()).tools(harness.execution());

        assertEquals(
                McpOperationEffect.READ,
                tools.registration(McpTextureDomain.TEXTURES_READ).effect());
        assertEquals(
                McpExecutionAffinity.UI_THREAD,
                tools.registration(McpTextureDomain.TEXTURES_READ).affinity());
        assertTrue(tools.registration(McpTextureDomain.TEXTURES_READ).transactionEligible());
        assertTrue(tools.registration(McpTextureDomain.TEXTURES_READ).exactOutputSchema());

        assertEquals(
                McpOperationEffect.UNDOABLE_WRITE,
                tools.registration(McpTextureDomain.TEXTURES_WRITE).effect());
        assertEquals(
                McpExecutionAffinity.UI_THREAD,
                tools.registration(McpTextureDomain.TEXTURES_WRITE).affinity());
        assertTrue(tools.registration(McpTextureDomain.TEXTURES_WRITE).transactionEligible());
        assertTrue(tools.registration(McpTextureDomain.TEXTURES_WRITE).exactOutputSchema());

        final McpVersionSupport support =
                tools.registration(McpTextureDomain.TEXTURES_WRITE).versionSupport();
        assertTrue(support.scoped());
        assertEquals("cubism.editor-model.texture.write", support.providerCapabilityId());
        assertEquals(McpGlueDomain.SUPPORTED_VERSIONS, support.supportedVersions());
        assertEquals(
                McpVersionSupport.UndoVerification.RUNTIME_VERIFIED,
                support.operations().get(0).undoVerification(),
                "exact-host verification is the parent's responsibility");
    }

    @Test
    void capabilityMetadataUsesNativeCapabilityIdsAndListsEachWriteOperation() {
        final TextureHarness harness = TextureHarness.create();
        final McpToolCatalog tools = new McpTextureDomain(harness.facade()).tools(harness.execution());
        assertEquals(
                "cubism.editor-model.texture.read",
                tools.registration(McpTextureDomain.TEXTURES_READ)
                        .versionSupport()
                        .providerCapabilityId());
        final McpVersionSupport writes =
                tools.registration(McpTextureDomain.TEXTURES_WRITE).versionSupport();
        assertEquals("cubism.editor-model.texture.write", writes.providerCapabilityId());
        assertEquals(
                java.util.Set.of(
                        "add_model_image_group",
                        "remove_model_image",
                        "add_texture_atlas",
                        "append_texture_atlas_pages",
                        "resize_texture_atlas",
                        "remove_texture_atlas",
                        "remove_raw_image",
                        "rebind_artmesh_texture_input",
                        "set_texture_input_mode",
                        "set_preview_reduction_ratio",
                        "generate_raw_images_from_atlas"),
                writes.operations().stream()
                        .map(McpVersionSupport.OperationSupport::operation)
                        .collect(java.util.stream.Collectors.toSet()));
        for (McpVersionSupport.OperationSupport operation : writes.operations()) {
            assertTrue(operation.transactionEligible());
            assertEquals(McpGlueDomain.SUPPORTED_VERSIONS, operation.supportedVersions());
        }
    }

    @Test
    void rebindArtMeshTextureInputSupportsModelImageAndAtlasTargetsAndValidation() {
        final TextureHarness harness = TextureHarness.create();

        // Model image target with defaults (syncSourceUvs=true, removePreviousInputs=false)
        final Map<String, Object> modelImageOut = invokeWrite(
                harness,
                Map.of(
                        "operation",
                        "rebind_artmesh_texture_input",
                        "expectedState",
                        harness.state(),
                        "artMeshId",
                        "ArtMesh0",
                        "targetKind",
                        "model_image",
                        "modelImageId",
                        "model-image-1"));
        assertEquals("APPLIED", modelImageOut.get("outcome"));
        assertEquals("rebind_artmesh_texture_input", modelImageOut.get("operation"));
        assertEquals("ArtMesh0", modelImageOut.get("artMeshId"));
        assertNotNull(modelImageOut.get("stateToken"));
        final Map<String, Object> modelInputs = object(modelImageOut.get("textureInputs"));
        assertEquals("ArtMesh0", modelInputs.get("artMeshId"));
        assertEquals(0, ((Number) modelInputs.get("currentInputIndex")).intValue());
        assertEquals(
                "rebind:model_image:ArtMesh0:model-image-1:true:false",
                ((ModelStub) harness.activeModel.get()).lastRebindCall);

        // Texture atlas region target with explicit flags (syncSourceUvs=false, removePreviousInputs=true)
        final Map<String, Object> atlasOut = invokeWrite(
                harness,
                Map.of(
                        "operation",
                        "rebind_artmesh_texture_input",
                        "expectedState",
                        harness.state(),
                        "artMeshId",
                        "ArtMesh0",
                        "targetKind",
                        "texture_atlas_region",
                        "textureAtlasId",
                        "atlas-1",
                        "syncSourceUvs",
                        false,
                        "removePreviousInputs",
                        true));
        assertEquals("APPLIED", atlasOut.get("outcome"));
        assertEquals(
                "rebind:texture_atlas_region:ArtMesh0:atlas-1:false:true",
                ((ModelStub) harness.activeModel.get()).lastRebindCall);
        final Map<String, Object> atlasInputs = object(atlasOut.get("textureInputs"));
        assertEquals("ArtMesh0", atlasInputs.get("artMeshId"));
        assertEquals(0, ((Number) atlasInputs.get("currentInputIndex")).intValue());

        // Missing modelImageId for model_image target
        final Map<String, Object> missingModelImage = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "rebind_artmesh_texture_input",
                        "expectedState",
                        harness.state(),
                        "artMeshId",
                        "ArtMesh0",
                        "targetKind",
                        "model_image"));
        assertEquals("INVALID_ARGUMENT", codeOf(missingModelImage));

        // Unknown target returns UNKNOWN_TARGET
        final Map<String, Object> unknownTarget = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "rebind_artmesh_texture_input",
                        "expectedState",
                        harness.state(),
                        "artMeshId",
                        "MissingMesh",
                        "targetKind",
                        "model_image",
                        "modelImageId",
                        "model-image-1"));
        assertEquals("UNKNOWN_TARGET", codeOf(unknownTarget));

        // Stale expectedState fails closed
        final Map<String, Object> staleExpectedState = new LinkedHashMap<>(harness.state());
        staleExpectedState.put("historyRevision", 999);
        final Map<String, Object> staleState = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "rebind_artmesh_texture_input",
                        "expectedState",
                        staleExpectedState,
                        "artMeshId",
                        "ArtMesh0",
                        "targetKind",
                        "model_image",
                        "modelImageId",
                        "model-image-1"));
        assertEquals("STALE_STATE", codeOf(staleState));
    }

    @Test
    @SuppressWarnings("unchecked")
    void readReturnsTextureInputModePreviewReductionRatioLockedCachedAtlasAndCapabilities() {
        final TextureHarness harness = TextureHarness.create();
        final ModelStub stub = (ModelStub) harness.activeModel.get();
        stub.textureInputMode = ModelTextures.TextureInputMode.TEXTURE_ATLAS;
        stub.previewReductionRatio = 4;
        stub.supportsTextureInputModeControl = true;
        stub.supportsPreviewReductionRatioControl = true;
        stub.supportsGenerateRawImagesFromTextureAtlas = true;
        harness.atlases.set(List.of(
                new AtlasTextureStub(new TextureAtlasId("atlas-1"), "Atlas One", 1024, 1024, 3, 2, true),
                new AtlasTextureStub(new TextureAtlasId("atlas-2"), "Atlas Two", 512, 512, 1, 0, false)));

        final McpToolCatalog tools = new McpTextureDomain(harness.facade()).tools(harness.execution());
        final Map<String, Object> out = object(tools.call(McpTextureDomain.TEXTURES_READ, Map.of("operation", "list"))
                .get("structuredContent"));
        assertEquals("TEXTURE_ATLAS", out.get("textureInputMode"));
        assertEquals(4, ((Number) out.get("previewReductionRatio")).intValue());

        final Map<String, Object> capabilities = object(out.get("capabilities"));
        assertEquals(Boolean.TRUE, capabilities.get("textureInputModeControl"));
        assertEquals(Boolean.TRUE, capabilities.get("previewReductionRatioControl"));
        assertEquals(Boolean.TRUE, capabilities.get("generateRawImagesFromTextureAtlas"));

        final List<Map<String, Object>> atlases = (List<Map<String, Object>>) out.get("textureAtlases");
        assertEquals(2, atlases.size());
        assertEquals(Boolean.TRUE, atlases.get(0).get("lockedCachedAtlas"));
        assertEquals(Boolean.FALSE, atlases.get(1).get("lockedCachedAtlas"));
    }

    @Test
    void setTextureInputModeAppliesValidModesRejectsInvalidAndStaleStateAndSupportsReadbackWarning() {
        final TextureHarness harness = TextureHarness.create();
        final ModelStub stub = (ModelStub) harness.activeModel.get();
        stub.textureInputMode = ModelTextures.TextureInputMode.MODEL_IMAGE;

        final Map<String, Object> out = invokeWrite(
                harness,
                Map.of(
                        "operation",
                        "set_texture_input_mode",
                        "expectedState",
                        harness.state(),
                        "mode",
                        "TEXTURE_ATLAS"));
        assertEquals("APPLIED", out.get("outcome"));
        assertEquals("TEXTURE_ATLAS", out.get("textureInputMode"));
        assertEquals(ModelTextures.TextureInputMode.TEXTURE_ATLAS, stub.textureInputMode);
        assertNotNull(out.get("postState"));

        // Invalid mode fails schema validation before dispatch
        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> invokeWriteExpectingFailure(
                        harness,
                        Map.of(
                                "operation",
                                "set_texture_input_mode",
                                "expectedState",
                                harness.state(),
                                "mode",
                                "UNSET")));

        // Stale state fails closed with STALE_STATE
        final Map<String, Object> staleState = new LinkedHashMap<>(harness.state());
        staleState.put("historyRevision", 999);
        final Map<String, Object> stale = invokeWriteExpectingFailure(
                harness,
                Map.of("operation", "set_texture_input_mode", "expectedState", staleState, "mode", "MODEL_IMAGE"));
        assertEquals("STALE_STATE", codeOf(stale));

        // Readback failure degrades gracefully to APPLIED_WITH_READBACK_WARNING
        final TextureHarness warnHarness = TextureHarness.create();
        warnHarness.failReadbackAfterNextWrite();
        final Map<String, Object> warnOut = invokeWrite(
                warnHarness,
                Map.of(
                        "operation",
                        "set_texture_input_mode",
                        "expectedState",
                        warnHarness.state(),
                        "mode",
                        "TEXTURE_ATLAS"));
        assertEquals("APPLIED_WITH_READBACK_WARNING", warnOut.get("outcome"));
    }

    @Test
    void setPreviewReductionRatioAppliesAllowedValuesRejectsInvalidAndStaleState() {
        final TextureHarness harness = TextureHarness.create();
        final ModelStub stub = (ModelStub) harness.activeModel.get();

        for (int ratio : new int[] {1, 2, 4, 8}) {
            final Map<String, Object> out = invokeWrite(
                    harness,
                    Map.of(
                            "operation",
                            "set_preview_reduction_ratio",
                            "expectedState",
                            harness.state(),
                            "ratio",
                            ratio));
            assertEquals("APPLIED", out.get("outcome"));
            assertEquals(ratio, ((Number) out.get("previewReductionRatio")).intValue());
            assertEquals(ratio, stub.previewReductionRatio);
        }

        for (int invalid : new int[] {0, 3, 5, 16}) {
            assertThrows(
                    McpToolCatalog.SchemaMismatch.class,
                    () -> invokeWriteExpectingFailure(
                            harness,
                            Map.of(
                                    "operation",
                                    "set_preview_reduction_ratio",
                                    "expectedState",
                                    harness.state(),
                                    "ratio",
                                    invalid)));
        }
    }

    @Test
    void generateRawImagesFromAtlasReturnsResultAndMapsPreconditionAndUnknownTargetErrors() {
        final TextureHarness harness = TextureHarness.create();
        final ModelStub stub = (ModelStub) harness.activeModel.get();

        // Missing locked cached atlas on default harness -> PRECONDITION_FAILED
        final Map<String, Object> noLockedAtlas = invokeWriteExpectingFailure(
                harness, Map.of("operation", "generate_raw_images_from_atlas", "expectedState", harness.state()));
        assertEquals("PRECONDITION_FAILED", codeOf(noLockedAtlas));

        // Seed a locked cached atlas for happy-path tests
        harness.atlases.set(
                List.of(new AtlasTextureStub(new TextureAtlasId("atlas-1"), "Atlas One", 1024, 1024, 3, 2, true)));

        // Default (omitted artMeshIds) restores all eligible unlocked ArtMeshes
        final Map<String, Object> defaultOut = invokeWrite(
                harness, Map.of("operation", "generate_raw_images_from_atlas", "expectedState", harness.state()));
        assertEquals("APPLIED", defaultOut.get("outcome"));
        assertEquals(List.of("raw-restored-1"), defaultOut.get("rawImageIds"));
        assertEquals("Restored Atlas Group", defaultOut.get("modelImageGroupName"));
        assertEquals(List.of("ArtMesh0"), defaultOut.get("affectedArtMeshIds"));
        assertEquals(List.of(), stub.lastGenerateTargets);

        // Targeted artMeshIds
        final Map<String, Object> targetedOut = invokeWrite(
                harness,
                Map.of(
                        "operation",
                        "generate_raw_images_from_atlas",
                        "expectedState",
                        harness.state(),
                        "artMeshIds",
                        List.of("ArtMesh0", "ArtMesh1")));
        assertEquals("APPLIED", targetedOut.get("outcome"));
        assertEquals(List.of("ArtMesh0", "ArtMesh1"), targetedOut.get("affectedArtMeshIds"));
        assertEquals(List.of(new ArtMeshId("ArtMesh0"), new ArtMeshId("ArtMesh1")), stub.lastGenerateTargets);

        // Unknown ArtMeshId -> UNKNOWN_TARGET
        final Map<String, Object> unknown = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "generate_raw_images_from_atlas",
                        "expectedState",
                        harness.state(),
                        "artMeshIds",
                        List.of("MissingMesh")));
        assertEquals("UNKNOWN_TARGET", codeOf(unknown));

        // Post-admission Runtime/IllegalStateException -> NATIVE_WRITE_FAILED / OUTCOME_UNKNOWN (never NOT_APPLIED)
        stub.failGeneratePrecondition = true;
        final Map<String, Object> nativeFailure = invokeWriteExpectingFailure(
                harness, Map.of("operation", "generate_raw_images_from_atlas", "expectedState", harness.state()));
        assertEquals("NATIVE_WRITE_FAILED", codeOf(nativeFailure));
        assertEquals("OUTCOME_UNKNOWN", nativeFailure.get("outcome"));
    }

    @Test
    void supplementaryUnicodeNameKeepsItsConfirmedWriteReceipt() {
        final TextureHarness harness = TextureHarness.create();
        final String name = "\uD83C\uDF19".repeat(256);
        final Map<String, Object> output = invokeWrite(
                harness, Map.of("operation", "add_model_image_group", "expectedState", harness.state(), "name", name));
        assertEquals("APPLIED", output.get("outcome"));
        assertEquals(name, output.get("groupName"));
        assertEquals(1, harness.addModelImageGroupCalls());
        assertTrue(harness.groups.get().stream().anyMatch(group -> name.equals(group.groupName())));
    }

    @Test
    void readReportsAppendTextureAtlasPagesCapabilityAndAppendWriteEnforcesCapabilityAndBounds() {
        final TextureHarness harness = TextureHarness.create();
        final McpToolCatalog tools = new McpTextureDomain(harness.facade()).tools(harness.execution());
        final List<Map<String, Object>> placement = List.of(Map.of(
                "modelImageId", "model-image-1",
                "pageIndex", 0,
                "x", 0,
                "y", 0,
                "width", 256,
                "height", 256));

        // Default stub does not support appendTextureAtlasPages.
        final Map<String, Object> readUnsupported =
                object(tools.call(McpTextureDomain.TEXTURES_READ, Map.of("operation", "list"))
                        .get("structuredContent"));
        assertEquals(Boolean.FALSE, object(readUnsupported.get("capabilities")).get("appendTextureAtlasPages"));

        final Map<String, Object> rejectedUnsupported = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "append_texture_atlas_pages",
                        "expectedState",
                        harness.state(),
                        "pageWidth",
                        2048,
                        "pageHeight",
                        2048,
                        "pageCount",
                        2,
                        "pageNames",
                        List.of("ExtraAtlas-0", "ExtraAtlas-1"),
                        "placements",
                        placement));
        assertEquals("NOT_APPLIED", rejectedUnsupported.get("outcome"));
        assertEquals("CAPABILITY_UNAVAILABLE", codeOf(rejectedUnsupported));

        // Enable capability and verify happy path.
        final ModelStub stub = (ModelStub) harness.activeModel.get();
        stub.supportsAppendPages = true;
        final Map<String, Object> readSupported =
                object(tools.call(McpTextureDomain.TEXTURES_READ, Map.of("operation", "list"))
                        .get("structuredContent"));
        assertEquals(Boolean.TRUE, object(readSupported.get("capabilities")).get("appendTextureAtlasPages"));

        final Map<String, Object> appended = invokeWrite(
                harness,
                Map.of(
                        "operation",
                        "append_texture_atlas_pages",
                        "expectedState",
                        harness.state(),
                        "pageWidth",
                        2048,
                        "pageHeight",
                        2048,
                        "pageCount",
                        2,
                        "pageNames",
                        List.of("ExtraAtlas-0", "ExtraAtlas-1"),
                        "placements",
                        placement));
        assertEquals("APPLIED", appended.get("outcome"), appended.toString());
        assertEquals(List.of("ExtraAtlas-0", "ExtraAtlas-1"), appended.get("appendedAtlasIds"));
        assertEquals(2, stub.lastAppendPlan.pageCount());

        // Exceeding total pixel budget (9 pages * 8192 * 8192 = 603,979,776 > 536,870,912) must fail closed.
        final Map<String, Object> overPixelBudget = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "append_texture_atlas_pages",
                        "expectedState",
                        harness.state(),
                        "pageWidth",
                        8192,
                        "pageHeight",
                        8192,
                        "pageCount",
                        9,
                        "placements",
                        placement));
        assertEquals("NOT_APPLIED", overPixelBudget.get("outcome"));
        assertEquals("INVALID_ARGUMENT", codeOf(overPixelBudget));

        // Exceeding pageCount (> 32) or side (> 8192) must fail closed.
        final Map<String, Object> overPageCount = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "append_texture_atlas_pages",
                        "expectedState",
                        harness.state(),
                        "pageWidth",
                        512,
                        "pageHeight",
                        512,
                        "pageCount",
                        33,
                        "placements",
                        placement));
        assertEquals("NOT_APPLIED", overPageCount.get("outcome"));
        assertEquals("INVALID_ARGUMENT", codeOf(overPageCount));

        final Map<String, Object> overDimension = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "append_texture_atlas_pages",
                        "expectedState",
                        harness.state(),
                        "pageWidth",
                        16384,
                        "pageHeight",
                        512,
                        "pageCount",
                        1,
                        "placements",
                        placement));
        assertEquals("NOT_APPLIED", overDimension.get("outcome"));
        assertEquals("INVALID_ARGUMENT", codeOf(overDimension));
    }

    @Test
    void resizeTextureAtlasPreservesIdAndRejectsUnknownOrOutOfBounds() {
        final TextureHarness harness = TextureHarness.create();
        final ModelStub stub = (ModelStub) harness.activeModel.get();

        final Map<String, Object> resized = invokeWrite(
                harness,
                Map.of(
                        "operation",
                        "resize_texture_atlas",
                        "expectedState",
                        harness.state(),
                        "id",
                        "atlas-1",
                        "widthPixels",
                        512,
                        "heightPixels",
                        1024));
        assertEquals(true, resized.get("ok"), resized.toString());
        assertEquals("APPLIED", resized.get("outcome"));
        assertEquals("atlas-1", resized.get("id"));
        assertEquals(512, resized.get("widthPixels"));
        assertEquals(1024, resized.get("heightPixels"));
        assertEquals(1, stub.resizeTextureAtlasCalls.get());
        assertEquals(512, harness.atlases.get().get(0).width());
        assertEquals(1024, harness.atlases.get().get(0).height());

        final Map<String, Object> missing = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "resize_texture_atlas",
                        "expectedState",
                        harness.state(),
                        "id",
                        "missing-atlas",
                        "widthPixels",
                        512,
                        "heightPixels",
                        512));
        assertEquals("NOT_APPLIED", missing.get("outcome"));
        assertEquals("UNKNOWN_TARGET", codeOf(missing));

        final Map<String, Object> zeroWidth = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "resize_texture_atlas",
                        "expectedState",
                        harness.state(),
                        "id",
                        "atlas-1",
                        "widthPixels",
                        0,
                        "heightPixels",
                        512));
        assertEquals("NOT_APPLIED", zeroWidth.get("outcome"));
        assertEquals("INVALID_ARGUMENT", codeOf(zeroWidth));

        // Simulate native bounds rejection when shrinking below an existing placement
        stub.rejectResizeBelow = 256;
        final Map<String, Object> boundsRejected = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "resize_texture_atlas",
                        "expectedState",
                        harness.state(),
                        "id",
                        "atlas-1",
                        "widthPixels",
                        128,
                        "heightPixels",
                        128));
        assertEquals("NOT_APPLIED", boundsRejected.get("outcome"));
        assertEquals("INVALID_ARGUMENT", codeOf(boundsRejected));
    }

    @Test
    void writeInputSchemaIsClosedAndRejectsUnknownFields() {
        final TextureHarness harness = TextureHarness.create();
        final McpToolCatalog tools = new McpTextureDomain(harness.facade()).tools(harness.execution());
        assertThrows(
                IllegalArgumentException.class,
                () -> tools.call(
                        McpTextureDomain.TEXTURES_WRITE,
                        Map.of(
                                "operation", "add_model_image_group",
                                "expectedState", harness.state(),
                                "name", "GroupA",
                                "unexpected", "extra")));
    }

    @Test
    void writeInputSchemaRejectsUnknownOperationBeforeAnyDispatch() {
        final TextureHarness harness = TextureHarness.create();
        final McpToolCatalog tools = new McpTextureDomain(harness.facade()).tools(harness.execution());
        assertThrows(
                IllegalArgumentException.class,
                () -> tools.call(
                        McpTextureDomain.TEXTURES_WRITE,
                        Map.of(
                                "operation", "delete_everything",
                                "expectedState", harness.state(),
                                "name", "GroupA")));
    }

    @Test
    void readInputSchemaRejectsUnknownOperation() {
        final TextureHarness harness = TextureHarness.create();
        final McpToolCatalog tools = new McpTextureDomain(harness.facade()).tools(harness.execution());
        assertThrows(
                IllegalArgumentException.class,
                () -> tools.call(McpTextureDomain.TEXTURES_READ, Map.of("operation", "mutate")));
    }

    // ---- read ---------------------------------------------------------------

    @Test
    void readReturnsFreshStateTokenAndPathFreeMetadata() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> envelope = new McpTextureDomain(harness.facade())
                .tools(harness.execution())
                .call(McpTextureDomain.TEXTURES_READ, Map.of("operation", "list"));
        assertFalse((Boolean) envelope.get("isError"));

        final Map<String, Object> output = structured(envelope);
        assertTrue((Boolean) output.get("ok"));
        assertEquals("list", output.get("operation"));
        final String token = (String) output.get("stateToken");
        assertNotNull(token);
        assertFalse(token.isBlank());

        final Map<String, Object> state = object(output.get("state"));
        assertEquals("doc-1", state.get("documentId"));
        assertEquals("model-1", state.get("modelId"));
        assertEquals(7L, ((Number) state.get("historyGeneration")).longValue());
        assertEquals(11L, ((Number) state.get("historyRevision")).longValue());

        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> raws = (List<Map<String, Object>>) output.get("rawImages");
        assertEquals(1, raws.size());
        final Map<String, Object> raw = raws.get(0);
        assertEquals("raw-1", raw.get("id"));
        assertFalse(raw.containsKey("path"));
        assertFalse(raw.containsKey("filePath"));

        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> groups = (List<Map<String, Object>>) output.get("modelImageGroups");
        assertEquals(1, groups.size());
        assertEquals("GroupA", groups.get(0).get("groupName"));
        assertFalse(groups.get(0).containsKey("id"), "model image groups expose no stable GUID");

        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> atlases = (List<Map<String, Object>>) output.get("textureAtlases");
        assertEquals(1, atlases.size());
        assertEquals("atlas-1", atlases.get(0).get("id"));

        final Map<String, Object> counts = object(output.get("counts"));
        assertEquals(1, ((Number) counts.get("rawImages")).intValue());
        assertEquals(1, ((Number) counts.get("modelImageGroups")).intValue());
        assertEquals(1, ((Number) counts.get("textureAtlases")).intValue());
    }

    @Test
    void readFailsExplicitlyWhenItemCountExceedsTheBoundedLimit() {
        final TextureHarness harness = TextureHarness.create();
        harness.bypassRawImageOverflow();
        final Map<String, Object> output = structured(new McpTextureDomain(harness.facade())
                .tools(harness.execution())
                .call(McpTextureDomain.TEXTURES_READ, Map.of("operation", "list")));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("TEXTURE_LIST_OVERFLOW", output.get("code"));
    }

    @Test
    void readFailsWhenNoActiveModelDocumentIsAvailable() {
        final TextureHarness harness = TextureHarness.create();
        harness.disableModelDocument();
        final Map<String, Object> output = structured(new McpTextureDomain(harness.facade())
                .tools(harness.execution())
                .call(McpTextureDomain.TEXTURES_READ, Map.of("operation", "list")));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("NO_ACTIVE_MODEL", output.get("code"));
    }

    // ---- add_model_image_group ---------------------------------------------

    @Test
    void addModelImageGroupSucceedsAndReturnsGroupNameWithoutInjectedId() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = invokeWrite(
                harness,
                Map.of(
                        "operation", "add_model_image_group",
                        "expectedState", harness.state(),
                        "name", "GroupB"));
        assertTrue((Boolean) output.get("ok"));
        assertEquals("APPLIED", output.get("outcome"));
        assertEquals(false, output.get("retryable"));
        assertNotNull(output.get("receipt"));
        assertEquals("add_model_image_group", output.get("operation"));
        assertEquals("GroupB", output.get("groupName"));
        assertFalse(
                output.containsKey("createdGroupId"),
                "model image groups have no stable GUID; the domain must not invent one");
        assertEquals(1, harness.addModelImageGroupCalls());
    }

    @Test
    void addModelImageGroupRejectsDuplicateNameBeforeAnyDispatch() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation", "add_model_image_group",
                        "expectedState", harness.state(),
                        "name", "GroupA"));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("NOT_APPLIED", output.get("outcome"));
        assertEquals(0, harness.addModelImageGroupCalls(), "duplicate names must be rejected before the native call");
        final Map<String, Object> error = object(object(output.get("error")));
        assertEquals("DUPLICATE_GROUP", error.get("code"));
    }

    @Test
    void addModelImageGroupRejectsBlankName() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation", "add_model_image_group",
                        "expectedState", harness.state(),
                        "name", "   "));
        assertFalse((Boolean) output.get("ok"));
        assertEquals(0, harness.addModelImageGroupCalls());
    }

    @Test
    void addModelImageGroupRejectsOversizedName() {
        final TextureHarness harness = TextureHarness.create();
        final String huge = "x".repeat(257);
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness, Map.of("operation", "add_model_image_group", "expectedState", harness.state(), "name", huge));
        assertFalse((Boolean) output.get("ok"));
        assertEquals(0, harness.addModelImageGroupCalls());
    }

    // ---- remove_model_image -------------------------------------------------

    @Test
    void removeModelImageSucceedsWhenTargetExistsAndConfirmIsSet() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = invokeWrite(
                harness,
                Map.of(
                        "operation",
                        "remove_model_image",
                        "expectedState",
                        harness.state(),
                        "id",
                        "model-image-1",
                        "confirmDelete",
                        true));
        assertTrue((Boolean) output.get("ok"));
        assertEquals("APPLIED", output.get("outcome"));
        assertEquals("model-image-1", output.get("id"));
        assertEquals("GroupA", output.get("groupName"));
        assertEquals(1, harness.removeModelImageCalls());
    }

    @Test
    void removeModelImageRejectsDeletionWhenConfirmIsMissing() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation", "remove_model_image",
                        "expectedState", harness.state(),
                        "id", "model-image-1"));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("CONFIRM_DELETE_REQUIRED", codeOf(output));
        assertEquals(0, harness.removeModelImageCalls());
    }

    @Test
    void removeModelImageRejectsDeletionWhenConfirmIsFalse() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "remove_model_image",
                        "expectedState",
                        harness.state(),
                        "id",
                        "model-image-1",
                        "confirmDelete",
                        false));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("CONFIRM_DELETE_REQUIRED", codeOf(output));
        assertEquals(0, harness.removeModelImageCalls());
    }

    @Test
    void removeModelImageRejectsUnknownTarget() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "remove_model_image",
                        "expectedState",
                        harness.state(),
                        "id",
                        "missing-model-image",
                        "confirmDelete",
                        true));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("UNKNOWN_TARGET", codeOf(output));
        assertEquals(0, harness.removeModelImageCalls());
    }

    // ---- add_texture_atlas --------------------------------------------------

    @Test
    void addTextureAtlasSucceedsAndReturnsGeneratedAtlasId() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = invokeWrite(
                harness,
                Map.of(
                        "operation",
                        "add_texture_atlas",
                        "expectedState",
                        harness.state(),
                        "name",
                        "AtlasA",
                        "widthPixels",
                        512,
                        "heightPixels",
                        1024));
        assertTrue((Boolean) output.get("ok"));
        assertEquals("APPLIED", output.get("outcome"));
        assertEquals("generated-atlas-id", output.get("id"));
        assertEquals(512, output.get("widthPixels"));
        assertEquals(1024, output.get("heightPixels"));
        assertEquals(1, harness.addTextureAtlasCalls());
    }

    @Test
    void addTextureAtlasGeneratedIdSurvivesReadbackFailure() {
        final TextureHarness harness = TextureHarness.create();
        harness.failReadbackAfterNextWrite();
        final Map<String, Object> output = invokeWrite(
                harness,
                Map.of(
                        "operation",
                        "add_texture_atlas",
                        "expectedState",
                        harness.state(),
                        "name",
                        "AtlasSurvives",
                        "widthPixels",
                        256,
                        "heightPixels",
                        256));
        assertTrue((Boolean) output.get("ok"));
        assertEquals("APPLIED_WITH_READBACK_WARNING", output.get("outcome"));
        assertEquals("generated-atlas-id", output.get("id"), "the generated atlas id must survive a readback failure");
        assertEquals(false, output.get("retryable"));
        assertNotNull(output.get("receipt"));
        assertNotNull(output.get("readbackWarning"));
    }

    @Test
    void addTextureAtlasRejectsZeroWidth() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "add_texture_atlas",
                        "expectedState",
                        harness.state(),
                        "name",
                        "AtlasA",
                        "widthPixels",
                        0,
                        "heightPixels",
                        1024));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("INVALID_ARGUMENT", codeOf(output));
        assertEquals(0, harness.addTextureAtlasCalls());
    }

    @Test
    void addTextureAtlasRejectsOversizedDimension() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "add_texture_atlas",
                        "expectedState",
                        harness.state(),
                        "name",
                        "AtlasA",
                        "widthPixels",
                        16385,
                        "heightPixels",
                        1024));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("INVALID_ARGUMENT", codeOf(output));
        assertEquals(0, harness.addTextureAtlasCalls());
    }

    // ---- remove_texture_atlas -----------------------------------------------

    @Test
    void removeTextureAtlasSucceedsWhenConfirmIsSet() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = invokeWrite(
                harness,
                Map.of(
                        "operation",
                        "remove_texture_atlas",
                        "expectedState",
                        harness.state(),
                        "id",
                        "atlas-1",
                        "confirmDelete",
                        true));
        assertTrue((Boolean) output.get("ok"));
        assertEquals("APPLIED", output.get("outcome"));
        assertEquals("atlas-1", output.get("id"));
        assertEquals(1, harness.removeTextureAtlasCalls());
    }

    @Test
    void removeTextureAtlasRejectsUnknownTarget() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "remove_texture_atlas",
                        "expectedState",
                        harness.state(),
                        "id",
                        "missing-atlas",
                        "confirmDelete",
                        true));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("UNKNOWN_TARGET", codeOf(output));
        assertEquals(0, harness.removeTextureAtlasCalls());
    }

    @Test
    void removeTextureAtlasRejectsDeletionWhenConfirmIsMissing() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation", "remove_texture_atlas",
                        "expectedState", harness.state(),
                        "id", "atlas-1"));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("CONFIRM_DELETE_REQUIRED", codeOf(output));
        assertEquals(0, harness.removeTextureAtlasCalls());
    }

    // ---- remove_raw_image ---------------------------------------------------

    @Test
    void removeRawImageSucceedsWhenConfirmIsSet() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = invokeWrite(
                harness,
                Map.of(
                        "operation",
                        "remove_raw_image",
                        "expectedState",
                        harness.state(),
                        "id",
                        "raw-1",
                        "confirmDelete",
                        true));
        assertTrue((Boolean) output.get("ok"));
        assertEquals("APPLIED", output.get("outcome"));
        assertEquals(1, harness.removeRawImageCalls());
    }

    @Test
    void removeRawImageRejectsUnknownTarget() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation",
                        "remove_raw_image",
                        "expectedState",
                        harness.state(),
                        "id",
                        "missing-raw",
                        "confirmDelete",
                        true));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("UNKNOWN_TARGET", codeOf(output));
        assertEquals(0, harness.removeRawImageCalls());
    }

    @Test
    void removeRawImageRejectsDeletionWhenConfirmIsMissing() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation", "remove_raw_image",
                        "expectedState", harness.state(),
                        "id", "raw-1"));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("CONFIRM_DELETE_REQUIRED", codeOf(output));
        assertEquals(0, harness.removeRawImageCalls());
    }

    // ---- stale state / permissions ------------------------------------------

    @Test
    void writeRejectsStaleHistoryGenerationBeforeAnyDispatch() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> stale = new LinkedHashMap<>(harness.state());
        stale.put("historyGeneration", 6);
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation", "add_model_image_group",
                        "expectedState", stale,
                        "name", "GroupB"));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("STALE_STATE", codeOf(output));
        assertEquals(0, harness.addModelImageGroupCalls());
    }

    @Test
    void writeRejectsStaleHistoryRevisionBeforeAnyDispatch() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> stale = new LinkedHashMap<>(harness.state());
        stale.put("historyRevision", 10);
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation", "add_model_image_group",
                        "expectedState", stale,
                        "name", "GroupB"));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("STALE_STATE", codeOf(output));
        assertEquals(0, harness.addModelImageGroupCalls());
    }

    @Test
    void writeRejectsStaleDocumentIdentityBeforeAnyDispatch() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> stale = new LinkedHashMap<>(harness.state());
        stale.put("documentId", "different-doc");
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of("operation", "remove_raw_image", "expectedState", stale, "id", "raw-1", "confirmDelete", true));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("STALE_STATE", codeOf(output));
        assertEquals(0, harness.removeRawImageCalls());
    }

    @Test
    void writeRejectsWhenNoActiveModelDocumentIsAvailable() {
        final TextureHarness harness = TextureHarness.create();
        harness.disableModelDocument();
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of(
                        "operation", "add_model_image_group",
                        "expectedState", harness.state(),
                        "name", "GroupB"));
        assertFalse((Boolean) output.get("ok"));
        assertEquals("NO_ACTIVE_MODEL", codeOf(output));
        assertEquals(0, harness.addModelImageGroupCalls());
    }

    @Test
    void nativeFailureAfterMutationIsNeverReportedAsNotApplied() {
        final TextureHarness harness = TextureHarness.create();
        ((ModelStub) harness.activeModel.get()).failureAfterWrite =
                new IllegalStateException("sensitive /private/model.cmo3");
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of("operation", "add_model_image_group", "expectedState", harness.state(), "name", "Committed"));
        assertTrue(harness.groups.get().stream()
                .anyMatch(group -> group.groupName().equals("Committed")));
        assertEquals("OUTCOME_UNKNOWN", output.get("outcome"));
        assertEquals("OUTCOME_UNKNOWN", object(output.get("error")).get("outcome"));
        assertEquals(false, output.get("retryable"));
        assertFalse(Json.stringify(output).contains("/private/"));
    }

    @Test
    void failedPostStateReadDoesNotFabricateThePreWriteState() {
        final TextureHarness harness = TextureHarness.create();
        harness.failReadbackAfterNextWrite();
        final Map<String, Object> output = invokeWrite(
                harness,
                Map.of(
                        "operation",
                        "add_texture_atlas",
                        "expectedState",
                        harness.state(),
                        "name",
                        "Committed",
                        "widthPixels",
                        64,
                        "heightPixels",
                        64));
        assertEquals("APPLIED_WITH_READBACK_WARNING", output.get("outcome"));
        assertEquals(null, output.get("postState"), "unobserved post-state must be null, not the expected old state");
        assertEquals("generated-atlas-id", output.get("id"));
    }

    @Test
    void dimensionsAcceptIntegralJsonNumbersAfterWireRoundTrip() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> arguments =
                object(dev.turboism.sdk.json.Json.parseObject(dev.turboism.sdk.json.Json.bytes(Map.of(
                        "operation",
                        "add_texture_atlas",
                        "expectedState",
                        harness.state(),
                        "name",
                        "Wire",
                        "widthPixels",
                        64L,
                        "heightPixels",
                        128L))));
        final Map<String, Object> output = invokeWrite(harness, arguments);
        assertEquals("APPLIED", output.get("outcome"));
        assertEquals(1, harness.addTextureAtlasCalls());
    }

    @Test
    void overflowingExpectedRevisionCannotWrapAroundToTheCurrentRevision() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> state = new LinkedHashMap<>(harness.state());
        state.put("historyRevision", new java.math.BigInteger("18446744073709551627"));
        final Map<String, Object> output = structured(new McpTextureDomain(harness.facade())
                .call(
                        McpTextureDomain.TEXTURES_WRITE,
                        Map.of("operation", "add_model_image_group", "expectedState", state, "name", "Forbidden")));
        assertFalse((Boolean) output.get("ok"));
        assertEquals(0, harness.addModelImageGroupCalls());
    }

    @Test
    void unavailableNativeHistoryRejectsWritesBeforeDispatch() {
        final TextureHarness harness = TextureHarness.create();
        harness.history.set(new CubismHistoryStub(
                new HistorySnapshot(HistorySnapshot.Availability.UNAVAILABLE, 7L, 11L, 0, List.of(), false, false)));
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of("operation", "add_model_image_group", "expectedState", harness.state(), "name", "Forbidden"));
        assertEquals("HISTORY_UNAVAILABLE", codeOf(output));
        assertEquals(0, harness.addModelImageGroupCalls());
    }

    @Test
    void permissionsFailClosedWithSchemaValidErrorAndNoSensitivePath() {
        final TextureHarness harness = TextureHarness.create();
        harness.activeModel.set((CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, arguments) -> {
                    throw new SecurityException("/private/path.cmo3");
                }));
        final Map<String, Object> output = invokeWriteExpectingFailure(
                harness,
                Map.of("operation", "add_model_image_group", "expectedState", harness.state(), "name", "Forbidden"));
        assertEquals("PERMISSION_DENIED", codeOf(output));
        assertEquals("NOT_APPLIED", output.get("outcome"));
        assertFalse(Json.stringify(output).contains("/private/"));
    }

    @Test
    void nestedImageOverflowFailsBeforeSerializingAnUnboundedGroup() {
        final TextureHarness harness = TextureHarness.create();
        final List<ModelImageEntry> images = new ArrayList<>();
        for (int index = 0; index < 8193; index++) {
            images.add(new ModelImageEntryStub(new ModelImageId("image-" + index), "Image", 16, 16));
        }
        harness.groups.set(List.of(new ModelImageGroupStub("Huge", "", List.copyOf(images))));
        final Map<String, Object> output = structured(new McpTextureDomain(harness.facade())
                .tools(harness.execution())
                .call(McpTextureDomain.TEXTURES_READ, Map.of("operation", "list")));
        assertEquals(false, output.get("ok"));
        assertEquals("TEXTURE_LIST_OVERFLOW", output.get("code"));

        final Map<String, Object> summaryOnly = structured(new McpTextureDomain(harness.facade())
                .tools(harness.execution())
                .call(McpTextureDomain.TEXTURES_READ, Map.of("operation", "list", "includeModelImages", false)));
        assertEquals(true, summaryOnly.get("ok"));
        assertEquals(8193, ((Number) object(summaryOnly.get("counts")).get("modelImages")).intValue());

        final Map<String, Object> paged = structured(new McpTextureDomain(harness.facade())
                .tools(harness.execution())
                .call(
                        McpTextureDomain.TEXTURES_READ,
                        Map.of("operation", "list", "modelImageOffset", 10, "modelImageLimit", 5)));
        assertEquals(true, paged.get("ok"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> groups = (List<Map<String, Object>>) paged.get("modelImageGroups");
        assertEquals(5, ((List<?>) groups.get(0).get("modelImages")).size());
    }

    @Test
    void unknownDirectOperationCannotAcquireAnAppliedOutcome() {
        final TextureHarness harness = TextureHarness.create();
        final Map<String, Object> output = structured(new McpTextureDomain(harness.facade())
                .call(
                        McpTextureDomain.TEXTURES_WRITE,
                        Map.of("operation", "unknown", "expectedState", harness.state())));
        assertEquals(false, output.get("ok"));
        assertEquals("NOT_APPLIED", output.get("outcome"));
    }

    // ---- helpers ------------------------------------------------------------

    private static Map<String, Object> invokeWrite(final TextureHarness harness, final Map<String, Object> arguments) {
        final Map<String, Object> envelope = new McpTextureDomain(harness.facade())
                .tools(harness.execution())
                .call(McpTextureDomain.TEXTURES_WRITE, arguments);
        assertFalse((Boolean) envelope.get("isError"), "Unexpected isError: " + envelope);
        return structured(envelope);
    }

    private static Map<String, Object> invokeWriteExpectingFailure(
            final TextureHarness harness, final Map<String, Object> arguments) {
        final Map<String, Object> envelope = new McpTextureDomain(harness.facade())
                .tools(harness.execution())
                .call(McpTextureDomain.TEXTURES_WRITE, arguments);
        assertTrue((Boolean) envelope.get("isError"), "Expected isError: " + envelope);
        return structured(envelope);
    }

    private static Map<String, Object> structured(final Map<String, Object> envelope) {
        final Object structured = envelope.get("structuredContent");
        assertTrue(structured instanceof Map, "structuredContent missing: " + envelope);
        final Map<?, ?> raw = (Map<?, ?>) structured;
        final Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : raw.entrySet()) {
            assertTrue(entry.getKey() instanceof String);
            result.put((String) entry.getKey(), entry.getValue());
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(final Object value) {
        return (Map<String, Object>) value;
    }

    @Test
    void readSupportsOptionalIncludeTexelDensityAndRejectsInvalidReference() {
        final TextureHarness harness = TextureHarness.create();
        final McpToolCatalog tools = new McpTextureDomain(harness.facade()).tools(harness.execution());

        // Default read without includeTexelDensity keeps texelDensitySummary null
        final Map<String, Object> defaultOut =
                object(tools.call(McpTextureDomain.TEXTURES_READ, Map.of("operation", "list"))
                        .get("structuredContent"));
        assertEquals(Boolean.TRUE, defaultOut.get("ok"));
        assertEquals(null, defaultOut.get("texelDensitySummary"));

        // With includeTexelDensity=true and valid reference, gracefully succeeds even when stub has no drawables
        final Map<String, Object> medianOut = object(tools.call(
                        McpTextureDomain.TEXTURES_READ,
                        Map.of("operation", "list", "includeTexelDensity", true, "texelDensityReference", "median"))
                .get("structuredContent"));
        assertEquals(Boolean.TRUE, medianOut.get("ok"));

        final Map<String, Object> customOut = object(tools.call(
                        McpTextureDomain.TEXTURES_READ,
                        Map.of("operation", "list", "includeTexelDensity", true, "texelDensityReference", 2.0))
                .get("structuredContent"));
        assertEquals(Boolean.TRUE, customOut.get("ok"));

        // Invalid texelDensityReference fails closed at schema validation
        assertThrows(
                McpToolCatalog.SchemaMismatch.class,
                () -> tools.call(
                        McpTextureDomain.TEXTURES_READ,
                        Map.of("operation", "list", "includeTexelDensity", true, "texelDensityReference", 0)));
    }

    private static String codeOf(final Map<String, Object> output) {
        final Object error = output.get("error");
        if (error instanceof Map<?, ?>) {
            return (String) ((Map<?, ?>) error).get("code");
        }
        return (String) output.get("code");
    }

    // ---- harness ------------------------------------------------------------

    /**
     * Tiny fakes for {@link CubismFacade}, {@link CubismHistory}, and
     * {@link ModelTextures} that record invocation counts so tests can assert
     * the dispatch order. Uses {@link ModelSnapshot} and {@link DocumentSnapshot}
     * records and a {@link CubismModelAccess} lambda that returns the test stub
     * directly. No reflection on production code, no arbitrary paths.
     */
    private static final class TextureHarness {

        private final AtomicInteger documentCalls = new AtomicInteger();
        private final AtomicInteger addModelImageGroupCalls = new AtomicInteger();
        private final AtomicInteger removeModelImageCalls = new AtomicInteger();
        private final AtomicInteger addTextureAtlasCalls = new AtomicInteger();
        private final AtomicInteger removeTextureAtlasCalls = new AtomicInteger();
        private final AtomicInteger removeRawImageCalls = new AtomicInteger();
        private final AtomicReference<Throwable> readbackFailure = new AtomicReference<>();
        private final AtomicReference<DocumentSnapshot> documentSnapshot = new AtomicReference<>();
        private final AtomicReference<CubismModel> activeModel = new AtomicReference<>();
        private final AtomicReference<CubismHistory> history = new AtomicReference<>();
        private final AtomicReference<List<RawTexture>> rawImages = new AtomicReference<>();
        private final AtomicReference<List<ModelImageGroup>> groups = new AtomicReference<>();
        private final AtomicReference<List<AtlasTexture>> atlases = new AtomicReference<>();
        private final AtomicReference<Boolean> modelDocumentEnabled = new AtomicReference<>(true);

        static TextureHarness create() {
            final TextureHarness harness = new TextureHarness();
            harness.installDefaults();
            return harness;
        }

        void installDefaults() {
            rawImages.set(List.of(new RawTextureStub(new RawImageId("raw-1"), "Raw One", 64, 64)));
            final ModelImageEntryStub entry =
                    new ModelImageEntryStub(new ModelImageId("model-image-1"), "ModelImage One", 32, 32);
            final ModelImageGroupStub group = new ModelImageGroupStub("GroupA", "", List.of(entry));
            groups.set(List.of(group));
            atlases.set(List.of(new AtlasTextureStub(new TextureAtlasId("atlas-1"), "Atlas One", 1024, 1024, 3, 0)));
            history.set(new CubismHistoryStub(
                    new HistorySnapshot(HistorySnapshot.Availability.AVAILABLE, 7L, 11L, 0, List.of(), false, false)));
            final ModelSnapshot modelSnapshot =
                    new ModelSnapshot("model-1", "Model One", List.of(), List.of(), List.of(), List.of());
            activeModel.set(new ModelStub(
                    "model-1",
                    "Model One",
                    rawImages,
                    groups,
                    atlases,
                    addModelImageGroupCalls,
                    removeModelImageCalls,
                    addTextureAtlasCalls,
                    removeTextureAtlasCalls,
                    removeRawImageCalls));
            documentSnapshot.set(new DocumentSnapshot(
                    "doc-1",
                    "Doc One",
                    "model.cmo3",
                    Optional.empty(),
                    Optional.of(modelSnapshot),
                    DocumentKind.MODEL,
                    Optional.empty(),
                    Optional.empty()));
        }

        CubismFacade facade() {
            final TextureHarness self = this;
            return (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "activeDocument":
                                documentCalls.incrementAndGet();
                                if (!self.modelDocumentEnabled.get()) {
                                    return Optional.of(new DocumentSnapshot(
                                            "doc-2",
                                            "Doc Two",
                                            "other.cmo3",
                                            Optional.empty(),
                                            Optional.empty(),
                                            DocumentKind.OTHER,
                                            Optional.empty(),
                                            Optional.empty()));
                                }
                                // Simulate readback failure on the post-write call (the
                                // second invocation per write request).
                                final int count = documentCalls.get();
                                if (count > 1 && self.readbackFailure.get() != null) {
                                    throw self.readbackFailure.get();
                                }
                                return Optional.of(self.documentSnapshot.get());
                            case "model":
                                return (CubismModelAccess) () -> self.activeModel.get();
                            case "history":
                                return self.history.get();
                            case "activeModel":
                                return Optional.ofNullable(self.activeModel.get());
                            case "hasActiveDocument":
                                return self.documentSnapshot.get() != null;
                            case "hasActiveModel":
                                return self.activeModel.get() != null;
                            case "toString":
                                return "FakeCubismFacade";
                            case "hashCode":
                                return System.identityHashCode(proxy);
                            case "equals":
                                return proxy == args[0];
                            default:
                                throw new UnsupportedOperationException(method.getName());
                        }
                    });
        }

        McpExecutionBridge execution() {
            return new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
        }

        Map<String, Object> state() {
            final Map<String, Object> state = new LinkedHashMap<>();
            state.put("documentId", "doc-1");
            state.put("modelId", "model-1");
            state.put("historyGeneration", 7);
            state.put("historyRevision", 11);
            return state;
        }

        int addModelImageGroupCalls() {
            return addModelImageGroupCalls.get();
        }

        int removeModelImageCalls() {
            return removeModelImageCalls.get();
        }

        int addTextureAtlasCalls() {
            return addTextureAtlasCalls.get();
        }

        int removeTextureAtlasCalls() {
            return removeTextureAtlasCalls.get();
        }

        int removeRawImageCalls() {
            return removeRawImageCalls.get();
        }

        void bypassRawImageOverflow() {
            final List<RawTexture> huge = new ArrayList<>();
            for (int i = 0; i < 8200; i++) {
                huge.add(new RawTextureStub(new RawImageId("raw-" + i), "Raw " + i, 16, 16));
            }
            rawImages.set(huge);
        }

        void disableModelDocument() {
            modelDocumentEnabled.set(false);
        }

        void failReadbackAfterNextWrite() {
            readbackFailure.set(new RuntimeException("synthetic readback failure"));
        }
    }

    // ---- fake stubs ---------------------------------------------------------

    private static final class RawTextureStub implements RawTexture {
        private final RawImageId id;
        private final String name;
        private final int width;
        private final int height;

        RawTextureStub(final RawImageId id, final String name, final int width, final int height) {
            this.id = id;
            this.name = name;
            this.width = width;
            this.height = height;
        }

        @Override
        public RawImageId id() {
            return id;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public int width() {
            return width;
        }

        @Override
        public int height() {
            return height;
        }
    }

    private static final class ModelImageEntryStub implements ModelImageEntry {
        private final ModelImageId id;
        private final String name;
        private final int width;
        private final int height;

        ModelImageEntryStub(final ModelImageId id, final String name, final int width, final int height) {
            this.id = id;
            this.name = name;
            this.width = width;
            this.height = height;
        }

        @Override
        public ModelImageId id() {
            return id;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public int width() {
            return width;
        }

        @Override
        public int height() {
            return height;
        }
    }

    private static final class ModelImageGroupStub implements ModelImageGroup {
        private final String groupName;
        private final String memo;
        private final List<ModelImageEntry> modelImages;

        ModelImageGroupStub(final String groupName, final String memo, final List<ModelImageEntry> modelImages) {
            this.groupName = groupName;
            this.memo = memo;
            this.modelImages = modelImages;
        }

        @Override
        public String groupName() {
            return groupName;
        }

        @Override
        public String memo() {
            return memo;
        }

        @Override
        public List<ModelImageEntry> modelImages() {
            return modelImages;
        }
    }

    private static final class AtlasTextureStub implements AtlasTexture {
        private final TextureAtlasId id;
        private final String name;
        private final int width;
        private final int height;
        private final int atlasVersion;
        private final int modelImageCount;
        private final boolean lockedCachedAtlas;

        AtlasTextureStub(
                final TextureAtlasId id,
                final String name,
                final int width,
                final int height,
                final int atlasVersion,
                final int modelImageCount) {
            this(id, name, width, height, atlasVersion, modelImageCount, false);
        }

        AtlasTextureStub(
                final TextureAtlasId id,
                final String name,
                final int width,
                final int height,
                final int atlasVersion,
                final int modelImageCount,
                final boolean lockedCachedAtlas) {
            this.id = id;
            this.name = name;
            this.width = width;
            this.height = height;
            this.atlasVersion = atlasVersion;
            this.modelImageCount = modelImageCount;
            this.lockedCachedAtlas = lockedCachedAtlas;
        }

        @Override
        public TextureAtlasId id() {
            return id;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public int width() {
            return width;
        }

        @Override
        public int height() {
            return height;
        }

        @Override
        public int atlasVersion() {
            return atlasVersion;
        }

        @Override
        public int modelImageCount() {
            return modelImageCount;
        }

        @Override
        public boolean lockedCachedAtlas() {
            return lockedCachedAtlas;
        }
    }

    private static final class ModelStub implements CubismModel, ModelTextures {
        private RuntimeException failureAfterWrite;
        private boolean supportsAppendPages;
        private boolean supportsTextureInputModeControl = true;
        private boolean supportsPreviewReductionRatioControl = true;
        private boolean supportsGenerateRawImagesFromTextureAtlas = true;
        private ModelTextures.TextureInputMode textureInputMode = ModelTextures.TextureInputMode.MODEL_IMAGE;
        private int previewReductionRatio = 1;
        private boolean failGeneratePrecondition;
        private List<ArtMeshId> lastGenerateTargets;
        private int rejectResizeBelow;
        private final AtomicInteger resizeTextureAtlasCalls = new AtomicInteger();
        private dev.turboism.sdk.cubism.model.AtlasPageAppendPlan lastAppendPlan;
        private String lastRebindCall;
        private final String modelId;
        private final String name;
        private final AtomicReference<List<RawTexture>> rawImages;
        private final AtomicReference<List<ModelImageGroup>> groups;
        private final AtomicReference<List<AtlasTexture>> atlases;
        private final AtomicInteger addModelImageGroupCalls;
        private final AtomicInteger removeModelImageCalls;
        private final AtomicInteger addTextureAtlasCalls;
        private final AtomicInteger removeTextureAtlasCalls;
        private final AtomicInteger removeRawImageCalls;

        ModelStub(
                final String modelId,
                final String name,
                final AtomicReference<List<RawTexture>> rawImages,
                final AtomicReference<List<ModelImageGroup>> groups,
                final AtomicReference<List<AtlasTexture>> atlases,
                final AtomicInteger addModelImageGroupCalls,
                final AtomicInteger removeModelImageCalls,
                final AtomicInteger addTextureAtlasCalls,
                final AtomicInteger removeTextureAtlasCalls,
                final AtomicInteger removeRawImageCalls) {
            this.modelId = modelId;
            this.name = name;
            this.rawImages = rawImages;
            this.groups = groups;
            this.atlases = atlases;
            this.addModelImageGroupCalls = addModelImageGroupCalls;
            this.removeModelImageCalls = removeModelImageCalls;
            this.addTextureAtlasCalls = addTextureAtlasCalls;
            this.removeTextureAtlasCalls = removeTextureAtlasCalls;
            this.removeRawImageCalls = removeRawImageCalls;
        }

        // CubismModel — only textures() is reachable from the domain.
        @Override
        public ModelId id() {
            return new ModelId(modelId);
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public ModelTextures textures() {
            return this;
        }

        @Override
        public dev.turboism.sdk.cubism.model.Parameters parameters() {
            throw new UnsupportedOperationException();
        }

        @Override
        public dev.turboism.sdk.cubism.model.Parts parts() {
            throw new UnsupportedOperationException();
        }

        @Override
        public dev.turboism.sdk.cubism.model.Drawables drawables() {
            throw new UnsupportedOperationException();
        }

        @Override
        public dev.turboism.sdk.cubism.model.Deformers deformers() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void update() {
            /* no-op for tests */
        }

        @Override
        public dev.turboism.sdk.cubism.model.Glues glues() {
            throw new UnsupportedOperationException();
        }

        // ModelTextures
        @Override
        public List<RawTexture> rawImages() {
            return rawImages.get();
        }

        @Override
        public List<ModelImageGroup> modelImageGroups() {
            return groups.get();
        }

        @Override
        public List<AtlasTexture> textureAtlases() {
            return atlases.get();
        }

        @Override
        public void addModelImageGroup(final String name) {
            addModelImageGroupCalls.incrementAndGet();
            final List<ModelImageGroup> current = groups.get();
            final List<ModelImageGroup> updated = new ArrayList<>(current);
            updated.add(new ModelImageGroupStub(name, "", List.of()));
            groups.set(List.copyOf(updated));
            if (failureAfterWrite != null) throw failureAfterWrite;
        }

        @Override
        public void removeModelImage(final ModelImageId id) {
            removeModelImageCalls.incrementAndGet();
        }

        @Override
        public TextureAtlasId addTextureAtlas(final String name, final int widthPixels, final int heightPixels) {
            addTextureAtlasCalls.incrementAndGet();
            return new TextureAtlasId("generated-atlas-id");
        }

        @Override
        public void removeTextureAtlas(final TextureAtlasId id) {
            removeTextureAtlasCalls.incrementAndGet();
        }

        @Override
        public void resizeTextureAtlas(final TextureAtlasId id, final int widthPixels, final int heightPixels) {
            if (rejectResizeBelow > 0 && (widthPixels < rejectResizeBelow || heightPixels < rejectResizeBelow)) {
                throw new IllegalArgumentException("Existing placement exceeds target bounds");
            }
            resizeTextureAtlasCalls.incrementAndGet();
            final List<AtlasTexture> updated = new ArrayList<>();
            for (final AtlasTexture atlas : atlases.get()) {
                if (atlas.id().equals(id)) {
                    updated.add(new AtlasTextureStub(
                            atlas.id(),
                            atlas.name(),
                            widthPixels,
                            heightPixels,
                            atlas.atlasVersion(),
                            atlas.modelImageCount()));
                } else {
                    updated.add(atlas);
                }
            }
            atlases.set(List.copyOf(updated));
        }

        @Override
        public void removeRawImage(final RawImageId id) {
            removeRawImageCalls.incrementAndGet();
        }

        @Override
        public boolean supportsAppendTextureAtlasPages() {
            return supportsAppendPages;
        }

        @Override
        public List<TextureAtlasId> appendTextureAtlasPages(
                final dev.turboism.sdk.cubism.model.AtlasPageAppendPlan plan) {
            if (!supportsAppendPages) {
                throw new UnsupportedOperationException("appendTextureAtlasPages unavailable");
            }
            this.lastAppendPlan = plan;
            final List<TextureAtlasId> created = new ArrayList<>();
            for (int i = 0; i < plan.pageCount(); i++) {
                final String id = plan.pageNames().isEmpty()
                        ? "Atlas-" + i
                        : plan.pageNames().get(i);
                created.add(new TextureAtlasId(id));
            }
            return List.copyOf(created);
        }

        @Override
        public ArtMeshTextureInputs rebindModelImage(
                final ArtMeshId artMeshId,
                final ModelImageId modelImageId,
                final boolean syncSourceUvs,
                final boolean removePreviousInputs) {
            if ("MissingMesh".equals(artMeshId.value())) {
                throw new NoSuchElementException("absent mesh");
            }
            this.lastRebindCall = "rebind:model_image:"
                    + artMeshId.value()
                    + ":"
                    + modelImageId.value()
                    + ":"
                    + syncSourceUvs
                    + ":"
                    + removePreviousInputs;
            return new ArtMeshTextureInputs(
                    artMeshId,
                    List.of(TextureInputBinding.modelImage(modelImageId, TextureInputBinding.ResolutionState.RESOLVED)),
                    OptionalInt.of(0));
        }

        @Override
        public ArtMeshTextureInputs rebindTextureAtlasRegion(
                final ArtMeshId artMeshId,
                final TextureAtlasId textureAtlasId,
                final boolean syncSourceUvs,
                final boolean removePreviousInputs) {
            if ("MissingMesh".equals(artMeshId.value())) {
                throw new NoSuchElementException("absent mesh");
            }
            this.lastRebindCall = "rebind:texture_atlas_region:"
                    + artMeshId.value()
                    + ":"
                    + textureAtlasId.value()
                    + ":"
                    + syncSourceUvs
                    + ":"
                    + removePreviousInputs;
            return new ArtMeshTextureInputs(
                    artMeshId,
                    List.of(TextureInputBinding.atlas(textureAtlasId, TextureInputBinding.ResolutionState.RESOLVED)),
                    OptionalInt.of(0));
        }

        @Override
        public boolean supportsTextureInputModeControl() {
            return supportsTextureInputModeControl;
        }

        @Override
        public ModelTextures.TextureInputMode textureInputMode() {
            return textureInputMode;
        }

        @Override
        public void setTextureInputMode(final ModelTextures.TextureInputMode mode) {
            if (!supportsTextureInputModeControl) {
                throw new UnsupportedOperationException("textureInputMode unavailable");
            }
            if (mode == ModelTextures.TextureInputMode.UNSET) {
                throw new IllegalArgumentException("UNSET not allowed");
            }
            this.textureInputMode = mode;
        }

        @Override
        public boolean supportsPreviewReductionRatioControl() {
            return supportsPreviewReductionRatioControl;
        }

        @Override
        public int previewReductionRatio() {
            return previewReductionRatio;
        }

        @Override
        public void setPreviewReductionRatio(final int ratio) {
            if (!supportsPreviewReductionRatioControl) {
                throw new UnsupportedOperationException("previewReductionRatio unavailable");
            }
            if (ratio != 1 && ratio != 2 && ratio != 4 && ratio != 8) {
                throw new IllegalArgumentException("Invalid ratio: " + ratio);
            }
            this.previewReductionRatio = ratio;
        }

        @Override
        public boolean supportsGenerateRawImagesFromTextureAtlas() {
            return supportsGenerateRawImagesFromTextureAtlas;
        }

        @Override
        public ModelTextures.RawImagesFromAtlasResult generateRawImagesFromTextureAtlas(final List<ArtMeshId> targets) {
            if (!supportsGenerateRawImagesFromTextureAtlas) {
                throw new UnsupportedOperationException("generateRawImagesFromTextureAtlas unavailable");
            }
            if (failGeneratePrecondition) {
                throw new IllegalStateException("No locked cached texture atlas available.");
            }
            for (ArtMeshId id : targets) {
                if ("MissingMesh".equals(id.value())) {
                    throw new NoSuchElementException("absent mesh: " + id.value());
                }
            }
            this.lastGenerateTargets = List.copyOf(targets);
            final List<ArtMeshId> affected =
                    targets.isEmpty() ? List.of(new ArtMeshId("ArtMesh0")) : List.copyOf(targets);
            return new ModelTextures.RawImagesFromAtlasResult(
                    List.of(new RawImageId("raw-restored-1")), "Restored Atlas Group", affected);
        }
    }

    private static final class CubismHistoryStub implements CubismHistory {
        private final AtomicReference<HistorySnapshot> snapshot;

        CubismHistoryStub(final HistorySnapshot initial) {
            this.snapshot = new AtomicReference<>(initial);
        }

        @Override
        public HistorySnapshot snapshot() {
            return snapshot.get();
        }

        @Override
        public dev.turboism.sdk.cubism.history.HistoryMoveResult moveTo(
                final long expectedGeneration, final long expectedRevision, final int position) {
            throw new UnsupportedOperationException();
        }
    }
}
