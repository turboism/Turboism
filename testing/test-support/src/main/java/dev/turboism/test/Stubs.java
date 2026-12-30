package dev.turboism.test;

import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.diagnostics.DiagnosticReport;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.test.plugin.NoopPluginLogger;
import dev.turboism.test.plugin.PluginDescriptorBuilder;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Shared, dependency-light stubs for SDK types used across module tests.
 *
 * <p>Only JDK and {@code :sdk} types belong here. Runtime-owned contracts live in
 * {@code dev.turboism.testkit.RuntimeTestKit} inside {@code :runtime}.
 */
public final class Stubs {

    /** Scope used by declared permission references that do not narrow their access. */
    public static final String APPLICATION_SCOPE = "application";

    private Stubs() {}

    /**
     * Returns the stateless logger that discards every message.
     *
     * @return no-op plugin logger instance
     */
    public static PluginLogger noopLogger() {
        return NoopPluginLogger.INSTANCE;
    }

    /**
     * Returns a permission with the common {@code read}/{@code test} scope and reason.
     *
     * @param id permission identifier
     * @return synthetic plugin permission
     */
    public static PluginPermission permission(final String id) {
        return permission(id, "read", "test");
    }

    /**
     * Returns a permission with explicit scope and reason values.
     *
     * @param id permission identifier
     * @param scope permission scope
     * @param reason permission justification
     * @return synthetic plugin permission
     */
    public static PluginPermission permission(final String id, final String scope, final String reason) {
        return new SimplePermission(id, scope, reason);
    }

    /**
     * Returns a declared permission reference with the common {@code application} scope and no reason.
     *
     * @param id permission identifier
     * @return declared permission reference
     */
    public static PluginDescriptor.PermissionRef permissionRef(final String id) {
        return permissionRef(id, APPLICATION_SCOPE);
    }

    /**
     * Returns a declared permission reference with the supplied scope and no reason.
     *
     * @param id permission identifier
     * @param scope permission scope
     * @return declared permission reference
     */
    public static PluginDescriptor.PermissionRef permissionRef(final String id, final String scope) {
        return new SimplePermissionRef(id, scope, Optional.empty());
    }

    /**
     * Returns a declared permission reference with the supplied scope and justification.
     *
     * @param id permission identifier
     * @param scope permission scope
     * @param reason permission justification
     * @return declared permission reference
     */
    public static PluginDescriptor.PermissionRef permissionRef(
            final String id, final String scope, final String reason) {
        return new SimplePermissionRef(id, scope, Optional.of(reason));
    }

    /**
     * Returns the empty localization catalog that declares no locales.
     *
     * @return empty plugin localization descriptor
     */
    public static PluginDescriptor.I18n emptyI18n() {
        return new SimpleEmptyI18n();
    }

    /**
     * Starts a fluent descriptor builder for the supplied plugin id.
     *
     * @param id unique plugin identifier
     * @return new descriptor builder
     */
    public static PluginDescriptorBuilder descriptorBuilder(final String id) {
        return PluginDescriptorBuilder.forId(id);
    }

    /**
     * Returns an empty sequence whose indexed access reports the requested index.
     *
     * @return empty integer sequence
     */
    public static IntSequence emptyInts() {
        return EmptyIntSequence.INSTANCE;
    }

    /**
     * Returns an empty sequence whose indexed access throws without a message.
     *
     * @return empty integer sequence that omits the index on out-of-bounds errors
     */
    public static IntSequence emptyIntsWithoutIndex() {
        return EmptyIntSequenceWithoutIndex.INSTANCE;
    }

    /**
     * Returns an empty sequence whose indexed access reports the requested index.
     *
     * @return empty float sequence
     */
    public static FloatSequence emptyFloats() {
        return EmptyFloatSequence.INSTANCE;
    }

    /**
     * Returns an empty sequence whose indexed access throws without a message.
     *
     * @return empty float sequence that omits the index on out-of-bounds errors
     */
    public static FloatSequence emptyFloatsWithoutIndex() {
        return EmptyFloatSequenceWithoutIndex.INSTANCE;
    }

    /**
     * Returns the JVM default value for a primitive type, or {@code null} otherwise.
     *
     * @param type Java class representing a primitive or reference type
     * @return boxed primitive default value, or {@code null} for reference types and {@code void}
     */
    public static Object defaultValue(final Class<?> type) {
        if (!type.isPrimitive()) {
            return null;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == char.class) {
            return '\0';
        }
        if (type == byte.class) {
            return (byte) 0;
        }
        if (type == short.class) {
            return (short) 0;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == long.class) {
            return 0L;
        }
        if (type == float.class) {
            return 0.0f;
        }
        if (type == double.class) {
            return 0.0d;
        }
        return null;
    }

