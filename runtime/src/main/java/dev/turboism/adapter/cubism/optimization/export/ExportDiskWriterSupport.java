package dev.turboism.adapter.cubism.optimization.export;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.resolver.HostTableHandleBinder;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodType;
import java.nio.file.Files;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;

/**
 * Writes the runtime export artifacts of one model to disk, concurrently where that pays off.
 *
 * <p>The host export loop materializes every artifact as a byte array before it touches disk, so
 * the whole payload is already in memory when the first file is written. Writing those artifacts
 * one after another therefore leaves the disk idle whenever a write blocks on the file system.
 * This support class collects the payload and writes it through one bounded daemon lane, keeping
 * the reported path order identical to the sequential host loop.</p>
 *
 * <p>The collector is deliberately split in two steps. {@link #enqueue(Object, File, byte[])}
 * records one artifact and {@link #flush()} writes the recorded artifacts once the host loop
 * finished. That split lets the patched host loop keep its own directory creation, path reporting,
 * and callback order untouched, and it keeps the per-artifact work on the calling thread free of
 * pool hand-offs.</p>
 *
 * <p>No output can be lost through the split: the host loop always reaches its flush point or
 * throws, and a throwing export is reported as a failed export by the caller. Repeated artifact
 * names keep the last payload only, so one target is never written twice at the same time.</p>
 */
public final class ExportDiskWriterSupport {

    private static final String TABLE = "export-support";
    private static final MethodType OBJECT_UNARY = MethodType.methodType(Object.class, Object.class);

    /** Artifact count below which the lane startup cannot pay back. */
    private static final int MIN_PARALLEL_FILES = 2;

    /** Payload size below which the file system cache absorbs the writes faster than a lane. */
    private static final long MIN_PARALLEL_BYTES = 512L * 1024L;

    /** Upper bound on writers, so a large model cannot flood the machine with blocked writers. */
    private static final int MAX_PARALLEL_WORKERS = 8;

    /** Bounded queue capacity for the shared writer lane before callers fall back inline. */
    private static final int WORKER_QUEUE_CAPACITY = 1024;

    /** Thread-name prefix of the writer lane. */
    private static final String WORKER_PREFIX = "export-disk-writer";

    private static final Duration WORKER_IDLE_KEEP_ALIVE = Duration.ofSeconds(30L);

    private static final int SINGLE_THREAD = 1;

    /** Artifacts recorded by the current export loop on this thread. */
    private static final ThreadLocal<List<Entry>> PENDING = new ThreadLocal<>();

    private static volatile PairHandles pairHandles;

    private ExportDiskWriterSupport() {}

    /**
     * Records one export artifact for the flush that follows the host export loop.
     *
     * <p>The sink argument keeps the replacement stack shape identical to the host byte-sink call
     * it replaces, and it is ignored: the host sink only forwards to a file writer.</p>
     *
     * @param sink host byte-sink singleton the patched call would have used
     * @param target resolved artifact file
     * @param bytes payload to write
     */
    public static void enqueue(final Object sink, final File target, final byte[] bytes) {
        if (target == null || bytes == null) {
            return;
        }
        List<Entry> pending = PENDING.get();
        if (pending == null) {
            pending = new ArrayList<>();
            PENDING.set(pending);
        }
        pending.add(new Entry(target, bytes));
    }

    /**
     * Writes every artifact recorded since the previous flush.
     *
     * <p>A flush takes ownership of the recorded batch before it touches the file system, so a
     * failed write can never leave artifacts behind for a later export to write twice.</p>
     */
    public static void flush() {
        final List<Entry> pending = PENDING.get();
        PENDING.remove();
        if (pending == null || pending.isEmpty()) {
            return;
        }
        writeEntries(pending, null);
    }

    /**
     * Discards any artifacts recorded on the current thread without writing them to disk.
     *
     * <p>Called on abnormal or early method exit so an aborted export cannot retain buffered
     * payloads or cause a later export on the same thread to write stale files.</p>
     */
    public static void discard() {
        PENDING.remove();
    }

