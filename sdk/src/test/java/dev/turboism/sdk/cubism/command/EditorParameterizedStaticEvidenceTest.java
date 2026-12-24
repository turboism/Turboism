package dev.turboism.sdk.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class EditorParameterizedStaticEvidenceTest {
    @Test
    void everyParameterizedCommandHasAnExplicitFailClosedEvidenceRow() throws IOException {
        Path evidence = Path.of(
                "..", "compatibility", "cubism", "editor-commands", "top-menu-parameterized-static-contract.tsv");
        java.util.List<String> lines = Files.lines(evidence).toList();
        String[] header = lines.get(0).split("\\t", -1);
        Map<String, Integer> columns = new java.util.HashMap<>();
        for (int i = 0; i < header.length; i++) columns.put(header[i], i);
        int deliveryWave = columns.get("delivery_wave");
        int contractStatus = columns.get("contract_status");
        int productionStatus = columns.get("production_status");
        Map<String, String[]> rows = lines.stream()
                .skip(1)
                .map(line -> line.split("\\t", -1))
                .collect(Collectors.toMap(values -> values[0], Function.identity()));

        java.util.Set<String> validWaves = java.util.Set.of("WAVE_0_BASELINE", "WAVE_1", "WAVE_2", "WAVE_3");
        java.util.Set<String> baselineEnabled =
                java.util.Set.of("EXTERNAL_APP_SETTING", "GRID_SETTING", "MODEL_SETTING", "RESIZE_MODEL_DOCUMENT");
        java.util.Set<String> wave1Enabled =
                java.util.Set.of("EXPORT_MODEL_AS_PNG", "EXPORT_MODEL_AS_PSD", "MODELING_REFLECTION", "NEW_ANIMATION");
        java.util.Set<String> wave3Cubism52Enabled = java.util.Set.of("PARAM_CTRL_CALC_ORDER_SETTING_DIALOG");

        assertEquals(EditorParameterizedCommand.values().length, rows.size());
        for (EditorParameterizedCommand command : EditorParameterizedCommand.values()) {
            String[] row = rows.get(command.name());
            assertFalse(row == null, command.name());
            assertFalse(row[contractStatus].isBlank(), command.name());
            assertFalse(!validWaves.contains(row[deliveryWave]), command.name() + " wave=" + row[deliveryWave]);
            if (baselineEnabled.contains(command.name())) {
                assertEquals("WAVE_0_BASELINE", row[deliveryWave], command.name());
                assertEquals("ENABLED_5.2.03_5.3.02", row[productionStatus], command.name());
            } else if (wave1Enabled.contains(command.name())) {
                assertEquals("WAVE_1", row[deliveryWave], command.name());
                assertEquals("ENABLED_5.0.00_5.3.05", row[productionStatus], command.name());
            } else if (wave3Cubism52Enabled.contains(command.name())) {
                assertEquals("WAVE_3", row[deliveryWave], command.name());
                assertEquals("ENABLED_5.2.00_5.3.05", row[productionStatus], command.name());
            } else {
                assertEquals("UNAVAILABLE", row[productionStatus], command.name());
            }
            assertFalse(
                    Arrays.stream(row).anyMatch(value -> value.contains("java.awt") || value.contains("javax.swing")));
        }
        for (String id : java.util.List.of(
                "EXPORT_MODEL_AS_PNG",
                "EXPORT_MODEL_AS_PSD",
                "EXTERNAL_APP_SETTING",
                "GRID_SETTING",
                "MODELING_REFLECTION",
                "MODEL_SETTING",
                "MODELING_STATISTICS",
                "NEW_ANIMATION",
                "PARAM_CTRL_CALC_ORDER_SETTING_DIALOG",
                "RESIZE_MODEL_DOCUMENT")) {
            assertEquals("TYPED_CONTRACT_VERIFIED", rows.get(id)[contractStatus]);
        }
    }
}
