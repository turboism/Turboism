package dev.turboism.plugin.mcp.support;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.mesh.texture.McpImageBindingDomainTest;
import dev.turboism.plugin.mcp.domain.session.export.McpMocExportSchemas;
import dev.turboism.sdk.cubism.core.MocVersion;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelityHandling;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelityLoss;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelityReport;
import dev.turboism.sdk.cubism.export.RuntimeExportFidelitySummary;
import dev.turboism.sdk.cubism.export.RuntimeExportPreflightStage;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.json.Json;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

public class McpMocPackageTest {
    public static final CubismMocExportSettings SETTINGS = new CubismMocExportSettings(
            0, 0, 100, false, false, false, false, true, false, Optional.empty(), true, false);

    public static final String NATIVE_MODEL_JSON = """
            {
              "Version": 3,
              "FileReferences": {
                "Moc": "character.moc3",
                "Textures": [
                  "character.2048/texture_00.png",
                  "character.2048/texture_01.png"
                ]
              },
              "Groups": []
            }
            """;

    public static byte[] moc() {
        var bytes = new byte[64];
        bytes[0] = 'M';
        bytes[1] = 'O';
        bytes[2] = 'C';
        bytes[3] = '3';
        return bytes;
    }

    public static CubismMocExport export() {
        return new CubismMocExport(
                moc(),
                List.of(
                        new CubismExportTexture(2, 1, new int[] {0xff123456, 0x80765432}),
                        new CubismExportTexture(1, 2, new int[] {0xffabcdef, 0xff000000})),
                SETTINGS,
                Optional.empty(),
                Optional.of(NATIVE_MODEL_JSON),
                Optional.empty());
    }

    @Test
    void archiveHasOrderedNativeTexturesExactArgbAndSafeResolvedReferencesAndHashes() throws Exception {
        var archive = McpMocPackage.build(export(), new McpMocPackage.Budgets(1024, 4096, 4), Map.of(), "source");
        var entries = unzip(archive.bytes());
        assertEquals(
                Set.of(
                        "model.moc3",
                        "textures/texture_00.png",
                        "textures/texture_01.png",
                        "model.model3.json",
                        "export-fidelity-report.json",
                        "export-manifest.json"),
                entries.keySet());
        assertArrayEquals(moc(), entries.get("model.moc3"));
        var image = ImageIO.read(new ByteArrayInputStream(entries.get("textures/texture_00.png")));
        assertEquals(0xff123456, image.getRGB(0, 0));
        assertEquals(0x80765432, image.getRGB(1, 0));
        var model = Json.parseObject(entries.get("model.model3.json"));
        assertEquals(3, ((Number) model.get("Version")).intValue());
        var refs = (Map<?, ?>) model.get("FileReferences");
        assertTrue(entries.containsKey(refs.get("Moc")));
        assertEquals(List.of("textures/texture_00.png", "textures/texture_01.png"), refs.get("Textures"));
        for (Object raw : (List<?>) archive.manifest().get("artifacts")) {
            var row = (Map<?, ?>) raw;
            var bytes = entries.get(row.get("path"));
            assertEquals(bytes.length, ((Number) row.get("byteLength")).intValue());
            assertEquals(McpMocPackage.hash(bytes), row.get("sha256"));
        }
        assertEquals(McpMocPackage.hash(archive.bytes()), archive.sha256());
        assertEquals(false, archive.manifest().get("fullCharacterDelivery"));
        assertArrayEquals(
                archive.bytes(),
                McpMocPackage.build(export(), new McpMocPackage.Budgets(1024, 4096, 4), Map.of(), "source")
                        .bytes());
    }

    @Test
    void archiveMocAndPixelBudgetsFailBeforeReturningAnyPackage() {
        assertThrows(
                McpMocPackage.Budget.class,
                () -> McpMocPackage.build(export(), new McpMocPackage.Budgets(63, 4096, 4), Map.of(), "source"));
        assertThrows(
                McpMocPackage.Budget.class,
                () -> McpMocPackage.build(export(), new McpMocPackage.Budgets(1024, 4096, 3), Map.of(), "source"));
        assertThrows(
                McpMocPackage.Budget.class,
                () -> McpMocPackage.build(export(), new McpMocPackage.Budgets(1024, 100, 4), Map.of(), "source"));
        var empty = new CubismMocExport(
                moc(), List.of(), SETTINGS, Optional.empty(), Optional.of(NATIVE_MODEL_JSON), Optional.empty());
        assertThrows(
                McpMocPackage.Budget.class,
                () -> McpMocPackage.build(empty, new McpMocPackage.Budgets(1024, 4096, 4), Map.of(), "source"));
    }