    /**
     * Writes {@code pairs} below the directory of {@code baseFile}.
     *
     * <p>Each pair contributes one artifact. The reported paths follow the pair order exactly, so a
     * caller that publishes them observes the same sequence the sequential host loop produced.</p>
     *
     * @param baseFile host export target file whose directory roots the artifacts
     * @param pairs artifacts as {@code (name, bytes)} pairs
     * @param writtenPaths receiver for the absolute path of every written artifact, nullable
     */
    public static void writeFiles(final File baseFile, final List<?> pairs, final List<String> writtenPaths) {
        writeFiles(baseFile, pairs, writtenPaths, null);
    }

    /**
     * Writes {@code pairs} below the directory of {@code baseFile} using the supplied parallel lane.
     *
     * @param baseFile host export target file whose directory roots the artifacts
     * @param pairs artifacts as {@code (name, bytes)} pairs
     * @param writtenPaths receiver for the absolute path of every written artifact, nullable
     * @param lane executor service to use for parallel batches, or {@code null} for the shared lane
     */
    static void writeFiles(
            final File baseFile, final List<?> pairs, final List<String> writtenPaths, final ExecutorService lane) {
        if (pairs == null || pairs.isEmpty()) {
            return;
        }
        final File root = baseFile == null ? null : baseFile.getParentFile();
        final List<Entry> entries = new ArrayList<>(pairs.size());
        for (final Object pair : pairs) {
            final Entry entry = resolveEntry(root, pair);
            if (entry != null) {
                entries.add(entry);
            }
        }
        writeEntries(entries, writtenPaths, lane);
    }

    private static void writeEntries(final List<Entry> entries, final List<String> writtenPaths) {
        writeEntries(entries, writtenPaths, null);
    }

    private static void writeEntries(
            final List<Entry> entries, final List<String> writtenPaths, final ExecutorService lane) {
        if (entries.isEmpty()) {
            return;
        }
        final List<Entry> ordered = lastWritePerTarget(entries);
        createParentDirectories(ordered);
        if (shouldWriteInParallel(ordered)) {
            writeInParallel(ordered, lane != null ? lane : sharedWriterLane());
        } else {
            writeSequentially(ordered);
        }
        if (writtenPaths != null) {
            for (final Entry entry : entries) {
                writtenPaths.add(entry.target().getAbsolutePath());
            }
        }
    }

    /**
     * Keeps the last artifact per target so a repeated name cannot be written twice at once, while
     * the surviving entries keep the order of their first appearance.
     */
    private static List<Entry> lastWritePerTarget(final List<Entry> entries) {
        final Map<String, Entry> unique = new LinkedHashMap<>(entries.size());
        for (final Entry entry : entries) {
            unique.put(entry.target().getAbsolutePath(), entry);
        }
        return new ArrayList<>(unique.values());
    }

    private static boolean shouldWriteInParallel(final List<Entry> entries) {
        long totalBytes = 0L;
        for (final Entry entry : entries) {
            totalBytes += entry.bytes().length;
        }
        return isParallelEligible(entries.size(), totalBytes);
    }

    /**
     * States the batching contract: only a batch that is both wide enough and large enough pays back
     * the lane startup, and a single artifact never does.
     *
     * @param fileCount number of artifacts in the batch
     * @param totalBytes summed payload size of the batch
     * @return {@code true} when the batch must be written on the bounded lane
     */
    static boolean isParallelEligible(final int fileCount, final long totalBytes) {
        return fileCount >= MIN_PARALLEL_FILES
                && totalBytes >= MIN_PARALLEL_BYTES
                && Runtime.getRuntime().availableProcessors() > SINGLE_THREAD;
    }

    private static void createParentDirectories(final List<Entry> entries) {
        for (final Entry entry : entries) {
            final File parent = entry.target().getParentFile();
            if (parent != null) {
                parent.mkdirs();
            }
        }
    }

    private static void writeSequentially(final List<Entry> entries) {
        for (final Entry entry : entries) {
            writeEntry(entry);
        }
    }

