package dev.turboism.automesh;

import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmPreset;
import dev.turboism.sdk.json.Json;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

/**
 * Native-style XML wire format for the Auto Mesh preset store.
 *
 * <p>The format follows the Cubism editor's serialized preset convention: XML 1.0, a
 * {@code SerializeFormatVersion:2} processing instruction, class imports, {@code <root><shared/>
 * <main>}, {@code xs.n} member names, typed scalar elements such as {@code <i>}, {@code <d>},
 * {@code <b>} and {@code <s>}, and nested {@code linked_map} / {@code array_list} structures for
 * object, array and map parameters.</p>
 */
final class AutoMeshPresetXmlCodec {

    private static final String XML_HEADER = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>";
    private static final String VERSION_PI = "<?version SerializeFormatVersion:2?>";
    private static final String IMPORT_STORE = "<?import dev.turboism.automesh.AutoMeshPresetStore?>";
    private static final String IMPORT_STATE = "<?import dev.turboism.automesh.AutoMeshPresetStore$AlgorithmState?>";
    private static final String IMPORT_PRESET = "<?import dev.turboism.sdk.cubism.mesh.automesh.AlgorithmPreset?>";
    private static final String INDENT = "\t";
    private static final String SPACE = " ";
    private static final String EMPTY_TAG_SUFFIX = " />";
    private static final String OPEN_TAG_START = "<";
    private static final String CLOSE_TAG_START = "</";
    private static final String TAG_END = ">";
    private static final String ATTR_NAME = "xs.n";
    private static final String ATTR_COUNT = "count";
    private static final String ROOT_TAG = "root";
    private static final String SHARED_TAG = "shared";
    private static final String MAIN_TAG = "main";
    private static final String STORE_TAG = "AutoMeshPresetStore";
    private static final String VERSION_TAG = "version";
    private static final String VERSION_VALUE = "1";
    private static final String ALGORITHMS_TAG = "algorithms";
    private static final String ALGORITHM_STATE_TAG = "AlgorithmState";
    private static final String ALGORITHM_ID_TAG = "algorithmId";
    private static final String CUSTOMIZED_TAG = "customized";
    private static final String SELECTED_PRESET_TAG = "selectedPreset";
    private static final String VALUES_TAG = "values";
    private static final String PRESETS_TAG = "presets";
    private static final String ENTRY_TAG = "entry";
    private static final String KEY_TAG = "key";
    private static final String VALUE_TAG = "value";
    private static final String PRESET_TAG = "AlgorithmPreset";
    private static final String NAME_TAG = "name";
    private static final String LINKED_MAP_TAG = "linked_map";
    private static final String ARRAY_LIST_TAG = "array_list";
    private static final String DISALLOW_DOCTYPE = "http://apache.org/xml/features/disallow-doctype-decl";
    private static final String EXTERNAL_GENERAL_ENTITIES = "http://xml.org/sax/features/external-general-entities";
    private static final String EXTERNAL_PARAMETER_ENTITIES = "http://xml.org/sax/features/external-parameter-entities";
    private static final String LOAD_EXTERNAL_DTD = "http://apache.org/xml/features/nonvalidating/load-external-dtd";

    private AutoMeshPresetXmlCodec() {}

    /** Encoded XML text and the value schemas that were written. */
    record Encoded(String xml, Map<String, Map<String, AutoMeshPresetStore.ValueSchema>> valueSchemas) {}

    /** Decoded snapshot plus schema metadata and per-entry diagnostics. */
    record Decoded(
            AutoMeshPresetStore.Snapshot snapshot,
            Map<String, Map<String, AutoMeshPresetStore.ValueSchema>> valueSchemas,
            List<String> diagnostics) {}

    private record ValueMap(Map<String, String> values, Map<String, AutoMeshPresetStore.ValueSchema> valueSchemas) {}

    private record PresetList(
            List<AlgorithmPreset> presets, Map<String, AutoMeshPresetStore.ValueSchema> valueSchemas) {}

    /**
     * Serializes one snapshot into the native-style XML document.
     *
     * @param snapshot the snapshot to serialize
     * @param preferredSchemas schema hints supplied by the caller, if any
     * @param knownSchemas previously observed schemas that fill unresolved ids
     * @return the encoded XML text and the schemas that were emitted
     */
    static Encoded write(
            final AutoMeshPresetStore.Snapshot snapshot,
            final Map<String, Map<String, AutoMeshPresetStore.ValueSchema>> preferredSchemas,
            final Map<String, Map<String, AutoMeshPresetStore.ValueSchema>> knownSchemas) {
        final StringBuilder out = new StringBuilder();
        final Map<String, Map<String, AutoMeshPresetStore.ValueSchema>> writtenSchemas = new TreeMap<>();
        appendLine(out, 0, XML_HEADER);
        appendLine(out, 0, VERSION_PI);
        appendLine(out, 0, IMPORT_STORE);
        appendLine(out, 0, IMPORT_STATE);
        appendLine(out, 0, IMPORT_PRESET);
        appendLine(out, 0, OPEN_TAG_START + ROOT_TAG + TAG_END);
        appendLine(out, 1, OPEN_TAG_START + SHARED_TAG + EMPTY_TAG_SUFFIX);
        appendLine(out, 1, OPEN_TAG_START + MAIN_TAG + TAG_END);
        appendLine(out, 2, OPEN_TAG_START + STORE_TAG + TAG_END);
        final String integerTag = AutoMeshPresetStore.ValueType.INTEGER.tag();
        appendLine(
                out,
                3,
                OPEN_TAG_START + integerTag + SPACE + ATTR_NAME + "=\"" + VERSION_TAG + "\"" + TAG_END + VERSION_VALUE
                        + CLOSE_TAG_START + integerTag + TAG_END);
        appendAlgorithms(out, snapshot.algorithms(), preferredSchemas, knownSchemas, writtenSchemas);
        appendLine(out, 2, CLOSE_TAG_START + STORE_TAG + TAG_END);
        appendLine(out, 1, CLOSE_TAG_START + MAIN_TAG + TAG_END);
        appendLine(out, 0, CLOSE_TAG_START + ROOT_TAG + TAG_END);
        return new Encoded(out.toString(), writtenSchemas);
    }

