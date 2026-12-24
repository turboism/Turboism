package dev.turboism.sdk.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class EditorParameterizedStaticEvidenceTest {
    private static final Path CONTRACT_TSV =
            Path.of("..", "compatibility", "cubism", "editor-commands", "top-menu-parameterized-static-contract.tsv");
    private static final Path EVIDENCE_TSV = Path.of("api-contracts", "editor-parameterized-static-evidence.tsv");
    private static final Set<String> VALID_WAVES = Set.of("WAVE_0_BASELINE", "WAVE_1", "WAVE_2", "WAVE_3");
    private static final Set<String> DOMAIN_SERVICE_MAPPED = Set.of(
            "ADD_TIMELINE_MARKER",
            "AUTO_CREATE_FACE_DEFORMER",
            "AUTO_MOVE_FACE_DEFORMER",
            "BAKE_MOTION_SYNC",
            "BAKE_PHYSICS",
            "EXPORT_SCENE_AS_ANIMATED_GIF",
            "EXPORT_SCENE_AS_PNG",
            "EXPORT_SCENE_AS_VIDEO");

    @Test
    void bothParameterizedCatalogsStayInSyncAcrossAllReviewedReleases() throws IOException {
        List<String> contractLines = Files.readAllLines(CONTRACT_TSV);
        List<String> evidenceLines = Files.readAllLines(EVIDENCE_TSV);

        Map<String, Integer> contractCols = headerIndex(contractLines.get(0));
        Map<String, Integer> evidenceCols = headerIndex(evidenceLines.get(0));

        List<String> reviewedVersions =
                ReviewedVersions.since("5.0.00").stream().sorted().toList();
        assertEquals(21, reviewedVersions.size(), "expected 21 reviewed Cubism releases");
        assertEquals("5.0.00", reviewedVersions.get(0));
        assertEquals("5.3.05", reviewedVersions.get(reviewedVersions.size() - 1));

        for (String version : reviewedVersions) {
            String prefix = "v" + version.replace('.', '_');
            for (String suffix : List.of("_handler", "_delegate_owner", "_delegate_name", "_delegate_descriptor")) {
                String col = prefix + suffix;
                assertTrue(contractCols.containsKey(col), "contract TSV missing column " + col);
                assertTrue(evidenceCols.containsKey(col), "evidence TSV missing column " + col);
            }
        }

        Map<String, String[]> contractRows = indexRows(contractLines);
        Map<String, String[]> evidenceRows = indexRows(evidenceLines);

        assertEquals(EditorParameterizedCommand.values().length, contractRows.size());
        assertEquals(EditorParameterizedCommand.values().length, evidenceRows.size());

        int deliveryWave = contractCols.get("delivery_wave");
        int contractStatus = contractCols.get("contract_status");
        int productionStatus = contractCols.get("production_status");
        int contractReason = contractCols.get("reason");

        int evidenceContractStatus = evidenceCols.get("contract_status");
        int evidenceProductionStatus = evidenceCols.get("production_status");
        int evidenceReason = evidenceCols.get("reason");

        for (EditorParameterizedCommand command : EditorParameterizedCommand.values()) {
            String[] contractRow = contractRows.get(command.name());
            String[] evidenceRow = evidenceRows.get(command.name());
            assertNotNull(contractRow, "contract TSV missing " + command.name());
            assertNotNull(evidenceRow, "evidence TSV missing " + command.name());

            assertTrue(
                    VALID_WAVES.contains(contractRow[deliveryWave]),
                    command.name() + " wave=" + contractRow[deliveryWave]);

            String expectedContractStatus = command.availability().name();
            assertEquals(expectedContractStatus, contractRow[contractStatus], command.name());
            assertEquals(expectedContractStatus, evidenceRow[evidenceContractStatus], command.name());

            String expectedProductionStatus;
            if (command.availability() == EditorParameterizedCommand.Availability.TYPED_CONTRACT_VERIFIED) {
                List<String> supported =
                        reviewedVersions.stream().filter(command::supports).toList();
                assertFalse(supported.isEmpty(), command.name() + " has no supported versions");
                expectedProductionStatus = "ENABLED_" + supported.get(0) + "_" + supported.get(supported.size() - 1);
            } else {
                expectedProductionStatus = "UNAVAILABLE";
            }
            assertEquals(expectedProductionStatus, contractRow[productionStatus], command.name());
            assertEquals(expectedProductionStatus, evidenceRow[evidenceProductionStatus], command.name());
            assertEquals(contractRow[contractReason], evidenceRow[evidenceReason], command.name());
            assertFalse(contractRow[contractReason].isBlank(), command.name());

            if (DOMAIN_SERVICE_MAPPED.contains(command.name())) {
                assertTrue(
                        contractRow[contractReason].contains("canonical domain API:"),
                        command.name() + " must document canonical domain API");
            }

            assertFalse(
                    Arrays.stream(contractRow)
                            .anyMatch(value -> value.contains("java.awt") || value.contains("javax.swing")),
                    command.name());
            assertFalse(
                    Arrays.stream(evidenceRow)
                            .anyMatch(value -> value.contains("java.awt") || value.contains("javax.swing")),
                    command.name());
        }

        // Explicit regression checks for previously drifted entries.
        assertEquals("TYPED_CONTRACT_VERIFIED", contractRows.get("CREATE_SCENE_FROM_SOUNDS")[contractStatus]);
        assertEquals("ENABLED_5.0.00_5.3.05", contractRows.get("CREATE_SCENE_FROM_SOUNDS")[productionStatus]);
        assertEquals("ENABLED_5.1.00_5.3.05", contractRows.get("EXTERNAL_APP_SETTING")[productionStatus]);
        assertEquals("ENABLED_5.0.00_5.3.05", contractRows.get("GRID_SETTING")[productionStatus]);
        assertEquals("ENABLED_5.0.00_5.3.05", contractRows.get("MODEL_SETTING")[productionStatus]);
        assertEquals("ENABLED_5.0.00_5.3.05", contractRows.get("RESIZE_MODEL_DOCUMENT")[productionStatus]);
        assertEquals("TYPED_CONTRACT_VERIFIED", contractRows.get("MODELING_STATISTICS")[contractStatus]);
        assertEquals("ENABLED_5.0.00_5.3.05", contractRows.get("MODELING_STATISTICS")[productionStatus]);
        for (String resolvedId :
                List.of("CONVERT_ID_MODEL", "VALIDATE_DEFORMER_DIALOG", "VALIDATE_PARAMETER_MAPPING_DIALOG")) {
            assertEquals("TYPED_CONTRACT_VERIFIED", contractRows.get(resolvedId)[contractStatus], resolvedId);
            assertEquals("ENABLED_5.0.00_5.3.05", contractRows.get(resolvedId)[productionStatus], resolvedId);
            assertFalse(
                    Arrays.asList(contractRows.get(resolvedId)).contains("UNRESOLVED"),
                    resolvedId + " must not contain UNRESOLVED entries");
        }
    }

    private static Map<String, Integer> headerIndex(final String headerLine) {
        String[] header = headerLine.split("\\t", -1);
        Map<String, Integer> columns = new HashMap<>();
        for (int i = 0; i < header.length; i++) {
            columns.put(header[i], i);
        }
        return columns;
    }

    private static Map<String, String[]> indexRows(final List<String> lines) {
        return lines.stream()
                .skip(1)
                .map(line -> line.split("\\t", -1))
                .collect(Collectors.toMap(values -> values[0], Function.identity()));
    }
}