    private static void writeInParallel(final List<Entry> entries, final ExecutorService lane) {
        final List<Future<?>> writes = new ArrayList<>(entries.size());
        try {
            for (final Entry entry : entries) {
                try {
                    writes.add(lane.submit(() -> writeEntry(entry)));
                } catch (RejectedExecutionException saturated) {
                    writeEntry(entry);
                }
            }
            Throwable failure = null;
            for (final Future<?> write : writes) {
                try {
                    if (Thread.interrupted()) {
                        throw new InterruptedException("Export disk writer interrupted");
                    }
                    write.get();
                } catch (ExecutionException failed) {
                    failure = FatalErrors.mergeForCleanup(failure, failed.getCause());
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    failure = FatalErrors.mergeForCleanup(failure, interrupted);
                    break;
                }
            }
            if (failure != null) {
                throw FatalErrors.propagate(failure);
            }
        } finally {
            for (final Future<?> write : writes) {
                if (!write.isDone()) {
                    write.cancel(true);
                }
            }
        }
    }

    /**
     * Returns the lazily initialized shared bounded daemon writer lane.
     *
     * @return shared bounded daemon executor for parallel export writes
     */
    static ThreadPoolExecutor sharedWriterLane() {
        return SharedWriterLane.INSTANCE;
    }

    private static ThreadPoolExecutor createWriterLane() {
        final int workers = Math.min(
                MAX_PARALLEL_WORKERS,
                Math.max(SINGLE_THREAD, Runtime.getRuntime().availableProcessors()));
        return RuntimeThreads.boundedElasticLane(
                workers,
                WORKER_QUEUE_CAPACITY,
                WORKER_IDLE_KEEP_ALIVE,
                RuntimeThreads.daemonThreads(
                        WORKER_PREFIX, RuntimeThreads.contextClassLoader(ExportDiskWriterSupport.class)));
    }

    private static void writeEntry(final Entry entry) {
        try {
            Files.write(entry.target().toPath(), entry.bytes());
        } catch (IOException failure) {
            throw new UncheckedIOException("Turboism cannot write export artifact: " + entry.target(), failure);
        }
    }

    private static Entry resolveEntry(final File root, final Object pair) {
        if (pair instanceof Entry entry) {
            return entry;
        }
        if (pair == null) {
            return null;
        }
        final PairHandles handles = resolvePairHandles(pair.getClass());
        try {
            final Object name = handles.name.invokeExact(pair);
            final Object bytes = handles.bytes.invokeExact(pair);
            if (name == null || !(bytes instanceof byte[] payload)) {
                return null;
            }
            return new Entry(new File(root, name.toString()), payload);
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            throw FatalErrors.propagate(failure);
        }
    }

    private static PairHandles resolvePairHandles(final Class<?> pairClass) {
        PairHandles cached = pairHandles;
        if (cached != null && cached.owner == pairClass) {
            return cached;
        }
        synchronized (ExportDiskWriterSupport.class) {
            cached = pairHandles;
            if (cached != null && cached.owner == pairClass) {
                return cached;
            }
            cached = new PairHandles(pairClass);
            pairHandles = cached;
            return cached;
        }
    }

    /** Lazy holder for the shared bounded daemon writer lane. */
    private static final class SharedWriterLane {
        private static final ThreadPoolExecutor INSTANCE = createWriterLane();

        private SharedWriterLane() {}
    }

    /** One resolved export artifact. */
    private record Entry(File target, byte[] bytes) {}

    /** Accessors that read a stored {@code (name, bytes)} pair. */
    private static final class PairHandles {
        private final Class<?> owner;
        private final MethodHandle name;
        private final MethodHandle bytes;

        PairHandles(final Class<?> owner) {
            this.owner = owner;
            try {
                final HostTableHandleBinder binder = HostTableHandleBinder.forLoader(TABLE, owner.getClassLoader());
                this.name = binder.virtual(owner, "pair.getFirst", OBJECT_UNARY);
                this.bytes = binder.virtual(owner, "pair.getSecond", OBJECT_UNARY);
            } catch (ReflectiveOperationException | RuntimeException absent) {
                throw new IllegalStateException("Turboism cannot read export artifact pairs", absent);
            }
        }
    }
}
