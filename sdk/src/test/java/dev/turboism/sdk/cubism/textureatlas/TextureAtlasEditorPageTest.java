package dev.turboism.sdk.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

class TextureAtlasEditorPageTest {

    @Test
    void estimatesRgbaVramBytesAndMegabytesAcrossPageSizes() {
        final TextureAtlasEditorPage page512 = new TextureAtlasEditorPage(0, "512", 512, 512, true, List.of());
        assertEquals(512L * 512L * 4L, page512.estimatedRgbaVramBytes());
        assertEquals(1.0, page512.estimatedRgbaVramMegabytes(), 1e-9);

        final TextureAtlasEditorPage page1024 = new TextureAtlasEditorPage(1, "1024", 1024, 1024, false, List.of());
        assertEquals(1024L * 1024L * 4L, page1024.estimatedRgbaVramBytes());
        assertEquals(4.0, page1024.estimatedRgbaVramMegabytes(), 1e-9);

        final TextureAtlasEditorPage page2048 = new TextureAtlasEditorPage(2, "2048", 2048, 2048, false, List.of());
        assertEquals(2048L * 2048L * 4L, page2048.estimatedRgbaVramBytes());
        assertEquals(16.0, page2048.estimatedRgbaVramMegabytes(), 1e-9);

        final TextureAtlasEditorPage page4096 = new TextureAtlasEditorPage(3, "4096", 4096, 4096, false, List.of());
        assertEquals(4096L * 4096L * 4L, page4096.estimatedRgbaVramBytes());
        assertEquals(64.0, page4096.estimatedRgbaVramMegabytes(), 1e-9);

        final TextureAtlasEditorPage nonSquare =
                new TextureAtlasEditorPage(4, "2048x1024", 2048, 1024, false, List.of());
        assertEquals(2048L * 1024L * 4L, nonSquare.estimatedRgbaVramBytes());
        assertEquals(8.0, nonSquare.estimatedRgbaVramMegabytes(), 1e-9);
    }

    @Test
    void estimatesZeroVramForZeroDimensionPages() {
        final TextureAtlasEditorPage emptyBoth = new TextureAtlasEditorPage(0, "empty", 0, 0, false, List.of());
        assertEquals(0L, emptyBoth.estimatedRgbaVramBytes());
        assertEquals(0.0, emptyBoth.estimatedRgbaVramMegabytes(), 1e-9);

        final TextureAtlasEditorPage zeroWidth = new TextureAtlasEditorPage(1, "zeroW", 0, 2048, false, List.of());
        assertEquals(0L, zeroWidth.estimatedRgbaVramBytes());
        assertEquals(0.0, zeroWidth.estimatedRgbaVramMegabytes(), 1e-9);

        final TextureAtlasEditorPage zeroHeight = new TextureAtlasEditorPage(2, "zeroH", 2048, 0, false, List.of());
        assertEquals(0L, zeroHeight.estimatedRgbaVramBytes());
        assertEquals(0.0, zeroHeight.estimatedRgbaVramMegabytes(), 1e-9);
    }
}
