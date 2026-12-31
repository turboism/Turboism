package dev.turboism.validation.shared.mapping;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Lightweight version-aware resolver for externalized validation probe host mappings.
 *
 * <p>Reads {@code META-INF/turboism/probe-host-mappings.json} packaged by
 * {@code validation/shared/probe-build.sh} without external JSON dependencies, using the same
 * {@code default} + {@code overrides} ({@code "5.0.00..5.0.06": null}) model as
 * {@code host-class-catalog.json}.
 */
public final class ProbeHostMappingResolver {

    public static final String RESOURCE_PATH = "/META-INF/turboism/probe-host-mappings.json";
    public static final String EXPECTED_FORMAT = "turboism.probe-host-mappings/v1";
    public static final String HOST_VERSION_PROPERTY = "turboism.validation.hostVersion";
    public static final String MAPPINGS_PATH_PROPERTY = "turboism.validation.probeHostMappingsPath";
    private static final Path DEFAULT_REPO_MAPPINGS_PATH = Path.of("validation/shared/probe-host-mappings.json");

    private static volatile ProbeHostMappingResolver defaultInstance;

    private final Map<String, ClassMapping> classes;

    private ProbeHostMappingResolver(final Map<String, ClassMapping> classes) {
        this.classes = Collections.unmodifiableMap(classes);
    }

    /**
     * Loads and caches the resolver backed by the packaged {@value #RESOURCE_PATH} resource,
     * falling back to {@value #MAPPINGS_PATH_PROPERTY} or {@code validation/shared/probe-host-mappings.json}
     * when running standalone offline self-checks outside a packaged probe JAR.
     *
     * @return the shared resolver instance
     */
    public static ProbeHostMappingResolver loadDefault() {
        ProbeHostMappingResolver cached = defaultInstance;
        if (cached != null) {
            return cached;
        }
        synchronized (ProbeHostMappingResolver.class) {
            if (defaultInstance == null) {
                try (InputStream stream = ProbeHostMappingResolver.class.getResourceAsStream(RESOURCE_PATH)) {
                    if (stream != null) {
                        defaultInstance = load(stream);
                    } else {
                        final String overridePath =
                                System.getProperty(MAPPINGS_PATH_PROPERTY, "").trim();
                        final Path fallback =
                                overridePath.isEmpty() ? DEFAULT_REPO_MAPPINGS_PATH : Path.of(overridePath);
                        if (!Files.isRegularFile(fallback)) {
                            throw new IllegalStateException("Missing packaged probe host mappings resource: "
                                    + RESOURCE_PATH
                                    + " (and fallback file "
                                    + fallback
                                    + " not found); package via validation/shared/probe-build.sh");
                        }
                        defaultInstance = load(fallback);
                    }
                } catch (IOException failure) {
                    throw new IllegalStateException("Failed to read " + RESOURCE_PATH, failure);
                }
            }
            return defaultInstance;
        }
    }

    /**
     * Loads a resolver from an input stream containing UTF-8 JSON.
     *
     * @param stream UTF-8 JSON stream
     * @return parsed resolver
     * @throws IOException if the stream cannot be read
     */
    public static ProbeHostMappingResolver load(final InputStream stream) throws IOException {
        Objects.requireNonNull(stream, "stream");
        return parse(new String(stream.readAllBytes(), StandardCharsets.UTF_8));
    }

    /**
     * Loads a resolver from a JSON file path.
     *
     * @param path path to {@code probe-host-mappings.json}
     * @return parsed resolver
     * @throws IOException if the file cannot be read
     */
    public static ProbeHostMappingResolver load(final Path path) throws IOException {
        Objects.requireNonNull(path, "path");
        return parse(Files.readString(path, StandardCharsets.UTF_8));
    }

