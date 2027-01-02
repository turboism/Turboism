package dev.turboism.core.io;

import java.io.IOException;
import java.nio.file.FileSystemException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.Objects;

/**
 * Stateless confinement, symlink-chain rejection, Wine mount-boundary verification, and parent
 * directory identity helpers shared across {@code :runtime}.
 *
 * <p>All methods are static and hold no state. {@link DurableFile} stays focused on atomic
 * publication while this class supplies reusable {@link PublishGuard} instances and path
 * verification helpers.</p>
 */
public final class ConfinedPaths {

    /**
     * Win32 {@code ERROR_NOT_A_REPARSE_POINT} ({@code 0x1126}) reason emitted when Wine marks a
     * Unix mount boundary as a reparse point and rejects {@code FSCTL_GET_REPARSE_POINT}.
     */
    public static final String WINE_MOUNT_POINT_REASON = "Unknown error: 0x1126";

    /** Filesystem probe abstraction allowing unit tests to simulate Wine {@code 0x1126} errors. */
    public interface AncestorProbe {
        /**
         * Reads basic attributes of {@code path} without following symbolic links.
         *
         * @param path the path
         * @return the read no follow
         * @throws java.io.IOException if an error occurs
         */
        BasicFileAttributes readNoFollow(Path path) throws IOException;

        /**
         * Reads basic attributes of {@code path}, following symbolic links.
         *
         * @param path the path
         * @return the read following
         * @throws java.io.IOException if an error occurs
         */
        BasicFileAttributes readFollowing(Path path) throws IOException;

        /**
         * Resolves {@code path} to its canonical real path on the filesystem.
         *
         * @param path the path
         * @return the real path representation
         * @throws java.io.IOException if an error occurs
         */
        Path toRealPath(Path path) throws IOException;
    }

    /** Attribute reader abstraction allowing callers and tests to supply custom directory probes. */
    @FunctionalInterface
    public interface AttributeReader {
        /**
         * Reads basic attributes for {@code path}.
         *
         * @param path the path
         * @return the read
         * @throws java.io.IOException if an error occurs
         */
        BasicFileAttributes read(Path path) throws IOException;
    }

    /** Default probe backed by {@link Files} and {@link Path#toRealPath}. */
    public static final AncestorProbe SYSTEM_PROBE = new AncestorProbe() {
        @Override
        public BasicFileAttributes readNoFollow(final Path path) throws IOException {
            return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        }

        @Override
        public BasicFileAttributes readFollowing(final Path path) throws IOException {
            return Files.readAttributes(path, BasicFileAttributes.class);
        }

        @Override
        public Path toRealPath(final Path path) throws IOException {
            return path.toRealPath();
        }
    };

    private ConfinedPaths() {}

    /**
     * Normalizes a path to an absolute, normalized form.
     *
     * @param path the path
     * @return the normalize
     */
    public static Path normalize(final Path path) {
        return Objects.requireNonNull(path, "path").toAbsolutePath().normalize();
    }

    /**
     * Normalizes {@code requested} and verifies that it stays within {@code root}.
     *
     * @param root the root
     * @param requested the requested
     * @return the confine
     * @throws IOException if {@code requested} escapes {@code root}
     */
    public static Path confine(final Path root, final Path requested) throws IOException {
        final Path normalizedRoot = normalize(root);
        final Path normalized = normalize(requested);
        if (!normalized.startsWith(normalizedRoot)) {
            throw new IOException("path escaped confinement root");
        }
        return normalized;
    }

    /**
     * Reads attributes without following links, accepting non-redirecting Unix mount boundaries
     * under Wine where {@code NOFOLLOW_LINKS} fails with {@code 0x1126}.
     *
     * @return attributes if the path exists, or {@code null} if it does not exist
     * @param path the path
     * @throws java.io.IOException if an error occurs
     */
    public static BasicFileAttributes ancestorAttributesIfPresent(final Path path) throws IOException {
        return ancestorAttributesIfPresent(path, SYSTEM_PROBE);
    }

    /**
     * Reads attributes using {@code probe} without following links, accepting non-redirecting Unix
     * mount boundaries under Wine where {@code NOFOLLOW_LINKS} fails with {@code 0x1126}.
     *
     * @return attributes if the path exists, or {@code null} if it does not exist
     * @param path the path
     * @param probe the probe
     * @throws java.io.IOException if an error occurs
     */
    public static BasicFileAttributes ancestorAttributesIfPresent(final Path path, final AncestorProbe probe)
            throws IOException {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(probe, "probe");
        try {
            return probe.readNoFollow(path);
        } catch (NoSuchFileException missing) {
            return null;
        } catch (FileSystemException failure) {
            if (!WINE_MOUNT_POINT_REASON.equals(failure.getReason())) {
                throw failure;
            }
            return verifyMountBoundaryDirectory(path, probe, failure);
        }
    }