    @Test
    void settingsAreClosedFiniteAndNormalizedAsNativeFloats() {
        var valid = McpMocPackage.project(SETTINGS);
        assertEquals(SETTINGS, McpMocPackage.settings(valid));
        for (Object value : List.of(Double.NaN, Double.POSITIVE_INFINITY, Double.MAX_VALUE, "100", -1, 0, 1e-100)) {
            var map = new LinkedHashMap<>(valid);
            map.put("pixelsPerUnit", value);
            assertThrows(IllegalArgumentException.class, () -> McpMocPackage.settings(map));
        }
        var map = new LinkedHashMap<>(valid);
        map.put("path", "forbidden");
        assertThrows(IllegalArgumentException.class, () -> McpMocPackage.settings(map));

        var withTarget = new LinkedHashMap<>(valid);
        withTarget.put("targetFormat", "V4_02_00");
        var parsedTarget = McpMocPackage.settings(withTarget);
        assertEquals(Optional.of(CubismMocFormat.V4_02_00), parsedTarget.targetFormat());
        assertTrue(parsedTarget.includeModelJson());
        assertFalse(parsedTarget.includePhysicsJson());
        assertEquals("V4_02_00", McpMocPackage.project(parsedTarget).get("targetFormat"));
    }

    @Test
    void archiveIncludesOptionalDisplayInfoAndPhysicsInZipAndModelReferences() throws Exception {
        var settingsWithDisplay = new CubismMocExportSettings(
                0, 0, 100, false, false, false, false, true, true, Optional.of(CubismMocFormat.V5_00_00), true, false);
        var nativeJson = """
                {
                  "Version": 3,
                  "FileReferences": {
                    "Moc": "hero.moc3",
                    "Textures": ["hero.2048/texture_00.png"],
                    "DisplayInfo": "hero.cdi3.json",
                    "Physics": "hero.physics3.json",
                    "Pose": "hero.pose3.json"
                  },
                  "Groups": [],
                  "HitAreas": [{"Id": "HitArea", "Name": "Head"}]
                }
                """;
        var exportWithDisplay = new CubismMocExport(
                moc(),
                List.of(new CubismExportTexture(2, 1, new int[] {0xff123456, 0x80765432})),
                settingsWithDisplay,
                Optional.of("{\"Version\":3,\"Parameters\":[]}"),
                Optional.of(nativeJson),
                Optional.empty());
        var state = new McpImageBindingDomainTest.Fixture().binding();
        var archive = McpMocPackage.build(
                exportWithDisplay,
                new McpMocPackage.Budgets(1024, 8192, 4),
                state,
                "source",
                MocVersion.V5_0,
                "{\"Version\":3,\"PhysicsSettings\":[]}");
        var entries = unzip(archive.bytes());
        assertTrue(entries.containsKey("model.cdi3.json"));
        assertTrue(entries.containsKey("model.physics3.json"));
        var model = Json.parseObject(entries.get("model.model3.json"));
        var refs = (Map<?, ?>) model.get("FileReferences");
        assertEquals("model.moc3", refs.get("Moc"));
        assertEquals(List.of("textures/texture_00.png"), refs.get("Textures"));
        assertEquals("model.cdi3.json", refs.get("DisplayInfo"));
        assertEquals("model.physics3.json", refs.get("Physics"));
        assertFalse(refs.containsKey("Pose"));
        for (Object value : refs.values()) {
            if (value instanceof String path) {
                assertTrue(entries.containsKey(path), "Missing ZIP entry for " + path);
            } else if (value instanceof List<?> paths) {
                for (Object item : paths) {
                    assertTrue(entries.containsKey(item), "Missing ZIP entry for " + item);
                }
            }
        }
        assertEquals(List.of(Map.of("Id", "HitArea", "Name", "Head")), model.get("HitAreas"));
        assertEquals("MOC_STATIC_PACKAGE", archive.manifest().get("format"));
        assertEquals(
                Map.of("version", "V5_0", "consistency", "CONSISTENT"),
                archive.manifest().get("mocValidation"));
        var omitted = (List<?>) archive.manifest().get("omittedAssets");
        assertFalse(omitted.contains("displayInfo"));
        assertFalse(omitted.contains("physics"));
        assertTrue(omitted.contains("eyeBlink/lipSyncGroups"));
        assertNull(McpJsonSchema.explain(archive.manifest(), McpMocExportSchemas.manifest()));
    }

