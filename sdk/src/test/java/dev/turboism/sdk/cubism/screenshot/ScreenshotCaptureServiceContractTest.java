package dev.turboism.sdk.cubism.screenshot;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.plugin.PluginContext;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Set;
import java.util.concurrent.CompletionStage;
import org.junit.jupiter.api.Test;

final class ScreenshotCaptureServiceContractTest {

    @Test
    void exposesBoundedAsyncPngCaptureWithoutHostOrPathEscape() throws Exception {
        assertTrue(Arrays.stream(PluginContext.class.getMethods())
                .noneMatch(method -> method.getName().equals("screenshots")));
        assertEquals(
                CompletionStage.class,
                ScreenshotCaptureService.class
                        .getDeclaredMethod("capture", ScreenshotCaptureRequest.class)
                        .getReturnType());

        final PluginContext context = (PluginContext) java.lang.reflect.Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, args) -> method.isDefault() ? invokeDefault(proxy, method, args) : null);
        assertSame(
                ScreenshotCaptureService.unavailable(),
                context.services().find(ScreenshotCaptureService.class).orElse(ScreenshotCaptureService.unavailable()));

        final ScreenshotCaptureRequest request = new ScreenshotCaptureRequest(new RecentFileId("recent-1"), 300, 300);
        // Bounds are capped at 300×300 per the preview contract.
        assertThrows(
                IllegalArgumentException.class,
                () -> new ScreenshotCaptureRequest(new RecentFileId("recent-1"), 0, 150));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ScreenshotCaptureRequest(new RecentFileId("recent-1"), 150, 301));
        assertThrows(
                IllegalArgumentException.class,
                () -> new ScreenshotCaptureRequest(new RecentFileId("recent-1"), 4096, 150));

        final byte[] source = png();
        final byte[] expected = source.clone();
        final ScreenshotImage image = new ScreenshotImage(1, 1, source);
        source[0] = 9;
        assertArrayEquals(expected, image.png());
        final byte[] returned = image.png();
        returned[1] = 9;
        assertArrayEquals(expected, image.png());
        assertThrows(IllegalArgumentException.class, () -> new ScreenshotImage(150, 100, new byte[1024 * 1024 + 1]));
        assertThrows(IllegalArgumentException.class, () -> new ScreenshotImage(150, 100, new byte[] {1, 2, 3}));
        assertEquals(request.id(), new ScreenshotCaptureResult(request.id(), image).id());

        final Set<String> forbidden = Set.of(
                Path.class.getName(),
                "java.io.File",
                "java.awt.",
                "javax.swing.",
                "com.jogamp.",
                "com.live2d.",
                "dev.turboism.adapter.",
                "dev.turboism.core.");
        for (Class<?> type : Set.of(
                ScreenshotCaptureService.class,
                ScreenshotCaptureRequest.class,
                ScreenshotCaptureResult.class,
                ScreenshotImage.class)) {
            for (Method method : type.getMethods()) {
                for (String prefix : forbidden) {
                    assertFalse(method.toGenericString().contains(prefix), method.toGenericString());
                }
            }
        }
    }

    @Test
    void validatesPngIhdrBoundsCrcAndFramingWithoutPixelDecoding() throws Exception {
        final byte[] png1x1 = png();
        final byte[] png300x300 = encodePng(300, 300);

        final ScreenshotImage small = new ScreenshotImage(1, 1, png1x1);
        assertEquals(1, small.width());
        assertEquals(1, small.height());

        final ScreenshotImage bounded = new ScreenshotImage(300, 300, png300x300);
        assertEquals(300, bounded.width());
        assertEquals(300, bounded.height());

        // Dimension mismatches.
        assertThrows(IllegalArgumentException.class, () -> new ScreenshotImage(2, 1, png1x1));
        assertThrows(IllegalArgumentException.class, () -> new ScreenshotImage(300, 299, png300x300));

        // Shorter than 33 bytes (valid signature, truncated IHDR).
        assertThrows(IllegalArgumentException.class, () -> new ScreenshotImage(1, 1, Arrays.copyOf(png1x1, 32)));

        // Bad IHDR CRC-32.
        final byte[] badCrc = png1x1.clone();
        badCrc[32] ^= 0x01;
        assertThrows(IllegalArgumentException.class, () -> new ScreenshotImage(1, 1, badCrc));

        // Invalid IHDR fields (bad color type, bad bit depth, non-zero compression/filter, invalid interlace).
        assertThrows(IllegalArgumentException.class, () -> new ScreenshotImage(1, 1, withIhdrByte(png1x1, 24, 3)));
        assertThrows(IllegalArgumentException.class, () -> new ScreenshotImage(1, 1, withIhdrByte(png1x1, 25, 5)));
        assertThrows(IllegalArgumentException.class, () -> new ScreenshotImage(1, 1, withIhdrByte(png1x1, 26, 1)));
        assertThrows(IllegalArgumentException.class, () -> new ScreenshotImage(1, 1, withIhdrByte(png1x1, 27, 1)));
        assertThrows(IllegalArgumentException.class, () -> new ScreenshotImage(1, 1, withIhdrByte(png1x1, 28, 2)));

        // Truncated PNG without IEND.
        final byte[] withoutIend = Arrays.copyOf(png1x1, png1x1.length - 12);
        assertThrows(IllegalArgumentException.class, () -> new ScreenshotImage(1, 1, withoutIend));

        // Missing IDAT (signature + IHDR + IEND only).
        final byte[] withoutIdat = new byte[33 + 12];
        System.arraycopy(png1x1, 0, withoutIdat, 0, 33);
        System.arraycopy(png1x1, png1x1.length - 12, withoutIdat, 33, 12);
        assertThrows(IllegalArgumentException.class, () -> new ScreenshotImage(1, 1, withoutIdat));

        // Negative / overflowing chunk length after IHDR.
        final byte[] overflowingChunk = png1x1.clone();
        overflowingChunk[33] = (byte) 0x7F;
        overflowingChunk[34] = (byte) 0xFF;
        overflowingChunk[35] = (byte) 0xFF;
        overflowingChunk[36] = (byte) 0xFF;
        assertThrows(IllegalArgumentException.class, () -> new ScreenshotImage(1, 1, overflowingChunk));
    }

    @Test
    void constructingScreenshotImagesDoesNotDecodePixelsOrChurnHeap() throws Exception {
        final byte[] png300x300 = encodePng(300, 300);
        // Warm up JIT and class loading before measuring allocation.
        for (int i = 0; i < 10; i++) {
            assertEquals(300, new ScreenshotImage(300, 300, png300x300).width());
        }

        final com.sun.management.ThreadMXBean threadBean =
                (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        assertTrue(threadBean.isThreadAllocatedMemorySupported(), "HotSpot thread allocation tracking required");
        final long threadId = Thread.currentThread().getId();
        final long before = threadBean.getThreadAllocatedBytes(threadId);
        int widthSum = 0;
        for (int i = 0; i < 100; i++) {
            widthSum += new ScreenshotImage(300, 300, png300x300).width();
        }
        final long allocated = threadBean.getThreadAllocatedBytes(threadId) - before;
        assertEquals(30_000, widthSum);

        // Each ScreenshotImage clones the raw PNG bytes; anything beyond the raw clones would indicate pixel decoding.
        final long overhead = allocated - (100L * png300x300.length);
        assertTrue(
                overhead < 2L * 1024L * 1024L,
                "Expected <2 MiB allocation overhead beyond raw PNG clones for 100 300x300 PNGs, got "
                        + overhead
                        + " bytes");
    }

    private static byte[] encodePng(final int width, final int height) throws Exception {
        final java.awt.image.BufferedImage image =
                new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, 0xFF000000 | ((x * 7) & 0xFF) << 16 | ((y * 5) & 0xFF) << 8 | ((x ^ y) & 0xFF));
            }
        }
        final java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        assertTrue(javax.imageio.ImageIO.write(image, "png", out));
        return out.toByteArray();
    }

    private static byte[] withIhdrByte(final byte[] source, final int index, final int value) {
        final byte[] copy = source.clone();
        copy[index] = (byte) value;
        final java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(copy, 12, 17);
        final int checksum = (int) crc.getValue();
        copy[29] = (byte) (checksum >>> 24);
        copy[30] = (byte) (checksum >>> 16);
        copy[31] = (byte) (checksum >>> 8);
        copy[32] = (byte) checksum;
        return copy;
    }

    private static Object invokeDefault(final Object proxy, final Method method, final Object[] args) throws Throwable {
        final java.lang.invoke.MethodHandles.Lookup lookup = java.lang.invoke.MethodHandles.privateLookupIn(
                method.getDeclaringClass(), java.lang.invoke.MethodHandles.lookup());
        return lookup.unreflectSpecial(method, method.getDeclaringClass())
                .bindTo(proxy)
                .invokeWithArguments(args == null ? new Object[0] : args);
    }

    private static byte[] png() {
        return java.util.Base64.getDecoder()
                .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
    }
}
