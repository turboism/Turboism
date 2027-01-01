package dev.turboism.plugin.physicsgifrecorder.encoder;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;

/**
 * Disk-backed GIF sequence encoding and bounded Gifsicle optimization.
 *
 * <p>Both halves are plugin-owned policy: the frame delay distribution, the color/resize ladder and
 * the bounded wait on the external optimizer are feature decisions, not framework ones. The class
 * reports failures as {@link IOException} so its caller owns the user-visible message.</p>
 */
public final class GifFrameEncoder implements AutoCloseable {

    /** Optimization attempts before the encoder gives up on the requested size limit. */
    private static final int MAX_OPTIMIZATION_STEPS = 24;

    /** Bound on one external optimizer run; a hung Gifsicle must not wedge the recording thread. */
    private static final long OPTIMIZER_TIMEOUT_SECONDS = 60L;

    private final ImageWriter writer =
            ImageIO.getImageWritersByFormatName("gif").next();
    private final ImageWriteParam writeParam;
    private final ImageOutputStream stream;
    private final int fps;
    private int frames;
    private IIOMetadata cachedMetadata;
    private String cachedFormat;
    private IIOMetadataNode cachedRoot;
    private IIOMetadataNode cachedControl;
    private IIOMetadataNode cachedExtensions;
    private int cachedImageType = -1;
    private int lastDelayCentiseconds = -1;

    /**
     * Opens a new GIF sequence encoder writing to {@code destination}.
     *
     * @param destination output GIF file path
     * @param fps target frames per second
     * @throws IOException when the output stream cannot be initialized
     */
    public GifFrameEncoder(final Path destination, final int fps) throws IOException {
        this.fps = fps;
        writeParam = writer.getDefaultWriteParam();
        stream = ImageIO.createImageOutputStream(destination.toFile());
        writer.setOutput(stream);
        writer.prepareWriteSequence(null);
    }

