package dev.turboism.update;

import dev.turboism.core.runtime.work.FatalErrors;
import java.io.IOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Cross-process serialization for helper transactions and framework cache writers. */
final class FrameworkUpdateLock implements AutoCloseable {
    private record OwnershipPermit(CompletableFuture<Void> released, Thread owner) {}

    // POSIX record locks belong to the process: closing ANY descriptor for a locked file can release
    // its locks. Serialize local contention before opening a second channel, not after tryLock fails.
    private static final ConcurrentHashMap<Path, OwnershipPermit> OWNED_FILES = new ConcurrentHashMap<>();

    private final Path file;
    private final OwnershipPermit permit;
    private final FileChannel channel;
    private final FileLock lock;
    private boolean closed;

    private FrameworkUpdateLock(
            final Path file, final OwnershipPermit permit, final FileChannel channel, final FileLock lock) {
        this.file = file;
        this.permit = permit;
        this.channel = channel;
        this.lock = lock;
    }

    static FrameworkUpdateLock acquire(final Path work) throws IOException {
        final Path lockFile = transactionLockFile(work);
        try {
            return acquireFile(lockFile);
        } catch (IOException failure) {
            throw new IOException("Could not acquire update transaction lock", failure);
        }
    }

    /**
     * Acquires the update transaction lock using an in-process completion signal and OS blocking
     * {@link FileChannel#lock()} with bounded cancellation, preserving POSIX same-process lock safety.
     */
    static FrameworkUpdateLock acquireBlocking(final Path work, final long timeoutMillis)
            throws IOException, InterruptedException {
        final Path lockFile = transactionLockFile(work);
        try {
            return acquireFileBlocking(lockFile, timeoutMillis);
        } catch (IOException failure) {
            throw new IOException("Could not acquire update transaction lock", failure);
        }
    }

    private static Path transactionLockFile(final Path work) throws IOException {
        final Path parent = work.toAbsolutePath().normalize().getParent();
        if (parent == null) throw new IOException("Update work directory needs a parent");
        FrameworkUpdateCache.installationAncestors(parent);
        Files.createDirectories(parent);
        FrameworkUpdateCache.installationAncestors(parent);
        return parent.resolve("helper-transaction.lock");
    }

