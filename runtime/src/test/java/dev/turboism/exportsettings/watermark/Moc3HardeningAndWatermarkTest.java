package dev.turboism.exportsettings.watermark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.exportsettings.dialog.ExportSettingsVetoDiagnostic;
import dev.turboism.exportsettings.dialog.ExportSettingsVetoDialog;
import dev.turboism.exportsettings.dialog.RuntimeExportSettingsAuthority;
import dev.turboism.exportsettings.moc3.Moc3ArtMeshMerger;
import dev.turboism.exportsettings.moc3.Moc3Binary;
import dev.turboism.exportsettings.moc3.Moc3UvMaskUtils;
import dev.turboism.exportsettings.orchestration.ProtectedExportOrchestrator;
import dev.turboism.persistence.config.StoredDocument;
import dev.turboism.persistence.config.TypedConfigDocumentCodec;
import dev.turboism.runtime.json.RuntimeJson;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Focused contract tests for MOC3 binary hardening, draw-order-safe ArtMesh merging, lossless
 * 90-degree texture atlas scrambling, typed policy loading, and dual-channel forensic watermarking.
 */
public final class Moc3HardeningAndWatermarkTest {

    private static final ObjectMapper JSON = RuntimeJson.standard();
    private static final int SYNTHETIC_SECTION_SLOTS = 143;
    private static final int SYNTHETIC_COUNT_SLOTS = 32;
    private static final float CANVAS_PPU = 1000.0f;
    private static final float CANVAS_ORIGIN_X = 500.0f;
    private static final float CANVAS_ORIGIN_Y = 500.0f;
    private static final float CANVAS_WIDTH = 1000.0f;
    private static final float CANVAS_HEIGHT = 1000.0f;
    private static final int ATLAS_SIZE = 256;
    private static final int PNG_WATERMARK_SIZE = 128;

    @TempDir
    Path tempDir;

    @Test
    void hardensPartsInternalParamsGlueCdiAndSynchronizesSidecars() throws Exception {
        final SyntheticSpec spec = SyntheticSpec.standardForHardening();
        final Path stage = tempDir.resolve("stage-strip");
        Files.createDirectories(stage);
        final Path mocPath = stage.resolve("model.moc3");
        Files.write(mocPath, buildSyntheticMoc3(spec));

        final Path modelJson = stage.resolve("model.model3.json");
        Files.writeString(modelJson, """
                {
                  "Version": 3,
                  "FileReferences": {
                    "Moc": "model.moc3",
                    "Textures": ["texture_00.png"],
                    "Physics": "model.physics3.json",
                    "DisplayInfo": "model.cdi3.json",
                    "Pose": "model.pose3.json"
                  },
                  "Groups": [
                    {"Target": "Parameter", "Name": "EyeBlink", "Ids": ["ParamEyeLOpen"]}
                  ]
                }
                """);
        final Path physicsJson = stage.resolve("model.physics3.json");
        Files.writeString(physicsJson, """
                {
                  "Version": 3,
                  "PhysicsSettings": [
                    {
                      "Id": "PhysicsSetting1",
                      "Input": [
                        {"Source": {"Target": "Parameter", "Id": "ParamAngleX"}}
                      ],
                      "Output": [
                        {"Destination": {"Target": "Parameter", "Id": "ParamHairInternal"}},
                        {"Destination": {"Target": "Parameter", "Id": "ParamKeepAllowlist"}}
                      ]
                    }
                  ]
                }
                """);
        final Path cdiJson = stage.resolve("model.cdi3.json");
        Files.writeString(cdiJson, """
                {
                  "Version": 3,
                  "Parameters": [
                    {"Id": "ParamAngleX", "GroupId": "G1", "Name": "Angle X"},
                    {"Id": "ParamHairInternal", "GroupId": "G1", "Name": "Secret Hair Physics"},
                    {"Id": "ParamEyeLOpen", "GroupId": "G1", "Name": "Eye L"}
                  ],
                  "ParameterGroups": [{"Id": "G1", "GroupId": "", "Name": "Face"}],
                  "Parts": [{"Id": "PartRoot", "Name": "Root"}, {"Id": "PartPose", "Name": "PosePart"}]
                }
                """);
        final Path poseJson = stage.resolve("model.pose3.json");
        Files.writeString(poseJson, """
                {
                  "Type": "Live2D Pose",
                  "Groups": [[{"Id": "PartPose", "Link": []}]]
                }
                """);
        final Path texPath = stage.resolve("texture_00.png");
        writeColoredAtlas(texPath, ATLAS_SIZE, spec);

        final List<String> reported = List.of(
                mocPath.toString(),
                modelJson.toString(),
                physicsJson.toString(),
                cdiJson.toString(),
                poseJson.toString(),
                texPath.toString());

        final ProtectedExportHardeningPolicy stripPolicy = new ProtectedExportHardeningPolicy(
                true,
                true,
                ProtectedExportHardeningPolicy.CdiMode.STRIP,
                true,
                true,
                false,
                false,
                ProtectedExportHardeningPolicy.DeformerMode.STRICT_FLATTEN,
                128,
                true,
                "order:buyer-42",
                "secret-phrase",
                Set.of("PartKeepAllowlist"),
                Set.of("ParamKeepAllowlist"));

        final Set<String> expectedPartsWithHidden = new LinkedHashSet<>(spec.partIds);
        expectedPartsWithHidden.add("PartHiddenNotExported");
        final ProtectedExportHardener.HardenedOutcome outcome = ProtectedExportHardener.harden(
                stripPolicy,
                stage,
                reported,
                "model-seed",
                Set.copyOf(spec.meshIds),
                buildParamExpectations(spec.paramIds),
                Set.copyOf(expectedPartsWithHidden),
                Set.copyOf(spec.glueIds),
                false);
        assertEquals(Set.copyOf(Moc3Binary.parse(Files.readAllBytes(mocPath)).partIds()), outcome.expectedPartIds());

        final Moc3Binary hardened = Moc3Binary.parse(Files.readAllBytes(mocPath));
        // PartKeepAllowlist is preserved verbatim; PartFolder and PartPose are obfuscated.
        assertTrue(hardened.partIds().contains("PartKeepAllowlist"));
        assertFalse(hardened.partIds().contains("PartFolder"));
        assertFalse(hardened.partIds().contains("PartPose"));
        // Pure-folder child PartFolder was flattened to root (-1) while Pose-referenced PartPose kept its parent.
        final int[] partParents =
                hardened.readIntSection(Moc3Binary.SEC_PARTS_PARENT_PART_INDICES, hardened.partCount());
        assertEquals(-1, partParents[1], "pure folder part must flatten to root");
        // pose3.json received the synchronized obfuscated PartPose ID.
        final String poseAfter = Files.readString(poseJson);
        assertFalse(poseAfter.contains("PartPose"));
        assertTrue(poseAfter.contains(hardened.partIds().get(2)));

        // Internal physics-only parameter obfuscated and synced to physics3.json; external/allowlisted params
        // untouched.
        final String remappedHair = outcome.parameterIdRemap().get("ParamHairInternal");
        assertTrue(remappedHair != null && remappedHair.startsWith("P_"));
        assertFalse(outcome.parameterIdRemap().containsKey("ParamAngleX"));
        assertFalse(outcome.parameterIdRemap().containsKey("ParamEyeLOpen"));
        assertFalse(outcome.parameterIdRemap().containsKey("ParamKeepAllowlist"));
        assertTrue(hardened.parameterIds().contains(remappedHair));
        assertTrue(hardened.parameterIds().contains("ParamAngleX"));
        assertTrue(hardened.parameterIds().contains("ParamKeepAllowlist"));
        final String physAfter = Files.readString(physicsJson);
        assertTrue(physAfter.contains(remappedHair));
        assertFalse(physAfter.contains("ParamHairInternal"));

        // Glue ID obfuscated.
        assertFalse(hardened.glueIds().contains("Glue_Original"));
        assertTrue(hardened.glueIds().get(0).startsWith("Glue_"));

        // STRIP mode removed cdi3.json and removed DisplayInfo from model3.json.
        assertFalse(Files.exists(cdiJson));
        final JsonNode modelNode = JSON.readTree(Files.readString(modelJson));
        assertFalse(modelNode.get("FileReferences").has("DisplayInfo"));
        assertEquals("stripped", outcome.summary().cdiDisposition());

        // FILTER_EXTERNAL keeps only non-obfuscated tracking parameters and strips Parts/ParameterGroups.
        final Path filterStage = tempDir.resolve("stage-filter");
        Files.createDirectories(filterStage);
        final Path filterMoc = filterStage.resolve("model.moc3");
        Files.write(filterMoc, buildSyntheticMoc3(spec));
        final Path filterCdi = filterStage.resolve("model.cdi3.json");
        Files.writeString(filterCdi, Files.readString(cdiJson.resolveSibling("model.model3.json")));
        Files.writeString(filterCdi, """
                {
                  "Version": 3,
                  "Parameters": [
                    {"Id": "ParamAngleX", "GroupId": "G1", "Name": "Angle X"},
                    {"Id": "ParamHairInternal", "GroupId": "G1", "Name": "Secret Hair Physics"}
                  ],
                  "ParameterGroups": [{"Id": "G1", "GroupId": "", "Name": "Face"}],
                  "Parts": [{"Id": "PartRoot", "Name": "Root"}]
                }
                """);
        final Path filterPhys = filterStage.resolve("model.physics3.json");
        Files.writeString(filterPhys, """
                {
                  "Version": 3,
                  "PhysicsSettings": [
                    {"Id": "PhysicsSetting1", "Input": [], "Output": [{"Destination": {"Target": "Parameter", "Id": "ParamHairInternal"}}]}
                  ]
                }
                """);
        final ProtectedExportHardeningPolicy filterPolicy = new ProtectedExportHardeningPolicy(
                false,
                false,
                ProtectedExportHardeningPolicy.CdiMode.FILTER_EXTERNAL,
                true,
                false,
                false,
                false,
                ProtectedExportHardeningPolicy.DeformerMode.STRICT_FLATTEN,
                128,
                false,
                "",
                "",
                Set.of(),
                Set.of());
        final ProtectedExportHardener.HardenedOutcome filterOut = ProtectedExportHardener.harden(
                filterPolicy,
                filterStage,
                List.of(filterMoc.toString(), filterCdi.toString(), filterPhys.toString()),
                "seed-filter",
                Set.copyOf(spec.meshIds),
                buildParamExpectations(spec.paramIds),
                Set.copyOf(spec.partIds),
                Set.copyOf(spec.glueIds),
                false);
        assertEquals("filtered", filterOut.summary().cdiDisposition());
        final JsonNode filteredCdi = JSON.readTree(Files.readString(filterCdi));
        assertEquals(1, filteredCdi.get("Parameters").size());
        assertEquals(
                "ParamAngleX", filteredCdi.get("Parameters").get(0).get("Id").asText());
        assertEquals(0, filteredCdi.get("Parts").size());
        assertEquals(0, filteredCdi.get("ParameterGroups").size());
    }

