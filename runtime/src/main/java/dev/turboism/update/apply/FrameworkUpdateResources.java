package dev.turboism.update.apply;

import dev.turboism.core.archive.ArchivePathPolicy;
import dev.turboism.core.archive.ArchivePaths;
import dev.turboism.core.archive.ArchiveStructureException;
import dev.turboism.core.archive.StrictZipArchive;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.List;

/** Release activation and keys must come from the defining runtime JAR, not unrelated classpath resources. */
public final class FrameworkUpdateResources {
    private static final long MAX_RUNTIME_ARTIFACT_BYTES = 128L * 1024 * 1024;
    private static final long MAX_RUNTIME_EXPANDED_BYTES = 512L * 1024 * 1024;
    private static final int MAX_RUNTIME_ENTRIES = 65_534;
    private static final double MAX_RUNTIME_RATIO = 200.0;
    private static final StrictZipArchive.Limits ARTIFACT_LIMITS = new StrictZipArchive.Limits(
            MAX_RUNTIME_ARTIFACT_BYTES,
            MAX_RUNTIME_ARTIFACT_BYTES,
            MAX_RUNTIME_EXPANDED_BYTES,
            MAX_RUNTIME_ENTRIES,
            MAX_RUNTIME_RATIO);
    private static final ArchivePathPolicy ARTIFACT_POLICY = new ArchivePathPolicy() {
        @Override
        public void validateEntry(final String name, final boolean directory) throws ArchiveStructureException {
            final String value = directory && name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
            if (!ArchivePaths.relativePath(value)) {
                throw new ArchiveStructureException("ARCHIVE_PATH_UNSAFE", "Unsafe runtime artifact entry path", name);
            }
        }

        @Override
        public void validateCollisions(final List<String> names) throws ArchiveStructureException {
            final String collision = ArchivePaths.pathCollision(names);
            if (collision != null) {
                throw new ArchiveStructureException(
                        "ARCHIVE_PATH_COLLISION", "Conflicting runtime artifact entry path", collision);
            }
        }

        @Override
        public boolean permitsDefaultDirectoryMetadata() {
            return true;
        }
    };

    private FrameworkUpdateResources() {}

    /**
     * Reads a bounded bundled resource from the defining runtime JAR.
     *
     * @param resource resource path starting with {@code /META-INF/turboism/}
     * @param limit maximum allowed resource size in bytes
     * @return resource bytes, or {@code null} when running from unpacked class directories or absent
     * @throws IOException if the resource path, archive structure, or size is invalid
     */
    public static byte[] read(final String resource, final int limit) throws IOException {
        if (!resource.startsWith("/META-INF/turboism/") || resource.contains("..") || limit <= 0) {
            throw new IOException("Invalid bundled update resource");
        }
        final var artifact = FrameworkRuntimeArtifact.resolve();
        // Development class directories have no deployed activation policy. Tests exercise explicit parsers.
        if (artifact == null || !Files.isRegularFile(artifact, LinkOption.NOFOLLOW_LINKS)) {
            return null;
        }
        if (Files.size(artifact) > MAX_RUNTIME_ARTIFACT_BYTES) {
            throw new IOException("Runtime artifact exceeds resource limit");
        }
        try (StrictZipArchive jar = StrictZipArchive.open(artifact, ARTIFACT_LIMITS, ARTIFACT_POLICY)) {
            final StrictZipArchive.Entry entry = jar.entry(resource.substring(1));
            if (entry == null) {
                return null;
            }
            if (entry.directory() || entry.expanded() > limit) {
                throw new IOException("Invalid bundled update resource size");
            }
            return jar.readBytes(entry, limit);
        } catch (ArchiveStructureException failure) {
            throw new IOException("Invalid runtime artifact archive (" + failure.code() + ")", failure);
        } catch (IOException failure) {
            throw failure;
        } catch (Exception failure) {
            throw new IOException("Failed to read bundled update resource", failure);
        }
    }
}