    /** Acquires a lock file after the caller has validated its parent and any cache-specific ownership rules. */
    static FrameworkUpdateLock acquireFile(final Path requested) throws IOException {
        final Path file = canonicalLockPath(requested);
        final OwnershipPermit myPermit = new OwnershipPermit(new CompletableFuture<>(), Thread.currentThread());
        if (OWNED_FILES.putIfAbsent(file, myPermit) != null) {
            throw new IOException("Another in-process update operation holds this lock");
        }
        FileChannel channel = null;
        boolean transferred = false;
        try {
            channel = FileChannel.open(
                    file, StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
            final FileLock lock = channel.tryLock();
            if (lock == null) throw new IOException("Another update operation is active");
            final var acquired = new FrameworkUpdateLock(file, myPermit, channel, lock);
            transferred = true;
            return acquired;
        } catch (IOException | OverlappingFileLockException failure) {
            throw new IOException("Could not acquire framework update lock", failure);
        } finally {
            if (!transferred) {
                try {
                    if (channel != null) channel.close();
                } finally {
                    releasePermit(file, myPermit);
                }
            }
        }
    }

    private static FrameworkUpdateLock acquireFileBlocking(final Path requested, final long timeoutMillis)
            throws IOException, InterruptedException {
        final Path file = canonicalLockPath(requested);
        final long deadlineNanos = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(Math.max(0L, timeoutMillis));
        final OwnershipPermit myPermit = claimInProcessPermit(file, deadlineNanos);
        FileChannel channel = null;
        boolean transferred = false;
        try {
            channel = FileChannel.open(
                    file, StandardOpenOption.CREATE, StandardOpenOption.WRITE, LinkOption.NOFOLLOW_LINKS);
            FileLock lock = channel.tryLock();
            if (lock == null) {
                final long remainingNanos = deadlineNanos - System.nanoTime();
                if (remainingNanos <= 0L) {
                    throw new IOException("Another update operation is active");
                }
                lock = lockChannelBlocking(channel, remainingNanos);
            }
            final var acquired = new FrameworkUpdateLock(file, myPermit, channel, lock);
            transferred = true;
            return acquired;
        } catch (IOException | OverlappingFileLockException failure) {
            throw new IOException("Could not acquire framework update lock", failure);
        } finally {
            if (!transferred) {
                try {
                    if (channel != null) channel.close();
                } finally {
                    releasePermit(file, myPermit);
                }
            }
        }
    }

    private static Path canonicalLockPath(final Path requested) throws IOException {
        final Path absolute = requested.toAbsolutePath().normalize();
        final Path parent = absolute.getParent();
        if (parent == null) throw new IOException("Update lock file needs a parent");
        return parent.toRealPath().resolve(absolute.getFileName());
    }

    private static OwnershipPermit claimInProcessPermit(final Path file, final long deadlineNanos)
            throws IOException, InterruptedException {
        final OwnershipPermit myPermit = new OwnershipPermit(new CompletableFuture<>(), Thread.currentThread());
        while (true) {
            final OwnershipPermit holder = OWNED_FILES.putIfAbsent(file, myPermit);
            if (holder == null) {
                return myPermit;
            }
            if (holder.owner() == Thread.currentThread()) {
                throw new IOException("Current thread already holds this framework update lock");
            }
            final long remainingNanos = deadlineNanos - System.nanoTime();
            if (remainingNanos <= 0L) {
                throw new IOException("Another in-process update operation holds this lock");
            }
            try {
                holder.released().get(remainingNanos, TimeUnit.NANOSECONDS);
            } catch (TimeoutException timedOut) {
                throw new IOException("Timed out waiting for in-process framework update lock", timedOut);
            } catch (ExecutionException unreachable) {
                // OwnershipPermit futures are only ever completed normally with null.
            }
        }
    }

    private static FileLock lockChannelBlocking(final FileChannel openChannel, final long remainingNanos)
            throws IOException, InterruptedException {
        final CompletableFuture<FileLock> lockFuture = new CompletableFuture<>();
        final Thread locker = new Thread(
                () -> {
                    FileLock acquired = null;
                    try {
                        acquired = openChannel.lock();
                        if (!lockFuture.complete(acquired)) {
                            releaseQuietly(acquired);
                        }
                        acquired = null;
                    } catch (Throwable failure) {
                        FatalErrors.rethrowIfFatal(failure);
                        lockFuture.completeExceptionally(failure);
                    } finally {
                        if (acquired != null) {
                            releaseQuietly(acquired);
                        }
                    }
                },
                "turboism-update-lock-waiter");
        locker.setDaemon(true);
        locker.start();
        try {
            return lockFuture.get(remainingNanos, TimeUnit.NANOSECONDS);
        } catch (TimeoutException timedOut) {
            cancelBlockingLock(lockFuture, locker, openChannel);
            throw new IOException("Timed out waiting for framework update lock", timedOut);
        } catch (InterruptedException interrupted) {
            cancelBlockingLock(lockFuture, locker, openChannel);
            throw interrupted;
        } catch (ExecutionException failed) {
            final Throwable cause = failed.getCause();
            if (cause instanceof IOException io) throw io;
            if (cause instanceof OverlappingFileLockException overlap) {
                throw new IOException("Could not acquire framework update lock", overlap);
            }
            throw new IOException("Could not acquire framework update lock", cause);
        }
    }

    private static void cancelBlockingLock(
            final CompletableFuture<FileLock> lockFuture, final Thread locker, final FileChannel openChannel) {
        if (!lockFuture.cancel(false)
                && lockFuture.isDone()
                && !lockFuture.isCancelled()
                && !lockFuture.isCompletedExceptionally()) {
            releaseQuietly(lockFuture.getNow(null));
        }
        locker.interrupt();
        closeQuietly(openChannel);
    }

    private static void releasePermit(final Path file, final OwnershipPermit permit) {
        if (OWNED_FILES.remove(file, permit)) {
            permit.released().complete(null);
        }
    }

    private static void releaseQuietly(final FileLock lock) {
        if (lock == null) return;
        try {
            lock.release();
        } catch (IOException | RuntimeException ignored) {
            // Best-effort cleanup on timeout/cancellation.
        }
    }

    private static void closeQuietly(final FileChannel channel) {
        if (channel == null) return;
        try {
            channel.close();
        } catch (IOException | RuntimeException ignored) {
            // Best-effort cleanup on timeout/cancellation.
        }
    }

    @Override
    public synchronized void close() throws IOException {
        if (closed) return;
        closed = true;
        try {
            try {
                lock.release();
            } finally {
                channel.close();
            }
        } finally {
            releasePermit(file, permit);
        }
    }
}