    @Test
    void archivePersistsDeterministicFidelityReportAndManifestSummaryParity() throws Exception {
        var lossB = new RuntimeExportFidelityLoss(
                RuntimeExportPreflightStage.MOC3,
                "ParamBlend",
                "parameter",
                "Blend Smile",
                "BLEND_SHAPE",
                CubismMocFormat.V5_00_00,
                CubismMocFormat.V4_02_00,
                RuntimeExportFidelityHandling.DROPPED,
                "BlendShape dropped",
                "Upgrade target");
        var lossA = new RuntimeExportFidelityLoss(
                RuntimeExportPreflightStage.MOC3,
                "ArtMesh0",
                "art_mesh",
                "Body",
                "ADVANCED_BLEND_MODE",
                CubismMocFormat.V5_03_00,
                CubismMocFormat.V4_02_00,
                RuntimeExportFidelityHandling.APPROXIMATED,
                "Advanced blend approximated",
                "Use standard blend");
        var lossC = new RuntimeExportFidelityLoss(
                RuntimeExportPreflightStage.MOC3,
                "ArtPath0",
                "art_path",
                "Stroke",
                "ART_PATH",
                CubismMocFormat.V5_00_00,
                CubismMocFormat.V4_02_00,
                RuntimeExportFidelityHandling.BAKED,
                "ArtPath baked",
                "Convert to ArtMesh");
        var summary = RuntimeExportFidelitySummary.fromCounts(1, 1, 1, false);
        var reportUnordered =
                new RuntimeExportFidelityReport(CubismMocFormat.V4_02_00, summary, List.of(lossB, lossC, lossA));
        var reportOrdered =
                new RuntimeExportFidelityReport(CubismMocFormat.V4_02_00, summary, List.of(lossA, lossC, lossB));
        var state = new McpImageBindingDomainTest.Fixture().binding();

        var first = McpMocPackage.build(
                export(),
                new McpMocPackage.Budgets(1024, 8192, 4),
                state,
                "source",
                MocVersion.V4_2,
                null,
                Map.of(),
                null,
                reportUnordered);
        var second = McpMocPackage.build(
                export(),
                new McpMocPackage.Budgets(1024, 8192, 4),
                state,
                "source",
                MocVersion.V4_2,
                null,
                Map.of(),
                null,
                reportOrdered);
        assertArrayEquals(first.bytes(), second.bytes());
        assertEquals(first.sha256(), second.sha256());
        assertNull(McpJsonSchema.explain(first.manifest(), McpMocExportSchemas.manifest()));

        var entries = unzip(first.bytes());
        assertTrue(entries.containsKey(McpMocPackage.PATH_FIDELITY_REPORT));
        var fidelityDoc = Json.parseObject(entries.get(McpMocPackage.PATH_FIDELITY_REPORT));
        assertEquals(1, ((Number) fidelityDoc.get("schemaVersion")).intValue());
        assertEquals("V4_02_00", fidelityDoc.get("targetFormat"));
        var docSummary = (Map<?, ?>) fidelityDoc.get("summary");
        var manifestSummary = (Map<?, ?>) first.manifest().get("fidelitySummary");
        assertEquals(Boolean.FALSE, manifestSummary.get("lossless"));
        assertEquals(3, ((Number) manifestSummary.get("totalLossCount")).intValue());
        assertEquals(1, ((Number) manifestSummary.get("bakedCount")).intValue());
        assertEquals(1, ((Number) manifestSummary.get("approximatedCount")).intValue());
        assertEquals(1, ((Number) manifestSummary.get("droppedCount")).intValue());
        assertEquals(McpMocPackage.PATH_FIDELITY_REPORT, manifestSummary.get("reportPath"));
        assertEquals(docSummary.get("lossless"), manifestSummary.get("lossless"));
        assertEquals(
                ((Number) docSummary.get("totalLossCount")).intValue(),
                ((Number) manifestSummary.get("totalLossCount")).intValue());
        assertEquals(
                ((Number) docSummary.get("bakedCount")).intValue(),
                ((Number) manifestSummary.get("bakedCount")).intValue());
        assertEquals(
                ((Number) docSummary.get("approximatedCount")).intValue(),
                ((Number) manifestSummary.get("approximatedCount")).intValue());
        assertEquals(
                ((Number) docSummary.get("droppedCount")).intValue(),
                ((Number) manifestSummary.get("droppedCount")).intValue());

        var artifacts = (List<?>) first.manifest().get("artifacts");
        var reportArtifact = artifacts.stream()
                .map(row -> (Map<?, ?>) row)
                .filter(row -> McpMocPackage.PATH_FIDELITY_REPORT.equals(row.get("path")))
                .findFirst()
                .orElseThrow();
        byte[] reportBytes = entries.get(McpMocPackage.PATH_FIDELITY_REPORT);
        assertEquals(reportBytes.length, ((Number) reportArtifact.get("byteLength")).intValue());
        assertEquals(McpMocPackage.hash(reportBytes), reportArtifact.get("sha256"));
    }

    @Test
    void archiveFallsBackToSyntheticModelJsonWhenNativeModelJsonIsAbsent() throws Exception {
        var settingsWithoutNative = new CubismMocExportSettings(0, 0, 100, false, false, false, false, true);
        var exportWithoutNative = new CubismMocExport(
                moc(),
                List.of(new CubismExportTexture(2, 1, new int[] {0xff123456, 0x80765432})),
                settingsWithoutNative);
        var archive = McpMocPackage.build(
                exportWithoutNative,
                new McpMocPackage.Budgets(1024, 4096, 4),
                Map.of(),
                "source",
                MocVersion.V4_2,
                null);
        var entries = unzip(archive.bytes());
        var model = Json.parseObject(entries.get("model.model3.json"));
        assertEquals(3, ((Number) model.get("Version")).intValue());
        var refs = (Map<?, ?>) model.get("FileReferences");
        assertEquals("model.moc3", refs.get("Moc"));
        assertEquals(List.of("textures/texture_00.png"), refs.get("Textures"));
        assertEquals(
                Map.of("version", "V4_2", "consistency", "CONSISTENT"),
                archive.manifest().get("mocValidation"));
        assertThrows(
                IllegalArgumentException.class,
                () -> McpMocPackage.build(
                        exportWithoutNative,
                        new McpMocPackage.Budgets(1024, 4096, 4),
                        Map.of(),
                        "source",
                        MocVersion.UNKNOWN,
                        null));
    }

