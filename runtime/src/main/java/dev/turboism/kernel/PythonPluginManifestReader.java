package dev.turboism.kernel;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.descriptor.CorePluginDescriptor;
import dev.turboism.core.descriptor.CorePluginDescriptor.CoreAuthor;
import dev.turboism.core.descriptor.CorePluginDescriptor.CoreDependencyRef;
import dev.turboism.core.descriptor.CorePluginDescriptor.CoreEnvironment;
import dev.turboism.core.descriptor.CorePluginDescriptor.CoreI18n;
import dev.turboism.core.descriptor.CorePluginDescriptor.CorePermissionRef;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.io.BoundedInput;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.script.ScriptLanguage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;

/**
 * Parses and validates full-lifecycle Python plugin manifests located at
 * {@code <turboism.home>/plugins/<plugin-dir>/plugin.json}.
 */
public final class PythonPluginManifestReader {

    public static final String MANIFEST_FILE = "plugin.json";
    private static final int MAX_MANIFEST_BYTES = 64 * 1024;
    private static final String DEFAULT_TURBOISM_API = "[0.70.0,1.0.0)";
    private static final String DEFAULT_LICENSE = "Unspecified";
    private static final String DEFAULT_PERMISSION_SCOPE = "application";
    private static final String DEFAULT_PERMISSION_REASON = "Declared by Python plugin manifest.";
    private static final String DEFAULT_VENDOR_DIR = "vendor";
    private static final Set<String> ALLOWED_FIELDS = Set.of(
            "schemaVersion",
            "id",
            "name",
            "version",
            "description",
            "language",
            "entry",
            "turboismApi",
            "authors",
            "license",
            "website",
            "permissions",
            "dependencies",
            "hotReload",
            "environment",
            "python");
    private static final Set<String> ALLOWED_PYTHON_FIELDS = Set.of("requiresPython", "vendorDir");
    private static final ObjectMapper MAPPER = RuntimeJson.standard();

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
        node.fieldNames().forEachRemaining(field -> {
            if (!ALLOWED_FIELDS.contains(field)) {
                throw new IllegalArgumentException("Unknown Python plugin.json field: " + field);
            }
        });
        final JsonNode schemaVersion = node.get("schemaVersion");
        if (schemaVersion == null
                || !schemaVersion.isIntegralNumber()
                || !schemaVersion.canConvertToInt()
                || schemaVersion.intValue() != 2) {
            throw new IllegalArgumentException("Python plugin.json requires schemaVersion 2");
        }

        final String id = requiredText(node, "id", 128);
        final String name = requiredText(node, "name", 256);
        final String version = requiredText(node, "version", 128);
        ScriptLanguage.fromId(requiredText(node, "language", 32));
        final String rawEntry = requiredText(node, "entry", 512);
        final EntryTarget entryTarget = parseEntry(root, dir, rawEntry);

        final String description = optionalText(node, "description", 2048, "");
        final String turboismApi = optionalText(node, "turboismApi", 128, DEFAULT_TURBOISM_API);
        final String license = optionalText(node, "license", 256, DEFAULT_LICENSE);
        final String websiteText = optionalText(node, "website", 1024, "");
        final Optional<String> website = websiteText.isEmpty() ? Optional.empty() : Optional.of(websiteText);
        final List<PluginDescriptor.Author> authors = parseAuthors(node.get("authors"));
        final List<PluginDescriptor.PermissionRef> permissions = parsePermissions(node.get("permissions"));
        final List<PluginDescriptor.DependencyRef> dependencies = parseDependencies(node.get("dependencies"));
        final boolean hotReload = node.has("hotReload") && node.get("hotReload").asBoolean(false);
        final PluginDescriptor.Environment environment = parseEnvironment(node.get("environment"));
        final PythonConfig pythonConfig = parsePythonConfig(root, dir, node.get("python"));

