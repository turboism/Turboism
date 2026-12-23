package dev.turboism.adapter.cubism.command;

import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.ui.UserFileMode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Use-point filesystem revalidation for resolved editor file commands. The runtime resolver
 * already verified grant ownership, lifetime, mode, and one-operation consumption; this guard
 * repeats the proportionate canonical/ownership-of-path checks immediately before the host
 * operation to shrink the remaining TOCTOU window. It never opens a chooser and never follows
 * symlinks; any non-regular or replaced target fails closed.
 */
final class EditorFileUsePointGuard {

    private EditorFileUsePointGuard() {}

    static Result admit(final ResolvedEditorFileCommand command) {
        Objects.requireNonNull(command, "command");
        final Path file = command.file();
        if (command.command().mode() == UserFileMode.READ) {
            return admitRead(file);
        }
        return admitWrite(file, command.overwritePolicy());
    }

    /**
     * Validates a single output artifact within a bundle-scoped write root before any subdirectory
     * is created or any file is written. Rejects symlinks at the root, at any intermediate
     * directory, or at the target leaf, rejects path traversal outside {@code bundleRoot}, and
     * enforces {@code overwritePolicy} on existing target files.
     */
    static Result admitBundleWrite(
            final Path bundleRoot, final Path candidatePath, final EditorOverwritePolicy overwritePolicy) {
        Objects.requireNonNull(bundleRoot, "bundleRoot");
        Objects.requireNonNull(candidatePath, "candidatePath");
        Objects.requireNonNull(overwritePolicy, "overwritePolicy");
        final Path normalizedRoot = bundleRoot.toAbsolutePath().normalize();
        final Path normalizedCandidate = candidatePath.toAbsolutePath().normalize();
        try {
            if (!Files.isDirectory(normalizedRoot, LinkOption.NOFOLLOW_LINKS)) {
                return Result.reject("bundle root is missing or not a directory");
            }
            final Path realRoot = normalizedRoot.toRealPath();
            if (!realRoot.equals(normalizedRoot)) {
                return Result.reject("bundle root path is not canonical (symlink or indirect path)");
            }
            if (!normalizedCandidate.startsWith(normalizedRoot) || normalizedCandidate.equals(normalizedRoot)) {
                return Result.reject("bundle target escapes the granted bundle directory");
            }
            final Path relative = normalizedRoot.relativize(normalizedCandidate);
            Path cursor = normalizedRoot;
            for (int i = 0; i < relative.getNameCount(); i++) {
                final Path segment = relative.getName(i);
                cursor = cursor.resolve(segment);
                if (Files.isSymbolicLink(cursor)) {
                    return Result.reject("bundle path traverses or targets a symbolic link");
                }
                final boolean isLeaf = (i == relative.getNameCount() - 1);
                if (Files.exists(cursor, LinkOption.NOFOLLOW_LINKS)) {
                    if (!isLeaf) {
                        if (!Files.isDirectory(cursor, LinkOption.NOFOLLOW_LINKS)) {
                            return Result.reject("bundle intermediate path is not a directory");
                        }
                        if (!cursor.toRealPath().equals(cursor)) {
                            return Result.reject("bundle intermediate directory is not canonical");
                        }
                    } else {
                        if (!Files.isRegularFile(cursor, LinkOption.NOFOLLOW_LINKS)) {
                            return Result.reject("existing bundle target is not a regular file");
                        }
                        if (!cursor.toRealPath().equals(cursor)) {
                            return Result.reject("existing bundle target is not canonical");
                        }
                        if (overwritePolicy == EditorOverwritePolicy.REJECT_EXISTING) {
                            return Result.reject("existing bundle target and overwrite policy rejects replacement");
                        }
                    }
                }
            }
            return Result.allow();
        } catch (IOException exception) {
            return Result.reject("bundle target cannot be revalidated: "
                    + exception.getClass().getSimpleName());
        }
    }

    private static Result admitRead(final Path file) {
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                return Result.reject("target is not a regular file");
            }
            if (!file.toRealPath().equals(file.toAbsolutePath().normalize())) {
                return Result.reject("target path is not canonical (symlink or indirect path)");
            }
            return Result.allow();
        } catch (IOException exception) {
            return Result.reject(
                    "target cannot be revalidated: " + exception.getClass().getSimpleName());
        }
    }

    private static Result admitWrite(final Path file, final EditorOverwritePolicy overwritePolicy) {
        final Path parent = file.getParent();
        try {
            if (parent == null || !Files.isDirectory(parent, LinkOption.NOFOLLOW_LINKS)) {
                return Result.reject("parent directory is missing or not a directory");
            }
            if (!parent.toRealPath().equals(parent.toAbsolutePath().normalize())) {
                return Result.reject("parent path is not canonical (symlink or indirect path)");
            }
            final boolean exists = Files.exists(file, LinkOption.NOFOLLOW_LINKS);
            if (exists) {
                if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    return Result.reject("existing target is not a regular file");
                }
                if (!file.toRealPath().equals(file.toAbsolutePath().normalize())) {
                    return Result.reject("existing target path is not canonical (symlink or indirect path)");
                }
                if (overwritePolicy == EditorOverwritePolicy.REJECT_EXISTING) {
                    return Result.reject("existing target and overwrite policy rejects replacement");
                }
            }
            return Result.allow();
        } catch (IOException exception) {
            return Result.reject(
                    "target cannot be revalidated: " + exception.getClass().getSimpleName());
        }
    }

    record Result(boolean allowed, String reason) {
        static Result allow() {
            return new Result(true, "");
        }

        static Result reject(final String reason) {
            return new Result(false, reason);
        }
    }
}
