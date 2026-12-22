package dev.turboism.distribution;

import dev.turboism.core.io.Sha256;
import dev.turboism.sdk.plugin.PluginDescriptor;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Runtime-private installation evidence produced from a validated plugin JAR or Python ZIP.
 *
 * @param descriptor validated plugin descriptor
 * @param descriptorSha256 SHA-256 hex digest of the embedded descriptor
 * @param stagedJar path to the staged artifact file
 * @param jarSha256 SHA-256 hex digest of the staged artifact bytes
 * @param jarSize size in bytes of the staged artifact
 * @param artifactType package format ({@link ArtifactType#JAR} or {@link ArtifactType#PYTHON_ZIP})
 */
public record PreparedPluginJar(
        PluginDescriptor descriptor,
        String descriptorSha256,
        Path stagedJar,
        String jarSha256,
        long jarSize,
        ArtifactType artifactType) {

    /** Package format of a staged plugin artifact. */
    public enum ArtifactType {
        /** Standard JVM plugin archive ({@code .jar}). */
        JAR,
        /** Full-lifecycle Python plugin archive ({@code .zip}). */
        PYTHON_ZIP
    }

    /**
     * Validates and normalizes staged plugin installation evidence.
     *
     * @param descriptor validated plugin descriptor
     * @param descriptorSha256 SHA-256 hex digest of the embedded descriptor
     * @param stagedJar path to the staged artifact file
     * @param jarSha256 SHA-256 hex digest of the staged artifact bytes
     * @param jarSize size in bytes of the staged artifact
     * @param artifactType package format
     */
    public PreparedPluginJar {
        descriptor = Objects.requireNonNull(descriptor, "descriptor");
        descriptorSha256 = digest(descriptorSha256, "descriptorSha256");
        stagedJar =
                Objects.requireNonNull(stagedJar, "stagedJar").toAbsolutePath().normalize();
        jarSha256 = digest(jarSha256, "jarSha256");
        if (jarSize < 0L) throw new IllegalArgumentException("jarSize must not be negative");
        artifactType = Objects.requireNonNull(artifactType, "artifactType");
    }

    /**
     * Backward-compatible constructor for JVM JAR plugin evidence.
     *
     * @param descriptor validated plugin descriptor
     * @param descriptorSha256 SHA-256 hex digest of the embedded descriptor
     * @param stagedJar path to the staged JAR file
     * @param jarSha256 SHA-256 hex digest of the staged JAR bytes
     * @param jarSize size in bytes of the staged JAR
     */
    public PreparedPluginJar(
            final PluginDescriptor descriptor,
            final String descriptorSha256,
            final Path stagedJar,
            final String jarSha256,
            final long jarSize) {
        this(descriptor, descriptorSha256, stagedJar, jarSha256, jarSize, ArtifactType.JAR);
    }

    /**
     * Reports whether this staged artifact is a Python plugin ZIP archive.
     *
     * @return {@code true} when {@link #artifactType()} is {@link ArtifactType#PYTHON_ZIP}
     */
    public boolean isPythonZip() {
        return artifactType == ArtifactType.PYTHON_ZIP;
    }

    private static String digest(final String value, final String name) {
        final String required = Objects.requireNonNull(value, name);
        if (!Sha256.isHex(required)) throw new IllegalArgumentException("Invalid " + name);
        return required;
    }
}
