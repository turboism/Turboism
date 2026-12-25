package dev.turboism.exportsettings;

import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.exec.RuntimeThreads;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import javax.imageio.ImageIO;

/**
 * Bounded event-driven parallel PNG encoder for dirty {@link ProtectedExportTexturePage} buffers.
 *
 * <p>Encodes each dirty page exactly once on background worker threads using a bounded
 * {@link ExecutorService} capped at {@code min(availableProcessors, dirtyPageCount)}. Any single
 * page failure cancels remaining tasks and propagates an {@link IOException} so the orchestrator
 * triggers its standard session rollback and staging cleanup.</p>
 */
final class ProtectedExportTextureEncoder {

    private static final String PNG_FORMAT = "PNG";
    private static final String WORKER_THREAD_PREFIX = RuntimeThreads.THREAD_NAME_PREFIX + "-protected-export-png";

    /** Pluggable single-page PNG writer seam for deterministic unit testing. */
    @FunctionalInterface
    interface PngWriter {
        void write(Path path, int width, int height, int[] argb) throws IOException;
    }

    static final PngWriter IMAGE_IO_WRITER = (path, width, height, argb) -> {
        final Path parent = path.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, width, height, argb, 0, width);
        if (!ImageIO.write(image, PNG_FORMAT, path.toFile())) {
            throw new IOException("Failed to encode PNG texture: " + path);
        }
    };

    private ProtectedExportTextureEncoder() {}

    /** Encodes every dirty loaded texture page to disk in parallel using {@link ImageIO}. */
    static void writeDirtyPages(final List<ProtectedExportTexturePage> pages) throws IOException {
        writeDirtyPages(pages, IMAGE_IO_WRITER);
    }

    /** Encodes every dirty loaded texture page to disk in parallel using {@code writer}. */
    static void writeDirtyPages(final List<ProtectedExportTexturePage> pages, final PngWriter writer)
            throws IOException {
        Objects.requireNonNull(pages, "pages");
        Objects.requireNonNull(writer, "writer");
        final List<ProtectedExportTexturePage> dirtyPages = new ArrayList<>(pages.size());
        for (ProtectedExportTexturePage page : pages) {
            if (page != null && page.isDirty() && page.isLoaded()) {
                dirtyPages.add(page);
            }
        }
        if (dirtyPages.isEmpty()) {
            return;
        }
        final int workerCount = Math.max(1, Math.min(Runtime.getRuntime().availableProcessors(), dirtyPages.size()));
        if (dirtyPages.size() == 1 || workerCount == 1) {
            for (ProtectedExportTexturePage page : dirtyPages) {
                writeOne(page, writer);
            }
            return;
        }

        final ExecutorService executor = RuntimeThreads.fixedLane(
                workerCount, dirtyPages.size(), RuntimeThreads.daemonThreads(WORKER_THREAD_PREFIX));
        final List<CompletableFuture<Void>> futures = new ArrayList<>(dirtyPages.size());
        try {
            for (ProtectedExportTexturePage page : dirtyPages) {
                futures.add(CompletableFuture.runAsync(
                        () -> {
                            try {
                                writeOne(page, writer);
                            } catch (IOException failure) {
                                throw new CompletionException(failure);
                            }
                        },
                        executor));
            }
            for (CompletableFuture<Void> future : futures) {
                try {
                    future.join();
                } catch (CompletionException wrapped) {
                    cancelAll(futures);
                    throw unwrapFailure(wrapped.getCause());
                }
            }
        } finally {
            executor.shutdownNow();
        }
    }

    private static void writeOne(final ProtectedExportTexturePage page, final PngWriter writer) throws IOException {
        writer.write(page.path(), page.width(), page.height(), page.argb());
        page.markClean();
    }

    private static void cancelAll(final List<CompletableFuture<Void>> futures) {
        for (CompletableFuture<Void> future : futures) {
            future.cancel(true);
        }
    }

    private static IOException unwrapFailure(final Throwable cause) {
        if (cause == null) {
            return new IOException("PNG texture encoding failed");
        }
        FatalErrors.rethrowIfFatal(cause);
        if (cause instanceof IOException io) {
            return io;
        }
        if (cause instanceof RuntimeException runtime) {
            throw runtime;
        }
        return new IOException("PNG texture encoding failed: " + cause.getMessage(), cause);
    }
}
