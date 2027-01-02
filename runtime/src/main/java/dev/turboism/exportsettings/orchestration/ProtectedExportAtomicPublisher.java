package dev.turboism.exportsettings.orchestration;

import dev.turboism.core.io.RecursiveDeletes;
import dev.turboism.core.runtime.work.FatalErrors;
import java.io.File;
import java.io.IOException;
import java.nio.file.AccessDeniedException;
import java.nio.file.DirectoryNotEmptyException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Package-private all-or-nothing staged file publisher and rollback/recovery coordinator.
 */
final class ProtectedExportAtomicPublisher {

    private ProtectedExportAtomicPublisher() {}

    static List<Path> publish(
            final File stagedPick,
            final List<Path> stagedFiles,
            final File realPick,
            final ProtectedExportStaging.MoveOp moveOp)
            throws IOException {
        Objects.requireNonNull(stagedPick, "stagedPick");
        Objects.requireNonNull(stagedFiles, "stagedFiles");
        Objects.requireNonNull(realPick, "realPick");
        final Path destinationParent =
                realPick.toPath().toAbsolutePath().normalize().getParent();
        if (destinationParent == null
                || !Files.isDirectory(destinationParent)
                || !Files.isWritable(destinationParent)) {
            throw new IOException("protected-export destination directory is not writable");
        }
        final Path stagedParent =
                stagedPick.toPath().toAbsolutePath().normalize().getParent();
        final Path scratch = Files.createTempDirectory(destinationParent, ".turboism-publish-");
        final Path incoming = scratch.resolve("incoming");
        final Path backups = scratch.resolve("backups");
        final List<Path> placed = new ArrayList<>();
        final List<Path> restore = new ArrayList<>();
        final List<Path> createdDirs = new ArrayList<>();
        final boolean[] rollbackComplete = {true};
        Throwable failure = null;
        try {
            final List<Path> copies = new ArrayList<>();
            final List<Path> targets = new ArrayList<>();
            for (Path staged : stagedFiles) {
                final Path relative =
                        stagedParent.relativize(staged.toAbsolutePath().normalize());
                final Path copy = incoming.resolve(relative);
                Files.createDirectories(copy.getParent());
                Files.copy(staged, copy, StandardCopyOption.REPLACE_EXISTING);
                copies.add(copy);
                targets.add(targetFor(destinationParent, relative));
            }
            // Preflight every target before the first move: a single unusable
            // destination aborts the publish with the destination untouched.
            for (Path target : targets) {
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)
                        && !Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
                    throw new IOException("protected-export destination is not a regular file: " + target);
                }
            }
            for (int i = 0; i < copies.size(); i++) {
                final Path copy = copies.get(i);
                final Path target = targets.get(i);
                createMissingParents(target.getParent(), createdDirs);
                Path backup = null;
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                    backup = backups.resolve(incoming.relativize(copy));
                    Files.createDirectories(backup.getParent());
                    moveOp.move(target, backup);
                }
                try {
                    moveOp.move(copy, target);
                } catch (IOException | RuntimeException | Error moveFailure) {
                    // @containment-exempt: restoreTarget runs before unconditional rethrow preserving IOException
                    // identity
                    if (!restoreTarget(moveOp, target, backup, moveFailure)) {
                        rollbackComplete[0] = false;
                    }
                    throw moveFailure;
                }
                placed.add(target);
                if (backup != null) {
                    restore.add(backup);
                    restore.add(target);
                }
            }
        } catch (Throwable publishFailure) {
            FatalErrors.rethrowIfFatal(publishFailure);
            failure = publishFailure;
            if (!rollback(moveOp, placed, restore, createdDirs, failure)) {
                rollbackComplete[0] = false;
            }
        }
        if (!rollbackComplete[0]) {
            // Rollback could not prove every target returned to its prior bytes.
            // The scratch backups may now hold the only surviving originals, so the
            // directory is retained and its path reported instead of deleted.
            if (failure != null) {
                failure.addSuppressed(new ProtectedExportStaging.RetainedRecoveryException(scratch));
            }
        } else {
            try {
                deleteRecursively(scratch);
            } catch (Throwable cleanup) {
                FatalErrors.rethrowIfFatal(cleanup);
                if (failure == null) {
                    throw cleanup;
                }
                failure.addSuppressed(cleanup);
            }
        }
        if (failure != null) {
            if (failure instanceof IOException io) {
                throw io;
            }
            if (failure instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (failure instanceof Error error) {
                throw error;
            }
            throw new IOException("protected-export publish failed", failure);
        }
        return List.copyOf(placed);
    }

    /** Resolves a staged relative path to a destination target; escapes reject. */
    private static Path targetFor(final Path destinationParent, final Path relative) throws IOException {
        final Path target = destinationParent.resolve(relative).normalize();
        if (!target.startsWith(destinationParent)) {
            throw new IOException("protected-export publish target escapes destination: " + relative);
        }
        return target;
    }

    /**
     * Creates {@code parent} and any missing ancestors, recording the directories this publish created so a
     * rollback can remove the ones it left empty.
     */
    private static void createMissingParents(final Path parent, final List<Path> createdDirs) throws IOException {
        if (parent == null || Files.isDirectory(parent)) {
            return;
        }
        final List<Path> missing = new ArrayList<>();
        for (Path current = parent; current != null && !Files.exists(current); current = current.getParent()) {
            missing.add(0, current);
        }
        Files.createDirectories(parent);
        createdDirs.addAll(missing);
    }

    /**
     * Restores one target after its new file failed to land: when the prior entry was moved aside, move it back;
     * when the new file partially appeared, remove it.
     * @return {@code true} only when every step succeeded — a {@code false} result
     * means the destination may hold mixed state and the backup tree must be retained for recovery.
     */
    private static boolean restoreTarget(
            final ProtectedExportStaging.MoveOp moveOp, final Path target, final Path backup, final Throwable failure) {
        boolean complete = true;
        try {
            deleteIfExists(target);
        } catch (Throwable cleanup) {
            FatalErrors.rethrowIfFatal(cleanup);
            failure.addSuppressed(cleanup);
            complete = false;
        }
        if (backup != null) {
            try {
                moveOp.move(backup, target);
            } catch (Throwable cleanup) {
                FatalErrors.rethrowIfFatal(cleanup);
                failure.addSuppressed(cleanup);
                complete = false;
            }
        }
        return complete;
    }

    /**
     * Unwinds a failed publish: every target that received a new file loses it again, every moved-aside original
     * comes back, and directories this publish created are removed while they are empty. Rollback failures are
     * suppressed onto the primary failure so a damaged destination is never reported as cleanly untouched.
     * @return {@code true} only when every unwind step succeeded; {@code false}
     * means recovery material must be retained rather than deleted.
     */
    private static boolean rollback(
            final ProtectedExportStaging.MoveOp moveOp,
            final List<Path> placed,
            final List<Path> restore,
            final List<Path> createdDirs,
            final Throwable failure) {
        boolean complete = true;
        for (int i = placed.size() - 1; i >= 0; i--) {
            try {
                deleteIfExists(placed.get(i));
            } catch (Throwable cleanup) {
                FatalErrors.rethrowIfFatal(cleanup);
                failure.addSuppressed(cleanup);
                complete = false;
            }
        }
        for (int i = restore.size() - 2; i >= 0; i -= 2) {
            final Path backup = restore.get(i);
            final Path target = restore.get(i + 1);
            try {
                moveOp.move(backup, target);
            } catch (Throwable cleanup) {
                FatalErrors.rethrowIfFatal(cleanup);
                failure.addSuppressed(cleanup);
                complete = false;
            }
        }
        for (int i = createdDirs.size() - 1; i >= 0; i--) {
            try {
                Files.delete(createdDirs.get(i));
            } catch (DirectoryNotEmptyException foreign) {
                // Another writer put content there — not publish-owned residue.
            } catch (Throwable cleanup) {
                FatalErrors.rethrowIfFatal(cleanup);
                failure.addSuppressed(cleanup);
                complete = false;
            }
        }
        return complete;
    }

    /**
     * Best-effort recursive delete used for staging and publish scratch cleanup.
     * @param root the root
     * @throws java.io.IOException if an error occurs
     */
    public static void deleteRecursively(final Path root) throws IOException {
        RecursiveDeletes.delete(root, RecursiveDeletes.ErrorPolicy.FAIL_FAST);
    }

    /**
     * Deletes a single entry, tolerating the read-only attribute the editor puts on saved copies — a Windows JVM
     * refuses to delete read-only files with {@link AccessDeniedException}. Clears the attribute up front when
     * the entry is not writable, and retries once on a denied delete.
     * @param path the path
     * @return {@code true} if delete if exists succeeds
     * @throws java.io.IOException if an error occurs
     */
    public static boolean deleteIfExists(final Path path) throws IOException {
        return RecursiveDeletes.deleteEntry(path);
    }
}