    @Test
    void archiveBundlesUserDataNativePhysicsPoseExpressionsAndPreservesHitAreasWithZipParity() throws Exception {
        var settings = new CubismMocExportSettings(
                0,
                0,
                100,
                false,
                false,
                false,
                false,
                true,
                true,
                Optional.of(CubismMocFormat.V5_03_00),
                true,
                true,
                false,
                true,
                true);
        var nativeJson = """
                {
                  "Version": 3,
                  "FileReferences": {
                    "Moc": "hero.moc3",
                    "Textures": ["hero.2048/texture_00.png"],
                    "UserData": "hero.userdata3.json"
                  },
                  "Groups": [],
                  "HitAreas": [{"Id": "HitAreaHead", "Name": "Head"}]
                }
                """;
        var fullExport = new CubismMocExport(
                moc(),
                List.of(new CubismExportTexture(2, 1, new int[] {0xff123456, 0x80765432})),
                settings,
                Optional.of("{\"Version\":3,\"Parameters\":[]}"),
                Optional.of(nativeJson),
                Optional.of("{\"Version\":3,\"PhysicsSettings\":[]}"),
                Optional.empty(),
                Optional.of(
                        "{\"Version\":3,\"UserData\":[{\"Target\":\"ArtMesh\",\"Id\":\"Mesh1\",\"Value\":\"tag\"}]}"));
        var state = new McpImageBindingDomainTest.Fixture().binding();
        var archive = McpMocPackage.build(
                fullExport,
                new McpMocPackage.Budgets(1024, 16384, 4),
                state,
                "source",
                MocVersion.V5_3,
                null,
                Map.of(
                        "Smile",
                        "{\"Type\":\"Live2D Expression\",\"FadeInTime\":0.5,\"FadeOutTime\":0.5,\"Parameters\":[]}",
                        "Angry",
                        "{\"Type\":\"Live2D Expression\",\"FadeInTime\":0.2,\"FadeOutTime\":0.2,\"Parameters\":[]}"),
                "{\"Type\":\"Live2D Pose\",\"FadeInTime\":0.5,\"Groups\":[]}");
        var entries = unzip(archive.bytes());
        assertTrue(entries.containsKey("model.cdi3.json"));
        assertTrue(entries.containsKey("model.physics3.json"));
        assertTrue(entries.containsKey("model.userdata3.json"));
        assertTrue(entries.containsKey("model.pose3.json"));
        assertTrue(entries.containsKey("expressions/Angry.exp3.json"));
        assertTrue(entries.containsKey("expressions/Smile.exp3.json"));

        var model = Json.parseObject(entries.get("model.model3.json"));
        var refs = (Map<?, ?>) model.get("FileReferences");
        assertEquals("model.moc3", refs.get("Moc"));
        assertEquals(List.of("textures/texture_00.png"), refs.get("Textures"));
        assertEquals("model.cdi3.json", refs.get("DisplayInfo"));
        assertEquals("model.physics3.json", refs.get("Physics"));
        assertEquals("model.userdata3.json", refs.get("UserData"));
        assertEquals("model.pose3.json", refs.get("Pose"));
        assertEquals(
                List.of(
                        Map.of("Name", "Angry", "File", "expressions/Angry.exp3.json"),
                        Map.of("Name", "Smile", "File", "expressions/Smile.exp3.json")),
                refs.get("Expressions"));
        assertEquals(List.of(Map.of("Id", "HitAreaHead", "Name", "Head")), model.get("HitAreas"));

        // Verify every FileReferences path resolves to a real ZIP entry.
        for (Object value : refs.values()) {
            if (value instanceof String path) {
                assertTrue(entries.containsKey(path), "Missing ZIP entry for " + path);
            } else if (value instanceof List<?> list) {
                for (Object item : list) {
                    if (item instanceof String path) {
                        assertTrue(entries.containsKey(path), "Missing ZIP entry for " + path);
                    } else if (item instanceof Map<?, ?> row) {
                        assertTrue(entries.containsKey(row.get("File")), "Missing ZIP entry for " + row.get("File"));
                    }
                }
            }
        }

        var omitted = (List<?>) archive.manifest().get("omittedAssets");
        assertEquals(List.of("motions", "eyeBlink/lipSyncGroups"), omitted);
        assertNull(McpJsonSchema.explain(archive.manifest(), McpMocExportSchemas.manifest()));

        // Reject unsafe expression names.
        assertThrows(IllegalArgumentException.class, () -> McpMocPackage.validateExpressionName("../escape"));
        assertThrows(IllegalArgumentException.class, () -> McpMocPackage.validateExpressionName("dir/name"));
        assertThrows(IllegalArgumentException.class, () -> McpMocPackage.validateExpressionName("  "));
    }

