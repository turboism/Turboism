package dev.turboism.plugin.mcp.support;

import static dev.turboism.plugin.mcp.support.McpSchemas.entry;
import static dev.turboism.plugin.mcp.support.McpSchemas.linked;

import dev.turboism.sdk.json.Json;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Deterministic JSON snapshot codec for {@code META-INF/turboism/mcp/help-catalog.json}.
 */
public final class McpHelpSnapshotCodec {

    /** Classpath resource path for the bundled static help catalog snapshot. */
    public static final String BUNDLED_RESOURCE_PATH = "/META-INF/turboism/mcp/help-catalog.json";

    private McpHelpSnapshotCodec() {}

    /**
     * Loads and decodes the bundled {@code help-catalog.json} snapshot from the plugin classpath.
     *
     * @return decoded help catalog
     * @throws IOException if the bundled resource is missing or malformed
     */
    public static McpHelpCatalog loadBundled() throws IOException {
        try (InputStream stream = McpHelpSnapshotCodec.class.getResourceAsStream(BUNDLED_RESOURCE_PATH)) {
            if (stream == null) {
                throw new IOException("Bundled help catalog snapshot is missing: " + BUNDLED_RESOURCE_PATH);
            }
            return decode(stream.readAllBytes());
        }
    }

    /**
     * Serializes {@code catalog} into a deterministic UTF-8 JSON string with trailing newline.
     *
     * @param catalog help catalog to serialize
     * @return deterministic JSON document
     */
    public static String encode(final McpHelpCatalog catalog) {
        Objects.requireNonNull(catalog, "catalog");
        final Map<String, Object> root = linked(
                entry("schemaVersion", McpHelpCatalog.SCHEMA_VERSION),
                entry("operationCount", catalog.operations().size()),
                entry("guideCount", catalog.guides().size()),
                entry("domains", encodeDomains(catalog.domains())),
                entry("operations", encodeOperations(catalog.operations())),
                entry("guides", encodeGuides(catalog.guides())));
        return Json.stringify(root) + "\n";
    }

    /**
     * Decodes UTF-8 JSON bytes into an immutable {@link McpHelpCatalog}.
     *
     * @param jsonBytes UTF-8 JSON snapshot bytes
     * @return decoded help catalog
     * @throws IOException if the JSON structure is invalid or unsupported
     */
    public static McpHelpCatalog decode(final byte[] jsonBytes) throws IOException {
        Objects.requireNonNull(jsonBytes, "jsonBytes");
        final Map<String, ?> root;
        try {
            root = Json.parseObject(jsonBytes);
        } catch (RuntimeException failure) {
            throw new IOException("Failed to parse help-catalog.json", failure);
        }
        final int schemaVersion = intValue(root.get("schemaVersion"), -1);
        if (schemaVersion != McpHelpCatalog.SCHEMA_VERSION) {
            throw new IOException("Unsupported help-catalog.json schemaVersion: " + schemaVersion);
        }
        final List<McpHelpCatalog.DomainEntry> domains = decodeDomains(root.get("domains"));
        final List<McpHelpCatalog.OperationEntry> operations = decodeOperations(root.get("operations"));
        final List<McpHelpCatalog.GuideEntry> guides = decodeGuides(root.get("guides"));
        return new McpHelpCatalog(domains, operations, guides);
    }

    /**
     * Encodes a single {@link McpHelpCatalog.GuideRef} into a JSON-ready map.
     *
     * @param ref guide cross-reference
     * @return ordered map representation
     */
    public static Map<String, Object> encodeGuideRef(final McpHelpCatalog.GuideRef ref) {
        return linked(
                entry("guideId", ref.guideId()),
                entry("guideTitle", ref.guideTitle()),
                entry("sectionId", ref.sectionId()),
                entry("sectionHeading", ref.sectionHeading()));
    }

    private static List<Map<String, Object>> encodeDomains(final List<McpHelpCatalog.DomainEntry> domains) {
        final ArrayList<Map<String, Object>> out = new ArrayList<>(domains.size());
        for (final McpHelpCatalog.DomainEntry d : domains) {
            out.add(linked(
                    entry("domain", d.domain()),
                    entry("toolCount", d.toolCount()),
                    entry("readCount", d.readCount()),
                    entry("writeCount", d.writeCount()),
                    entry("scopes", d.scopes())));
        }
        return out;
    }

