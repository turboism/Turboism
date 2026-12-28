package dev.turboism.update;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;

/**
 * Validated, immutable projection of one {@code api.turboism.dev} release-channel document.
 *
 * <p>Retains candidate identity and optional incremental metadata without granting signature
 * trust or installation ownership. Legacy discoveries keep the full-update path. Incremental
 * references contain digest/length identities, never arbitrary download URLs.</p>
 *
 * @param schemaVersion the schema version
 * @param channel the channel
 * @param status the status
 * @param candidate the candidate
 * @param installableVersions the installable versions
 */
public record UpdateDiscovery(
        int schemaVersion,
        String channel,
        Status status,
        Optional<Candidate> candidate,
        List<UpdateIncrementalDiscovery> installableVersions) {
    /** Schema version. */
    public static final int SCHEMA_VERSION = 1;
    /** Maximum accepted in-place versions below the advertised release. */
    public static final int MAX_INSTALLABLE_VERSIONS = 128;

    /** Channel stable. */
    public static final String CHANNEL_STABLE = "stable";
    /** Channel beta. */
    public static final String CHANNEL_BETA = "beta";
    /** Channel nightly. */
    public static final String CHANNEL_NIGHTLY = "nightly";

    /** Maximum accepted build number; mirrors the JSON safe-integer bound. */
    public static final long MAX_BUILD_NUMBER = 9_007_199_254_740_991L;

    /**
     * Creates a discovery without intermediate in-place versions.
     *
     * @param schemaVersion the schema version
     * @param channel the channel
     * @param status the status
     * @param candidate the candidate
     */
    public UpdateDiscovery(
            final int schemaVersion, final String channel, final Status status, final Optional<Candidate> candidate) {
        this(schemaVersion, channel, status, candidate, List.of());
    }

    /**
     * Returns whether {@code channel} is one of the supported product release channels.
     *
     * @param channel the channel
     * @return {@code true} if is supported channel
     */
    public static boolean isSupportedChannel(final String channel) {
        return CHANNEL_STABLE.equals(channel) || CHANNEL_BETA.equals(channel) || CHANNEL_NIGHTLY.equals(channel);
    }

    /** Published state of the requested release channel. */
    public enum Status {
        /** Ready. */
        READY,
        /** Not published. */
        NOT_PUBLISHED,
        /** Unavailable. */
        UNAVAILABLE
    }

    /**
     * Creates a new {@code UpdateDiscovery} instance.
     *
     * @param schemaVersion the schema version
     * @param channel the channel
     * @param status the status
     * @param candidate the candidate
     * @param installableVersions the installable versions
     */
    public UpdateDiscovery {
        if (schemaVersion != SCHEMA_VERSION) {
            throw new IllegalArgumentException("unsupported discovery schema version");
        }
        channel = Objects.requireNonNull(channel, "channel");
        if (channel.isBlank() || channel.length() > 32) {
            throw new IllegalArgumentException("channel is invalid");
        }
        status = Objects.requireNonNull(status, "status");
        candidate = Objects.requireNonNull(candidate, "candidate");
        installableVersions = List.copyOf(Objects.requireNonNull(installableVersions, "installableVersions"));
        if ((status == Status.READY) != candidate.isPresent()) {
            throw new IllegalArgumentException("only a ready document carries a release candidate");
        }
        if (installableVersions.size() > MAX_INSTALLABLE_VERSIONS) {
            throw new IllegalArgumentException("too many installable versions");
        }
        if (!installableVersions.isEmpty()) {
            if (status != Status.READY || candidate.isEmpty()) {
                throw new IllegalArgumentException("only a ready document carries installable versions");
            }
            final Candidate release = candidate.orElseThrow();
            if (release.incremental().isEmpty()) {
                throw new IllegalArgumentException("installable versions require an incremental release candidate");
            }
            if (release.buildNumber().isEmpty()) {
                throw new IllegalArgumentException("installable versions require a release build number");
            }
            final long latestBuild = release.buildNumber().getAsLong();
            long previousBuild = Long.MAX_VALUE;
            final Set<String> versions = new HashSet<>();
            for (final UpdateIncrementalDiscovery value : installableVersions) {
                Objects.requireNonNull(value, "installable version");
                if (!channel.equals(value.channel())) {
                    throw new IllegalArgumentException("installable version channel mismatch");
                }
                if (value.buildNumber() >= latestBuild) {
                    throw new IllegalArgumentException("installable version is not older than the release");
                }
                if (value.buildNumber() >= previousBuild) {
                    throw new IllegalArgumentException("installable versions must be strictly ordered");
                }
                if (!versions.add(value.version()) || value.version().equals(release.versionText())) {
                    throw new IllegalArgumentException("duplicate installable version");
                }
                previousBuild = value.buildNumber();
            }
        }
    }

    /**
     * Returns the advertised candidate, present only for a ready document.
     *
     * @return the cached candidate
     */
    public Optional<Candidate> cachedCandidate() {
        return candidate;
    }

    /**
     * True when the channel exists but has no published build yet.
     *
     * @return {@code true} if not published succeeds
     */
    public boolean notPublished() {
        return status == Status.NOT_PUBLISHED;
    }

    /**
     * Serializes the validated record in the same reduced wire shape the parser
     * accepts, so a cached restart result is re-validated by one contract.
     */
    ObjectNode toJson(final ObjectMapper mapper) {
        final ObjectNode root = mapper.createObjectNode();
        root.put("schemaVersion", schemaVersion);
        root.put("channel", channel);
        root.put("status", statusWireName());
        candidate.ifPresent(value -> {
            final ObjectNode node = root.putObject("release");
            node.put("version", value.versionText());
            value.sourceRevision().ifPresent(source -> node.put("sourceRevision", source));
            value.incremental().ifPresent(capability -> {
                node.put("channel", capability.channel());
                node.set("incremental", capability.toJson(mapper));
                root.put(
                        "metadataUrl",
                        HttpUpdateTransport.endpointForChannel(channel).toString());
                root.putObject("source").put("repository", UpdateIncrementalDiscovery.REPOSITORY);
            });
            if (value.buildNumber().isPresent()) {
                node.put("buildNumber", value.buildNumber().getAsLong());
            }
            value.publishedAt().ifPresent(instant -> node.put("publishedAt", instant.toString()));
            if (!value.releaseNotes().isEmpty()) {
                final ObjectNode notes = node.putObject("notesByLanguage");
                value.releaseNotes().forEach(notes::put);
            }
            if (!value.assets().isEmpty()) {
                final ArrayNode array = node.putArray("assets");
                for (final Asset asset : value.assets()) {
                    final ObjectNode item = array.addObject();
                    item.put("name", asset.name());
                    item.put("kind", asset.kind());
                    asset.variant().ifPresent(v -> item.put("variant", v));
                    asset.platform().ifPresent(p -> item.put("platform", p));
                    item.put("url", asset.url());
                    item.put("size", asset.size());
                }
            }
        });
        if (!installableVersions.isEmpty()) {
            final ArrayNode array = root.putArray("versions");
            for (final UpdateIncrementalDiscovery value : installableVersions) {
                final ObjectNode item = array.addObject();
                item.put("version", value.version());
                item.put("buildNumber", value.buildNumber());
                item.put("sourceRevision", value.sourceRevision());
                item.set("manifest", reference(mapper, value.manifest()));
                item.set("envelope", reference(mapper, value.envelope()));
                item.put("objectsSha256", value.objectsSha256());
            }
        }
        return root;
    }

    private static ObjectNode reference(final ObjectMapper mapper, final UpdateIncrementalDiscovery.Reference value) {
        final ObjectNode node = mapper.createObjectNode();
        node.put("bytes", value.bytes());
        node.put("sha256", value.sha256());
        return node;
    }

    String statusWireName() {
        return status.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Validated release asset metadata. The client only opens {@code url} in a first-party page and never downloads
     * the bytes, so any {@code sha256} field in the document is intentionally ignored.
     *
     * @param name the name
     * @param kind the kind
     * @param variant the variant
     * @param platform the platform
     * @param url the url
     * @param size the size
     */
    public record Asset(
            String name, String kind, Optional<String> variant, Optional<String> platform, String url, long size) {
        /**
         * Creates a new {@code Asset} instance.
         *
         * @param name the name
         * @param kind the kind
         * @param variant the variant
         * @param platform the platform
         * @param url the url
         * @param size the size
         */
        public Asset {
            name = Objects.requireNonNull(name, "name");
            kind = Objects.requireNonNull(kind, "kind");
            variant = Objects.requireNonNull(variant, "variant");
            platform = Objects.requireNonNull(platform, "platform");
            url = Objects.requireNonNull(url, "url");
            if (name.isBlank()) throw new IllegalArgumentException("name must not be blank");
            if (kind.isBlank()) throw new IllegalArgumentException("kind must not be blank");
            if (url.isBlank()) throw new IllegalArgumentException("url must not be blank");
            if (size <= 0) throw new IllegalArgumentException("size must be positive");
        }
    }

    /**
     * One published product build offered by the requested channel.
     *
     * @param version the version
     * @param versionText the version text
     * @param buildNumber the build number
     * @param publishedAt the published at
     * @param assets the assets
     * @param sourceRevision the source revision
     * @param incremental the incremental
     * @param releaseNotes the release notes
     */
    public record Candidate(
            UpdateVersion version,
            String versionText,
            OptionalLong buildNumber,
            Optional<Instant> publishedAt,
            List<Asset> assets,
            Optional<String> sourceRevision,
            Optional<UpdateIncrementalDiscovery> incremental,
            Map<String, String> releaseNotes) {
        /**
         * Creates a candidate without optional display notes, preserving earlier callers.
         *
         * @param version the version
         * @param versionText the version text
         * @param buildNumber the build number
         * @param publishedAt the published at
         * @param assets the assets
         * @param sourceRevision the source revision
         * @param incremental the incremental
         */
        public Candidate(
                final UpdateVersion version,
                final String versionText,
                final OptionalLong buildNumber,
                final Optional<Instant> publishedAt,
                final List<Asset> assets,
                final Optional<String> sourceRevision,
                final Optional<UpdateIncrementalDiscovery> incremental) {
            this(version, versionText, buildNumber, publishedAt, assets, sourceRevision, incremental, Map.of());
        }

        /**
         * Legacy full-update candidate without incremental discovery evidence.
         *
         * @param version the version
         * @param versionText the version text
         * @param buildNumber the build number
         * @param publishedAt the published at
         * @param assets the assets
         */
        public Candidate(
                final UpdateVersion version,
                final String versionText,
                final OptionalLong buildNumber,
                final Optional<Instant> publishedAt,
                final List<Asset> assets) {
            this(version, versionText, buildNumber, publishedAt, assets, Optional.empty(), Optional.empty());
        }
        /**
         * Creates a candidate whose wire version text equals the canonical numeric version.
         *
         * @param version the version
         * @param buildNumber the build number
         * @param publishedAt the published at
         */
        public Candidate(
                final UpdateVersion version, final OptionalLong buildNumber, final Optional<Instant> publishedAt) {
            this(Objects.requireNonNull(version, "version"), version.toString(), buildNumber, publishedAt, List.of());
        }

        /**
         * Creates a new {@code Candidate} instance.
         *
         * @param version the version
         * @param versionText the version text
         * @param buildNumber the build number
         * @param publishedAt the published at
         */
        public Candidate(
                final UpdateVersion version,
                final String versionText,
                final OptionalLong buildNumber,
                final Optional<Instant> publishedAt) {
            this(version, versionText, buildNumber, publishedAt, List.of());
        }

        /**
         * Creates a new {@code Candidate} instance.
         *
         * @param version the version
         * @param versionText the version text
         * @param buildNumber the build number
         * @param publishedAt the published at
         * @param assets the assets
         * @param sourceRevision the source revision
         * @param incremental the incremental
         * @param releaseNotes the release notes
         */
        public Candidate {
            version = Objects.requireNonNull(version, "version");
            versionText = Objects.requireNonNull(versionText, "versionText");
            if (versionText.isBlank()) {
                throw new IllegalArgumentException("versionText must not be blank");
            }
            buildNumber = Objects.requireNonNull(buildNumber, "buildNumber");
            publishedAt = Objects.requireNonNull(publishedAt, "publishedAt");
            assets = List.copyOf(Objects.requireNonNull(assets, "assets"));
            sourceRevision = Objects.requireNonNull(sourceRevision, "sourceRevision");
            incremental = Objects.requireNonNull(incremental, "incremental");
            releaseNotes = Map.copyOf(Objects.requireNonNull(releaseNotes, "releaseNotes"));
            if (sourceRevision.isPresent() && !sourceRevision.orElseThrow().matches("[0-9a-f]{40}")) {
                throw new IllegalArgumentException("invalid candidate source revision");
            }
            if (incremental.isPresent()) {
                final UpdateIncrementalDiscovery capability = incremental.orElseThrow();
                if (!version.equals(UpdateVersion.parseInstalled(versionText))
                        || !versionText.equals(capability.version())
                        || buildNumber.isEmpty()
                        || buildNumber.getAsLong() != capability.buildNumber()
                        || sourceRevision.isEmpty()
                        || !sourceRevision.orElseThrow().equals(capability.sourceRevision())) {
                    throw new IllegalArgumentException("incremental candidate identity mismatch");
                }
            }
            if (buildNumber.isPresent()) {
                final long value = buildNumber.getAsLong();
                if (value <= 0 || value > MAX_BUILD_NUMBER) {
                    throw new IllegalArgumentException("buildNumber is outside the allowed range");
                }
            }
        }

        /**
         * Picks the matching installer asset for the target installed variant.
         *
         * <p>For 'full', looks for 'windows-installer-full' (or variant 'full'); falls back to legacy
         * 'windows-installer'. For 'thin', looks for 'windows-installer-thin' (or variant 'thin'); falls back
         * to legacy 'windows-installer'.</p>
         *
         * @param targetVariant the target variant
         * @return the pick installer asset
         */
        public Optional<Asset> pickInstallerAsset(final String targetVariant) {
            final String variant =
                    targetVariant == null ? InstalledBuild.VARIANT_FULL : targetVariant.toLowerCase(Locale.ROOT);
            final String targetKind = "thin".equals(variant) ? "windows-installer-thin" : "windows-installer-full";

            // 1. Exact match by kind
            for (final Asset asset : assets) {
                if (targetKind.equalsIgnoreCase(asset.kind())) {
                    return Optional.of(asset);
                }
            }

            // 2. Match by variant and windows platform / installer kind
            for (final Asset asset : assets) {
                if (asset.variant().isPresent()
                        && variant.equalsIgnoreCase(asset.variant().get())) {
                    if (asset.kind().startsWith("windows-installer")
                            || "windows".equalsIgnoreCase(asset.platform().orElse(""))) {
                        return Optional.of(asset);
                    }
                }
            }

            // 3. Fallback to legacy windows-installer
            for (final Asset asset : assets) {
                if ("windows-installer".equalsIgnoreCase(asset.kind())) {
                    return Optional.of(asset);
                }
            }

            return Optional.empty();
        }

        /**
         * Human-readable candidate identity, including the recorded build number when present.
         *
         * @return the identity
         */
        public String identity() {
            return buildNumber.isPresent() ? versionText + " (Build " + buildNumber.getAsLong() + ")" : versionText;
        }
    }
}