    private static BasicFileAttributes verifyMountBoundaryDirectory(
            final Path path, final AncestorProbe probe, final FileSystemException originalFailure) throws IOException {
        final BasicFileAttributes resolved;
        final Path real;
        try {
            resolved = probe.readFollowing(path);
            real = probe.toRealPath(path);
        } catch (IOException secondary) {
            originalFailure.addSuppressed(secondary);
            throw originalFailure;
        }
        final Path expected = normalize(path);
        if (resolved == null
                || !resolved.isDirectory()
                || resolved.isSymbolicLink()
                || resolved.isOther()
                || !expected.equals(real)) {
            throw originalFailure;
        }
        return resolved;
    }

    /**
     * Confines {@code requested} within {@code root} and rejects symbolic links along the path and
     * every ancestor up to and including {@code root}.
     *
     * @return the normalized confined path
     * @param root the root
     * @param requested the requested
     * @throws java.io.IOException if an error occurs
     */
    public static Path rejectSymlinkChain(final Path root, final Path requested) throws IOException {
        return rejectSymlinkChain(root, requested, SYSTEM_PROBE);
    }

    /**
     * Confines {@code requested} within {@code root} and rejects symbolic links along the path and
     * every ancestor up to and including {@code root}, using {@code probe}.
     *
     * @return the normalized confined path
     * @param root the root
     * @param requested the requested
     * @param probe the probe
     * @throws java.io.IOException if an error occurs
     */
    public static Path rejectSymlinkChain(final Path root, final Path requested, final AncestorProbe probe)
            throws IOException {
        Objects.requireNonNull(probe, "probe");
        final Path normalizedRoot = normalize(root);
        final Path normalized = confine(normalizedRoot, requested);
        Path current = normalized;
        while (current != null && current.startsWith(normalizedRoot)) {
            final BasicFileAttributes attrs = ancestorAttributesIfPresent(current, probe);
            if (attrs != null && attrs.isSymbolicLink()) {
                throw new IOException("symbolic link rejected");
            }
            if (current.equals(normalizedRoot)) {
                return normalized;
            }
            current = current.getParent();
        }
        throw new IOException("path escaped confinement root");
    }

    /**
     * Rejects symbolic links along {@code requested} and every ancestor up to the filesystem root.
     *
     * @return the normalized path
     * @param requested the requested
     * @throws java.io.IOException if an error occurs
     */
    public static Path rejectSymlinkChain(final Path requested) throws IOException {
        return rejectSymlinkChain(requested, SYSTEM_PROBE);
    }

    /**
     * Rejects symbolic links along {@code requested} and every ancestor up to the filesystem root,
     * using {@code probe}.
     *
     * @return the normalized path
     * @param requested the requested
     * @param probe the probe
     * @throws java.io.IOException if an error occurs
     */
    public static Path rejectSymlinkChain(final Path requested, final AncestorProbe probe) throws IOException {
        Objects.requireNonNull(probe, "probe");
        final Path normalized = normalize(requested);
        Path current = normalized;
        while (current != null) {
            final BasicFileAttributes attrs = ancestorAttributesIfPresent(current, probe);
            if (attrs != null && attrs.isSymbolicLink()) {
                throw new IOException("symbolic link rejected");
            }
            current = current.getParent();
        }
        return normalized;
    }

    /**
     * Captures a verified parent directory identity confined under {@code root}.
     *
     * @param root the root
     * @param parent the parent
     * @return the capture parent
     * @throws java.io.IOException if an error occurs
     */
    public static ParentIdentity captureParent(final Path root, final Path parent) throws IOException {
        return captureParent(root, parent, SYSTEM_PROBE);
    }

    /**
     * Captures a verified parent directory identity confined under {@code root} using {@code probe}.
     *
     * @param root the root
     * @param parent the parent
     * @param probe the probe
     * @return the capture parent
     * @throws java.io.IOException if an error occurs
     */
    public static ParentIdentity captureParent(final Path root, final Path parent, final AncestorProbe probe)
            throws IOException {
        Objects.requireNonNull(probe, "probe");
        final Path normalizedRoot = normalize(root);
        final Path normalizedParent = rejectSymlinkChain(normalizedRoot, parent, probe);
        final AttributeReader reader = p -> requireDirectoryAttributes(p, probe);
        return new ParentIdentity(normalizedRoot, normalizedParent, reader.read(normalizedParent), probe, reader);
    }

    /**
     * Captures a verified parent directory identity confined under {@code root} using {@code reader}.
     *
     * @param root the root
     * @param parent the parent
     * @param reader the reader
     * @return the capture parent
     * @throws java.io.IOException if an error occurs
     */
    public static ParentIdentity captureParent(final Path root, final Path parent, final AttributeReader reader)
            throws IOException {
        Objects.requireNonNull(reader, "reader");
        final Path normalizedRoot = normalize(root);
        final Path normalizedParent = rejectSymlinkChain(normalizedRoot, parent, SYSTEM_PROBE);
        final BasicFileAttributes attributes = requireDirectory(normalizedParent, reader.read(normalizedParent));
        return new ParentIdentity(normalizedRoot, normalizedParent, attributes, SYSTEM_PROBE, reader);
    }

