package dev.turboism.plugin.frameanimation.slice;

import dev.turboism.plugin.frameanimation.domain.AtlasFrame;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import java.awt.Graphics2D;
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

/** Bounded decode and encode queues preserve sequence order without retaining full input rasters. */
public final class SequenceAtlas {
    private static final int MAX_WORKERS = 6;
    private static final int HEAP_SHARES_PER_WORKER = 6;
    private static final int MAX_PENDING_PAGES = 2;
    private static final String THREAD_NAME = "frame-animation-image";
    private static final int PAGE_EDGE = 4096;
    private static final int GAP = 2;
    private static final int FIRST = 0;
    private static final int STEP = 1;
    private static final String PAGE_NAME = "%.200s_%04d.png";
    private static final String BAD_IMAGE = "Cannot read frame %s";
    private static final String TOO_LARGE = "Frame exceeds atlas dimensions: %s";

    private SequenceAtlas() {}

    /** Packs frames in input order and reports progress until cancellation or completion. */
    public static List<AtlasFrame> prepare(
            List<File> files, String label, BooleanSupplier cancelled, IntConsumer progress) throws IOException {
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
            return assemble(
                    files,
                    label,
                    cancelled,
                    progress,
                    concurrency,
                    new OrderedTasks<>(workers),
                    new OrderedTasks<>(workers));
        } finally {
            workers.shutdownNow();
        }
    }

    private static List<AtlasFrame> assemble(
            List<File> files,
            String label,
            BooleanSupplier cancelled,
            IntConsumer progress,
            int concurrency,
            OrderedTasks<Tile> tiles,
            OrderedTasks<List<AtlasFrame>> pages)
            throws IOException {
        final List<AtlasFrame> frames = new ArrayList<>(files.size());
        Page page = null;
        int next = FIRST;
        for (int index = FIRST; index < files.size(); index++) {
            if (cancelled.getAsBoolean()) throw new CancellationException();
            while (next < files.size() && tiles.size() < concurrency) {
                final File file = files.get(next++);
                tiles.submit(() -> read(file));
            }
            final Tile tile = tiles.take();
            if (page != null && !page.accepts(tile)) {
                enqueue(pages, frames, page, label);
                page = null;
            }
            if (page == null) {
                page = new Page(tile, files.size() - index, index);
            }
            page.add(tile.image(), tile.name());
            if (page.full() || index + STEP == files.size()) {
                if (cancelled.getAsBoolean()) throw new CancellationException();
                enqueue(pages, frames, page, label);
                page = null;
            }
            if (index + STEP < files.size()) progress.accept(index + STEP);
        }
        while (pages.size() > FIRST) {
            if (cancelled.getAsBoolean()) throw new CancellationException();
            frames.addAll(pages.take());
        }
        progress.accept(frames.size());
        return List.copyOf(frames);
    }

    private static void enqueue(OrderedTasks<List<AtlasFrame>> pages, List<AtlasFrame> frames, Page page, String label)
            throws IOException {
        if (pages.size() >= MAX_PENDING_PAGES) frames.addAll(pages.take());
        pages.submit(() -> page.finish(label));
    }

    private record Tile(String name, int width, int height, BufferedImage image) {}

    private static Tile read(File file) throws IOException {
        final BufferedImage image;
        try {
            image = ImageIO.read(file);
        } catch (IOException failure) {
            throw new IOException(BAD_IMAGE.formatted(file.getName()), failure);
        }
        if (image == null) throw new IOException(BAD_IMAGE.formatted(file.getName()));
        if (Thread.currentThread().isInterrupted()) throw new CancellationException();
        return new Tile(
                file.getName(), image.getWidth(), image.getHeight(), FrameImageProcessor.fitWithinBudget(image));
    }

    private static final class Page {
        private final List<String> names = new ArrayList<>();
        private final BufferedImage pixels;
        private final int width;
        private final int height;
        private final int tileWidth;
        private final int tileHeight;
        private final int columns;
        private final int capacity;
        private final int firstIndex;

        Page(Tile tile, int remaining, int firstIndex) throws IOException {
            this.firstIndex = firstIndex;
            width = tile.width();
            height = tile.height();
            tileWidth = tile.image().getWidth();
            tileHeight = tile.image().getHeight();
            if (tileWidth > PAGE_EDGE || tileHeight > PAGE_EDGE)
                throw new IOException(TOO_LARGE.formatted(tile.name()));
            columns = Math.min(remaining, (PAGE_EDGE + GAP) / (tileWidth + GAP));
            final int rows = Math.min(STEP + (remaining - STEP) / columns, (PAGE_EDGE + GAP) / (tileHeight + GAP));
            capacity = rows * columns;
            pixels = new BufferedImage(
                    columns * (tileWidth + GAP) - GAP, rows * (tileHeight + GAP) - GAP, BufferedImage.TYPE_INT_ARGB);
        }

        boolean accepts(Tile tile) {
            return tile.width() == width && tile.height() == height;
        }

        boolean full() {
            return names.size() == capacity;
        }

        int x(int index) {
            return index % columns * (tileWidth + GAP);
        }

        int y(int index) {
            return index / columns * (tileHeight + GAP);
        }

        void add(BufferedImage tile, String name) {
            final Graphics2D graphics = pixels.createGraphics();
            try {
                graphics.drawImage(tile, x(names.size()), y(names.size()), null);
            } finally {
                graphics.dispose();
            }
            names.add(name);
        }

        List<AtlasFrame> finish(String label) {
            final List<AtlasFrame> frames = new ArrayList<>(names.size());
            final int usedWidth = x(Math.min(names.size(), columns) - STEP) + tileWidth;
            final int usedHeight = y(names.size() - STEP) + tileHeight;
            final BufferedImage used = pixels.getSubimage(FIRST, FIRST, usedWidth, usedHeight);
            final AuthorizedImageContent grant = AuthorizedImageContent.ofDimensionsBounded(
                    FrameImageProcessor.toPngBytes(used),
                    PAGE_NAME.formatted(label, firstIndex),
                    usedWidth,
                    usedHeight);
            for (int index = FIRST; index < names.size(); index++) {
                frames.add(new AtlasFrame(
                        names.get(index), width, height, grant, x(index), y(index), tileWidth, tileHeight));
            }
            return frames;
        }
    }
}
