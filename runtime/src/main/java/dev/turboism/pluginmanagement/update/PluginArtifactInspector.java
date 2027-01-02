package dev.turboism.pluginmanagement.update;

import dev.turboism.core.FrameworkBuildInfo;
import dev.turboism.core.descriptor.CubismVersionSidecar;
import dev.turboism.core.descriptor.CubismVersionSidecar.Read;
import dev.turboism.core.descriptor.DescriptorParseException;
import dev.turboism.core.descriptor.PluginDescriptorParser;
import dev.turboism.core.io.Sha256;
import dev.turboism.core.plugin.PluginJarContract;
import dev.turboism.core.version.VersionRange;
import dev.turboism.script.host.PythonInterpreterPreflight;
import dev.turboism.sdk.plugin.PluginDescriptor;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

/**
 * Verifies downloaded plugin JAR and Python ZIP artifacts against signed catalog metadata,
 * embedded descriptors, {@code cubism-versions.json} sidecars, and Python preflight requirements.
 */
public final class PluginArtifactInspector {

    private static final String DESCRIPTOR_ENTRY = "META-INF/turboism/plugin.json";

    private PluginArtifactInspector() {}

    /** Inspection verdict for a downloaded plugin artifact. */
    public enum Outcome {
        /** Artifact matches catalog metadata and host compatibility requirements. */
        VALID,
        /** Artifact is structurally valid but its Cubism sidecar excludes the active host version. */
        CUBISM_SIDECAR_INCOMPATIBLE,
        /** Artifact failed size, hash, descriptor, contract, or interpreter verification. */
        INVALID
    }

    /**
     * Expected catalog metadata for a downloaded plugin artifact.
     *
     * @param pluginId expected plugin identifier
     * @param version expected plugin version
     * @param category expected plugin category
     * @param tags expected plugin tags
     * @param turboismApi expected Turboism API version range
     * @param requiresCubism whether the release declares a Cubism host requirement
     * @param artifactSize expected exact artifact size in bytes
     * @param descriptorSha256 expected lowercase 64-hex SHA-256 of the embedded descriptor
     */
    public record ExpectedArtifact(
            String pluginId,
            String version,
            String category,
            List<String> tags,
            String turboismApi,
            boolean requiresCubism,
            long artifactSize,
            String descriptorSha256) {
        /**
         * Validates required fields.
         *
         * @param pluginId expected plugin identifier
         * @param version expected plugin version
         * @param category expected plugin category
         * @param tags expected plugin tags
         * @param turboismApi expected Turboism API version range
         * @param requiresCubism whether the release declares a Cubism host requirement
         * @param artifactSize expected exact artifact size in bytes
         * @param descriptorSha256 expected lowercase 64-hex SHA-256 of the embedded descriptor
         */
        public ExpectedArtifact {
            Objects.requireNonNull(pluginId, "pluginId");
            Objects.requireNonNull(version, "version");
            Objects.requireNonNull(category, "category");
            tags = List.copyOf(Objects.requireNonNull(tags, "tags"));
            Objects.requireNonNull(turboismApi, "turboismApi");
            Objects.requireNonNull(descriptorSha256, "descriptorSha256");
        }
    }

    /**
     * Verifies pre-inspected Python ZIP metadata against {@code expected}, Cubism sidecar rules,
     * current framework API version, and Python interpreter preflight constraints.
     *
     * @param expected signed catalog artifact expectations
     * @param tempZip downloaded temporary ZIP path
     * @param descriptor parsed plugin descriptor
     * @param actualDescriptorSha256 actual lowercase hex SHA-256 of the embedded descriptor
     * @param cubismSidecar parsed Cubism version sidecar
     * @param requiresPython optional Python version requirement from the ZIP
     * @param activeCubism active host Cubism version, if attached
     * @param home Turboism home directory for Python preflight lookup
     * @return inspection outcome
     */
    public static Outcome verifyValidatedZip(
            final ExpectedArtifact expected,
            final Path tempZip,
            final PluginDescriptor descriptor,
            final String actualDescriptorSha256,
            final Read cubismSidecar,
            final Optional<String> requiresPython,
            final Optional<String> activeCubism,
            final Path home) {
        try {
            if (Files.size(tempZip) != expected.artifactSize()) {
                return Outcome.INVALID;
            }
            if (!matchesDescriptorHash(actualDescriptorSha256, expected.descriptorSha256())) {
                return Outcome.INVALID;
            }
            if (!matchesDescriptor(descriptor, expected)
                    || !VersionRange.parse(descriptor.turboismApi())
                            .contains(FrameworkBuildInfo.current().apiVersion())) {
                return Outcome.INVALID;
            }
            final Outcome sidecarOutcome = checkCubismSidecar(expected.requiresCubism(), cubismSidecar, activeCubism);
            if (sidecarOutcome != Outcome.VALID) {
                return sidecarOutcome;
            }
            if (requiresPython.isPresent()) {
                final PythonInterpreterPreflight.CheckResult pyCheck =
                        PythonInterpreterPreflight.checkRequiresPython(home, requiresPython);
                if (!pyCheck.compatible()) {
                    return Outcome.INVALID;
                }
            }
            return Outcome.VALID;
        } catch (IOException | RuntimeException failure) {
            return Outcome.INVALID;
        }
    }

