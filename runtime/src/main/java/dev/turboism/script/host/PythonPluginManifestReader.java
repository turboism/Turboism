package dev.turboism.script.host;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.core.descriptor.DescriptorParseException;
import dev.turboism.core.descriptor.PluginDescriptorParser;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.runtime.json.RuntimeJsonFields;
import dev.turboism.sdk.io.BoundedInput;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.script.ScriptLanguage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Parses and validates full-lifecycle Python plugin manifests located at
 * {@code <turboism.home>/plugins/<plugin-dir>/plugin.json}.
 *
 * <p>Schema versions 2 through 5 are validated and constructed through the shared
 * {@link PluginDescriptorParser}. Legacy v2 Python manifest fields (top-level {@code hotReload},
 * string shorthand in {@code permissions} and {@code authors}, and {@code dependencies[]} using
 * {@code versionRange}/{@code optional}) are normalized into the canonical schema structure before
 * parsing.</p>
 */
public final class PythonPluginManifestReader {

    /** Expected filename of a Python plugin manifest inside each plugin directory. */
    public static final String MANIFEST_FILE = "plugin.json";

    /** Maximum allowed size in bytes of a Python plugin {@code plugin.json} manifest file. */
    public static final int MAX_MANIFEST_BYTES = 64 * 1024;

    /** Maximum number of permissions a Python plugin manifest may declare (parity with catalog v2). */
    public static final int MAX_PERMISSIONS = 100;

    private static final String CANONICAL_FORMAT = "turboism.plugin.meta";
    private static final String DEFAULT_TURBOISM_API = "[0.70.0,1.0.0)";
    private static final String DEFAULT_LICENSE = "Unspecified";
    private static final String DEFAULT_DEPENDENCY_RANGE = "[0.0.0,)";
    private static final String DEFAULT_PERMISSION_SCOPE = "application";
    private static final String DEFAULT_PERMISSION_REASON = "Declared by Python plugin manifest.";
    private static final String DEFAULT_VENDOR_DIR = "vendor";
    private static final Set<String> ALLOWED_PYTHON_FIELDS = Set.of("requiresPython", "vendorDir");
    private static final ObjectMapper MAPPER = RuntimeJson.standard();
    private static final PluginDescriptorParser DESCRIPTOR_PARSER = new PluginDescriptorParser();

    private PythonPluginManifestReader() {}

    /**
     * Reads and validates {@code plugin.json} for a Python plugin directory under {@code pluginRoot}.
     *
     * @param pluginRoot confined plugins root directory
     * @param pluginDir candidate Python plugin directory
     * @return parsed descriptor and entrypoint specification
     * @throws IOException when the manifest cannot be read
     */
    public static ParsedPythonPlugin read(final Path pluginRoot, final Path pluginDir) throws IOException {
        final Path root = pluginRoot.toAbsolutePath().normalize();
        final Path dir = pluginDir.toAbsolutePath().normalize();
        if (!dir.startsWith(root) || !pathHasNoLinks(root, dir)) {
            throw new IllegalArgumentException("Python plugin directory must not traverse symbolic links");
        }
        final Path manifestPath = dir.resolve(MANIFEST_FILE).normalize();
        if (!pathHasNoLinks(root, manifestPath) || !isRegularFile(manifestPath)) {
            throw new IllegalArgumentException("Missing regular " + MANIFEST_FILE + " in " + dir.getFileName());
        }
        final byte[] bytes;
        try (InputStream in = Files.newInputStream(manifestPath, LinkOption.NOFOLLOW_LINKS)) {
            bytes = BoundedInput.readNBytes(
                    in,
                    MAX_MANIFEST_BYTES,
                    () -> new IllegalArgumentException("Python plugin.json exceeds " + MAX_MANIFEST_BYTES + " bytes"));
        }
        final JsonNode node = MAPPER.readTree(bytes);
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException("Python plugin.json must contain a single JSON object");
        }

        ScriptLanguage.fromId(requiredText(node, "language", 32));
        final String rawEntry = requiredText(node, "entry", 512);
        final EntryTarget entryTarget = parseEntry(root, dir, rawEntry);
        final PythonConfig pythonConfig = parsePythonConfig(root, dir, node.get("python"));

