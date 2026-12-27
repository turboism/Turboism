package dev.turboism.distribution;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import dev.turboism.core.archive.ArchiveStructureException;
import dev.turboism.core.archive.StrictZipArchive;
import dev.turboism.core.descriptor.CubismVersionSidecar;
import dev.turboism.core.descriptor.DescriptorParseException;
import dev.turboism.core.descriptor.PluginDescriptorParser;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.io.StrictUtf8;
import dev.turboism.core.plugin.PluginJarContract;
import dev.turboism.runtime.json.RuntimeJson;
import dev.turboism.sdk.plugin.PluginDescriptor;
import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

final class PluginJarInspector {
    private static final String DESCRIPTOR = "META-INF/turboism/plugin.json";
    /** Never-shipped schema-v5 embedded contract artifact directory. */
    private static final String CONTRACT_DIRECTORY = "META-INF/turboism/contracts/";
    /** Rejection code for embedded public-event-contract artifacts (removed machinery). */
    private static final String CONTRACT_ARTIFACTS_REMOVED_CODE = "PLUGIN_CONTRACT_ARTIFACTS_REMOVED";

    private static final StrictZipArchive.Limits LIMITS = new StrictZipArchive.Limits(
            PluginArchiveLimits.RAW_MAX,
            PluginArchiveLimits.ENTRY_MAX,
            PluginArchiveLimits.TOTAL_MAX,
            PluginArchiveLimits.ENTRY_COUNT_MAX,
            PluginArchiveLimits.RATIO_MAX);
    private static final AtomicLong INSPECT_COUNT = new AtomicLong();

    static long inspectCount() {
        return INSPECT_COUNT.get();
    }

    Inspected inspect(final Path path, final String logicalPath) throws Exception {
        return scan(path, logicalPath, true);
    }

    void inspectLibrary(final Path path, final String logicalPath) throws Exception {
        scan(path, logicalPath, false);
    }

    private static Inspected scan(final Path path, final String logicalPath, final boolean main) throws Exception {
        try {
            return strictScan(path, logicalPath, main);
        } catch (ArchiveStructureException exception) {
            if (exception.code().startsWith("ARCHIVE_")) {
                throw ArchivePolicy.problem("ARTIFACT_JAR_INVALID", "Invalid plugin JAR", logicalPath);
            }
            throw ArchivePolicy.problem(exception.code(), exception.getMessage(), exception.problemPath());
        } catch (DistributionValidationException exception) {
            if (exception.code().startsWith("ARCHIVE_")) {
                throw ArchivePolicy.problem("ARTIFACT_JAR_INVALID", "Invalid plugin JAR", logicalPath);
            }
            throw exception;
        }
    }