    /**
     * Verifies pre-inspected JAR metadata against {@code expected} and Cubism sidecar compatibility.
     *
     * @param expected signed catalog artifact expectations
     * @param tempJar downloaded temporary JAR path
     * @param descriptor parsed plugin descriptor
     * @param actualDescriptorSha256 actual lowercase hex SHA-256 of the embedded descriptor
     * @param cubismSidecar parsed Cubism version sidecar
     * @param activeCubism active host Cubism version, if attached
     * @return inspection outcome
     */
    public static Outcome verifyInspectedJar(
            final ExpectedArtifact expected,
            final Path tempJar,
            final PluginDescriptor descriptor,
            final String actualDescriptorSha256,
            final Read cubismSidecar,
            final Optional<String> activeCubism) {
        try {
            if (Files.size(tempJar) != expected.artifactSize()) {
                return Outcome.INVALID;
            }
            if (!matchesDescriptorHash(actualDescriptorSha256, expected.descriptorSha256())) {
                return Outcome.INVALID;
            }
            if (!matchesDescriptor(descriptor, expected)) {
                return Outcome.INVALID;
            }
            return checkCubismSidecar(expected.requiresCubism(), cubismSidecar, activeCubism);
        } catch (IOException | RuntimeException failure) {
            return Outcome.INVALID;
        }
    }

    /**
     * Opens and verifies a downloaded plugin JAR against {@code expected}, {@link PluginJarContract},
     * and {@link CubismVersionSidecar}.
     *
     * @param expected signed catalog artifact expectations
     * @param tempJar downloaded temporary JAR path
     * @param activeCubism active host Cubism version, if attached
     * @return inspection outcome
     */
    public static Outcome inspectDownloadedJar(
            final ExpectedArtifact expected, final Path tempJar, final Optional<String> activeCubism) {
        try {
            if (Files.size(tempJar) != expected.artifactSize()) {
                return Outcome.INVALID;
            }
            try (JarFile jar = new JarFile(tempJar.toFile())) {
                final JarEntry descriptorEntry = jar.getJarEntry(DESCRIPTOR_ENTRY);
                if (descriptorEntry == null || descriptorEntry.isDirectory()) {
                    return Outcome.INVALID;
                }
                final byte[] descriptorBytes;
                try (InputStream stream = jar.getInputStream(descriptorEntry)) {
                    descriptorBytes = stream.readAllBytes();
                }
                final byte[] actualDescHash = Sha256.bytes(descriptorBytes);
                final byte[] expectedDescHash = HexFormat.of().parseHex(expected.descriptorSha256());
                if (!MessageDigest.isEqual(expectedDescHash, actualDescHash)) {
                    return Outcome.INVALID;
                }
                final PluginDescriptor descriptor =
                        new PluginDescriptorParser().parse(new ByteArrayInputStream(descriptorBytes));
                if (!matchesDescriptor(descriptor, expected)) {
                    return Outcome.INVALID;
                }
                try {
                    PluginJarContract.validate(descriptor, entryNames(jar), tempJar.toString());
                } catch (PluginJarContract.PluginJarContractException contractViolation) {
                    return Outcome.INVALID;
                }
                if (expected.requiresCubism()) {
                    if (activeCubism.isEmpty()) {
                        return Outcome.CUBISM_SIDECAR_INCOMPATIBLE;
                    }
                    final Read sidecar = CubismVersionSidecar.read(jar, expected.pluginId());
                    return checkCubismSidecar(true, sidecar, activeCubism);
                }
            }
            return Outcome.VALID;
        } catch (IOException | DescriptorParseException | RuntimeException failure) {
            return Outcome.INVALID;
        }
    }

    private static boolean matchesDescriptorHash(final String actualHex, final String expectedHex) {
        final byte[] actualDescHash = HexFormat.of().parseHex(actualHex);
        final byte[] expectedDescHash = HexFormat.of().parseHex(expectedHex);
        return MessageDigest.isEqual(expectedDescHash, actualDescHash);
    }

    private static boolean matchesDescriptor(final PluginDescriptor descriptor, final ExpectedArtifact expected) {
        return descriptor.id().equals(expected.pluginId())
                && descriptor.version().equals(expected.version())
                && descriptor.category().orElse("").equals(expected.category())
                && descriptor.tags().equals(expected.tags())
                && descriptor.turboismApi().equals(expected.turboismApi())
                && descriptor.environment().requiresCubism() == expected.requiresCubism();
    }

    private static Outcome checkCubismSidecar(
            final boolean requiresCubism, final Read cubismSidecar, final Optional<String> activeCubism) {
        if (!requiresCubism) {
            return Outcome.VALID;
        }
        if (activeCubism.isEmpty()) {
            return Outcome.CUBISM_SIDECAR_INCOMPATIBLE;
        }
        if (cubismSidecar instanceof Read.Malformed) {
            return Outcome.INVALID;
        }
        if (cubismSidecar instanceof Read.Declared declared
                && !declared.declaration().supportedVersions().contains(activeCubism.orElseThrow())) {
            return Outcome.CUBISM_SIDECAR_INCOMPATIBLE;
        }
        return Outcome.VALID;
    }

    private static List<String> entryNames(final JarFile jar) {
        final List<String> names = new ArrayList<>();
        final Enumeration<JarEntry> entries = jar.entries();
        while (entries.hasMoreElements()) {
            final JarEntry entry = entries.nextElement();
            if (!entry.isDirectory()) {
                names.add(entry.getName());
            }
        }
        return names;
    }
}
