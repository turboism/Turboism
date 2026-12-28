package dev.turboism.plugin.frameanimation.slice;

import dev.turboism.plugin.frameanimation.domain.PreparedFrame;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.concurrent.Executors;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import javax.imageio.ImageIO;

/** Prepares independent textures in input order with bounded raster memory. */
public final class FrameSequence {
    private static final int MAX_WORKERS = 6;
    private static final int HEAP_SHARES_PER_WORKER = 6;
    private static final String THREAD_NAME = "frame-animation-image";
    private static final int FIRST = 0;
    private static final int STEP = 1;
    private static final String BAD_IMAGE = "Cannot read frame %s";

    private FrameSequence() {}

    /**
     * Preserves canvas dimensions when the texture budget requires a smaller image.
     *
     * @param files the files
     * @param cancelled the cancelled
     * @param progress the progress
     * @return the prepare
     * @throws java.io.IOException if an error occurs
     */
    public static List<PreparedFrame> prepare(List<File> files, BooleanSupplier cancelled, IntConsumer progress)
            throws IOException {
        if (files.isEmpty()) return List.of();
        final Runtime runtime = Runtime.getRuntime();
        final long headroom = runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory();
        final int memoryLimit =
                (int) (headroom / AuthorizedImageContent.MAX_BOUNDED_RGBA_BYTES / HEAP_SHARES_PER_WORKER);
        final int cpuLimit = Math.min(MAX_WORKERS, runtime.availableProcessors() - STEP);
        final int concurrency = Math.max(STEP, Math.min(files.size(), Math.min(cpuLimit, memoryLimit)));
        final var workers = Executors.newFixedThreadPool(concurrency, task -> {
            final Thread thread = new Thread(task, THREAD_NAME);
            thread.setDaemon(true);
            return thread;
        });
        try {
            final var tasks = new OrderedTasks<PreparedFrame>(workers);
            final var frames = new ArrayList<PreparedFrame>(files.size());
            int next = FIRST;
            while (frames.size() < files.size()) {
                if (cancelled.getAsBoolean()) throw new CancellationException();
                while (next < files.size() && tasks.size() < concurrency) {
                    final File file = files.get(next++);
                    tasks.submit(() -> read(file));
                }
                frames.add(tasks.take());
                if (cancelled.getAsBoolean()) throw new CancellationException();
                progress.accept(frames.size());
            }
            return List.copyOf(frames);
        } finally {
            workers.shutdownNow();
        }
    }

    private static PreparedFrame read(File file) throws IOException {
        final BufferedImage image;
        try {
            image = ImageIO.read(file);
        } catch (IOException failure) {
            throw new IOException(BAD_IMAGE.formatted(file.getName()), failure);
        }
        if (image == null) throw new IOException(BAD_IMAGE.formatted(file.getName()));
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
        return new PreparedFrame(
                file.getName(),
                image.getWidth(),
                image.getHeight(),
                FrameImageProcessor.toAuthorizedImage(image, file.getName()));
    }
}