    /**
     * Parses a resolver from raw JSON text.
     *
     * @param jsonText raw JSON content
     * @return parsed resolver
     */
    public static ProbeHostMappingResolver parse(final String jsonText) {
        Objects.requireNonNull(jsonText, "jsonText");
        final Map<String, Object> root = new Reader(jsonText).expectObject();
        final Object format = root.get("format");
        if (!EXPECTED_FORMAT.equals(format)) {
            throw new IllegalArgumentException(
                    "Unsupported probe-host-mappings format: expected " + EXPECTED_FORMAT + ", got " + format);
        }
        final Map<String, Object> rawClasses = asObject(root.get("classes"), "classes");
        final Map<String, ClassMapping> parsed = new LinkedHashMap<>();
        for (final Map.Entry<String, Object> entry : rawClasses.entrySet()) {
            final String key = entry.getKey();
            final Map<String, Object> body = asObject(entry.getValue(), "classes." + key);
            final VersionedValue classValue = parseVersionedValue(body, "classes." + key);
            final Map<String, VersionedValue> fields = new LinkedHashMap<>();
            if (body.containsKey("fields") && body.get("fields") != null) {
                final Map<String, Object> rawFields = asObject(body.get("fields"), "classes." + key + ".fields");
                for (final Map.Entry<String, Object> fieldEntry : rawFields.entrySet()) {
                    final Map<String, Object> fieldBody =
                            asObject(fieldEntry.getValue(), "classes." + key + ".fields." + fieldEntry.getKey());
                    fields.put(
                            fieldEntry.getKey(),
                            parseVersionedValue(fieldBody, "classes." + key + ".fields." + fieldEntry.getKey()));
                }
            }
            final Map<String, MethodMapping> methods = new LinkedHashMap<>();
            if (body.containsKey("methods") && body.get("methods") != null) {
                final Map<String, Object> rawMethods = asObject(body.get("methods"), "classes." + key + ".methods");
                for (final Map.Entry<String, Object> methodEntry : rawMethods.entrySet()) {
                    final String methodKey = methodEntry.getKey();
                    final String context = "classes." + key + ".methods." + methodKey;
                    final Map<String, Object> methodBody = asObject(methodEntry.getValue(), context);
                    final VersionedValue nameValue = parseVersionedValue(methodBody, context);
                    VersionedValue descriptorValue = null;
                    if (methodBody.containsKey("descriptors") && methodBody.get("descriptors") != null) {
                        descriptorValue = parseVersionedValue(
                                asObject(methodBody.get("descriptors"), context + ".descriptors"),
                                context + ".descriptors");
                    }
                    methods.put(methodKey, new MethodMapping(nameValue, descriptorValue));
                }
            }
            parsed.put(key, new ClassMapping(classValue, fields, methods));
        }
        return new ProbeHostMappingResolver(parsed);
    }

    /**
     * Returns the host version pinned by the validation runner, or an empty string if absent.
     *
     * @return trimmed host version string or {@code ""}
     */
    public static String detectHostVersion() {
        final String raw = System.getProperty(HOST_VERSION_PROPERTY, "");
        return raw == null ? "" : raw.trim();
    }

    /**
     * Resolves the binary class name for {@code symbolKey} on {@code hostVersion}.
     *
     * @param symbolKey logical class key in {@code probe-host-mappings.json}
     * @param hostVersion Cubism host version (e.g. {@code "5.3.03"}), or blank for default
     * @return resolved binary class name, or empty when explicitly unavailable on {@code hostVersion}
     */
    public Optional<String> resolveClass(final String symbolKey, final String hostVersion) {
        return requireClass(symbolKey).className().resolve(hostVersion);
    }

    /**
     * Returns whether {@code symbolKey} is available on {@code hostVersion}.
     *
     * @param symbolKey logical class key
     * @param hostVersion Cubism host version
     * @return {@code true} when the symbol resolves to a non-null class name
     */
    public boolean isAvailable(final String symbolKey, final String hostVersion) {
        return resolveClass(symbolKey, hostVersion).isPresent();
    }