    private static void appendAlgorithms(
            final StringBuilder out,
            final Map<String, AutoMeshPresetStore.AlgorithmState> algorithms,
            final Map<String, Map<String, AutoMeshPresetStore.ValueSchema>> preferredSchemas,
            final Map<String, Map<String, AutoMeshPresetStore.ValueSchema>> knownSchemas,
            final Map<String, Map<String, AutoMeshPresetStore.ValueSchema>> writtenSchemas) {
        final Map<String, AutoMeshPresetStore.AlgorithmState> sorted = new TreeMap<>(algorithms);
        if (sorted.isEmpty()) {
            appendLine(
                    out,
                    3,
                    OPEN_TAG_START + LINKED_MAP_TAG + SPACE + ATTR_NAME + "=\"" + ALGORITHMS_TAG + "\"" + SPACE
                            + ATTR_COUNT + "=\"0\"" + EMPTY_TAG_SUFFIX);
            return;
        }
        appendLine(
                out,
                3,
                OPEN_TAG_START + LINKED_MAP_TAG + SPACE + ATTR_NAME + "=\"" + ALGORITHMS_TAG + "\"" + SPACE + ATTR_COUNT
                        + "=\"" + sorted.size() + "\"" + TAG_END);
        for (final Map.Entry<String, AutoMeshPresetStore.AlgorithmState> entry : sorted.entrySet()) {
            final String algorithmId = entry.getKey();
            final AutoMeshPresetStore.AlgorithmState state = entry.getValue();
            final Map<String, AutoMeshPresetStore.ValueSchema> algorithmSchemas = new TreeMap<>();
            appendLine(out, 4, OPEN_TAG_START + ALGORITHM_STATE_TAG + TAG_END);
            appendTextElement(out, 5, AutoMeshPresetStore.ValueType.TEXT.tag(), ALGORITHM_ID_TAG, algorithmId);
            appendTextElement(
                    out,
                    5,
                    AutoMeshPresetStore.ValueType.BOOLEAN.tag(),
                    CUSTOMIZED_TAG,
                    Boolean.toString(state.customized()));
            state.selectedPreset()
                    .ifPresent(name -> appendTextElement(
                            out, 5, AutoMeshPresetStore.ValueType.TEXT.tag(), SELECTED_PRESET_TAG, name));
            appendValueMap(
                    out,
                    5,
                    state.values(),
                    preferredSchemas.getOrDefault(algorithmId, Map.of()),
                    knownSchemas.getOrDefault(algorithmId, Map.of()),
                    algorithmSchemas);
            appendPresets(
                    out,
                    5,
                    state.presets(),
                    preferredSchemas.getOrDefault(algorithmId, Map.of()),
                    knownSchemas.getOrDefault(algorithmId, Map.of()),
                    algorithmSchemas);
            appendLine(out, 4, CLOSE_TAG_START + ALGORITHM_STATE_TAG + TAG_END);
            writtenSchemas.put(algorithmId, algorithmSchemas);
        }
        appendLine(out, 3, CLOSE_TAG_START + LINKED_MAP_TAG + TAG_END);
    }

    private static void appendPresets(
            final StringBuilder out,
            final int depth,
            final List<AlgorithmPreset> presets,
            final Map<String, AutoMeshPresetStore.ValueSchema> preferredSchemas,
            final Map<String, AutoMeshPresetStore.ValueSchema> knownSchemas,
            final Map<String, AutoMeshPresetStore.ValueSchema> algorithmSchemas) {
        if (presets.isEmpty()) {
            appendLine(
                    out,
                    depth,
                    OPEN_TAG_START + ARRAY_LIST_TAG + SPACE + ATTR_NAME + "=\"" + PRESETS_TAG + "\"" + SPACE
                            + ATTR_COUNT + "=\"0\"" + EMPTY_TAG_SUFFIX);
            return;
        }
        appendLine(
                out,
                depth,
                OPEN_TAG_START + ARRAY_LIST_TAG + SPACE + ATTR_NAME + "=\"" + PRESETS_TAG + "\"" + SPACE + ATTR_COUNT
                        + "=\"" + presets.size() + "\"" + TAG_END);
        for (final AlgorithmPreset preset : presets) {
            final Map<String, AutoMeshPresetStore.ValueSchema> presetSchemas = new TreeMap<>();
            appendLine(out, depth + 1, OPEN_TAG_START + PRESET_TAG + TAG_END);
            appendTextElement(out, depth + 2, AutoMeshPresetStore.ValueType.TEXT.tag(), NAME_TAG, preset.name());
            appendValueMap(out, depth + 2, preset.values(), preferredSchemas, knownSchemas, presetSchemas);
            algorithmSchemas.putAll(presetSchemas);
            appendLine(out, depth + 1, CLOSE_TAG_START + PRESET_TAG + TAG_END);
        }
        appendLine(out, depth, CLOSE_TAG_START + ARRAY_LIST_TAG + TAG_END);
    }