    @Test
    void mergesAdjacentCompatibleArtMeshesPreservingDrawOrderAndBlendShapeKeyforms() {
        // 5 ArtMeshes in draw order [0, 1, 2, 3, 4]:
        //   0 & 1: compatible static draw order -> MUST merge into 1 drawable!
        //   2: Glue-pinned barrier -> MUST NOT merge!
        //   3: BlendShape-pinned -> MUST NOT merge and its trailing BlendShape keyforms must survive + remap!
        //   4: compatible with nothing adjacent -> stays single!
        final SyntheticSpec spec = SyntheticSpec.forMergeTest();
        final Moc3Binary orig = Moc3Binary.parse(buildSyntheticMoc3(spec));

        final Moc3ArtMeshMerger.MergeResult result = Moc3ArtMeshMerger.merge(orig);
        assertTrue(result.merged());
        assertEquals(5, result.originalArtMeshCount());
        assertEquals(4, result.mergedArtMeshCount());

        final Moc3Binary merged = Moc3Binary.parse(result.mocBytes());
        assertEquals(4, merged.artMeshCount());
        // Provenance for merged head mesh0 lists both mesh0 and mesh1 with exact float offsets.
        final List<Moc3ArtMeshMerger.MergedSlice> mergedSlices =
                result.provenanceByDrawableId().get("Mesh_0");
        assertEquals(2, mergedSlices.size());
        assertEquals("Mesh_0", mergedSlices.get(0).originalDrawableId());
        assertEquals(0, mergedSlices.get(0).vertexFloatOffset());
        assertEquals("Mesh_1", mergedSlices.get(1).originalDrawableId());
        assertEquals(8, mergedSlices.get(1).vertexFloatOffset());

        // Glue target remapped from old mesh index 2 -> new mesh index 1.
        final int[] glueA = merged.readIntSection(Moc3Binary.SEC_GLUE_ART_MESH_A, 1);
        final int[] glueB = merged.readIntSection(Moc3Binary.SEC_GLUE_ART_MESH_B, 1);
        assertEquals(1, glueA[0]);
        assertEquals(1, glueB[0]);

        // BlendShapeArtMesh target remapped from old index 3 -> new index 2, and its 2 trailing keyforms survived!
        final int[] bsTargets = merged.readIntSection(Moc3Binary.SEC_BLEND_SHAPE_ART_MESH_TARGETS, 1);
        assertEquals(2, bsTargets[0]);
        final int[] bsKfBegins = merged.readIntSection(Moc3Binary.SEC_BLEND_SHAPE_KEYFORM_BINDINGS_KEYFORM_BEGIN, 1);
        assertEquals(4, bsKfBegins[0], "4 regular keyforms precede the 2 trailing BlendShape keyforms");
        assertEquals(6, merged.artMeshKeyformCount(), "4 regular + 2 BlendShape keyforms");

        // Verify BlendShape keyform position floats survived intact.
        final int[] kfPosBegins = merged.readIntSection(Moc3Binary.SEC_ART_MESH_KEYFORMS_POS_BEGIN_INDICES, 6);
        final float[] positions =
                merged.readFloatSection(Moc3Binary.SEC_KEYFORM_POSITIONS, merged.keyformPositionFloatCount());
        assertEquals(0.42f, positions[kfPosBegins[4]], 1e-6f);
        assertEquals(-0.37f, positions[kfPosBegins[5]], 1e-6f);
    }

    @Test
    void scramblesTextureAtlasWithExactTrianglePixelFidelity() throws Exception {
        final SyntheticSpec spec = SyntheticSpec.standardForHardening();
        final Path pngPath = tempDir.resolve("texture_00.png");
        writeColoredAtlas(pngPath, ATLAS_SIZE, spec);
        final BufferedImage beforeImg = ImageIO.read(pngPath.toFile());

        final Moc3Binary moc = Moc3Binary.parse(buildSyntheticMoc3(spec));
        final float[] beforeUvs = moc.readFloatSection(Moc3Binary.SEC_UVS, moc.uvFloatCount());
        final int[] uvBegins = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_UV_BEGIN_INDICES, moc.artMeshCount());
        final int[] idxBegins =
                moc.readIntSection(Moc3Binary.SEC_ART_MESHES_POS_INDEX_BEGIN_INDICES, moc.artMeshCount());
        final int[] idxCounts = moc.readIntSection(Moc3Binary.SEC_ART_MESHES_POS_INDEX_COUNTS, moc.artMeshCount());
        final int[] indices = moc.readUnsignedShortSection(Moc3Binary.SEC_VERTEX_INDICES, moc.vertexIndexCount());

        final ProtectedExportAtlasScrambler.ScrambleResult res =
                ProtectedExportAtlasScrambler.scramble(moc, List.of(pngPath), "scramble-seed-1");
        assertEquals(1, res.pagesScrambled());
        assertEquals(spec.meshIds.size(), res.islandsRepacked());

        final BufferedImage afterImg = ImageIO.read(pngPath.toFile());
        final float[] afterUvs = moc.readFloatSection(Moc3Binary.SEC_UVS, moc.uvFloatCount());
        assertFalse(Arrays.equals(beforeUvs, afterUvs), "scrambled UVs must differ from original layout");

