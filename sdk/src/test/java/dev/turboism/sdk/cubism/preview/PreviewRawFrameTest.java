package dev.turboism.sdk.cubism.preview;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.action.UiActionEvent;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.PanelView;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class PreviewRawFrameTest {

    @Test
    void enforcesDimensionLengthAndMaxByteBoundsAndCopiesDefensively() {
        final byte[] input = {1, 2, 3, 4, 5, 6};
        final PreviewRawFrame frame = new PreviewRawFrame(2, 1, PreviewRawFrame.PixelFormat.RGB, input);
        input[0] = 99;
        assertEquals(1, frame.pixels()[0], "constructor must copy pixel buffer defensively");

        final byte[] copy = frame.pixels();
        copy[1] = 88;
        assertEquals(2, frame.pixels()[1], "accessor must return a defensive copy");

        assertThrows(
                IllegalArgumentException.class,
                () -> new PreviewRawFrame(0, 1, PreviewRawFrame.PixelFormat.RGB, new byte[0]));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PreviewRawFrame(2, 1, PreviewRawFrame.PixelFormat.RGB, new byte[5]));
        assertThrows(
                IllegalArgumentException.class,
                () -> new PreviewRawFrame(8192, 4096, PreviewRawFrame.PixelFormat.RGBA, new byte[1]));
    }

    @Test
    void defaultCaptureRawFallsBackToDecodingPngFrame() throws Exception {
        final BufferedImage image = new BufferedImage(2, 1, BufferedImage.TYPE_INT_RGB);
        image.setRGB(0, 0, 0xFF102030);
        image.setRGB(1, 0, 0xFF405060);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        final byte[] png = out.toByteArray();

        final PreviewFrameSource pngOnlySource = new PreviewFrameSource() {
            @Override
            public String surfaceId() {
                return "test.surface";
            }

            @Override
            public int width() {
                return 2;
            }

            @Override
            public int height() {
                return 1;
            }

            @Override
            public CompletionStage<PreviewFrame> capture() {
                return CompletableFuture.completedFuture(new PreviewFrame(2, 1, png));
            }

            @Override
            public Registration attachControls(
                    final PanelView content, final BiConsumer<String, Optional<UiActionEvent>> actionIds) {
                return () -> {};
            }

            @Override
            public void updateControls(final PanelView content) {}

            @Override
            public void close() {}
        };

        final PreviewRawFrame raw =
                pngOnlySource.captureRaw().toCompletableFuture().get(5, TimeUnit.SECONDS);
        assertEquals(2, raw.width());
        assertEquals(1, raw.height());
        assertEquals(PreviewRawFrame.PixelFormat.RGB, raw.format());
        assertArrayEquals(new byte[] {0x10, 0x20, 0x30, 0x40, 0x50, 0x60}, raw.pixels());
    }
}