    /**
     * Resolves a field name for {@code symbolKey} on {@code hostVersion}.
     *
     * @param symbolKey logical class key
     * @param fieldKey logical field key
     * @param hostVersion Cubism host version
     * @return resolved field name, or empty when the class or field is unavailable
     */
    public Optional<String> resolveField(final String symbolKey, final String fieldKey, final String hostVersion) {
        final ClassMapping mapping = requireClass(symbolKey);
        if (mapping.className().resolve(hostVersion).isEmpty()) {
            return Optional.empty();
        }
        final VersionedValue field = mapping.fields().get(fieldKey);
        if (field == null) {
            throw new IllegalArgumentException(
                    "Unknown probe field mapping '" + fieldKey + "' for class '" + symbolKey + "'");
        }
        return field.resolve(hostVersion);
    }

    /**
     * Resolves a method name for {@code symbolKey} on {@code hostVersion}.
     *
     * @param symbolKey logical class key
     * @param methodKey logical method key
     * @param hostVersion Cubism host version
     * @return resolved method name, or empty when the class or method is unavailable
     */
    public Optional<String> resolveMethod(final String symbolKey, final String methodKey, final String hostVersion) {
        final ClassMapping mapping = requireClass(symbolKey);
        if (mapping.className().resolve(hostVersion).isEmpty()) {
            return Optional.empty();
        }
        final MethodMapping method = mapping.methods().get(methodKey);
        if (method == null) {
            throw new IllegalArgumentException(
                    "Unknown probe method mapping '" + methodKey + "' for class '" + symbolKey + "'");
        }
        return method.name().resolve(hostVersion);
    }

    /**
     * Resolves the optional JVM method descriptor for {@code symbolKey}.{@code methodKey}.
     *
     * @param symbolKey logical class key
     * @param methodKey logical method key
     * @param hostVersion Cubism host version
     * @return resolved JVM method descriptor, or empty if absent or unavailable
     */
    public Optional<String> resolveMethodDescriptor(
            final String symbolKey, final String methodKey, final String hostVersion) {
        final ClassMapping mapping = requireClass(symbolKey);
        if (mapping.className().resolve(hostVersion).isEmpty()) {
            return Optional.empty();
        }
        final MethodMapping method = mapping.methods().get(methodKey);
        if (method == null || method.descriptor() == null) {
            return Optional.empty();
        }
        return method.descriptor().resolve(hostVersion);
    }

    /**
     * Resolves the binary class name for {@code symbolKey} on {@code hostVersion}, throwing if unavailable.
     */
    public String resolveClassOrThrow(final String symbolKey, final String hostVersion) {
        return resolveClass(symbolKey, hostVersion)
                .orElseThrow(() -> new IllegalStateException("Probe class mapping '" + symbolKey
                        + "' is unavailable on host version '" + hostVersion + "'"));
    }

    /**
     * Resolves the binary class name for {@code symbolKey} using {@link #detectHostVersion()}.
     */
    public String resolveClassOrThrow(final String symbolKey) {
        return resolveClassOrThrow(symbolKey, detectHostVersion());
    }

    /**
     * Resolves the JVM internal class name ({@code /}-separated) for {@code symbolKey} on {@code hostVersion}.
     */
    public Optional<String> resolveClassInternal(final String symbolKey, final String hostVersion) {
        return resolveClass(symbolKey, hostVersion).map(name -> name.replace('.', '/'));
    }

    /**
     * Resolves the JVM internal class name ({@code /}-separated) for {@code symbolKey} on {@code hostVersion}, throwing if unavailable.
     */
    public String resolveClassInternalOrThrow(final String symbolKey, final String hostVersion) {
        return resolveClassOrThrow(symbolKey, hostVersion).replace('.', '/');
    }

    /**
     * Resolves the JVM internal class name ({@code /}-separated) for {@code symbolKey} using {@link #detectHostVersion()}.
     */
    public String resolveClassInternalOrThrow(final String symbolKey) {
        return resolveClassInternalOrThrow(symbolKey, detectHostVersion());
    }

    /**
     * Returns all distinct non-null binary class names declared for {@code symbolKey} across default and overrides.
     */
    public Set<String> resolveAllClassNames(final String symbolKey) {
        return requireClass(symbolKey).className().allValues();
    }

