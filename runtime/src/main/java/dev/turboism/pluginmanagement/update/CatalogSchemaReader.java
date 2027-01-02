package dev.turboism.pluginmanagement.update;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.io.StrictUtf8;
import dev.turboism.core.plugin.PluginJarContract;
import dev.turboism.core.version.PluginVersion;
import dev.turboism.core.version.VersionRange;
import dev.turboism.internal.core.CorePluginManagement;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.runtime.json.RuntimeJsonFields;
import dev.turboism.script.host.PythonVersionSpec;
import java.net.URI;
import java.nio.charset.CharacterCodingException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Strict schema-v2 JSON parser for Plugin Directory catalogs and trusted-key allowlists.
 *
 * <p>Operates strictly below {@code dev.turboism.pluginmanagement} without importing parent
 * package types, returning neutral validated records for {@code PluginCatalogVerifier} to project.</p>
 */
public final class CatalogSchemaReader {

    private static final System.Logger LOG = System.getLogger(CatalogSchemaReader.class.getName());
    private static final ObjectMapper JSON = RuntimeJson.strict();

    private static final String CATALOG_FORMAT = "turboism.plugin.catalog";
    private static final int CATALOG_SCHEMA_VERSION = 2;
    private static final String TRUST_OFFICIAL = "official";
    private static final String TRUST_REVIEWED_THIRD_PARTY = "reviewed-third-party";
    private static final String CHANNEL_STABLE = "stable";
    private static final String CHANNEL_PREVIEW = "preview";
    private static final String STATUS_ACTIVE = "active";
    private static final String STATUS_YANKED = "yanked";
    private static final String RUNTIME_JAVA = "java";
    private static final String RUNTIME_PYTHON = "python";
    private static final String MEDIA_TYPE_JAR = "application/java-archive";
    private static final String MEDIA_TYPE_ZIP = "application/zip";
    private static final String DEP_REQUIRED = "required";
    private static final String DEP_OPTIONAL = "optional";

    private static final int MAX_PLUGINS = 10_000;
    private static final int MAX_RELEASES = 100;
    private static final int MAX_TAGS = 12;
    private static final int MAX_DEPENDENCIES = 100;
    private static final int MAX_PERMISSIONS = 100;
    private static final int MAX_REASON_CODE_POINTS = 2000;
    private static final int MAX_CUBISM_VERSIONS = 256;
    private static final long MAX_ARTIFACT_BYTES = 32L * 1024L * 1024L;

