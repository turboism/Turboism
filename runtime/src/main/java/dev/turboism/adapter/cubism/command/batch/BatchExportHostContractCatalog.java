package dev.turboism.adapter.cubism.command.batch;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable JSON-driven catalog of Cubism host bytecode contracts for multi-scene batch export.
 *
 * <p>Loaded once from {@code /dev/turboism/adapter/cubism/batch-export-host-contracts.json}.
 * Fails closed to an empty catalog if the resource cannot be parsed so callers and verification
 * tests never hardcode obfuscated Cubism host class/method descriptors in Java source.</p>
 */
public final class BatchExportHostContractCatalog {

    /** Classpath resource path for the bundled batch export host contract JSON catalog. */
    public static final String RESOURCE_PATH = "/dev/turboism/adapter/cubism/batch-export-host-contracts.json";

    private static final String EXPECTED_FORMAT = "turboism.batch-export-host-contracts/v1";
    private static final int EXPECTED_SCHEMA_VERSION = 1;
    private static final BatchExportHostContractCatalog INSTANCE = load();

    private final SceneEnumerationContract sceneEnumeration;
    private final BatchMotionExportContract batchMotionExport;
    private final List<VersionedMediaProfile> profiles;

    private BatchExportHostContractCatalog(
            final SceneEnumerationContract sceneEnumeration,
            final BatchMotionExportContract batchMotionExport,
            final List<VersionedMediaProfile> profiles) {
        this.sceneEnumeration = sceneEnumeration;
        this.batchMotionExport = batchMotionExport;
        this.profiles = List.copyOf(profiles);
    }

    /**
     * Returns the singleton catalog loaded from the bundled JSON resource.
     *
     * @return the loaded catalog, or an empty catalog if loading failed closed
     */
    public static BatchExportHostContractCatalog instance() {
        return INSTANCE;
    }

    /**
     * Returns the scene-enumeration host contract, or empty if the catalog failed closed.
     *
     * @return the scene-enumeration contract when available
     */
    public Optional<SceneEnumerationContract> sceneEnumeration() {
        return Optional.ofNullable(sceneEnumeration);
    }

    /**
     * Returns the batch motion export host contract, or empty if the catalog failed closed.
     *
     * @return the batch motion export contract when available
     */
    public Optional<BatchMotionExportContract> batchMotionExport() {
        return Optional.ofNullable(batchMotionExport);
    }

    /**
     * Returns the version-matched batch media export overload contract, or empty when unsupported.
     *
     * @param cubismVersion Cubism Editor version string in {@code major.minor.patch} format
     * @return the matching batch media export contract when available
     */
    public Optional<BatchMediaExportContract> batchMediaExportForVersion(final String cubismVersion) {
        if (cubismVersion == null || cubismVersion.isBlank()) {
            return Optional.empty();
        }
        final int[] target = parseVersion(cubismVersion);
        if (target == null) {
            return Optional.empty();
        }
        for (final VersionedMediaProfile entry : profiles) {
            if (entry.matches(target)) {
                return Optional.of(entry.contract());
            }
        }
        return Optional.empty();
    }

    /**
     * Externalized scene enumeration method contracts on Cubism animation and scene types.
     *
     * @param animationContentOwner internal JVM name of {@code CAnimationFileContent}
     * @param getSceneDocsMethod method name returning scene documents
     * @param getSceneDocsDescriptor JVM descriptor of {@code getSceneDocs}
     * @param sceneDocumentOwner internal JVM name of {@code CSceneDocument}
     * @param getSceneSourceMethod method name returning the scene source
     * @param getSceneSourceDescriptor JVM descriptor of {@code getSceneSource}
     * @param sceneSourceOwner internal JVM name of {@code CSceneSource}
     * @param isExportMotionFileMethod method name checking the export flag
     * @param isExportMotionFileDescriptor JVM descriptor of {@code isExportMotionFile}
     */
    public record SceneEnumerationContract(
            String animationContentOwner,
            String getSceneDocsMethod,
            String getSceneDocsDescriptor,
            String sceneDocumentOwner,
            String getSceneSourceMethod,
            String getSceneSourceDescriptor,
            String sceneSourceOwner,
            String isExportMotionFileMethod,
            String isExportMotionFileDescriptor) {
        /**
         * Validates that all contract identifiers and descriptors are non-null.
         *
         * @param animationContentOwner internal JVM name of {@code CAnimationFileContent}
         * @param getSceneDocsMethod method name returning scene documents
         * @param getSceneDocsDescriptor JVM descriptor of {@code getSceneDocs}
         * @param sceneDocumentOwner internal JVM name of {@code CSceneDocument}
         * @param getSceneSourceMethod method name returning the scene source
         * @param getSceneSourceDescriptor JVM descriptor of {@code getSceneSource}
         * @param sceneSourceOwner internal JVM name of {@code CSceneSource}
         * @param isExportMotionFileMethod method name checking the export flag
         * @param isExportMotionFileDescriptor JVM descriptor of {@code isExportMotionFile}
         */
        public SceneEnumerationContract {
            Objects.requireNonNull(animationContentOwner, "animationContentOwner");
            Objects.requireNonNull(getSceneDocsMethod, "getSceneDocsMethod");
            Objects.requireNonNull(getSceneDocsDescriptor, "getSceneDocsDescriptor");
            Objects.requireNonNull(sceneDocumentOwner, "sceneDocumentOwner");
            Objects.requireNonNull(getSceneSourceMethod, "getSceneSourceMethod");
            Objects.requireNonNull(getSceneSourceDescriptor, "getSceneSourceDescriptor");
            Objects.requireNonNull(sceneSourceOwner, "sceneSourceOwner");
            Objects.requireNonNull(isExportMotionFileMethod, "isExportMotionFileMethod");
            Objects.requireNonNull(isExportMotionFileDescriptor, "isExportMotionFileDescriptor");
        }
    }