    @Test
    void settingsRoundTripExtendedOptionsAndBundlesTrackCursorJson() throws Exception {
        var map = new LinkedHashMap<>(McpMocPackage.project(SETTINGS));
        map.put("textureScale", 4);
        map.put("ignorePhysicsFps", true);
        map.put("includeArtMeshNamesInDisplayInfo", false);
        map.put("includeTrackCursorJson", true);
        map.put("exportType", "NIZIMA");
        var parsed = McpMocPackage.settings(map);
        assertEquals(4, parsed.textureScale());
        assertTrue(parsed.ignorePhysicsFps());
        assertFalse(parsed.includeArtMeshNamesInDisplayInfo());
        assertTrue(parsed.includeTrackCursorJson());
        assertEquals(Optional.of(CubismMocExportType.NIZIMA), parsed.exportType());
        var projected = McpMocPackage.project(parsed);
        assertEquals(4, projected.get("textureScale"));
        assertEquals(true, projected.get("ignorePhysicsFps"));
        assertEquals(false, projected.get("includeArtMeshNamesInDisplayInfo"));
        assertEquals(true, projected.get("includeTrackCursorJson"));
        assertEquals("NIZIMA", projected.get("exportType"));

        for (Object badScale : List.of(0, 3, 1.5, "2", 128)) {
            var invalid = new LinkedHashMap<>(map);
            invalid.put("textureScale", badScale);
            assertThrows(IllegalArgumentException.class, () -> McpMocPackage.settings(invalid));
        }
        var badType = new LinkedHashMap<>(map);
        badType.put("exportType", "INVALID");
        assertThrows(IllegalArgumentException.class, () -> McpMocPackage.settings(badType));

        var sdkTrackSettings = parsed.withExportType(CubismMocExportType.SDK);
        var trackExport = new CubismMocExport(
                moc(),
                List.of(new CubismExportTexture(2, 1, new int[] {0xff123456, 0x80765432})),
                sdkTrackSettings,
                Optional.empty(),
                Optional.of(NATIVE_MODEL_JSON),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of("{\"ParameterSetting\":[{\"Id\":\"ParamAngleX\",\"Setting\":\"X\",\"Weight\":1.0}]}"));
        var state = new McpImageBindingDomainTest.Fixture().binding();
        var archive = McpMocPackage.build(
                trackExport, new McpMocPackage.Budgets(1024, 8192, 4), state, "source", MocVersion.V5_3, null);
        var entries = unzip(archive.bytes());
        assertTrue(entries.containsKey("model.ctc3.json"));
        var model = Json.parseObject(entries.get("model.model3.json"));
        var refs = (Map<?, ?>) model.get("FileReferences");
        assertEquals("model.ctc3.json", refs.get("TrackCursorInfo"));
        assertNull(McpJsonSchema.explain(archive.manifest(), McpMocExportSchemas.manifest()));
    }