        final PluginDescriptor descriptor = new CorePluginDescriptor(
                id,
                name,
                version,
                description,
                List.of(rawEntry),
                turboismApi,
                authors,
                license,
                website,
                List.of(),
                new CoreI18n("", List.of()),
                dependencies,
                permissions,
                List.of(),
                environment,
                Optional.empty(),
                List.of("python"),
                List.of(),
                List.of(),
                List.of(),
                hotReload);
        return new ParsedPythonPlugin(
                descriptor,
                new PythonPluginSpec(
                        dir,
                        entryTarget.file(),
                        entryTarget.symbol(),
                        pythonConfig.requiresPython(),
                        pythonConfig.vendorDir()));
    }

    private static EntryTarget parseEntry(final Path root, final Path pluginDir, final String rawEntry)
            throws IOException {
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
        final Path relative = Path.of(filePart);
        if (relative.isAbsolute()) {
            throw new IllegalArgumentException("Python plugin entry must be relative: " + rawEntry);
        }
        final Path resolved = pluginDir.resolve(relative).normalize();
        if (!resolved.startsWith(pluginDir) || !pathHasNoLinks(root, resolved) || !isRegularFile(resolved)) {
            throw new IllegalArgumentException("Python plugin entry file is missing or invalid: " + filePart);
        }
        return new EntryTarget(resolved, symbolPart);
    }

    private static List<PluginDescriptor.Author> parseAuthors(final JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return List.of();
        }
        if (!node.isArray()) {
            throw new IllegalArgumentException("authors must be an array");
        }
        final List<PluginDescriptor.Author> authors = new ArrayList<>();
        for (JsonNode item : node) {
            if (item.isTextual() && !item.textValue().isBlank()) {
                authors.add(new CoreAuthor(item.textValue().trim(), Optional.empty()));
            } else if (item.isObject()) {
                final String name = requiredText(item, "name", 256);
                final String email = optionalText(item, "email", 256, "");
                authors.add(new CoreAuthor(name, email.isEmpty() ? Optional.empty() : Optional.of(email)));
            } else {
                throw new IllegalArgumentException("Each author must be a string or {name, email} object");
            }
        }
        return List.copyOf(authors);
    }

    private static List<PluginDescriptor.PermissionRef> parsePermissions(final JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return List.of();
        }
        if (!node.isArray() || node.size() > 64) {
            throw new IllegalArgumentException("permissions must be an array of at most 64 entries");
        }
        final List<PluginDescriptor.PermissionRef> refs = new ArrayList<>();
        for (JsonNode item : node) {
            final String permId;
            final String scope;
            final String reason;
            if (item.isTextual()) {
                permId = item.textValue().trim();
                scope = DEFAULT_PERMISSION_SCOPE;
                reason = DEFAULT_PERMISSION_REASON;
            } else if (item.isObject()) {
                permId = requiredText(item, "id", 128);
                scope = optionalText(item, "scope", 64, DEFAULT_PERMISSION_SCOPE);
                reason = optionalText(item, "reason", 512, DEFAULT_PERMISSION_REASON);
            } else {
                throw new IllegalArgumentException("Each permission must be a string or {id, scope, reason} object");
            }
            if (!PermissionIds.KNOWN_IDS.contains(permId)) {
                throw new IllegalArgumentException("Unknown plugin permission: " + permId);
            }
            refs.add(new CorePermissionRef(permId, scope, Optional.of(reason)));
        }
        return List.copyOf(refs);
    }

    private static List<PluginDescriptor.DependencyRef> parseDependencies(final JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return List.of();
        }
        if (!node.isArray()) {
            throw new IllegalArgumentException("dependencies must be an array");
        }
        final List<PluginDescriptor.DependencyRef> deps = new ArrayList<>();
        for (JsonNode item : node) {
            if (!item.isObject()) {
                throw new IllegalArgumentException("Each dependency must be an object");
            }
            final String depId = requiredText(item, "id", 128);
            final String range = optionalText(item, "versionRange", 128, "[0.0.0,)");
            final boolean optional =
                    item.has("optional") && item.get("optional").asBoolean(false);
            deps.add(
                    new CoreDependencyRef(depId, optional ? "optional" : "required", range, "after", Optional.empty()));
        }
        return List.copyOf(deps);
    }

    private static PluginDescriptor.Environment parseEnvironment(final JsonNode node) {
        if (node == null || node.isNull() || node.isMissingNode()) {
            return new CoreEnvironment(true, "swing");
        }
        if (!node.isObject()) {
            throw new IllegalArgumentException("environment must be an object");
        }
        final boolean requiresCubism =
                !node.has("requiresCubism") || node.get("requiresCubism").asBoolean(true);
        final String ui = optionalText(node, "ui", 32, "swing");
        return new CoreEnvironment(requiresCubism, ui);
    }

    private static String requiredText(final JsonNode node, final String field, final int maxLen) {
        final JsonNode value = node.get(field);
        if (value == null || !value.isTextual()) {
            throw new IllegalArgumentException("Missing string field: " + field);
        }
        final String text = value.textValue().trim();
        if (text.isEmpty() || text.length() > maxLen) {
            throw new IllegalArgumentException(field + " must contain 1-" + maxLen + " characters");
        }
        return text;
    }

    private static String optionalText(
            final JsonNode node, final String field, final int maxLen, final String defaultValue) {
        final JsonNode value = node.get(field);
        if (value == null || value.isNull() || value.isMissingNode()) {
            return defaultValue;
        }
        if (!value.isTextual()) {
            throw new IllegalArgumentException(field + " must be a string");
        }
        final String text = value.textValue().trim();
        if (text.length() > maxLen) {
            throw new IllegalArgumentException(field + " exceeds " + maxLen + " characters");
        }
        return text;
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
        final Optional<String> requiresPython;
        final JsonNode reqNode = node.get("requiresPython");
        if (reqNode == null || reqNode.isNull() || reqNode.isMissingNode()) {
            requiresPython = Optional.empty();
        } else if (!reqNode.isTextual()) {
            throw new IllegalArgumentException("python.requiresPython must be a string");
        } else {
            final String text = reqNode.textValue().trim();
            if (text.isEmpty() || text.length() > 128) {
                throw new IllegalArgumentException("python.requiresPython must contain 1-128 characters");
            }
            requiresPython = Optional.of(text);
        }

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

    private record EntryTarget(Path file, String symbol) {}

    private record PythonConfig(Optional<String> requiresPython, Optional<Path> vendorDir) {}

    /** Validated descriptor and entrypoint specification for a full-lifecycle Python plugin. */
    public record ParsedPythonPlugin(PluginDescriptor descriptor, PythonPluginSpec spec) {}
}
