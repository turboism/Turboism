package dev.turboism.automesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmParameterDescriptor;
import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmPreset;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshAlgorithm;
import dev.turboism.sdk.cubism.mesh.automesh.AutoMeshResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Contracts of the native selector state: session delegation, canonical values, preset identity. */
class AutoMeshSelectionStateTest {

    private static final AlgorithmParameterDescriptor.DoubleParameter SCALE =
            new AlgorithmParameterDescriptor.DoubleParameter("scale", "Scale", "", 0.0d, 2.0d, 0.1d, 2, 1.0d);
    private static final AlgorithmParameterDescriptor.IntParameter DENSITY =
            new AlgorithmParameterDescriptor.IntParameter("density", "Density", "", 1, 9, 2, 3);
    private static final AlgorithmPreset FINE = new AlgorithmPreset("Fine", Map.of("scale", "1.20"));

    private final AutoMeshAlgorithmCatalog catalog = new AutoMeshAlgorithmCatalog();
    private final AutoMeshSelectionState selection = new AutoMeshSelectionState(catalog);
    private final AutoMeshAlgorithm algorithm = algorithm();

    @TempDir
    Path directory;

    @Test
    void selectionDelegatesToTheSessionCatalog() {
        catalog.register(algorithm, "plugin.test", 1L, () -> true);

        selection.selectAlgorithm(algorithm.id());
        assertEquals(Optional.of("mesh"), selection.selectedAlgorithmId());

        selection.selectAlgorithm(AutoMeshAlgorithm.NATIVE_ALGORITHM_ID);
        assertFalse(selection.selectedAlgorithmId().isPresent());
    }

    @Test
    void presetSelectionResolvesCanonicalValuesAndDeclaredDefaults() {
        selection.selectPreset(algorithm, FINE.name());

        assertEquals(Optional.of("Fine"), selection.selectedPresetName(algorithm.id()));
        assertEquals(Map.of("scale", "1.2", "density", "3"), selection.parameterValues(algorithm));
        assertThrows(IllegalArgumentException.class, () -> selection.selectPreset(algorithm, "Missing"));
    }

    @Test
    void editingASelectedPresetUpdatesWorkingValuesWithoutMutatingPreset() {
        selection.selectPreset(algorithm, FINE.name());
        selection.setParameterValue(algorithm, "density", "9");

        assertEquals(
                Optional.of(FINE.name()),
                selection.selectedPresetName(algorithm.id()),
                "an edit keeps the selected preset chosen as the overwrite target");
        assertEquals(Optional.of(FINE.name()), selection.overwritePresetName(algorithm.id()));
        assertEquals(Map.of("scale", "1.2", "density", "9"), selection.parameterValues(algorithm));
        assertEquals(
                "1.20",
                selection.presets(algorithm).get(0).values().get("scale"),
                "a working edit must not mutate the saved preset before manual save");
        assertFalse(selection.presets(algorithm).get(0).values().containsKey("density"));
        assertThrows(IllegalArgumentException.class, () -> selection.setParameterValue(algorithm, "density", "4"));
        assertThrows(IllegalArgumentException.class, () -> selection.setParameterValue(algorithm, "unknown", "1"));
    }

    @Test
    void selectingAnAlgorithmChoosesItsFirstPresetWhenNoneWasChosen() {
        catalog.register(algorithm, "plugin.test", 1L, () -> true);
        final AutoMeshSelectionState session = new AutoMeshSelectionState(catalog);

        session.selectAlgorithm(algorithm.id());

        assertEquals(Optional.of(FINE.name()), session.selectedPresetName(algorithm.id()));
        assertEquals(Map.of("scale", "1.2", "density", "3"), session.parameterValues(algorithm));
    }

    private AutoMeshAlgorithm algorithm() {
        return new AutoMeshAlgorithm(
                "mesh",
                "Mesh",
                "",
                List.of(SCALE, DENSITY),
                List.of(FINE),
                (request, cancellation) -> AutoMeshResult.Cancelled.INSTANCE);
    }

