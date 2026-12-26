package dev.turboism.runtime.env;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Identifies the JVM that runs the host process for startup diagnostics.
 *
 * <p>Origin comes from host facts, never from the launcher preference: the JDK
 * {@code release} marker decides a GraalVM build and the Cubism application
 * layout decides the bundled runtime. This reader is diagnostic only, so
 * unreadable metadata degrades to the vendor properties instead of failing
 * startup; executable admission keeps its own validated reader.</p>
 */
public record JavaRuntimeIdentity(Origin origin, String label, String version) {

    /** JVM origin reported in front of the version. */
    public enum Origin {
        /** GraalVM distribution identified via release metadata, vendor, or directory name. */
        GRAALVM,
        /** JVM bundled inside a Live2D Cubism Editor installation. */
        CUBISM_BUNDLED,
        /** Any other standard or third-party JVM distribution. */
        OTHER
    }

    static final String VERSION_PROPERTY = "java.version";
    static final String VENDOR_PROPERTY = "java.vendor";
    static final String VM_VENDOR_PROPERTY = "java.vm.vendor";
    static final String HOME_PROPERTY = "java.home";

    private static final String RELEASE_FILE = "release";
    private static final String IMPLEMENTOR_KEY = "IMPLEMENTOR";
    private static final String GRAALVM_VERSION_KEY = "GRAALVM_VERSION";
    private static final long RELEASE_READ_LIMIT_BYTES = 64L * 1024L;

    private static final String GRAALVM_LABEL = "GraalVM";
    private static final String CUBISM_BUNDLED_LABEL = "bundled Java";
    private static final String FALLBACK_LABEL = "Java";
    private static final String GRAALVM_MARKER = "GRAALVM";
    private static final Set<String> BLANK_VENDORS = Set.of("n/a", "na", "none", "unknown", "-");

    /** Host application library that marks the Cubism application directory. */
    private static final String CUBISM_APPLICATION_JAR = "Live2D_Cubism.jar";

    private static final String CUBISM_LIBRARY_DIRECTORY = "lib";

    /**
     * Normalizes label and version strings and validates the JVM origin.
     *
     * @param origin detected JVM origin category
     * @param label display label for the JVM distribution; defaults to {@code "Java"} when blank
     * @param version JVM version string, trimmed (may be empty)
     */
    public JavaRuntimeIdentity {
        origin = Objects.requireNonNull(origin, "origin");
        label = Objects.requireNonNullElse(label, "").trim();
        if (label.isEmpty()) label = FALLBACK_LABEL;
        version = Objects.requireNonNullElse(version, "").trim();
    }

    /** @return the label and version for the startup banner's Java line */
    public String displayName() {
        return version.isEmpty() ? label : label + " " + version;
    }

    /** @return the identity of the JVM running this process */
    public static JavaRuntimeIdentity current() {
        return of(
                System.getProperty(VERSION_PROPERTY, ""),
                System.getProperty(VENDOR_PROPERTY, ""),
                System.getProperty(VM_VENDOR_PROPERTY, ""),
                javaHome());
    }

    /**
     * Resolves an identity from explicit host facts.
     *
     * @param version {@code java.version}
     * @param vendor {@code java.vendor}
     * @param vmHostVendor {@code java.vm.vendor}
     * @param javaHome the {@code java.home} directory, or {@code null} when unreadable
     * @return the resolved identity, never {@code null}
     */
    static JavaRuntimeIdentity of(
            final String version, final String vendor, final String vmHostVendor, final Path javaHome) {
        final Path home = normalizedHome(javaHome);
        final Optional<ReleaseMetadata> release = readRelease(home);
        if (isGraalVm(home, vendor, vmHostVendor, release)) {
            return new JavaRuntimeIdentity(Origin.GRAALVM, GRAALVM_LABEL, version);
        }
        if (isCubismBundled(home)) {
            return new JavaRuntimeIdentity(Origin.CUBISM_BUNDLED, CUBISM_BUNDLED_LABEL, version);
        }
        final String implementor = release.map(ReleaseMetadata::implementor).orElse("");
        return new JavaRuntimeIdentity(Origin.OTHER, vendorLabel(implementor, vmHostVendor, vendor), version);
    }

    private static Path javaHome() {
        final String configured = System.getProperty(HOME_PROPERTY, "");
        if (configured.isBlank()) return null;
        try {
            return Path.of(configured);
        } catch (InvalidPathException invalid) {
            return null;
        }
    }

    private static Path normalizedHome(final Path javaHome) {
        if (javaHome == null) return null;
        try {
            return javaHome.toAbsolutePath().normalize();
        } catch (RuntimeException invalid) {
            return null;
        }
    }

    private static boolean isGraalVm(
            final Path home, final String vendor, final String vmHostVendor, final Optional<ReleaseMetadata> release) {
        if (release.map(ReleaseMetadata::graalVm).orElse(false)) return true;
        if (mentionsGraalVm(vendor) || mentionsGraalVm(vmHostVendor)) return true;
        return home != null
                && home.getFileName() != null
                && mentionsGraalVm(home.getFileName().toString());
    }

    private static boolean mentionsGraalVm(final String value) {
        return value != null && value.trim().toUpperCase(Locale.ROOT).contains(GRAALVM_MARKER);
    }

    private static boolean isCubismBundled(final Path home) {
        final Path application = home == null ? null : home.getParent();
        if (application == null) return false;
        try {
            return Files.isRegularFile(
                    application.resolve(CUBISM_LIBRARY_DIRECTORY).resolve(CUBISM_APPLICATION_JAR));
        } catch (SecurityException unreadable) {
            return false;
        }
    }

    private static String vendorLabel(final String implementor, final String vmHostVendor, final String vendor) {
        for (final String candidate : new String[] {implementor, vmHostVendor, vendor}) {
            if (candidate == null) continue;
            final String normalized = candidate.trim();
            if (normalized.isEmpty() || BLANK_VENDORS.contains(normalized.toLowerCase(Locale.ROOT))) continue;
            return normalized;
        }
        return FALLBACK_LABEL;
    }

    private static Optional<ReleaseMetadata> readRelease(final Path home) {
        if (home == null) return Optional.empty();
        final Path release = home.resolve(RELEASE_FILE);
        try {
            if (!Files.isRegularFile(release) || Files.size(release) > RELEASE_READ_LIMIT_BYTES) {
                return Optional.empty();
            }
            final String metadata = Files.readString(release, StandardCharsets.UTF_8);
            return Optional.of(new ReleaseMetadata(
                    releaseValue(metadata, IMPLEMENTOR_KEY).orElse(""),
                    releaseValue(metadata, GRAALVM_VERSION_KEY).isPresent()));
        } catch (IOException | RuntimeException unreadable) {
            return Optional.empty();
        }
    }

    private static Optional<String> releaseValue(final String metadata, final String key) {
        final String prefix = key + "=";
        return metadata.lines()
                .map(String::trim)
                .filter(line -> line.startsWith(prefix))
                .map(line -> line.substring(prefix.length()).trim())
                .map(JavaRuntimeIdentity::unquoted)
                .findFirst();
    }

    private static String unquoted(final String value) {
        return value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")
                ? value.substring(1, value.length() - 1)
                : value;
    }

    /** Keys of one JDK {@code release} file that decide the reported origin. */
    private record ReleaseMetadata(String implementor, boolean graalVm) {
        private ReleaseMetadata {
            implementor = Objects.requireNonNullElse(implementor, "").trim();
        }
    }
}