    /**
     * Externalized batch motion export host entry point contract.
     *
     * @param ownerInternalName internal JVM name of the host batch motion exporter class
     * @param entryMethodName entry method name
     * @param entryMethodDescriptor JVM descriptor of the entry method
     */
    public record BatchMotionExportContract(
            String ownerInternalName, String entryMethodName, String entryMethodDescriptor) {
        /**
         * Validates that all contract identifiers and descriptors are non-null.
         *
         * @param ownerInternalName internal JVM name of the host batch motion exporter class
         * @param entryMethodName entry method name
         * @param entryMethodDescriptor JVM descriptor of the entry method
         */
        public BatchMotionExportContract {
            Objects.requireNonNull(ownerInternalName, "ownerInternalName");
            Objects.requireNonNull(entryMethodName, "entryMethodName");
            Objects.requireNonNull(entryMethodDescriptor, "entryMethodDescriptor");
        }
    }

    /**
     * Externalized version-branched batch media export {@code List<CSceneSource>} overload contracts.
     *
     * @param ownerInternalName internal JVM name of the host media export controller
     * @param sceneNameListIndexedMethod indexed scene-name list helper method name
     * @param sceneNameListIndexedDescriptor JVM descriptor of the indexed scene-name list helper
     * @param sceneNameListMethod scene-name list helper method name
     * @param sceneNameListDescriptor JVM descriptor of the scene-name list helper
     * @param batchVideoListMethod batch video export overload method name
     * @param batchVideoListDescriptor JVM descriptor of the batch video export overload
     * @param batchGifListMethod batch animated GIF export overload method name
     * @param batchGifListDescriptor JVM descriptor of the batch animated GIF export overload
     */
    public record BatchMediaExportContract(
            String ownerInternalName,
            String sceneNameListIndexedMethod,
            String sceneNameListIndexedDescriptor,
            String sceneNameListMethod,
            String sceneNameListDescriptor,
            String batchVideoListMethod,
            String batchVideoListDescriptor,
            String batchGifListMethod,
            String batchGifListDescriptor) {
        /**
         * Validates that all contract identifiers and descriptors are non-null.
         *
         * @param ownerInternalName internal JVM name of the host media export controller
         * @param sceneNameListIndexedMethod indexed scene-name list helper method name
         * @param sceneNameListIndexedDescriptor JVM descriptor of the indexed scene-name list helper
         * @param sceneNameListMethod scene-name list helper method name
         * @param sceneNameListDescriptor JVM descriptor of the scene-name list helper
         * @param batchVideoListMethod batch video export overload method name
         * @param batchVideoListDescriptor JVM descriptor of the batch video export overload
         * @param batchGifListMethod batch animated GIF export overload method name
         * @param batchGifListDescriptor JVM descriptor of the batch animated GIF export overload
         */
        public BatchMediaExportContract {
            Objects.requireNonNull(ownerInternalName, "ownerInternalName");
            Objects.requireNonNull(sceneNameListIndexedMethod, "sceneNameListIndexedMethod");
            Objects.requireNonNull(sceneNameListIndexedDescriptor, "sceneNameListIndexedDescriptor");
            Objects.requireNonNull(sceneNameListMethod, "sceneNameListMethod");
            Objects.requireNonNull(sceneNameListDescriptor, "sceneNameListDescriptor");
            Objects.requireNonNull(batchVideoListMethod, "batchVideoListMethod");
            Objects.requireNonNull(batchVideoListDescriptor, "batchVideoListDescriptor");
            Objects.requireNonNull(batchGifListMethod, "batchGifListMethod");
            Objects.requireNonNull(batchGifListDescriptor, "batchGifListDescriptor");
        }
    }

    private record VersionedMediaProfile(int[] minVersion, int[] maxVersion, BatchMediaExportContract contract) {
        boolean matches(final int[] version) {
            return compareVersions(version, minVersion) >= 0 && compareVersions(version, maxVersion) <= 0;
        }

        boolean overlaps(final VersionedMediaProfile other) {
            return compareVersions(minVersion, other.maxVersion) <= 0
                    && compareVersions(other.minVersion, maxVersion) <= 0;
        }
    }

    private static BatchExportHostContractCatalog load() {
        try (InputStream stream = BatchExportHostContractCatalog.class.getResourceAsStream(RESOURCE_PATH)) {
            if (stream == null) {
                return empty();
            }
            return parse(stream);
        } catch (IOException failure) {
            return empty();
        }
    }