    /**
     * Appends one rendered frame to the GIF sequence.
     *
     * @param image frame image to write
     * @throws IOException when writing the frame fails
     */
    public void append(final BufferedImage image) throws IOException {
        // GIF stores centiseconds. Distribute rounding so 30 FPS remains 3 seconds per 90 frames.
        final int delayCentiseconds = (int) (Math.round((frames + 1) * 100.0 / fps) - Math.round(frames * 100.0 / fps));
        if (cachedMetadata == null || image.getType() != cachedImageType) {
            cachedMetadata =
                    writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(image), writeParam);
            cachedFormat = cachedMetadata.getNativeMetadataFormatName();
            cachedRoot = (IIOMetadataNode) cachedMetadata.getAsTree(cachedFormat);
            cachedControl = (IIOMetadataNode)
                    cachedRoot.getElementsByTagName("GraphicControlExtension").item(0);
            cachedControl.setAttribute("disposalMethod", "none");
            cachedExtensions = null;
            cachedImageType = image.getType();
            lastDelayCentiseconds = -1;
        }
        boolean metadataDirty = false;
        if (frames == 0) {
            final var extensions = new IIOMetadataNode("ApplicationExtensions");
            final var loop = new IIOMetadataNode("ApplicationExtension");
            loop.setAttribute("applicationID", "NETSCAPE");
            loop.setAttribute("authenticationCode", "2.0");
            loop.setUserObject(new byte[] {1, 0, 0});
            extensions.appendChild(loop);
            cachedRoot.appendChild(extensions);
            cachedExtensions = extensions;
            metadataDirty = true;
        } else if (cachedExtensions != null) {
            cachedRoot.removeChild(cachedExtensions);
            cachedExtensions = null;
            metadataDirty = true;
        }
        if (delayCentiseconds != lastDelayCentiseconds) {
            cachedControl.setAttribute("delayTime", Integer.toString(delayCentiseconds));
            lastDelayCentiseconds = delayCentiseconds;
            metadataDirty = true;
        }
        if (metadataDirty) {
            cachedMetadata.setFromTree(cachedFormat, cachedRoot);
        }
        writer.writeToSequence(new IIOImage(image, null, cachedMetadata), writeParam);
        frames++;
    }

    @Override
    public void close() throws IOException {
        try {
            writer.endWriteSequence();
        } finally {
            writer.dispose();
            stream.close();
        }
    }

    /**
     * Encodes staged lossless PNG frames into an animated GIF, flattening transparency onto
     * {@code backgroundColor} and optionally running Gifsicle to meet {@code maxBytes}.
     *
     * <p>When {@code maxBytes == Long.MAX_VALUE}, frames are flattened, resized and encoded directly
     * into {@code output} without invoking Gifsicle. Otherwise, Gifsicle availability is verified
     * first so a missing binary fails immediately while the staged PNG frames remain intact for
     * retrying or switching formats.</p>
     *
     * @param pngFrames ordered staged PNG frame files, never {@code null} or empty
     * @param fps recording frame rate
     * @param executable Gifsicle executable path when {@code maxBytes != Long.MAX_VALUE}
     * @param output destination GIF file, never {@code null}
     * @param maxBytes size ceiling in bytes, or {@link Long#MAX_VALUE} when optimization is off
     * @param width requested output width in pixels
     * @param height requested output height in pixels
     * @param backgroundColor matte color used to flatten alpha
     * @throws IOException when frames cannot be read/encoded or Gifsicle fails
     * @throws InterruptedException when the calling thread is interrupted
     */
    public static void exportFromPngFrames(
            final List<Path> pngFrames,
            final int fps,
            final String executable,
            final Path output,
            final long maxBytes,
            final int width,
            final int height,
            final Color backgroundColor)
            throws IOException, InterruptedException {
        exportFromPngFrames(pngFrames, fps, executable, output, maxBytes, width, height, backgroundColor, null);
    }

    /**
     * Encodes staged lossless PNG frames into an animated GIF, flattening transparency onto
     * {@code backgroundColor} and optionally running Gifsicle to meet {@code maxBytes}, reporting
     * frame encoding and optimization step progress to {@code progress} when provided.
     *
     * @param pngFrames ordered staged PNG frame files, never {@code null} or empty
     * @param fps recording frame rate
     * @param executable Gifsicle executable path when {@code maxBytes != Long.MAX_VALUE}
     * @param output destination GIF file, never {@code null}
     * @param maxBytes size ceiling in bytes, or {@link Long#MAX_VALUE} when optimization is off
     * @param width requested output width in pixels
     * @param height requested output height in pixels
     * @param backgroundColor matte color used to flatten alpha
     * @param progress optional progress listener invoked synchronously on each frame and step
     * @throws IOException when frames cannot be read/encoded or Gifsicle fails
     * @throws InterruptedException when the calling thread is interrupted
     */
    public static void exportFromPngFrames(
            final List<Path> pngFrames,
            final int fps,
            final String executable,
            final Path output,
            final long maxBytes,
            final int width,
            final int height,
            final Color backgroundColor,
            final ExportProgressListener progress)
            throws IOException, InterruptedException {
        Objects.requireNonNull(pngFrames, "pngFrames");
        Objects.requireNonNull(output, "output");
        if (pngFrames.isEmpty()) {
            throw new IOException("recorded animation has no frames");
        }
        final Color matte = backgroundColor != null ? backgroundColor : Color.WHITE;
        if (maxBytes == Long.MAX_VALUE) {
            encodePngFramesToGif(pngFrames, fps, output, width, height, matte, progress);
            return;
        }
        if (Thread.currentThread().isInterrupted()) {
            throw new InterruptedException();
        }
        verifyExecutable(executable);
        Path intermediateGif = null;
        try {
            final Path parent = output.toAbsolutePath().getParent();
            intermediateGif = parent != null
                    ? Files.createTempFile(parent, ".turboism-physics-raw-", ".gif")
                    : Files.createTempFile("turboism-physics-raw-", ".gif");
            final BufferedImage first = FrameImageProcessor.readPng(pngFrames.get(0));
            encodePngFramesToGif(pngFrames, fps, intermediateGif, first.getWidth(), first.getHeight(), matte, progress);
            optimize(executable, intermediateGif, output, maxBytes, width, height, pngFrames.size(), progress);
        } finally {
            if (intermediateGif != null) {
                try {
                    Files.deleteIfExists(intermediateGif);
                } catch (IOException ignored) {
                    // Best-effort cleanup of intermediate GIF.
                }
            }
        }
    }

    private static void encodePngFramesToGif(
            final List<Path> pngFrames,
            final int fps,
            final Path destination,
            final int targetWidth,
            final int targetHeight,
            final Color backgroundColor,
            final ExportProgressListener progress)
            throws IOException, InterruptedException {
        final int total = pngFrames.size();
        try (var encoder = new GifFrameEncoder(destination, fps)) {
            OrderedParallelFramePipeline.processInOrder(
                    pngFrames,
                    (index, framePath) -> {
                        final BufferedImage decoded = FrameImageProcessor.readPng(framePath);
                        return FrameImageProcessor.prepare(decoded, targetWidth, targetHeight, false, backgroundColor);
                    },
                    (index, flattened) -> {
                        encoder.append(flattened);
                        if (progress != null) {
                            progress.onProgress(ExportProgressListener.Phase.ENCODING, index + 1, total);
                        }
                    });
        }
    }

    /**
     * Optimizes or rescales a recorded GIF to fit within the requested size ceiling.
     *
     * @param executable Gifsicle executable path
     * @param source recorded source GIF path
     * @param output destination GIF path
     * @param maxBytes maximum output size in bytes, or {@link Long#MAX_VALUE} to skip optimization
     * @param width target width in pixels
     * @param height target height in pixels
     * @param frameCount expected frame count
     * @throws IOException when optimization or verification fails
     * @throws InterruptedException when the worker thread is interrupted
     */
    public static void optimize(
            final String executable,
            final Path source,
            final Path output,
            final long maxBytes,
            final int width,
            final int height,
            final int frameCount)
            throws IOException, InterruptedException {
        optimize(executable, source, output, maxBytes, width, height, frameCount, null);
    }

    /**
     * Optimizes or rescales a recorded GIF to fit within the requested size ceiling, reporting
     * Gifsicle step progress to {@code progress} when provided.
     *
     * @param executable Gifsicle executable path
     * @param source recorded source GIF path
     * @param output destination GIF path
     * @param maxBytes maximum output size in bytes, or {@link Long#MAX_VALUE} to skip optimization
     * @param width target width in pixels
     * @param height target height in pixels
     * @param frameCount expected frame count
     * @param progress optional progress listener invoked synchronously on each optimization step
     * @throws IOException when optimization or verification fails
     * @throws InterruptedException when the worker thread is interrupted
     */
    public static void optimize(
            final String executable,
            final Path source,
            final Path output,
            final long maxBytes,
            final int width,
            final int height,
            final int frameCount,
            final ExportProgressListener progress)
            throws IOException, InterruptedException {
        if (maxBytes == Long.MAX_VALUE) {
            // Optimization is off: the operator asked for this pixel size with no size ceiling, so
            // Gifsicle is not part of this export at all. Shelling out anyway made a machine without
            // Gifsicle unable to export any GIF, even though nothing needed optimizing.
            rescale(source, output, width, height, frameCount);
            return;
        }
        // Every attempt uses the original recording, avoiding cumulative quantization/resizing damage.
        for (int step = 0; step < MAX_OPTIMIZATION_STEPS; step++) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            if (progress != null) {
                progress.onProgress(ExportProgressListener.Phase.OPTIMIZING, step + 1, MAX_OPTIMIZATION_STEPS);
            }
            final double scale = step < 3 ? 1 : Math.pow(0.8, step - 2);
            final int colors = step == 0 ? 256 : step == 1 ? 128 : step < 10 ? 64 : 16;
            final List<String> command = List.of(
                    executable,
                    "--careful",
                    "--unoptimize",
                    "--optimize=3",
                    "--optimize=keep-empty",
                    "--colors=" + colors,
                    "--resize",
                    Math.max(1, (int) (width * scale)) + "x" + Math.max(1, (int) (height * scale)),
                    "--output",
                    output.toString(),
                    source.toString());
            run(command);
            if (Files.size(output) <= maxBytes) {
                try (var input = ImageIO.createImageInputStream(output.toFile())) {
                    final var reader =
                            ImageIO.getImageReadersByFormatName("gif").next();
                    try {
                        reader.setInput(input);
                        if (reader.getNumImages(true) != frameCount) throw new IOException("GIF frame count changed");
                    } finally {
                        reader.dispose();
                    }
                }
                return;
            }
        }
        throw new IOException("GIF cannot fit the requested size limit; increase the limit or reduce frame count.");
    }

    /**
     * Signals that the configured optimizer executable could not be started.
     *
     * <p>The caller turns this into actionable guidance, because "CreateProcess error=2" tells an
     * operator nothing and an unoptimized export needs no optimizer at all.</p>
     */
    public static final class OptimizerUnavailableException extends IOException {
        /** Configured optimizer executable path that could not be started. */
        private final String executable;

        OptimizerUnavailableException(final String executable, final IOException cause) {
            super("Gifsicle is not available: " + executable, cause);
            this.executable = executable;
        }

        /**
         * Returns the executable path that could not be started.
         *
         * @return configured optimizer executable
         */
        public String executable() {
            return executable;
        }
    }

    /**
     * Rewrites the recording at the requested pixel size without an external optimizer.
     *
     * <p>This is the unoptimized export path: the frames are resampled in-process, the delay
     * distribution and the loop extension are preserved, and no Gifsicle process is involved.</p>
     */
    private static void rescale(
            final Path source, final Path output, final int width, final int height, final int frameCount)
            throws IOException {
        if (matchesSourceDimensions(source, width, height)) {
            Files.copy(source, output, StandardCopyOption.REPLACE_EXISTING);
            return;
        }
        try (var input = ImageIO.createImageInputStream(source.toFile())) {
            final var reader = ImageIO.getImageReadersByFormatName("gif").next();
            try {
                reader.setInput(input);
                final ImageWriter writer =
                        ImageIO.getImageWritersByFormatName("gif").next();
                try (var stream = ImageIO.createImageOutputStream(output.toFile())) {
                    writer.setOutput(stream);
                    writer.prepareWriteSequence(null);
                    try {
                        for (int frame = 0; frame < frameCount; frame++) {
                            final BufferedImage image = reader.read(frame);
                            final BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                            final var graphics = scaled.createGraphics();
                            try {
                                graphics.setRenderingHint(
                                        java.awt.RenderingHints.KEY_INTERPOLATION,
                                        java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                                graphics.drawImage(image, 0, 0, width, height, null);
                            } finally {
                                graphics.dispose();
                            }
                            final var metadata = writer.getDefaultImageMetadata(
                                    javax.imageio.ImageTypeSpecifier.createFromRenderedImage(scaled),
                                    writer.getDefaultWriteParam());
                            final String format = metadata.getNativeMetadataFormatName();
                            final var root = (IIOMetadataNode) metadata.getAsTree(format);
                            final var control = (IIOMetadataNode) root.getElementsByTagName("GraphicControlExtension")
                                    .item(0);
                            final var sourceMetadata = (IIOMetadataNode)
                                    reader.getImageMetadata(frame).getAsTree(format);
                            final var sourceControl = (IIOMetadataNode) sourceMetadata
                                    .getElementsByTagName("GraphicControlExtension")
                                    .item(0);
                            control.setAttribute("delayTime", sourceControl.getAttribute("delayTime"));
                            control.setAttribute("disposalMethod", "none");
                            if (frame == 0) {
                                final var extensions = new IIOMetadataNode("ApplicationExtensions");
                                final var loop = new IIOMetadataNode("ApplicationExtension");
                                loop.setAttribute("applicationID", "NETSCAPE");
                                loop.setAttribute("authenticationCode", "2.0");
                                loop.setUserObject(new byte[] {1, 0, 0});
                                extensions.appendChild(loop);
                                root.appendChild(extensions);
                            }
                            metadata.setFromTree(format, root);
                            writer.writeToSequence(new IIOImage(scaled, null, metadata), writer.getDefaultWriteParam());
                        }
                    } finally {
                        writer.endWriteSequence();
                        writer.dispose();
                    }
                }
            } finally {
                reader.dispose();
            }
        }
    }

    private static boolean matchesSourceDimensions(final Path source, final int width, final int height)
            throws IOException {
        try (var input = ImageIO.createImageInputStream(source.toFile())) {
            final var reader = ImageIO.getImageReadersByFormatName("gif").next();
            try {
                reader.setInput(input);
                return reader.getWidth(0) == width && reader.getHeight(0) == height;
            } finally {
                reader.dispose();
            }
        }
    }

    /**
     * Verifies that the configured optimizer executable can be invoked.
     *
     * @param executable Gifsicle executable path
     * @throws IOException when the executable cannot be started or exits non-zero
     * @throws InterruptedException when interrupted while waiting
     */
    public static void verifyExecutable(final String executable) throws IOException, InterruptedException {
        run(List.of(executable, "--version"));
    }

    private static void run(final List<String> command) throws IOException, InterruptedException {
        final Process process;
        try {
            process = new ProcessBuilder(command)
                    .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD)
                    .start();
        } catch (IOException missing) {
            // The host reports a bare "CreateProcess error=2" here; name the actual problem instead.
            throw new OptimizerUnavailableException(command.get(0), missing);
        }
        try {
            if (!process.waitFor(OPTIMIZER_TIMEOUT_SECONDS, TimeUnit.SECONDS))
                throw new IOException("Gifsicle timed out");
            if (process.exitValue() != 0) throw new IOException("Gifsicle failed (exit " + process.exitValue() + ")");
        } finally {
            if (process.isAlive()) {
                process.destroyForcibly();
                process.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }
}