    @Test
    void buildsDeterministicNizimaThreeBundleArchiveWithSchemaComplianceAndFailClosedGuards() throws Exception {
        // SDK projection omits NIZIMA-only fields.
        var sdkProjected = McpMocPackage.project(SETTINGS);
        assertFalse(sdkProjected.containsKey("nizimaModelName"));
        assertFalse(sdkProjected.containsKey("nizimaPreviewTextureScale"));

        // NIZIMA settings round-trip.
        var raw = new LinkedHashMap<>(McpMocPackage.project(SETTINGS));
        raw.put("exportType", "NIZIMA");
        raw.put("nizimaModelName", "hero_avatar");
        raw.put("nizimaPreviewTextureScale", 2);
        var nizimaSettings = McpMocPackage.settings(raw);
        assertEquals(Optional.of(CubismMocExportType.NIZIMA), nizimaSettings.exportType());
        assertEquals("hero_avatar", nizimaSettings.nizimaModelName());
        assertEquals(2, nizimaSettings.nizimaPreviewTextureScale());
        var projected = McpMocPackage.project(nizimaSettings);
        assertEquals("NIZIMA", projected.get("exportType"));
        assertEquals("hero_avatar", projected.get("nizimaModelName"));
        assertEquals(2, projected.get("nizimaPreviewTextureScale"));

        // Invalid preview texture scale fails closed.
        for (Object badScale : List.of(0, 3, 1.5, "4", 128)) {
            var invalid = new LinkedHashMap<>(raw);
            invalid.put("nizimaPreviewTextureScale", badScale);
            assertThrows(IllegalArgumentException.class, () -> McpMocPackage.settings(invalid));
        }

        // NIZIMA export without nizimaBundle fails closed.
        var missingBundleExport = new CubismMocExport(
                moc(),
                List.of(patternedTexture(4, 4, 1)),
                nizimaSettings,
                Optional.empty(),
                Optional.of(NATIVE_MODEL_JSON),
                Optional.empty());
        assertThrows(
                IllegalArgumentException.class,
                () -> McpMocPackage.build(
                        missingBundleExport,
                        new McpMocPackage.Budgets(1024, 65536, 64),
                        Map.of(),
                        "source",
                        MocVersion.V5_3,
                        null));

        // Full deterministic NIZIMA three-bundle archive.
        byte[] cmo3Bytes = "CMO3-SOURCE-PAYLOAD".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var mainTextures = List.of(patternedTexture(4, 4, 1), patternedTexture(4, 2, 2));
        var previewTextures = List.of(patternedTexture(2, 2, 3), patternedTexture(2, 1, 4));
        var previewModelJson = """
                {
                  "Version": 3,
                  "FileReferences": {
                    "Moc": "hero_avatar.moc3",
                    "Textures": ["textures/texture_00.png", "textures/texture_01.png"]
                  },
                  "Groups": []
                }
                """;
        var bundle = new CubismMocExport.NizimaBundle(
                "hero_avatar", previewTextures, Optional.of(previewModelJson), "hero_source.cmo3", cmo3Bytes);
        var nizimaExport = new CubismMocExport(
                moc(),
                mainTextures,
                nizimaSettings,
                Optional.empty(),
                Optional.of(NATIVE_MODEL_JSON),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(bundle));
        var budgets = new McpMocPackage.Budgets(1024, 65536, 64);
        var state = new McpImageBindingDomainTest.Fixture().binding();
        var first = McpMocPackage.build(nizimaExport, budgets, state, "source", MocVersion.V5_3, null);
        var second = McpMocPackage.build(nizimaExport, budgets, state, "source", MocVersion.V5_3, null);
        assertArrayEquals(first.bytes(), second.bytes());
        assertEquals(first.sha256(), second.sha256());

        // Validate manifest schema & format.
        assertEquals("MOC_NIZIMA_PACKAGE", first.manifest().get("format"));
        var manifestSettings = (Map<?, ?>) first.manifest().get("settings");
        assertEquals("hero_avatar", manifestSettings.get("nizimaModelName"));
        assertEquals(2, manifestSettings.get("nizimaPreviewTextureScale"));
        assertNull(McpJsonSchema.explain(first.manifest(), McpMocExportSchemas.manifest()));

        // Validate outer ZIP entries.
        var outer = unzip(first.bytes());
        assertEquals(
                List.of(
                        "export.zip",
                        "preview.zip",
                        "original.zip",
                        "export-fidelity-report.json",
                        "export-manifest.json"),
                new ArrayList<>(outer.keySet()));

        // Validate export.zip inner entries.
        var exportZip = unzip(outer.get("export.zip"));
        assertTrue(exportZip.containsKey("hero_avatar.moc3"));
        assertTrue(exportZip.containsKey("textures/texture_00.png"));
        assertTrue(exportZip.containsKey("textures/texture_01.png"));
        assertTrue(exportZip.containsKey("hero_avatar.model3.json"));
        var decodedMain0 = ImageIO.read(new ByteArrayInputStream(exportZip.get("textures/texture_00.png")));
        assertEquals(4, decodedMain0.getWidth());
        assertEquals(4, decodedMain0.getHeight());

        // Validate preview.zip inner entries.
        var previewZip = unzip(outer.get("preview.zip"));
        assertTrue(previewZip.containsKey("hero_avatar.moc3"));
        assertTrue(previewZip.containsKey("textures/texture_00.png"));
        assertTrue(previewZip.containsKey("textures/texture_01.png"));
        assertTrue(previewZip.containsKey("hero_avatar.model3.json"));
        var decodedPreview0 = ImageIO.read(new ByteArrayInputStream(previewZip.get("textures/texture_00.png")));
        assertEquals(2, decodedPreview0.getWidth());
        assertEquals(2, decodedPreview0.getHeight());

        // Validate original.zip inner entries.
        var originalZip = unzip(outer.get("original.zip"));
        assertEquals(List.of("hero_source.cmo3"), new ArrayList<>(originalZip.keySet()));
        assertArrayEquals(cmo3Bytes, originalZip.get("hero_source.cmo3"));

        // Budget overflow fails closed.
        assertThrows(
                McpMocPackage.Budget.class,
                () -> McpMocPackage.build(
                        nizimaExport,
                        new McpMocPackage.Budgets(1024, 128, 64),
                        state,
                        "source",
                        MocVersion.V5_3,
                        null));
    }