    /**
     * Returns all distinct non-null JVM internal class names ({@code /}-separated) declared for {@code symbolKey}.
     */
    public Set<String> resolveAllInternalClassNames(final String symbolKey) {
        final Set<String> out = new LinkedHashSet<>();
        for (final String name : resolveAllClassNames(symbolKey)) {
            out.add(name.replace('.', '/'));
        }
        return Collections.unmodifiableSet(out);
    }

    /**
     * Resolves a field name for {@code symbolKey} on {@code hostVersion}, throwing if unavailable.
     */
    public String resolveFieldOrThrow(final String symbolKey, final String fieldKey, final String hostVersion) {
        return resolveField(symbolKey, fieldKey, hostVersion)
                .orElseThrow(() -> new IllegalStateException("Probe field mapping '"
                        + symbolKey
                        + "."
                        + fieldKey
                        + "' is unavailable on host version '"
                        + hostVersion
                        + "'"));
    }

    /**
     * Resolves a field name for {@code symbolKey} using {@link #detectHostVersion()}.
     */
    public String resolveFieldOrThrow(final String symbolKey, final String fieldKey) {
        return resolveFieldOrThrow(symbolKey, fieldKey, detectHostVersion());
    }

    /**
     * Resolves a method name for {@code symbolKey} on {@code hostVersion}, throwing if unavailable.
     */
    public String resolveMethodOrThrow(final String symbolKey, final String methodKey, final String hostVersion) {
        return resolveMethod(symbolKey, methodKey, hostVersion)
                .orElseThrow(() -> new IllegalStateException("Probe method mapping '"
                        + symbolKey
                        + "."
                        + methodKey
                        + "' is unavailable on host version '"
                        + hostVersion
                        + "'"));
    }

    /**
     * Resolves a method name for {@code symbolKey} using {@link #detectHostVersion()}.
     */
    public String resolveMethodOrThrow(final String symbolKey, final String methodKey) {
        return resolveMethodOrThrow(symbolKey, methodKey, detectHostVersion());
    }

    /**
     * Resolves a method descriptor for {@code symbolKey} on {@code hostVersion}, throwing if unavailable.
     */
    public String resolveMethodDescriptorOrThrow(
            final String symbolKey, final String methodKey, final String hostVersion) {
        return resolveMethodDescriptor(symbolKey, methodKey, hostVersion)
                .orElseThrow(() -> new IllegalStateException("Probe method descriptor '"
                        + symbolKey
                        + "."
                        + methodKey
                        + "' is unavailable on host version '"
                        + hostVersion
                        + "'"));
    }

    /**
     * Resolves a method descriptor for {@code symbolKey} using {@link #detectHostVersion()}.
     */
    public String resolveMethodDescriptorOrThrow(final String symbolKey, final String methodKey) {
        return resolveMethodDescriptorOrThrow(symbolKey, methodKey, detectHostVersion());
    }

    private ClassMapping requireClass(final String symbolKey) {
        Objects.requireNonNull(symbolKey, "symbolKey");
        final ClassMapping mapping = classes.get(symbolKey);
        if (mapping == null) {
            throw new IllegalArgumentException("Unknown probe class mapping: " + symbolKey);
        }
        return mapping;
    }

    private static VersionedValue parseVersionedValue(final Map<String, Object> body, final String context) {
        if (!body.containsKey("default")) {
            throw new IllegalArgumentException(context + " is missing required 'default' entry");
        }
        final String defaultValue = asNullableString(body.get("default"), context + ".default");
        final Map<String, String> overrides = new LinkedHashMap<>();
        if (body.containsKey("overrides") && body.get("overrides") != null) {
            final Map<String, Object> rawOverrides = asObject(body.get("overrides"), context + ".overrides");
            for (final Map.Entry<String, Object> entry : rawOverrides.entrySet()) {
                validateVersionSpec(entry.getKey(), context + ".overrides");
                overrides.put(
                        entry.getKey(), asNullableString(entry.getValue(), context + ".overrides." + entry.getKey()));
            }
        }
        return new VersionedValue(defaultValue, overrides);
    }

