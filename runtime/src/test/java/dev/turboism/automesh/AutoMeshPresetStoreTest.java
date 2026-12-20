package dev.turboism.automesh;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmPreset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Contracts of the preset file: native-style XML, typed values, lossless round trip and fail-open
 * reads.
 */
class AutoMeshPresetStoreTest {

    private static final String ALGORITHM_ID = "turbo-mesh.region";
    private static final String UNICODE_PRESET = "高密度 プリセット & <xml> \"quotes\"";
    private static final String FILE_NAME = "automesh-presets.xml";
    private static final String LEGACY_FILE_NAME = "automesh-presets.properties";
    private static final String TEXT_VALUE = "fast & <safe>";
    private static final int OVERSIZED_PADDING_BYTES = (int) AutoMeshPresetStore.MAX_BYTES + 1;

    @TempDir
    Path directory;

    private final List<String> diagnostics = new ArrayList<>();

    @Test
    void everyIdentifierAndNameSurvivesATypedXmlRoundTrip() throws Exception {
        final AutoMeshPresetStore store = store();
        final Map<String, String> values = Map.of(
                "edge.density", "96",
                "weld", "false",
                "ratio", "1.5",
                "mode", TEXT_VALUE);
        final AutoMeshPresetStore.Snapshot snapshot = new AutoMeshPresetStore.Snapshot(Map.of(
                ALGORITHM_ID,
                new AutoMeshPresetStore.AlgorithmState(
                        true,
                        List.of(new AlgorithmPreset(UNICODE_PRESET, values)),
                        Optional.of(UNICODE_PRESET),
                        values)));

        store.save(snapshot, valueTypes());

        assertEquals(snapshot.algorithms(), store.load().algorithms(), "a stored state must read back unchanged");
        final String xml = Files.readString(directory.resolve(FILE_NAME));
        assertTrue(xml.startsWith("<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<?version SerializeFormatVersion:2?>"));
        assertTrue(xml.contains("<shared />"));
        assertTrue(xml.contains("<root>"));
        assertTrue(xml.contains("<main>"));
        assertTrue(xml.contains("<s xs.n=\"algorithmId\">" + ALGORITHM_ID + "</s>"));
        assertTrue(xml.contains("<i xs.n=\"value\">96</i>"));
        assertTrue(xml.contains("<b xs.n=\"value\">false</b>"));
        assertTrue(xml.contains("<d xs.n=\"value\">1.5</d>"));
        assertTrue(xml.contains("&amp;"));
        assertTrue(xml.contains("&lt;xml&gt;"));
        assertTrue(diagnostics.isEmpty(), "a clean write and read must report nothing, got: " + diagnostics);
    }

    @Test
    void aDecimalParameterWithIntegralTextStaysTypedAsDecimal() throws Exception {
        final AutoMeshPresetStore store = store();
        final AutoMeshPresetStore.Snapshot snapshot = new AutoMeshPresetStore.Snapshot(Map.of(
                ALGORITHM_ID,
                new AutoMeshPresetStore.AlgorithmState(false, List.of(), Optional.empty(), Map.of("ratio", "24"))));

        store.save(snapshot, Map.of(ALGORITHM_ID, Map.of("ratio", scalar(AutoMeshPresetStore.ValueType.DECIMAL))));

        final String xml = Files.readString(directory.resolve(FILE_NAME));
        assertTrue(
                xml.contains("<entry><s xs.n=\"key\">ratio</s><d xs.n=\"value\">24</d></entry>"),
                "a decimal descriptor must keep its <d> tag even when canonical text has no fractional part");
        assertEquals("24", store.load().algorithms().get(ALGORITHM_ID).values().get("ratio"));
    }

    @Test
    void aMissingFileAnswersAnEmptySnapshot() {
        assertTrue(store().load().algorithms().isEmpty(), "an absent file means no customization yet");
        assertTrue(diagnostics.isEmpty(), "an absent file is not a problem");
    }

    @Test
    void aSymlinkedFileIsRefusedWithOneDiagnostic() throws Exception {
        final Path real = directory.resolve("elsewhere.xml");
        Files.writeString(real, "<?xml version=\"1.0\"?><root><shared /><main /></root>", StandardCharsets.UTF_8);
        final Path link = directory.resolve(FILE_NAME);
        Files.createSymbolicLink(link, real);

        assertTrue(new AutoMeshPresetStore(link, diagnostics::add)
                .load()
                .algorithms()
                .isEmpty());
        assertEquals(1, diagnostics.size(), "one refused read reports exactly one line");
    }

