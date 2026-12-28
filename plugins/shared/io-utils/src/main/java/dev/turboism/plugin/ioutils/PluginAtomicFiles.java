package dev.turboism.plugin.ioutils;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.Objects;

/**
 * Atomic file publication utilities shared by first-party Turboism plugins.
 *
 * <p>Every write stages content into a sibling temporary file in the target's own directory,
 * optionally forces the file channel to stable storage ({@link Durability#FSYNC} by default),
 * replaces the destination preferring {@link StandardCopyOption#ATOMIC_MOVE} with a safe fallback
 * to {@link StandardCopyOption#REPLACE_EXISTING} when the filesystem throws
 * {@link AtomicMoveNotSupportedException}, and deletes any remaining temporary file in a
 * {@code finally} block.</p>
 */
public final class PluginAtomicFiles {

    private static final String DEFAULT_TEMP_SUFFIX = ".tmp";

    private PluginAtomicFiles() {}

    /**
     * Atomically publishes UTF-8 text to {@code target} with {@link Durability#FSYNC}, creating
     * parent directories when needed.
     *
     * @param target destination file path
     * @param content UTF-8 text to write
     * @throws IOException when staging, forcing, or replacing the target fails
     */
    public static void writeString(final Path target, final String content) throws IOException {
        writeString(target, content, Durability.FSYNC);
    }

    /**
     * Atomically publishes UTF-8 text to {@code target}, creating parent directories when needed.
     *
     * @param target destination file path
     * @param content UTF-8 text to write
     * @param durability whether to {@code fsync} the staged file before replacement
     * @throws IOException when staging, forcing, or replacing the target fails
     */
    public static void writeString(final Path target, final String content, final Durability durability)
            throws IOException {
        Objects.requireNonNull(content, "content");
        writeBytes(target, content.getBytes(StandardCharsets.UTF_8), durability);
    }

    /**
     * Atomically publishes {@code content} to {@code target} with {@link Durability#FSYNC},
     * creating parent directories when needed.
     *
     * @param target destination file path
     * @param content exact bytes to write
     * @throws IOException when staging, forcing, or replacing the target fails
     */
    public static void writeBytes(final Path target, final byte[] content) throws IOException {
        writeBytes(target, content, Durability.FSYNC);
    }

    /**
     * Atomically publishes {@code content} to {@code target}, creating parent directories when needed.
     *
     * @param target destination file path
     * @param content exact bytes to write
     * @param durability whether to {@code fsync} the staged file before replacement
     * @throws IOException when staging, forcing, or replacing the target fails
     */
    public static void writeBytes(final Path target, final byte[] content, final Durability durability)
            throws IOException {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(durability, "durability");
        final Path normalized = target.toAbsolutePath().normalize();
        final Path parent = Objects.requireNonNull(normalized.getParent(), "target parent directory");
        Files.createDirectories(parent);
        publish(
                normalized,
                content,
                dir -> Files.createTempFile(dir, tempPrefix(normalized), DEFAULT_TEMP_SUFFIX),
                PublishHook.NOOP,
                durability);
    }

    /**
     * Atomically publishes {@code content} to {@code target} with {@link Durability#FSYNC} using a
     * caller-supplied temporary file factory and pre/post-publication hooks.
     *
     * <p>The target's parent directory must already exist. {@code tempFileFactory} allows callers
     * with strict permission requirements (such as owner-only POSIX creation before bytes are
     * written) to create the staged sibling file directly. {@link PublishHook#beforePublish} runs
     * after the staged file has been written and forced, before it replaces {@code target};
     * {@link PublishHook#afterPublish} runs immediately after the replacement succeeds.</p>
     *
     * @param target destination file path
     * @param content exact bytes to write
     * @param tempFileFactory factory creating the sibling temporary file in {@code target}'s parent directory
     * @param hook optional pre/post-publication validation callback, or {@link PublishHook#NOOP}
     * @throws IOException when staging, forcing, validation, or replacement fails
     */
    public static void publish(
            final Path target, final byte[] content, final TempFileFactory tempFileFactory, final PublishHook hook)
            throws IOException {
        publish(target, content, tempFileFactory, hook, Durability.FSYNC);
    }