    /**
     * Returns the lowercase SHA-256 hex digest of the supplied bytes.
     *
     * @param bytes input byte array to hash
     * @return lowercase hexadecimal SHA-256 digest
     */
    public static String sha256Hex(final byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    /**
     * Walks up from the current working directory to the project root.
     *
     * @return normalized path to the repository root directory
     */
    public static Path locateProjectRoot() {
        Path current = Path.of("").toAbsolutePath().normalize();
        while (current != null && !Files.isRegularFile(current.resolve("settings.gradle.kts"))) {
            current = current.getParent();
        }
        if (current == null) {
            throw new IllegalStateException("project root is unavailable");
        }
        return current;
    }

    /**
     * Builds a classloader over every JAR next to {@code artifact}, using the platform loader.
     *
     * @param artifact reference file inside the directory containing target JARs
     * @return URL classloader spanning sibling JAR files
     */
    public static URLClassLoader jarClassLoader(final Path artifact) {
        return jarClassLoader(artifact, ClassLoader.getPlatformClassLoader());
    }

    /**
     * Builds a classloader over every JAR next to {@code artifact}, using {@code parent}.
     *
     * @param artifact reference file inside the directory containing target JARs
     * @param parent parent classloader to delegate to
     * @return URL classloader spanning sibling JAR files
     */
    public static URLClassLoader jarClassLoader(final Path artifact, final ClassLoader parent) {
        Objects.requireNonNull(artifact, "artifact");
        Objects.requireNonNull(parent, "parent");
        try (Stream<Path> files = Files.list(artifact.getParent())) {
            final URL[] classpath = files.filter(
                            path -> path.getFileName().toString().endsWith(".jar"))
                    .sorted()
                    .map(path -> {
                        try {
                            return path.toUri().toURL();
                        } catch (java.net.MalformedURLException exception) {
                            throw new IllegalArgumentException(exception);
                        }
                    })
                    .toArray(URL[]::new);
            return new URLClassLoader(classpath, parent);
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    /**
     * Returns an empty diagnostic report with the supplied creation instant.
     *
     * @param createdAt report creation timestamp
     * @return empty diagnostic report
     */
    public static DiagnosticReport diagnostics(final Instant createdAt) {
        return diagnostics(createdAt, List.of());
    }

    /**
     * Returns a diagnostic report with the supplied creation instant and problems.
     *
     * @param createdAt report creation timestamp
     * @param problems reported diagnostic problems
     * @return diagnostic report containing the supplied problems
     */
    public static DiagnosticReport diagnostics(final Instant createdAt, final List<DiagnosticReport.Problem> problems) {
        Objects.requireNonNull(createdAt, "createdAt");
        Objects.requireNonNull(problems, "problems");
        return new SimpleDiagnosticReport(createdAt, List.copyOf(problems));
    }

    /**
     * Returns the common test descriptor used by compiled Cubism facade fixtures.
     *
     * @param id unique plugin identifier
     * @return minimal plugin descriptor
     */
    public static PluginDescriptor pluginDescriptor(final String id) {
        return pluginDescriptor(id, List.of());
    }

    /**
     * Returns the common test descriptor with explicit permissions.
     *
     * @param id unique plugin identifier
     * @param permissions declared permission references
     * @return plugin descriptor with the supplied permissions
     */
    public static PluginDescriptor pluginDescriptor(
            final String id, final List<PluginDescriptor.PermissionRef> permissions) {
        Objects.requireNonNull(permissions, "permissions");
        return descriptorBuilder(id).permissions(permissions).build();
    }

    private record SimplePermission(String id, String scope, String reason) implements PluginPermission {
        private SimplePermission {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(reason, "reason");
        }
    }

    private record SimplePermissionRef(String id, String scope, Optional<String> reason)
            implements PluginDescriptor.PermissionRef {
        private SimplePermissionRef {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(scope, "scope");
            Objects.requireNonNull(reason, "reason");
        }
    }

    private static final class EmptyIntSequence implements IntSequence {
        private static final EmptyIntSequence INSTANCE = new EmptyIntSequence();

        @Override
        public int size() {
            return 0;
        }

        @Override
        public int get(final int index) {
            throw new IndexOutOfBoundsException(index);
        }
    }

    private static final class EmptyIntSequenceWithoutIndex implements IntSequence {
        private static final EmptyIntSequenceWithoutIndex INSTANCE = new EmptyIntSequenceWithoutIndex();

        @Override
        public int size() {
            return 0;
        }

        @Override
        public int get(final int index) {
            throw new IndexOutOfBoundsException();
        }
    }

    private static final class EmptyFloatSequence implements FloatSequence {
        private static final EmptyFloatSequence INSTANCE = new EmptyFloatSequence();

        @Override
        public int size() {
            return 0;
        }

        @Override
        public float get(final int index) {
            throw new IndexOutOfBoundsException(index);
        }
    }

    private static final class EmptyFloatSequenceWithoutIndex implements FloatSequence {
        private static final EmptyFloatSequenceWithoutIndex INSTANCE = new EmptyFloatSequenceWithoutIndex();

        @Override
        public int size() {
            return 0;
        }

        @Override
        public float get(final int index) {
            throw new IndexOutOfBoundsException();
        }
    }

    private record SimpleDiagnosticReport(Instant createdAt, List<DiagnosticReport.Problem> problems)
            implements DiagnosticReport {}

    private record SimpleEmptyI18n() implements PluginDescriptor.I18n {
        @Override
        public String baseName() {
            return PluginDescriptorBuilder.DEFAULT_I18N_BASE_NAME;
        }

        @Override
        public List<String> locales() {
            return List.of();
        }
    }
}
