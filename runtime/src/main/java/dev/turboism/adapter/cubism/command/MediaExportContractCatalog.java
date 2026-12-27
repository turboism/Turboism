package dev.turboism.adapter.cubism.command;

import com.fasterxml.jackson.databind.JsonNode;
import dev.turboism.runtime.json.RuntimeJson;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable JSON-driven catalog of version-branched Cubism media export contracts.
 *
 * <p>Loaded once from {@code /dev/turboism/adapter/cubism/media-export-contracts.json}. Fails
 * closed to an empty catalog if the resource cannot be parsed so callers never fall back to
 * hardcoded host descriptors or version strings.</p>
 */
final class MediaExportContractCatalog {

    static final String RESOURCE_PATH = "/dev/turboism/adapter/cubism/media-export-contracts.json";
    private static final String EXPECTED_FORMAT = "turboism.media-export-contracts/v1";
    private static final int EXPECTED_SCHEMA_VERSION = 1;
    private static final MediaExportContractCatalog INSTANCE = load();

    private final List<VersionedProfile> profiles;

    private MediaExportContractCatalog(final List<VersionedProfile> profiles) {
        this.profiles = List.copyOf(profiles);
    }

    static MediaExportContractCatalog instance() {
        return INSTANCE;
    }

    Optional<MediaExportProfile> forVersion(final String cubismVersion) {
        if (cubismVersion == null || cubismVersion.isBlank()) {
            return Optional.empty();
        }
        final int[] target = parseVersion(cubismVersion);
        if (target == null) {
            return Optional.empty();
        }
        for (final VersionedProfile entry : profiles) {
            if (entry.matches(target)) {
                return Optional.of(entry.profile());
            }
        }
        return Optional.empty();
    }

    record RenderContextContract(boolean hasExtraBooleanArg) {}

    record GifExportContract(
            int parameterCount,
            boolean hasExtraBooleanArg,
            int appCtrlArgIndex,
            int sceneDocArgIndex,
            int startFrameArgIndex,
            int endFrameArgIndex,
            int canvasArgIndex,
            int widthArgIndex,
            int heightArgIndex,
            int roundedFpsArgIndex,
            int outputFileArgIndex,
            int loopCountArgIndex,
            int qualityArgIndex,
            List<Integer> falseFlagArgIndices,
            int transparentBackgroundArgIndex,
            int transparentBackgroundLocalSlot,
            int fpsArgIndex,
            int progressMonitorArgIndex,
            int progressMonitorLocalSlot,
            int firstListArgIndex,
            int secondListArgIndex) {

        GifExportContract {
            if (parameterCount <= 0) {
                throw new IllegalArgumentException("parameterCount must be positive: " + parameterCount);
            }
            falseFlagArgIndices = List.copyOf(Objects.requireNonNull(falseFlagArgIndices, "falseFlagArgIndices"));
            final boolean[] occupied = new boolean[parameterCount];
            claimSlot(occupied, appCtrlArgIndex, "appCtrlArgIndex");
            claimSlot(occupied, sceneDocArgIndex, "sceneDocArgIndex");
            claimSlot(occupied, startFrameArgIndex, "startFrameArgIndex");
            claimSlot(occupied, endFrameArgIndex, "endFrameArgIndex");
            claimSlot(occupied, canvasArgIndex, "canvasArgIndex");
            claimSlot(occupied, widthArgIndex, "widthArgIndex");
            claimSlot(occupied, heightArgIndex, "heightArgIndex");
            claimSlot(occupied, roundedFpsArgIndex, "roundedFpsArgIndex");
            claimSlot(occupied, outputFileArgIndex, "outputFileArgIndex");
            claimSlot(occupied, loopCountArgIndex, "loopCountArgIndex");
            claimSlot(occupied, qualityArgIndex, "qualityArgIndex");
            for (final Integer falseFlagIndex : falseFlagArgIndices) {
                if (falseFlagIndex == null) {
                    throw new IllegalArgumentException("Null entry in falseFlagArgIndices");
                }
                claimSlot(occupied, falseFlagIndex, "falseFlagArgIndices");
            }
            claimSlot(occupied, transparentBackgroundArgIndex, "transparentBackgroundArgIndex");
            claimSlot(occupied, fpsArgIndex, "fpsArgIndex");
            claimSlot(occupied, progressMonitorArgIndex, "progressMonitorArgIndex");
            claimSlot(occupied, firstListArgIndex, "firstListArgIndex");
            claimSlot(occupied, secondListArgIndex, "secondListArgIndex");
            for (int i = 0; i < occupied.length; i++) {
                if (!occupied[i]) {
                    throw new IllegalArgumentException("Unassigned GIF arg index: " + i);
                }
            }
            if (transparentBackgroundLocalSlot < 0 || progressMonitorLocalSlot < 0) {
                throw new IllegalArgumentException("Local slots must be non-negative");
            }
            if (transparentBackgroundLocalSlot == progressMonitorLocalSlot) {
                throw new IllegalArgumentException("Overlapping GIF local slots: " + transparentBackgroundLocalSlot);
            }
        }

        private static void claimSlot(final boolean[] occupied, final int index, final String field) {
            if (index < 0 || index >= occupied.length) {
                throw new IllegalArgumentException("GIF arg index out of bounds for " + field + ": " + index
                        + " (parameterCount=" + occupied.length + ")");
            }
            if (occupied[index]) {
                throw new IllegalArgumentException("Overlapping GIF arg index for " + field + ": " + index);
            }
            occupied[index] = true;
        }
    }

