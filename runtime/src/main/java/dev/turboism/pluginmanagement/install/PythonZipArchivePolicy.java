package dev.turboism.pluginmanagement.install;

import dev.turboism.core.archive.ArchivePathPolicy;
import dev.turboism.core.archive.ArchivePaths;
import dev.turboism.core.archive.ArchiveStructureException;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Archive path policy and path-free diagnostic formatter for Python plugin ZIP archives.
 *
 * <p>Rejects unsafe relative paths, disallowed bytecode/archive extensions, native binary suffixes
 * (including versioned {@code .so.<n>} shared objects), and colliding entry paths.
 */
public final class PythonZipArchivePolicy implements ArchivePathPolicy {
    private static final Pattern VERSIONED_SO_PATTERN = Pattern.compile("\\.so\\.\\d+(?:\\.\\d+)*$");

    private final List<String> disallowedArchiveExtensions;
    private final List<String> nativeExtensionSuffixes;
    private final int maxEntries;
    private final long maxUncompressedBytes;

    /**
     * Creates a Python plugin ZIP archive policy.
     *
     * @param disallowedArchiveExtensions lowercase suffixes rejected with {@code ARCHIVE_DISALLOWED_EXTENSION}
     * @param nativeExtensionSuffixes lowercase suffixes rejected with {@code ARCHIVE_NATIVE_BINARY_DISALLOWED}
     * @param maxEntries maximum allowed archive entry count used in diagnostic messages
     * @param maxUncompressedBytes maximum allowed uncompressed byte total used in diagnostic messages
     */
    public PythonZipArchivePolicy(
            final List<String> disallowedArchiveExtensions,
            final List<String> nativeExtensionSuffixes,
            final int maxEntries,
            final long maxUncompressedBytes) {
        this.disallowedArchiveExtensions =
                List.copyOf(Objects.requireNonNull(disallowedArchiveExtensions, "disallowedArchiveExtensions"));
        this.nativeExtensionSuffixes =
                List.copyOf(Objects.requireNonNull(nativeExtensionSuffixes, "nativeExtensionSuffixes"));
        this.maxEntries = maxEntries;
        this.maxUncompressedBytes = maxUncompressedBytes;
    }

    @Override
    public void validateEntry(final String name, final boolean directory) throws ArchiveStructureException {
        final String value = directory && name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
        if (!ArchivePaths.relativePath(value)) {
            throw new ArchiveStructureException("ARCHIVE_PATH_UNSAFE", "Unsafe ZIP entry path: " + name, name);
        }
        if (!directory) {
            final String lower = value.toLowerCase(Locale.ROOT);
            for (final String ext : disallowedArchiveExtensions) {
                if (lower.endsWith(ext)) {
                    throw new ArchiveStructureException(
                            "ARCHIVE_DISALLOWED_EXTENSION",
                            "Disallowed archive extension in Python plugin ZIP: " + name,
                            name);
                }
            }
            for (final String suffix : nativeExtensionSuffixes) {
                if (lower.endsWith(suffix)) {
                    throw new ArchiveStructureException(
                            "ARCHIVE_NATIVE_BINARY_DISALLOWED",
                            "Disallowed native binary extension in Python plugin ZIP: " + name,
                            name);
                }
            }
            if (VERSIONED_SO_PATTERN.matcher(lower).find()) {
                throw new ArchiveStructureException(
                        "ARCHIVE_NATIVE_BINARY_DISALLOWED",
                        "Disallowed native binary extension in Python plugin ZIP: " + name,
                        name);
            }
        }
    }

    @Override
    public void validateCollisions(final List<String> names) throws ArchiveStructureException {
        final String collision = ArchivePaths.pathCollision(names);
        if (collision != null) {
            throw new ArchiveStructureException(
                    "ARCHIVE_PATH_COLLISION", "Conflicting ZIP entry path: " + collision, collision);
        }
    }

    @Override
    public boolean permitsDefaultDirectoryMetadata() {
        return true;
    }

    /**
     * Formats a path-free, user-facing failure message for an archive structure violation.
     *
     * @param exception archive structure failure raised during ZIP validation
     * @return concise diagnostic message containing the stable failure code
     */
    public String failureMessage(final ArchiveStructureException exception) {
        final String code = exception.code();
        if ("ARCHIVE_ENTRY_LIMIT".equals(code)) {
            return "ZIP contains more than " + maxEntries + " entries";
        }
        if ("ARCHIVE_DISALLOWED_EXTENSION".equals(code)) {
            return "Python plugin ZIP contains a disallowed bytecode or archive file extension (" + code + ").";
        }
        if ("ARCHIVE_NATIVE_BINARY_DISALLOWED".equals(code)) {
            return "Python plugin ZIP contains a disallowed native binary extension (" + code + ").";
        }
        if ("ARCHIVE_TOTAL_TOO_LARGE".equals(code)
                || "ARCHIVE_ENTRY_TOO_LARGE".equals(code)
                || "ARCHIVE_COMPRESSION_RATIO".equals(code)
                || "ARCHIVE_DESCRIPTOR_INVALID".equals(code)
                || "ARCHIVE_LOCAL_CENTRAL_MISMATCH".equals(code)
                || "ARCHIVE_CRC_SIZE_MISMATCH".equals(code)) {
            return "ZIP uncompressed size or metadata violates limit (" + maxUncompressedBytes + " bytes): " + code;
        }
        return "Invalid Python plugin ZIP (" + code + "): " + exception.problemPath();
    }
}