    private static BatchExportHostContractCatalog empty() {
        return new BatchExportHostContractCatalog(null, null, List.of());
    }

    /**
     * Parses a batch export host contract catalog stream, failing closed to an empty catalog on error.
     *
     * @param stream JSON input stream containing the batch export host contract catalog
     * @return parsed catalog, or an empty catalog if parsing or validation fails
     */
    public static BatchExportHostContractCatalog parse(final InputStream stream) {
        try {
            final JsonNode root = RuntimeJson.strict().readTree(stream);
            if (!EXPECTED_FORMAT.equals(root.path("format").asText(""))
                    || root.path("schemaVersion").asInt(-1) != EXPECTED_SCHEMA_VERSION) {
                return empty();
            }
            final JsonNode enumNode = root.path("sceneEnumeration");
            final JsonNode motionNode = root.path("batchMotionExport");
            final JsonNode profilesNode = root.path("profiles");
            if (!enumNode.isObject() || !motionNode.isObject() || !profilesNode.isArray() || profilesNode.isEmpty()) {
                return empty();
            }
            final SceneEnumerationContract sceneEnum = new SceneEnumerationContract(
                    requireNonBlankText(enumNode, "animationContentOwner"),
                    requireNonBlankText(enumNode, "getSceneDocsMethod"),
                    requireNonBlankText(enumNode, "getSceneDocsDescriptor"),
                    requireNonBlankText(enumNode, "sceneDocumentOwner"),
                    requireNonBlankText(enumNode, "getSceneSourceMethod"),
                    requireNonBlankText(enumNode, "getSceneSourceDescriptor"),
                    requireNonBlankText(enumNode, "sceneSourceOwner"),
                    requireNonBlankText(enumNode, "isExportMotionFileMethod"),
                    requireNonBlankText(enumNode, "isExportMotionFileDescriptor"));
            final BatchMotionExportContract batchMotion = new BatchMotionExportContract(
                    requireNonBlankText(motionNode, "ownerInternalName"),
                    requireNonBlankText(motionNode, "entryMethodName"),
                    requireNonBlankText(motionNode, "entryMethodDescriptor"));
            final List<VersionedMediaProfile> parsed = new ArrayList<>();
            for (final JsonNode node : profilesNode) {
                final String range = node.path("versions").asText("");
                final int sep = range.indexOf("..");
                if (sep <= 0 || sep + 2 >= range.length()) {
                    return empty();
                }
                final int[] minVersion = parseVersion(range.substring(0, sep));
                final int[] maxVersion = parseVersion(range.substring(sep + 2));
                if (minVersion == null || maxVersion == null || compareVersions(minVersion, maxVersion) > 0) {
                    return empty();
                }
                final JsonNode mediaNode = node.path("batchMediaExport");
                if (!mediaNode.isObject()) {
                    return empty();
                }
                final BatchMediaExportContract mediaContract = new BatchMediaExportContract(
                        requireNonBlankText(mediaNode, "ownerInternalName"),
                        requireNonBlankText(mediaNode, "sceneNameListIndexedMethod"),
                        requireNonBlankText(mediaNode, "sceneNameListIndexedDescriptor"),
                        requireNonBlankText(mediaNode, "sceneNameListMethod"),
                        requireNonBlankText(mediaNode, "sceneNameListDescriptor"),
                        requireNonBlankText(mediaNode, "batchVideoListMethod"),
                        requireNonBlankText(mediaNode, "batchVideoListDescriptor"),
                        requireNonBlankText(mediaNode, "batchGifListMethod"),
                        requireNonBlankText(mediaNode, "batchGifListDescriptor"));
                final VersionedMediaProfile candidate =
                        new VersionedMediaProfile(minVersion, maxVersion, mediaContract);
                for (final VersionedMediaProfile existing : parsed) {
                    if (existing.overlaps(candidate)) {
                        return empty();
                    }
                }
                parsed.add(candidate);
            }
            return new BatchExportHostContractCatalog(sceneEnum, batchMotion, parsed);
        } catch (IOException | IllegalArgumentException failure) {
            return empty();
        }
    }

    private static String requireNonBlankText(final JsonNode node, final String field) {
        final JsonNode child = node.path(field);
        if (!child.isTextual()) {
            throw new IllegalArgumentException("Missing string field: " + field);
        }
        final String text = child.asText("");
        if (text.isBlank()) {
            throw new IllegalArgumentException("Blank string field: " + field);
        }
        return text;
    }

    private static int[] parseVersion(final String raw) {
        final String[] parts = raw.trim().split("\\.");
        if (parts.length != 3) {
            return null;
        }
        final int[] parsed = new int[3];
        for (int i = 0; i < 3; i++) {
            try {
                parsed[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException ignored) {
                return null;
            }
            if (parsed[i] < 0) {
                return null;
            }
        }
        return parsed;
    }

    private static int compareVersions(final int[] left, final int[] right) {
        for (int i = 0; i < 3; i++) {
            if (left[i] != right[i]) {
                return Integer.compare(left[i], right[i]);
            }
        }
        return 0;
    }
}