    record MediaExportProfile(RenderContextContract renderContext, GifExportContract gifExport) {
        MediaExportProfile {
            Objects.requireNonNull(renderContext, "renderContext");
            Objects.requireNonNull(gifExport, "gifExport");
        }
    }

    private record VersionedProfile(int[] minVersion, int[] maxVersion, MediaExportProfile profile) {
        boolean matches(final int[] version) {
            return compareVersions(version, minVersion) >= 0 && compareVersions(version, maxVersion) <= 0;
        }

        boolean overlaps(final VersionedProfile other) {
            return compareVersions(minVersion, other.maxVersion) <= 0
                    && compareVersions(other.minVersion, maxVersion) <= 0;
        }
    }

    private static MediaExportContractCatalog load() {
        try (InputStream stream = MediaExportContractCatalog.class.getResourceAsStream(RESOURCE_PATH)) {
            if (stream == null) {
                return new MediaExportContractCatalog(List.of());
            }
            return parse(stream);
        } catch (IOException failure) {
            return new MediaExportContractCatalog(List.of());
        }
    }

    static MediaExportContractCatalog parse(final InputStream stream) {
        try {
            final JsonNode root = RuntimeJson.strict().readTree(stream);
            if (!EXPECTED_FORMAT.equals(root.path("format").asText(""))
                    || root.path("schemaVersion").asInt(-1) != EXPECTED_SCHEMA_VERSION) {
                return new MediaExportContractCatalog(List.of());
            }
            final JsonNode profilesNode = root.path("profiles");
            if (!profilesNode.isArray() || profilesNode.isEmpty()) {
                return new MediaExportContractCatalog(List.of());
            }
            final List<VersionedProfile> parsed = new ArrayList<>();
            for (final JsonNode node : profilesNode) {
                final String range = node.path("versions").asText("");
                final int sep = range.indexOf("..");
                if (sep <= 0 || sep + 2 >= range.length()) {
                    return new MediaExportContractCatalog(List.of());
                }
                final int[] minVersion = parseVersion(range.substring(0, sep));
                final int[] maxVersion = parseVersion(range.substring(sep + 2));
                if (minVersion == null || maxVersion == null || compareVersions(minVersion, maxVersion) > 0) {
                    return new MediaExportContractCatalog(List.of());
                }
                final JsonNode renderCtx = node.path("renderContext");
                final JsonNode gifExport = node.path("gifExport");
                if (!renderCtx.isObject() || !gifExport.isObject()) {
                    return new MediaExportContractCatalog(List.of());
                }
                final RenderContextContract renderContextContract =
                        new RenderContextContract(requireBoolean(renderCtx, "hasExtraBooleanArg"));
                final GifExportContract gifExportContract = new GifExportContract(
                        requireInt(gifExport, "parameterCount"),
                        requireBoolean(gifExport, "hasExtraBooleanArg"),
                        requireInt(gifExport, "appCtrlArgIndex"),
                        requireInt(gifExport, "sceneDocArgIndex"),
                        requireInt(gifExport, "startFrameArgIndex"),
                        requireInt(gifExport, "endFrameArgIndex"),
                        requireInt(gifExport, "canvasArgIndex"),
                        requireInt(gifExport, "widthArgIndex"),
                        requireInt(gifExport, "heightArgIndex"),
                        requireInt(gifExport, "roundedFpsArgIndex"),
                        requireInt(gifExport, "outputFileArgIndex"),
                        requireInt(gifExport, "loopCountArgIndex"),
                        requireInt(gifExport, "qualityArgIndex"),
                        requireIntList(gifExport, "falseFlagArgIndices"),
                        requireInt(gifExport, "transparentBackgroundArgIndex"),
                        requireInt(gifExport, "transparentBackgroundLocalSlot"),
                        requireInt(gifExport, "fpsArgIndex"),
                        requireInt(gifExport, "progressMonitorArgIndex"),
                        requireInt(gifExport, "progressMonitorLocalSlot"),
                        requireInt(gifExport, "firstListArgIndex"),
                        requireInt(gifExport, "secondListArgIndex"));
                final VersionedProfile candidate = new VersionedProfile(
                        minVersion, maxVersion, new MediaExportProfile(renderContextContract, gifExportContract));
                for (final VersionedProfile existing : parsed) {
                    if (existing.overlaps(candidate)) {
                        return new MediaExportContractCatalog(List.of());
                    }
                }
                parsed.add(candidate);
            }
            return new MediaExportContractCatalog(parsed);
        } catch (IOException | IllegalArgumentException failure) {
            return new MediaExportContractCatalog(List.of());
        }
    }

    private static List<Integer> requireIntList(final JsonNode node, final String field) {
        final JsonNode child = node.get(field);
        if (child == null || !child.isArray()) {
            throw new IllegalArgumentException("Missing int array field: " + field);
        }
        final List<Integer> values = new ArrayList<>(child.size());
        for (final JsonNode element : child) {
            if (!element.isInt()) {
                throw new IllegalArgumentException("Non-int element in array field: " + field);
            }
            values.add(element.asInt());
        }
        return values;
    }

    private static boolean requireBoolean(final JsonNode node, final String field) {
        final JsonNode child = node.get(field);
        if (child == null || !child.isBoolean()) {
            throw new IllegalArgumentException("Missing boolean field: " + field);
        }
        return child.asBoolean();
    }

    private static int requireInt(final JsonNode node, final String field) {
        final JsonNode child = node.get(field);
        if (child == null || !child.isInt()) {
            throw new IllegalArgumentException("Missing int field: " + field);
        }
        return child.asInt();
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
            final int cmp = Integer.compare(left[i], right[i]);
            if (cmp != 0) {
                return cmp;
            }
        }
        return 0;
    }
}