    @Test
    void anOversizedFileIsRefusedWithOneDiagnostic() throws Exception {
        final Path file = directory.resolve(FILE_NAME);
        Files.write(file, new byte[OVERSIZED_PADDING_BYTES]);

        assertTrue(new AutoMeshPresetStore(file, diagnostics::add)
                .load()
                .algorithms()
                .isEmpty());
        assertEquals(1, diagnostics.size(), "one refused read reports exactly one line");
    }

    @Test
    void aMalformedEntryIsSkippedWhileTheRestStaysReadable() throws Exception {
        final Path file = directory.resolve(FILE_NAME);
        Files.writeString(
                file,
                "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                        + "<?version SerializeFormatVersion:2?>\n"
                        + "<root><shared /><main><AutoMeshPresetStore>\n"
                        + "<i xs.n=\"version\">1</i>\n"
                        + "<linked_map xs.n=\"algorithms\" count=\"2\">\n"
                        + "  <AlgorithmState><b xs.n=\"customized\">true</b></AlgorithmState>\n"
                        + "  <AlgorithmState>\n"
                        + "    <s xs.n=\"algorithmId\">" + ALGORITHM_ID + "</s>\n"
                        + "    <b xs.n=\"customized\">false</b>\n"
                        + "    <s xs.n=\"selectedPreset\">Fine</s>\n"
                        + "    <linked_map xs.n=\"values\">\n"
                        + "      <entry><s xs.n=\"key\">ratio</s><d xs.n=\"value\">1.5</d></entry>\n"
                        + "    </linked_map>\n"
                        + "  </AlgorithmState>\n"
                        + "</linked_map>\n"
                        + "</AutoMeshPresetStore></main></root>\n",
                StandardCharsets.UTF_8);

        final AutoMeshPresetStore.Snapshot snapshot = new AutoMeshPresetStore(file, diagnostics::add).load();

        assertEquals(
                Optional.of("Fine"),
                snapshot.algorithms().get(ALGORITHM_ID).selectedPreset(),
                "the readable entry must survive a corrupt neighbour");
        assertEquals("1.5", snapshot.algorithms().get(ALGORITHM_ID).values().get("ratio"));
        assertEquals(1, diagnostics.size(), "the corrupt entry reports exactly one line");
    }

    @Test
    void legacyPropertiesMigrateToNativeStyleXml() throws Exception {
        final Path legacy = directory.resolve(LEGACY_FILE_NAME);
        Files.writeString(
                legacy,
                "version=1\n"
                        + "algorithm.turbo-mesh%2Eregion.customized=true\n"
                        + "algorithm.turbo-mesh%2Eregion.selectedPreset=Fine\n"
                        + "algorithm.turbo-mesh%2Eregion.preset.0.name=Mine\n"
                        + "algorithm.turbo-mesh%2Eregion.preset.0.value.density=96\n"
                        + "algorithm.turbo-mesh%2Eregion.value.density=96\n",
                StandardCharsets.UTF_8);
        final Path xml = directory.resolve(FILE_NAME);
        final AutoMeshPresetStore store = new AutoMeshPresetStore(xml, legacy, diagnostics::add);

        final AutoMeshPresetStore.Snapshot snapshot = store.load();

        assertEquals(
                Optional.of("Fine"), snapshot.algorithms().get(ALGORITHM_ID).selectedPreset());
        assertEquals("96", snapshot.algorithms().get(ALGORITHM_ID).values().get("density"));
        assertTrue(Files.isRegularFile(xml), "migration must write the new XML store");
        assertFalse(Files.exists(legacy), "the legacy file must be removed only after a successful migration");
        assertTrue(Files.readString(xml).contains("<i xs.n=\"value\">96</i>"));
        assertTrue(diagnostics.isEmpty(), "a clean migration must report nothing, got: " + diagnostics);
        assertEquals(
                snapshot.algorithms(),
                new AutoMeshPresetStore(xml, diagnostics::add).load().algorithms());
    }

    @Test
    void theInMemoryStoreWritesNothingAndReadsNothing() {
        final AutoMeshPresetStore store = AutoMeshPresetStore.inMemory();

        store.save(new AutoMeshPresetStore.Snapshot(Map.of(
                ALGORITHM_ID, new AutoMeshPresetStore.AlgorithmState(true, List.of(), Optional.empty(), Map.of()))));

        assertTrue(store.load().algorithms().isEmpty(), "an in-memory store keeps no state on disk");
    }

