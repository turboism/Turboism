package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

final class MediaExportContractCatalogTest {

    @Test
    void defaultCatalogLoadsBothVersionProfilesWithCompleteExternalizedSlots() {
        final Optional<MediaExportContractCatalog.MediaExportProfile> v51 =
                MediaExportContractCatalog.instance().forVersion("5.1.03");
        assertTrue(v51.isPresent());
        final MediaExportContractCatalog.RenderContextContract rc5 = v51.get().renderContext();
        assertEquals(5, rc5.parameterCount());
        assertFalse(rc5.hasExtraBooleanArg());
        assertFalse(rc5.hasPhysicsMotionSyncArg());
        assertEquals(0, rc5.sceneDocArgIndex());
        assertEquals(1, rc5.widthArgIndex());
        assertEquals(2, rc5.heightArgIndex());
        assertEquals(-1, rc5.physicsMotionSyncArgIndex());
        assertEquals(-1, rc5.physicsMotionSyncLocalSlot());
        assertEquals(3, rc5.showCanvasBackgroundArgIndex());
        assertEquals(4, rc5.showCanvasBackgroundLocalSlot());
        assertTrue(rc5.invertTransparentBackground());
        assertEquals(4, rc5.showWatermarkArgIndex());
        assertEquals(5, rc5.showWatermarkLocalSlot());

        final Object doc = new Object();
        final Object[] rc5TransparentArgs = rc5.buildArguments(doc, 640, 480, true, false, false);
        assertEquals(5, rc5TransparentArgs.length);
        assertEquals(doc, rc5TransparentArgs[0]);
        assertEquals(640, rc5TransparentArgs[1]);
        assertEquals(480, rc5TransparentArgs[2]);
        assertEquals(Boolean.FALSE, rc5TransparentArgs[3]);
        assertEquals(Boolean.FALSE, rc5TransparentArgs[4]);
        final Object[] rc5OpaqueArgs = rc5.buildArguments(doc, 640, 480, false, false, false);
        assertEquals(Boolean.TRUE, rc5OpaqueArgs[3]);
        assertEquals(Boolean.FALSE, rc5OpaqueArgs[4]);

        final MediaExportContractCatalog.GifExportContract gif19 = v51.get().gifExport();
        assertEquals(19, gif19.parameterCount());
        assertFalse(gif19.hasExtraBooleanArg());
        assertFalse(gif19.hasPhysicsMotionSyncArg());
        assertEquals(0, gif19.appCtrlArgIndex());
        assertEquals(1, gif19.sceneDocArgIndex());
        assertEquals(4, gif19.canvasArgIndex());
        assertEquals(7, gif19.roundedFpsArgIndex());
        assertEquals(8, gif19.outputFileArgIndex());
        assertEquals(9, gif19.colorCountArgIndex());
        assertEquals(10, gif19.ditherArgIndex());
        assertEquals(11, gif19.loopCountArgIndex());
        assertEquals(12, gif19.supersamplingArgIndex());
        assertEquals(13, gif19.frameOptimizationArgIndex());
        assertEquals(-1, gif19.physicsMotionSyncArgIndex());
        assertEquals(14, gif19.transparentBackgroundArgIndex());
        assertEquals(15, gif19.fpsArgIndex());
        assertEquals(16, gif19.progressMonitorArgIndex());
        assertEquals(17, gif19.firstListArgIndex());
        assertEquals(18, gif19.secondListArgIndex());

        final Optional<MediaExportContractCatalog.MediaExportProfile> v53 =
                MediaExportContractCatalog.instance().forVersion("5.3.05");
        assertTrue(v53.isPresent());
        final MediaExportContractCatalog.RenderContextContract rc6 = v53.get().renderContext();
        assertEquals(6, rc6.parameterCount());
        assertTrue(rc6.hasExtraBooleanArg());
        assertTrue(rc6.hasPhysicsMotionSyncArg());
        assertEquals(0, rc6.sceneDocArgIndex());
        assertEquals(1, rc6.widthArgIndex());
        assertEquals(2, rc6.heightArgIndex());
        assertEquals(3, rc6.physicsMotionSyncArgIndex());
        assertEquals(4, rc6.physicsMotionSyncLocalSlot());
        assertEquals(4, rc6.showCanvasBackgroundArgIndex());
        assertEquals(5, rc6.showCanvasBackgroundLocalSlot());
        assertTrue(rc6.invertTransparentBackground());
        assertEquals(5, rc6.showWatermarkArgIndex());
        assertEquals(6, rc6.showWatermarkLocalSlot());

        final Object[] rc6Args = rc6.buildArguments(doc, 1280, 720, false, true, false);
        assertEquals(6, rc6Args.length);
        assertEquals(doc, rc6Args[0]);
        assertEquals(1280, rc6Args[1]);
        assertEquals(720, rc6Args[2]);
        assertEquals(Boolean.TRUE, rc6Args[3]);
        assertEquals(Boolean.TRUE, rc6Args[4]);
        assertEquals(Boolean.FALSE, rc6Args[5]);
        final Object[] rc6TransparentArgs = rc6.buildArguments(doc, 1280, 720, true, false, false);
        assertEquals(Boolean.FALSE, rc6TransparentArgs[3]);
        assertEquals(Boolean.FALSE, rc6TransparentArgs[4]);
        assertEquals(Boolean.FALSE, rc6TransparentArgs[5]);

        final MediaExportContractCatalog.GifExportContract gif20 = v53.get().gifExport();
        assertEquals(20, gif20.parameterCount());
        assertTrue(gif20.hasExtraBooleanArg());
        assertTrue(gif20.hasPhysicsMotionSyncArg());
        assertEquals(9, gif20.colorCountArgIndex());
        assertEquals(10, gif20.ditherArgIndex());
        assertEquals(11, gif20.loopCountArgIndex());
        assertEquals(12, gif20.supersamplingArgIndex());
        assertEquals(13, gif20.frameOptimizationArgIndex());
        assertEquals(14, gif20.physicsMotionSyncArgIndex());
        assertEquals(15, gif20.transparentBackgroundArgIndex());
        assertEquals(16, gif20.fpsArgIndex());
        assertEquals(17, gif20.progressMonitorArgIndex());
        assertEquals(18, gif20.firstListArgIndex());
        assertEquals(19, gif20.secondListArgIndex());
    }

