package dev.turboism.adapter.cubism.editor.history.decoder;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Declarative encoder translating audited Cubism host enum values into canonical {@code @hv:}
 * structured value tokens.
 *
 * <p>Loaded once from {@code /dev/turboism/adapter/cubism/editor-history-enums.json} so no host
 * enum class names or constant-to-token mappings are hardcoded in Java decoder code. Unrecognized
 * enum classes or constants deterministically degrade to {@code @hv:UNKNOWN} without invoking
 * {@link Object#toString()} or leaking raw Java identifier names.</p>
 */
final class HistoryEnumValueEncoder {

    static final String RESOURCE_PATH = "/dev/turboism/adapter/cubism/editor-history-enums.json";
    private static final String EXPECTED_FORMAT = "turboism.editor-history-enums/v1";
    private static final int EXPECTED_SCHEMA_VERSION = 1;
    private static final String UNKNOWN_TOKEN = "UNKNOWN";

    enum Domain {
        COLOR_COMPOSITION,
        ALPHA_COMPOSITION,
        LINE_ALGORITHM,
        LINE_ALIGNMENT,
        DRAWING_CURVE_TYPE,
        CURVE_TYPE,
        ANIM_TARGET_VERSION,
        LABEL_COLOR_TYPE,
        TEXTURE_STATE,
        ORIGINAL_SHAPE_METHOD,
        YURE_ROOT_DIRECTION
    }

    record EnumSpec(Domain domain, String hostClass, String minCubismVersion, Map<String, String> constantToToken) {
        EnumSpec {
            domain = Objects.requireNonNull(domain, "domain");
            hostClass = Objects.requireNonNull(hostClass, "hostClass");
            minCubismVersion = Objects.requireNonNull(minCubismVersion, "minCubismVersion");
            constantToToken = Collections.unmodifiableMap(new LinkedHashMap<>(constantToToken));
        }
    }

    private static final HistoryEnumValueEncoder INSTANCE = loadFromResource(RESOURCE_PATH);

    private final List<EnumSpec> specs;
    private final Map<Domain, EnumSpec> byDomain;
    private final Map<String, EnumSpec> byHostClass;

    private HistoryEnumValueEncoder(final List<EnumSpec> specs) {
        this.specs = List.copyOf(specs);
        final Map<Domain, EnumSpec> domainMap = new EnumMap<>(Domain.class);
        final Map<String, EnumSpec> hostClassMap = new LinkedHashMap<>();
        for (final EnumSpec spec : this.specs) {
            if (domainMap.put(spec.domain(), spec) != null) {
                throw new IllegalStateException("Duplicate history enum domain: " + spec.domain());
            }
            if (hostClassMap.put(spec.hostClass(), spec) != null) {
                throw new IllegalStateException("Duplicate history enum hostClass: " + spec.hostClass());
            }
        }
        this.byDomain = Collections.unmodifiableMap(domainMap);
        this.byHostClass = Collections.unmodifiableMap(hostClassMap);
    }

    static HistoryEnumValueEncoder instance() {
        return INSTANCE;
    }

    List<EnumSpec> specs() {
        return specs;
    }

    /** Encodes a known-domain enum instance, degrading unrecognized constants to {@code @hv:UNKNOWN}. */
    static String encode(final Domain domain, final Enum<?> enumValue) {
        Objects.requireNonNull(domain, "domain");
        if (enumValue == null) {
            return HistoryVocabulary.encodeValueToken(UNKNOWN_TOKEN);
        }
        final EnumSpec spec = INSTANCE.byDomain.get(domain);
        if (spec == null) {
            return HistoryVocabulary.encodeValueToken(UNKNOWN_TOKEN);
        }
        final String tokenName = spec.constantToToken().get(enumValue.name());
        return HistoryVocabulary.encodeValueToken(tokenName != null ? tokenName : UNKNOWN_TOKEN);
    }

    /** Encodes a raw object expected to be an enum in {@code domain}, degrading null/non-enum/unknown to {@code @hv:UNKNOWN}. */
    static String encodeOrUnknown(final Domain domain, final Object raw) {
        if (raw instanceof Enum<?> enumValue) {
            return encode(domain, enumValue);
        }
        return HistoryVocabulary.encodeValueToken(UNKNOWN_TOKEN);
    }

    /**
     * Encodes an arbitrary enum instance by matching its declaring host class name against
     * {@code editor-history-enums.json}, degrading unrecognized enum classes or constants to
     * {@code @hv:UNKNOWN}.
     */
    static String encodeByHostClassOrUnknown(final Enum<?> enumValue) {
        if (enumValue == null) {
            return HistoryVocabulary.encodeValueToken(UNKNOWN_TOKEN);
        }
        final EnumSpec spec =
                INSTANCE.byHostClass.get(enumValue.getDeclaringClass().getName());
        if (spec == null) {
            return HistoryVocabulary.encodeValueToken(UNKNOWN_TOKEN);
        }
        final String tokenName = spec.constantToToken().get(enumValue.name());
        return HistoryVocabulary.encodeValueToken(tokenName != null ? tokenName : UNKNOWN_TOKEN);
    }

    private static HistoryEnumValueEncoder loadFromResource(final String resourcePath) {
        try (InputStream stream = HistoryEnumValueEncoder.class.getResourceAsStream(resourcePath)) {
            if (stream == null) {
                throw new IllegalStateException("Missing history enum catalog resource: " + resourcePath);
            }
            final String json = new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            return parse(json);
        } catch (IOException failure) {
            throw new IllegalStateException("Failed to read history enum catalog resource: " + resourcePath, failure);
        }
    }

    static HistoryEnumValueEncoder parse(final String json) throws IOException {
        final JsonNode root = RuntimeJson.strict().readTree(json);
        final String format = root.path("format").asText("");
        if (!EXPECTED_FORMAT.equals(format)) {
            throw new IllegalStateException("Unsupported history enum catalog format: " + format);
        }
        final int schemaVersion = root.path("schemaVersion").asInt(-1);
        if (schemaVersion != EXPECTED_SCHEMA_VERSION) {
            throw new IllegalStateException("Unsupported history enum catalog schemaVersion: " + schemaVersion);
        }
        final JsonNode enumsNode = root.path("enums");
        if (!enumsNode.isArray() || enumsNode.isEmpty()) {
            throw new IllegalStateException("Expected non-empty 'enums' array in " + RESOURCE_PATH);
        }
        final HistoryVocabulary vocabulary = HistoryVocabulary.standard();
        final List<EnumSpec> parsed = new ArrayList<>(enumsNode.size());
        final Set<String> allTokens = new HashSet<>();
        for (final JsonNode item : enumsNode) {
            final Domain domain = Domain.valueOf(requireText(item, "domain"));
            final String hostClass = requireText(item, "hostClass");
            final String minVersion = requireText(item, "minCubismVersion");
            final JsonNode valuesNode = item.path("values");
            if (!valuesNode.isObject() || valuesNode.isEmpty()) {
                throw new IllegalStateException("Expected non-empty 'values' object for enum domain " + domain);
            }
            final Map<String, String> values = new LinkedHashMap<>();
            final Set<String> domainTokens = new HashSet<>();
            final Iterator<Map.Entry<String, JsonNode>> fields = valuesNode.fields();
            while (fields.hasNext()) {
                final Map.Entry<String, JsonNode> entry = fields.next();
                final String constant = entry.getKey();
                final String tokenName = entry.getValue().asText("");
                if (constant.isBlank() || tokenName.isBlank()) {
                    throw new IllegalStateException("Blank constant or token in enum domain " + domain);
                }
                final Optional<HistoryVocabulary.ValueTokenEntry> tokenEntry = vocabulary.valueToken(tokenName);
                if (tokenEntry.isEmpty() || tokenEntry.orElseThrow().arity() != 0) {
                    throw new IllegalStateException("History enum token '"
                            + tokenName
                            + "' for "
                            + domain
                            + "."
                            + constant
                            + " must be declared in HistoryVocabulary with arity 0");
                }
                if (!domainTokens.add(tokenName)) {
                    throw new IllegalStateException(
                            "Duplicate history enum token '" + tokenName + "' within domain " + domain);
                }
                if (!allTokens.add(tokenName)) {
                    throw new IllegalStateException("Duplicate history enum token '" + tokenName
                            + "' across enum domains (domain " + domain + ")");
                }
                values.put(constant, tokenName);
            }
            parsed.add(new EnumSpec(domain, hostClass, minVersion, values));
        }
        return new HistoryEnumValueEncoder(parsed);
    }

    private static String requireText(final JsonNode node, final String field) {
        final String text = node.path(field).asText("");
        if (text.isBlank()) {
            throw new IllegalStateException("Missing or blank field '" + field + "' in " + RESOURCE_PATH);
        }
        return text;
    }
}
