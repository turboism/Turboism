package dev.turboism.plugin.mirrorrelation;

import dev.turboism.sdk.cubism.mirror.MirrorAxisMode;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterMode;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.storage.StoragePath;
import dev.turboism.sdk.storage.StorageRoot;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Pure-JDK JSON serializer and parser for per-model Mirror Relation persistence inside
 * {@link StorageRoot#DATA}.
 */
final class MirrorRelationStore {

    static final int MAX_STORE_BYTES = 1024 * 1024;
    private static final int SCHEMA_VERSION = 1;
    private static final String DIRECTORY_PREFIX = "relations/";
    private static final String FILE_EXTENSION = ".json";
    private static final String PREFERENCES_PATH = "preferences.json";
    static final int MAX_PREFERENCES_BYTES = 16 * 1024;

    private MirrorRelationStore() {}

    /** Resolves the sandboxed storage path for one model's Mirror Relations. */
    static StoragePath storagePathForModel(final String modelGuid) {
        final String sanitized = Objects.requireNonNull(modelGuid, "modelGuid").replaceAll("[^A-Za-z0-9_-]", "_");
        return new StoragePath(StorageRoot.DATA, DIRECTORY_PREFIX + sanitized + FILE_EXTENSION);
    }

    /** Resolves the sandboxed storage path for user dialog preferences. */
    static StoragePath preferencesStoragePath() {
        return new StoragePath(StorageRoot.DATA, PREFERENCES_PATH);
    }

    /** Serializes the last selected mirror axis preference to UTF-8 JSON. */
    static String serializeAxisPreference(final MirrorAxisSpec axis) {
        final MirrorAxisSpec spec = Objects.requireNonNull(axis, "axis");
        return "{\n  \"schemaVersion\": "
                + SCHEMA_VERSION
                + ",\n  \"lastAxis\": {\"mode\": "
                + quote(spec.mode().name())
                + ", \"pivotX\": "
                + spec.pivotX()
                + ", \"pivotY\": "
                + spec.pivotY()
                + ", \"angleRadians\": "
                + spec.angleRadians()
                + ", \"mirrorPosition\": "
                + spec.mirrorPosition()
                + "}\n}\n";
    }

    /** Parses the last selected mirror axis preference, returning empty when absent or malformed. */
    static Optional<MirrorAxisSpec> parseAxisPreference(final String json) {
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        try {
            final Object parsed = new JsonParser(json).parseValue();
            if (!(parsed instanceof Map<?, ?> root)) {
                return Optional.empty();
            }
            final Map<?, ?> axisMap = mapOf(root.get("lastAxis"));
            final String modeStr = stringOf(axisMap, "mode");
            if (modeStr.isBlank()) {
                return Optional.empty();
            }
            return Optional.of(new MirrorAxisSpec(
                    MirrorAxisMode.valueOf(modeStr),
                    floatOf(axisMap, "pivotX", 0f),
                    floatOf(axisMap, "pivotY", 0f),
                    doubleOf(axisMap, "angleRadians", Math.PI * 0.5),
                    boolOf(axisMap, "mirrorPosition", true)));
        } catch (final RuntimeException malformed) {
            return Optional.empty();
        }
    }

    /** Serializes a model's Mirror Relations to deterministic UTF-8 JSON. */
    static String serialize(final List<MirrorRelationDefinition> relations) {
        final StringBuilder sb = new StringBuilder();
        sb.append("{\n  \"schemaVersion\": ").append(SCHEMA_VERSION).append(",\n  \"relations\": [");
        for (int i = 0; i < relations.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append('\n');
            appendRelation(sb, relations.get(i));
        }
        sb.append("\n  ]\n}\n");
        return sb.toString();
    }

    /** Parses persisted JSON into immutable {@link MirrorRelationDefinition} records. */
    static List<MirrorRelationDefinition> parse(final String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        final Object parsed = new JsonParser(json).parseValue();
        if (!(parsed instanceof Map<?, ?> root)) {
            return List.of();
        }
        final Object rawList = root.get("relations");
        if (!(rawList instanceof List<?> items)) {
            return List.of();
        }
        final List<MirrorRelationDefinition> out = new ArrayList<>(items.size());
        for (final Object item : items) {
            if (item instanceof Map<?, ?> map) {
                final MirrorRelationDefinition def = decodeRelation(map);
                if (def != null) {
                    out.add(def);
                }
            }
        }
        return List.copyOf(out);
    }

    private static void appendRelation(final StringBuilder sb, final MirrorRelationDefinition r) {
        sb.append("    {\n");
        appendStringField(sb, "relationId", r.relationId(), true);
        appendStringField(sb, "modelGuid", r.modelGuid(), true);
        appendStringField(sb, "displayName", r.displayName(), true);
        appendStringField(sb, "kind", r.kind().name(), true);
        appendStringField(sb, "leftGuid", r.leftGuid(), true);
        appendStringField(sb, "rightGuid", r.rightGuid(), true);
        appendStringField(sb, "leftId", r.leftId(), true);
        appendStringField(sb, "rightId", r.rightId(), true);
        appendStringField(
                sb, "parentPartId", r.parentPartId().map(PartId::value).orElse(""), true);
        sb.append("      \"axis\": {")
                .append("\"mode\": ")
                .append(quote(r.axis().mode().name()))
                .append(", \"pivotX\": ")
                .append(r.axis().pivotX())
                .append(", \"pivotY\": ")
                .append(r.axis().pivotY())
                .append(", \"angleRadians\": ")
                .append(r.axis().angleRadians())
                .append(", \"mirrorPosition\": ")
                .append(r.axis().mirrorPosition())
                .append("},\n");
        sb.append("      \"vertexMapAtoB\": [");
        for (int i = 0; i < r.vertexMapAtoB().size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(r.vertexMapAtoB().get(i));
        }
        sb.append("],\n");
        sb.append("      \"parameterRules\": [");
        for (int i = 0; i < r.parameterRules().size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            final MirrorParameterRule rule = r.parameterRules().get(i);
            sb.append("\n        {")
                    .append("\"sourceParameterId\": ")
                    .append(quote(rule.sourceParameterId()))
                    .append(", \"targetParameterId\": ")
                    .append(quote(rule.targetParameterId()))
                    .append(", \"mode\": ")
                    .append(quote(rule.mode().name()))
                    .append(", \"invertValues\": ")
                    .append(rule.invertValues())
                    .append(", \"newParameterName\": ")
                    .append(quote(rule.newParameterName()))
                    .append(", \"newMinValue\": ")
                    .append(rule.newMinValue())
                    .append(", \"newDefaultValue\": ")
                    .append(rule.newDefaultValue())
                    .append(", \"newMaxValue\": ")
                    .append(rule.newMaxValue())
                    .append(", \"blendShape\": ")
                    .append(rule.blendShape())
                    .append('}');
        }
        sb.append("],\n");
        appendStringField(sb, "defaultParamPolicy", r.defaultParamPolicy().name(), true);
        sb.append("      \"defaultInvertNewParams\": ")
                .append(r.defaultInvertNewParams())
                .append(",\n");
        sb.append("      \"channels\": {")
                .append("\"geometry\": ")
                .append(r.channels().geometry())
                .append(", \"opacity\": ")
                .append(r.channels().opacity())
                .append(", \"drawOrder\": ")
                .append(r.channels().drawOrder())
                .append(", \"blendShapes\": ")
                .append(r.channels().blendShapes())
                .append("},\n");
        sb.append("      \"enabled\": ").append(r.enabled()).append('\n');
        sb.append("    }");
    }

    private static MirrorRelationDefinition decodeRelation(final Map<?, ?> map) {
        try {
            final String relationId = stringOf(map, "relationId");
            final String modelGuid = stringOf(map, "modelGuid");
            final String displayName = stringOf(map, "displayName");
            final MirrorObjectKind kind = MirrorObjectKind.valueOf(stringOf(map, "kind"));
            final String leftGuid = stringOf(map, "leftGuid");
            final String rightGuid = stringOf(map, "rightGuid");
            final String leftId = stringOf(map, "leftId");
            final String rightId = stringOf(map, "rightId");
            final String partStr = stringOf(map, "parentPartId");
            final Optional<PartId> parentPartId =
                    partStr.isBlank() ? Optional.empty() : Optional.of(new PartId(partStr));

            final Map<?, ?> axisMap = mapOf(map.get("axis"));
            final MirrorAxisSpec axis = new MirrorAxisSpec(
                    MirrorAxisMode.valueOf(stringOf(axisMap, "mode")),
                    floatOf(axisMap, "pivotX", 0f),
                    floatOf(axisMap, "pivotY", 0f),
                    doubleOf(axisMap, "angleRadians", Math.PI * 0.5),
                    boolOf(axisMap, "mirrorPosition", true));

            final List<Integer> vertexMap = new ArrayList<>();
            if (map.get("vertexMapAtoB") instanceof List<?> rawMap) {
                for (final Object n : rawMap) {
                    if (n instanceof Number number) {
                        vertexMap.add(number.intValue());
                    }
                }
            }

            final List<MirrorParameterRule> rules = new ArrayList<>();
            if (map.get("parameterRules") instanceof List<?> rawRules) {
                for (final Object item : rawRules) {
                    if (item instanceof Map<?, ?> rm) {
                        rules.add(new MirrorParameterRule(
                                stringOf(rm, "sourceParameterId"),
                                stringOf(rm, "targetParameterId"),
                                MirrorParameterMode.valueOf(stringOf(rm, "mode")),
                                boolOf(rm, "invertValues", false),
                                stringOf(rm, "newParameterName"),
                                floatOf(rm, "newMinValue", 0f),
                                floatOf(rm, "newDefaultValue", 0f),
                                floatOf(rm, "newMaxValue", 1f),
                                boolOf(rm, "blendShape", false)));
                    }
                }
            }

            final MirrorDefaultParamPolicy policy =
                    MirrorDefaultParamPolicy.valueOf(stringOf(map, "defaultParamPolicy"));
            final boolean defaultInvert = boolOf(map, "defaultInvertNewParams", false);
            final Map<?, ?> chMap = mapOf(map.get("channels"));
            final MirrorSyncChannels channels = new MirrorSyncChannels(
                    boolOf(chMap, "geometry", true),
                    boolOf(chMap, "opacity", true),
                    boolOf(chMap, "drawOrder", true),
                    boolOf(chMap, "blendShapes", true));
            final boolean enabled = boolOf(map, "enabled", true);

            return new MirrorRelationDefinition(
                    relationId,
                    modelGuid,
                    displayName,
                    kind,
                    leftGuid,
                    rightGuid,
                    leftId,
                    rightId,
                    parentPartId,
                    axis,
                    vertexMap,
                    rules,
                    policy,
                    defaultInvert,
                    channels,
                    enabled);
        } catch (final RuntimeException malformed) {
            return null;
        }
    }

    private static void appendStringField(
            final StringBuilder sb, final String key, final String value, final boolean comma) {
        sb.append("      ").append(quote(key)).append(": ").append(quote(value));
        if (comma) {
            sb.append(',');
        }
        sb.append('\n');
    }

    private static String quote(final String raw) {
        final String s = raw == null ? "" : raw;
        final StringBuilder out = new StringBuilder(s.length() + 2);
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            final char c = s.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\b' -> out.append("\\b");
                case '\f' -> out.append("\\f");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        out.append('"');
        return out.toString();
    }

    private static Map<?, ?> mapOf(final Object raw) {
        return raw instanceof Map<?, ?> m ? m : Map.of();
    }

    private static String stringOf(final Map<?, ?> map, final String key) {
        final Object v = map.get(key);
        return v instanceof String s ? s : "";
    }

    private static float floatOf(final Map<?, ?> map, final String key, final float fallback) {
        final Object v = map.get(key);
        return v instanceof Number n ? n.floatValue() : fallback;
    }

    private static double doubleOf(final Map<?, ?> map, final String key, final double fallback) {
        final Object v = map.get(key);
        return v instanceof Number n ? n.doubleValue() : fallback;
    }

    private static boolean boolOf(final Map<?, ?> map, final String key, final boolean fallback) {
        final Object v = map.get(key);
        return v instanceof Boolean b ? b : fallback;
    }

    /** Minimal strict RFC-8259 JSON parser avoiding external runtime dependencies in SDK plugins. */
    private static final class JsonParser {
        private final String input;
        private int pos;

        JsonParser(final String input) {
            this.input = input;
        }

        Object parseValue() {
            skipWhitespace();
            if (pos >= input.length()) {
                return null;
            }
            final char c = input.charAt(pos);
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't', 'f' -> parseBoolean();
                case 'n' -> parseNull();
                default -> parseNumber();
            };
        }

        private Map<String, Object> parseObject() {
            pos++;
            final Map<String, Object> map = new LinkedHashMap<>();
            skipWhitespace();
            if (peek('}')) {
                pos++;
                return map;
            }
            while (pos < input.length()) {
                skipWhitespace();
                final String key = parseString();
                skipWhitespace();
                expect(':');
                final Object val = parseValue();
                map.put(key, val);
                skipWhitespace();
                if (peek(',')) {
                    pos++;
                } else if (peek('}')) {
                    pos++;
                    break;
                } else {
                    throw new IllegalArgumentException("Expected ',' or '}' in JSON object.");
                }
            }
            return map;
        }

        private List<Object> parseArray() {
            pos++;
            final List<Object> list = new ArrayList<>();
            skipWhitespace();
            if (peek(']')) {
                pos++;
                return list;
            }
            while (pos < input.length()) {
                list.add(parseValue());
                skipWhitespace();
                if (peek(',')) {
                    pos++;
                } else if (peek(']')) {
                    pos++;
                    break;
                } else {
                    throw new IllegalArgumentException("Expected ',' or ']' in JSON array.");
                }
            }
            return list;
        }

        private String parseString() {
            expect('"');
            final StringBuilder sb = new StringBuilder();
            while (pos < input.length()) {
                final char c = input.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\' && pos < input.length()) {
                    final char esc = input.charAt(pos++);
                    switch (esc) {
                        case '"', '\\', '/' -> sb.append(esc);
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            final String hex = input.substring(pos, pos + 4);
                            sb.append((char) Integer.parseInt(hex, 16));
                            pos += 4;
                        }
                        default -> sb.append(esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            throw new IllegalArgumentException("Unterminated JSON string.");
        }

        private Boolean parseBoolean() {
            if (input.startsWith("true", pos)) {
                pos += 4;
                return Boolean.TRUE;
            }
            if (input.startsWith("false", pos)) {
                pos += 5;
                return Boolean.FALSE;
            }
            throw new IllegalArgumentException("Invalid JSON boolean.");
        }

        private Object parseNull() {
            if (input.startsWith("null", pos)) {
                pos += 4;
                return null;
            }
            throw new IllegalArgumentException("Invalid JSON null.");
        }

        private Number parseNumber() {
            final int start = pos;
            while (pos < input.length()) {
                final char c = input.charAt(pos);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    pos++;
                } else {
                    break;
                }
            }
            final String token = input.substring(start, pos);
            if (token.indexOf('.') >= 0 || token.indexOf('e') >= 0 || token.indexOf('E') >= 0) {
                return Double.parseDouble(token);
            }
            return Long.parseLong(token);
        }

        private void skipWhitespace() {
            while (pos < input.length() && Character.isWhitespace(input.charAt(pos))) {
                pos++;
            }
        }

        private boolean peek(final char expected) {
            return pos < input.length() && input.charAt(pos) == expected;
        }

        private void expect(final char expected) {
            if (pos >= input.length() || input.charAt(pos) != expected) {
                throw new IllegalArgumentException("Expected '" + expected + "' in JSON.");
            }
            pos++;
        }
    }
}
