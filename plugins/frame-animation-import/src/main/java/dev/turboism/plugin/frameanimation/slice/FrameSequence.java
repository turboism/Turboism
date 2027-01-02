package dev.turboism.plugin.frameanimation.slice;

import dev.turboism.plugin.frameanimation.domain.PreparedFrame;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import javax.imageio.ImageIO;

/** Prepares independent textures in input order with bounded raster memory. */
public final class FrameSequence {
    private static final String THREAD_NAME = "frame-animation-image";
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
        return ParallelFramePreparation.run(
                files.size(), THREAD_NAME, cancelled, progress, index -> read(files.get(index)));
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