        // Every triangle centroid must sample the exact same RGBA pixel after 90-degree rotated repacking.
        for (int m = 0; m < moc.artMeshCount(); m++) {
            final int ub = uvBegins[m];
            final int ib = idxBegins[m];
            final int ic = idxCounts[m];
            for (int t = 0; t + 2 < ic; t += 3) {
                final int v0 = indices[ib + t];
                final int v1 = indices[ib + t + 1];
                final int v2 = indices[ib + t + 2];
                final float bu = 0.25f * beforeUvs[ub + v0 * 2]
                        + 0.35f * beforeUvs[ub + v1 * 2]
                        + 0.40f * beforeUvs[ub + v2 * 2];
                final float bv = 0.25f * beforeUvs[ub + v0 * 2 + 1]
                        + 0.35f * beforeUvs[ub + v1 * 2 + 1]
                        + 0.40f * beforeUvs[ub + v2 * 2 + 1];
                final float au =
                        0.25f * afterUvs[ub + v0 * 2] + 0.35f * afterUvs[ub + v1 * 2] + 0.40f * afterUvs[ub + v2 * 2];
                final float av = 0.25f * afterUvs[ub + v0 * 2 + 1]
                        + 0.35f * afterUvs[ub + v1 * 2 + 1]
                        + 0.40f * afterUvs[ub + v2 * 2 + 1];
                final int bx = (int) Math.floor(bu * beforeImg.getWidth());
                final int by = (int) Math.floor(bv * beforeImg.getHeight());
                final int ax = (int) Math.floor(au * afterImg.getWidth());
                final int ay = (int) Math.floor(av * afterImg.getHeight());
                assertEquals(beforeImg.getRGB(bx, by), afterImg.getRGB(ax, ay), "pixel mismatch on mesh " + m);
            }
        }
    }

    @Test
    void embedsAndRecoversDualChannelWatermarkAcrossCmo3RoundTripAndAttacks() throws Exception {
        final byte[] cleanMocBytes = buildDenseGeometryMoc3(6, 120);
        assertFalse(
                ProtectedExportWatermark.extractFromMoc3(cleanMocBytes).detected(),
                "unwatermarked moc3 must never trigger false positive");

        final String payload = "buyer:alice-2026";
        final String secret = "studio-secret";
        final byte[] frame =
                ProtectedExportWatermark.buildFrame(payload, secret, ProtectedExportWatermark.FLAG_RECIPIENT);

        final Moc3Binary moc = Moc3Binary.parse(cleanMocBytes);
        final float[] beforePos =
                moc.readFloatSection(Moc3Binary.SEC_KEYFORM_POSITIONS, moc.keyformPositionFloatCount());
        final ProtectedExportWatermark.GeometricEmbedStats geoStats = ProtectedExportWatermark.embedInMoc3(moc, frame);
        assertEquals(ProtectedExportWatermark.FRAME_BITS, geoStats.coveredBits());

        // Maximum vertex displacement must stay strictly below the 1e-3 px behavior-oracle tolerance.
        final float[] afterPos =
                moc.readFloatSection(Moc3Binary.SEC_KEYFORM_POSITIONS, moc.keyformPositionFloatCount());
        float maxDeltaPx = 0f;
        for (int i = 0; i < beforePos.length; i++) {
            maxDeltaPx = Math.max(maxDeltaPx, Math.abs(afterPos[i] - beforePos[i]) * CANVAS_PPU);
        }
        assertTrue(maxDeltaPx < 1e-3f, "max watermark displacement exceeded 1e-3 px: " + maxDeltaPx);

        final byte[] watermarkedMoc = moc.toBytes();
        final ProtectedExportWatermark.ExtractionResult direct =
                ProtectedExportWatermark.extractFromMoc3(watermarkedMoc);
        assertTrue(direct.detected());
        assertTrue(direct.matches(payload, secret, ProtectedExportWatermark.FLAG_RECIPIENT));
        assertFalse(direct.matches(payload, "wrong-secret", ProtectedExportWatermark.FLAG_RECIPIENT));

        // Simulate moc3 -> float32 canvas pixel (.cmo3) -> moc3 round-trip + vertex shuffle + 35% mesh deletion.
        final byte[] attacked = simulateCmo3RoundTripShuffleAndDelete(watermarkedMoc);
        final ProtectedExportWatermark.ExtractionResult survived = ProtectedExportWatermark.extractFromMoc3(attacked);
        assertTrue(
                survived.detected(), "watermark must survive cmo3 round-trip, shuffle, and 35% deletion: " + survived);
        assertTrue(survived.matches(payload, secret, ProtectedExportWatermark.FLAG_RECIPIENT));

        // Channel 2: PNG tiled Blue-LSB watermark preserves alpha identically and survives 50% crop.
        final Path pngPath = tempDir.resolve("wm.png");
        final BufferedImage cleanImg =
                new BufferedImage(PNG_WATERMARK_SIZE, PNG_WATERMARK_SIZE, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < PNG_WATERMARK_SIZE; y++) {
            for (int x = 0; x < PNG_WATERMARK_SIZE; x++) {
                final int alpha = (x < 16 && y < 16) ? 128 : 255;
                cleanImg.setRGB(x, y, (alpha << 24) | ((x * 2) << 16) | ((y * 2) << 8) | ((x + y) & 0xFF));
            }
        }
        ImageIO.write(cleanImg, "png", pngPath.toFile());
        assertFalse(ProtectedExportWatermark.extractFromPng(pngPath).detected());

        final ProtectedExportWatermark.TextureEmbedStats texStats = ProtectedExportWatermark.embedInPng(pngPath, frame);
        assertEquals(ProtectedExportWatermark.FRAME_BITS, texStats.coveredBits());

        final BufferedImage wmImg = ImageIO.read(pngPath.toFile());
        for (int y = 0; y < PNG_WATERMARK_SIZE; y++) {
            for (int x = 0; x < PNG_WATERMARK_SIZE; x++) {
                final int c0 = cleanImg.getRGB(x, y);
                final int c1 = wmImg.getRGB(x, y);
                assertEquals((c0 >>> 24) & 0xFF, (c1 >>> 24) & 0xFF, "alpha must be untouched");
                assertEquals((c0 >>> 16) & 0xFF, (c1 >>> 16) & 0xFF, "red must be untouched");
                assertEquals((c0 >>> 8) & 0xFF, (c1 >>> 8) & 0xFF, "green must be untouched");
                assertTrue(Math.abs((c0 & 0xFF) - (c1 & 0xFF)) <= 1, "blue channel shifts by at most 1 LSB");
            }
        }
        final ProtectedExportWatermark.ExtractionResult pngDirect = ProtectedExportWatermark.extractFromPng(pngPath);
        assertTrue(pngDirect.detected());
        assertTrue(pngDirect.matches(payload, secret, ProtectedExportWatermark.FLAG_RECIPIENT));

        // 50% crop starting at a tile-aligned offset (32, 32) preserves full 96-bit watermark recovery.
        final Path croppedPath = tempDir.resolve("wm_cropped.png");
        ImageIO.write(wmImg.getSubimage(32, 32, 64, 64), "png", croppedPath.toFile());
        final ProtectedExportWatermark.ExtractionResult croppedRes =
                ProtectedExportWatermark.extractFromPng(croppedPath);
        assertTrue(croppedRes.detected(), "PNG watermark must survive cropping: " + croppedRes);
        assertTrue(croppedRes.matches(payload, secret, ProtectedExportWatermark.FLAG_RECIPIENT));
    }

    @Test
    void loadsTypedHardeningPolicyFromPluginConfigAndDefaultsSafely() throws Exception {
        final Path missingDir = tempDir.resolve("absent-config-dir");
        assertEquals(
                ProtectedExportHardeningPolicy.DEFAULTS,
                ProtectedExportHardeningPolicy.loadFromPluginConfig(missingDir));

        final Path pluginConfigDir = tempDir.resolve("plugin-config");
        final Path cfgPath = pluginConfigDir.resolve(ProtectedExportHardeningPolicy.CONFIG_RELATIVE_PATH);
        Files.createDirectories(cfgPath.getParent());
        final Map<String, String> values = new LinkedHashMap<>();
        values.put("obfuscate-parts", "false");
        values.put("flatten-part-hierarchy", "true");
        values.put("cdi-mode", "FILTER_EXTERNAL");
        values.put("obfuscate-internal-parameters", "false");
        values.put("obfuscate-glue-ids", "true");
        values.put("merge-art-meshes", "false");
        values.put("scramble-texture-atlas", "true");
        values.put("deformer-mode", "HYBRID_OBFUSCATE");
        values.put("max-keyforms-per-mesh", "256");
        values.put("watermark-enabled", "true");
        values.put("watermark-payload", "%author%-%time%");
        values.put("watermark-secret", "s3cr3t");
        values.put("watermark-author", "StudioA");
        values.put("watermark-recipient", "Buyer42");
        values.put("watermark-note", "beta");
        values.put("watermark-prompt-on-export", "true");
        values.put("visible-watermark-enabled", "true");
        values.put("visible-watermark-text", "DO NOT STEAL %author%");
        values.put("visible-watermark-color", "2255ee");
        values.put("visible-watermark-opacity", "65");
        values.put("preserve-part-ids", "PartHead, PartFace");
        values.put("preserve-parameter-ids", "ParamCustom1;ParamCustom2");
        Files.writeString(
                cfgPath, TypedConfigDocumentCodec.encode(new StoredDocument(1, 0L, values)), StandardCharsets.UTF_8);

        final ProtectedExportHardeningPolicy loaded =
                ProtectedExportHardeningPolicy.loadFromPluginConfig(pluginConfigDir);
        assertFalse(loaded.obfuscateParts());
        assertTrue(loaded.flattenPartHierarchy());
        assertEquals(ProtectedExportHardeningPolicy.CdiMode.FILTER_EXTERNAL, loaded.cdiMode());
        assertFalse(loaded.obfuscateInternalParameters());
        assertTrue(loaded.obfuscateGlueIds());
        assertFalse(loaded.mergeArtMeshes());
        assertTrue(loaded.scrambleTextureAtlas());
        assertEquals(ProtectedExportHardeningPolicy.DeformerMode.HYBRID_OBFUSCATE, loaded.deformerMode());
        assertEquals(256, loaded.maxKeyformsPerMesh());
        assertTrue(loaded.watermarkEnabled());
        assertEquals("%author%-%time%", loaded.watermarkPayload());
        assertEquals("s3cr3t", loaded.watermarkSecret());
        assertEquals("StudioA", loaded.watermarkAuthor());
        assertEquals("Buyer42", loaded.watermarkRecipient());
        assertEquals("beta", loaded.watermarkNote());
        assertTrue(loaded.watermarkPromptOnExport());
        assertTrue(loaded.visibleWatermarkEnabled());
        assertEquals("DO NOT STEAL %author%", loaded.visibleWatermarkText());
        assertEquals("#2255EE", loaded.visibleWatermarkColor());
        assertEquals(65, loaded.visibleWatermarkOpacity());
        assertEquals(Set.of("PartHead", "PartFace"), loaded.preservePartIds());
        assertEquals(Set.of("ParamCustom1", "ParamCustom2"), loaded.preserveParameterIds());
        assertEquals(
                ProtectedExportWatermarkTemplate.DEFAULT_TEMPLATE,
                ProtectedExportHardeningPolicy.DEFAULTS.watermarkPayload());
        assertFalse(ProtectedExportHardeningPolicy.DEFAULTS.watermarkEnabled());
        assertFalse(ProtectedExportHardeningPolicy.DEFAULTS.watermarkPromptOnExport());
        assertEquals(
                ProtectedExportHardeningPolicy.DeformerMode.HYBRID_OBFUSCATE,
                ProtectedExportHardeningPolicy.DEFAULTS.deformerMode());
        assertFalse(ProtectedExportHardeningPolicy.DEFAULTS.visibleWatermarkEnabled());
        assertEquals(
                ProtectedExportHardeningPolicy.DEFAULT_VISIBLE_WATERMARK_COLOR,
                ProtectedExportHardeningPolicy.DEFAULTS.visibleWatermarkColor());
        assertEquals(
                ProtectedExportHardeningPolicy.DEFAULT_VISIBLE_WATERMARK_OPACITY,
                ProtectedExportHardeningPolicy.DEFAULTS.visibleWatermarkOpacity());

        // Malformed config falls back safely to DEFAULTS.
        final Path brokenDir = tempDir.resolve("broken-config");
        final Path brokenFile = brokenDir.resolve(ProtectedExportHardeningPolicy.CONFIG_RELATIVE_PATH);
        Files.createDirectories(brokenFile.getParent());
        Files.writeString(brokenFile, "not a valid typed config file", StandardCharsets.UTF_8);
        assertEquals(
                ProtectedExportHardeningPolicy.DEFAULTS,
                ProtectedExportHardeningPolicy.loadFromPluginConfig(brokenDir));
    }

    @Test
    void resolvesWatermarkTemplatesAndPersistsSecretFreeLedger() throws Exception {
        final Instant exportedAt = Instant.parse("2026-12-09T04:15:30Z");
        final ProtectedExportWatermarkTemplate.Context baseCtx =
                new ProtectedExportWatermarkTemplate.Context(exportedAt, "guid-1234", "HeroModel", "", "", "");

        // Default/blank template resolves to UTC timestamp + model GUID with authorship flag.
        final ProtectedExportWatermarkTemplate.ResolvedPayload defaultRes =
                ProtectedExportWatermarkTemplate.resolve("", baseCtx);
        assertEquals("2026-12-09T04:15:30Z-guid-1234", defaultRes.resolvedText());
        assertEquals(ProtectedExportWatermark.FLAG_AUTHORSHIP, defaultRes.flags());

        // Structured fields append deterministically when unreferenced, without duplicating referenced ones.
        final ProtectedExportWatermarkTemplate.Context richCtx = new ProtectedExportWatermarkTemplate.Context(
                exportedAt, "guid-1234", "HeroModel", "StudioA", "Order#99", "vip");
        final ProtectedExportWatermarkTemplate.ResolvedPayload appended =
                ProtectedExportWatermarkTemplate.resolve("%time%-%guid%", richCtx);
        assertEquals(
                "2026-12-09T04:15:30Z-guid-1234|author=StudioA|recipient=Order#99|note=vip", appended.resolvedText());
        assertEquals(ProtectedExportWatermark.FLAG_RECIPIENT, appended.flags());

        final ProtectedExportWatermarkTemplate.ResolvedPayload custom =
                ProtectedExportWatermarkTemplate.resolve("%author%-%time%-%model%", richCtx);
        assertEquals("StudioA-2026-12-09T04:15:30Z-HeroModel|recipient=Order#99|note=vip", custom.resolvedText());
        assertEquals(ProtectedExportWatermark.FLAG_RECIPIENT, custom.flags());

        // Legacy static literal payload resolves unchanged.
        final ProtectedExportWatermarkTemplate.ResolvedPayload literal =
                ProtectedExportWatermarkTemplate.resolve("order:buyer-42", baseCtx);
        assertEquals("order:buyer-42", literal.resolvedText());
        assertEquals(ProtectedExportWatermark.FLAG_RECIPIENT, literal.flags());

        // Ledger append & lookup stays strictly secret-free on disk.
        final String secret = "never-persist-this-secret";
        final String tagHex = ProtectedExportWatermark.computeTagHex(custom.resolvedText(), secret);
        final Path dataDir = tempDir.resolve("plugin-data");
        ProtectedExportWatermarkLedger.append(
                dataDir,
                new ProtectedExportWatermarkLedger.Entry(
                        tagHex,
                        custom.flags(),
                        custom.exportedAtIso(),
                        richCtx.modelName(),
                        richCtx.modelGuid(),
                        richCtx.author(),
                        richCtx.recipient(),
                        richCtx.note(),
                        custom.template(),
                        custom.resolvedText()));
        final List<ProtectedExportWatermarkLedger.Entry> found =
                ProtectedExportWatermarkLedger.findByTag(dataDir, tagHex);
        assertEquals(1, found.size());
        assertEquals("StudioA", found.get(0).author());
        assertEquals("Order#99", found.get(0).recipient());
        assertEquals(custom.resolvedText(), found.get(0).resolvedPayload());
        final String rawLedger = Files.readString(
                dataDir.resolve(ProtectedExportWatermarkLedger.LEDGER_FILE_NAME), StandardCharsets.UTF_8);
        assertFalse(rawLedger.contains(secret), "watermark secret must never be written to the ledger");
    }

    @Test
    void visibleTextureGutterWatermarkFillsEmptyGapsWithoutTouchingArtMeshesOrInvisibleWatermark() throws Exception {
        final int atlasSize = 512;
        final SyntheticSpec spec = new SyntheticSpec(
                List.of("PartRoot"),
                new int[] {-1},
                List.of("Mesh_Left", "Mesh_Right"),
                new int[] {0, 0},
                List.of("ParamAngleX"),
                List.of(),
                new int[0],
                new int[0],
                false,
                new float[][] {
                    // Left island with transparent interior corners so UV-triangle masking is exercised directly.
                    {0.05f, 0.05f, 0.30f, 0.35f},
                    {0.50f, 0.05f, 0.75f, 0.35f}
                },
                null,
                null);
        final Path stage = tempDir.resolve("stage-visible-wm");
        Files.createDirectories(stage);
        final Path mocPath = stage.resolve("model.moc3");
        Files.write(mocPath, buildSyntheticMoc3(spec));
        final Path modelJson = stage.resolve("model.model3.json");
        Files.writeString(modelJson, """
                {
                  "Version": 3,
                  "FileReferences": {
                    "Moc": "model.moc3",
                    "Textures": ["texture_00.png"]
                  }
                }
                """);
        final Path texPath = stage.resolve("texture_00.png");
        // Leave half of Mesh_Left transparent inside its UV rectangle to verify triangles themselves stay protected.
        final BufferedImage initialAtlas = new BufferedImage(atlasSize, atlasSize, BufferedImage.TYPE_INT_ARGB);
        for (int y = (int) (0.05f * atlasSize); y < (int) (0.20f * atlasSize); y++) {
            for (int x = (int) (0.05f * atlasSize); x < (int) (0.30f * atlasSize); x++) {
                initialAtlas.setRGB(x, y, 0xFF30A040);
            }
        }
        for (int y = (int) (0.05f * atlasSize); y < (int) (0.35f * atlasSize); y++) {
            for (int x = (int) (0.50f * atlasSize); x < (int) (0.75f * atlasSize); x++) {
                initialAtlas.setRGB(x, y, 0xFF40B060);
            }
        }
        ImageIO.write(initialAtlas, "png", texPath.toFile());

        final Instant exportedAt = Instant.parse("2026-12-10T02:30:00Z");
        final ProtectedExportWatermarkTemplate.Context ctx = new ProtectedExportWatermarkTemplate.Context(
                exportedAt, "guid-vis", "DemoModel", "StudioX", "Buyer7", "note");
        assertEquals(
                "DO NOT STEAL StudioX",
                ProtectedExportWatermarkTemplate.expandPlaceholdersOnly(
                        "DO NOT STEAL %author%", ctx, ProtectedExportVisibleWatermark.DEFAULT_TEXT));

        final ProtectedExportHardeningPolicy policy = new ProtectedExportHardeningPolicy(
                false,
                false,
                ProtectedExportHardeningPolicy.CdiMode.KEEP,
                false,
                false,
                false,
                false,
                ProtectedExportHardeningPolicy.DeformerMode.STRICT_FLATTEN,
                ProtectedExportHardeningPolicy.DEFAULT_MAX_KEYFORMS_PER_MESH,
                true,
                "%time%-%guid%",
                "sec-key",
                "StudioX",
                "Buyer7",
                "note",
                false,
                true,
                "PROTECTED %author%",
                "#2255EE",
                70,
                Set.of(),
                Set.of());

        final ProtectedExportHardener.HardenedOutcome outcome = ProtectedExportHardener.harden(
                policy,
                stage,
                List.of(mocPath.toString(), modelJson.toString(), texPath.toString()),
                "guid-vis",
                Set.copyOf(spec.meshIds),
                buildParamExpectations(spec.paramIds),
                Set.copyOf(spec.partIds),
                Set.of(),
                false,
                exportedAt,
                "DemoModel");

        assertEquals(1, outcome.summary().visibleWatermarkPages());
        assertTrue(outcome.summary().visibleWatermarkPlacements() > 0, "expected visible watermark stamps");
        assertTrue(outcome.verifyTextureWatermark(), "invisible PNG watermark must remain intact after visible stamps");

        final BufferedImage result = ImageIO.read(texPath.toFile());
        final int[] resultPixels = result.getRGB(0, 0, atlasSize, atlasSize, null, 0, atlasSize);
        final int expectedMaxAlpha = Math.round(70 * 255f / 100f);

        // Verify zero pixels were written inside either ArtMesh UV rectangle (including transparent triangle areas)
        // and inside a strict safety margin around them.
        final int safeMargin = ProtectedExportVisibleWatermark.SAFE_MARGIN_PX;
        for (float[] rect : spec.meshUvRects) {
            final int x0 = Math.max(0, (int) Math.floor(rect[0] * atlasSize) - (safeMargin - 1));
            final int y0 = Math.max(0, (int) Math.floor(rect[1] * atlasSize) - (safeMargin - 1));
            final int x1 = Math.min(atlasSize - 1, (int) Math.ceil(rect[2] * atlasSize) + (safeMargin - 1));
            final int y1 = Math.min(atlasSize - 1, (int) Math.ceil(rect[3] * atlasSize) + (safeMargin - 1));
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    final int beforeAlpha = (initialAtlas.getRGB(x, y) >>> 24) & 0xFF;
                    if (beforeAlpha == 0) {
                        assertEquals(
                                0,
                                (resultPixels[y * atlasSize + x] >>> 24) & 0xFF,
                                "transparent pixel inside ArtMesh or safety margin must stay untouched at (" + x + ","
                                        + y + ")");
                    }
                }
            }
        }

        // Verify visible stamps exist in the empty bottom half with configured #2255EE hue and bounded opacity.
        int stampedPixels = 0;
        int maxObservedAlpha = 0;
        for (int y = atlasSize / 2; y < atlasSize; y++) {
            for (int x = 0; x < atlasSize; x++) {
                final int argb = resultPixels[y * atlasSize + x];
                final int a = (argb >>> 24) & 0xFF;
                if (a > 0) {
                    stampedPixels++;
                    maxObservedAlpha = Math.max(maxObservedAlpha, a);
                    final int r = (argb >>> 16) & 0xFF;
                    final int g = (argb >>> 8) & 0xFF;
                    final int b = argb & 0xFF;
                    assertEquals(0x22, r, "stamped red channel must match #2255EE");
                    assertEquals(0x55, g, "stamped green channel must match #2255EE");
                    // Invisible LSB watermark may flip only the lowest bit of the blue channel.
                    assertTrue(Math.abs(b - 0xEE) <= 1, "stamped blue channel must match #2255EE within LSB");
                }
            }
        }
        assertTrue(stampedPixels > 200, "expected substantial visible watermark coverage in open gutter");
        assertTrue(maxObservedAlpha <= expectedMaxAlpha + 1, "opacity must respect configured 70% cap");

        // Invisible PNG forensic watermark must still decode cleanly with exact tag match.
        final ProtectedExportWatermark.ExtractionResult pngInspection =
                ProtectedExportWatermark.extractFromPng(texPath);
        assertTrue(pngInspection.detected(), "invisible PNG watermark must decode alongside visible watermark");
        assertEquals(outcome.expectedWatermarkTagHex(), pngInspection.tagHex());

        // Fallback texture discovery stamps staged .png files even when .model3.json is omitted.
        final Path stageNoModelJson = tempDir.resolve("stage-visible-no-model-json");
        Files.createDirectories(stageNoModelJson);
        final Path mocNoJson = stageNoModelJson.resolve("model.moc3");
        final Path texNoJson = stageNoModelJson.resolve("texture_00.png");
        Files.write(mocNoJson, buildSyntheticMoc3(spec));
        ImageIO.write(initialAtlas, "png", texNoJson.toFile());
        final ProtectedExportHardener.HardenedOutcome noJsonOutcome = ProtectedExportHardener.harden(
                policy,
                stageNoModelJson,
                List.of(mocNoJson.toString(), texNoJson.toString()),
                "guid-vis",
                Set.copyOf(spec.meshIds),
                buildParamExpectations(spec.paramIds),
                Set.copyOf(spec.partIds),
                Set.of(),
                false,
                exportedAt,
                "DemoModel");
        assertEquals(1, noJsonOutcome.summary().visibleWatermarkPages());
        assertTrue(noJsonOutcome.summary().visibleWatermarkPlacements() > 0);
    }

    @Test
    void formatsLocalizedActionableVetoGuidanceAcrossLocales() {
        final ExportSettingsVetoDiagnostic extInterp = new ExportSettingsVetoDiagnostic(
                ProtectedExportOrchestrator.PREFLIGHT_FAILED_KEY, "extended-interpolation");
        final String zh = ExportSettingsVetoDialog.formatMessage(extInterp, java.util.Locale.SIMPLIFIED_CHINESE);
        assertTrue(zh.contains("扩展插值"), "Chinese veto must explain extended interpolation: " + zh);
        assertTrue(zh.contains("混合回退"), "Chinese veto must tell user to switch to Hybrid fallback: " + zh);
        assertTrue(zh.contains("protected-export.preflight-failed"), "must retain diagnostic code");

        final String en = ExportSettingsVetoDialog.formatMessage(extInterp, java.util.Locale.ENGLISH);
        assertTrue(en.contains("Extended Interpolation"));
        assertTrue(en.contains("Hybrid fallback"));

        final String staleZh = ExportSettingsVetoDialog.formatMessage(
                new ExportSettingsVetoDiagnostic(RuntimeExportSettingsAuthority.STALE_PLUGIN_KEY, null),
                java.util.Locale.SIMPLIFIED_CHINESE);
        assertTrue(staleZh.contains("重新打开导出设置窗口"), "stale plugin hint must instruct user to reopen dialog");
    }

    @Test
    void inMemoryHardeningMatchesDiskPipelinePixelForPixelWithSinglePngWritePerPage() throws Exception {
        final SyntheticSpec spec = SyntheticSpec.standardForHardening();
        final int atlasSize = 256;
        final BufferedImage initialAtlas0 = new BufferedImage(atlasSize, atlasSize, BufferedImage.TYPE_INT_ARGB);
        final BufferedImage initialAtlas1 = new BufferedImage(atlasSize, atlasSize, BufferedImage.TYPE_INT_ARGB);
        for (int i = 0; i < spec.meshUvRects.length; i++) {
            final float[] rect = spec.meshUvRects[i];
            final int x0 = (int) Math.floor(rect[0] * atlasSize);
            final int y0 = (int) Math.floor(rect[1] * atlasSize);
            final int x1 = (int) Math.ceil(rect[2] * atlasSize);
            final int y1 = (int) Math.ceil(rect[3] * atlasSize);
            for (int y = y0; y < y1; y++) {
                for (int x = x0; x < x1; x++) {
                    final int argb = (0xFF << 24)
                            | (((40 + i * 60 + x) & 0xFF) << 16)
                            | (((30 + y) & 0xFF) << 8)
                            | ((x ^ y) & 0xFF);
                    initialAtlas0.setRGB(x, y, argb);
                    initialAtlas1.setRGB(x, y, argb ^ 0x00112233);
                }
            }
        }
        final int[] rawPage0 = initialAtlas0.getRGB(0, 0, atlasSize, atlasSize, null, 0, atlasSize);
        final int[] rawPage1 = initialAtlas1.getRGB(0, 0, atlasSize, atlasSize, null, 0, atlasSize);
        final byte[] rawMoc = buildSyntheticMoc3(spec);
        final String modelJsonContent = """
                {
                  "Version": 3,
                  "FileReferences": {
                    "Moc": "model.moc3",
                    "Textures": ["texture_00.png", "texture_01.png"]
                  }
                }
                """;
        final Instant exportedAt = Instant.parse("2026-12-24T12:00:00Z");
        final ProtectedExportHardeningPolicy fullPolicy = new ProtectedExportHardeningPolicy(
                true,
                true,
                ProtectedExportHardeningPolicy.CdiMode.KEEP,
                false,
                true,
                false,
                true,
                ProtectedExportHardeningPolicy.DeformerMode.STRICT_FLATTEN,
                ProtectedExportHardeningPolicy.DEFAULT_MAX_KEYFORMS_PER_MESH,
                true,
                "buyer:in-memory-parity",
                "parity-secret",
                "StudioA",
                "BuyerB",
                "note",
                false,
                true,
                "PROTECTED %author%",
                "#E02424",
                80,
                Set.of(),
                Set.of());

        // Path A: Legacy disk-backed compatibility path (PNGs already on disk before harden).
        final Path diskStage = tempDir.resolve("parity-disk");
        Files.createDirectories(diskStage);
        final Path diskMoc = diskStage.resolve("model.moc3");
        final Path diskModelJson = diskStage.resolve("model.model3.json");
        final Path diskTex0 = diskStage.resolve("texture_00.png");
        final Path diskTex1 = diskStage.resolve("texture_01.png");
        Files.write(diskMoc, rawMoc);
        Files.writeString(diskModelJson, modelJsonContent);
        ImageIO.write(initialAtlas0, "PNG", diskTex0.toFile());
        ImageIO.write(initialAtlas1, "PNG", diskTex1.toFile());

        final Map<Path, Integer> diskWriteCounts = new java.util.concurrent.ConcurrentHashMap<>();
        final ProtectedExportTextureEncoder.PngWriter countingDiskWriter = (path, width, height, argb) -> {
            diskWriteCounts.merge(path.toAbsolutePath().normalize(), 1, Integer::sum);
            ProtectedExportTextureEncoder.IMAGE_IO_WRITER.write(path, width, height, argb);
        };
        final ProtectedExportHardener.HardenedOutcome diskOutcome = ProtectedExportHardener.harden(
                fullPolicy,
                diskStage,
                List.of(diskMoc.toString(), diskModelJson.toString(), diskTex0.toString(), diskTex1.toString()),
                "seed-parity",
                Set.copyOf(spec.meshIds),
                buildParamExpectations(spec.paramIds),
                Set.copyOf(spec.partIds),
                Set.copyOf(spec.glueIds),
                false,
                exportedAt,
                "ParityModel",
                List.of(),
                countingDiskWriter);

        // Path B: New in-memory ARGB pipeline (PNGs do not exist on disk before harden).
        final Path memStage = tempDir.resolve("parity-mem");
        Files.createDirectories(memStage);
        final Path memMoc = memStage.resolve("model.moc3");
        final Path memModelJson = memStage.resolve("model.model3.json");
        final Path memTex0 = memStage.resolve("texture_00.png");
        final Path memTex1 = memStage.resolve("texture_01.png");
        Files.write(memMoc, rawMoc);
        Files.writeString(memModelJson, modelJsonContent);
        assertFalse(Files.exists(memTex0));
        assertFalse(Files.exists(memTex1));

        final List<ProtectedExportTexturePage> preloaded = List.of(
                ProtectedExportTexturePage.fromMemory(memTex0, atlasSize, atlasSize, rawPage0.clone()),
                ProtectedExportTexturePage.fromMemory(memTex1, atlasSize, atlasSize, rawPage1.clone()));
        final Map<Path, Integer> memWriteCounts = new java.util.concurrent.ConcurrentHashMap<>();
        final ProtectedExportTextureEncoder.PngWriter countingMemWriter = (path, width, height, argb) -> {
            memWriteCounts.merge(path.toAbsolutePath().normalize(), 1, Integer::sum);
            ProtectedExportTextureEncoder.IMAGE_IO_WRITER.write(path, width, height, argb);
        };
        final ProtectedExportHardener.HardenedOutcome memOutcome = ProtectedExportHardener.harden(
                fullPolicy,
                memStage,
                List.of(memMoc.toString(), memModelJson.toString(), memTex0.toString(), memTex1.toString()),
                "seed-parity",
                Set.copyOf(spec.meshIds),
                buildParamExpectations(spec.paramIds),
                Set.copyOf(spec.partIds),
                Set.copyOf(spec.glueIds),
                false,
                exportedAt,
                "ParityModel",
                preloaded,
                countingMemWriter);

        // Exactly 1 PNG encode per texture page across the entire full-protection hardening pass.
        assertEquals(1, memWriteCounts.getOrDefault(memTex0.toAbsolutePath().normalize(), 0));
        assertEquals(1, memWriteCounts.getOrDefault(memTex1.toAbsolutePath().normalize(), 0));
        assertEquals(1, diskWriteCounts.getOrDefault(diskTex0.toAbsolutePath().normalize(), 0));
        assertEquals(1, diskWriteCounts.getOrDefault(diskTex1.toAbsolutePath().normalize(), 0));

        assertEquals(diskOutcome.summary(), memOutcome.summary());
        assertEquals(diskOutcome.expectedWatermarkTagHex(), memOutcome.expectedWatermarkTagHex());
        org.junit.jupiter.api.Assertions.assertArrayEquals(Files.readAllBytes(diskMoc), Files.readAllBytes(memMoc));

        final BufferedImage diskImg0 = ImageIO.read(diskTex0.toFile());
        final BufferedImage memImg0 = ImageIO.read(memTex0.toFile());
        assertEquals(diskImg0.getWidth(), memImg0.getWidth());
        assertEquals(diskImg0.getHeight(), memImg0.getHeight());
        org.junit.jupiter.api.Assertions.assertArrayEquals(
                diskImg0.getRGB(0, 0, diskImg0.getWidth(), diskImg0.getHeight(), null, 0, diskImg0.getWidth()),
                memImg0.getRGB(0, 0, memImg0.getWidth(), memImg0.getHeight(), null, 0, memImg0.getWidth()));

        final BufferedImage diskImg1 = ImageIO.read(diskTex1.toFile());
        final BufferedImage memImg1 = ImageIO.read(memTex1.toFile());
        assertEquals(diskImg1.getWidth(), memImg1.getWidth());
        assertEquals(diskImg1.getHeight(), memImg1.getHeight());
        org.junit.jupiter.api.Assertions.assertArrayEquals(
                diskImg1.getRGB(0, 0, diskImg1.getWidth(), diskImg1.getHeight(), null, 0, diskImg1.getWidth()),
                memImg1.getRGB(0, 0, memImg1.getWidth(), memImg1.getHeight(), null, 0, memImg1.getWidth()));

        assertTrue(ProtectedExportWatermark.extractFromPng(memTex0).detected());
        assertTrue(ProtectedExportWatermark.extractFromPng(memTex1).detected());
    }

    @Test
    void parallelTextureEncoderPropagatesIoExceptionOnSinglePageFailure() {
        final Path p0 = tempDir.resolve("fail-0.png");
        final Path p1 = tempDir.resolve("fail-1.png");
        final List<ProtectedExportTexturePage> pages = List.of(
                ProtectedExportTexturePage.fromMemory(p0, 4, 4, new int[16]),
                ProtectedExportTexturePage.fromMemory(p1, 4, 4, new int[16]));
        org.junit.jupiter.api.Assertions.assertThrows(
                IOException.class,
                () -> ProtectedExportTextureEncoder.writeDirtyPages(pages, (path, width, height, argb) -> {
                    if (path.equals(p1.toAbsolutePath().normalize())) {
                        throw new IOException("injected png write error");
                    }
                    ProtectedExportTextureEncoder.IMAGE_IO_WRITER.write(path, width, height, argb);
                }));
    }

    @Test
    void cappedDistanceTransformPingPongDilateAndOwnedMoc3WriteMatchReference() throws Exception {
        final int w = 48;
        final int h = 36;
        final int capSq =
                ProtectedExportVisibleWatermark.SAFE_MARGIN_PX * ProtectedExportVisibleWatermark.SAFE_MARGIN_PX;
        final boolean[] forbidden = new boolean[w * h];
        final java.util.Random rng = new java.util.Random(0xD157A4CE);
        for (int i = 0; i < forbidden.length; i++) {
            forbidden[i] = rng.nextInt(37) == 0;
        }
        final byte[] actual = Moc3UvMaskUtils.cappedSquaredDistanceTransform(forbidden, w, h, capSq);
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int best = capSq;
                for (int fy = 0; fy < h; fy++) {
                    final int dy = y - fy;
                    if (dy * dy >= best) {
                        continue;
                    }
                    final int fRow = fy * w;
                    for (int fx = 0; fx < w; fx++) {
                        if (forbidden[fRow + fx]) {
                            final int dx = x - fx;
                            final int d2 = dx * dx + dy * dy;
                            if (d2 < best) {
                                best = d2;
                            }
                        }
                    }
                }
                assertEquals((byte) best, actual[y * w + x], "Mismatch at (" + x + "," + y + ")");
            }
        }

        // Empty mask returns capSq everywhere; ping-pong dilation never mutates input mask.
        final byte[] allClear = Moc3UvMaskUtils.cappedSquaredDistanceTransform(new boolean[16], 4, 4, capSq);
        for (byte value : allClear) {
            assertEquals((byte) capSq, value);
        }
        final boolean[] inputMask = new boolean[9 * 9];
        inputMask[4 * 9 + 4] = true;
        final boolean[] inputSnapshot = inputMask.clone();
        final boolean[] dilated = Moc3UvMaskUtils.dilateMask(inputMask, 9, 9, 2);
        org.junit.jupiter.api.Assertions.assertArrayEquals(inputSnapshot, inputMask);
        assertTrue(dilated[2 * 9 + 4]);
        assertTrue(dilated[4 * 9 + 6]);
        assertFalse(dilated[2 * 9 + 2]);

        // Moc3Binary.wrapOwned + writeTo reproduce Moc3Binary.parse + toBytes identically.
        final byte[] raw = buildSyntheticMoc3(SyntheticSpec.standardForHardening());
        final Moc3Binary parsed = Moc3Binary.parse(raw);
        final Moc3Binary wrapped = Moc3Binary.wrapOwned(raw.clone());
        final Path outFile = tempDir.resolve("owned-write.moc3");
        wrapped.writeTo(outFile);
        org.junit.jupiter.api.Assertions.assertArrayEquals(parsed.toBytes(), Files.readAllBytes(outFile));
    }

    // ------------------------------------------------------------------
    // Compact spec-compliant synthetic MOC3 builder & helpers
    // ------------------------------------------------------------------

    private static Map<String, HardeningParameterExpectation> buildParamExpectations(final List<String> paramIds) {
        final Map<String, HardeningParameterExpectation> map = new LinkedHashMap<>();
        for (String id : paramIds) {
            map.put(id, new HardeningParameterExpectation(id, -1f, 1f, 0f, false, List.of(-1f, 0f, 1f)));
        }
        return map;
    }

    private static void writeColoredAtlas(final Path path, final int size, final SyntheticSpec spec)
            throws IOException {
        final BufferedImage img = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        final int[] palette = {0xFFE04040, 0xFF40C050, 0xFF4060E0, 0xFFE0B020, 0xFFB040D0};
        for (int m = 0; m < spec.meshIds.size(); m++) {
            final int x0 = (int) (spec.meshUvRects[m][0] * size);
            final int y0 = (int) (spec.meshUvRects[m][1] * size);
            final int x1 = (int) (spec.meshUvRects[m][2] * size);
            final int y1 = (int) (spec.meshUvRects[m][3] * size);
            final int base = palette[m % palette.length];
            for (int y = y0; y < y1; y++) {
                for (int x = x0; x < x1; x++) {
                    final int shade = ((x - x0) + (y - y0)) & 0x1F;
                    final int r = Math.min(255, ((base >>> 16) & 0xFF) ^ shade);
                    final int g = Math.min(255, ((base >>> 8) & 0xFF) ^ (shade >>> 1));
                    final int b = Math.min(255, (base & 0xFF) ^ shade);
                    img.setRGB(x, y, (0xFF << 24) | (r << 16) | (g << 8) | b);
                }
            }
        }
        ImageIO.write(img, "png", path.toFile());
    }

    private static byte[] simulateCmo3RoundTripShuffleAndDelete(final byte[] mocBytes) {
        final byte[] copy = mocBytes.clone();
        final Moc3Binary bin = Moc3Binary.parse(copy);
        final Moc3Binary.CanvasInfo canvas = bin.canvasInfo();
        final int posOffset = bin.sectionOffset(Moc3Binary.SEC_KEYFORM_POSITIONS);
        final int meshCount = bin.artMeshCount();
        final int[] kfBegins = bin.readIntSection(Moc3Binary.SEC_ART_MESHES_KEYFORM_BEGIN_INDICES, meshCount);
        final int[] kfCounts = bin.readIntSection(Moc3Binary.SEC_ART_MESHES_KEYFORM_COUNTS, meshCount);
        final int[] vertexCounts = bin.readIntSection(Moc3Binary.SEC_ART_MESHES_VERTEX_COUNTS, meshCount);
        final int[] kfPosBegins =
                bin.readIntSection(Moc3Binary.SEC_ART_MESH_KEYFORMS_POS_BEGIN_INDICES, bin.artMeshKeyformCount());
        final ByteBuffer buf = ByteBuffer.wrap(copy).order(bin.byteOrder());
        final Random rng = new Random(17L);
        for (int m = 0; m < meshCount; m++) {
            final boolean deleteMesh = m < (meshCount / 3);
            final int vc = vertexCounts[m];
            for (int k = 0; k < kfCounts[m]; k++) {
                final int posBegin = kfPosBegins[kfBegins[m] + k];
                final List<float[]> verts = new ArrayList<>(vc);
                for (int v = 0; v < vc; v++) {
                    final int off = posOffset + (posBegin + v * 2) * 4;
                    if (deleteMesh) {
                        verts.add(new float[] {0f, 0f});
                    } else {
                        final float ux = buf.getFloat(off);
                        final float uy = buf.getFloat(off + 4);
                        final float px = ux * canvas.pixelsPerUnit() + canvas.originX();
                        final float py = canvas.originY() - uy * canvas.pixelsPerUnit();
                        verts.add(new float[] {
                            (px - canvas.originX()) / canvas.pixelsPerUnit(),
                            (canvas.originY() - py) / canvas.pixelsPerUnit()
                        });
                    }
                }
                Collections.shuffle(verts, rng);
                for (int v = 0; v < vc; v++) {
                    final int off = posOffset + (posBegin + v * 2) * 4;
                    buf.putFloat(off, verts.get(v)[0]);
                    buf.putFloat(off + 4, verts.get(v)[1]);
                }
            }
        }
        return copy;
    }

    /** Builds a minimal valid binary MOC3 with zero glues for orchestrator tests exercising binary hardening. */
    public static byte[] buildMinimalValidMoc3() {
        return buildSyntheticMoc3(new SyntheticSpec(
                List.of("PartRoot"),
                new int[] {-1},
                List.of("Mesh_0"),
                new int[] {0},
                List.of("ParamAngleX"),
                List.of(),
                new int[0],
                new int[0],
                false,
                new float[][] {{0.1f, 0.1f, 0.4f, 0.4f}},
                null,
                null));
    }

    public static byte[] buildStandardHardeningMoc3() {
        return buildSyntheticMoc3(SyntheticSpec.standardForHardening());
    }

    static byte[] buildMultiMeshMoc3(final float[][] meshUvRects) {
        final int meshCount = meshUvRects.length;
        final List<String> meshIds = new ArrayList<>(meshCount);
        for (int m = 0; m < meshCount; m++) {
            meshIds.add("Mesh_" + m);
        }
        return buildSyntheticMoc3(new SyntheticSpec(
                List.of("PartRoot"),
                new int[] {-1},
                meshIds,
                new int[meshCount],
                List.of("ParamAngleX"),
                List.of(),
                new int[0],
                new int[0],
                false,
                meshUvRects,
                null,
                null));
    }

    public static byte[] buildDenseGeometryMoc3(final int meshCount, final int vertsPerMesh) {
        final List<String> meshIds = new ArrayList<>();
        for (int m = 0; m < meshCount; m++) {
            meshIds.add("Dense_" + m);
        }
        final Random rng = new Random(2026L);
        final float[][] meshPositions = new float[meshCount][vertsPerMesh * 2];
        final float[][] meshUvs = new float[meshCount][vertsPerMesh * 2];
        for (int m = 0; m < meshCount; m++) {
            for (int v = 0; v < vertsPerMesh; v++) {
                meshPositions[m][v * 2] = -0.45f + rng.nextFloat() * 0.90f;
                meshPositions[m][v * 2 + 1] = -0.45f + rng.nextFloat() * 0.90f;
                meshUvs[m][v * 2] = 0.1f + (v % 10) * 0.05f;
                meshUvs[m][v * 2 + 1] = 0.1f + (v / 10) * 0.05f;
            }
        }
        final SyntheticSpec spec = new SyntheticSpec(
                List.of("PartRoot"),
                new int[] {-1},
                meshIds,
                new int[meshCount],
                List.of("ParamAngleX"),
                List.of(),
                new int[0],
                new int[0],
                false,
                new float[meshCount][4],
                meshPositions,
                meshUvs);
        return buildSyntheticMoc3(spec);
    }

    private record SyntheticSpec(
            List<String> partIds,
            int[] partParents,
            List<String> meshIds,
            int[] meshParentParts,
            List<String> paramIds,
            List<String> glueIds,
            int[] glueA,
            int[] glueB,
            boolean withBlendShapeOnMesh3,
            float[][] meshUvRects,
            float[][] explicitPositions,
            float[][] explicitUvs) {

        static SyntheticSpec standardForHardening() {
            return new SyntheticSpec(
                    List.of("PartRoot", "PartFolder", "PartPose", "PartKeepAllowlist"),
                    new int[] {-1, 0, 0, 0},
                    List.of("Mesh_0", "Mesh_1", "Mesh_2", "Mesh_3"),
                    new int[] {1, 1, 2, 3},
                    List.of("ParamAngleX", "ParamEyeLOpen", "ParamHairInternal", "ParamKeepAllowlist"),
                    List.of("Glue_Original"),
                    new int[] {0},
                    new int[] {1},
                    false,
                    new float[][] {
                        {0.05f, 0.05f, 0.35f, 0.35f},
                        {0.55f, 0.05f, 0.85f, 0.35f},
                        {0.05f, 0.55f, 0.35f, 0.85f},
                        {0.55f, 0.55f, 0.85f, 0.85f}
                    },
                    null,
                    null);
        }

        static SyntheticSpec forMergeTest() {
            return new SyntheticSpec(
                    List.of("PartRoot"),
                    new int[] {-1},
                    List.of("Mesh_0", "Mesh_1", "Mesh_2", "Mesh_3", "Mesh_4"),
                    new int[] {0, 0, 0, 0, 0},
                    List.of("ParamAngleX"),
                    List.of("Glue_Barrier"),
                    new int[] {2},
                    new int[] {2},
                    true,
                    new float[][] {
                        {0.05f, 0.05f, 0.20f, 0.20f},
                        {0.25f, 0.05f, 0.40f, 0.20f},
                        {0.45f, 0.05f, 0.60f, 0.20f},
                        {0.65f, 0.05f, 0.80f, 0.20f},
                        {0.05f, 0.30f, 0.20f, 0.45f}
                    },
                    null,
                    null);
        }
    }

    private static byte[] buildSyntheticMoc3(final SyntheticSpec spec) {
        final ByteOrder order = ByteOrder.LITTLE_ENDIAN;
        final int partCount = spec.partIds.size();
        final int meshCount = spec.meshIds.size();
        final int paramCount = spec.paramIds.size();
        final int glueCount = spec.glueIds.size();
        final int bsArtMeshCount = spec.withBlendShapeOnMesh3 ? 1 : 0;
        final int bsKfCount = spec.withBlendShapeOnMesh3 ? 2 : 0;
        final int totalArtKf = meshCount + bsKfCount;

        final int[] vc = new int[meshCount];
        final int[] uvBegins = new int[meshCount];
        final int[] idxBegins = new int[meshCount];
        final int[] idxCounts = new int[meshCount];
        final int[] kfBegins = new int[meshCount];
        final int[] kfCounts = new int[meshCount];
        final int[] kfPosBegins = new int[totalArtKf];
        final float[] kfOpacities = new float[totalArtKf];
        final float[] kfDrawOrders = new float[totalArtKf];

        final List<Float> uvs = new ArrayList<>();
        final List<Integer> indices = new ArrayList<>();
        final List<Float> kfPositions = new ArrayList<>();

        for (int m = 0; m < meshCount; m++) {
            kfBegins[m] = m;
            kfCounts[m] = 1;
            kfOpacities[m] = 1.0f;
            kfDrawOrders[m] = 500.0f;
            uvBegins[m] = uvs.size();
            idxBegins[m] = indices.size();
            kfPosBegins[m] = kfPositions.size();

            if (spec.explicitPositions != null) {
                final float[] pts = spec.explicitPositions[m];
                final float[] mUvs = spec.explicitUvs[m];
                vc[m] = pts.length / 2;
                for (float v : mUvs) {
                    uvs.add(v);
                }
                for (float v : pts) {
                    kfPositions.add(v);
                }
                indices.add(0);
                indices.add(1);
                indices.add(2);
                idxCounts[m] = 3;
            } else {
                vc[m] = 4;
                final float u0 = spec.meshUvRects[m][0];
                final float v0 = spec.meshUvRects[m][1];
                final float u1 = spec.meshUvRects[m][2];
                final float v1 = spec.meshUvRects[m][3];
                uvs.addAll(List.of(u0, v0, u1, v0, u1, v1, u0, v1));
                indices.addAll(List.of(0, 1, 2, 0, 2, 3));
                idxCounts[m] = 6;
                final float base = -0.3f + m * 0.1f;
                kfPositions.addAll(
                        List.of(base, base, base + 0.08f, base, base + 0.08f, base + 0.08f, base, base + 0.08f));
            }
            while ((kfPositions.size() % Moc3Binary.KEYFORM_POSITION_FLOAT_ALIGNMENT) != 0) {
                kfPositions.add(0f);
            }
        }
        if (spec.withBlendShapeOnMesh3) {
            for (int j = 0; j < bsKfCount; j++) {
                final int kfIdx = meshCount + j;
                kfOpacities[kfIdx] = 1.0f;
                kfDrawOrders[kfIdx] = 500.0f;
                kfPosBegins[kfIdx] = kfPositions.size();
                final float marker = j == 0 ? 0.42f : -0.37f;
                kfPositions.addAll(List.of(marker, 0.1f, 0.2f, 0.1f, 0.2f, 0.2f, 0.1f, 0.2f));
                while ((kfPositions.size() % Moc3Binary.KEYFORM_POSITION_FLOAT_ALIGNMENT) != 0) {
                    kfPositions.add(0f);
                }
            }
        }

        final int[] counts = new int[SYNTHETIC_COUNT_SLOTS];
        counts[Moc3Binary.COUNT_PARTS] = partCount;
        counts[Moc3Binary.COUNT_ART_MESHES] = meshCount;
        counts[Moc3Binary.COUNT_PARAMETERS] = paramCount;
        counts[Moc3Binary.COUNT_PART_KEYFORMS] = partCount;
        counts[Moc3Binary.COUNT_ART_MESH_KEYFORMS] = totalArtKf;
        counts[Moc3Binary.COUNT_KEYFORM_POSITIONS] = kfPositions.size();
        counts[Moc3Binary.COUNT_UVS] = uvs.size();
        counts[Moc3Binary.COUNT_VERTEX_INDICES] = indices.size();
        counts[Moc3Binary.COUNT_DRAW_ORDER_GROUPS] = 1;
        counts[Moc3Binary.COUNT_DRAW_ORDER_GROUP_OBJECTS] = meshCount;
        counts[Moc3Binary.COUNT_GLUE] = glueCount;
        counts[Moc3Binary.COUNT_BLEND_SHAPE_KEYFORM_BINDINGS] = bsArtMeshCount;
        counts[Moc3Binary.COUNT_BLEND_SHAPE_ART_MESHES] = bsArtMeshCount;

        final Map<Integer, byte[]> sections = new LinkedHashMap<>();
        sections.put(Moc3Binary.SEC_COUNT_INFO, encodeIntsAligned(counts, order));
        sections.put(
                Moc3Binary.SEC_CANVAS_INFO,
                encodeFloatsAligned(
                        new float[] {CANVAS_PPU, CANVAS_ORIGIN_X, CANVAS_ORIGIN_Y, CANVAS_WIDTH, CANVAS_HEIGHT},
                        order));

        final byte[][] partPair = encodeRuntimeAndIds(spec.partIds);
        sections.put(Moc3Binary.SEC_PARTS_RUNTIME, partPair[0]);
        sections.put(Moc3Binary.SEC_PARTS_IDS, partPair[1]);
        sections.put(Moc3Binary.SEC_PARTS_KEYFORM_BINDING_INDICES, encodeIntsAligned(new int[partCount], order));
        final int[] partKfBegins = new int[partCount];
        final int[] partKfCounts = new int[partCount];
        final int[] onesParts = new int[partCount];
        for (int p = 0; p < partCount; p++) {
            partKfBegins[p] = p;
            partKfCounts[p] = 1;
            onesParts[p] = 1;
        }
        sections.put(Moc3Binary.SEC_PARTS_KEYFORM_BEGIN_INDICES, encodeIntsAligned(partKfBegins, order));
        sections.put(Moc3Binary.SEC_PARTS_KEYFORM_COUNTS, encodeIntsAligned(partKfCounts, order));
        sections.put(Moc3Binary.SEC_PARTS_IS_VISIBLE, encodeIntsAligned(onesParts, order));
        sections.put(Moc3Binary.SEC_PARTS_IS_ENABLED, encodeIntsAligned(onesParts, order));
        sections.put(Moc3Binary.SEC_PARTS_PARENT_PART_INDICES, encodeIntsAligned(spec.partParents, order));

        final byte[] meshRtAligned = new byte[align64(meshCount * 8)];
        sections.put(Moc3Binary.SEC_ART_MESHES_RUNTIME_0, meshRtAligned);
        sections.put(Moc3Binary.SEC_ART_MESHES_RUNTIME_1, meshRtAligned);
        sections.put(Moc3Binary.SEC_ART_MESHES_RUNTIME_2, meshRtAligned);
        final byte[][] meshPair = encodeRuntimeAndIds(spec.meshIds);
        sections.put(Moc3Binary.SEC_ART_MESHES_RUNTIME, meshPair[0]);
        sections.put(Moc3Binary.SEC_ART_MESHES_IDS, meshPair[1]);
        sections.put(Moc3Binary.SEC_ART_MESHES_KEYFORM_BINDING_INDICES, encodeIntsAligned(new int[meshCount], order));
        sections.put(Moc3Binary.SEC_ART_MESHES_KEYFORM_BEGIN_INDICES, encodeIntsAligned(kfBegins, order));
        sections.put(Moc3Binary.SEC_ART_MESHES_KEYFORM_COUNTS, encodeIntsAligned(kfCounts, order));
        final int[] onesMeshes = new int[meshCount];
        final int[] noParentDef = new int[meshCount];
        Arrays.fill(onesMeshes, 1);
        Arrays.fill(noParentDef, -1);
        sections.put(Moc3Binary.SEC_ART_MESHES_IS_VISIBLE, encodeIntsAligned(onesMeshes, order));
        sections.put(Moc3Binary.SEC_ART_MESHES_IS_ENABLED, encodeIntsAligned(onesMeshes, order));
        sections.put(Moc3Binary.SEC_ART_MESHES_PARENT_PART_INDICES, encodeIntsAligned(spec.meshParentParts, order));
        sections.put(Moc3Binary.SEC_ART_MESHES_PARENT_DEFORMER_INDICES, encodeIntsAligned(noParentDef, order));
        sections.put(Moc3Binary.SEC_ART_MESHES_TEXTURE_NOS, encodeIntsAligned(new int[meshCount], order));
        sections.put(Moc3Binary.SEC_ART_MESHES_DRAWABLE_FLAGS, pad64(new byte[meshCount]));
        sections.put(Moc3Binary.SEC_ART_MESHES_VERTEX_COUNTS, encodeIntsAligned(vc, order));
        sections.put(Moc3Binary.SEC_ART_MESHES_UV_BEGIN_INDICES, encodeIntsAligned(uvBegins, order));
        sections.put(Moc3Binary.SEC_ART_MESHES_POS_INDEX_BEGIN_INDICES, encodeIntsAligned(idxBegins, order));
        sections.put(Moc3Binary.SEC_ART_MESHES_POS_INDEX_COUNTS, encodeIntsAligned(idxCounts, order));
        sections.put(Moc3Binary.SEC_ART_MESHES_MASK_BEGIN_INDICES, encodeIntsAligned(new int[meshCount], order));
        sections.put(Moc3Binary.SEC_ART_MESHES_MASK_COUNTS, encodeIntsAligned(new int[meshCount], order));

        final byte[][] paramPair = encodeRuntimeAndIds(spec.paramIds);
        sections.put(Moc3Binary.SEC_PARAMETERS_RUNTIME, paramPair[0]);
        sections.put(Moc3Binary.SEC_PARAMETERS_IDS, paramPair[1]);
        final float[] pMax = new float[paramCount];
        final float[] pMin = new float[paramCount];
        Arrays.fill(pMax, 1.0f);
        Arrays.fill(pMin, -1.0f);
        sections.put(Moc3Binary.SEC_PARAMETERS_MAX_VALUES, encodeFloatsAligned(pMax, order));
        sections.put(Moc3Binary.SEC_PARAMETERS_MIN_VALUES, encodeFloatsAligned(pMin, order));
        sections.put(Moc3Binary.SEC_PARAMETERS_DEFAULT_VALUES, encodeFloatsAligned(new float[paramCount], order));

        sections.put(Moc3Binary.SEC_ART_MESH_KEYFORMS_OPACITIES, encodeFloatsAligned(kfOpacities, order));
        sections.put(Moc3Binary.SEC_ART_MESH_KEYFORMS_DRAW_ORDERS, encodeFloatsAligned(kfDrawOrders, order));
        sections.put(Moc3Binary.SEC_ART_MESH_KEYFORMS_POS_BEGIN_INDICES, encodeIntsAligned(kfPosBegins, order));
        sections.put(Moc3Binary.SEC_KEYFORM_POSITIONS, encodeFloatsAligned(toFloatArray(kfPositions), order));
        sections.put(Moc3Binary.SEC_UVS, encodeFloatsAligned(toFloatArray(uvs), order));
        sections.put(Moc3Binary.SEC_VERTEX_INDICES, encodeUnsignedShortsAligned(indices, order));

        sections.put(Moc3Binary.SEC_DRAW_ORDER_GROUPS_BEGIN, encodeIntsAligned(new int[] {0}, order));
        sections.put(Moc3Binary.SEC_DRAW_ORDER_GROUPS_COUNTS, encodeIntsAligned(new int[] {meshCount}, order));
        sections.put(Moc3Binary.SEC_DRAW_ORDER_GROUPS_TOTAL_COUNTS, encodeIntsAligned(new int[] {meshCount}, order));
        sections.put(Moc3Binary.SEC_DRAW_ORDER_GROUPS_MAX, encodeIntsAligned(new int[] {500}, order));
        sections.put(Moc3Binary.SEC_DRAW_ORDER_GROUPS_MIN, encodeIntsAligned(new int[] {500}, order));
        final int[] dogoIdx = new int[meshCount];
        final int[] dogoSelf = new int[meshCount];
        for (int m = 0; m < meshCount; m++) {
            dogoIdx[m] = m;
            dogoSelf[m] = -1;
        }
        sections.put(Moc3Binary.SEC_DRAW_ORDER_GROUP_OBJECTS_TYPES, encodeIntsAligned(new int[meshCount], order));
        sections.put(Moc3Binary.SEC_DRAW_ORDER_GROUP_OBJECTS_INDICES, encodeIntsAligned(dogoIdx, order));
        sections.put(Moc3Binary.SEC_DRAW_ORDER_GROUP_OBJECTS_SELF_INDICES, encodeIntsAligned(dogoSelf, order));

        if (glueCount > 0) {
            final byte[][] gluePair = encodeRuntimeAndIds(spec.glueIds);
            sections.put(Moc3Binary.SEC_GLUE_RUNTIME, gluePair[0]);
            sections.put(Moc3Binary.SEC_GLUE_IDS, gluePair[1]);
            sections.put(Moc3Binary.SEC_GLUE_ART_MESH_A, encodeIntsAligned(spec.glueA, order));
            sections.put(Moc3Binary.SEC_GLUE_ART_MESH_B, encodeIntsAligned(spec.glueB, order));
        }
        if (spec.withBlendShapeOnMesh3) {
            sections.put(
                    Moc3Binary.SEC_BLEND_SHAPE_KEYFORM_BINDINGS_KEYFORM_BEGIN,
                    encodeIntsAligned(new int[] {meshCount}, order));
            sections.put(
                    Moc3Binary.SEC_BLEND_SHAPE_KEYFORM_BINDINGS_KEYFORM_COUNTS,
                    encodeIntsAligned(new int[] {bsKfCount}, order));
            sections.put(Moc3Binary.SEC_BLEND_SHAPE_ART_MESH_TARGETS, encodeIntsAligned(new int[] {3}, order));
            sections.put(Moc3Binary.SEC_BLEND_SHAPE_ART_MESH_BINDING_BEGIN, encodeIntsAligned(new int[] {0}, order));
            sections.put(Moc3Binary.SEC_BLEND_SHAPE_ART_MESH_BINDING_COUNTS, encodeIntsAligned(new int[] {1}, order));
        }

        final int tableBytes = align64(Moc3Binary.HEADER_SIZE_BYTES + SYNTHETIC_SECTION_SLOTS * 4);
        final int[] offsets = new int[SYNTHETIC_SECTION_SLOTS];
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        int cursor = tableBytes;
        for (int s = 0; s < SYNTHETIC_SECTION_SLOTS; s++) {
            final byte[] payload = sections.get(s);
            if (payload != null) {
                offsets[s] = cursor;
                body.writeBytes(payload);
                cursor += payload.length;
            }
        }
        final byte[] out = new byte[cursor];
        out[0] = 'M';
        out[1] = 'O';
        out[2] = 'C';
        out[3] = '3';
        out[4] = (byte) Moc3Binary.VERSION_V5;
        out[5] = 0;
        final ByteBuffer hdr = ByteBuffer.wrap(out).order(order);
        for (int s = 0; s < SYNTHETIC_SECTION_SLOTS; s++) {
            hdr.putInt(Moc3Binary.HEADER_SIZE_BYTES + s * 4, offsets[s]);
        }
        final byte[] bodyBytes = body.toByteArray();
        System.arraycopy(bodyBytes, 0, out, tableBytes, bodyBytes.length);
        return out;
    }

    private static byte[][] encodeRuntimeAndIds(final List<String> ids) {
        final int n = ids.size();
        final int rtBytes = n * 8;
        final int idBytes = n * Moc3Binary.ID_SLOT_BYTES;
        final int totalPadded = align64(rtBytes + idBytes);
        final byte[] idsPayload = new byte[totalPadded - rtBytes];
        for (int i = 0; i < n; i++) {
            final byte[] utf8 = ids.get(i).getBytes(StandardCharsets.UTF_8);
            System.arraycopy(utf8, 0, idsPayload, i * Moc3Binary.ID_SLOT_BYTES, Math.min(utf8.length, 63));
        }
        return new byte[][] {new byte[rtBytes], idsPayload};
    }

    private static byte[] encodeIntsAligned(final int[] values, final ByteOrder order) {
        final byte[] raw = new byte[align64(values.length * 4)];
        final ByteBuffer buf = ByteBuffer.wrap(raw).order(order);
        for (int i = 0; i < values.length; i++) {
            buf.putInt(i * 4, values[i]);
        }
        return raw;
    }

    private static byte[] encodeFloatsAligned(final float[] values, final ByteOrder order) {
        final byte[] raw = new byte[align64(values.length * 4)];
        final ByteBuffer buf = ByteBuffer.wrap(raw).order(order);
        for (int i = 0; i < values.length; i++) {
            buf.putFloat(i * 4, values[i]);
        }
        return raw;
    }

    private static byte[] encodeUnsignedShortsAligned(final List<Integer> values, final ByteOrder order) {
        final byte[] raw = new byte[align64(values.size() * 2)];
        final ByteBuffer buf = ByteBuffer.wrap(raw).order(order);
        for (int i = 0; i < values.size(); i++) {
            buf.putShort(i * 2, (short) (values.get(i) & 0xFFFF));
        }
        return raw;
    }

    private static byte[] pad64(final byte[] raw) {
        return Arrays.copyOf(raw, align64(raw.length));
    }

    private static int align64(final int bytes) {
        return (bytes + 63) & ~63;
    }

    private static float[] toFloatArray(final List<Float> list) {
        final float[] out = new float[list.size()];
        for (int i = 0; i < list.size(); i++) {
            out[i] = list.get(i);
        }
        return out;
    }

    @Test
    void extractFromPixelsAndExtractFromMoc3MatchDiskAndByteArrayPaths() throws Exception {
        final String payload = "receipt-consistency-payload";
        final String secret = "receipt-consistency-secret";
        final int flags = ProtectedExportWatermark.FLAG_RECIPIENT;
        final byte[] frame = ProtectedExportWatermark.buildFrame(payload, secret, flags);

        // 1. Texture channel: extractFromPixels matches extractFromPng identically.
        final int dim = 64;
        final int[] pixels = new int[dim * dim];
        for (int y = 0; y < dim; y++) {
            for (int x = 0; x < dim; x++) {
                pixels[y * dim + x] = 0xFF000000 | ((x * 3) << 16) | ((y * 3) << 8) | ((x + y) & 0xFF);
            }
        }
        final ProtectedExportWatermark.TextureEmbedStats texStats =
                ProtectedExportWatermark.embedInPixels(pixels, dim, dim, frame);
        assertEquals(ProtectedExportWatermark.FRAME_BITS, texStats.coveredBits());

        final Path pngPath = tempDir.resolve("consistency.png");
        ProtectedExportTextureEncoder.FAST_PNG_WRITER.write(pngPath, dim, dim, pixels);

        final ProtectedExportWatermark.ExtractionResult fromPixels =
                ProtectedExportWatermark.extractFromPixels(pixels, dim, dim);
        final ProtectedExportWatermark.ExtractionResult fromPng = ProtectedExportWatermark.extractFromPng(pngPath);
        assertTrue(fromPixels.matches(payload, secret, flags));
        assertEquals(fromPng, fromPixels);

        // 2. Geometric channel: extractFromMoc3(Moc3Binary) matches extractFromMoc3(byte[]) and parseReadOnly
        // does not mutate the caller byte array.
        final byte[] rawMoc = buildDenseGeometryMoc3(6, 120);
        final Moc3Binary moc = Moc3Binary.parse(rawMoc);
        final ProtectedExportWatermark.GeometricEmbedStats geoStats = ProtectedExportWatermark.embedInMoc3(moc, frame);
        assertEquals(ProtectedExportWatermark.FRAME_BITS, geoStats.coveredBits());

        final byte[] embeddedBytes = moc.toBytes();
        final byte[] snapshot = embeddedBytes.clone();
        final ProtectedExportWatermark.ExtractionResult fromBinary = ProtectedExportWatermark.extractFromMoc3(moc);
        final ProtectedExportWatermark.ExtractionResult fromBytes =
                ProtectedExportWatermark.extractFromMoc3(embeddedBytes);
        assertTrue(fromBinary.matches(payload, secret, flags));
        assertEquals(fromBytes, fromBinary);
        assertTrue(Arrays.equals(snapshot, embeddedBytes), "parseReadOnly must not mutate caller bytes");
    }

    @Test
    void hardenerIssuesReceiptsOnlyForBuiltInLosslessPngWriters() throws Exception {
        final byte[] mocBytes = buildDenseGeometryMoc3(6, 120);
        final Moc3Binary parsed = Moc3Binary.parse(mocBytes);
        final ProtectedExportHardeningPolicy wmPolicy = new ProtectedExportHardeningPolicy(
                false,
                false,
                ProtectedExportHardeningPolicy.CdiMode.KEEP,
                false,
                false,
                false,
                false,
                ProtectedExportHardeningPolicy.DeformerMode.STRICT_FLATTEN,
                128,
                true,
                "order:receipt-check",
                "receipt-secret",
                Set.of(),
                Set.of());

        final int dim = 64;
        final int[] pixels = new int[dim * dim];
        for (int y = 0; y < dim; y++) {
            for (int x = 0; x < dim; x++) {
                pixels[y * dim + x] = 0xFF204060 | ((x + y) & 0xFF);
            }
        }

        // Case 1: Built-in FAST_PNG_WRITER issues both texture and moc3 receipts.
        final Path fastStage = Files.createDirectories(tempDir.resolve("stage-fast"));
        final Path fastMoc = fastStage.resolve("model.moc3");
        final Path fastPng = fastStage.resolve("texture_00.png");
        Files.write(fastMoc, mocBytes);
        ProtectedExportTextureEncoder.FAST_PNG_WRITER.write(fastPng, dim, dim, pixels);
        final ProtectedExportHardener.HardenedOutcome fastOutcome = ProtectedExportHardener.harden(
                wmPolicy,
                fastStage,
                List.of(fastMoc.toString(), fastPng.toString()),
                "seed-fast",
                Set.copyOf(parsed.artMeshIds()),
                buildParamExpectations(parsed.parameterIds()),
                Set.copyOf(parsed.partIds()),
                Set.copyOf(parsed.glueIds()),
                false,
                Instant.now(),
                "model",
                new ArrayList<>(),
                true,
                ProtectedExportTextureEncoder.FAST_PNG_WRITER);
        assertTrue(fastOutcome.verifyTextureWatermark());
        assertTrue(fastOutcome.verifyGeometricWatermark());
        assertEquals(
                Files.size(fastPng),
                fastOutcome
                        .preVerifiedWatermarks()
                        .textureSizes()
                        .get(fastPng.toAbsolutePath().normalize()));
        final ProtectedExportWatermarkReceipts.MocReceipt mocReceipt = fastOutcome
                .preVerifiedWatermarks()
                .mocReceipts()
                .get(fastMoc.toAbsolutePath().normalize());
        assertTrue(mocReceipt != null);
        assertEquals(Files.size(fastMoc), mocReceipt.fileSizeBytes());
        assertEquals(dev.turboism.core.io.Sha256.hex(Files.readAllBytes(fastMoc)), mocReceipt.sha256Hex());

        // Case 2: Custom PngWriter must NOT issue a texture pre-verification receipt (forces staging disk decode).
        final Path customStage = Files.createDirectories(tempDir.resolve("stage-custom"));
        final Path customMoc = customStage.resolve("model.moc3");
        final Path customPng = customStage.resolve("texture_00.png");
        Files.write(customMoc, mocBytes);
        ProtectedExportTextureEncoder.FAST_PNG_WRITER.write(customPng, dim, dim, pixels);
        final ProtectedExportTextureEncoder.PngWriter customWriter =
                (path, w, h, argb) -> ProtectedExportTextureEncoder.IMAGE_IO_WRITER.write(path, w, h, argb);
        final ProtectedExportHardener.HardenedOutcome customOutcome = ProtectedExportHardener.harden(
                wmPolicy,
                customStage,
                List.of(customMoc.toString(), customPng.toString()),
                "seed-custom",
                Set.copyOf(parsed.artMeshIds()),
                buildParamExpectations(parsed.parameterIds()),
                Set.copyOf(parsed.partIds()),
                Set.copyOf(parsed.glueIds()),
                false,
                Instant.now(),
                "model",
                new ArrayList<>(),
                true,
                customWriter);
        assertTrue(customOutcome.verifyTextureWatermark());
        assertTrue(
                customOutcome.preVerifiedWatermarks().textureSizes().isEmpty(),
                "custom PngWriter must not receive a texture pre-verification receipt");
        assertFalse(
                customOutcome.preVerifiedWatermarks().mocReceipts().isEmpty(),
                "moc3 receipt is independent of the injected PngWriter");
    }
}