    @Test
    void savingAPresetAppendsItAndSelectsIt() {
        final AlgorithmPreset saved = selection.savePreset(algorithm, "  My preset  ", Map.of("density", "9"));

        assertEquals("My preset", saved.name(), "the name must be trimmed");
        assertEquals(Map.of("scale", "1", "density", "9"), saved.values(), "a saved preset is complete");
        assertEquals(
                List.of("Fine", "My preset"),
                selection.presets(algorithm).stream().map(AlgorithmPreset::name).toList(),
                "a new preset appends after the declared ones");
        assertEquals(Optional.of("My preset"), selection.selectedPresetName(algorithm.id()));
        assertEquals("9", selection.parameterValues(algorithm).get("density"));
    }

    @Test
    void savingAPresetOfAnExistingNameReplacesItInPlace() {
        selection.savePreset(algorithm, "Mine", Map.of("density", "3"));
        selection.savePreset(algorithm, "Mine", Map.of("density", "7"));

        final List<AlgorithmPreset> presets = selection.presets(algorithm);
        assertEquals(2, presets.size(), "replacing a preset must not duplicate it");
        assertEquals("7", presets.get(1).values().get("density"));
    }

    @Test
    void aBlankPresetNameIsRefused() {
        assertThrows(IllegalArgumentException.class, () -> selection.savePreset(algorithm, "  ", Map.of()));
        assertThrows(IllegalArgumentException.class, () -> selection.renamePreset(algorithm, "Fine", null));
    }

    @Test
    void renamingKeepsTheValuesAndTheSelection() {
        selection.selectPreset(algorithm, FINE.name());

        final AlgorithmPreset renamed = selection.renamePreset(algorithm, FINE.name(), "Renamed");

        assertEquals(Map.of("scale", "1.20"), renamed.values(), "renaming must keep the stored values");
        assertEquals(Optional.of("Renamed"), selection.selectedPresetName(algorithm.id()));
        assertEquals(
                List.of("Renamed"),
                selection.presets(algorithm).stream().map(AlgorithmPreset::name).toList());
        assertThrows(IllegalArgumentException.class, () -> selection.renamePreset(algorithm, "Absent", "Other"));
    }

    @Test
    void renamingOntoAnotherPresetNameIsRefused() {
        selection.savePreset(algorithm, "Second", Map.of());

        assertThrows(IllegalArgumentException.class, () -> selection.renamePreset(algorithm, "Second", FINE.name()));
        assertEquals(2, selection.presets(algorithm).size(), "a refused rename must change nothing");
    }

    @Test
    void deletingTheSelectedPresetSelectsItsNeighbour() {
        selection.selectPreset(algorithm, FINE.name());
        selection.savePreset(algorithm, "Second", Map.of("density", "5"));
        selection.selectPreset(algorithm, "Second");

        assertTrue(selection.deletePreset(algorithm, "Second"));
        assertEquals(Optional.of("Fine"), selection.selectedPresetName(algorithm.id()));
        assertEquals("1.2", selection.parameterValues(algorithm).get("scale"));
        assertFalse(selection.deletePreset(algorithm, "Second"), "a second delete finds nothing");
    }

    @Test
    void deletingAnEditedSelectedPresetSelectsItsNeighbour() {
        selection.savePreset(algorithm, "Second", Map.of("density", "5"));
        selection.selectPreset(algorithm, "Second");
        selection.setParameterValue(algorithm, "density", "7");

        assertEquals(Optional.of("Second"), selection.selectedPresetName(algorithm.id()));
        assertEquals(Optional.of("Second"), selection.overwritePresetName(algorithm.id()));
        assertTrue(selection.deletePreset(algorithm, "Second"));
        assertEquals(Optional.of(FINE.name()), selection.selectedPresetName(algorithm.id()));
        assertEquals(Optional.of(FINE.name()), selection.overwritePresetName(algorithm.id()));
    }

