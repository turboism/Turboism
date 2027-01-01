package dev.turboism.plugin.frameanimation.slice;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.frameanimation.domain.FrameItem;
import dev.turboism.plugin.frameanimation.domain.PreparedFrame;
import dev.turboism.plugin.frameanimation.domain.SpriteSheetConfig;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class SpriteSheetSlicerTest {

    @Test
    void slicesSyntheticGridCorrectly() {
        final BufferedImage sheet = new BufferedImage(200, 100, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g2 = sheet.createGraphics();
        try {
            g2.setColor(Color.RED);
            g2.fillRect(0, 0, 100, 100);
            g2.setColor(Color.BLUE);
            g2.fillRect(100, 0, 100, 100);
        } finally {
            g2.dispose();
        }

        final SpriteSheetConfig config = SpriteSheetConfig.of(1, 2);
        final List<FrameItem> frames = SpriteSheetSlicer.slice(sheet, config);

        assertEquals(2, frames.size());
        assertEquals(0, frames.get(0).index());
        assertEquals("Frame_0", frames.get(0).name());
        assertEquals(100, frames.get(0).width());
        assertEquals(100, frames.get(0).height());

        assertEquals(1, frames.get(1).index());
        assertEquals("Frame_1", frames.get(1).name());
        assertEquals(100, frames.get(1).width());
        assertEquals(100, frames.get(1).height());
    }

    @Test
    void slicesRealNumbersAssetZipWhenAvailable() throws Exception {
        final File zipFile = resolveAssetZip();
        if (zipFile == null || !zipFile.exists()) {
            return; // Skip if environment does not have the file
        }

        BufferedImage spriteSheet = null;
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                if (entry.getName().endsWith("sprite_sheet.png")) {
                    spriteSheet = ImageIO.read(zis);
                    break;
                }
            }
        }

        assertNotNull(spriteSheet, "sprite_sheet.png should be present in numbers_1_7_animation_assets.zip");
        assertEquals(1774, spriteSheet.getWidth());
        assertEquals(887, spriteSheet.getHeight());

        // 2 rows, 4 columns, total 8 slots, but frameCount = 7 (excluding empty 8th slot)
        final SpriteSheetConfig config = SpriteSheetConfig.of(2, 4, 7);
        final List<FrameItem> frames = SpriteSheetSlicer.slice(spriteSheet, config);

        assertEquals(7, frames.size(), "should extract exactly 7 frames");
        for (int i = 0; i < 7; i++) {
            final FrameItem frame = frames.get(i);
            assertEquals(i, frame.index());
            assertEquals("Frame_" + i, frame.name());
            assertTrue(frame.width() >= 443 && frame.width() <= 444, "frame width ~443");
            assertTrue(frame.height() >= 443 && frame.height() <= 444, "frame height ~443");
        }
    }

    @Test
    void rejectsInvalidConfiguration() {
        assertThrows(IllegalArgumentException.class, () -> SpriteSheetConfig.of(0, 4));
        assertThrows(IllegalArgumentException.class, () -> SpriteSheetConfig.of(2, -1));
    }

    @Test
    void preparesRowMajorAndColumnMajorFramesInOrderWithPreEncodedPngs() throws Exception {
        final int cellW = 24;
        final int cellH = 18;
        final int rows = 2;
        final int cols = 3;
        final int[] cellColors = {
            0xFFFF1122, 0xFF22EE33, 0xFF3344FF, 0xFFAA55CC, 0xFF11BBAA, 0xFFEEEE11,
        };
        final BufferedImage sheet = new BufferedImage(cols * cellW, rows * cellH, BufferedImage.TYPE_INT_ARGB);
        for (int r = 0; r < rows; r++) {
            for (int c = 0; c < cols; c++) {
                final int argb = cellColors[r * cols + c];
                for (int y = r * cellH; y < (r + 1) * cellH; y++) {
                    for (int x = c * cellW; x < (c + 1) * cellW; x++) {
                        sheet.setRGB(x, y, argb);
                    }
                }
            }
        }

        final List<Integer> rowMajorProgress = new ArrayList<>();
        final List<PreparedFrame> rowMajor = SpriteSheetSlicer.prepare(
                sheet, new SpriteSheetConfig(rows, cols, 5, false), () -> false, rowMajorProgress::add);
        assertEquals(List.of(1, 2, 3, 4, 5), rowMajorProgress);
        assertEquals(5, rowMajor.size());
        final int[] expectedRowMajor = {
            cellColors[0], cellColors[1], cellColors[2], cellColors[3], cellColors[4],
        };
        for (int i = 0; i < 5; i++) {
            final PreparedFrame frame = rowMajor.get(i);
            assertEquals("Frame_" + i, frame.name());
            assertEquals(cellW, frame.width());
            assertEquals(cellH, frame.height());
            assertEquals("frame_" + i + "_Frame_" + i, frame.image().sourceDescription());
            final BufferedImage decoded =
                    ImageIO.read(new ByteArrayInputStream(frame.image().copyBytes()));
            assertNotNull(decoded);
            assertEquals(cellW, decoded.getWidth());
            assertEquals(cellH, decoded.getHeight());
            assertEquals(expectedRowMajor[i], decoded.getRGB(cellW / 2, cellH / 2));
        }

        final List<Integer> colMajorProgress = new ArrayList<>();
        final List<PreparedFrame> colMajor = SpriteSheetSlicer.prepare(
                sheet, new SpriteSheetConfig(rows, cols, 5, true), () -> false, colMajorProgress::add);
        assertEquals(List.of(1, 2, 3, 4, 5), colMajorProgress);
        assertEquals(5, colMajor.size());
        final int[] expectedColMajor = {
            cellColors[0], cellColors[3], cellColors[1], cellColors[4], cellColors[2],
        };
        for (int i = 0; i < 5; i++) {
            final PreparedFrame frame = colMajor.get(i);
            assertEquals("Frame_" + i, frame.name());
            assertEquals("frame_" + i + "_Frame_" + i, frame.image().sourceDescription());
            final BufferedImage decoded =
                    ImageIO.read(new ByteArrayInputStream(frame.image().copyBytes()));
            assertNotNull(decoded);
            assertEquals(expectedColMajor[i], decoded.getRGB(cellW / 2, cellH / 2));
        }
    }

    @Test
    void prepareDownscalesOversizedFramesWhilePreservingOriginalCanvasSize() {
        // Two 1254x1254 frames side-by-side: each cell exceeds MAX_PIXEL_COUNT (1,048,576)
        final int cellEdge = 1254;
        final BufferedImage sheet = new BufferedImage(cellEdge * 2, cellEdge, BufferedImage.TYPE_INT_ARGB);
        final List<PreparedFrame> frames = SpriteSheetSlicer.prepare(sheet, SpriteSheetConfig.of(1, 2));

        assertEquals(2, frames.size());
        for (int i = 0; i < frames.size(); i++) {
            final PreparedFrame frame = frames.get(i);
            assertEquals("Frame_" + i, frame.name());
            assertEquals(cellEdge, frame.width());
            assertEquals(cellEdge, frame.height());
            assertTrue(frame.image().width() < cellEdge);
            assertTrue(frame.image().height() < cellEdge);
            final long encodedPixels =
                    (long) frame.image().width() * frame.image().height();
            assertTrue(encodedPixels <= FrameImageProcessor.MAX_PIXEL_COUNT);
        }
    }

    @Test
    void prepareCancelsAndTerminatesWorkerThreads() throws InterruptedException {
        final BufferedImage sheet = new BufferedImage(256, 256, BufferedImage.TYPE_INT_ARGB);
        final List<Integer> progress = new ArrayList<>();

        assertThrows(
                CancellationException.class,
                () -> SpriteSheetSlicer.prepare(
                        sheet, SpriteSheetConfig.of(4, 4), () -> !progress.isEmpty(), progress::add));
        assertEquals(List.of(1), progress);

        for (final Thread thread : Thread.getAllStackTraces().keySet()) {
            if ("frame-animation-sprite-sheet".equals(thread.getName())) {
                thread.join(2000);
                assertTrue(!thread.isAlive(), "sprite-sheet worker thread must terminate after cancellation");
            }
        }
    }

    private static File resolveAssetZip() {
        final String envPath = System.getenv("NUMBERS_ASSET_ZIP");
        if (envPath != null && !envPath.isBlank()) {
            return new File(envPath);
        }
        final File inDocs = new File(System.getProperty("user.home"), "Documents/numbers_1_7_animation_assets.zip");
        return inDocs.exists() ? inDocs : null;
    }
}