    private static final Pattern PLUGIN_ID_PATTERN = Pattern.compile("[a-z][a-z0-9-]*(?:\\.[a-z][a-z0-9-]*)+");
    private static final Pattern KEBAB_PATTERN = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");
    private static final Pattern SOURCE_REVISION_PATTERN = Pattern.compile("[0-9a-f]{40}");
    private static final Pattern HOST_VERSION_PATTERN = Pattern.compile("[0-9]+\\.[0-9]+\\.[0-9]+");
    private static final Pattern FILE_NAME_PATTERN = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._-]*\\.(?:jar|zip)");
    private static final Pattern ARTIFACT_URL_PATTERN = Pattern.compile(
            "https://github\\.com/[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+/releases/download/[^/?#]+/([A-Za-z0-9][A-Za-z0-9._-]*\\.(?:jar|zip))");
    private static final Pattern UTC_DATETIME_PATTERN =
            Pattern.compile("(\\d{4})-(\\d{2})-(\\d{2})T(\\d{2}):(\\d{2}):(\\d{2})Z");

    private static final Set<String> CATALOG_KEYS =
            Set.of("format", "schemaVersion", "catalogVersion", "publishedAt", "plugins");
    private static final Set<String> PLUGIN_KEYS = Set.of(
            "id",
            "slug",
            "name",
            "summary",
            "trust",
            "author",
            "license",
            "repository",
            "support",
            "localizations",
            "releases");
    private static final Set<String> LOCALIZATION_LOCALES = Set.of("en", "zh-Hans", "zh-Hant", "ja", "ko");
    private static final Set<String> LOCALIZATION_KEYS = Set.of("name", "summary");
    private static final Set<String> RELEASE_REQUIRED_KEYS = Set.of(
            "version",
            "channel",
            "status",
            "publishedAt",
            "category",
            "tags",
            "turboismApi",
            "requiresCubism",
            "cubismVersions",
            "platforms",
            "dependencies",
            "permissions",
            "releaseUrl",
            "artifact");
    private static final Set<String> RELEASE_ALLOWED_KEYS = Set.of(
            "version",
            "channel",
            "status",
            "publishedAt",
            "category",
            "tags",
            "turboismApi",
            "requiresCubism",
            "cubismVersions",
            "platforms",
            "dependencies",
            "permissions",
            "releaseUrl",
            "sourceRevision",
            "publishedEvents",
            "subscribedEvents",
            "embeddedContracts",
            "artifact",
            "hotReload",
            "runtime",
            "requiresPython");
    private static final Set<String> ARTIFACT_REQUIRED_KEYS =
            Set.of("mediaType", "fileName", "url", "sha256", "descriptorSha256", "size");
    private static final Set<String> ARTIFACT_ALLOWED_KEYS = Set.of(
            "mediaType",
            "fileName",
            "url",
            "sha256",
            "descriptorSha256",
            "size",
            "descriptor",
            "publishedEvents",
            "subscribedEvents",
            "embeddedContracts");
    private static final Set<String> DEPENDENCY_REQUIRED_KEYS = Set.of("id", "version", "type", "ordering");
    private static final Set<String> DEPENDENCY_ALLOWED_KEYS = Set.of("id", "version", "type", "ordering", "reason");
    private static final Set<String> PERMISSION_KEYS = Set.of("id", "scope", "reason");
    private static final Set<String> TRUST_VALUES = Set.of(TRUST_OFFICIAL, TRUST_REVIEWED_THIRD_PARTY);
    private static final Set<String> CHANNEL_VALUES = Set.of(CHANNEL_STABLE, CHANNEL_PREVIEW);
    private static final Set<String> STATUS_VALUES = Set.of(STATUS_ACTIVE, STATUS_YANKED);
    private static final Set<String> PLATFORM_VALUES = Set.of("windows-x64");
    private static final Set<String> DEPENDENCY_TYPES = Set.of(DEP_REQUIRED, DEP_OPTIONAL);
    private static final Set<String> ORDERING_VALUES = Set.of("none", "before", "after");
    private static final Set<String> PERMISSION_SCOPES = Set.of("application", "user");

    private CatalogSchemaReader() {}

    /**
     * Domain exception factory used by {@link CatalogSchemaReader}.
     *
     * @param <E> caller runtime exception type
     */
    @FunctionalInterface
    public interface RejectionFactory<E extends RuntimeException> {
        /**
         * Creates a rejection exception with a stable error code, message, and optional cause.
         *
         * @param code stable machine-readable code
         * @param message detail message
         * @param cause optional cause (may be {@code null})
         * @return rejection exception
         */
        E reject(String code, String message, Throwable cause);
    }

    /** Validated localization entry. */
    public record ParsedLocalization(String name, String summary) {}

    /** Validated dependency entry. */
    public record ParsedDependency(
            String id,
            String version,
            String type,
            String ordering,
            Optional<String> reason,
            boolean reasonTruncated) {}

    /** Validated permission entry. */
    public record ParsedPermission(String id, String scope, String reason, boolean reasonTruncated) {}

    /** Validated release artifact entry. */
    public record ParsedArtifact(
            String mediaType, String fileName, String url, String sha256, String descriptorSha256, long size) {}

    /** Validated plugin release entry. */
    public record ParsedRelease(
            String version,
            String channel,
            String status,
            Instant publishedAt,
            String category,
            List<String> tags,
            String turboismApi,
            boolean requiresCubism,
            List<String> cubismVersions,
            List<String> platforms,
            List<ParsedDependency> dependencies,
            List<ParsedPermission> permissions,
            String releaseUrl,
            Optional<String> sourceRevision,
            ParsedArtifact artifact,
            boolean hotReload,
            String runtime,
            Optional<String> requiresPython) {}

    /** Validated plugin entry. */
    public record ParsedPlugin(
            String id,
            String slug,
            String name,
            String summary,
            String trust,
            String author,
            String license,
            String repository,
            String support,
            Map<String, ParsedLocalization> localizations,
            List<ParsedRelease> releases) {}

    /** Validated top-level catalog document. */
    public record ParsedCatalog(
            String format, int schemaVersion, long catalogVersion, Instant publishedAt, List<ParsedPlugin> plugins) {}

    /**
     * Parses a strict UTF-8 BOM-free JSON object from {@code bytes}.
     *
     * @param bytes raw JSON bytes
     * @param code rejection error code
     * @param label document label for diagnostics
     * @param rejections domain exception factory
     * @param <E> caller exception type
     * @return parsed JSON object node
     */
    public static <E extends RuntimeException> ObjectNode parseStrictObject(
            final byte[] bytes, final String code, final String label, final RejectionFactory<E> rejections) {
        if (StrictUtf8.hasBom(bytes)) {
            throw rejections.reject(code, label + " must not start with a UTF-8 BOM", null);
        }
        final String text;
        try {
            text = StrictUtf8.decodeStrict(bytes);
        } catch (CharacterCodingException invalidUtf8) {
            throw rejections.reject(code, label + " is not valid UTF-8", invalidUtf8);
        }
        try {
            final JsonNode parsed = JSON.readTree(text);
            if (!(parsed instanceof ObjectNode object)) {
                throw rejections.reject(code, label + " must be a JSON object", null);
            }
            return object;
        } catch (JsonProcessingException malformed) {
            throw rejections.reject(code, label + " is not valid strict JSON", malformed);
        }
    }

    /**
     * Verifies that {@code node} contains only keys in {@code allowed}.
     *
     * @param node object node to check
     * @param allowed allowed key names
     * @param code rejection error code
     * @param path JSON path label
     * @param rejections domain exception factory
     * @param <E> caller exception type
     */
    public static <E extends RuntimeException> void requireKeysOnly(
            final ObjectNode node,
            final Set<String> allowed,
            final String code,
            final String path,
            final RejectionFactory<E> rejections) {
        final var names = node.fieldNames();
        while (names.hasNext()) {
            final String key = names.next();
            if (!allowed.contains(key)) {
                throw rejections.reject(code, path + " contains unknown field: " + key, null);
            }
        }
    }

    /**
     * Verifies that {@code node} contains all keys in {@code required}.
     *
     * @param node object node to check
     * @param required required key names
     * @param code rejection error code
     * @param path JSON path label
     * @param rejections domain exception factory
     * @param <E> caller exception type
     */
    public static <E extends RuntimeException> void requireKeysPresent(
            final ObjectNode node,
            final Set<String> required,
            final String code,
            final String path,
            final RejectionFactory<E> rejections) {
        for (final String key : required) {
            if (!node.has(key)) {
                throw rejections.reject(code, path + " is missing required field: " + key, null);
            }
        }
    }

    /**
     * Reads a code-point-bounded string field from {@code node}.
     *
     * @param node parent JSON object
     * @param key field name
     * @param minCodePoints minimum Unicode code points
     * @param maxCodePoints maximum Unicode code points
     * @param code rejection error code
     * @param rejections domain exception factory
     * @param <E> caller exception type
     * @return validated string value
     */
    public static <E extends RuntimeException> String requireString(
            final ObjectNode node,
            final String key,
            final int minCodePoints,
            final int maxCodePoints,
            final String code,
            final RejectionFactory<E> rejections) {
        return RuntimeJsonFields.requireCodePointBoundedString(
                node, key, minCodePoints, maxCodePoints, msg -> rejections.reject(code, msg, null));
    }

    /**
     * Reads a bounded integral field from {@code node}.
     *
     * @param node parent JSON object
     * @param key field name
     * @param min minimum inclusive value
     * @param max maximum inclusive value
     * @param code rejection error code
     * @param rejections domain exception factory
     * @param <E> caller exception type
     * @return validated long value
     */
    public static <E extends RuntimeException> long requireInt(
            final ObjectNode node,
            final String key,
            final long min,
            final long max,
            final String code,
            final RejectionFactory<E> rejections) {
        return RuntimeJsonFields.requireBoundedLong(node, key, min, max, msg -> rejections.reject(code, msg, null));
    }

    /**
     * Parses and validates a verified Plugin Directory v2 catalog document.
     *
     * @param catalogBytes verified catalog JSON bytes
     * @param isRegisteredCategory predicate checking whether a category is in the official registry
     * @param rejections domain exception factory
     * @param <E> caller exception type
     * @return validated {@link ParsedCatalog}
     */
    public static <E extends RuntimeException> ParsedCatalog parseCatalog(
            final byte[] catalogBytes,
            final Predicate<String> isRegisteredCategory,
            final RejectionFactory<E> rejections) {
        final ObjectNode root = parseStrictObject(catalogBytes, "PLUGIN_CATALOG_SCHEMA_INVALID", "catalog", rejections);
        requireKeysOnly(root, CATALOG_KEYS, "PLUGIN_CATALOG_SCHEMA_INVALID", "catalog", rejections);
        requireKeysPresent(root, CATALOG_KEYS, "PLUGIN_CATALOG_SCHEMA_INVALID", "catalog", rejections);

        final String format = requireString(root, "format", 1, 100, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        if (!CATALOG_FORMAT.equals(format)) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", "unexpected catalog format: " + format, null);
        }
        final long schemaVersion =
                requireInt(root, "schemaVersion", 1, 100, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        if (schemaVersion != CATALOG_SCHEMA_VERSION) {
            throw rejections.reject(
                    "PLUGIN_CATALOG_SCHEMA_INVALID", "unexpected catalog schemaVersion: " + schemaVersion, null);
        }
        final long catalogVersion =
                requireInt(root, "catalogVersion", 1, Long.MAX_VALUE, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        final Instant publishedAt = parseUtcInstant(
                requireString(root, "publishedAt", 20, 20, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections),
                "catalog.publishedAt",
                rejections);
        final ArrayNode pluginsArray = requireArray(
                root, "plugins", 0, MAX_PLUGINS, "PLUGIN_CATALOG_SCHEMA_INVALID", "catalog.plugins", rejections);

        final List<ParsedPlugin> plugins = new ArrayList<>(pluginsArray.size());
        final Set<String> seenIds = new HashSet<>();
        final Set<String> seenSlugs = new HashSet<>();
        for (int index = 0; index < pluginsArray.size(); index++) {
            final JsonNode item = pluginsArray.get(index);
            final String path = "plugins[" + index + "]";
            if (!(item instanceof ObjectNode pluginNode)) {
                throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + " must be an object", null);
            }
            parsePlugin(pluginNode, path, seenIds, seenSlugs, isRegisteredCategory, rejections)
                    .ifPresent(plugins::add);
        }
        return new ParsedCatalog(format, (int) schemaVersion, catalogVersion, publishedAt, plugins);
    }

    private static <E extends RuntimeException> Optional<ParsedPlugin> parsePlugin(
            final ObjectNode node,
            final String path,
            final Set<String> seenIds,
            final Set<String> seenSlugs,
            final Predicate<String> isRegisteredCategory,
            final RejectionFactory<E> rejections) {
        requireKeysOnly(node, PLUGIN_KEYS, "PLUGIN_CATALOG_SCHEMA_INVALID", path, rejections);
        requireKeysPresent(node, PLUGIN_KEYS, "PLUGIN_CATALOG_SCHEMA_INVALID", path, rejections);

        final String id = requireString(node, "id", 1, 128, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        if (!PLUGIN_ID_PATTERN.matcher(id).matches()
                || CorePluginManagement.CORE_PLUGIN_ID.equals(id)
                || PluginJarContract.RETIRED_PLUGIN_IDS.contains(id)) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + ".id is invalid or reserved: " + id, null);
        }
        final String slug = requireString(node, "slug", 1, 100, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        if (!KEBAB_PATTERN.matcher(slug).matches()) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + ".slug must be lowercase kebab-case", null);
        }
        if (!seenIds.add(id)) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", "duplicate plugin id: " + id, null);
        }
        if (!seenSlugs.add(slug)) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", "duplicate plugin slug: " + slug, null);
        }
        final String name = requireString(node, "name", 1, 120, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        final String summary = requireString(node, "summary", 1, 500, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        final String trust = requireString(node, "trust", 1, 64, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        if (!TRUST_VALUES.contains(trust)) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + ".trust is invalid: " + trust, null);
        }
        final String author = requireString(node, "author", 1, 120, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        final String license = requireString(node, "license", 1, 100, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        final String repository = requireHttpsUrl(node, "repository", path + ".repository", rejections);
        final String support = requireHttpsUrl(node, "support", path + ".support", rejections);

        final JsonNode localizationsNode = node.get("localizations");
        if (!(localizationsNode instanceof ObjectNode locObject)) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + ".localizations must be an object", null);
        }
        requireKeysOnly(
                locObject, LOCALIZATION_LOCALES, "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".localizations", rejections);
        final Map<String, ParsedLocalization> localizations = new LinkedHashMap<>();
        final var locFields = locObject.fields();
        while (locFields.hasNext()) {
            final var entry = locFields.next();
            if (!(entry.getValue() instanceof ObjectNode lNode)) {
                throw rejections.reject(
                        "PLUGIN_CATALOG_SCHEMA_INVALID",
                        path + ".localizations." + entry.getKey() + " must be an object",
                        null);
            }
            final String locPath = path + ".localizations." + entry.getKey();
            requireKeysOnly(lNode, LOCALIZATION_KEYS, "PLUGIN_CATALOG_SCHEMA_INVALID", locPath, rejections);
            requireKeysPresent(lNode, LOCALIZATION_KEYS, "PLUGIN_CATALOG_SCHEMA_INVALID", locPath, rejections);
            localizations.put(
                    entry.getKey(),
                    new ParsedLocalization(
                            requireString(lNode, "name", 1, 120, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections),
                            requireString(lNode, "summary", 1, 500, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections)));
        }

        final ArrayNode releasesArray = requireArray(
                node, "releases", 1, MAX_RELEASES, "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".releases", rejections);
        final List<ParsedRelease> releases = new ArrayList<>(releasesArray.size());
        final Set<String> seenVersions = new HashSet<>();
        PluginVersion previousVersion = null;
        for (int r = 0; r < releasesArray.size(); r++) {
            final JsonNode releaseItem = releasesArray.get(r);
            final String releasePath = path + ".releases[" + r + "]";
            if (!(releaseItem instanceof ObjectNode releaseNode)) {
                throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", releasePath + " must be an object", null);
            }
            final ReleaseOutcome outcome = parseRelease(
                    releaseNode, releasePath, TRUST_OFFICIAL.equals(trust), isRegisteredCategory, rejections);
            if (!seenVersions.add(outcome.version())) {
                throw rejections.reject(
                        "PLUGIN_CATALOG_SCHEMA_INVALID",
                        releasePath + " duplicate version: " + outcome.version(),
                        null);
            }
            final PluginVersion currentVersion = PluginVersion.parse(outcome.version());
            if (previousVersion != null && previousVersion.compareTo(currentVersion) >= 0) {
                throw rejections.reject(
                        "PLUGIN_CATALOG_SCHEMA_INVALID",
                        releasePath + " versions must be strictly ascending: " + outcome.version(),
                        null);
            }
            previousVersion = currentVersion;
            if (outcome.oversizedArtifact() != null) {
                final OversizedArtifact oversized = outcome.oversizedArtifact();
                LOG.log(
                        System.Logger.Level.WARNING,
                        "Skipping incompatible catalog release due to oversized artifact: pluginId={0}, version={1}, fileName={2}, sizeBytes={3}, maxSupportedBytes={4}",
                        id,
                        outcome.version(),
                        oversized.fileName(),
                        oversized.size(),
                        MAX_ARTIFACT_BYTES);
                continue;
            }
            releases.add(outcome.release());
        }

        if (releases.isEmpty()) {
            LOG.log(
                    System.Logger.Level.WARNING,
                    "Skipping catalog plugin with no compatible releases within size limit: pluginId={0}, slug={1}, maxSupportedBytes={2}",
                    id,
                    slug,
                    MAX_ARTIFACT_BYTES);
            return Optional.empty();
        }
        return Optional.of(new ParsedPlugin(
                id, slug, name, summary, trust, author, license, repository, support, localizations, releases));
    }

    private record OversizedArtifact(String fileName, long size) {}

    private record ReleaseOutcome(String version, ParsedRelease release, OversizedArtifact oversizedArtifact) {}

    private static <E extends RuntimeException> ReleaseOutcome parseRelease(
            final ObjectNode node,
            final String path,
            final boolean officialPlugin,
            final Predicate<String> isRegisteredCategory,
            final RejectionFactory<E> rejections) {
        requireKeysOnly(node, RELEASE_ALLOWED_KEYS, "PLUGIN_CATALOG_SCHEMA_INVALID", path, rejections);
        requireKeysPresent(node, RELEASE_REQUIRED_KEYS, "PLUGIN_CATALOG_SCHEMA_INVALID", path, rejections);

        final String version = requireString(node, "version", 1, 64, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        try {
            PluginVersion.parse(version);
        } catch (IllegalArgumentException badVersion) {
            throw rejections.reject(
                    "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".version is not strict MAJOR.MINOR.PATCH", null);
        }
        final String channel = requireString(node, "channel", 1, 32, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        if (!CHANNEL_VALUES.contains(channel)) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + ".channel is invalid: " + channel, null);
        }
        final String status = requireString(node, "status", 1, 32, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        if (!STATUS_VALUES.contains(status)) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + ".status is invalid: " + status, null);
        }
        final Instant publishedAt = parseUtcInstant(
                requireString(node, "publishedAt", 20, 20, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections),
                path + ".publishedAt",
                rejections);
        final String category = requireTokenNode(node.get("category"), path + ".category", rejections);
        if (officialPlugin && !isRegisteredCategory.test(category)) {
            throw rejections.reject(
                    "PLUGIN_CATALOG_SCHEMA_INVALID",
                    path + ".category is not in the official registry: " + category,
                    null);
        }

        final ArrayNode tagsArray =
                requireArray(node, "tags", 0, MAX_TAGS, "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".tags", rejections);
        final List<String> tags = new ArrayList<>(tagsArray.size());
        final Set<String> seenTags = new HashSet<>();
        for (int i = 0; i < tagsArray.size(); i++) {
            final String tag = requireTokenNode(tagsArray.get(i), path + ".tags[" + i + "]", rejections);
            if (!seenTags.add(tag)) {
                throw rejections.reject(
                        "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".tags contains duplicate tag: " + tag, null);
            }
            tags.add(tag);
        }

        final String turboismApi =
                requireString(node, "turboismApi", 1, 128, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        try {
            VersionRange.parse(turboismApi);
        } catch (IllegalArgumentException badRange) {
            throw rejections.reject(
                    "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".turboismApi is invalid: " + turboismApi, null);
        }

        final boolean requiresCubism = requireBoolean(node, "requiresCubism", path + ".requiresCubism", rejections);
        final ArrayNode cubismArray = requireArray(
                node,
                "cubismVersions",
                0,
                MAX_CUBISM_VERSIONS,
                "PLUGIN_CATALOG_SCHEMA_INVALID",
                path + ".cubismVersions",
                rejections);
        final List<String> cubismVersions = new ArrayList<>(cubismArray.size());
        final Set<String> seenCubism = new HashSet<>();
        for (int i = 0; i < cubismArray.size(); i++) {
            final JsonNode item = cubismArray.get(i);
            if (item == null
                    || !item.isTextual()
                    || !HOST_VERSION_PATTERN.matcher(item.textValue()).matches()) {
                throw rejections.reject(
                        "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".cubismVersions[" + i + "] is invalid", null);
            }
            if (!seenCubism.add(item.textValue())) {
                throw rejections.reject(
                        "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".cubismVersions contains duplicate version", null);
            }
            cubismVersions.add(item.textValue());
        }
        if (requiresCubism && cubismVersions.isEmpty()) {
            throw rejections.reject(
                    "PLUGIN_CATALOG_SCHEMA_INVALID",
                    path + ".cubismVersions must not be empty when requiresCubism is true",
                    null);
        }
        if (!requiresCubism && !cubismVersions.isEmpty()) {
            throw rejections.reject(
                    "PLUGIN_CATALOG_SCHEMA_INVALID",
                    path + ".cubismVersions must be empty when requiresCubism is false",
                    null);
        }

        final ArrayNode platformsArray = requireArray(
                node, "platforms", 1, 16, "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".platforms", rejections);
        final List<String> platforms = new ArrayList<>(platformsArray.size());
        final Set<String> seenPlatforms = new HashSet<>();
        for (int i = 0; i < platformsArray.size(); i++) {
            final JsonNode item = platformsArray.get(i);
            if (item == null || !item.isTextual() || !PLATFORM_VALUES.contains(item.textValue())) {
                throw rejections.reject(
                        "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".platforms[" + i + "] is invalid", null);
            }
            if (!seenPlatforms.add(item.textValue())) {
                throw rejections.reject(
                        "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".platforms contains duplicate platform", null);
            }
            platforms.add(item.textValue());
        }

        final ArrayNode depArray = requireArray(
                node,
                "dependencies",
                0,
                MAX_DEPENDENCIES,
                "PLUGIN_CATALOG_SCHEMA_INVALID",
                path + ".dependencies",
                rejections);
        final List<ParsedDependency> dependencies = new ArrayList<>(depArray.size());
        final Set<String> seenDeps = new HashSet<>();
        for (int i = 0; i < depArray.size(); i++) {
            final ParsedDependency dep =
                    parseDependency(depArray.get(i), path + ".dependencies[" + i + "]", rejections);
            if (!seenDeps.add(dep.id())) {
                throw rejections.reject(
                        "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".dependencies duplicate id: " + dep.id(), null);
            }
            dependencies.add(dep);
        }

        final ArrayNode permArray = requireArray(
                node,
                "permissions",
                0,
                MAX_PERMISSIONS,
                "PLUGIN_CATALOG_SCHEMA_INVALID",
                path + ".permissions",
                rejections);
        final List<ParsedPermission> permissions = new ArrayList<>(permArray.size());
        final Set<String> seenPerms = new HashSet<>();
        for (int i = 0; i < permArray.size(); i++) {
            final ParsedPermission perm =
                    parsePermission(permArray.get(i), path + ".permissions[" + i + "]", rejections);
            if (!seenPerms.add(perm.id())) {
                throw rejections.reject(
                        "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".permissions duplicate id: " + perm.id(), null);
            }
            permissions.add(perm);
        }

        final String releaseUrl = requireHttpsUrl(node, "releaseUrl", path + ".releaseUrl", rejections);
        final Optional<String> sourceRevision;
        if (node.has("sourceRevision")) {
            final String rev =
                    requireString(node, "sourceRevision", 40, 40, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
            if (!SOURCE_REVISION_PATTERN.matcher(rev).matches()) {
                throw rejections.reject(
                        "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".sourceRevision must be 40-char lowercase hex", null);
            }
            sourceRevision = Optional.of(rev);
        } else {
            sourceRevision = Optional.empty();
        }

        final boolean hotReload =
                node.has("hotReload") && requireBoolean(node, "hotReload", path + ".hotReload", rejections);
        final String explicitRuntime;
        if (node.has("runtime")) {
            explicitRuntime = requireString(node, "runtime", 4, 16, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
            if (!RUNTIME_JAVA.equals(explicitRuntime) && !RUNTIME_PYTHON.equals(explicitRuntime)) {
                throw rejections.reject(
                        "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".runtime must be java or python", null);
            }
        } else {
            explicitRuntime = null;
        }
        final Optional<String> requiresPython;
        if (node.has("requiresPython")) {
            final String rawReq =
                    requireString(node, "requiresPython", 1, 128, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
            final String trimmedReq = rawReq.trim();
            if (trimmedReq.isEmpty()) {
                throw rejections.reject(
                        "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".requiresPython must not be blank", null);
            }
            try {
                PythonVersionSpec.parse(trimmedReq);
            } catch (IllegalArgumentException badSpec) {
                throw rejections.reject(
                        "PLUGIN_CATALOG_SCHEMA_INVALID",
                        path + ".requiresPython is not a valid PEP 440 specifier: " + trimmedReq,
                        badSpec);
            }
            requiresPython = Optional.of(trimmedReq);
        } else {
            requiresPython = Optional.empty();
        }

        final ParsedArtifact artifact = parseArtifact(node.get("artifact"), path + ".artifact", rejections);
        if (artifact.size() > MAX_ARTIFACT_BYTES) {
            return new ReleaseOutcome(version, null, new OversizedArtifact(artifact.fileName(), artifact.size()));
        }
        final String runtime = explicitRuntime != null
                ? explicitRuntime
                : (MEDIA_TYPE_ZIP.equals(artifact.mediaType()) ? RUNTIME_PYTHON : RUNTIME_JAVA);
        return new ReleaseOutcome(
                version,
                new ParsedRelease(
                        version,
                        channel,
                        status,
                        publishedAt,
                        category,
                        tags,
                        turboismApi,
                        requiresCubism,
                        cubismVersions,
                        platforms,
                        dependencies,
                        permissions,
                        releaseUrl,
                        sourceRevision,
                        artifact,
                        hotReload,
                        runtime,
                        requiresPython),
                null);
    }

    private static <E extends RuntimeException> ParsedDependency parseDependency(
            final JsonNode item, final String path, final RejectionFactory<E> rejections) {
        if (!(item instanceof ObjectNode node)) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + " must be an object", null);
        }
        requireKeysOnly(node, DEPENDENCY_ALLOWED_KEYS, "PLUGIN_CATALOG_SCHEMA_INVALID", path, rejections);
        requireKeysPresent(node, DEPENDENCY_REQUIRED_KEYS, "PLUGIN_CATALOG_SCHEMA_INVALID", path, rejections);
        final String id = requireString(node, "id", 1, 128, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        if (!PLUGIN_ID_PATTERN.matcher(id).matches()) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + ".id is invalid: " + id, null);
        }
        final String version = requireString(node, "version", 1, 128, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        try {
            VersionRange.parse(version);
        } catch (IllegalArgumentException badRange) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + ".version is invalid: " + version, null);
        }
        final String type = requireString(node, "type", 1, 32, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        if (!DEPENDENCY_TYPES.contains(type)) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + ".type is invalid: " + type, null);
        }
        final String ordering = requireString(node, "ordering", 1, 32, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        if (!ORDERING_VALUES.contains(ordering)) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + ".ordering is invalid: " + ordering, null);
        }
        final Optional<CatalogReason> reason =
                node.has("reason") ? Optional.of(requireReason(node, rejections)) : Optional.empty();
        return new ParsedDependency(
                id,
                version,
                type,
                ordering,
                reason.map(CatalogReason::text),
                reason.map(CatalogReason::truncated).orElse(false));
    }

    private static <E extends RuntimeException> ParsedPermission parsePermission(
            final JsonNode item, final String path, final RejectionFactory<E> rejections) {
        if (!(item instanceof ObjectNode node)) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + " must be an object", null);
        }
        requireKeysOnly(node, PERMISSION_KEYS, "PLUGIN_CATALOG_SCHEMA_INVALID", path, rejections);
        requireKeysPresent(node, PERMISSION_KEYS, "PLUGIN_CATALOG_SCHEMA_INVALID", path, rejections);
        final String id = requireString(node, "id", 1, 128, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        if (!PLUGIN_ID_PATTERN.matcher(id).matches()) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + ".id is invalid: " + id, null);
        }
        final String scope = requireString(node, "scope", 1, 32, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        if (!PERMISSION_SCOPES.contains(scope)) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + ".scope is invalid: " + scope, null);
        }
        final CatalogReason reason = requireReason(node, rejections);
        return new ParsedPermission(id, scope, reason.text(), reason.truncated());
    }

    private static <E extends RuntimeException> ParsedArtifact parseArtifact(
            final JsonNode item, final String path, final RejectionFactory<E> rejections) {
        if (!(item instanceof ObjectNode node)) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + " must be an object", null);
        }
        requireKeysOnly(node, ARTIFACT_ALLOWED_KEYS, "PLUGIN_CATALOG_SCHEMA_INVALID", path, rejections);
        requireKeysPresent(node, ARTIFACT_REQUIRED_KEYS, "PLUGIN_CATALOG_SCHEMA_INVALID", path, rejections);
        final String mediaType = requireString(node, "mediaType", 1, 100, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        final boolean isJarMedia = MEDIA_TYPE_JAR.equals(mediaType);
        final boolean isZipMedia = MEDIA_TYPE_ZIP.equals(mediaType);
        if (!isJarMedia && !isZipMedia) {
            throw rejections.reject(
                    "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".mediaType is invalid: " + mediaType, null);
        }
        final String fileName = requireString(node, "fileName", 5, 255, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        if (!FILE_NAME_PATTERN.matcher(fileName).matches()) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + ".fileName is invalid: " + fileName, null);
        }
        if ((isJarMedia && !fileName.endsWith(".jar")) || (isZipMedia && !fileName.endsWith(".zip"))) {
            throw rejections.reject(
                    "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".fileName extension does not match mediaType", null);
        }
        final String url = requireString(node, "url", 1, 2048, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        final Matcher urlMatcher = ARTIFACT_URL_PATTERN.matcher(url);
        if (!urlMatcher.matches() || !fileName.equals(urlMatcher.group(1))) {
            throw rejections.reject(
                    "PLUGIN_CATALOG_SCHEMA_INVALID", path + ".url is not an approved GitHub Release JAR URL", null);
        }
        final String sha256 = requireString(node, "sha256", 64, 64, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        if (!Sha256.isHex(sha256)) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + ".sha256 is invalid", null);
        }
        final String descriptorSha256 =
                requireString(node, "descriptorSha256", 64, 64, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        if (!Sha256.isHex(descriptorSha256)) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + ".descriptorSha256 is invalid", null);
        }
        final long size = requireInt(node, "size", 1L, Long.MAX_VALUE, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        return new ParsedArtifact(mediaType, fileName, url, sha256, descriptorSha256, size);
    }

    private record CatalogReason(String text, boolean truncated) {}

    private static <E extends RuntimeException> CatalogReason requireReason(
            final ObjectNode node, final RejectionFactory<E> rejections) {
        final String reason =
                requireString(node, "reason", 1, Integer.MAX_VALUE, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        final boolean truncated = reason.codePointCount(0, reason.length()) > MAX_REASON_CODE_POINTS;
        return new CatalogReason(
                truncated ? reason.substring(0, reason.offsetByCodePoints(0, MAX_REASON_CODE_POINTS)) : reason,
                truncated);
    }

    private static <E extends RuntimeException> boolean requireBoolean(
            final ObjectNode node, final String key, final String path, final RejectionFactory<E> rejections) {
        return RuntimeJsonFields.requireBoolean(
                node,
                key,
                ignored -> rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + " must be a boolean", null));
    }

    private static <E extends RuntimeException> ArrayNode requireArray(
            final ObjectNode node,
            final String key,
            final int minItems,
            final int maxItems,
            final String code,
            final String path,
            final RejectionFactory<E> rejections) {
        return RuntimeJsonFields.requireArray(
                node,
                key,
                minItems,
                maxItems,
                msg -> rejections.reject(code, path + msg.substring(key.length()), null));
    }

    private static <E extends RuntimeException> String requireTokenNode(
            final JsonNode value, final String path, final RejectionFactory<E> rejections) {
        if (value == null || !value.isTextual()) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + " must be a string token", null);
        }
        final String text = value.textValue();
        final int length = text.codePointCount(0, text.length());
        if (length < 2 || length > 32 || !KEBAB_PATTERN.matcher(text).matches()) {
            throw rejections.reject(
                    "PLUGIN_CATALOG_SCHEMA_INVALID", path + " must be a 2..32 char kebab-case token", null);
        }
        return text;
    }

    private static <E extends RuntimeException> String requireHttpsUrl(
            final ObjectNode node, final String key, final String path, final RejectionFactory<E> rejections) {
        final String raw = requireString(node, key, 1, 2048, "PLUGIN_CATALOG_SCHEMA_INVALID", rejections);
        try {
            final URI uri = URI.create(raw);
            if (!"https".equalsIgnoreCase(uri.getScheme())
                    || uri.getHost() == null
                    || uri.getHost().isBlank()
                    || uri.getUserInfo() != null) {
                throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + " must be an absolute https URL", null);
            }
            return raw;
        } catch (IllegalArgumentException badUri) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + " must be an absolute https URL", badUri);
        }
    }

    private static <E extends RuntimeException> Instant parseUtcInstant(
            final String value, final String path, final RejectionFactory<E> rejections) {
        if (!UTC_DATETIME_PATTERN.matcher(value).matches()) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + " must match YYYY-MM-DDTHH:MM:SSZ", null);
        }
        try {
            final Instant parsed = Instant.parse(value);
            if (!parsed.toString().equals(value)) {
                throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + " calendar date rolled over", null);
            }
            return parsed;
        } catch (DateTimeParseException invalid) {
            throw rejections.reject("PLUGIN_CATALOG_SCHEMA_INVALID", path + " is not a valid UTC timestamp", invalid);
        }
    }
}