    /**
     * Captures a verified directory identity without a separate confinement root.
     *
     * @param directory the directory
     * @return the capture directory
     * @throws java.io.IOException if an error occurs
     */
    public static ParentIdentity captureDirectory(final Path directory) throws IOException {
        return captureDirectory(directory, SYSTEM_PROBE);
    }

    /**
     * Captures a verified directory identity without a separate confinement root using {@code probe}.
     *
     * @param directory the directory
     * @param probe the probe
     * @return the capture directory
     * @throws java.io.IOException if an error occurs
     */
    public static ParentIdentity captureDirectory(final Path directory, final AncestorProbe probe) throws IOException {
        Objects.requireNonNull(probe, "probe");
        final Path normalizedDirectory = rejectSymlinkChain(directory, probe);
        final AttributeReader reader = p -> requireDirectoryAttributes(p, probe);
        return new ParentIdentity(null, normalizedDirectory, reader.read(normalizedDirectory), probe, reader);
    }

    /**
     * Captures a verified directory identity without a separate confinement root using {@code reader}.
     *
     * @param directory the directory
     * @param reader the reader
     * @return the capture directory
     * @throws java.io.IOException if an error occurs
     */
    public static ParentIdentity captureDirectory(final Path directory, final AttributeReader reader)
            throws IOException {
        Objects.requireNonNull(reader, "reader");
        final Path normalizedDirectory = rejectSymlinkChain(directory, SYSTEM_PROBE);
        final BasicFileAttributes attributes = requireDirectory(normalizedDirectory, reader.read(normalizedDirectory));
        return new ParentIdentity(null, normalizedDirectory, attributes, SYSTEM_PROBE, reader);
    }

    /**
     * Returns a {@link PublishGuard} that verifies symlink chains on {@code staged} and
     * {@code target} plus {@link ParentIdentity#verify()} before publication, and re-verifies
     * {@link ParentIdentity#verify()} after publication.
     *
     * @param parent the parent
     * @return the publish guard
     */
    public static PublishGuard publishGuard(final ParentIdentity parent) {
        Objects.requireNonNull(parent, "parent");
        return new PublishGuard() {
            @Override
            public void beforePublish(final Path staged, final Path target) throws IOException {
                if (parent.root() != null) {
                    rejectSymlinkChain(parent.root(), staged, parent.probe());
                    rejectSymlinkChain(parent.root(), target, parent.probe());
                } else {
                    rejectSymlinkChain(staged, parent.probe());
                    rejectSymlinkChain(target, parent.probe());
                }
                parent.verify();
            }

            @Override
            public void afterPublish(final Path staged, final Path target) throws IOException {
                parent.verify();
            }
        };
    }

    private static BasicFileAttributes requireDirectoryAttributes(final Path path, final AncestorProbe probe)
            throws IOException {
        final BasicFileAttributes attrs = ancestorAttributesIfPresent(path, probe);
        if (attrs == null) {
            throw new NoSuchFileException(path.toString());
        }
        return requireDirectory(path, attrs);
    }

    private static BasicFileAttributes requireDirectory(final Path path, final BasicFileAttributes attrs)
            throws IOException {
        if (attrs == null || !attrs.isDirectory() || attrs.isSymbolicLink()) {
            throw new IOException("parent directory is not a real directory: " + path);
        }
        return attrs;
    }

    /**
     * Snapshot of a vetted directory's attributes so callers can confirm {@code fileKey} stability
     * before and after {@link DurableFile} publication.
     *
     * @param root the root
     * @param path the path
     * @param attributes the attributes
     * @param probe the probe
     * @param reader the reader
     */
    public record ParentIdentity(
            Path root, Path path, BasicFileAttributes attributes, AncestorProbe probe, AttributeReader reader) {

        /**
         * Creates a new {@code ParentIdentity} instance.
         *
         * @param root the root
         * @param path the path
         * @param attributes the attributes
         * @param probe the probe
         * @param reader the reader
         */
        public ParentIdentity {
            root = root == null ? null : normalize(root);
            path = normalize(path);
            Objects.requireNonNull(attributes, "attributes");
            probe = probe == null ? SYSTEM_PROBE : probe;
            final AncestorProbe resolvedProbe = probe;
            reader = reader == null ? p -> requireDirectoryAttributes(p, resolvedProbe) : reader;
        }

        /**
         * Verifies that no symlink appeared along the directory chain and that {@code fileKey} is unchanged.
         *
         * @throws java.io.IOException if the directory identity changed or cannot be read
         */
        public void verify() throws IOException {
            if (root != null) {
                rejectSymlinkChain(root, path, probe);
            } else {
                rejectSymlinkChain(path, probe);
            }
            final BasicFileAttributes current = reader.read(path);
            final Object expectedKey = attributes.fileKey();
            if (current == null
                    || !current.isDirectory()
                    || current.isSymbolicLink()
                    || (expectedKey != null && !Objects.equals(expectedKey, current.fileKey()))) {
                throw new IOException("parent directory identity changed: " + path);
            }
        }
    }
}