    /**
     * Atomically publishes {@code content} to {@code target} using a caller-supplied temporary file
     * factory, pre/post-publication hooks, and durability policy.
     *
     * @param target destination file path
     * @param content exact bytes to write
     * @param tempFileFactory factory creating the sibling temporary file in {@code target}'s parent directory
     * @param hook optional pre/post-publication validation callback, or {@link PublishHook#NOOP}
     * @param durability whether to {@code fsync} the staged file before replacement
     * @throws IOException when staging, forcing, validation, or replacement fails
     */
    public static void publish(
            final Path target,
            final byte[] content,
            final TempFileFactory tempFileFactory,
            final PublishHook hook,
            final Durability durability)
            throws IOException {
        publishInternal(target, content, tempFileFactory, hook, durability, PluginAtomicFiles::defaultMove);
    }

    /**
     * Stages {@code content} into a new temporary file, invokes {@code action} with the staged
     * {@link Path}, and deletes the temporary file in a {@code finally} block regardless of whether
     * {@code action} completes normally or throws.
     *
     * @param prefix temporary file prefix passed to {@link Files#createTempFile(String, String, java.nio.file.attribute.FileAttribute[])}
     * @param suffix temporary file suffix passed to {@link Files#createTempFile(String, String, java.nio.file.attribute.FileAttribute[])}
     * @param content exact bytes to write before invoking {@code action}
     * @param action callback receiving the staged temporary file path
     * @param <T> result type returned by {@code action}
     * @return the value returned by {@code action}
     * @throws IOException when creating, writing, or processing the temporary file fails
     */
    public static <T> T withTempFile(
            final String prefix, final String suffix, final byte[] content, final TempFileAction<T> action)
            throws IOException {
        Objects.requireNonNull(prefix, "prefix");
        Objects.requireNonNull(suffix, "suffix");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(action, "action");
        final Path staged = Files.createTempFile(prefix, suffix);
        try {
            writeStaged(staged, content, Durability.NONE);
            return action.apply(staged);
        } finally {
            deleteQuietly(staged);
        }
    }

    /**
     * Replaces {@code target} with an already-staged file {@code staged} using
     * {@link Durability#FSYNC}, preferring an atomic rename and falling back to
     * {@link StandardCopyOption#REPLACE_EXISTING} when atomic move is unsupported.
     *
     * @param staged already-written temporary file to move into place
     * @param target destination file path
     * @throws IOException when forcing or moving the staged file fails
     */
    public static void moveReplacing(final Path staged, final Path target) throws IOException {
        moveReplacing(staged, target, Durability.FSYNC);
    }

    /**
     * Replaces {@code target} with an already-staged file {@code staged}, preferring an atomic
     * rename and falling back to {@link StandardCopyOption#REPLACE_EXISTING} when atomic move is
     * unsupported.
     *
     * @param staged already-written temporary file to move into place
     * @param target destination file path
     * @param durability whether to {@code fsync} the staged file before replacement
     * @throws IOException when forcing or moving the staged file fails
     */
    public static void moveReplacing(final Path staged, final Path target, final Durability durability)
            throws IOException {
        moveReplacingInternal(staged, target, durability, PluginAtomicFiles::defaultMove);
    }

    static void publishInternal(
            final Path target,
            final byte[] content,
            final TempFileFactory tempFileFactory,
            final PublishHook hook,
            final Durability durability,
            final FileMover mover)
            throws IOException {
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(content, "content");
        Objects.requireNonNull(tempFileFactory, "tempFileFactory");
        Objects.requireNonNull(durability, "durability");
        final Path normalizedTarget = target.toAbsolutePath().normalize();
        final PublishHook effectiveHook = hook == null ? PublishHook.NOOP : hook;
        final Path parent = Objects.requireNonNull(normalizedTarget.getParent(), "target parent directory");
        final Path staged = Objects.requireNonNull(tempFileFactory.create(parent), "staged temporary file");
        try {
            writeStaged(staged, content, durability);
            effectiveHook.beforePublish(staged, normalizedTarget);
            moveWithFallback(staged, normalizedTarget, mover);
            effectiveHook.afterPublish(normalizedTarget);
        } finally {
            deleteQuietly(staged);
        }
    }