    @Test
    void deletingTheLastPresetLeavesNoSelection() {
        selection.selectPreset(algorithm, FINE.name());

        assertTrue(selection.deletePreset(algorithm, FINE.name()));
        assertTrue(selection.presets(algorithm).isEmpty(), "a customized empty list stays empty");
        assertFalse(selection.selectedPresetName(algorithm.id()).isPresent());
    }

    @Test
    void restoringDefaultsReturnsTheDeclaredListAndSelectsItsFirstEntry() {
        selection.savePreset(algorithm, "Mine", Map.of("density", "9"));

        final List<AlgorithmPreset> restored = selection.restoreDefaultPresets(algorithm);

        assertEquals(
                List.of("Fine"), restored.stream().map(AlgorithmPreset::name).toList());
        assertEquals(Optional.of("Fine"), selection.selectedPresetName(algorithm.id()));
    }

    @Test
    void anAlgorithmWithoutPresetsRestoresToNoSelection() {
        final AutoMeshAlgorithm bare = new AutoMeshAlgorithm(
                "bare",
                "Bare",
                "",
                List.of(DENSITY),
                List.of(),
                (request, cancellation) -> AutoMeshResult.Cancelled.INSTANCE);
        selection.selectPreset(algorithm, FINE.name());

        assertTrue(selection.restoreDefaultPresets(bare).isEmpty());
        assertFalse(selection.selectedPresetName(bare.id()).isPresent());
    }

    @Test
    void storingAWholeValueSetUpdatesWorkingValuesWithoutMutatingPreset() {
        selection.selectPreset(algorithm, FINE.name());

        selection.setParameterValues(algorithm, selection.parameterValues(algorithm));
        assertEquals(Optional.of("Fine"), selection.selectedPresetName(algorithm.id()));

        selection.setParameterValues(algorithm, Map.of("density", "5"));
        assertEquals(
                Optional.of("Fine"),
                selection.selectedPresetName(algorithm.id()),
                "a working value set keeps the selected preset selected");
        assertEquals(Map.of("scale", "1", "density", "5"), selection.parameterValues(algorithm));
        assertFalse(
                selection.presets(algorithm).get(0).values().containsKey("density"),
                "storing working values must leave the preset untouched until manual save");
    }

    @Test
    void aStoredParameterTheSchemaNoLongerDeclaresNeverBreaksTheValueSet() {
        selection.setParameterValue(algorithm, "density", "9");
        final AutoMeshAlgorithm narrow = new AutoMeshAlgorithm(
                "mesh",
                "Mesh",
                "",
                List.of(DENSITY),
                List.of(),
                (request, cancellation) -> AutoMeshResult.Cancelled.INSTANCE);

        assertEquals(
                Map.of("density", "9"),
                selection.parameterValues(narrow),
                "an undeclared persisted value must be dropped instead of failing the set");
    }

    @Test
    void aStoredPresetIsSanitizedAgainstTheLiveSchema() {
        selection.savePreset(algorithm, "Wide", Map.of("scale", "1.5", "density", "9"));
        final AutoMeshAlgorithm narrow = new AutoMeshAlgorithm(
                "mesh",
                "Mesh",
                "",
                List.of(DENSITY),
                List.of(),
                (request, cancellation) -> AutoMeshResult.Cancelled.INSTANCE);

        final List<AlgorithmPreset> presets = selection.presets(narrow);

        assertEquals(
                List.of("Wide"), presets.stream().map(AlgorithmPreset::name).toList());
        assertEquals(Map.of("density", "9"), presets.get(0).values());
    }