    private static void validateVersionSpec(final String spec, final String context) {
        if (spec == null || spec.isBlank()) {
            throw new IllegalArgumentException(context + " contains blank version spec");
        }
        final int rangeIdx = spec.indexOf("..");
        if (rangeIdx >= 0) {
            final String start = spec.substring(0, rangeIdx);
            final String end = spec.substring(rangeIdx + 2);
            final int[] min = parseVersionParts(start);
            final int[] max = parseVersionParts(end);
            if (min == null || max == null || compareVersions(min, max) > 0) {
                throw new IllegalArgumentException(context + " has invalid version range: " + spec);
            }
        } else if (parseVersionParts(spec) == null) {
            throw new IllegalArgumentException(context + " has invalid version key: " + spec);
        }
    }

    static boolean matchesVersionSpec(final String spec, final String hostVersion) {
        final int[] actual = parseVersionParts(hostVersion);
        if (actual == null) {
            return false;
        }
        final int rangeIdx = spec.indexOf("..");
        if (rangeIdx >= 0) {
            final int[] min = parseVersionParts(spec.substring(0, rangeIdx));
            final int[] max = parseVersionParts(spec.substring(rangeIdx + 2));
            return min != null && max != null && compareVersions(actual, min) >= 0 && compareVersions(actual, max) <= 0;
        }
        final int[] exact = parseVersionParts(spec);
        return exact != null && compareVersions(actual, exact) == 0;
    }

    private static int[] parseVersionParts(final String raw) {
        if (raw == null) {
            return null;
        }
        final String trimmed = raw.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        final String[] tokens = trimmed.split("\\.");
        if (tokens.length < 2 || tokens.length > 3) {
            return null;
        }
        final int[] parts = new int[3];
        for (int i = 0; i < tokens.length; i++) {
            if (tokens[i].isEmpty()) {
                return null;
            }
            for (int j = 0; j < tokens[i].length(); j++) {
                if (!Character.isDigit(tokens[i].charAt(j))) {
                    return null;
                }
            }
            parts[i] = Integer.parseInt(tokens[i]);
        }
        return parts;
    }

