package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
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
        final MediaExportContractCatalog.GifExportContract gif19 = v51.get().gifExport();
        assertEquals(19, gif19.parameterCount());
        assertEquals(0, gif19.appCtrlArgIndex());
        assertEquals(1, gif19.sceneDocArgIndex());
        assertEquals(4, gif19.canvasArgIndex());
        assertEquals(7, gif19.roundedFpsArgIndex());
        assertEquals(8, gif19.outputFileArgIndex());
        assertEquals(9, gif19.loopCountArgIndex());
        assertEquals(11, gif19.qualityArgIndex());
        assertEquals(List.of(10, 12, 13), gif19.falseFlagArgIndices());
        assertEquals(14, gif19.transparentBackgroundArgIndex());
        assertEquals(15, gif19.fpsArgIndex());
        assertEquals(16, gif19.progressMonitorArgIndex());
        assertEquals(17, gif19.firstListArgIndex());
        assertEquals(18, gif19.secondListArgIndex());

        final Optional<MediaExportContractCatalog.MediaExportProfile> v53 =
                MediaExportContractCatalog.instance().forVersion("5.3.05");
        assertTrue(v53.isPresent());
        final MediaExportContractCatalog.GifExportContract gif20 = v53.get().gifExport();
        assertEquals(20, gif20.parameterCount());
        assertEquals(List.of(10, 12, 13, 14), gif20.falseFlagArgIndices());
        assertEquals(15, gif20.transparentBackgroundArgIndex());
        assertEquals(16, gif20.fpsArgIndex());
        assertEquals(17, gif20.progressMonitorArgIndex());
        assertEquals(18, gif20.firstListArgIndex());
        assertEquals(19, gif20.secondListArgIndex());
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
    void parseRejectsDuplicateFalseFlagIndex() {
        final String json = validSingleProfileJson()
                .replace("\"falseFlagArgIndices\": [10, 12, 13]", "\"falseFlagArgIndices\": [10, 12, 12]");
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
    void parseRejectsOverlappingProfileVersionRanges() {
        final String json = """
                {
                  "format": "turboism.media-export-contracts/v1",
                  "schemaVersion": 1,
                  "profiles": [
                    {
                      "versions": "5.0.00..5.2.00",
                      "renderContext": { "hasExtraBooleanArg": false },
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
                        "loopCountArgIndex": 9,
                        "qualityArgIndex": 11,
                        "falseFlagArgIndices": [10, 12, 13],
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
                      "renderContext": { "hasExtraBooleanArg": true },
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
                        "loopCountArgIndex": 9,
                        "qualityArgIndex": 11,
                        "falseFlagArgIndices": [10, 12, 13, 14],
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
                      "renderContext": { "hasExtraBooleanArg": false },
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
                        "loopCountArgIndex": 9,
                        "qualityArgIndex": 11,
                        "falseFlagArgIndices": [10, 12, 13],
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
