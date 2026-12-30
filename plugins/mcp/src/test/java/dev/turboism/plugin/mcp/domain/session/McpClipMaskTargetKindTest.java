package dev.turboism.plugin.mcp.domain.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpHttpServerTestFixtures;
import dev.turboism.sdk.cubism.ClipMaskSnapshot;
import dev.turboism.sdk.cubism.clipmask.ClipMaskTargetKind;
import dev.turboism.sdk.cubism.model.ModelObjectService;
import dev.turboism.sdk.cubism.service.clipmask.CubismClipMaskService.ClipMaskRecord;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class McpClipMaskTargetKindTest {

    @Test
    void codecAppendsTargetKindToClipMaskSnapshotAndRecord() {
        final Map<String, Object> snapshotMap = McpToolsCodec.clipMask(
                new ClipMaskSnapshot("part-guid-1", List.of("mask-guid-1"), true, ClipMaskTargetKind.PART));
        assertEquals("part-guid-1", snapshotMap.get("targetMeshId"));
        assertEquals(List.of("mask-guid-1"), snapshotMap.get("orderedMaskSourceIds"));
        assertEquals(true, snapshotMap.get("inverted"));
        assertEquals("PART", snapshotMap.get("targetKind"));

        final Map<String, Object> defaultSnapshotMap =
                McpToolsCodec.clipMask(new ClipMaskSnapshot("mesh-guid-1", List.of("mask-guid-1"), false));
        assertEquals("ART_MESH", defaultSnapshotMap.get("targetKind"));

        final Map<String, Object> recordMap = McpToolsCodec.clipMaskRecord(new ClipMaskRecord(
                "alias-guid-1", "Alias_1", "HeadAlias", false, List.of("mask-guid-1"), ClipMaskTargetKind.ALIAS));
        assertEquals("alias-guid-1", recordMap.get("guid"));
        assertEquals("Alias_1", recordMap.get("id"));
        assertEquals("HeadAlias", recordMap.get("displayName"));
        assertEquals(false, recordMap.get("inverted"));
        assertEquals(List.of("mask-guid-1"), recordMap.get("orderedMaskGuids"));
        assertEquals("ALIAS", recordMap.get("targetKind"));
    }

    @Test
    void clipMasksListFiltersByTargetKindAndRejectsInvalidValues() {
        final var reads = new McpHttpServerTestFixtures.FakeReadServices();
        reads.clipMasks.add(new ClipMaskRecord(
                "mesh-1", "ArtMesh_1", "Face", false, List.of("mask-1"), ClipMaskTargetKind.ART_MESH));
        reads.clipMasks.add(new ClipMaskRecord(
                "path-1", "ArtPath_1", "Hair", true, List.of("mask-1"), ClipMaskTargetKind.ART_PATH));
        reads.clipMasks.add(
                new ClipMaskRecord("part-1", "Part_1", "HeadPart", false, List.of("mask-1"), ClipMaskTargetKind.PART));
        reads.clipMasks.add(new ClipMaskRecord(
                "alias-1", "Alias_1", "HeadAlias", true, List.of("mask-1"), ClipMaskTargetKind.ALIAS));
        final ModelObjectService service = (ModelObjectService) Proxy.newProxyInstance(
                ModelObjectService.class.getClassLoader(), new Class<?>[] {ModelObjectService.class}, (p, m, a) -> {
                    throw new UnsupportedOperationException(m.getName());
                });
        final McpTools tools = new McpTools(
                service,
                reads.cubism,
                reads.hierarchy,
                reads.selection,
                reads.read,
                reads.clipMasks,
                new McpHttpServerTestFixtures.CapturingLogger(),
                new McpExecutionBridge(FakeDirectUiScheduler.direct()));

        final Map<String, Object> all = structured(tools.call(McpTools.CLIP_MASKS_LIST, Map.of()));
        assertEquals(4, all.get("count"));

        final Map<String, Object> onlyParts =
                structured(tools.call(McpTools.CLIP_MASKS_LIST, Map.of("targetKind", "PART")));
        assertEquals(1, onlyParts.get("count"));
        @SuppressWarnings("unchecked")
        final List<Map<String, Object>> partItems = (List<Map<String, Object>>) onlyParts.get("clipMasks");
        assertEquals("Part_1", partItems.get(0).get("id"));
        assertEquals("PART", partItems.get(0).get("targetKind"));

        final Map<String, Object> caseInsensitive =
                structured(tools.call(McpTools.CLIP_MASKS_LIST, Map.of("targetKind", "art_path")));
        assertEquals(1, caseInsensitive.get("count"));

        final Map<String, Object> invalid = tools.call(McpTools.CLIP_MASKS_LIST, Map.of("targetKind", "DEFORMER"));
        assertTrue(Boolean.TRUE.equals(invalid.get("isError")));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> structured(final Map<String, Object> envelope) {
        return (Map<String, Object>) envelope.get("structuredContent");
    }
}