    private static void appendValueMap(
            final StringBuilder out,
            final int depth,
            final Map<String, String> values,
            final Map<String, AutoMeshPresetStore.ValueSchema> preferredSchemas,
            final Map<String, AutoMeshPresetStore.ValueSchema> knownSchemas,
            final Map<String, AutoMeshPresetStore.ValueSchema> writtenSchemas) {
        if (values.isEmpty()) {
            appendLine(
                    out,
                    depth,
                    OPEN_TAG_START + LINKED_MAP_TAG + SPACE + ATTR_NAME + "=\"" + VALUES_TAG + "\"" + EMPTY_TAG_SUFFIX);
            return;
        }
        appendLine(
                out, depth, OPEN_TAG_START + LINKED_MAP_TAG + SPACE + ATTR_NAME + "=\"" + VALUES_TAG + "\"" + TAG_END);
        for (final Map.Entry<String, String> valueEntry : new TreeMap<>(values).entrySet()) {
            final String parameterId = valueEntry.getKey();
            AutoMeshPresetStore.ValueSchema schema = preferredSchemas.get(parameterId);
            if (schema == null) {
                schema = knownSchemas.get(parameterId);
            }
            if (schema == null) {
                schema = AutoMeshPresetStore.ValueSchema.InferredValue.INSTANCE;
            }
            final AutoMeshPresetStore.ValueSchema written =
                    appendParameterEntry(out, depth + 1, parameterId, schema, valueEntry.getValue());
            writtenSchemas.put(parameterId, written);
        }
        appendLine(out, depth, CLOSE_TAG_START + LINKED_MAP_TAG + TAG_END);
    }

    private static AutoMeshPresetStore.ValueSchema appendParameterEntry(
            final StringBuilder out,
            final int depth,
            final String parameterId,
            final AutoMeshPresetStore.ValueSchema schema,
            final String value) {
        if (schema instanceof AutoMeshPresetStore.ValueSchema.ScalarValue scalar) {
            final String normalized = scalar.type().decode(value);
            appendScalarEntry(out, depth, parameterId, scalar.type(), normalized);
            return scalar;
        }
        if (schema instanceof AutoMeshPresetStore.ValueSchema.ObjectValue object) {
            final Map<String, ?> parsed = parseJsonObject(value, parameterId);
            appendStructuredEntry(out, depth, parameterId, object, parsed);
            return object;
        }
        if (schema instanceof AutoMeshPresetStore.ValueSchema.MapValue map) {
            final Map<String, ?> parsed = parseJsonObject(value, parameterId);
            appendStructuredEntry(out, depth, parameterId, map, parsed);
            return map;
        }
        if (schema instanceof AutoMeshPresetStore.ValueSchema.ArrayValue array) {
            final List<?> parsed = parseJsonArray(value, parameterId);
            appendStructuredEntry(out, depth, parameterId, array, parsed);
            return array;
        }
        final AutoMeshPresetStore.ValueType type = AutoMeshPresetStore.ValueType.infer(value);
        final String normalized = type.decode(value);
        appendScalarEntry(out, depth, parameterId, type, normalized);
        return new AutoMeshPresetStore.ValueSchema.ScalarValue(type);
    }

    private static void appendScalarEntry(
            final StringBuilder out,
            final int depth,
            final String key,
            final AutoMeshPresetStore.ValueType type,
            final String value) {
        final StringBuilder line = new StringBuilder();
        line.append(OPEN_TAG_START)
                .append(ENTRY_TAG)
                .append(TAG_END)
                .append(OPEN_TAG_START)
                .append(AutoMeshPresetStore.ValueType.TEXT.tag())
                .append(SPACE)
                .append(ATTR_NAME)
                .append("=\"")
                .append(KEY_TAG)
                .append("\">");
        appendEscaped(line, key);
        line.append(CLOSE_TAG_START)
                .append(AutoMeshPresetStore.ValueType.TEXT.tag())
                .append(TAG_END);
        appendScalarInline(line, type, value);
        line.append(CLOSE_TAG_START).append(ENTRY_TAG).append(TAG_END);
        appendLine(out, depth, line.toString());
    }

    private static void appendScalarInline(
            final StringBuilder target, final AutoMeshPresetStore.ValueType type, final String text) {
        target.append(OPEN_TAG_START)
                .append(type.tag())
                .append(SPACE)
                .append(ATTR_NAME)
                .append("=\"")
                .append(VALUE_TAG)
                .append("\">");
        appendEscaped(target, text);
        target.append(CLOSE_TAG_START).append(type.tag()).append(TAG_END);
    }