    @Test
    void parseAllowsOmittedPhysicsMotionSyncArgIndexWhenHasExtraBooleanArgIsFalse() {
        final String json = validSingleProfileJson().replace("        \"physicsMotionSyncArgIndex\": -1,\n", "");
        final MediaExportContractCatalog catalog = parseJson(json);
        final Optional<MediaExportContractCatalog.MediaExportProfile> v51 = catalog.forVersion("5.1.00");
        assertTrue(v51.isPresent());
        assertEquals(-1, v51.get().gifExport().physicsMotionSyncArgIndex());
        assertFalse(v51.get().gifExport().hasPhysicsMotionSyncArg());
    }

    @Test
    void parseRejectsOutOfBoundsArgIndex() {
        final String json =
                validSingleProfileJson().replace("\"secondListArgIndex\": 18", "\"secondListArgIndex\": 19");
        final MediaExportContractCatalog catalog = parseJson(json);
        assertTrue(catalog.forVersion("5.1.00").isEmpty());
    }

    @Test
    void parseRejectsOverlappingArgIndices() {
        final String json =
                validSingleProfileJson().replace("\"secondListArgIndex\": 18", "\"secondListArgIndex\": 17");
        final MediaExportContractCatalog catalog = parseJson(json);
        assertTrue(catalog.forVersion("5.1.00").isEmpty());
    }

    @Test
    void parseRejectsDuplicateBooleanFlagSlot() {
        final String json = validSingleProfileJson()
                .replace("\"frameOptimizationArgIndex\": 13", "\"frameOptimizationArgIndex\": 12");
        final MediaExportContractCatalog catalog = parseJson(json);
        assertTrue(catalog.forVersion("5.1.00").isEmpty());
    }

    @Test
    void parseRejectsPhysicsMotionSyncSlotWhenHasExtraBooleanArgIsFalse() {
        final String json = validSingleProfileJson()
                .replace("\"physicsMotionSyncArgIndex\": -1", "\"physicsMotionSyncArgIndex\": 14");
        final MediaExportContractCatalog catalog = parseJson(json);
        assertTrue(catalog.forVersion("5.1.00").isEmpty());
    }

    @Test
    void parseRejectsMissingPhysicsMotionSyncSlotWhenHasExtraBooleanArgIsTrue() {
        final String json = validSingleProfileJson()
                .replace("\"parameterCount\": 19", "\"parameterCount\": 20")
                .replace("\"hasExtraBooleanArg\": false", "\"hasExtraBooleanArg\": true");
        final MediaExportContractCatalog catalog = parseJson(json);
        assertTrue(catalog.forVersion("5.1.00").isEmpty());
    }