    private static List<Map<String, Object>> encodeOperations(final List<McpHelpCatalog.OperationEntry> operations) {
        final ArrayList<Map<String, Object>> out = new ArrayList<>(operations.size());
        for (final McpHelpCatalog.OperationEntry op : operations) {
            final LinkedHashMap<String, Object> map = linked(
                    entry("name", op.name()),
                    entry("portableName", op.portableName()),
                    entry("domain", op.domain()),
                    entry("op", op.op()),
                    entry("familyTool", op.familyTool()),
                    entry("title", op.title()),
                    entry("description", op.description()),
                    entry("effect", op.effect()),
                    entry("readOnly", op.readOnly()),
                    entry("scopes", op.scopes()),
                    entry("inputFields", encodeFields(op.inputFields())),
                    entry("outputFields", encodeFields(op.outputFields())),
                    entry("inputSchema", canonicalizeValue(op.inputSchema())));
            if (op.outputSchema() != null) {
                map.put("outputSchema", canonicalizeValue(op.outputSchema()));
            }
            map.put(
                    "relatedGuides",
                    op.relatedGuides().stream()
                            .map(McpHelpSnapshotCodec::encodeGuideRef)
                            .toList());
            out.add(map);
        }
        return out;
    }

    private static Object canonicalizeValue(final Object value) {
        if (value instanceof Map<?, ?> map) {
            final java.util.TreeMap<String, Object> sorted = new java.util.TreeMap<>();
            for (final Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() instanceof String key) {
                    if ("required".equals(key) && entry.getValue() instanceof java.util.Collection<?> reqs) {
                        final ArrayList<String> sortedReqs = new ArrayList<>(reqs.size());
                        for (final Object item : reqs) {
                            if (item instanceof String s) {
                                sortedReqs.add(s);
                            }
                        }
                        java.util.Collections.sort(sortedReqs);
                        sorted.put(key, sortedReqs);
                    } else {
                        sorted.put(key, canonicalizeValue(entry.getValue()));
                    }
                }
            }
            return sorted;
        }
        if (value instanceof java.util.Set<?> set) {
            final ArrayList<Object> out = new ArrayList<>(set.size());
            for (final Object item : set) {
                out.add(canonicalizeValue(item));
            }
            out.sort(java.util.Comparator.comparing(String::valueOf));
            return out;
        }
        if (value instanceof List<?> list) {
            final ArrayList<Object> out = new ArrayList<>(list.size());
            for (final Object item : list) {
                out.add(canonicalizeValue(item));
            }
            return out;
        }
        if (value instanceof java.math.BigDecimal bd) {
            return bd.doubleValue();
        }
        return value;
    }

    private static List<Map<String, Object>> encodeFields(final List<McpHelpCatalog.FieldSummary> fields) {
        final ArrayList<Map<String, Object>> out = new ArrayList<>(fields.size());
        for (final McpHelpCatalog.FieldSummary f : fields) {
            out.add(linked(
                    entry("name", f.name()),
                    entry("type", f.type()),
                    entry("required", f.required()),
                    entry("description", f.description())));
        }
        return out;
    }

    private static List<Map<String, Object>> encodeGuides(final List<McpHelpCatalog.GuideEntry> guides) {
        final ArrayList<Map<String, Object>> out = new ArrayList<>(guides.size());
        for (final McpHelpCatalog.GuideEntry g : guides) {
            final ArrayList<Map<String, Object>> sections =
                    new ArrayList<>(g.sections().size());
            for (final McpHelpCatalog.GuideSection s : g.sections()) {
                sections.add(linked(
                        entry("id", s.id()),
                        entry("heading", s.heading()),
                        entry("level", s.level()),
                        entry("parentHeading", s.parentHeading()),
                        entry("startLine", s.startLine()),
                        entry("endLine", s.endLine()),
                        entry("content", s.content()),
                        entry("relatedOperations", s.relatedOperations())));
            }
            out.add(linked(
                    entry("id", g.id()),
                    entry("uri", g.uri()),
                    entry("title", g.title()),
                    entry("description", g.description()),
                    entry("lineCount", g.lineCount()),
                    entry("relatedOperations", g.relatedOperations()),
                    entry("sections", sections)));
        }
        return out;
    }

    private static List<McpHelpCatalog.DomainEntry> decodeDomains(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        final ArrayList<McpHelpCatalog.DomainEntry> out = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (item instanceof Map<?, ?> map) {
                out.add(new McpHelpCatalog.DomainEntry(
                        stringValue(map.get("domain")),
                        intValue(map.get("toolCount"), 0),
                        intValue(map.get("readCount"), 0),
                        intValue(map.get("writeCount"), 0),
                        stringList(map.get("scopes"))));
            }
        }
        return List.copyOf(out);
    }

    private static List<McpHelpCatalog.OperationEntry> decodeOperations(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        final ArrayList<McpHelpCatalog.OperationEntry> out = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            final Map<String, Object> inputSchema = objectMap(map.get("inputSchema"));
            final Map<String, Object> outputSchema =
                    map.containsKey("outputSchema") && map.get("outputSchema") instanceof Map<?, ?>
                            ? objectMap(map.get("outputSchema"))
                            : null;
            out.add(new McpHelpCatalog.OperationEntry(
                    stringValue(map.get("name")),
                    stringValue(map.get("portableName")),
                    stringValue(map.get("domain")),
                    stringValue(map.get("op")),
                    stringValue(map.get("familyTool")),
                    stringValue(map.get("title")),
                    stringValue(map.get("description")),
                    stringValue(map.get("effect")),
                    Boolean.TRUE.equals(map.get("readOnly")),
                    stringList(map.get("scopes")),
                    decodeFields(map.get("inputFields")),
                    decodeFields(map.get("outputFields")),
                    inputSchema,
                    outputSchema,
                    decodeGuideRefs(map.get("relatedGuides"))));
        }
        return List.copyOf(out);
    }

    private static List<McpHelpCatalog.FieldSummary> decodeFields(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        final ArrayList<McpHelpCatalog.FieldSummary> out = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (item instanceof Map<?, ?> map) {
                out.add(new McpHelpCatalog.FieldSummary(
                        stringValue(map.get("name")),
                        stringValue(map.get("type")),
                        Boolean.TRUE.equals(map.get("required")),
                        stringValue(map.get("description"))));
            }
        }
        return List.copyOf(out);
    }

    private static List<McpHelpCatalog.GuideRef> decodeGuideRefs(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        final ArrayList<McpHelpCatalog.GuideRef> out = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (item instanceof Map<?, ?> map) {
                out.add(new McpHelpCatalog.GuideRef(
                        stringValue(map.get("guideId")),
                        stringValue(map.get("guideTitle")),
                        stringValue(map.get("sectionId")),
                        stringValue(map.get("sectionHeading"))));
            }
        }
        return List.copyOf(out);
    }

    private static List<McpHelpCatalog.GuideEntry> decodeGuides(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        final ArrayList<McpHelpCatalog.GuideEntry> out = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (!(item instanceof Map<?, ?> map)) {
                continue;
            }
            final ArrayList<McpHelpCatalog.GuideSection> sections = new ArrayList<>();
            if (map.get("sections") instanceof List<?> rawSections) {
                for (final Object secItem : rawSections) {
                    if (secItem instanceof Map<?, ?> secMap) {
                        sections.add(new McpHelpCatalog.GuideSection(
                                stringValue(secMap.get("id")),
                                stringValue(secMap.get("heading")),
                                intValue(secMap.get("level"), 2),
                                stringValue(secMap.get("parentHeading")),
                                intValue(secMap.get("startLine"), 1),
                                intValue(secMap.get("endLine"), 1),
                                stringValue(secMap.get("content")),
                                stringList(secMap.get("relatedOperations"))));
                    }
                }
            }
            out.add(new McpHelpCatalog.GuideEntry(
                    stringValue(map.get("id")),
                    stringValue(map.get("uri")),
                    stringValue(map.get("title")),
                    stringValue(map.get("description")),
                    intValue(map.get("lineCount"), 0),
                    List.copyOf(sections),
                    stringList(map.get("relatedOperations"))));
        }
        return List.copyOf(out);
    }

    private static Map<String, Object> objectMap(final Object raw) {
        if (!(raw instanceof Map<?, ?> map)) {
            return Map.of();
        }
        final LinkedHashMap<String, Object> copy = new LinkedHashMap<>();
        for (final Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() instanceof String key) {
                copy.put(key, normalizeNested(entry.getValue()));
            }
        }
        return copy;
    }

    private static Object normalizeNested(final Object value) {
        if (value instanceof Map<?, ?> map) {
            return objectMap(map);
        }
        if (value instanceof List<?> list) {
            final ArrayList<Object> copy = new ArrayList<>(list.size());
            for (final Object item : list) {
                copy.add(normalizeNested(item));
            }
            return copy;
        }
        return value;
    }

    private static List<String> stringList(final Object raw) {
        if (!(raw instanceof List<?> list)) {
            return List.of();
        }
        final ArrayList<String> out = new ArrayList<>(list.size());
        for (final Object item : list) {
            if (item instanceof String text) {
                out.add(text);
            }
        }
        return List.copyOf(out);
    }

    private static String stringValue(final Object raw) {
        return raw instanceof String text ? text : "";
    }

    private static int intValue(final Object raw, final int fallback) {
        return raw instanceof Number number ? number.intValue() : fallback;
    }

    /**
     * Convenience helper decoding a UTF-8 JSON string into a catalog.
     *
     * @param json UTF-8 JSON string
     * @return decoded help catalog
     * @throws IOException if decoding fails
     */
    public static McpHelpCatalog decodeString(final String json) throws IOException {
        return decode(Objects.requireNonNull(json, "json").getBytes(StandardCharsets.UTF_8));
    }
}