    private static void appendStructuredEntry(
            final StringBuilder out,
            final int depth,
            final String key,
            final AutoMeshPresetStore.ValueSchema schema,
            final Object jsonValue) {
        if (isEmptyStructured(jsonValue)) {
            final StringBuilder line = new StringBuilder();
            line.append(OPEN_TAG_START)
                    .append(ENTRY_TAG)
                    .append(TAG_END)
                    .append(OPEN_TAG_START)
                    .append(AutoMeshPresetStore.ValueType.TEXT.tag())
                    .append(SPACE)
                    .append(ATTR_NAME)
                    .append("=\"")
                    .append(KEY_TAG)
                    .append("\">");
            appendEscaped(line, key);
            line.append(CLOSE_TAG_START)
                    .append(AutoMeshPresetStore.ValueType.TEXT.tag())
                    .append(TAG_END);
            appendStructuredInline(line, schema, jsonValue);
            line.append(CLOSE_TAG_START).append(ENTRY_TAG).append(TAG_END);
            appendLine(out, depth, line.toString());
            return;
        }
        appendIndent(out, depth);
        out.append(OPEN_TAG_START).append(ENTRY_TAG).append(TAG_END).append('\n');
        appendTextElement(out, depth + 1, AutoMeshPresetStore.ValueType.TEXT.tag(), KEY_TAG, key);
        appendStructuredValue(out, depth + 1, schema, jsonValue);
        appendIndent(out, depth);
        out.append(CLOSE_TAG_START).append(ENTRY_TAG).append(TAG_END).append('\n');
    }

    private static boolean isEmptyStructured(final Object jsonValue) {
        if (jsonValue instanceof Map<?, ?> map) {
            return map.isEmpty();
        }
        if (jsonValue instanceof List<?> list) {
            return list.isEmpty();
        }
        return false;
    }

    private static void appendStructuredInline(
            final StringBuilder target, final AutoMeshPresetStore.ValueSchema schema, final Object jsonValue) {
        final AutoMeshPresetStore.ValueSchema effective = effectiveSchema(schema, jsonValue);
        if (effective instanceof AutoMeshPresetStore.ValueSchema.ArrayValue) {
            target.append(OPEN_TAG_START)
                    .append(ARRAY_LIST_TAG)
                    .append(SPACE)
                    .append(ATTR_NAME)
                    .append("=\"")
                    .append(VALUE_TAG)
                    .append("\"")
                    .append(SPACE)
                    .append(ATTR_COUNT)
                    .append("=\"0\"")
                    .append(EMPTY_TAG_SUFFIX);
        } else {
            target.append(OPEN_TAG_START)
                    .append(LINKED_MAP_TAG)
                    .append(SPACE)
                    .append(ATTR_NAME)
                    .append("=\"")
                    .append(VALUE_TAG)
                    .append("\"")
                    .append(SPACE)
                    .append(ATTR_COUNT)
                    .append("=\"0\"")
                    .append(EMPTY_TAG_SUFFIX);
        }
    }

