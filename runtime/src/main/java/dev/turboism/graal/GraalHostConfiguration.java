package dev.turboism.graal;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;

/** Process-only configuration for the optional Graal execution host. */
public record GraalHostConfiguration(
        boolean enabled,
        String javaBinary,
        String classpath,
        String mainClass,
        long startupTimeoutMillis,
        Source source) {

    /** Authoritative origin of the Java executable selected for GraalJS. */
    public enum Source {
        DISABLED,
        MANAGED,
        LEGACY_PACKAGED,
        EXTERNAL,
        EXPLICIT
    }

    /** Compatibility constructor retained for focused manager tests. */
    public GraalHostConfiguration(
            final boolean enabled,
            final String javaBinary,
            final String classpath,
            final String mainClass,
            final long startupTimeoutMillis) {
        this(
                enabled,
                javaBinary,
                classpath,
                mainClass,
                startupTimeoutMillis,
                enabled ? Source.EXPLICIT : Source.DISABLED);
    }

    public static final String DEFAULT_MAIN_CLASS = "dev.turboism.graalhost.GraalHostMain";

    private static final long DEFAULT_STARTUP_TIMEOUT_MILLIS = 10_000L;
    private static final long MAX_STARTUP_TIMEOUT_MILLIS = 60_000L;
    private static final long MAX_RELEASE_FILE_BYTES = 64 * 1024L;

    private static final String PROP_ENABLED = "turboism.graal.enabled";
    private static final String PROP_JAVA = "turboism.graal.java";
    private static final String PROP_CLASSPATH = "turboism.graal.classpath";
    private static final String PROP_MAIN_CLASS = "turboism.graal.mainClass";
    private static final String PROP_STARTUP_TIMEOUT_MILLIS = "turboism.graal.startupTimeoutMillis";

    private static final String ENV_TURBOISM_GRAALVM_HOME = "TURBOISM_GRAALVM_HOME";
    private static final String ENV_GRAALVM_HOME = "GRAALVM_HOME";
    private static final String ENV_TURBOISM_GRAAL_CLASSPATH = "TURBOISM_GRAAL_CLASSPATH";

    private static final String LEGACY_GRAALVM_DIR = "graalvm";
    private static final String GRAAL_DIR = "graal";
    private static final String LIB_DIR = "lib";
    private static final String BIN_DIR = "bin";
    private static final String RELEASE_FILE_NAME = "release";
    private static final String RELEASE_IMPLEMENTOR = "GraalVM Community";
    private static final String RELEASE_KEY_IMPLEMENTOR = "IMPLEMENTOR";
    private static final String RELEASE_KEY_GRAALVM_VERSION = "GRAALVM_VERSION";
    private static final String RELEASE_KEY_JAVA_VERSION = "JAVA_VERSION";
    private static final String JAVA_EXE_WINDOWS = "java.exe";
    private static final String JAVA_EXE_POSIX = "java";

    public GraalHostConfiguration {
        javaBinary = Objects.requireNonNullElse(javaBinary, "").trim();
        classpath = Objects.requireNonNullElse(classpath, "").trim();
        mainClass = Objects.requireNonNullElse(mainClass, DEFAULT_MAIN_CLASS).trim();
        source = Objects.requireNonNull(source, "source");
        if (enabled && source == Source.DISABLED) {
            throw new IllegalArgumentException("Enabled Graal host requires an enabled source");
        }
        if (!enabled && source != Source.DISABLED) {
            throw new IllegalArgumentException("Disabled Graal host requires the disabled source");
        }
        if (enabled && javaBinary.isEmpty()) {
            throw new IllegalArgumentException("Enabled Graal host requires a Java binary");
        }
        if (enabled && classpath.isEmpty()) {
            throw new IllegalArgumentException("Enabled Graal host requires a classpath");
        }
        if (mainClass.isEmpty()) {
            throw new IllegalArgumentException("Graal host main class must not be blank");
        }
        if (startupTimeoutMillis <= 0L || startupTimeoutMillis > MAX_STARTUP_TIMEOUT_MILLIS) {
            throw new IllegalArgumentException(
                    "Graal host startup timeout must be in (0, " + MAX_STARTUP_TIMEOUT_MILLIS + "]");
        }
    }

    /**
     * Resolves an opt-in host without changing Cubism's JVM. Explicit system properties win,
     * then the Turboism-managed runtime, legacy packaged runtime, and external
     * TURBOISM_GRAALVM_HOME/GRAALVM_HOME are considered. The default classpath expects
     * packaged host libraries under {@code <turboism.home>/graal/lib/*}.
     */
    public static GraalHostConfiguration resolve(final Path turboismHome) {
        final Path home = Objects.requireNonNull(turboismHome, "turboismHome")
                .toAbsolutePath()
                .normalize();
        final boolean explicitlyDisabled =
                "false".equalsIgnoreCase(System.getProperty(PROP_ENABLED, "true"));
        if (explicitlyDisabled) {
            return disabled();
        }

        final String explicitJava = System.getProperty(PROP_JAVA, "").trim();
        final String externalGraalHome =
                firstNonBlank(System.getenv(ENV_TURBOISM_GRAALVM_HOME), System.getenv(ENV_GRAALVM_HOME));
        final Selection selection;
        if (!explicitJava.isBlank()) {
            selection = validatedExplicitJava(explicitJava)
                    .map(java -> new Selection(java, Source.EXPLICIT))
                    .orElse(null);
        } else {
            selection = managedJava(home)
                    .map(java -> new Selection(java, Source.MANAGED))
                    .or(() -> javaFromHome(home.resolve(LEGACY_GRAALVM_DIR).toString())
                            .map(java -> new Selection(java, Source.LEGACY_PACKAGED)))
                    .or(() -> javaFromHome(externalGraalHome).map(java -> new Selection(java, Source.EXTERNAL)))
                    .orElse(null);
        }
        if (selection == null) {
            return disabled();
        }
        final String javaBinary = selection.javaBinary();

        final String explicitClasspath = firstNonBlank(
                System.getProperty(PROP_CLASSPATH, ""), System.getenv(ENV_TURBOISM_GRAAL_CLASSPATH));
        final String classpath = explicitClasspath.isBlank()
                ? home.resolve(GRAAL_DIR).resolve(LIB_DIR).toString() + File.separator + "*"
                : explicitClasspath;
        final String mainClass = System.getProperty(PROP_MAIN_CLASS, DEFAULT_MAIN_CLASS);
        final long timeout = Long.getLong(PROP_STARTUP_TIMEOUT_MILLIS, DEFAULT_STARTUP_TIMEOUT_MILLIS);
        return new GraalHostConfiguration(true, javaBinary, classpath, mainClass, timeout, selection.source());
    }

    /** @return a configuration that keeps the external Graal host disabled */
    public static GraalHostConfiguration disabled() {
        return new GraalHostConfiguration(
                false, "", "", DEFAULT_MAIN_CLASS, DEFAULT_STARTUP_TIMEOUT_MILLIS, Source.DISABLED);
    }

    private static Optional<String> managedJava(final Path turboismHome) {
        final String executable = javaExecutableName();
        return ManagedGraalRuntimeService.managedJavaExecutableIfReady(turboismHome, BIN_DIR + "/" + executable)
                .map(Path::toString);
    }

    private static Optional<String> validatedExplicitJava(final String rawJava) {
        if (rawJava == null || rawJava.isBlank()) return Optional.empty();
        try {
            final Path candidate = Path.of(rawJava).toAbsolutePath().normalize();
            final Path bin = candidate.getParent();
            final Path home = bin == null ? null : bin.getParent();
            return home == null
                    ? Optional.empty()
                    : javaFromHome(home.toString())
                            .filter(validated -> Path.of(validated).equals(candidate));
        } catch (RuntimeException invalid) {
            return Optional.empty();
        }
    }

    private static Optional<String> javaFromHome(final String rawHome) {
        if (rawHome == null || rawHome.isBlank()) {
            return Optional.empty();
        }
        final Path home = Path.of(rawHome).toAbsolutePath().normalize();
        final Path candidate = home.resolve(BIN_DIR).resolve(javaExecutableName());
        if (Files.isSymbolicLink(candidate) || !Files.isRegularFile(candidate, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        final Path release = home.resolve(RELEASE_FILE_NAME);
        if (Files.isSymbolicLink(release) || !Files.isRegularFile(release, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.empty();
        }
        try {
            if (Files.size(release) > MAX_RELEASE_FILE_BYTES) return Optional.empty();
            final String metadata = Files.readString(release, StandardCharsets.UTF_8);
            return exactReleaseValue(metadata, RELEASE_KEY_IMPLEMENTOR)
                                    .orElse("")
                                    .equals(RELEASE_IMPLEMENTOR)
                            && exactReleaseValue(metadata, RELEASE_KEY_GRAALVM_VERSION)
                                    .orElse("")
                                    .equals(ManagedGraalRuntimeService.GRAAL_VERSION)
                            && exactReleaseValue(metadata, RELEASE_KEY_JAVA_VERSION)
                                    .orElse("")
                                    .equals(ManagedGraalRuntimeService.JAVA_VERSION)
                    ? Optional.of(candidate.toString())
                    : Optional.empty();
        } catch (java.io.IOException | RuntimeException invalid) {
            return Optional.empty();
        }
    }

    private static String javaExecutableName() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win")
                ? JAVA_EXE_WINDOWS
                : JAVA_EXE_POSIX;
    }

    private static Optional<String> exactReleaseValue(final String metadata, final String key) {
        final String prefix = key + "=";
        return metadata.lines()
                .map(String::trim)
                .filter(line -> line.startsWith(prefix))
                .map(line -> line.substring(prefix.length()).trim())
                .map(value -> value.length() >= 2 && value.startsWith("\"") && value.endsWith("\"")
                        ? value.substring(1, value.length() - 1)
                        : value)
                .findFirst();
    }

    private record Selection(String javaBinary, Source source) {
        private Selection {
            javaBinary = Objects.requireNonNull(javaBinary, "javaBinary");
            source = Objects.requireNonNull(source, "source");
        }
    }

    private static String firstNonBlank(final String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value.trim();
            }
        }
        return "";
    }
}
