package dev.turboism.plugin.frameanimation.slice;

import dev.turboism.plugin.frameanimation.domain.FrameItem;
import dev.turboism.plugin.frameanimation.domain.PreparedFrame;
import dev.turboism.plugin.frameanimation.domain.SpriteSheetConfig;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * Slices a sprite sheet texture into a sequence of individual frame images.
 */
public final class SpriteSheetSlicer {

    private static final String THREAD_NAME = "frame-animation-sprite-sheet";
    private static final String FRAME_LABEL = "frame_%d_%s";

    private SpriteSheetSlicer() {}

    /**
     * Slices the given sprite sheet into an ordered list of {@link FrameItem}s.
     *
     * @param sheet the input sprite sheet image
     * @param config slice configuration (rows, columns, frame count, scan order)
     * @return non-empty list of extracted frames
     */
    public static List<FrameItem> slice(final BufferedImage sheet, final SpriteSheetConfig config) {
        return slice(sheet, config, () -> false, ignored -> {});
    }

    /**
     * Slices and losslessly pre-encodes the given sprite sheet in parallel into an ordered list of
     * {@link PreparedFrame}s.
     *
     * @param sheet the input sprite sheet image
     * @param config slice configuration (rows, columns, frame count, scan order)
     * @return non-empty list of prepared frames with pre-encoded PNG textures
     */
    public static List<PreparedFrame> prepare(final BufferedImage sheet, final SpriteSheetConfig config) {
        return prepare(sheet, config, () -> false, ignored -> {});
    }

    /**
     * Slices, budget-fits, and losslessly pre-encodes sprite sheet frames in parallel using a
     * bounded worker pool while preserving frame order, progress reporting, and cancellation.
     *
     * @param sheet the input sprite sheet image
     * @param config slice configuration (rows, columns, frame count, scan order)
     * @param cancelled cancellation signal checked before and during frame preparation
     * @param progress callback invoked with the completed frame count in order
     * @return ordered list of prepared frames with pre-encoded PNG textures
     */
    public static List<PreparedFrame> prepare(
            final BufferedImage sheet,
            final SpriteSheetConfig config,
            final BooleanSupplier cancelled,
            final IntConsumer progress) {
        Objects.requireNonNull(sheet, "sheet");
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(cancelled, "cancelled");
        Objects.requireNonNull(progress, "progress");

        final int sheetWidth = sheet.getWidth();
        final int sheetHeight = sheet.getHeight();
        if (sheetWidth <= 0 || sheetHeight <= 0) {
            throw new IllegalArgumentException("sheet dimensions must be positive");
        }

        final int rows = config.rows();
        final int columns = config.columns();
        final int targetCount = config.frameCount();
        final double stepX = (double) sheetWidth / columns;
        final double stepY = (double) sheetHeight / rows;

        return ParallelFramePreparation.runUnchecked(targetCount, THREAD_NAME, cancelled, progress, index -> {
            final int row = config.columnMajor() ? index % rows : index / columns;
            final int column = config.columnMajor() ? index / rows : index % columns;
            final FrameItem item = extractFrame(sheet, row, column, stepX, stepY, sheetWidth, sheetHeight, index);
            if (cancelled.getAsBoolean() || Thread.currentThread().isInterrupted()) {
                throw new CancellationException();
            }
            final String label = FRAME_LABEL.formatted(item.index(), item.name());
            final AuthorizedImageContent encoded = FrameImageProcessor.toAuthorizedImage(item.image(), label);
            return new PreparedFrame(item.name(), item.width(), item.height(), encoded);
        });
    }

    private static final int FIRST = 0;

    /**
     * Reports each extracted frame and permits cancellation between frames.
     *
     * @param sheet the sheet
     * @param config the config
     * @param cancelled the cancelled
     * @param progress the progress
     * @return the slice
     */
    public static List<FrameItem> slice(
            final BufferedImage sheet,
            final SpriteSheetConfig config,
            final BooleanSupplier cancelled,
            final IntConsumer progress) {
        Objects.requireNonNull(sheet, "sheet");
        Objects.requireNonNull(config, "config");

        final int sheetWidth = sheet.getWidth();
        final int sheetHeight = sheet.getHeight();
        if (sheetWidth <= 0 || sheetHeight <= 0) {
            throw new IllegalArgumentException("sheet dimensions must be positive");
        }

        final int rows = config.rows();
        final int columns = config.columns();
        final int targetCount = config.frameCount();
        final double stepX = (double) sheetWidth / columns;
        final double stepY = (double) sheetHeight / rows;

        final List<FrameItem> frames = new ArrayList<>(targetCount);
        for (int index = FIRST; index < targetCount; index++) {
            if (cancelled.getAsBoolean()) throw new CancellationException();
            final int row = config.columnMajor() ? index % rows : index / columns;
            final int column = config.columnMajor() ? index / rows : index % columns;
            frames.add(extractFrame(sheet, row, column, stepX, stepY, sheetWidth, sheetHeight, index));
            progress.accept(frames.size());
        }

        return List.copyOf(frames);
    }

    private static FrameItem extractFrame(
            final BufferedImage sheet,
            final int r,
            final int c,
            final double stepX,
            final double stepY,
            final int sheetWidth,
            final int sheetHeight,
            final int index) {
        final int x0 = (int) Math.round(c * stepX);
        final int x1 = Math.min((int) Math.round((c + 1) * stepX), sheetWidth);
        final int y0 = (int) Math.round(r * stepY);
        final int y1 = Math.min((int) Math.round((r + 1) * stepY), sheetHeight);

        final int w = Math.max(1, x1 - x0);
        final int h = Math.max(1, y1 - y0);

        final BufferedImage cropped = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g2 = cropped.createGraphics();
        try {
            g2.drawImage(sheet, 0, 0, w, h, x0, y0, x0 + w, y0 + h, null);
        } finally {
            g2.dispose();
        }

        return new FrameItem(index, "Frame_" + index, cropped);
    }
}