    @Test
    void editingParametersStaysInMemoryUntilPresetIsManuallySaved() {
        final Path xml = directory.resolve("automesh-presets.xml");
        final AutoMeshPresetStore store = new AutoMeshPresetStore(xml, message -> {});
        final AutoMeshSelectionState first = new AutoMeshSelectionState(catalog, store);

        first.selectPreset(algorithm, FINE.name());
        first.setParameterValue(algorithm, "density", "9");
        first.setParameterValues(algorithm, Map.of("scale", "1.4", "density", "7"));

        assertEquals(Map.of("scale", "1.4", "density", "7"), first.parameterValues(algorithm));
        assertFalse(Files.exists(xml), "parameter edits and preset selection must not write the preset file");

        first.savePreset(algorithm, FINE.name(), first.parameterValues(algorithm));

        assertTrue(Files.exists(xml), "manual preset save must write the preset file");
        assertEquals(
                "7",
                new AutoMeshSelectionState(catalog, store)
                        .parameterValues(algorithm)
                        .get("density"),
                "the next session must read the manually saved preset");
    }

    @Test
    void manuallySavingASelectedPresetSurvivesASecondSession() throws Exception {
        final Path xmlPath = directory.resolve("automesh-presets.xml");
        final AutoMeshPresetStore store = new AutoMeshPresetStore(xmlPath, message -> {});
        final AutoMeshSelectionState first = new AutoMeshSelectionState(catalog, store);
        first.selectPreset(algorithm, FINE.name());
        first.setParameterValues(algorithm, Map.of("scale", "1.4", "density", "7"));
        assertFalse(Files.exists(xmlPath), "editing without saving must not persist");

        first.savePreset(algorithm, FINE.name(), first.parameterValues(algorithm));
        final String xml = Files.readString(xmlPath);
        assertTrue(
                xml.contains("<d xs.n=\"value\">1.4</d>"),
                "the selection state must persist descriptor-declared decimal types");
        assertTrue(xml.contains("<i xs.n=\"value\">7</i>"));

        final AutoMeshSelectionState second = new AutoMeshSelectionState(catalog, store);

        assertEquals(Optional.of(FINE.name()), second.selectedPresetName(algorithm.id()));
        assertEquals(Map.of("scale", "1.4", "density", "7"), second.parameterValues(algorithm));
        assertEquals("7", second.presets(algorithm).get(0).values().get("density"));
    }

    @Test
    void migratedLegacyDecimalIsRewrittenWithSchemaTypeAfterPluginsLoad() throws Exception {
        catalog.register(algorithm, "plugin.test", 1L, () -> true);
        final Path legacy = directory.resolve("automesh-presets.properties");
        final Path xml = directory.resolve("automesh-presets.xml");
        Files.writeString(
                legacy,
                "version=1\n"
                        + "algorithm.mesh.customized=true\n"
                        + "algorithm.mesh.selectedPreset=Fine\n"
                        + "algorithm.mesh.preset.0.name=Fine\n"
                        + "algorithm.mesh.preset.0.value.scale=1\n"
                        + "algorithm.mesh.preset.0.value.density=3\n"
                        + "algorithm.mesh.value.scale=1\n"
                        + "algorithm.mesh.value.density=3\n");
        final AutoMeshPresetStore store = new AutoMeshPresetStore(xml, legacy, message -> {});
        final AutoMeshSelectionState state = new AutoMeshSelectionState(catalog, store);

        state.flushLegacyMigration();

        final String body = Files.readString(xml);
        assertTrue(
                body.contains("<entry><s xs.n=\"key\">scale</s><d xs.n=\"value\">1</d></entry>"),
                "a decimal descriptor must rewrite a migrated integral value as <d>");
        assertTrue(body.contains("<entry><s xs.n=\"key\">density</s><i xs.n=\"value\">3</i></entry>"));
    }