    private static int compareVersions(final int[] left, final int[] right) {
        for (int i = 0; i < 3; i++) {
            final int cmp = Integer.compare(left[i], right[i]);
            if (cmp != 0) {
                return cmp;
            }
        }
        return 0;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asObject(final Object value, final String context) {
        if (!(value instanceof Map<?, ?> map)) {
            throw new IllegalArgumentException(context + " must be a JSON object");
        }
        return (Map<String, Object>) map;
    }

    private static String asNullableString(final Object value, final String context) {
        if (value == null) {
            return null;
        }
        if (!(value instanceof String str)) {
            throw new IllegalArgumentException(context + " must be a string or null");
        }
        return str;
    }

    private record ClassMapping(
            VersionedValue className, Map<String, VersionedValue> fields, Map<String, MethodMapping> methods) {}

    private record MethodMapping(VersionedValue name, VersionedValue descriptor) {}

    private record VersionedValue(String defaultValue, Map<String, String> overrides) {
        Optional<String> resolve(final String hostVersion) {
            if (hostVersion != null && !hostVersion.isBlank()) {
                for (final Map.Entry<String, String> entry : overrides.entrySet()) {
                    if (matchesVersionSpec(entry.getKey(), hostVersion)) {
                        return Optional.ofNullable(entry.getValue());
                    }
                }
            }
            return Optional.ofNullable(defaultValue);
        }

        Set<String> allValues() {
            final Set<String> out = new LinkedHashSet<>();
            if (defaultValue != null) {
                out.add(defaultValue);
            }
            for (final String value : overrides.values()) {
                if (value != null) {
                    out.add(value);
                }
            }
            return Collections.unmodifiableSet(out);
        }
    }

    /** Minimal dependency-free JSON reader for {@code probe-host-mappings.json}. */
    private static final class Reader {
        private final String input;
        private int pos;

        Reader(final String input) {
            this.input = input;
        }

        Map<String, Object> expectObject() {
            skipWhitespace();
            final Map<String, Object> result = nextObject();
            skipWhitespace();
            if (pos != input.length()) {
                throw new IllegalArgumentException("Unexpected trailing JSON content at index " + pos);
            }
            return result;
        }

        private Object nextValue() {
            skipWhitespace();
            if (pos >= input.length()) {
                throw new IllegalArgumentException("Unexpected end of JSON input");
            }
            final char ch = input.charAt(pos);
            return switch (ch) {
                case '{' -> nextObject();
                case '"' -> nextString();
                case 'n' -> nextLiteral("null", null);
                case 't' -> nextLiteral("true", Boolean.TRUE);
                case 'f' -> nextLiteral("false", Boolean.FALSE);
                default -> {
                    if (ch == '-' || (ch >= '0' && ch <= '9')) {
                        yield nextNumber();
                    }
                    throw new IllegalArgumentException("Unexpected JSON token '" + ch + "' at index " + pos);
                }
            };
        }

        private Map<String, Object> nextObject() {
            expectChar('{');
            final Map<String, Object> map = new LinkedHashMap<>();
            skipWhitespace();
            if (peek('}')) {
                pos++;
                return map;
            }
            while (true) {
                skipWhitespace();
                final String key = nextString();
                skipWhitespace();
                expectChar(':');
                final Object value = nextValue();
                map.put(key, value);
                skipWhitespace();
                if (peek(',')) {
                    pos++;
                    continue;
                }
                if (peek('}')) {
                    pos++;
                    return map;
                }
                throw new IllegalArgumentException("Expected ',' or '}' at index " + pos);
            }
        }

        private String nextString() {
            expectChar('"');
            final StringBuilder out = new StringBuilder();
            while (pos < input.length()) {
                final char ch = input.charAt(pos++);
                if (ch == '"') {
                    return out.toString();
                }
                if (ch == '\\') {
                    if (pos >= input.length()) {
                        throw new IllegalArgumentException("Unterminated escape sequence");
                    }
                    final char esc = input.charAt(pos++);
                    switch (esc) {
                        case '"', '\\', '/' -> out.append(esc);
                        case 'b' -> out.append('\b');
                        case 'f' -> out.append('\f');
                        case 'n' -> out.append('\n');
                        case 'r' -> out.append('\r');
                        case 't' -> out.append('\t');
                        case 'u' -> {
                            if (pos + 4 > input.length()) {
                                throw new IllegalArgumentException("Incomplete unicode escape");
                            }
                            out.append((char) Integer.parseInt(input.substring(pos, pos + 4), 16));
                            pos += 4;
                        }
                        default -> throw new IllegalArgumentException("Invalid JSON escape: \\" + esc);
                    }
                } else {
                    out.append(ch);
                }
            }
            throw new IllegalArgumentException("Unterminated JSON string");
        }

        private Number nextNumber() {
            final int start = pos;
            if (peek('-')) {
                pos++;
            }
            while (pos < input.length() && Character.isDigit(input.charAt(pos))) {
                pos++;
            }
            final String raw = input.substring(start, pos);
            return Long.parseLong(raw);
        }

        private Object nextLiteral(final String literal, final Object value) {
            if (!input.startsWith(literal, pos)) {
                throw new IllegalArgumentException("Expected '" + literal + "' at index " + pos);
            }
            pos += literal.length();
            return value;
        }

        private void expectChar(final char expected) {
            if (pos >= input.length() || input.charAt(pos) != expected) {
                throw new IllegalArgumentException("Expected '" + expected + "' at index " + pos);
            }
            pos++;
        }

        private boolean peek(final char expected) {
            return pos < input.length() && input.charAt(pos) == expected;
        }

        private void skipWhitespace() {
            while (pos < input.length()) {
                final char ch = input.charAt(pos);
                if (ch == ' ' || ch == '\t' || ch == '\r' || ch == '\n') {
                    pos++;
                } else {
                    break;
                }
            }
        }
    }
}
