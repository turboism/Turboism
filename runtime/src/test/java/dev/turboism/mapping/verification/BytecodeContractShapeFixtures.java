package dev.turboism.mapping.verification;

import com.fasterxml.jackson.core.util.DefaultIndenter;
import com.fasterxml.jackson.core.util.DefaultPrettyPrinter;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Test-only reader and atomic writer for separated {@code bytecode-contract-shapes/<contractId>.json}
 * fixtures holding full {@code expectedShape} instruction-token arrays for offline {@code firstDiff}
 * diagnostics and digest-drift verification.
 */
final class BytecodeContractShapeFixtures {

    static final String FORMAT = "turboism.bytecode.contract.shapes";
    static final int SCHEMA_VERSION = 1;
    static final Path DEFAULT_SHAPES_DIR =
            Path.of("runtime/src/test/resources/dev/turboism/mapping/bytecode-contract-shapes");

    private static final String RANGE_SEPARATOR = "..";
    private static final ObjectMapper MAPPER = new ObjectMapper().enable(SerializationFeature.INDENT_OUTPUT);
    private static final DefaultPrettyPrinter PRETTY_PRINTER = createPrettyPrinter();

    private BytecodeContractShapeFixtures() {}

    record MethodShapeFixture(List<String> expectedShape, Map<String, List<String>> overrides) {
        MethodShapeFixture {
            expectedShape = List.copyOf(Objects.requireNonNull(expectedShape, "expectedShape"));
            final Map<String, List<String>> copy = new LinkedHashMap<>();
            for (final Map.Entry<String, List<String>> entry :
                    Objects.requireNonNull(overrides, "overrides").entrySet()) {
                copy.put(entry.getKey(), List.copyOf(entry.getValue()));
            }
            overrides = Collections.unmodifiableMap(copy);
        }

        List<String> resolveForVersion(final String version) {
            if (version != null && !overrides.isEmpty()) {
                final List<String> exact = overrides.get(version);
                if (exact != null) {
                    return exact;
                }
                for (final Map.Entry<String, List<String>> entry : overrides.entrySet()) {
                    if (entry.getKey().contains(RANGE_SEPARATOR) && matchesRange(entry.getKey(), version)) {
                        return entry.getValue();
                    }
                }
            }
            return expectedShape.isEmpty() ? null : expectedShape;
        }
    }