    @Test
    void parseRejectsUnassignedSlotGap() {
        final String json = validSingleProfileJson().replace("\"parameterCount\": 19", "\"parameterCount\": 20");
        final MediaExportContractCatalog catalog = parseJson(json);
        assertTrue(catalog.forVersion("5.1.00").isEmpty());
    }

    @Test
    void parseRejectsInvalidRenderContextSlotsAndLocalSlots() {
        // Out of bounds arg index
        assertTrue(parseJson(validSingleProfileJson()
                        .replace("\"showWatermarkArgIndex\": 4", "\"showWatermarkArgIndex\": 5"))
                .forVersion("5.1.00")
                .isEmpty());
        // Overlapping arg indices
        assertTrue(parseJson(validSingleProfileJson()
                        .replace("\"showWatermarkArgIndex\": 4", "\"showWatermarkArgIndex\": 3"))
                .forVersion("5.1.00")
                .isEmpty());
        // Unassigned renderContext slot gap
        assertTrue(parseJson(validSingleProfileJson().replace("\"parameterCount\": 5", "\"parameterCount\": 6"))
                .forVersion("5.1.00")
                .isEmpty());
        // physicsMotionSyncArgIndex != -1 when hasExtraBooleanArg is false
        assertTrue(parseJson(validSingleProfileJson()
                        .replaceFirst("\"physicsMotionSyncArgIndex\": -1", "\"physicsMotionSyncArgIndex\": 3"))
                .forVersion("5.1.00")
                .isEmpty());
        // Overlapping local slots
        assertTrue(parseJson(validSingleProfileJson()
                        .replace("\"showWatermarkLocalSlot\": 5", "\"showWatermarkLocalSlot\": 4"))
                .forVersion("5.1.00")
                .isEmpty());
        // Missing invertTransparentBackground fails closed
        assertTrue(parseJson(validSingleProfileJson().replace("        \"invertTransparentBackground\": true,\n", ""))
                .forVersion("5.1.00")
                .isEmpty());
    }

    @Test
    void parseRejectsOverlappingProfileVersionRanges() {
        final String json = """
                {
                  "format": "turboism.media-export-contracts/v1",
                  "schemaVersion": 1,
                  "profiles": [
                    {
                      "versions": "5.0.00..5.2.00",
                      "renderContext": {
                        "parameterCount": 5,
                        "hasExtraBooleanArg": false,
                        "sceneDocArgIndex": 0,
                        "widthArgIndex": 1,
                        "heightArgIndex": 2,
                        "physicsMotionSyncArgIndex": -1,
                        "physicsMotionSyncLocalSlot": -1,
                        "showCanvasBackgroundArgIndex": 3,
                        "showCanvasBackgroundLocalSlot": 4,
                        "invertTransparentBackground": true,
                        "showWatermarkArgIndex": 4,
                        "showWatermarkLocalSlot": 5
                      },
                      "gifExport": {
                        "parameterCount": 19,
                        "hasExtraBooleanArg": false,
                        "appCtrlArgIndex": 0,
                        "sceneDocArgIndex": 1,
                        "startFrameArgIndex": 2,
                        "endFrameArgIndex": 3,
                        "canvasArgIndex": 4,
                        "widthArgIndex": 5,
                        "heightArgIndex": 6,
                        "roundedFpsArgIndex": 7,
                        "outputFileArgIndex": 8,
                        "colorCountArgIndex": 9,
                        "ditherArgIndex": 10,
                        "loopCountArgIndex": 11,
                        "supersamplingArgIndex": 12,
                        "frameOptimizationArgIndex": 13,
                        "physicsMotionSyncArgIndex": -1,
                        "transparentBackgroundArgIndex": 14,
                        "transparentBackgroundLocalSlot": 14,
                        "fpsArgIndex": 15,
                        "progressMonitorArgIndex": 16,
                        "progressMonitorLocalSlot": 17,
                        "firstListArgIndex": 17,
                        "secondListArgIndex": 18
                      }
                    },
                    {
                      "versions": "5.2.00..5.3.05",
                      "renderContext": {
                        "parameterCount": 6,
                        "hasExtraBooleanArg": true,
                        "sceneDocArgIndex": 0,
                        "widthArgIndex": 1,
                        "heightArgIndex": 2,
                        "physicsMotionSyncArgIndex": 3,
                        "physicsMotionSyncLocalSlot": 4,
                        "showCanvasBackgroundArgIndex": 4,
                        "showCanvasBackgroundLocalSlot": 5,
                        "invertTransparentBackground": true,
                        "showWatermarkArgIndex": 5,
                        "showWatermarkLocalSlot": 6
                      },
                      "gifExport": {
                        "parameterCount": 20,
                        "hasExtraBooleanArg": true,
                        "appCtrlArgIndex": 0,
                        "sceneDocArgIndex": 1,
                        "startFrameArgIndex": 2,
                        "endFrameArgIndex": 3,
                        "canvasArgIndex": 4,
                        "widthArgIndex": 5,
                        "heightArgIndex": 6,
                        "roundedFpsArgIndex": 7,
                        "outputFileArgIndex": 8,
                        "colorCountArgIndex": 9,
                        "ditherArgIndex": 10,
                        "loopCountArgIndex": 11,
                        "supersamplingArgIndex": 12,
                        "frameOptimizationArgIndex": 13,
                        "physicsMotionSyncArgIndex": 14,
                        "transparentBackgroundArgIndex": 15,
                        "transparentBackgroundLocalSlot": 15,
                        "fpsArgIndex": 16,
                        "progressMonitorArgIndex": 17,
                        "progressMonitorLocalSlot": 18,
                        "firstListArgIndex": 18,
                        "secondListArgIndex": 19
                      }
                    }
                  ]
                }
                """;
        final MediaExportContractCatalog catalog = parseJson(json);
        assertTrue(catalog.forVersion("5.2.00").isEmpty());
    }