    private static Inspected strictScan(final Path path, final String logicalPath, final boolean main)
            throws Exception {
        INSPECT_COUNT.incrementAndGet();
        byte[] descriptor = null;
        byte[] sidecarBytes = null;
        boolean sidecarTooLarge = false;
        int descriptors = 0;
        final List<String> content = new ArrayList<>();
        try (StrictZipArchive archive = StrictZipArchive.open(path, LIMITS, PluginPathPolicy.ARCHIVE)) {
            for (StrictZipArchive.Entry entry : archive.entries()) {
                if (entry.directory()) {
                    continue;
                }
                content.add(entry.name());
                if (entry.name().equals(DESCRIPTOR)) {
                    descriptors++;
                    if (main) {
                        descriptor = descriptor(archive, entry);
                    } else {
                        fail("PLUGIN_DESCRIPTOR_COUNT_INVALID", logicalPath);
                    }
                } else if (main && entry.name().startsWith(CONTRACT_DIRECTORY)) {
                    // Embedded public-event-contract artifacts were never shipped and
                    // are not supported: any entry under the contract directory fails
                    // admission outright, before descriptor parsing or content checks.
                    throw ArchivePolicy.problem(
                            CONTRACT_ARTIFACTS_REMOVED_CODE,
                            "Embedded public-event-contract artifacts were never shipped and are not supported;"
                                    + " remove " + entry.name() + " from the plugin JAR",
                            logicalPath + "!/" + entry.name());
                } else if (main && entry.name().equals(CubismVersionSidecar.ENTRY)) {
                    require(
                            !PluginPathPolicy.contamination(entry.name(), false),
                            "PLUGIN_CONTENT_CONTAMINATION",
                            logicalPath + "!/" + entry.name());
                    if (entry.expanded() > CubismVersionSidecar.MAX_SIDECAR_BYTES) {
                        archive.consume(entry, null);
                        sidecarTooLarge = true;
                    } else {
                        final ByteArrayOutputStream sidecarOut = new ByteArrayOutputStream((int) entry.expanded());
                        archive.consume(entry, sidecarOut);
                        sidecarBytes = sidecarOut.toByteArray();
                    }
                } else {
                    inspectContent(archive, entry, logicalPath);
                }
            }
        }
        require(descriptors == (main ? 1 : 0), "PLUGIN_DESCRIPTOR_COUNT_INVALID", logicalPath);
        if (!main) {
            return null;
        }
        final PluginDescriptor parsed = parse(descriptor);
        if (!parsed.eventContracts().isEmpty()) {
            // Fail closed: descriptor-declared event contracts have no binding machinery
            // anymore, so a declaration can never be honoured.
            throw ArchivePolicy.problem(
                    CONTRACT_ARTIFACTS_REMOVED_CODE,
                    "Embedded public-event-contract artifacts were never shipped and are not supported;"
                            + " remove the eventContracts declaration from the plugin descriptor",
                    logicalPath + "!/" + DESCRIPTOR);
        }
        try {
            PluginJarContract.validate(parsed, content, logicalPath);
        } catch (PluginJarContract.PluginJarContractException exception) {
            throw ArchivePolicy.problem(exception.code(), exception.getMessage(), exception.path());
        }
        final CubismVersionSidecar.Read cubismSidecar;
        if (sidecarTooLarge) {
            cubismSidecar =
                    CubismVersionSidecar.read(new byte[CubismVersionSidecar.MAX_SIDECAR_BYTES + 1], parsed.id());
        } else if (sidecarBytes != null) {
            cubismSidecar = CubismVersionSidecar.read(sidecarBytes, parsed.id());
        } else {
            cubismSidecar = new CubismVersionSidecar.Read.Absent();
        }
        return new Inspected(parsed, Sha256.hex(descriptor), cubismSidecar);
    }

    private static void inspectContent(
            final StrictZipArchive archive, final StrictZipArchive.Entry entry, final String logicalPath)
            throws Exception {
        require(
                !PluginPathPolicy.contamination(entry.name(), false),
                "PLUGIN_CONTENT_CONTAMINATION",
                logicalPath + "!/" + entry.name());
        archive.consume(entry, null);
    }

    private static byte[] descriptor(final StrictZipArchive archive, final StrictZipArchive.Entry entry)
            throws Exception {
        require(entry.expanded() <= PluginArchiveLimits.JSON_MAX, "PLUGIN_DESCRIPTOR_TOO_LARGE", DESCRIPTOR);
        final ByteArrayOutputStream output = new ByteArrayOutputStream((int) entry.expanded());
        archive.consume(entry, output);
        final byte[] bytes = output.toByteArray();
        require(!StrictUtf8.hasBom(bytes), "PLUGIN_DESCRIPTOR_BOM", DESCRIPTOR);
        return bytes;
    }

    private static PluginDescriptor parse(final byte[] bytes) throws Exception {
        try {
            final ObjectMapper mapper = RuntimeJson.strict();
            final JsonNode root = mapper.readTree(bytes);
            return new PluginDescriptorParser().parse(root, DESCRIPTOR);
        } catch (DescriptorParseException exception) {
            throw ArchivePolicy.problem(exception.code(), exception.getMessage(), exception.path());
        } catch (Exception exception) {
            throw ArchivePolicy.problem("PLUGIN_META_INVALID_JSON", "Invalid plugin descriptor JSON", DESCRIPTOR);
        }
    }

    private static void require(final boolean valid, final String code, final String path) throws Exception {
        if (!valid) {
            fail(code, path);
        }
    }

    private static void fail(final String code, final String path) throws DistributionValidationException {
        throw ArchivePolicy.problem(code, "Invalid plugin JAR content", path);
    }

    record Inspected(PluginDescriptor descriptor, String descriptorSha256, CubismVersionSidecar.Read cubismSidecar) {
        Inspected(final PluginDescriptor descriptor, final String descriptorSha256) {
            this(descriptor, descriptorSha256, new CubismVersionSidecar.Read.Absent());
        }
    }
}