    record ContractShapeFixture(String contractId, Map<String, MethodShapeFixture> methods) {
        ContractShapeFixture {
            Objects.requireNonNull(contractId, "contractId");
            methods = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(methods, "methods")));
        }

        List<String> resolveExpectedShape(final String methodKey, final String version) {
            final MethodShapeFixture method = methods.get(methodKey);
            return method == null ? null : method.resolveForVersion(version);
        }
    }

    static ContractShapeFixture load(final Path fixturePath) throws IOException {
        final JsonNode root = MAPPER.readTree(Files.readString(fixturePath, StandardCharsets.UTF_8));
        if (root == null || !root.isObject()) {
            throw new IllegalStateException("Expected JSON object in shape fixture " + fixturePath);
        }
        final String format = root.path("format").asText("");
        if (!FORMAT.equals(format)) {
            throw new IllegalStateException(
                    "Shape fixture format must be " + FORMAT + " (got " + format + ") in " + fixturePath);
        }
        final int schemaVersion = root.path("schemaVersion").asInt(-1);
        if (schemaVersion != SCHEMA_VERSION) {
            throw new IllegalStateException(
                    "Unsupported shape fixture schemaVersion " + schemaVersion + " in " + fixturePath);
        }
        final String contractId = root.path("contractId").asText("");
        if (contractId.isBlank()) {
            throw new IllegalStateException("Missing contractId in shape fixture " + fixturePath);
        }
        final JsonNode methodsNode = root.get("methods");
        if (methodsNode == null || !methodsNode.isObject()) {
            throw new IllegalStateException("Missing methods object in shape fixture " + fixturePath);
        }
        final Map<String, MethodShapeFixture> methods = new LinkedHashMap<>();
        final Iterator<Map.Entry<String, JsonNode>> methodFields = methodsNode.fields();
        while (methodFields.hasNext()) {
            final Map.Entry<String, JsonNode> entry = methodFields.next();
            final String methodKey = entry.getKey();
            final JsonNode methodNode = entry.getValue();
            if (methodNode == null || !methodNode.isObject()) {
                throw new IllegalStateException("Expected object for method '" + methodKey + "' in " + fixturePath);
            }
            final List<String> baseShape = readStringArray(methodNode.get("expectedShape"), fixturePath, methodKey);
            final Map<String, List<String>> overrides = new LinkedHashMap<>();
            final JsonNode overridesNode = methodNode.get("overrides");
            if (overridesNode != null && overridesNode.isObject()) {
                final Iterator<Map.Entry<String, JsonNode>> ovFields = overridesNode.fields();
                while (ovFields.hasNext()) {
                    final Map.Entry<String, JsonNode> ov = ovFields.next();
                    final JsonNode ovNode = ov.getValue();
                    if (ovNode != null && ovNode.isObject() && ovNode.has("expectedShape")) {
                        overrides.put(
                                ov.getKey(),
                                readStringArray(
                                        ovNode.get("expectedShape"), fixturePath, methodKey + "@" + ov.getKey()));
                    }
                }
            }
            methods.put(methodKey, new MethodShapeFixture(baseShape, overrides));
        }
        return new ContractShapeFixture(contractId, methods);
    }

    static ObjectNode buildFixtureDocument(final String contractId, final ObjectNode methodsNode) {
        final ObjectNode root = MAPPER.createObjectNode();
        root.put("format", FORMAT);
        root.put("schemaVersion", SCHEMA_VERSION);
        root.put("contractId", contractId);
        root.set("methods", methodsNode);
        return root;
    }

    static ArrayNode toArrayNode(final List<String> tokens) {
        final ArrayNode array = MAPPER.createArrayNode();
        for (final String token : tokens) {
            array.add(token);
        }
        return array;
    }

    static String formatPrettyJson(final JsonNode root) throws IOException {
        return MAPPER.writer(PRETTY_PRINTER).writeValueAsString(root) + "\n";
    }

    static boolean writeJsonAtomicallyIfChanged(final Path targetPath, final JsonNode root) throws IOException {
        return writeStringAtomicallyIfChanged(targetPath, formatPrettyJson(root));
    }

    static boolean writeStringAtomicallyIfChanged(final Path targetPath, final String content) throws IOException {
        if (Files.isRegularFile(targetPath)) {
            final String existing = Files.readString(targetPath, StandardCharsets.UTF_8);
            if (existing.equals(content)) {
                return false;
            }
        }
        final Path parent = targetPath.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        final Path tmp = Files.createTempFile(parent, targetPath.getFileName().toString() + ".", ".tmp");
        try {
            Files.writeString(tmp, content, StandardCharsets.UTF_8);
            try {
                Files.move(tmp, targetPath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (final AtomicMoveNotSupportedException ignored) {
                Files.move(tmp, targetPath, StandardCopyOption.REPLACE_EXISTING);
            }
            return true;
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    private static List<String> readStringArray(final JsonNode node, final Path fixturePath, final String context) {
        if (node == null || node.isNull()) {
            return List.of();
        }
        if (!node.isArray() || node.isEmpty()) {
            throw new IllegalStateException(
                    "expectedShape must be a non-empty string array for " + context + " in " + fixturePath);
        }
        final List<String> tokens = new ArrayList<>(node.size());
        for (int i = 0; i < node.size(); i++) {
            final JsonNode item = node.get(i);
            if (!item.isTextual() || item.asText().isBlank()) {
                throw new IllegalStateException(
                        "expectedShape[" + i + "] must be a non-blank string for " + context + " in " + fixturePath);
            }
            tokens.add(item.asText());
        }
        return tokens;
    }

    private static boolean matchesRange(final String range, final String version) {
        final int sep = range.indexOf(RANGE_SEPARATOR);
        if (sep <= 0 || sep + RANGE_SEPARATOR.length() >= range.length()) {
            return false;
        }
        final String min = range.substring(0, sep);
        final String max = range.substring(sep + RANGE_SEPARATOR.length());
        return compareVersions(version, min) >= 0 && compareVersions(version, max) <= 0;
    }

    private static int compareVersions(final String left, final String right) {
        final String[] l = left.split("\\.");
        final String[] r = right.split("\\.");
        final int len = Math.max(l.length, r.length);
        for (int i = 0; i < len; i++) {
            final int lv = i < l.length ? parseIntSafe(l[i]) : 0;
            final int rv = i < r.length ? parseIntSafe(r[i]) : 0;
            if (lv != rv) {
                return Integer.compare(lv, rv);
            }
        }
        return 0;
    }

    private static int parseIntSafe(final String part) {
        try {
            return Integer.parseInt(part);
        } catch (final NumberFormatException ignored) {
            return 0;
        }
    }

    private static DefaultPrettyPrinter createPrettyPrinter() {
        final DefaultPrettyPrinter printer = new DefaultPrettyPrinter();
        printer.indentObjectsWith(new DefaultIndenter("  ", "\n"));
        printer.indentArraysWith(DefaultPrettyPrinter.FixedSpaceIndenter.instance);
        return printer;
    }
}
