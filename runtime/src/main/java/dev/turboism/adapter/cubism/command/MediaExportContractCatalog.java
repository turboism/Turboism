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
            int startFrameArgIndex,
            int endFrameArgIndex,
            int widthArgIndex,
            int heightArgIndex,
            int transparentBackgroundArgIndex,
            int transparentBackgroundLocalSlot,
            int progressMonitorArgIndex,
            int progressMonitorLocalSlot) {}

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
    }

    private static MediaExportContractCatalog load() {
        try (InputStream stream = MediaExportContractCatalog.class.getResourceAsStream(RESOURCE_PATH)) {
            if (stream == null) {
                return new MediaExportContractCatalog(List.of());
            }
            final JsonNode root = RuntimeJson.strict().readTree(stream);
            if (!EXPECTED_FORMAT.equals(root.path("format").asText(""))
                    || root.path("schemaVersion").asInt(-1) != EXPECTED_SCHEMA_VERSION) {
                return new MediaExportContractCatalog(List.of());
            }
            final JsonNode profilesNode = root.path("profiles");
            if (!profilesNode.isArray()) {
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
                        requireInt(gifExport, "startFrameArgIndex"),
                        requireInt(gifExport, "endFrameArgIndex"),
                        requireInt(gifExport, "widthArgIndex"),
                        requireInt(gifExport, "heightArgIndex"),
                        requireInt(gifExport, "transparentBackgroundArgIndex"),
                        requireInt(gifExport, "transparentBackgroundLocalSlot"),
                        requireInt(gifExport, "progressMonitorArgIndex"),
                        requireInt(gifExport, "progressMonitorLocalSlot"));
                parsed.add(new VersionedProfile(
                        minVersion, maxVersion, new MediaExportProfile(renderContextContract, gifExportContract)));
            }
            return new MediaExportContractCatalog(parsed);
        } catch (IOException | IllegalArgumentException failure) {
            return new MediaExportContractCatalog(List.of());
        }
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
