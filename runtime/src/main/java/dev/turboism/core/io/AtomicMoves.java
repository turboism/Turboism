package dev.turboism.core.io;

import java.io.IOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;

/**
 * Policy-driven atomic path move primitive for files and directory trees.
 *
 * <p>Single-file durable publication with staging and fsync belongs in {@link DurableFile}. Use
 * this utility when moving an already-prepared file or directory tree whose atomicity and overwrite
 * policy must be stated explicitly at the call site.
 */
public final class AtomicMoves {

    /** Whether a move must fail closed if the file system refuses {@code ATOMIC_MOVE}. */
    public enum Atomicity {
        /** Require {@code ATOMIC_MOVE}; propagate {@link AtomicMoveNotSupportedException} on refusal. */
        REQUIRE_ATOMIC,
        /** Attempt {@code ATOMIC_MOVE} first and fall back to a plain move on {@link AtomicMoveNotSupportedException}. */
        FALLBACK_NON_ATOMIC
    }

    /** How to handle an existing target path during a move. */
    public enum ExistingTarget {
        /** Do not overwrite an existing target path. */
        FAIL_IF_EXISTS,
        /** Replace an existing target path when supported by the file system. */
        REPLACE_EXISTING
    }

    private AtomicMoves() {}

    /**
     * Moves {@code source} to {@code target} under explicit atomicity and overwrite policies.
     *
     * @param source existing source file or directory
     * @param target destination path
     * @param atomicity whether to fail closed or fall back when {@code ATOMIC_MOVE} is unsupported
     * @param existingTarget whether to fail or replace when {@code target} already exists
     * @throws AtomicMoveNotSupportedException when {@code atomicity} is
     *     {@link Atomicity#REQUIRE_ATOMIC} and the file system refuses atomic moves
     * @throws IOException when the move fails for any other filesystem reason
     */
    public static void move(
            final Path source, final Path target, final Atomicity atomicity, final ExistingTarget existingTarget)
            throws IOException {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(atomicity, "atomicity");
        Objects.requireNonNull(existingTarget, "existingTarget");

        try {
            if (existingTarget == ExistingTarget.REPLACE_EXISTING) {
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(source, target, StandardCopyOption.ATOMIC_MOVE);
            }
        } catch (AtomicMoveNotSupportedException unsupported) {
            if (atomicity == Atomicity.REQUIRE_ATOMIC) {
                throw unsupported;
            }
            if (existingTarget == ExistingTarget.REPLACE_EXISTING) {
                Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
            } else {
                Files.move(source, target);
            }
        }
    }
}