    @Test
    void multiPageConcurrentBuildPreservesOrderDeterminismPixelParityAndBudgetCancellation() throws Exception {
        List<CubismExportTexture> textures = List.of(
                patternedTexture(1, 1, 1),
                patternedTexture(11, 7, 2),
                patternedTexture(65, 33, 3),
                patternedTexture(128, 96, 4));
        var multiExport = new CubismMocExport(
                moc(), textures, SETTINGS, Optional.empty(), Optional.of(NATIVE_MODEL_JSON), Optional.empty());
        var budgets = new McpMocPackage.Budgets(1024, 1024 * 1024, 1024 * 1024L);

        var first = McpMocPackage.build(multiExport, budgets, Map.of(), "source");
        var second = McpMocPackage.build(multiExport, budgets, Map.of(), "source");
        assertArrayEquals(first.bytes(), second.bytes());
        assertEquals(first.sha256(), second.sha256());

        var entries = unzip(first.bytes());
        var entryNames = new ArrayList<>(entries.keySet());
        assertEquals(
                List.of(
                        "model.moc3",
                        "textures/texture_00.png",
                        "textures/texture_01.png",
                        "textures/texture_02.png",
                        "textures/texture_03.png",
                        "model.model3.json",
                        "export-fidelity-report.json",
                        "export-manifest.json"),
                entryNames);

        for (int i = 0; i < textures.size(); i++) {
            String path = String.format(Locale.ROOT, "textures/texture_%02d.png", i);
            var decoded = ImageIO.read(new ByteArrayInputStream(entries.get(path)));
            assertNotNull(decoded);
            var expected = textures.get(i);
            assertEquals(expected.width(), decoded.getWidth());
            assertEquals(expected.height(), decoded.getHeight());
            assertArrayEquals(
                    expected.argb(),
                    decoded.getRGB(0, 0, expected.width(), expected.height(), null, 0, expected.width()));
        }

        // Budget overflow during concurrent encoding fails immediately with McpMocPackage.Budget.
        assertThrows(
                McpMocPackage.Budget.class,
                () -> McpMocPackage.build(
                        multiExport, new McpMocPackage.Budgets(1024, 128, 1024 * 1024L), Map.of(), "source"));

        // Verify sibling cancellation on Budget failure in encodeTextures.
        var siblingStarted = new java.util.concurrent.CountDownLatch(1);
        var siblingInterrupted = new java.util.concurrent.CountDownLatch(1);
        assertThrows(
                McpMocPackage.Budget.class,
                () -> McpMocPackage.encodeTextures(textures.subList(0, 3), 1024, (tex, limit, allowStrips) -> {
                    if (tex == textures.get(0)) {
                        siblingStarted.countDown();
                        try {
                            new java.util.concurrent.CountDownLatch(1).await(5, java.util.concurrent.TimeUnit.SECONDS);
                        } catch (InterruptedException interrupted) {
                            siblingInterrupted.countDown();
                            Thread.currentThread().interrupt();
                            throw new InterruptedIOException("cancelled");
                        }
                        return new byte[0];
                    }
                    if (tex == textures.get(1)) {
                        try {
                            siblingStarted.await(5, java.util.concurrent.TimeUnit.SECONDS);
                        } catch (InterruptedException interrupted) {
                            Thread.currentThread().interrupt();
                            throw new InterruptedIOException("interrupted");
                        }
                        throw new McpMocPackage.Budget();
                    }
                    return tex.encodePng(allowStrips);
                }));
        if (Runtime.getRuntime().availableProcessors() > 1) {
            assertTrue(
                    siblingInterrupted.await(2, java.util.concurrent.TimeUnit.SECONDS),
                    "Sibling worker should be interrupted on budget failure");
        }
    }