        final List<String> warnings = new ArrayList<>();
        final ObjectNode normalized = normalize((ObjectNode) node, warnings);
        final PluginDescriptor descriptor = parseDescriptor(normalized, rawEntry, manifestPath.toString());
        return new ParsedPythonPlugin(
                descriptor,
                new PythonPluginSpec(
                        dir,
                        entryTarget.file(),
                        entryTarget.symbol(),
                        pythonConfig.requiresPython(),
                        pythonConfig.vendorDir()),
                warnings);
    }

    /**
     * Parses and validates {@code plugin.json} bytes against the in-memory entry layout of a
     * Python plugin archive without extracting files to disk.
     *
     * @param manifestBytes raw UTF-8 JSON bytes of {@code plugin.json} (bounded by {@link #MAX_MANIFEST_BYTES})
     * @param sourceDescription human-readable source identifier for parse diagnostics
     * @param relativeFiles normalized forward-slash relative paths of regular files under the plugin root
     * @param relativeDirectories normalized forward-slash relative paths of directories under the plugin root
     * @return validated plugin descriptor together with optional {@code python.requiresPython}
     * @throws IOException when the manifest JSON cannot be decoded
     */
    public static ValidatedPythonManifest validateInMemory(
            final byte[] manifestBytes,
            final String sourceDescription,
            final Set<String> relativeFiles,
            final Set<String> relativeDirectories)
            throws IOException {
        Objects.requireNonNull(manifestBytes, "manifestBytes");
        Objects.requireNonNull(sourceDescription, "sourceDescription");
        Objects.requireNonNull(relativeFiles, "relativeFiles");
        Objects.requireNonNull(relativeDirectories, "relativeDirectories");
        if (manifestBytes.length > MAX_MANIFEST_BYTES) {
            throw new IllegalArgumentException("Python plugin.json exceeds " + MAX_MANIFEST_BYTES + " bytes");
        }
        final JsonNode node = MAPPER.readTree(manifestBytes);
        if (node == null || !node.isObject()) {
            throw new IllegalArgumentException("Python plugin.json must contain a single JSON object");
        }

        ScriptLanguage.fromId(requiredText(node, "language", 32));
        final String rawEntry = requiredText(node, "entry", 512);
        validateEntryInMemory(rawEntry, relativeFiles);
        final Optional<String> requiresPython =
                validatePythonConfigInMemory(node.get("python"), relativeFiles, relativeDirectories);

        final List<String> warnings = new ArrayList<>();
        final ObjectNode normalized = normalize((ObjectNode) node, warnings);
        final PluginDescriptor descriptor = parseDescriptor(normalized, rawEntry, sourceDescription);
        return new ValidatedPythonManifest(descriptor, requiresPython, warnings);
    }

    private static PluginDescriptor parseDescriptor(
            final ObjectNode normalized, final String rawEntry, final String sourceDescription) {
        try {
            return DESCRIPTOR_PARSER.parsePython(normalized, rawEntry, sourceDescription);
        } catch (DescriptorParseException exception) {
            throw new IllegalArgumentException(exception.code() + ": " + exception.getMessage(), exception);
        }
    }

    private static ObjectNode normalize(final ObjectNode source, final List<String> warnings) {
        final ObjectNode normalized = source.deepCopy();
        if (normalized.has("entrypoints")) {
            throw new IllegalArgumentException("Python plugin.json must declare entry instead of entrypoints");
        }
        normalized.remove("language");
        normalized.remove("entry");
        normalized.remove("python");

        final JsonNode schemaVersion = normalized.get("schemaVersion");
        final boolean legacyV2 = schemaVersion != null
                && schemaVersion.isIntegralNumber()
                && schemaVersion.canConvertToInt()
                && schemaVersion.intValue() == 2;

        if (!normalized.has("format") || normalized.get("format").isNull()) {
            normalized.put("format", CANONICAL_FORMAT);
        }
        if (!normalized.has("turboismApi") || normalized.get("turboismApi").isNull()) {
            if (legacyV2) {
                normalized.put("turboismApi", DEFAULT_TURBOISM_API);
                warnings.add("Python plugin manifest (schemaVersion=2) omits 'turboismApi'; "
                        + "falling back to deprecated default " + DEFAULT_TURBOISM_API
                        + ". Declare an explicit 'turboismApi' version range and migrate to schemaVersion >= 3.");
            }
        }
        if (!normalized.has("license") || normalized.get("license").isNull()) {
            normalized.put("license", DEFAULT_LICENSE);
        }
        if (!normalized.has("resources") || normalized.get("resources").isNull()) {
            normalized.putArray("resources");
        }
        if (!normalized.has("environment") || normalized.get("environment").isNull()) {
            normalized.putObject("environment").put("requiresCubism", true).put("ui", "swing");
        }
        final JsonNode website = normalized.get("website");
        if (website != null
                && (website.isNull()
                        || (website.isTextual() && website.textValue().isBlank()))) {
            normalized.remove("website");
        }

        final JsonNode permissions = normalized.get("permissions");
        if (permissions != null && permissions.isArray() && permissions.size() > MAX_PERMISSIONS) {
            throw new IllegalArgumentException(
                    "permissions must be an array of at most " + MAX_PERMISSIONS + " entries");
        }

        if (legacyV2) {
            normalizeLegacyV2(normalized);
        }

        final JsonNode normalizedPermissions = normalized.get("permissions");
        if (normalizedPermissions != null && normalizedPermissions.isArray()) {
            final Set<String> seenPermissionIds = new HashSet<>();
            for (JsonNode item : normalizedPermissions) {
                if (!item.isObject()) {
                    continue;
                }
                final JsonNode id = item.get("id");
                if (id != null && id.isTextual()) {
                    final String permId = id.textValue().trim();
                    if (!permId.isEmpty() && !seenPermissionIds.add(permId)) {
                        throw new IllegalArgumentException("Duplicate permission id: " + permId);
                    }
                }
            }
        }
        return normalized;
    }

    private static void normalizeLegacyV2(final ObjectNode normalized) {
        if (normalized.has("hotReload")) {
            if (normalized.has("lifecycle")) {
                throw new IllegalArgumentException("Python plugin.json cannot declare both hotReload and lifecycle");
            }
            final JsonNode hotReload = normalized.remove("hotReload");
            normalized.putObject("lifecycle").set("hotReload", hotReload);
        }

        final JsonNode environment = normalized.get("environment");
        if (environment != null && environment.isObject()) {
            final ObjectNode envObj = (ObjectNode) environment;
            if (!envObj.has("requiresCubism") || envObj.get("requiresCubism").isNull()) {
                envObj.put("requiresCubism", true);
            }
            if (!envObj.has("ui") || envObj.get("ui").isNull()) {
                envObj.put("ui", "swing");
            }
        }

        final JsonNode authors = normalized.get("authors");
        if (authors != null && authors.isArray()) {
            final ArrayNode rewritten = MAPPER.createArrayNode();
            for (JsonNode item : authors) {
                if (item.isTextual() && !item.textValue().isBlank()) {
                    rewritten.addObject().put("name", item.textValue().trim());
                } else if (item.isObject()) {
                    final ObjectNode copy = item.deepCopy();
                    final JsonNode email = copy.get("email");
                    if (email != null
                            && (email.isNull()
                                    || (email.isTextual() && email.textValue().isBlank()))) {
                        copy.remove("email");
                    }
                    rewritten.add(copy);
                } else {
                    rewritten.add(item);
                }
            }
            normalized.set("authors", rewritten);
        }

        final JsonNode permissions = normalized.get("permissions");
        if (permissions != null && permissions.isArray()) {
            final ArrayNode rewritten = MAPPER.createArrayNode();
            for (JsonNode item : permissions) {
                if (item.isTextual()) {
                    rewritten
                            .addObject()
                            .put("id", item.textValue().trim())
                            .put("scope", DEFAULT_PERMISSION_SCOPE)
                            .put("reason", DEFAULT_PERMISSION_REASON);
                } else if (item.isObject()) {
                    final ObjectNode copy = item.deepCopy();
                    final JsonNode id = copy.get("id");
                    if (id != null && id.isTextual()) {
                        copy.put("id", id.textValue().trim());
                    }
                    final JsonNode scope = copy.get("scope");
                    if (scope != null
                            && (scope.isNull()
                                    || (scope.isTextual() && scope.textValue().isBlank()))) {
                        copy.remove("scope");
                    }
                    final JsonNode reason = copy.get("reason");
                    if (reason == null
                            || reason.isNull()
                            || (reason.isTextual() && reason.textValue().isBlank())) {
                        copy.put("reason", DEFAULT_PERMISSION_REASON);
                    }
                    rewritten.add(copy);
                } else {
                    rewritten.add(item);
                }
            }
            normalized.set("permissions", rewritten);
        }

        final JsonNode dependencies = normalized.get("dependencies");
        if (dependencies != null && dependencies.isArray()) {
            final ArrayNode rewritten = MAPPER.createArrayNode();
            for (JsonNode item : dependencies) {
                if (!item.isObject()) {
                    rewritten.add(item);
                    continue;
                }
                final ObjectNode copy = item.deepCopy();
                final boolean hasVersion = copy.has("version");
                final boolean hasVersionRange = copy.has("versionRange");
                final boolean hasType = copy.has("type");
                final boolean hasOptional = copy.has("optional");
                if (hasVersion && hasVersionRange) {
                    throw new IllegalArgumentException("Dependency cannot declare both version and versionRange");
                }
                if (hasType && hasOptional) {
                    throw new IllegalArgumentException("Dependency cannot declare both type and optional");
                }
                final boolean usedLegacy = hasVersionRange || hasOptional || !hasVersion;
                if (hasVersionRange) {
                    final JsonNode range = copy.remove("versionRange");
                    if (range.isNull()
                            || (range.isTextual() && range.textValue().isBlank())) {
                        copy.put("version", DEFAULT_DEPENDENCY_RANGE);
                    } else {
                        copy.set("version", range);
                    }
                } else if (!hasVersion) {
                    copy.put("version", DEFAULT_DEPENDENCY_RANGE);
                }
                if (hasOptional) {
                    final JsonNode optional = copy.remove("optional");
                    if (!optional.isBoolean()) {
                        throw new IllegalArgumentException("Dependency optional must be boolean");
                    }
                    copy.put("type", optional.booleanValue() ? "optional" : "required");
                }
                if (usedLegacy && (!copy.has("ordering") || copy.get("ordering").isNull())) {
                    copy.put("ordering", "after");
                }
                rewritten.add(copy);
            }
            normalized.set("dependencies", rewritten);
        }
    }

    private static RawEntry splitEntry(final String rawEntry) {
        final String filePart;
        final String symbolPart;
        final int colonIdx = rawEntry.indexOf(':');
        if (colonIdx >= 0) {
            filePart = rawEntry.substring(0, colonIdx).trim();
            symbolPart = rawEntry.substring(colonIdx + 1).trim();
            if (filePart.isEmpty() || symbolPart.isEmpty()) {
                throw new IllegalArgumentException("Invalid Python plugin entry format: " + rawEntry);
            }
        } else {
            filePart = rawEntry;
            symbolPart = "";
        }
        return new RawEntry(filePart, symbolPart);
    }

    private static EntryTarget parseEntry(final Path root, final Path pluginDir, final String rawEntry)
            throws IOException {
        final RawEntry split = splitEntry(rawEntry);
        final Path relative = Path.of(split.filePart());
        if (relative.isAbsolute()) {
            throw new IllegalArgumentException("Python plugin entry must be relative: " + rawEntry);
        }
        final Path resolved = pluginDir.resolve(relative).normalize();
        if (!resolved.startsWith(pluginDir) || !pathHasNoLinks(root, resolved) || !isRegularFile(resolved)) {
            throw new IllegalArgumentException("Python plugin entry file is missing or invalid: " + split.filePart());
        }
        return new EntryTarget(resolved, split.symbolPart());
    }

    private static void validateEntryInMemory(final String rawEntry, final Set<String> relativeFiles) {
        final RawEntry split = splitEntry(rawEntry);
        final String normalizedRaw = split.filePart().replace('\\', '/');
        if (normalizedRaw.startsWith("/")
                || normalizedRaw.contains(":")
                || Path.of(normalizedRaw).isAbsolute()) {
            throw new IllegalArgumentException("Python plugin entry must be relative: " + rawEntry);
        }
        final String normalizedPath = normalizeRelativePath(normalizedRaw);
        if (normalizedPath == null || normalizedPath.isEmpty() || !relativeFiles.contains(normalizedPath)) {
            throw new IllegalArgumentException("Python plugin entry file is missing or invalid: " + split.filePart());
        }
    }

    private static String requiredText(final JsonNode node, final String field, final int maxLen) {
        return RuntimeJsonFields.requireTrimmedText(node, field, maxLen, IllegalArgumentException::new);
    }

    private static PythonConfig parsePythonConfig(final Path root, final Path pluginDir, final JsonNode node)
            throws IOException {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return new PythonConfig(Optional.empty(), Optional.empty());
        }
        if (!node.isObject()) {
            throw new IllegalArgumentException("python must be an object");
        }
        node.fieldNames().forEachRemaining(field -> {
            if (!ALLOWED_PYTHON_FIELDS.contains(field)) {
                throw new IllegalArgumentException("Unknown python manifest field: " + field);
            }
        });
        final Optional<String> requiresPython = parseRequiresPython(node);

        final Optional<Path> vendorDir;
        final JsonNode vendorNode = node.get("vendorDir");
        final boolean explicitVendor = vendorNode != null && !vendorNode.isNull() && !vendorNode.isMissingNode();
        if (explicitVendor) {
            if (!vendorNode.isTextual()) {
                throw new IllegalArgumentException("python.vendorDir must be a string");
            }
            final String rawVendor = vendorNode.textValue().trim();
            if (rawVendor.isEmpty() || rawVendor.length() > 512) {
                throw new IllegalArgumentException("python.vendorDir must contain 1-512 characters");
            }
            vendorDir = Optional.of(validateVendorDir(root, pluginDir, rawVendor));
        } else {
            final Path defaultVendor = pluginDir.resolve(DEFAULT_VENDOR_DIR).normalize();
            if (Files.exists(defaultVendor, LinkOption.NOFOLLOW_LINKS)) {
                vendorDir = Optional.of(validateVendorDir(root, pluginDir, DEFAULT_VENDOR_DIR));
            } else {
                vendorDir = Optional.empty();
            }
        }
        return new PythonConfig(requiresPython, vendorDir);
    }

    private static Optional<String> parseRequiresPython(final JsonNode node) {
        final JsonNode reqNode = node.get("requiresPython");
        if (reqNode == null || reqNode.isNull() || reqNode.isMissingNode()) {
            return Optional.empty();
        }
        if (!reqNode.isTextual()) {
            throw new IllegalArgumentException("python.requiresPython must be a string");
        }
        final String text = reqNode.textValue().trim();
        if (text.isEmpty() || text.length() > 128) {
            throw new IllegalArgumentException("python.requiresPython must contain 1-128 characters");
        }
        PythonVersionSpec.parse(text);
        return Optional.of(text);
    }

    private static Optional<String> validatePythonConfigInMemory(
            final JsonNode node, final Set<String> relativeFiles, final Set<String> relativeDirectories) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return Optional.empty();
        }
        if (!node.isObject()) {
            throw new IllegalArgumentException("python must be an object");
        }
        node.fieldNames().forEachRemaining(field -> {
            if (!ALLOWED_PYTHON_FIELDS.contains(field)) {
                throw new IllegalArgumentException("Unknown python manifest field: " + field);
            }
        });
        final Optional<String> requiresPython = parseRequiresPython(node);

        final JsonNode vendorNode = node.get("vendorDir");
        final boolean explicitVendor = vendorNode != null && !vendorNode.isNull() && !vendorNode.isMissingNode();
        if (explicitVendor) {
            if (!vendorNode.isTextual()) {
                throw new IllegalArgumentException("python.vendorDir must be a string");
            }
            final String rawVendor = vendorNode.textValue().trim();
            if (rawVendor.isEmpty() || rawVendor.length() > 512) {
                throw new IllegalArgumentException("python.vendorDir must contain 1-512 characters");
            }
            validateVendorDirInMemory(rawVendor, relativeDirectories);
        } else if (relativeDirectories.contains(DEFAULT_VENDOR_DIR)) {
            validateVendorDirInMemory(DEFAULT_VENDOR_DIR, relativeDirectories);
        } else if (relativeFiles.contains(DEFAULT_VENDOR_DIR)) {
            throw new IllegalArgumentException(
                    "python.vendorDir does not exist or is not a directory: " + DEFAULT_VENDOR_DIR);
        }
        return requiresPython;
    }

    private static void validateVendorDirInMemory(final String rawVendor, final Set<String> relativeDirectories) {
        final String normalizedRaw = rawVendor.replace('\\', '/');
        if (normalizedRaw.startsWith("/") || normalizedRaw.contains(":")) {
            throw new IllegalArgumentException("python.vendorDir must be a relative path inside the plugin directory");
        }
        final Path relative = Path.of(normalizedRaw);
        if (relative.isAbsolute()) {
            throw new IllegalArgumentException("python.vendorDir must be a relative path inside the plugin directory");
        }
        for (Path segment : relative) {
            if ("..".equals(segment.toString())) {
                throw new IllegalArgumentException("python.vendorDir must not traverse parent directories");
            }
        }
        final String normalized = normalizeRelativePath(normalizedRaw);
        if (normalized == null || normalized.isEmpty()) {
            throw new IllegalArgumentException("python.vendorDir must stay inside the plugin directory: " + rawVendor);
        }
        if (!relativeDirectories.contains(normalized)) {
            throw new IllegalArgumentException("python.vendorDir does not exist or is not a directory: " + rawVendor);
        }
    }

    private static String normalizeRelativePath(final String forwardSlashPath) {
        final Deque<String> segments = new ArrayDeque<>();
        for (String segment : forwardSlashPath.split("/")) {
            if (segment.isEmpty() || ".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment)) {
                if (segments.isEmpty()) {
                    return null;
                }
                segments.removeLast();
            } else {
                segments.addLast(segment);
            }
        }
        return String.join("/", segments);
    }

    private static Path validateVendorDir(final Path root, final Path pluginDir, final String rawVendor)
            throws IOException {
        final String normalizedRaw = rawVendor.replace('\\', '/');
        if (normalizedRaw.startsWith("/") || normalizedRaw.contains(":")) {
            throw new IllegalArgumentException("python.vendorDir must be a relative path inside the plugin directory");
        }
        final Path relative = Path.of(normalizedRaw);
        if (relative.isAbsolute()) {
            throw new IllegalArgumentException("python.vendorDir must be a relative path inside the plugin directory");
        }
        for (Path segment : relative) {
            if ("..".equals(segment.toString())) {
                throw new IllegalArgumentException("python.vendorDir must not traverse parent directories");
            }
        }
        final Path resolved = pluginDir.resolve(relative).normalize();
        if (!resolved.startsWith(pluginDir) || resolved.equals(pluginDir)) {
            throw new IllegalArgumentException("python.vendorDir must stay inside the plugin directory: " + rawVendor);
        }
        if (!pathHasNoLinks(root, resolved)) {
            throw new IllegalArgumentException("python.vendorDir must not traverse symbolic links: " + rawVendor);
        }
        if (!isRegularDirectory(resolved)) {
            throw new IllegalArgumentException("python.vendorDir does not exist or is not a directory: " + rawVendor);
        }
        if (!treeHasNoLinks(resolved)) {
            throw new IllegalArgumentException(
                    "python.vendorDir must not contain symbolic links or reparse points: " + rawVendor);
        }
        return resolved;
    }

    private static boolean isRegularDirectory(final Path path) {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS)
                    .isDirectory();
        } catch (IOException | RuntimeException unavailable) {
            return false;
        }
    }

    private static boolean treeHasNoLinks(final Path dir) throws IOException {
        try (var stream = Files.walk(dir)) {
            for (var it = stream.iterator(); it.hasNext(); ) {
                final Path current = it.next();
                if (Files.isSymbolicLink(current) || isWindowsReparsePoint(current)) {
                    return false;
                }
            }
        }
        return true;
    }

    private static boolean isRegularFile(final Path path) {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS)
                    .isRegularFile();
        } catch (IOException | RuntimeException unavailable) {
            return false;
        }
    }

    private static boolean pathHasNoLinks(final Path root, final Path target) {
        final Path normalized = target.toAbsolutePath().normalize();
        if (!normalized.startsWith(root)) {
            return false;
        }
        for (Path current = normalized; current != null; current = current.getParent()) {
            if (Files.isSymbolicLink(current) || isWindowsReparsePoint(current)) {
                return false;
            }
            if (current.equals(root)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isWindowsReparsePoint(final Path path) {
        try {
            return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS)
                    .isOther();
        } catch (UnsupportedOperationException | IllegalArgumentException | IOException unavailable) {
            return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        }
    }

    private record RawEntry(String filePart, String symbolPart) {}

    private record EntryTarget(Path file, String symbol) {}

    private record PythonConfig(Optional<String> requiresPython, Optional<Path> vendorDir) {}

    /**
     * Validated in-memory descriptor, optional {@code python.requiresPython} constraint, and
     * deprecation transition warnings for a Python plugin archive.
     *
     * @param descriptor validated plugin descriptor
     * @param requiresPython optional PEP 440 version constraint declared under {@code python.requiresPython}
     * @param warnings non-fatal deprecation or migration warnings produced during manifest normalization
     */
    public record ValidatedPythonManifest(
            PluginDescriptor descriptor, Optional<String> requiresPython, List<String> warnings) {
        /**
         * Validates the descriptor and normalizes nullable fields.
         *
         * @param descriptor validated plugin descriptor
         * @param requiresPython optional PEP 440 version constraint declared under {@code
         *     python.requiresPython}
         * @param warnings non-fatal deprecation or migration warnings
         */
        public ValidatedPythonManifest {
            Objects.requireNonNull(descriptor, "descriptor");
            requiresPython = requiresPython != null ? requiresPython : Optional.empty();
            warnings = warnings != null ? List.copyOf(warnings) : List.of();
        }

        /**
         * Backward-compatible constructor with no warnings.
         *
         * @param descriptor validated plugin descriptor
         * @param requiresPython optional PEP 440 version constraint
         */
        public ValidatedPythonManifest(final PluginDescriptor descriptor, final Optional<String> requiresPython) {
            this(descriptor, requiresPython, List.of());
        }
    }

    /**
     * Validated descriptor, entrypoint specification, and deprecation warnings for a full-lifecycle
     * Python plugin.
     *
     * @param descriptor validated plugin descriptor
     * @param spec resolved Python plugin execution spec
     * @param warnings non-fatal deprecation or migration warnings produced during manifest normalization
     */
    public record ParsedPythonPlugin(PluginDescriptor descriptor, PythonPluginSpec spec, List<String> warnings) {
        /**
         * Validates required fields and normalizes a nullable warning list to an immutable copy.
         *
         * @param descriptor validated plugin descriptor
         * @param spec resolved Python plugin execution spec
         * @param warnings non-fatal deprecation or migration warnings
         */
        public ParsedPythonPlugin {
            Objects.requireNonNull(descriptor, "descriptor");
            Objects.requireNonNull(spec, "spec");
            warnings = warnings != null ? List.copyOf(warnings) : List.of();
        }

        /**
         * Backward-compatible constructor with no warnings.
         *
         * @param descriptor validated plugin descriptor
         * @param spec resolved Python plugin execution spec
         */
        public ParsedPythonPlugin(final PluginDescriptor descriptor, final PythonPluginSpec spec) {
            this(descriptor, spec, List.of());
        }
    }
}
