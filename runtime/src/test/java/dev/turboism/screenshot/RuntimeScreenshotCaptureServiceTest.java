package dev.turboism.screenshot;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.workspace.ScreenshotCaptureAdapter;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.recentfile.RecentFileId;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureRequest;
import dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureResult;
import dev.turboism.sdk.cubism.screenshot.ScreenshotImage;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.Test;

final class RuntimeScreenshotCaptureServiceTest {
    @Test
    void delegatesToConnectedRuntimeAdapter() {
        final ScreenshotCaptureRequest request = new ScreenshotCaptureRequest(new RecentFileId("one"), 150, 150);
        final ScreenshotCaptureResult result =
                new ScreenshotCaptureResult(request.id(), new ScreenshotImage(1, 1, png()));
        final RuntimeScreenshotCaptureService service = new RuntimeScreenshotCaptureService(
                ScreenshotCaptureAdapter.connected(ignored -> CompletableFuture.completedStage(result)),
                PermissionChecker.allowAll());

        assertEquals(result, service.capture(request).toCompletableFuture().join());
    }

    @Test
    void rejectsCaptureLargerThanRequestedBounds() {
        final ScreenshotCaptureRequest request = new ScreenshotCaptureRequest(new RecentFileId("one"), 150, 150);
        final RuntimeScreenshotCaptureService service = new RuntimeScreenshotCaptureService(
                ScreenshotCaptureAdapter.connected(ignored -> CompletableFuture.completedStage(
                        new ScreenshotCaptureResult(request.id(), new ScreenshotImage(151, 100, png(151, 100))))),
                PermissionChecker.allowAll());

        assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> service.capture(request).toCompletableFuture().join());
    }

    @Test
    void rejectsResultForAnotherTarget() {
        final ScreenshotCaptureRequest request = new ScreenshotCaptureRequest(new RecentFileId("one"), 150, 150);
        final RuntimeScreenshotCaptureService service = new RuntimeScreenshotCaptureService(
                ScreenshotCaptureAdapter.connected(ignored -> CompletableFuture.completedStage(
                        new ScreenshotCaptureResult(new RecentFileId("other"), new ScreenshotImage(1, 1, png())))),
                PermissionChecker.allowAll());

        assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> service.capture(request).toCompletableFuture().join());
    }

    @Test
    void safeModeFailsClosed() {
        final RuntimeScreenshotCaptureService service =
                new RuntimeScreenshotCaptureService(ScreenshotCaptureAdapter.safeMode(), PermissionChecker.allowAll());
        assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> service.capture(new ScreenshotCaptureRequest(new RecentFileId("one"), 150, 150))
                        .toCompletableFuture()
                        .join());
    }

    @Test
    void reportsUnavailableForSafeModeAdapter() {
        assertFalse(
                new RuntimeScreenshotCaptureService(ScreenshotCaptureAdapter.safeMode(), PermissionChecker.allowAll())
                        .isAvailable());
    }

    @Test
    void reportsAvailableForConnectedAdapter() {
        final RuntimeScreenshotCaptureService service = new RuntimeScreenshotCaptureService(
                ScreenshotCaptureAdapter.connected(ignored -> CompletableFuture.failedStage(
                        new UnsupportedOperationException("capture refused in this test"))),
                PermissionChecker.allowAll());
        assertTrue(service.isAvailable());
    }

    @Test
    void aThrowingAvailabilityProbeReportsUnavailableInsteadOfThrowing() {
        final RuntimeScreenshotCaptureService service = new RuntimeScreenshotCaptureService(
                new ScreenshotCaptureAdapter() {
                    @Override
                    public java.util.concurrent.CompletionStage<ScreenshotCaptureResult> capture(
                            final ScreenshotCaptureRequest request) {
                        return CompletableFuture.failedStage(new UnsupportedOperationException("no host"));
                    }

                    @Override
                    public boolean available() {
                        // Mirrors DynamicRuntimeHostAdapters.call: an outermost
                        // adapter call may run session teardown on this thread.
                        throw new IllegalStateException("host session teardown on the calling thread");
                    }
                },
                PermissionChecker.allowAll());
        assertFalse(service.isAvailable(), "a throwing probe is an unavailable host, never an escaping failure");
    }

    @Test
    void checksViewportReadPermissionBeforeCallingAdapter() {
        final int[] calls = {0};
        final RuntimeScreenshotCaptureService service = new RuntimeScreenshotCaptureService(
                ScreenshotCaptureAdapter.connected(request -> {
                    calls[0]++;
                    return CompletableFuture.failedStage(new IllegalStateException("must not run"));
                }),
                (permission, operation) -> {
                    throw new dev.turboism.sdk.permission.CubismPermissionException("denied");
                });

        assertThrows(
                dev.turboism.sdk.permission.CubismPermissionException.class,
                () -> service.capture(new ScreenshotCaptureRequest(new RecentFileId("one"), 150, 150)));
        assertEquals(0, calls[0]);
    }

    @Test
    void usesTheViewportReadPermissionId() {
        assertEquals(
                dev.turboism.sdk.permission.PermissionIds.TURBOISM_UI_VIEWPORT_READ,
                RuntimeScreenshotCaptureService.PERMISSION);
    }

    /**
     * The native render is the primary source: it draws only the model, so a real host no longer
     * publishes a toolbar-covered or blank GL readback. The component pipeline must not run when
     * the native render produced pixels.
     */
    @Test
    void prefersTheNativeModelRenderOverTheComponentPipeline() {
        final int[] adapterCalls = {0};
        try (RuntimeScreenshotCaptureService service = new RuntimeScreenshotCaptureService(
                ScreenshotCaptureAdapter.connected(request -> {
                    adapterCalls[0]++;
                    return CompletableFuture.failedStage(new IllegalStateException("must not run"));
                }),
                PermissionChecker.allowAll(),
                () -> modelAccessReturning(pixels(4, 3)))) {

            final ScreenshotCaptureResult result = service.capture(
                            new ScreenshotCaptureRequest(new RecentFileId("one"), 150, 150))
                    .toCompletableFuture()
                    .join();

            assertEquals(0, adapterCalls[0], "the component pipeline must not run after a native render");
            assertEquals(4, result.image().width());
            assertEquals(3, result.image().height());
        }
    }

    @Test
    void fallsBackToTheComponentPipelineWhenNoModelIsOpen() {
        final ScreenshotCaptureRequest request = new ScreenshotCaptureRequest(new RecentFileId("one"), 150, 150);
        final ScreenshotCaptureResult fallback =
                new ScreenshotCaptureResult(request.id(), new ScreenshotImage(1, 1, png()));
        try (RuntimeScreenshotCaptureService service = new RuntimeScreenshotCaptureService(
                ScreenshotCaptureAdapter.connected(ignored -> CompletableFuture.completedStage(fallback)),
                PermissionChecker.allowAll(),
                () -> modelAccessReturning(pixels(0, 0)))) {

            assertEquals(
                    fallback, service.capture(request).toCompletableFuture().join());
        }
    }

    @Test
    void fallsBackToTheComponentPipelineWhenTheNativeRenderIsBlank() {
        final ScreenshotCaptureRequest request = new ScreenshotCaptureRequest(new RecentFileId("one"), 150, 150);
        final ScreenshotCaptureResult fallback =
                new ScreenshotCaptureResult(request.id(), new ScreenshotImage(1, 1, png()));
        try (RuntimeScreenshotCaptureService service = new RuntimeScreenshotCaptureService(
                ScreenshotCaptureAdapter.connected(ignored -> CompletableFuture.completedStage(fallback)),
                PermissionChecker.allowAll(),
                () -> modelAccessReturning(new dev.turboism.sdk.cubism.model.CubismRenderedPixels(
                        2, 2, new int[] {0xFF000000, 0xFF000000, 0xFF000000, 0xFF000000})))) {

            assertEquals(
                    fallback, service.capture(request).toCompletableFuture().join());
        }
    }

    @Test
    void nativeRenderRunsOnEdtAndPreservesTransparentBackground() throws Exception {
        final boolean[] onEdt = {false};
        final int[] argb = {0x00000000, 0xFF336699, 0x00000000, 0x80AABBCC};
        final dev.turboism.sdk.cubism.model.CubismRenderedPixels transparentPixels =
                new dev.turboism.sdk.cubism.model.CubismRenderedPixels(2, 2, argb);
        final dev.turboism.sdk.cubism.model.CubismModel model =
                (dev.turboism.sdk.cubism.model.CubismModel) java.lang.reflect.Proxy.newProxyInstance(
                        RuntimeScreenshotCaptureServiceTest.class.getClassLoader(),
                        new Class<?>[] {dev.turboism.sdk.cubism.model.CubismModel.class},
                        (proxy, method, args) -> {
                            if ("renderPixels".equals(method.getName())) {
                                onEdt[0] = javax.swing.SwingUtilities.isEventDispatchThread();
                                return transparentPixels;
                            }
                            return dev.turboism.test.Stubs.defaultValue(method.getReturnType());
                        });
        final ScreenshotCaptureResult result;
        try (RuntimeScreenshotCaptureService service = new RuntimeScreenshotCaptureService(
                ScreenshotCaptureAdapter.connected(
                        ignored -> CompletableFuture.failedStage(new IllegalStateException("must not run"))),
                PermissionChecker.allowAll(),
                () -> () -> model,
                () -> java.util.Optional.of(new RecentFileId("one")))) {

            result = service.capture(new ScreenshotCaptureRequest(new RecentFileId("one"), 150, 150))
                    .toCompletableFuture()
                    .join();
        }

        assertTrue(onEdt[0], "native renderPixels must run on the Swing EDT");
        final var decoded = javax.imageio.ImageIO.read(
                new java.io.ByteArrayInputStream(result.image().png()));
        assertEquals(0x00000000, decoded.getRGB(0, 0));
        assertEquals(0xFF336699, decoded.getRGB(1, 0));
    }

    @Test
    void rejectsMismatchedActiveFileWithoutCallingNativeRenderOrFallback() {
        final int[] calls = {0};
        final RuntimeScreenshotCaptureService service = new RuntimeScreenshotCaptureService(
                ScreenshotCaptureAdapter.connected(ignored -> {
                    calls[0]++;
                    return CompletableFuture.failedStage(new IllegalStateException("must not run"));
                }),
                PermissionChecker.allowAll(),
                () -> {
                    calls[0]++;
                    return modelAccessReturning(pixels(4, 4));
                },
                () -> java.util.Optional.of(new RecentFileId("other")));

        final var failure = assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> service.capture(new ScreenshotCaptureRequest(new RecentFileId("one"), 150, 150))
                        .toCompletableFuture()
                        .join());
        assertTrue(
                failure.getCause()
                        instanceof dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureTargetUnavailableException);
        assertEquals(0, calls[0]);
    }

    @Test
    void sharedEngineReusesSingleEncoderThreadAcrossPluginFacadesAndShutsDownCleanly() throws Exception {
        awaitCondition(() -> countLiveThreadsNamed(SharedScreenshotCaptureEngine.ENCODER_THREAD_NAME) == 0L);
        final RecentFileId targetId = new RecentFileId("one");
        final int[] renderCalls = {0};
        final dev.turboism.sdk.cubism.model.CubismModelAccess countingAccess =
                countingModelAccess(pixels(8, 6), renderCalls);
        final SharedScreenshotCaptureEngine engine = new SharedScreenshotCaptureEngine(
                ScreenshotCaptureAdapter.safeMode(), () -> countingAccess, () -> java.util.Optional.of(targetId));
        final RuntimeScreenshotCaptureService pluginA =
                new RuntimeScreenshotCaptureService(engine, PermissionChecker.allowAll());
        final RuntimeScreenshotCaptureService pluginB =
                new RuntimeScreenshotCaptureService(engine, PermissionChecker.allowAll());
        final RuntimeScreenshotCaptureService deniedPlugin =
                new RuntimeScreenshotCaptureService(engine, (permission, operation) -> {
                    throw new dev.turboism.sdk.permission.CubismPermissionException("denied");
                });
        try {
            final ScreenshotCaptureRequest request = new ScreenshotCaptureRequest(targetId, 8, 6);
            assertThrows(
                    dev.turboism.sdk.permission.CubismPermissionException.class, () -> deniedPlugin.capture(request));
            assertEquals(0, renderCalls[0], "denied facade must not invoke shared engine");

            final ScreenshotCaptureResult first =
                    pluginA.capture(request).toCompletableFuture().join();
            final ScreenshotCaptureResult second =
                    pluginB.capture(request).toCompletableFuture().join();
            assertEquals(8, first.image().width());
            assertEquals(8, second.image().width());
            assertEquals(2, renderCalls[0]);

            // Closing a non-owning plugin facade must not shut down the shared engine.
            pluginA.close();
            assertFalse(engine.isClosed());
            assertEquals(
                    8,
                    pluginB.capture(request)
                            .toCompletableFuture()
                            .join()
                            .image()
                            .width());
            assertEquals(3, renderCalls[0]);
            assertEquals(
                    1L,
                    countLiveThreadsNamed(SharedScreenshotCaptureEngine.ENCODER_THREAD_NAME),
                    "multiple plugin facades must share a single encoder thread");
        } finally {
            engine.close();
        }
        assertTrue(engine.isClosed());
        assertFalse(pluginB.isAvailable());
        awaitCondition(() -> countLiveThreadsNamed(SharedScreenshotCaptureEngine.ENCODER_THREAD_NAME) == 0L);
        final var failure = assertThrows(
                java.util.concurrent.CompletionException.class,
                () -> pluginB.capture(new ScreenshotCaptureRequest(targetId, 8, 6))
                        .toCompletableFuture()
                        .join());
        assertTrue(
                failure.getCause()
                        instanceof dev.turboism.sdk.cubism.screenshot.ScreenshotCaptureTargetUnavailableException);
    }

    @Test
    void standaloneServiceClosesOwnedEncoderThreadWithoutLeak() {
        final RecentFileId targetId = new RecentFileId("one");
        final RuntimeScreenshotCaptureService service = new RuntimeScreenshotCaptureService(
                ScreenshotCaptureAdapter.safeMode(),
                PermissionChecker.allowAll(),
                () -> modelAccessReturning(pixels(4, 3)),
                () -> java.util.Optional.of(targetId));
        try (service) {
            final ScreenshotCaptureResult result = service.capture(new ScreenshotCaptureRequest(targetId, 4, 3))
                    .toCompletableFuture()
                    .join();
            assertEquals(4, result.image().width());
            assertTrue(countLiveThreadsNamed(SharedScreenshotCaptureEngine.ENCODER_THREAD_NAME) >= 1L);
        }
        assertFalse(service.isAvailable());
        awaitCondition(() -> countLiveThreadsNamed(SharedScreenshotCaptureEngine.ENCODER_THREAD_NAME) == 0L);
    }

    @Test
    void blankNativeRenderIsDetectedOffEdtAndFallsBackAsynchronously() {
        final ScreenshotCaptureRequest request = new ScreenshotCaptureRequest(new RecentFileId("one"), 150, 150);
        final ScreenshotCaptureResult fallback =
                new ScreenshotCaptureResult(request.id(), new ScreenshotImage(1, 1, png()));
        final java.util.concurrent.atomic.AtomicReference<String> fallbackThread =
                new java.util.concurrent.atomic.AtomicReference<>();
        final java.util.concurrent.atomic.AtomicBoolean fallbackOnEdt =
                new java.util.concurrent.atomic.AtomicBoolean(true);
        try (RuntimeScreenshotCaptureService service = new RuntimeScreenshotCaptureService(
                ScreenshotCaptureAdapter.connected(ignored -> {
                    fallbackThread.set(Thread.currentThread().getName());
                    fallbackOnEdt.set(javax.swing.SwingUtilities.isEventDispatchThread());
                    return CompletableFuture.completedStage(fallback);
                }),
                PermissionChecker.allowAll(),
                () -> modelAccessReturning(new dev.turboism.sdk.cubism.model.CubismRenderedPixels(
                        2, 2, new int[] {0xFF000000, 0xFF000000, 0xFF000000, 0xFF000000})))) {
            assertEquals(
                    fallback, service.capture(request).toCompletableFuture().join());
        }
        assertFalse(fallbackOnEdt.get(), "blank-frame detection and fallback dispatch must run off the Swing EDT");
        assertEquals(SharedScreenshotCaptureEngine.ENCODER_THREAD_NAME, fallbackThread.get());
    }

    @Test
    void modelSaveBeforeListenerDoesNotTriggerSynchronousEdtRender() throws Exception {
        final int[] renderCalls = {0};
        final var lifecycle = new dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator();
        final SharedScreenshotCaptureEngine engine = new SharedScreenshotCaptureEngine(
                ScreenshotCaptureAdapter.safeMode(),
                () -> countingModelAccess(pixels(8, 6), renderCalls),
                () -> java.util.Optional.of(new RecentFileId("one")));
        try (engine) {
            final var saveOp = new dev.turboism.sdk.cubism.ProjectFileOperation(
                    dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                    dev.turboism.sdk.cubism.ProjectFileOperationType.SAVE,
                    java.util.Optional.of("model:1"),
                    "One.cmo3",
                    java.util.Optional.of("One.cmo3"));
            javax.swing.SwingUtilities.invokeAndWait(() -> lifecycle.begin(saveOp));
            assertEquals(0, renderCalls[0], "saving a model must not trigger synchronous EDT offscreen rendering");
        } finally {
            lifecycle.close();
        }
    }

    private static long countLiveThreadsNamed(final String name) {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(thread -> name.equals(thread.getName()) && thread.isAlive())
                .count();
    }

    private static void awaitCondition(final java.util.function.BooleanSupplier condition) {
        final long deadline = System.nanoTime() + 5_000_000_000L;
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.yield();
        }
        assertTrue(condition.getAsBoolean());
    }

    private static dev.turboism.sdk.cubism.model.CubismModelAccess countingModelAccess(
            final dev.turboism.sdk.cubism.model.CubismRenderedPixels pixels, final int[] renderCalls) {
        final dev.turboism.sdk.cubism.model.CubismModel model =
                (dev.turboism.sdk.cubism.model.CubismModel) java.lang.reflect.Proxy.newProxyInstance(
                        RuntimeScreenshotCaptureServiceTest.class.getClassLoader(),
                        new Class<?>[] {dev.turboism.sdk.cubism.model.CubismModel.class},
                        (proxy, method, args) -> {
                            if ("renderPixels".equals(method.getName())) {
                                renderCalls[0]++;
                                return pixels;
                            }
                            return dev.turboism.test.Stubs.defaultValue(method.getReturnType());
                        });
        return new dev.turboism.sdk.cubism.model.CubismModelAccess() {
            @Override
            public dev.turboism.sdk.cubism.model.CubismModel active() {
                return model;
            }
        };
    }

    /**
     * Builds a model access whose render returns the given raster; a zero-sized raster models a
     * host that cannot render, which must fall through instead of failing the capture.
     */
    private static dev.turboism.sdk.cubism.model.CubismModelAccess modelAccessReturning(
            final dev.turboism.sdk.cubism.model.CubismRenderedPixels pixels) {
        final dev.turboism.sdk.cubism.model.CubismModel model =
                (dev.turboism.sdk.cubism.model.CubismModel) java.lang.reflect.Proxy.newProxyInstance(
                        RuntimeScreenshotCaptureServiceTest.class.getClassLoader(),
                        new Class<?>[] {dev.turboism.sdk.cubism.model.CubismModel.class},
                        (proxy, method, args) -> {
                            if ("renderPixels".equals(method.getName())) {
                                if (pixels.width() < 1) {
                                    throw new UnsupportedOperationException("native render is unavailable");
                                }
                                return pixels;
                            }
                            return dev.turboism.test.Stubs.defaultValue(method.getReturnType());
                        });
        return new dev.turboism.sdk.cubism.model.CubismModelAccess() {
            @Override
            public dev.turboism.sdk.cubism.model.CubismModel active() {
                return model;
            }
        };
    }

    private static dev.turboism.sdk.cubism.model.CubismRenderedPixels pixels(final int width, final int height) {
        if (width < 1 || height < 1) {
            return new dev.turboism.sdk.cubism.model.CubismRenderedPixels(1, 1, new int[] {0});
        }
        final int[] argb = new int[width * height];
        for (int index = 0; index < argb.length; index++) {
            argb[index] = 0xFF000000 | (index * 977);
        }
        return new dev.turboism.sdk.cubism.model.CubismRenderedPixels(width, height, argb);
    }

    @Test
    void encodeRenderedPixelsPngUsesFastPngEncoderDirectlyWithBitExactParity() throws Exception {
        final int width = 10;
        final int height = 7;
        final int[] argb = new int[width * height];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                final int a = (x == 0 && y == 0) ? 0x00 : ((x * 23 + y * 37) & 0xFF);
                argb[y * width + x] = (a << 24) | ((x * 19 & 0xFF) << 16) | ((y * 29 & 0xFF) << 8) | 0x5A;
            }
        }
        final var rendered = new dev.turboism.sdk.cubism.model.CubismRenderedPixels(width, height, argb);
        final byte[] encoded = SharedScreenshotCaptureEngine.encodeRenderedPixelsPng(rendered);
        final byte[] fastExpected =
                dev.turboism.adapter.cubism.optimization.FastPngEncoder.encodeArgbToBytes(argb, width, height);
        org.junit.jupiter.api.Assertions.assertArrayEquals(
                fastExpected, encoded, "screenshot capture should encode ARGB directly via FastPngEncoder");

        final java.awt.image.BufferedImage decoded =
                javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(encoded));
        final java.awt.image.BufferedImage fallbackDecoded =
                javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(
                        SharedScreenshotCaptureEngine.encodeRenderedPixelsFallbackPng(argb, width, height)));
        assertEquals(width, decoded.getWidth());
        assertEquals(height, decoded.getHeight());
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                assertEquals(fallbackDecoded.getRGB(x, y), decoded.getRGB(x, y));
            }
        }
    }

    private static byte[] png() {
        return java.util.Base64.getDecoder()
                .decode("iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNk+A8AAQUBAScY42YAAAAASUVORK5CYII=");
    }

    private static byte[] png(final int width, final int height) {
        try {
            final var output = new java.io.ByteArrayOutputStream();
            javax.imageio.ImageIO.write(
                    new java.awt.image.BufferedImage(width, height, java.awt.image.BufferedImage.TYPE_INT_ARGB),
                    "png",
                    output);
            return output.toByteArray();
        } catch (java.io.IOException failure) {
            throw new AssertionError(failure);
        }
    }
}