    @Test
    void callerInterruptionCancelsSiblingTextureEncodeTasksAndRestoresInterruptStatus() throws Exception {
        if (Runtime.getRuntime().availableProcessors() <= 1) {
            return;
        }
        List<CubismExportTexture> textures = List.of(patternedTexture(4, 4, 1), patternedTexture(4, 4, 2));
        var workersStarted = new java.util.concurrent.CountDownLatch(2);
        var workersInterrupted = new java.util.concurrent.CountDownLatch(2);
        var callerFailure = new java.util.concurrent.atomic.AtomicReference<Throwable>();
        var interruptFlagPreserved = new java.util.concurrent.atomic.AtomicBoolean(false);

        Thread caller = new Thread(() -> {
            try {
                McpMocPackage.encodeTextures(textures, 1024, (tex, limit, allowStrips) -> {
                    workersStarted.countDown();
                    try {
                        new java.util.concurrent.CountDownLatch(1).await(5, java.util.concurrent.TimeUnit.SECONDS);
                    } catch (InterruptedException interrupted) {
                        workersInterrupted.countDown();
                        Thread.currentThread().interrupt();
                        throw new InterruptedIOException("cancelled");
                    }
                    return new byte[0];
                });
            } catch (Throwable thrown) {
                callerFailure.set(thrown);
                interruptFlagPreserved.set(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
        });
        caller.start();
        assertTrue(
                workersStarted.await(2, java.util.concurrent.TimeUnit.SECONDS),
                "Both worker tasks should start before caller interruption");
        caller.interrupt();
        caller.join(2000);
        assertFalse(caller.isAlive(), "Caller thread should exit promptly when interrupted");
        assertInstanceOf(InterruptedIOException.class, callerFailure.get());
        assertTrue(interruptFlagPreserved.get(), "Caller interrupt status must be restored");
        assertTrue(
                workersInterrupted.await(2, java.util.concurrent.TimeUnit.SECONDS),
                "All sibling workers should be interrupted when caller is interrupted");
    }

    @Test
    void standardMocArchiveUsesStoredForPngAndDeflatedForMocAndJson() throws Exception {
        var archive = McpMocPackage.build(export(), new McpMocPackage.Budgets(1024, 4096, 4), Map.of(), "source");
        var entryMethods = new LinkedHashMap<String, Integer>();
        var entryCrcs = new LinkedHashMap<String, Long>();
        var entrySizes = new LinkedHashMap<String, Long>();
        var entryCompressedSizes = new LinkedHashMap<String, Long>();
        var entryBytes = new LinkedHashMap<String, byte[]>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(archive.bytes()))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                byte[] content = zip.readAllBytes();
                entryMethods.put(entry.getName(), entry.getMethod());
                entryCrcs.put(entry.getName(), entry.getCrc());
                entrySizes.put(entry.getName(), entry.getSize());
                entryCompressedSizes.put(entry.getName(), entry.getCompressedSize());
                entryBytes.put(entry.getName(), content);
            }
        }
        for (var e : entryBytes.entrySet()) {
            String name = e.getKey();
            byte[] content = e.getValue();
            if (name.endsWith(".png")) {
                assertEquals(ZipEntry.STORED, entryMethods.get(name), name);
                assertEquals(content.length, entrySizes.get(name), name);
                assertEquals(content.length, entryCompressedSizes.get(name), name);
                var crc = new CRC32();
                crc.update(content);
                assertEquals(crc.getValue(), entryCrcs.get(name), name);
            } else {
                assertEquals(ZipEntry.DEFLATED, entryMethods.get(name), name);
            }
        }
        assertEquals(McpMocPackage.hash(archive.bytes()), archive.sha256());
    }

    @Test
    void nizimaSameScaleReusesMainEncodedTexturesWithoutSecondEncodePass() throws Exception {
        var raw = new LinkedHashMap<>(McpMocPackage.project(SETTINGS));
        raw.put("exportType", "NIZIMA");
        raw.put("nizimaModelName", "same_scale_avatar");
        raw.put("textureScale", 2);
        raw.put("nizimaPreviewTextureScale", 2);
        var nizimaSettings = McpMocPackage.settings(raw);

        byte[] cmo3Bytes = "CMO3-SAME-SCALE-PAYLOAD".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var sharedTextures = List.of(patternedTexture(4, 4, 11), patternedTexture(4, 2, 22));
        var bundle = new CubismMocExport.NizimaBundle(
                "same_scale_avatar",
                new ArrayList<>(sharedTextures),
                Optional.of(NATIVE_MODEL_JSON),
                "same_scale.cmo3",
                cmo3Bytes);
        var nizimaExport = new CubismMocExport(
                moc(),
                sharedTextures,
                nizimaSettings,
                Optional.empty(),
                Optional.of(NATIVE_MODEL_JSON),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(bundle));

        var encodeCount = new java.util.concurrent.atomic.AtomicInteger();
        var budgets = new McpMocPackage.Budgets(1024, 65536, 128);
        var state = new McpImageBindingDomainTest.Fixture().binding();
        var fidelity = RuntimeExportFidelityReport.lossless(CubismMocFormat.V5_03_00);
        var archive = McpMocPackage.buildNizimaArchive(
                nizimaExport,
                budgets,
                state,
                "source",
                MocVersion.V5_3,
                McpMocPackage.BundledAssets.empty(),
                fidelity,
                (tex, limit, allowStrips) -> {
                    encodeCount.incrementAndGet();
                    return tex.encodePng(allowStrips);
                });

        assertEquals(
                sharedTextures.size(),
                encodeCount.get(),
                "Texture encoder must run only once per page when main and preview share identical textures");

        var outer = unzip(archive.bytes());
        var exportZip = unzip(outer.get("export.zip"));
        var previewZip = unzip(outer.get("preview.zip"));
        assertArrayEquals(exportZip.get("textures/texture_00.png"), previewZip.get("textures/texture_00.png"));
        assertArrayEquals(exportZip.get("textures/texture_01.png"), previewZip.get("textures/texture_01.png"));
        assertEquals(McpMocPackage.hash(archive.bytes()), archive.sha256());

        // Determinism check against default build path.
        var defaultBuild = McpMocPackage.build(nizimaExport, budgets, state, "source", MocVersion.V5_3, null);
        assertArrayEquals(defaultBuild.bytes(), archive.bytes());
        assertEquals(defaultBuild.sha256(), archive.sha256());
    }

    private static CubismExportTexture patternedTexture(int width, int height, int seed) {
        int[] argb = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int idx = y * width + x;
                int alpha =
                        switch ((idx + seed) & 3) {
                            case 0 -> 0xFF;
                            case 1 -> 0x00;
                            case 2 -> 0x80;
                            default -> (x * 23 + y * 41 + seed * 17) & 0xFF;
                        };
                int r = (x * 31 + y * 7 + seed * 13) & 0xFF;
                int g = (x * 11 + y * 59 + seed * 29) & 0xFF;
                int b = (x * 47 + y * 19 + seed * 37) & 0xFF;
                argb[idx] = (alpha << 24) | (r << 16) | (g << 8) | b;
            }
        }
        return new CubismExportTexture(width, height, argb);
    }

    public static Map<String, byte[]> unzip(byte[] bytes) throws IOException {
        var result = new LinkedHashMap<String, byte[]>();
        try (var zip = new ZipInputStream(new ByteArrayInputStream(bytes))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                assertNull(result.put(entry.getName(), zip.readAllBytes()));
            }
        }
        return result;
    }
}