    private static void appendStructuredValue(
            final StringBuilder out,
            final int depth,
            final AutoMeshPresetStore.ValueSchema schema,
            final Object jsonValue) {
        final AutoMeshPresetStore.ValueSchema effective = effectiveSchema(schema, jsonValue);
        if (effective instanceof AutoMeshPresetStore.ValueSchema.ScalarValue scalar) {
            appendIndent(out, depth);
            appendScalarInline(out, scalar.type(), scalarText(scalar.type(), jsonValue));
            out.append('\n');
            return;
        }
        if (effective instanceof AutoMeshPresetStore.ValueSchema.ArrayValue array) {
            if (!(jsonValue instanceof List<?> list)) {
                throw new IllegalArgumentException("value must be an array");
            }
            if (list.isEmpty()) {
                appendLine(
                        out,
                        depth,
                        OPEN_TAG_START + ARRAY_LIST_TAG + SPACE + ATTR_NAME + "=\"" + VALUE_TAG + "\"" + SPACE
                                + ATTR_COUNT + "=\"0\"" + EMPTY_TAG_SUFFIX);
                return;
            }
            appendLine(
                    out,
                    depth,
                    OPEN_TAG_START + ARRAY_LIST_TAG + SPACE + ATTR_NAME + "=\"" + VALUE_TAG + "\"" + SPACE + ATTR_COUNT
                            + "=\"" + list.size() + "\"" + TAG_END);
            for (final Object item : list) {
                appendStructuredValue(out, depth + 1, array.element(), item);
            }
            appendLine(out, depth, CLOSE_TAG_START + ARRAY_LIST_TAG + TAG_END);
            return;
        }
        if (!(jsonValue instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException("value must be an object");
        }
        if (map.isEmpty()) {
            appendLine(
                    out,
                    depth,
                    OPEN_TAG_START + LINKED_MAP_TAG + SPACE + ATTR_NAME + "=\"" + VALUE_TAG + "\"" + SPACE + ATTR_COUNT
                            + "=\"0\"" + EMPTY_TAG_SUFFIX);
            return;
        }
        appendLine(
                out,
                depth,
                OPEN_TAG_START + LINKED_MAP_TAG + SPACE + ATTR_NAME + "=\"" + VALUE_TAG + "\"" + SPACE + ATTR_COUNT
                        + "=\"" + map.size() + "\"" + TAG_END);
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) {
                throw new IllegalArgumentException("object keys must be strings");
            }
            final AutoMeshPresetStore.ValueSchema childSchema = childSchema(effective, key, entry.getValue());
            appendNestedEntry(out, depth + 1, key, childSchema, entry.getValue());
        }
        appendLine(out, depth, CLOSE_TAG_START + LINKED_MAP_TAG + TAG_END);
    }

    private static AutoMeshPresetStore.ValueSchema effectiveSchema(
            final AutoMeshPresetStore.ValueSchema schema, final Object jsonValue) {
        if (schema instanceof AutoMeshPresetStore.ValueSchema.InferredValue) {
            return inferSchema(jsonValue);
        }
        return schema;
    }

    private static AutoMeshPresetStore.ValueSchema childSchema(
            final AutoMeshPresetStore.ValueSchema parent, final String key, final Object jsonValue) {
        if (parent instanceof AutoMeshPresetStore.ValueSchema.ObjectValue object) {
            final AutoMeshPresetStore.ValueSchema declared = object.fields().get(key);
            return declared == null ? AutoMeshPresetStore.ValueSchema.InferredValue.INSTANCE : declared;
        }
        if (parent instanceof AutoMeshPresetStore.ValueSchema.MapValue map) {
            return map.value();
        }
        return AutoMeshPresetStore.ValueSchema.InferredValue.INSTANCE;
    }

    private static AutoMeshPresetStore.ValueSchema inferSchema(final Object jsonValue) {
        if (jsonValue instanceof Boolean) {
            return new AutoMeshPresetStore.ValueSchema.ScalarValue(AutoMeshPresetStore.ValueType.BOOLEAN);
        }
        if (jsonValue instanceof String) {
            return new AutoMeshPresetStore.ValueSchema.ScalarValue(AutoMeshPresetStore.ValueType.TEXT);
        }
        if (jsonValue instanceof BigDecimal) {
            return new AutoMeshPresetStore.ValueSchema.ScalarValue(AutoMeshPresetStore.ValueType.DECIMAL);
        }
        if (jsonValue instanceof Number) {
            return new AutoMeshPresetStore.ValueSchema.ScalarValue(AutoMeshPresetStore.ValueType.INTEGER);
        }
        if (jsonValue instanceof List<?> list) {
            final AutoMeshPresetStore.ValueSchema element =
                    list.isEmpty() ? AutoMeshPresetStore.ValueSchema.InferredValue.INSTANCE : inferSchema(list.get(0));
            return new AutoMeshPresetStore.ValueSchema.ArrayValue(element);
        }
        if (jsonValue instanceof Map<?, ?> map) {
            final LinkedHashMap<String, AutoMeshPresetStore.ValueSchema> fields = new LinkedHashMap<>();
            for (final Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() instanceof String key) {
                    fields.put(key, inferSchema(entry.getValue()));
                }
            }
            return new AutoMeshPresetStore.ValueSchema.ObjectValue(fields);
        }
        throw new IllegalArgumentException("unsupported JSON value");
    }

    private static void appendNestedEntry(
            final StringBuilder out,
            final int depth,
            final String key,
            final AutoMeshPresetStore.ValueSchema schema,
            final Object jsonValue) {
        if (schema instanceof AutoMeshPresetStore.ValueSchema.ScalarValue scalar) {
            appendIndent(out, depth);
            out.append(OPEN_TAG_START).append(ENTRY_TAG).append(TAG_END);
            out.append(OPEN_TAG_START)
                    .append(AutoMeshPresetStore.ValueType.TEXT.tag())
                    .append(SPACE)
                    .append(ATTR_NAME)
                    .append("=\"")
                    .append(KEY_TAG)
                    .append("\">");
            appendEscaped(out, key);
            out.append(CLOSE_TAG_START)
                    .append(AutoMeshPresetStore.ValueType.TEXT.tag())
                    .append(TAG_END);
            appendScalarInline(out, scalar.type(), scalarText(scalar.type(), jsonValue));
            out.append(CLOSE_TAG_START).append(ENTRY_TAG).append(TAG_END).append('\n');
            return;
        }
        appendStructuredEntry(out, depth, key, schema, jsonValue);
    }

    private static String scalarText(final AutoMeshPresetStore.ValueType type, final Object jsonValue) {
        final String text;
        if (type == AutoMeshPresetStore.ValueType.TEXT) {
            if (!(jsonValue instanceof String string)) {
                throw new IllegalArgumentException("text value must be a JSON string");
            }
            text = string;
        } else if (type == AutoMeshPresetStore.ValueType.BOOLEAN) {
            if (!(jsonValue instanceof Boolean bool)) {
                throw new IllegalArgumentException("boolean value must be true or false");
            }
            text = Boolean.toString(bool);
        } else if (type == AutoMeshPresetStore.ValueType.INTEGER) {
            if (!(jsonValue instanceof Long
                    || jsonValue instanceof Integer
                    || jsonValue instanceof Short
                    || jsonValue instanceof Byte)) {
                throw new IllegalArgumentException("integer value must be a JSON integer");
            }
            text = jsonValue.toString();
        } else {
            if (!(jsonValue instanceof Number number)) {
                throw new IllegalArgumentException("decimal value must be a JSON number");
            }
            text = number instanceof BigDecimal decimal ? decimal.toPlainString() : number.toString();
        }
        return type.decode(text);
    }

    private static Map<String, ?> parseJsonObject(final String value, final String context) {
        try {
            return Json.parseObject(value);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException(context + " must be a strict JSON object", invalid);
        }
    }

    private static List<?> parseJsonArray(final String value, final String context) {
        try {
            return Json.parseArray(value);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalArgumentException(context + " must be a strict JSON array", invalid);
        }
    }

    private static void appendTextElement(
            final StringBuilder out, final int depth, final String tag, final String name, final String value) {
        final StringBuilder line = new StringBuilder();
        line.append(OPEN_TAG_START)
                .append(tag)
                .append(SPACE)
                .append(ATTR_NAME)
                .append("=\"")
                .append(name)
                .append("\">");
        appendEscaped(line, value);
        line.append(CLOSE_TAG_START).append(tag).append(TAG_END);
        appendLine(out, depth, line.toString());
    }

    private static void appendIndent(final StringBuilder out, final int depth) {
        for (int level = 0; level < depth; level++) {
            out.append(INDENT);
        }
    }

    private static void appendLine(final StringBuilder out, final int depth, final String text) {
        appendIndent(out, depth);
        out.append(text).append('\n');
    }

    private static void appendEscaped(final StringBuilder out, final String value) {
        for (int index = 0; index < value.length(); ) {
            final int codePoint = value.codePointAt(index);
            index += Character.charCount(codePoint);
            switch (codePoint) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&apos;");
                default -> {
                    if (!isXmlCodePoint(codePoint)) {
                        throw new IllegalArgumentException(
                                "value contains a character XML 1.0 cannot store: U+" + Integer.toHexString(codePoint));
                    }
                    out.appendCodePoint(codePoint);
                }
            }
        }
    }

    private static boolean isXmlCodePoint(final int codePoint) {
        return codePoint == 0x9
                || codePoint == 0xA
                || codePoint == 0xD
                || (codePoint >= 0x20 && codePoint <= 0xD7FF)
                || (codePoint >= 0xE000 && codePoint <= 0xFFFD)
                || (codePoint >= 0x10000 && codePoint <= 0x10FFFF);
    }

    /**
     * Parses one XML preset document.
     *
     * @param input the input stream positioned at the document start
     * @return the decoded snapshot and per-entry diagnostics
     * @throws IOException when the document cannot be read or its root shape is invalid
     */
    static Decoded read(final InputStream input) throws IOException {
        final Document document;
        try {
            final DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(false);
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            factory.setFeature(DISALLOW_DOCTYPE, true);
            factory.setFeature(EXTERNAL_GENERAL_ENTITIES, false);
            factory.setFeature(EXTERNAL_PARAMETER_ENTITIES, false);
            factory.setFeature(LOAD_EXTERNAL_DTD, false);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            document = factory.newDocumentBuilder().parse(input);
        } catch (ParserConfigurationException | SAXException | RuntimeException failure) {
            throw new IOException("invalid auto mesh preset XML: " + describe(failure), failure);
        }
        final Element root = document.getDocumentElement();
        if (root == null || !ROOT_TAG.equals(root.getTagName())) {
            throw new IOException("invalid auto mesh preset XML: missing root element");
        }
        final Element main = directChild(root, MAIN_TAG);
        if (main == null) {
            throw new IOException("invalid auto mesh preset XML: missing main element");
        }
        final Element store = directChild(main, STORE_TAG);
        if (store == null) {
            throw new IOException("invalid auto mesh preset XML: missing " + STORE_TAG);
        }
        final Element version = namedChild(store, VERSION_TAG);
        if (version == null || !VERSION_VALUE.equals(textOf(version).trim())) {
            throw new IOException("invalid auto mesh preset XML: unsupported store version");
        }
        final Element algorithms = namedChild(store, ALGORITHMS_TAG);
        if (algorithms == null || !LINKED_MAP_TAG.equals(algorithms.getTagName())) {
            throw new IOException("invalid auto mesh preset XML: missing algorithms map");
        }
        final List<String> diagnostics = new ArrayList<>();
        final Map<String, AutoMeshPresetStore.AlgorithmState> states = new TreeMap<>();
        final Map<String, Map<String, AutoMeshPresetStore.ValueSchema>> valueSchemas = new TreeMap<>();
        for (final Element stateElement : directChildren(algorithms, ALGORITHM_STATE_TAG)) {
            final String context = "algorithm entry";
            try {
                final Element idElement =
                        requiredNamedChild(stateElement, AutoMeshPresetStore.ValueType.TEXT.tag(), ALGORITHM_ID_TAG);
                final String algorithmId = requireText(textOf(idElement), ALGORITHM_ID_TAG);
                final String algorithmContext = "algorithm " + algorithmId;
                final boolean customized = readBoolean(stateElement, CUSTOMIZED_TAG);
                final Optional<String> selectedPreset = readOptionalText(stateElement, SELECTED_PRESET_TAG);
                final ValueMap values =
                        decodeValuesMap(namedChild(stateElement, VALUES_TAG), algorithmContext, diagnostics);
                final PresetList presets = decodePresets(stateElement, algorithmContext, diagnostics);
                final Map<String, AutoMeshPresetStore.ValueSchema> algorithmSchemas =
                        new TreeMap<>(values.valueSchemas());
                algorithmSchemas.putAll(presets.valueSchemas());
                valueSchemas.put(algorithmId, algorithmSchemas);
                states.put(
                        algorithmId,
                        new AutoMeshPresetStore.AlgorithmState(
                                customized, presets.presets(), selectedPreset, values.values()));
            } catch (RuntimeException invalid) {
                diagnostics.add(context + ": " + messageOf(invalid));
            }
        }
        return new Decoded(new AutoMeshPresetStore.Snapshot(states), valueSchemas, List.copyOf(diagnostics));
    }

    private static PresetList decodePresets(
            final Element stateElement, final String context, final List<String> diagnostics) {
        final Element presetsElement = namedChild(stateElement, PRESETS_TAG);
        if (presetsElement == null) {
            return new PresetList(List.of(), Map.of());
        }
        if (!ARRAY_LIST_TAG.equals(presetsElement.getTagName())) {
            throw new IllegalArgumentException("presets is not an array_list");
        }
        final List<AlgorithmPreset> presets = new ArrayList<>();
        final Map<String, AutoMeshPresetStore.ValueSchema> schemas = new TreeMap<>();
        for (final Element presetElement : directChildren(presetsElement, PRESET_TAG)) {
            final String presetContext = context + " preset";
            try {
                final Element nameElement =
                        requiredNamedChild(presetElement, AutoMeshPresetStore.ValueType.TEXT.tag(), NAME_TAG);
                final String name = requireText(textOf(nameElement), NAME_TAG);
                final ValueMap values =
                        decodeValuesMap(namedChild(presetElement, VALUES_TAG), presetContext + " " + name, diagnostics);
                presets.add(new AlgorithmPreset(name, values.values()));
                schemas.putAll(values.valueSchemas());
            } catch (RuntimeException invalid) {
                diagnostics.add(presetContext + ": " + messageOf(invalid));
            }
        }
        return new PresetList(List.copyOf(presets), schemas);
    }

    private static ValueMap decodeValuesMap(
            final Element valuesElement, final String context, final List<String> diagnostics) {
        if (valuesElement == null) {
            return new ValueMap(Map.of(), Map.of());
        }
        if (!LINKED_MAP_TAG.equals(valuesElement.getTagName())) {
            throw new IllegalArgumentException("values is not a linked_map");
        }
        final Map<String, String> values = new LinkedHashMap<>();
        final Map<String, AutoMeshPresetStore.ValueSchema> schemas = new TreeMap<>();
        for (final Element entry : directChildren(valuesElement, ENTRY_TAG)) {
            try {
                final Element keyElement = requiredNamedChild(entry, AutoMeshPresetStore.ValueType.TEXT.tag(), KEY_TAG);
                final String parameterId = requireText(textOf(keyElement), KEY_TAG);
                final Element valueElement = namedChild(entry, VALUE_TAG);
                if (valueElement == null) {
                    throw new IllegalArgumentException("missing value element");
                }
                final String tag = valueElement.getTagName();
                if (isScalarTag(tag)) {
                    final AutoMeshPresetStore.ValueType type = AutoMeshPresetStore.ValueType.fromTag(tag);
                    final String value = type.decode(textOf(valueElement));
                    values.put(parameterId, value);
                    schemas.put(parameterId, new AutoMeshPresetStore.ValueSchema.ScalarValue(type));
                } else if (LINKED_MAP_TAG.equals(tag) || ARRAY_LIST_TAG.equals(tag)) {
                    final Object json = decodeNestedValue(valueElement);
                    values.put(parameterId, nestedJsonText(json));
                    schemas.put(parameterId, schemaOfNestedElement(valueElement));
                } else {
                    throw new IllegalArgumentException("unsupported value element: " + tag);
                }
            } catch (RuntimeException invalid) {
                diagnostics.add(context + " value entry: " + messageOf(invalid));
            }
        }
        return new ValueMap(values, schemas);
    }

    private static boolean isScalarTag(final String tag) {
        for (final AutoMeshPresetStore.ValueType type : AutoMeshPresetStore.ValueType.values()) {
            if (type.tag().equals(tag)) {
                return true;
            }
        }
        return false;
    }

    private static Object decodeNestedValue(final Element element) {
        final String tag = element.getTagName();
        if (isScalarTag(tag)) {
            final AutoMeshPresetStore.ValueType type = AutoMeshPresetStore.ValueType.fromTag(tag);
            final String text = type.decode(textOf(element));
            return switch (type) {
                case INTEGER -> Long.parseLong(text);
                case DECIMAL -> new BigDecimal(text);
                case BOOLEAN -> Boolean.valueOf(text);
                case TEXT -> text;
            };
        }
        if (LINKED_MAP_TAG.equals(tag)) {
            final LinkedHashMap<String, Object> map = new LinkedHashMap<>();
            for (final Element entry : directChildren(element, ENTRY_TAG)) {
                final Element keyElement = requiredNamedChild(entry, AutoMeshPresetStore.ValueType.TEXT.tag(), KEY_TAG);
                final String key = textOf(keyElement);
                final Element valueElement = namedChild(entry, VALUE_TAG);
                if (valueElement == null) {
                    throw new IllegalArgumentException("missing nested value element");
                }
                if (map.containsKey(key)) {
                    throw new IllegalArgumentException("duplicate object key: " + key);
                }
                map.put(key, decodeNestedValue(valueElement));
            }
            return map;
        }
        if (ARRAY_LIST_TAG.equals(tag)) {
            final ArrayList<Object> list = new ArrayList<>();
            for (final Element item : directChildren(element, null)) {
                if (!VALUE_TAG.equals(item.getAttribute(ATTR_NAME))) {
                    throw new IllegalArgumentException("array item is missing xs.n=\"value\"");
                }
                list.add(decodeNestedValue(item));
            }
            return list;
        }
        throw new IllegalArgumentException("unsupported nested value element: " + tag);
    }

    private static String nestedJsonText(final Object json) {
        if (json instanceof Map<?, ?> map) {
            final LinkedHashMap<String, Object> copied = new LinkedHashMap<>();
            for (final Map.Entry<?, ?> entry : map.entrySet()) {
                copied.put((String) entry.getKey(), entry.getValue());
            }
            return Json.stringify(copied);
        }
        if (json instanceof List<?> list) {
            return Json.stringify(list);
        }
        throw new IllegalArgumentException("nested XML value must be an object or array");
    }

    private static AutoMeshPresetStore.ValueSchema schemaOfNestedElement(final Element element) {
        final String tag = element.getTagName();
        if (isScalarTag(tag)) {
            return new AutoMeshPresetStore.ValueSchema.ScalarValue(AutoMeshPresetStore.ValueType.fromTag(tag));
        }
        if (LINKED_MAP_TAG.equals(tag)) {
            final LinkedHashMap<String, AutoMeshPresetStore.ValueSchema> fields = new LinkedHashMap<>();
            for (final Element entry : directChildren(element, ENTRY_TAG)) {
                final Element keyElement = requiredNamedChild(entry, AutoMeshPresetStore.ValueType.TEXT.tag(), KEY_TAG);
                final Element valueElement = namedChild(entry, VALUE_TAG);
                if (keyElement != null && valueElement != null) {
                    fields.put(textOf(keyElement), schemaOfNestedElement(valueElement));
                }
            }
            return new AutoMeshPresetStore.ValueSchema.ObjectValue(fields);
        }
        if (ARRAY_LIST_TAG.equals(tag)) {
            final List<Element> items = directChildren(element, null);
            if (items.isEmpty()) {
                return new AutoMeshPresetStore.ValueSchema.ArrayValue(
                        AutoMeshPresetStore.ValueSchema.InferredValue.INSTANCE);
            }
            final AutoMeshPresetStore.ValueSchema first = schemaOfNestedElement(items.get(0));
            for (int index = 1; index < items.size(); index++) {
                if (!first.equals(schemaOfNestedElement(items.get(index)))) {
                    return new AutoMeshPresetStore.ValueSchema.ArrayValue(
                            AutoMeshPresetStore.ValueSchema.InferredValue.INSTANCE);
                }
            }
            return new AutoMeshPresetStore.ValueSchema.ArrayValue(first);
        }
        return AutoMeshPresetStore.ValueSchema.InferredValue.INSTANCE;
    }

    private static Element directChild(final Element parent, final String tag) {
        for (final Element child : directChildren(parent, null)) {
            if (tag.equals(child.getTagName())) {
                return child;
            }
        }
        return null;
    }

    private static Element namedChild(final Element parent, final String name) {
        for (final Element child : directChildren(parent, null)) {
            if (name.equals(child.getAttribute(ATTR_NAME))) {
                return child;
            }
        }
        return null;
    }

    private static Element requiredNamedChild(final Element parent, final String tag, final String name) {
        final Element child = namedChild(parent, name);
        if (child == null || !tag.equals(child.getTagName())) {
            throw new IllegalArgumentException("missing " + name + " element");
        }
        return child;
    }

    private static List<Element> directChildren(final Element parent, final String tag) {
        final List<Element> children = new ArrayList<>();
        final NodeList nodes = parent.getChildNodes();
        for (int index = 0; index < nodes.getLength(); index++) {
            final Node node = nodes.item(index);
            if (node.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }
            final Element element = (Element) node;
            if (tag == null || tag.equals(element.getTagName())) {
                children.add(element);
            }
        }
        return children;
    }

    private static boolean readBoolean(final Element stateElement, final String name) {
        final Element child = namedChild(stateElement, name);
        if (child == null) {
            return false;
        }
        if (!AutoMeshPresetStore.ValueType.BOOLEAN.tag().equals(child.getTagName())) {
            throw new IllegalArgumentException(name + " is not a boolean");
        }
        return Boolean.parseBoolean(AutoMeshPresetStore.ValueType.BOOLEAN.decode(textOf(child)));
    }

    private static Optional<String> readOptionalText(final Element stateElement, final String name) {
        final Element child = namedChild(stateElement, name);
        if (child == null) {
            return Optional.empty();
        }
        if (!AutoMeshPresetStore.ValueType.TEXT.tag().equals(child.getTagName())) {
            throw new IllegalArgumentException(name + " is not text");
        }
        return Optional.of(requireText(textOf(child), name));
    }

    private static String textOf(final Element element) {
        return element.getTextContent();
    }

    private static String requireText(final String value, final String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("empty " + name);
        }
        return value.trim();
    }

    private static String messageOf(final RuntimeException failure) {
        return failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage();
    }

    private static String describe(final Exception failure) {
        return failure.getClass().getSimpleName() + ": " + failure.getMessage();
    }
}