    private AutoMeshPresetStore store() {
        return new AutoMeshPresetStore(directory.resolve(FILE_NAME), diagnostics::add);
    }

    @Test
    void nestedObjectArrayAndMapValuesRoundTripAsTypedXmlStructures() throws Exception {
        final AutoMeshPresetStore store = store();
        final Map<String, AutoMeshPresetStore.ValueSchema> objectFields = new java.util.LinkedHashMap<>();
        objectFields.put("threshold", scalar(AutoMeshPresetStore.ValueType.INTEGER));
        objectFields.put("weight", scalar(AutoMeshPresetStore.ValueType.DECIMAL));
        objectFields.put("label", scalar(AutoMeshPresetStore.ValueType.TEXT));
        objectFields.put(
                "tags", new AutoMeshPresetStore.ValueSchema.ArrayValue(scalar(AutoMeshPresetStore.ValueType.TEXT)));
        objectFields.put(
                "weights", new AutoMeshPresetStore.ValueSchema.MapValue(scalar(AutoMeshPresetStore.ValueType.DECIMAL)));
        final Map<String, AutoMeshPresetStore.ValueSchema> schemas = Map.of(
                "config",
                new AutoMeshPresetStore.ValueSchema.ObjectValue(objectFields),
                "samples",
                new AutoMeshPresetStore.ValueSchema.ArrayValue(scalar(AutoMeshPresetStore.ValueType.INTEGER)),
                "weights",
                new AutoMeshPresetStore.ValueSchema.MapValue(scalar(AutoMeshPresetStore.ValueType.DECIMAL)));
        final Map<String, String> values = Map.of(
                "config",
                "{\"threshold\":5,\"weight\":2,\"label\":\"ok\",\"tags\":[\"a\",\"b\"],"
                        + "\"weights\":{\"x\":1.5,\"y\":2}}",
                "samples",
                "[1,2,3]",
                "weights",
                "{\"a\":1.5,\"b\":2}");
        final AutoMeshPresetStore.Snapshot snapshot = new AutoMeshPresetStore.Snapshot(Map.of(
                ALGORITHM_ID,
                new AutoMeshPresetStore.AlgorithmState(
                        true, List.of(new AlgorithmPreset("Nested", values)), Optional.of("Nested"), values)));

        store.save(snapshot, Map.of(ALGORITHM_ID, schemas));

        final String xml = Files.readString(directory.resolve(FILE_NAME));
        assertTrue(xml.contains("<linked_map xs.n=\"value\" count=\"5\">"));
        assertTrue(xml.contains("<entry><s xs.n=\"key\">threshold</s><i xs.n=\"value\">5</i></entry>"));
        assertTrue(xml.contains("<entry><s xs.n=\"key\">weight</s><d xs.n=\"value\">2</d></entry>"));
        assertTrue(xml.contains("<entry><s xs.n=\"key\">label</s><s xs.n=\"value\">ok</s></entry>"));
        assertTrue(xml.contains("<array_list xs.n=\"value\" count=\"2\">"));
        assertTrue(xml.contains("<s xs.n=\"value\">a</s>"));
        assertTrue(xml.contains("<array_list xs.n=\"value\" count=\"3\">"));
        assertTrue(xml.contains("<d xs.n=\"value\">1.5</d>"));
        assertTrue(xml.contains("<d xs.n=\"value\">2</d>"));
        assertEquals(snapshot.algorithms(), store.load().algorithms(), "nested XML must round-trip losslessly");
        assertTrue(diagnostics.isEmpty(), "a nested round trip must report nothing, got: " + diagnostics);
    }

    private static AutoMeshPresetStore.ValueSchema scalar(final AutoMeshPresetStore.ValueType type) {
        return new AutoMeshPresetStore.ValueSchema.ScalarValue(type);
    }

    private static Map<String, Map<String, AutoMeshPresetStore.ValueSchema>> valueTypes() {
        return Map.of(
                ALGORITHM_ID,
                Map.of(
                        "edge.density", scalar(AutoMeshPresetStore.ValueType.INTEGER),
                        "weld", scalar(AutoMeshPresetStore.ValueType.BOOLEAN),
                        "ratio", scalar(AutoMeshPresetStore.ValueType.DECIMAL),
                        "mode", scalar(AutoMeshPresetStore.ValueType.TEXT)));
    }
}