    static void moveReplacingInternal(
            final Path staged, final Path target, final Durability durability, final FileMover mover)
            throws IOException {
        Objects.requireNonNull(staged, "staged");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(durability, "durability");
        final Path normalizedStaged = staged.toAbsolutePath().normalize();
        final Path normalizedTarget = target.toAbsolutePath().normalize();
        if (durability == Durability.FSYNC) {
            forceExisting(normalizedStaged);
        }
        moveWithFallback(normalizedStaged, normalizedTarget, mover);
    }

    private static void writeStaged(final Path staged, final byte[] content, final Durability durability)
            throws IOException {
        try (FileChannel channel =
                FileChannel.open(staged, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            final ByteBuffer buffer = ByteBuffer.wrap(content);
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            if (durability == Durability.FSYNC) {
                channel.force(true);
            }
        }
    }

    private static void forceExisting(final Path staged) throws IOException {
        try (FileChannel channel = FileChannel.open(staged, StandardOpenOption.WRITE)) {
            channel.force(true);
        }
    }

    private static void moveWithFallback(final Path staged, final Path target, final FileMover mover)
            throws IOException {
        try {
            mover.move(staged, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException unsupported) {
            mover.move(staged, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void defaultMove(final Path source, final Path target, final StandardCopyOption... options)
            throws IOException {
        Files.move(source, target, options);
    }

    private static void deleteQuietly(final Path staged) {
        try {
            Files.deleteIfExists(staged);
        } catch (IOException ignored) {
            // Cleanup is best-effort; preserve any primary failure thrown by the try block.
        }
    }

    private static String tempPrefix(final Path target) {
        final Path fileName = target.getFileName();
        final String base = fileName == null ? "atomic" : fileName.toString();
        return base.length() >= 3 ? base + "-" : "tmp-" + base + "-";
    }

    /** Controls whether staged file bytes are forced to stable storage before replacement. */
    public enum Durability {
        /** Force staged file contents and metadata ({@code fsync}) before renaming into place. */
        FSYNC,
        /**
         * Skip {@code fsync} for non-critical caches or high-frequency state updates where
         * atomic rename visibility is needed without per-write disk sync latency.
         */
        NONE
    }

    /**
     * Scoped callback invoked with a staged temporary file created by
     * {@link #withTempFile(String, String, byte[], TempFileAction)}.
     *
     * @param <T> result type returned by the callback
     */
    @FunctionalInterface
    public interface TempFileAction<T> {

        /**
         * Processes the staged temporary file before it is deleted on scope exit.
         *
         * @param tempFile path of the staged temporary file
         * @return callback result
         * @throws IOException when reading or processing the temporary file fails
         */
        T apply(Path tempFile) throws IOException;
    }

    /** Factory creating a sibling temporary file inside the destination directory. */
    @FunctionalInterface
    public interface TempFileFactory {

        /**
         * Creates a new empty temporary file in {@code directory}.
         *
         * @param directory destination parent directory
         * @return path of the newly created temporary file
         * @throws IOException when the temporary file cannot be created
         */
        Path create(Path directory) throws IOException;
    }

    /** Optional validation hooks invoked immediately before and after replacing the target file. */
    public interface PublishHook {

        /** No-op hook that performs no additional checks. */
        PublishHook NOOP = new PublishHook() {};

        /**
         * Runs after {@code staged} is written and forced, before it replaces {@code target}.
         *
         * @param staged temporary file ready to be published
         * @param target destination file path
         * @throws IOException to abort publication before modifying {@code target}
         */
        default void beforePublish(final Path staged, final Path target) throws IOException {}

        /**
         * Runs immediately after {@code target} has been replaced.
         *
         * @param target published destination file path
         * @throws IOException when post-publication verification fails
         */
        default void afterPublish(final Path target) throws IOException {}
    }

    @FunctionalInterface
    interface FileMover {
        void move(Path source, Path target, StandardCopyOption... options) throws IOException;
    }
}
