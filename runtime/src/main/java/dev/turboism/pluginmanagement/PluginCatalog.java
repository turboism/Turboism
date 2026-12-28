package dev.turboism.pluginmanagement;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable, cryptographically verified representation of the Plugin Directory v2 catalog.
 *
 * @param format catalog wire format ({@code "turboism.plugin.catalog"})
 * @param schemaVersion catalog schema version ({@code 2})
 * @param catalogVersion monotonically increasing catalog version ({@code >= 1})
 * @param publishedAt UTC publication timestamp
 * @param catalogSha256 lowercase hex SHA-256 of the verified catalog bytes
 * @param keyId trusted signing key identifier that verified the catalog
 * @param plugins immutable list of cataloged plugins
 */
public record PluginCatalog(
        String format,
        int schemaVersion,
        long catalogVersion,
        Instant publishedAt,
        String catalogSha256,
        String keyId,
        List<CatalogPlugin> plugins) {

    /** Canonical catalog wire format identifier. */
    public static final String FORMAT = "turboism.plugin.catalog";

    /** Canonical signature envelope wire format identifier. */
    public static final String SIGNATURE_FORMAT = "turboism.plugin.catalog.signature";

    /** Supported schema version for both the catalog and its signature envelope. */
    public static final int SCHEMA_VERSION = 2;

    /** Required signature algorithm. */
    public static final String ALGORITHM_ED25519 = "Ed25519";

    /**
     * Creates a new {@code PluginCatalog} instance.
     *
     * @param format the format
     * @param schemaVersion the schema version
     * @param catalogVersion the catalog version
     * @param publishedAt the published at
     * @param catalogSha256 the catalog sha256
     * @param keyId the key id
     * @param plugins the plugins
     */
    public PluginCatalog {
        format = Objects.requireNonNull(format, "format");
        if (!FORMAT.equals(format)) {
            throw new IllegalArgumentException("unsupported catalog format: " + format);
        }
        if (schemaVersion != SCHEMA_VERSION) {
            throw new IllegalArgumentException("unsupported catalog schemaVersion: " + schemaVersion);
        }
        if (catalogVersion < 1L) {
            throw new IllegalArgumentException("catalogVersion must be positive");
        }
        publishedAt = Objects.requireNonNull(publishedAt, "publishedAt");
        catalogSha256 = Objects.requireNonNull(catalogSha256, "catalogSha256");
        keyId = Objects.requireNonNull(keyId, "keyId");
        plugins = List.copyOf(Objects.requireNonNull(plugins, "plugins"));
    }

    /**
     * Finds a cataloged plugin by its exact plugin identifier.
     *
     * @param pluginId the plugin id
     * @return the plugin
     */
    public Optional<CatalogPlugin> findPlugin(final String pluginId) {
        Objects.requireNonNull(pluginId, "pluginId");
        return plugins.stream().filter(plugin -> plugin.id().equals(pluginId)).findFirst();
    }

    /**
     * One plugin entry in the verified v2 catalog.
     *
     * @param id unique dotted plugin identifier
     * @param slug unique lowercase kebab-case slug
     * @param name default English display name
     * @param summary default English summary
     * @param trust publication trust tier ({@code "official"} or {@code "reviewed-third-party"})
     * @param author publisher display name
     * @param license license identifier or label
     * @param repository HTTPS repository URL
     * @param support HTTPS support URL
     * @param localizations optional localized name/summary entries keyed by locale tag
     * @param releases retained releases ordered by strictly ascending version
     */
    public record CatalogPlugin(
            String id,
            String slug,
            String name,
            String summary,
            String trust,
            String author,
            String license,
            String repository,
            String support,
            Map<String, CatalogLocalization> localizations,
            List<CatalogRelease> releases) {
        /** Official first-party trust tier value. */
        public static final String TRUST_OFFICIAL = "official";

        /** Reviewed third-party trust tier value. */
        public static final String TRUST_REVIEWED_THIRD_PARTY = "reviewed-third-party";

        /**
         * Creates a new {@code CatalogPlugin} instance.
         *
         * @param id the id
         * @param slug the slug
         * @param name the name
         * @param summary the summary
         * @param trust the trust
         * @param author the author
         * @param license the license
         * @param repository the repository
         * @param support the support
         * @param localizations the localizations
         * @param releases the releases
         */
        public CatalogPlugin {
            id = Objects.requireNonNull(id, "id");
            slug = Objects.requireNonNull(slug, "slug");
            name = Objects.requireNonNull(name, "name");
            summary = Objects.requireNonNull(summary, "summary");
            trust = Objects.requireNonNull(trust, "trust");
            author = Objects.requireNonNull(author, "author");
            license = Objects.requireNonNull(license, "license");
            repository = Objects.requireNonNull(repository, "repository");
            support = Objects.requireNonNull(support, "support");
            localizations = Map.copyOf(Objects.requireNonNull(localizations, "localizations"));
            releases = List.copyOf(Objects.requireNonNull(releases, "releases"));
            if (releases.isEmpty()) {
                throw new IllegalArgumentException("plugin must contain at least one release");
            }
        }

        /**
         * Returns {@code true} when this entry has {@code trust == "official"}.
         *
         * @return {@code true} if is official
         */
        public boolean isOfficial() {
            return TRUST_OFFICIAL.equals(trust);
        }
    }

    /**
     * Localized display name and summary for one locale.
     *
     * @param name localized display name
     * @param summary localized summary
     */
    public record CatalogLocalization(String name, String summary) {
        /**
         * Creates a new {@code CatalogLocalization} instance.
         *
         * @param name the name
         * @param summary the summary
         */
        public CatalogLocalization {
            name = Objects.requireNonNull(name, "name");
            summary = Objects.requireNonNull(summary, "summary");
        }
    }

    /**
     * One immutable plugin release in the verified v2 catalog.
     *
     * @param version strict {@code MAJOR.MINOR.PATCH} release version
     * @param channel release channel ({@code "stable"} or {@code "preview"})
     * @param status release availability status ({@code "active"} or {@code "yanked"})
     * @param publishedAt UTC release publication timestamp
     * @param category release category token
     * @param tags immutable ordered tag tokens
     * @param turboismApi required Turboism API version or half-open range
     * @param requiresCubism whether this release requires a Cubism Editor host
     * @param cubismVersions supported exact Cubism Editor versions when {@code requiresCubism} is true
     * @param platforms supported platform identifiers
     * @param dependencies normalized plugin dependencies
     * @param permissions normalized plugin permissions
     * @param releaseUrl HTTPS release page URL
     * @param sourceRevision optional 40-hex source commit SHA
     * @param artifact immutable JAR artifact metadata
     * @param hotReload whether this release supports safe runtime hot reload / install / update
     * @param runtime the runtime
     * @param requiresPython the requires python
     */
    public record CatalogRelease(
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
            List<CatalogDependency> dependencies,
            List<CatalogPermission> permissions,
            String releaseUrl,
            Optional<String> sourceRevision,
            CatalogArtifact artifact,
            boolean hotReload,
            String runtime,
            Optional<String> requiresPython) {
        /** Stable release channel value. */
        public static final String CHANNEL_STABLE = "stable";

        /** Preview release channel value. */
        public static final String CHANNEL_PREVIEW = "preview";

        /** Active release status value. */
        public static final String STATUS_ACTIVE = "active";

        /** Yanked release status value. */
        public static final String STATUS_YANKED = "yanked";

        /** Java JAR plugin runtime identifier. */
        public static final String RUNTIME_JAVA = "java";

        /** Python plugin runtime identifier. */
        public static final String RUNTIME_PYTHON = "python";

        /**
         * Creates a new {@code CatalogRelease} instance.
         *
         * @param version the version
         * @param channel the channel
         * @param status the status
         * @param publishedAt the published at
         * @param category the category
         * @param tags the tags
         * @param turboismApi the turboism api
         * @param requiresCubism whether requires cubism is enabled
         * @param cubismVersions the cubism versions
         * @param platforms the platforms
         * @param dependencies the dependencies
         * @param permissions the permissions
         * @param releaseUrl the release url
         * @param sourceRevision the source revision
         * @param artifact the artifact
         */
        public CatalogRelease(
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
                List<CatalogDependency> dependencies,
                List<CatalogPermission> permissions,
                String releaseUrl,
                Optional<String> sourceRevision,
                CatalogArtifact artifact) {
            this(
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
                    false,
                    inferRuntime(artifact, tags),
                    Optional.empty());
        }

        /**
         * Creates a new {@code CatalogRelease} instance.
         *
         * @param version the version
         * @param channel the channel
         * @param status the status
         * @param publishedAt the published at
         * @param category the category
         * @param tags the tags
         * @param turboismApi the turboism api
         * @param requiresCubism whether requires cubism is enabled
         * @param cubismVersions the cubism versions
         * @param platforms the platforms
         * @param dependencies the dependencies
         * @param permissions the permissions
         * @param releaseUrl the release url
         * @param sourceRevision the source revision
         * @param artifact the artifact
         * @param hotReload whether hot reload is enabled
         */
        public CatalogRelease(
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
                List<CatalogDependency> dependencies,
                List<CatalogPermission> permissions,
                String releaseUrl,
                Optional<String> sourceRevision,
                CatalogArtifact artifact,
                boolean hotReload) {
            this(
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
                    inferRuntime(artifact, tags),
                    Optional.empty());
        }

        /**
         * Creates a catalog release with no explicit Python runtime constraint.
         *
         * @param version release version string
         * @param channel release channel identifier
         * @param status release lifecycle status
         * @param publishedAt release publication timestamp
         * @param category plugin catalog category
         * @param tags searchable release tags
         * @param turboismApi required Turboism API version range
         * @param requiresCubism whether Cubism Editor is required
         * @param cubismVersions supported Cubism Editor versions
         * @param platforms supported distribution platforms
         * @param dependencies required plugin dependencies
         * @param permissions requested plugin permissions
         * @param releaseUrl release notes URL
         * @param sourceRevision optional source commit revision
         * @param artifact downloadable release artifact metadata
         * @param hotReload whether hot reload is supported
         * @param runtime plugin runtime identifier
         */
        public CatalogRelease(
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
                List<CatalogDependency> dependencies,
                List<CatalogPermission> permissions,
                String releaseUrl,
                Optional<String> sourceRevision,
                CatalogArtifact artifact,
                boolean hotReload,
                String runtime) {
            this(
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
                    Optional.empty());
        }

        /**
         * Creates a new {@code CatalogRelease} instance.
         *
         * @param version the version
         * @param channel the channel
         * @param status the status
         * @param publishedAt the published at
         * @param category the category
         * @param tags the tags
         * @param turboismApi the turboism api
         * @param requiresCubism whether requires cubism is enabled
         * @param cubismVersions the cubism versions
         * @param platforms the platforms
         * @param dependencies the dependencies
         * @param permissions the permissions
         * @param releaseUrl the release url
         * @param sourceRevision the source revision
         * @param artifact the artifact
         * @param hotReload whether hot reload is enabled
         * @param runtime the runtime
         * @param requiresPython the requires python
         */
        public CatalogRelease {
            version = Objects.requireNonNull(version, "version");
            channel = Objects.requireNonNull(channel, "channel");
            status = Objects.requireNonNull(status, "status");
            publishedAt = Objects.requireNonNull(publishedAt, "publishedAt");
            category = Objects.requireNonNull(category, "category");
            tags = List.copyOf(Objects.requireNonNull(tags, "tags"));
            turboismApi = Objects.requireNonNull(turboismApi, "turboismApi");
            cubismVersions = List.copyOf(Objects.requireNonNull(cubismVersions, "cubismVersions"));
            platforms = List.copyOf(Objects.requireNonNull(platforms, "platforms"));
            dependencies = List.copyOf(Objects.requireNonNull(dependencies, "dependencies"));
            permissions = List.copyOf(Objects.requireNonNull(permissions, "permissions"));
            releaseUrl = Objects.requireNonNull(releaseUrl, "releaseUrl");
            sourceRevision = Objects.requireNonNull(sourceRevision, "sourceRevision");
            artifact = Objects.requireNonNull(artifact, "artifact");
            runtime = (runtime == null || runtime.isBlank()) ? inferRuntime(artifact, tags) : runtime;
            requiresPython = requiresPython == null
                    ? Optional.empty()
                    : requiresPython.map(String::trim).filter(value -> !value.isEmpty());
        }

        /**
         * Returns {@code true} when this release targets the Python plugin runtime.
         *
         * @return {@code true} if is python
         */
        public boolean isPython() {
            return RUNTIME_PYTHON.equalsIgnoreCase(runtime);
        }

        private static String inferRuntime(final CatalogArtifact artifact, final List<String> tags) {
            if (artifact != null && artifact.isZip()) {
                return RUNTIME_PYTHON;
            }
            if (tags != null && tags.stream().anyMatch(tag -> RUNTIME_PYTHON.equalsIgnoreCase(tag))) {
                return RUNTIME_PYTHON;
            }
            return RUNTIME_JAVA;
        }

        /**
         * Returns whether any explanatory reason was shortened while parsing the verified catalog.
         *
         * @return {@code true} if has truncated reasons
         */
        public boolean hasTruncatedReasons() {
            return dependencies.stream().anyMatch(CatalogDependency::reasonTruncated)
                    || permissions.stream().anyMatch(CatalogPermission::reasonTruncated);
        }

        /**
         * Returns {@code true} only when this release has {@code status == "active"}.
         *
         * @return {@code true} if is active
         */
        public boolean isActive() {
            return STATUS_ACTIVE.equals(status);
        }

        /**
         * Returns {@code true} when this release was yanked and must not be offered for update.
         *
         * @return {@code true} if is yanked
         */
        public boolean isYanked() {
            return STATUS_YANKED.equals(status);
        }
    }

    /**
     * Normalized plugin dependency declared by a catalog release.
     *
     * @param id target plugin identifier
     * @param version required version or half-open range
     * @param type dependency requirement type ({@code "required"} or {@code "optional"})
     * @param ordering load ordering hint ({@code "none"}, {@code "before"}, or {@code "after"})
     * @param reason optional human-readable reason
     * @param reasonTruncated whether the original reason exceeded the retained text limit
     */
    public record CatalogDependency(
            String id, String version, String type, String ordering, Optional<String> reason, boolean reasonTruncated) {
        /** Required dependency type value. */
        public static final String TYPE_REQUIRED = "required";

        /** Optional dependency type value. */
        public static final String TYPE_OPTIONAL = "optional";

        /**
         * Creates a dependency whose reason has not been truncated.
         *
         * @param id the id
         * @param version the version
         * @param type the type
         * @param ordering the ordering
         * @param reason the reason
         */
        public CatalogDependency(String id, String version, String type, String ordering, Optional<String> reason) {
            this(id, version, type, ordering, reason, false);
        }

        /**
         * Creates a new {@code CatalogDependency} instance.
         *
         * @param id the id
         * @param version the version
         * @param type the type
         * @param ordering the ordering
         * @param reason the reason
         * @param reasonTruncated whether reason truncated is enabled
         */
        public CatalogDependency {
            id = Objects.requireNonNull(id, "id");
            version = Objects.requireNonNull(version, "version");
            type = Objects.requireNonNull(type, "type");
            ordering = Objects.requireNonNull(ordering, "ordering");
            reason = Objects.requireNonNull(reason, "reason");
        }

        /**
         * Returns {@code true} when this dependency is required.
         *
         * @return {@code true} if is required
         */
        public boolean isRequired() {
            return TYPE_REQUIRED.equals(type);
        }
    }

    /**
     * Normalized permission requirement declared by a catalog release.
     *
     * @param id permission identifier
     * @param scope permission scope ({@code "application"} or {@code "user"})
     * @param reason human-readable reason
     * @param reasonTruncated whether the original reason exceeded the retained text limit
     */
    public record CatalogPermission(String id, String scope, String reason, boolean reasonTruncated) {
        /**
         * Creates a permission whose reason has not been truncated.
         *
         * @param id the id
         * @param scope the scope
         * @param reason the reason
         */
        public CatalogPermission(String id, String scope, String reason) {
            this(id, scope, reason, false);
        }

        /**
         * Creates a new {@code CatalogPermission} instance.
         *
         * @param id the id
         * @param scope the scope
         * @param reason the reason
         * @param reasonTruncated whether reason truncated is enabled
         */
        public CatalogPermission {
            id = Objects.requireNonNull(id, "id");
            scope = Objects.requireNonNull(scope, "scope");
            reason = Objects.requireNonNull(reason, "reason");
        }
    }

    /**
     * Immutable JAR artifact descriptor bound to a catalog release.
     *
     * @param mediaType exact archive media type ({@code "application/java-archive"})
     * @param fileName archive file name ending in {@code .jar}
     * @param url immutable HTTPS GitHub Release download URL
     * @param sha256 lowercase 64-hex SHA-256 of the JAR bytes
     * @param descriptorSha256 lowercase 64-hex SHA-256 of the embedded {@code META-INF/turboism/plugin.json}
     * @param size exact byte length of the artifact (`1..32 MiB`)
     */
    public record CatalogArtifact(
            String mediaType, String fileName, String url, String sha256, String descriptorSha256, long size) {
        /** Required archive media type for Java JAR plugins. */
        public static final String MEDIA_TYPE = "application/java-archive";
        /** Archive media type for Python ZIP plugins. */
        public static final String MEDIA_TYPE_ZIP = "application/zip";

        /**
         * Creates a new {@code CatalogArtifact} instance.
         *
         * @param mediaType the media type
         * @param fileName the file name
         * @param url the url
         * @param sha256 the sha256
         * @param descriptorSha256 the descriptor sha256
         * @param size the size
         */
        public CatalogArtifact {
            mediaType = Objects.requireNonNull(mediaType, "mediaType");
            fileName = Objects.requireNonNull(fileName, "fileName");
            url = Objects.requireNonNull(url, "url");
            sha256 = Objects.requireNonNull(sha256, "sha256");
            descriptorSha256 = Objects.requireNonNull(descriptorSha256, "descriptorSha256");
            if (size <= 0L) {
                throw new IllegalArgumentException("size must be positive");
            }
        }

        /**
         * Returns {@code true} when this artifact is a Python plugin ZIP package.
         *
         * @return {@code true} if is zip
         */
        public boolean isZip() {
            return MEDIA_TYPE_ZIP.equalsIgnoreCase(mediaType)
                    || fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".zip");
        }
    }
}