    @Test
    void nestedParameterValuesPersistAsTypedXmlAndReload() throws Exception {
        final AutoMeshAlgorithm nested = new AutoMeshAlgorithm(
                "nested",
                "Nested",
                "",
                List.of(
                        new AlgorithmParameterDescriptor.ObjectParameter(
                                "config",
                                "Config",
                                "",
                                List.of(
                                        new AlgorithmParameterDescriptor.IntParameter(
                                                "threshold", "Threshold", "", 1, 10, 1, 5),
                                        new AlgorithmParameterDescriptor.DoubleParameter(
                                                "weight", "Weight", "", 0.0d, 10.0d, 0.1d, 1, 2.0d),
                                        new AlgorithmParameterDescriptor.TextParameter(
                                                "label", "Label", "", 16, "ok"))),
                        new AlgorithmParameterDescriptor.ArrayParameter(
                                "samples",
                                "Samples",
                                "",
                                new AlgorithmParameterDescriptor.IntParameter("item", "Item", "", 0, 9, 1, 1),
                                0,
                                4,
                                "[1,2]"),
                        new AlgorithmParameterDescriptor.MapParameter(
                                "weights",
                                "Weights",
                                "",
                                new AlgorithmParameterDescriptor.DoubleParameter(
                                        "value", "Value", "", 0.0d, 10.0d, 0.1d, 1, 1.5d),
                                4,
                                "{\"a\":1.5,\"b\":2.0}")),
                List.of(new AlgorithmPreset("Base", Map.of())),
                (request, cancellation) -> AutoMeshResult.Cancelled.INSTANCE);
        catalog.register(nested, "plugin.test", 1L, () -> true);
        final Path xml = directory.resolve("automesh-presets.xml");
        final AutoMeshPresetStore store = new AutoMeshPresetStore(xml, message -> {});
        final AutoMeshSelectionState state = new AutoMeshSelectionState(catalog, store);

        state.selectAlgorithm(nested.id());
        state.setParameterValue(nested, "config", "{\"threshold\":7}");
        assertFalse(Files.exists(xml), "editing nested parameters must not write until manual preset save");
        state.savePreset(nested, "Base", state.parameterValues(nested));

        final String xmlText = Files.readString(xml);
        assertTrue(xmlText.contains("<linked_map xs.n=\"value\" count=\"3\">"));
        assertTrue(xmlText.contains("<entry><s xs.n=\"key\">threshold</s><i xs.n=\"value\">7</i></entry>"));
        assertTrue(xmlText.contains("<entry><s xs.n=\"key\">weight</s><d xs.n=\"value\">2</d></entry>"));
        assertTrue(xmlText.contains("<array_list xs.n=\"value\" count=\"2\">"));
        assertTrue(xmlText.contains("<entry><s xs.n=\"key\">b</s><d xs.n=\"value\">2</d></entry>"));

        final AutoMeshSelectionState reloaded = new AutoMeshSelectionState(catalog, store);

        assertEquals(
                Map.of(
                        "config", "{\"threshold\":7,\"weight\":2,\"label\":\"ok\"}",
                        "samples", "[1,2]",
                        "weights", "{\"a\":1.5,\"b\":2}"),
                reloaded.parameterValues(nested));
    }

    @Test
    void presetListAndSelectionSurviveASecondSession() {
        final AutoMeshPresetStore store =
                new AutoMeshPresetStore(directory.resolve("automesh-presets.xml"), message -> {});
        final AutoMeshSelectionState first = new AutoMeshSelectionState(catalog, store);
        first.savePreset(algorithm, "Mine", Map.of("density", "7"));
        first.selectPreset(algorithm, "Mine");

        final AutoMeshSelectionState second = new AutoMeshSelectionState(catalog, store);

        assertEquals(
                List.of("Fine", "Mine"),
                second.presets(algorithm).stream().map(AlgorithmPreset::name).toList(),
                "a restarted session must offer the user's list");
        assertEquals(Optional.of("Mine"), second.selectedPresetName(algorithm.id()));
        assertEquals("7", second.parameterValues(algorithm).get("density"));
    }
}
