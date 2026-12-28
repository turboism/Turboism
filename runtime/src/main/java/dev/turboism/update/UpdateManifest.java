package dev.turboism.update;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import dev.turboism.core.io.StrictUtf8;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.runtime.json.RuntimeJsonFields;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Deterministic immutable release manifest describing framework-owned files.
 *
 * <p>Enforces strict JSON schema, bounds, field types, and provides project-specific deterministic serialization (not RFC 8785/JCS).</p>
 *
 * @param schemaVersion the schema version
 * @param keyId the key id
 * @param version the version
 * @param channel the channel
 * @param buildNumber the build number
 * @param sourceRevision the source revision
 * @param minimumUpdaterVersion the minimum updater version
 * @param targetPlatform the target platform
 * @param entries the entries
 */
public record UpdateManifest(
        int schemaVersion,
        String keyId,
        String version,
        String channel,
        long buildNumber,
        String sourceRevision,
        String minimumUpdaterVersion,
        String targetPlatform,
        List<UpdateManifestEntry> entries) {

    /** Current schema version. */
    public static final int CURRENT_SCHEMA_VERSION = 1;
    /** Max manifest bytes. */
    public static final int MAX_MANIFEST_BYTES = 1024 * 1024; // 1 MiB
    /** Max entries. */
    public static final int MAX_ENTRIES = 512;
    /** Max file bytes. */
    public static final long MAX_FILE_BYTES = 512L * 1024 * 1024; // 512 MiB per entry

    private static final Pattern KEY_ID_PATTERN = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");
    private static final Pattern CHANNEL_PATTERN = Pattern.compile("stable|beta|nightly");
    private static final Pattern SOURCE_REVISION_PATTERN = Pattern.compile("[0-9a-f]{40}");
    private static final Pattern TARGET_PLATFORM_PATTERN = Pattern.compile("windows-x64|all");

    private static final ObjectMapper STRICT_MAPPER = RuntimeJson.strict();

    /**
     * Creates a new {@code UpdateManifest} instance.
     *
     * @param schemaVersion the schema version
     * @param keyId the key id
     * @param version the version
     * @param channel the channel
     * @param buildNumber the build number
     * @param sourceRevision the source revision
     * @param minimumUpdaterVersion the minimum updater version
     * @param targetPlatform the target platform
     * @param entries the entries
     */
    public UpdateManifest {
        if (schemaVersion != CURRENT_SCHEMA_VERSION) {
            throw new IllegalArgumentException("unsupported schemaVersion: " + schemaVersion);
        }
        Objects.requireNonNull(keyId, "keyId");
        if (keyId.length() > 64 || !KEY_ID_PATTERN.matcher(keyId).matches()) {
            throw new IllegalArgumentException("invalid keyId: " + keyId);
        }
        Objects.requireNonNull(version, "version");
        if (version.length() > 128 || !validReleaseVersion(version, channel)) {
            throw new IllegalArgumentException("invalid version: " + version);
        }
        Objects.requireNonNull(channel, "channel");
        if (!CHANNEL_PATTERN.matcher(channel).matches()) {
            throw new IllegalArgumentException("invalid channel: " + channel);
        }
        if (buildNumber <= 0 || buildNumber > UpdateDiscovery.MAX_BUILD_NUMBER) {
            throw new IllegalArgumentException("buildNumber must be positive");
        }
        Objects.requireNonNull(sourceRevision, "sourceRevision");
        if (!SOURCE_REVISION_PATTERN.matcher(sourceRevision).matches()) {
            throw new IllegalArgumentException("sourceRevision must be a 40-character lowercase hex commit hash");
        }
        Objects.requireNonNull(minimumUpdaterVersion, "minimumUpdaterVersion");
        // Verify minimumUpdaterVersion is semantically parseable by UpdateVersion
        try {
            if (minimumUpdaterVersion.length() > 128
                    || !minimumUpdaterVersion.matches("[0-9]+\\.[0-9]+\\.[0-9]+(?:[-+][0-9A-Za-z.-]+)?"))
                throw new IllegalArgumentException("version too long");
            UpdateVersion.parseInstalled(minimumUpdaterVersion);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(
                    "minimumUpdaterVersion must be parseable version: " + minimumUpdaterVersion, e);
        }

        Objects.requireNonNull(targetPlatform, "targetPlatform");
        if (!TARGET_PLATFORM_PATTERN.matcher(targetPlatform).matches()) {
            throw new IllegalArgumentException("unsupported targetPlatform: " + targetPlatform);
        }
        Objects.requireNonNull(entries, "entries");
        if (entries.isEmpty() || entries.size() > MAX_ENTRIES) {
            throw new IllegalArgumentException("entries count must be between 1 and " + MAX_ENTRIES);
        }
        final Set<String> seen = new HashSet<>();
        for (final UpdateManifestEntry entry : entries) {
            Objects.requireNonNull(entry, "manifest entry");
            if (!seen.add(entry.relativePath().toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("duplicate case-folded manifest path: " + entry.relativePath());
            }
        }
        entries = entries.stream()
                .sorted(Comparator.comparing(UpdateManifestEntry::relativePath))
                .toList();
    }

    /**
     * Project deterministic UTF-8 JSON: alphabetic keys, path-sorted entries, no whitespace,
     * decimal Java integers, Jackson string escaping. This is not RFC 8785/JCS.
     * Signatures always cover the exact published bytes, including noncanonical input.
     *
     * <p>Entries carry no {@code contentId}: it was always {@code "sha256:"} plus the entry digest,
     * so the manifest records the digest once. Readers still accept a published manifest that
     * carries the derived field.</p>
     *
     * @return the canonical bytes representation
     */
    public byte[] toCanonicalBytes() {
        final ObjectNode root = STRICT_MAPPER.createObjectNode();
        root.put("buildNumber", buildNumber);
        root.put("channel", channel);
        final ArrayNode array = root.putArray("entries");
        for (final UpdateManifestEntry entry : entries) {
            final ObjectNode item = array.addObject();
            item.put("bytes", entry.bytes());
            item.put("relativePath", entry.relativePath());
            item.put("sha256", entry.sha256());
        }
        root.put("keyId", keyId);
        root.put("minimumUpdaterVersion", minimumUpdaterVersion);
        root.put("schemaVersion", schemaVersion);
        root.put("sourceRevision", sourceRevision);
        root.put("targetPlatform", targetPlatform);
        root.put("version", version);
        try {
            final byte[] result = STRICT_MAPPER.writeValueAsBytes(root);
            if (result.length > MAX_MANIFEST_BYTES) throw new IllegalStateException("serialized manifest too large");
            return result;
        } catch (IOException impossible) {
            throw new IllegalStateException("Cannot serialize manifest", impossible);
        }
    }

    // Same release forms admitted by UpdateDiscoveryParser; numeric components use UpdateVersion.
    static boolean validReleaseVersion(final String version, final String channel) {
        if (version == null || channel == null) return false;
        try {
            final UpdateVersion core = UpdateVersion.parseInstalled(version);
            final String suffix = version.substring(core.toString().length());
            return switch (channel) {
                case "stable" -> suffix.isEmpty();
                case "beta" -> suffix.isEmpty() || suffix.matches("-(alpha|beta|rc)\\.(0|[1-9][0-9]*)");
                case "nightly" -> suffix.isEmpty() || suffix.matches("-0\\.nightly\\.[1-9][0-9]*");
                default -> false;
            };
        } catch (IllegalArgumentException invalid) {
            return false;
        }
    }

    static void requireFields(final ObjectNode node, final Set<String> fields) throws IOException {
        requireFields(node, fields, Set.of(), "JSON object");
    }

    /**
     * Enforces a closed field set with an explicit optional subset. An optional field may be absent,
     * but it must never be an unknown one: a manifest is signed, so a reader must not guess.
     */
    static void requireFields(
            final ObjectNode node, final Set<String> required, final Set<String> optional, final String label)
            throws IOException {
        for (final String field : required) {
            if (!node.has(field)) throw new IOException("missing " + label + " field: " + field);
        }
        for (final var names = node.fieldNames(); names.hasNext(); ) {
            final String field = names.next();
            if (!required.contains(field) && !optional.contains(field)) {
                throw new IOException("unknown " + label + " field: " + field);
            }
        }
    }

    static String strictUtf8(final byte[] bytes) throws IOException {
        return StrictUtf8.decodeStrict(bytes);
    }

    /**
     * Parses a manifest from UTF-8 JSON bytes with strict duplicate and field checking.
     *
     * @param jsonBytes the json bytes
     * @return the resulting update manifest
     * @throws IOException if an error occurs
     */
    public static UpdateManifest parse(final byte[] jsonBytes) throws IOException {
        Objects.requireNonNull(jsonBytes, "jsonBytes");
        if (jsonBytes.length == 0 || jsonBytes.length > MAX_MANIFEST_BYTES) {
            throw new IOException("manifest size outside bounds: " + jsonBytes.length + " bytes");
        }
        final JsonNode tree = STRICT_MAPPER.readTree(strictUtf8(jsonBytes));
        if (!(tree instanceof ObjectNode root)) {
            throw new IOException("manifest JSON root is not an object");
        }

        requireFields(
                root,
                Set.of(
                        "schemaVersion",
                        "keyId",
                        "version",
                        "channel",
                        "buildNumber",
                        "sourceRevision",
                        "minimumUpdaterVersion",
                        "targetPlatform",
                        "entries"));
        try {
            final int schemaVersion = requireInt(root, "schemaVersion");
            final String keyId = requireString(root, "keyId");
            final String version = requireString(root, "version");
            final String channel = requireString(root, "channel");
            final long buildNumber = requireLong(root, "buildNumber");
            final String sourceRevision = requireString(root, "sourceRevision");
            final String minimumUpdaterVersion = requireString(root, "minimumUpdaterVersion");
            final String targetPlatform = requireString(root, "targetPlatform");

            final JsonNode entriesNode = root.get("entries");
            if (!(entriesNode instanceof ArrayNode entriesArray)) {
                throw new IOException("manifest entries field is not an array");
            }
            if (entriesArray.size() > MAX_ENTRIES) {
                throw new IOException("too many manifest entries: " + entriesArray.size());
            }

            final List<UpdateManifestEntry> entries = new ArrayList<>(entriesArray.size());
            for (int i = 0; i < entriesArray.size(); i++) {
                final JsonNode item = entriesArray.get(i);
                if (!(item instanceof ObjectNode entryObject)) {
                    throw new IOException("manifest entry at index " + i + " is not an object");
                }
                requireFields(
                        entryObject, Set.of("relativePath", "bytes", "sha256"), Set.of("contentId"), "manifest entry");
                final String relativePath = requireString(entryObject, "relativePath");
                final long bytes = requireLong(entryObject, "bytes");
                final String sha256 = requireString(entryObject, "sha256");
                // contentId is derived from sha256, so an already-published value is checked for
                // agreement and then dropped instead of being stored a second time.
                if (entryObject.has("contentId")
                        && !("sha256:" + sha256).equals(requireString(entryObject, "contentId"))) {
                    throw new IOException("manifest contentId disagrees with the entry digest: " + relativePath);
                }
                entries.add(new UpdateManifestEntry(relativePath, bytes, sha256));
            }

            return new UpdateManifest(
                    schemaVersion,
                    keyId,
                    version,
                    channel,
                    buildNumber,
                    sourceRevision,
                    minimumUpdaterVersion,
                    targetPlatform,
                    entries);
        } catch (IllegalArgumentException e) {
            throw new IOException("malformed manifest structure: " + e.getMessage(), e);
        }
    }

    private static String requireString(final ObjectNode node, final String field) throws IOException {
        return RuntimeJsonFields.requireString(node, field, msg -> new IOException("manifest " + msg));
    }

    private static int requireInt(final ObjectNode node, final String field) throws IOException {
        return RuntimeJsonFields.requireInt(node, field, msg -> new IOException("manifest " + msg));
    }

    private static long requireLong(final ObjectNode node, final String field) throws IOException {
        return RuntimeJsonFields.requireLong(node, field, msg -> new IOException("manifest " + msg));
    }
}