    @Test
    void forVersionHandlesLeadingZerosWhitespaceAndRejectsMalformedVersions() {
        final MediaExportContractCatalog catalog = MediaExportContractCatalog.instance();
        assertTrue(catalog.forVersion(" 5.01.03 ").isPresent());
        assertTrue(catalog.forVersion("5.3.5").isPresent());
        for (final String invalid : List.of("", "   ", "5.1", "5.1.03.1", "5.1.x", "-5.1.03", "5..03", "5.1.")) {
            assertTrue(
                    catalog.forVersion(invalid).isEmpty(),
                    "Expected malformed version to fail closed: '" + invalid + "'");
        }
        assertTrue(catalog.forVersion(null).isEmpty());
    }

    private static MediaExportContractCatalog parseJson(final String json) {
        return MediaExportContractCatalog.parse(new ByteArrayInputStream(json.getBytes(StandardCharsets.UTF_8)));
    }

    private static String validSingleProfileJson() {
        return """
                {
                  "format": "turboism.media-export-contracts/v1",
                  "schemaVersion": 1,
                  "profiles": [
                    {
                      "versions": "5.0.00..5.1.03",
                      "renderContext": {
                        "parameterCount": 5,
                        "hasExtraBooleanArg": false,
                        "sceneDocArgIndex": 0,
                        "widthArgIndex": 1,
                        "heightArgIndex": 2,
                        "physicsMotionSyncArgIndex": -1,
                        "physicsMotionSyncLocalSlot": -1,
                        "showCanvasBackgroundArgIndex": 3,
                        "showCanvasBackgroundLocalSlot": 4,
                        "invertTransparentBackground": true,
                        "showWatermarkArgIndex": 4,
                        "showWatermarkLocalSlot": 5
                      },
                      "gifExport": {
                        "parameterCount": 19,
                        "hasExtraBooleanArg": false,
                        "appCtrlArgIndex": 0,
                        "sceneDocArgIndex": 1,
                        "startFrameArgIndex": 2,
                        "endFrameArgIndex": 3,
                        "canvasArgIndex": 4,
                        "widthArgIndex": 5,
                        "heightArgIndex": 6,
                        "roundedFpsArgIndex": 7,
                        "outputFileArgIndex": 8,
                        "colorCountArgIndex": 9,
                        "ditherArgIndex": 10,
                        "loopCountArgIndex": 11,
                        "supersamplingArgIndex": 12,
                        "frameOptimizationArgIndex": 13,
                        "physicsMotionSyncArgIndex": -1,
                        "transparentBackgroundArgIndex": 14,
                        "transparentBackgroundLocalSlot": 14,
                        "fpsArgIndex": 15,
                        "progressMonitorArgIndex": 16,
                        "progressMonitorLocalSlot": 17,
                        "firstListArgIndex": 17,
                        "secondListArgIndex": 18
                      }
                    }
                  ]
                }
                """;
    }
}
