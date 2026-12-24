package dev.turboism.adapter.cubism.guide;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.sdk.cubism.guide.GuideImageId;
import dev.turboism.sdk.cubism.guide.ModelGuideImage;
import dev.turboism.sdk.cubism.guide.ModelGuideImageImportRequest;
import dev.turboism.sdk.cubism.guide.ModelGuideImageTransform;
import dev.turboism.sdk.cubism.guide.ModelGuideImageUpdate;
import dev.turboism.sdk.plugin.Registration;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

final class RuntimeModelGuideImageServiceTest {

    @Test
    void versionGateAllows52Through53AndRejects50Through51() {
        for (final String unsupported : List.of("5.0.00", "5.0.01", "5.0.06", "5.1.00", "5.1.01", "5.1.03")) {
            assertFalse(
                    NativeModelGuideImageBridge.isSupportedCubismVersion(unsupported),
                    "Expected unsupported on " + unsupported);
        }
        for (final String supported : List.of(
                "5.2.00", "5.2.01", "5.2.02", "5.2.03", "5.3.00", "5.3.01", "5.3.02", "5.3.03", "5.3.04", "5.3.05")) {
            assertTrue(
                    NativeModelGuideImageBridge.isSupportedCubismVersion(supported),
                    "Expected supported on " + supported);
        }
    }

    @Test
    void crudUndoRedoAndEventDrivenObservationWork() throws IOException {
        final UndoableFakeBackend backend = new UndoableFakeBackend(true);
        final RuntimeModelGuideImageState state = new RuntimeModelGuideImageState();
        final NativeModelGuideImageBridge bridge = new NativeModelGuideImageBridge(backend, state);
        final RuntimeModelGuideImageService service = new RuntimeModelGuideImageService(bridge, state);

        assertTrue(service.isAvailable());
        final List<List<ModelGuideImage>> observed = new CopyOnWriteArrayList<>();
        final Registration registration = service.observe(observed::add);

        final byte[] png = createTinyPng(16, 12);
        final ModelGuideImage imported = service.importImage(new ModelGuideImageImportRequest(
                "CharacterTurnaround", png, true, 0.75f, new ModelGuideImageTransform(10f, -5f, 1.2f, 1.2f, 15f)));
        assertEquals("CharacterTurnaround", imported.name());
        assertEquals(16, imported.width());
        assertEquals(12, imported.height());
        assertTrue(imported.visible());
        assertEquals(1, service.list().size());

        final ModelGuideImage hidden = service.setVisible(imported.id(), false);
        assertFalse(hidden.visible());

        final ModelGuideImage transformed = service.update(
                imported.id(),
                new ModelGuideImageUpdate(
                        Optional.of(true),
                        Optional.of(0.5f),
                        Optional.of(new ModelGuideImageTransform(20f, 30f, 2.0f, 2.0f, 45f))));
        assertTrue(transformed.visible());
        assertEquals(0.5f, transformed.opacity());
        assertEquals(20f, transformed.transform().translateX());

        // Simulate native Editor Undo/Redo pushing host changes
        backend.undo();
        assertFalse(service.list().get(0).visible());
        backend.redo();
        assertTrue(service.list().get(0).visible());
        assertEquals(0.5f, service.list().get(0).opacity());

        assertTrue(service.remove(imported.id()));
        assertTrue(service.list().isEmpty());
        assertFalse(service.remove(imported.id()));

        assertTrue(observed.size() >= 4, "Observer must receive event-driven snapshots for mutations and undo/redo");
        final int beforeClose = observed.size();
        registration.close();
        backend.undo();
        assertEquals(beforeClose, observed.size(), "Closed registration must not receive further snapshots");
    }

    @Test
    void unavailableBackendFailsClosedAndInvalidImageBytesFail() {
        final UndoableFakeBackend backend = new UndoableFakeBackend(false);
        final RuntimeModelGuideImageState state = new RuntimeModelGuideImageState();
        final RuntimeModelGuideImageService service =
                new RuntimeModelGuideImageService(new NativeModelGuideImageBridge(backend, state), state);

        assertFalse(service.isAvailable());
        assertTrue(service.list().isEmpty());
        assertThrows(
                UnsupportedOperationException.class, () -> service.setVisible(GuideImageId.of("GuideImage_1"), false));
        assertThrows(
                IllegalArgumentException.class,
                () -> NativeModelGuideImageBridge.decodeImageDimensions(new byte[] {0, 1, 2, 3}));
    }

    @Test
    void decodeAndNormalizePngAcceptsPngAndJpegAndRejectsCorruptBytes() throws IOException {
        final byte[] png = createTinyPng(24, 18);
        final NativeModelGuideImageBridge.DecodedGuideImage fromPng =
                NativeModelGuideImageBridge.decodeAndNormalizePng(png);
        assertEquals(24, fromPng.width());
        assertEquals(18, fromPng.height());
        assertTrue(fromPng.pngBytes().length > 8);
        assertEquals((byte) 0x89, fromPng.pngBytes()[0]);
        assertEquals((byte) 'P', fromPng.pngBytes()[1]);

        final BufferedImage rgb = new BufferedImage(32, 16, BufferedImage.TYPE_INT_RGB);
        final ByteArrayOutputStream jpgOut = new ByteArrayOutputStream();
        ImageIO.write(rgb, "jpg", jpgOut);
        final NativeModelGuideImageBridge.DecodedGuideImage fromJpg =
                NativeModelGuideImageBridge.decodeAndNormalizePng(jpgOut.toByteArray());
        assertEquals(32, fromJpg.width());
        assertEquals(16, fromJpg.height());
        assertEquals((byte) 0x89, fromJpg.pngBytes()[0]);
        assertEquals((byte) 'P', fromJpg.pngBytes()[1]);

        assertThrows(
                IllegalArgumentException.class,
                () -> NativeModelGuideImageBridge.decodeAndNormalizePng(new byte[] {1, 2, 3, 4}));
        assertThrows(
                IllegalArgumentException.class, () -> NativeModelGuideImageBridge.decodeAndNormalizePng(new byte[0]));
    }

    @Test
    void quadTransformBuildAndExtractRoundTripsAccurately() {
        final List<ModelGuideImageTransform> cases = List.of(
                ModelGuideImageTransform.identity(),
                new ModelGuideImageTransform(125.5f, -42.25f, 1.5f, 0.75f, 0.0f),
                new ModelGuideImageTransform(-10.0f, 20.0f, 2.0f, 1.25f, 30.0f),
                new ModelGuideImageTransform(0.0f, 0.0f, 1.0f, 1.0f, 90.0f),
                new ModelGuideImageTransform(50.0f, -80.0f, 0.5f, 2.5f, -45.0f));
        for (final ModelGuideImageTransform expected : cases) {
            final float[] positions = NativeModelGuideImageBridge.buildQuadPositions(200, 100, expected);
            assertEquals(8, positions.length);
            final ModelGuideImageTransform actual =
                    NativeModelGuideImageBridge.extractTransformFromQuad(positions, 200, 100);
            assertEquals(expected.translateX(), actual.translateX(), 1e-3f);
            assertEquals(expected.translateY(), actual.translateY(), 1e-3f);
            assertEquals(expected.scaleX(), actual.scaleX(), 1e-3f);
            assertEquals(expected.scaleY(), actual.scaleY(), 1e-3f);
            assertEquals(expected.rotationDegrees(), actual.rotationDegrees(), 1e-3f);
        }
    }

    @Test
    void resetSessionDetachesHostCallbacks() {
        final UndoableFakeBackend backend = new UndoableFakeBackend(true);
        final RuntimeModelGuideImageState state = new RuntimeModelGuideImageState();
        final NativeModelGuideImageBridge bridge = new NativeModelGuideImageBridge(backend, state);
        final RuntimeModelGuideImageService service = new RuntimeModelGuideImageService(bridge, state);

        final List<List<ModelGuideImage>> observed = new CopyOnWriteArrayList<>();
        service.observe(observed::add);
        assertNotNull(backend.callback);
        assertEquals(0, backend.detachCount);

        service.resetSession();
        assertNull(backend.callback);
        assertEquals(1, backend.detachCount);
    }

    private static byte[] createTinyPng(final int width, final int height) throws IOException {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, "png", out);
        return out.toByteArray();
    }

    private static final class UndoableFakeBackend implements NativeModelGuideImageBridge.HostBackend {
        private final boolean available;
        private final Map<GuideImageId, ModelGuideImage> images = new LinkedHashMap<>();
        private final Deque<Map<GuideImageId, ModelGuideImage>> undoStack = new ArrayDeque<>();
        private final Deque<Map<GuideImageId, ModelGuideImage>> redoStack = new ArrayDeque<>();
        private int sequence = 1;
        private Runnable callback;
        private int detachCount;

        UndoableFakeBackend(final boolean available) {
            this.available = available;
        }

        private void pushUndoSnapshot() {
            undoStack.push(new LinkedHashMap<>(images));
            redoStack.clear();
        }

        void undo() {
            if (!undoStack.isEmpty()) {
                redoStack.push(new LinkedHashMap<>(images));
                images.clear();
                images.putAll(undoStack.pop());
                if (callback != null) {
                    callback.run();
                }
            }
        }

        void redo() {
            if (!redoStack.isEmpty()) {
                undoStack.push(new LinkedHashMap<>(images));
                images.clear();
                images.putAll(redoStack.pop());
                if (callback != null) {
                    callback.run();
                }
            }
        }

        @Override
        public boolean isAvailable() {
            return available;
        }

        @Override
        public List<ModelGuideImage> list() {
            return List.copyOf(images.values());
        }

        @Override
        public ModelGuideImage importImage(final ModelGuideImageImportRequest request) {
            final int[] dims = NativeModelGuideImageBridge.decodeImageDimensions(request.imageBytes());
            pushUndoSnapshot();
            final GuideImageId id = GuideImageId.of("GuideImage_" + sequence++);
            final ModelGuideImage created = new ModelGuideImage(
                    id,
                    request.name(),
                    request.visible(),
                    request.opacity(),
                    request.transform(),
                    dims[0],
                    dims[1],
                    Optional.empty());
            images.put(id, created);
            return created;
        }

        @Override
        public ModelGuideImage setVisible(final GuideImageId id, final boolean visible) {
            return update(id, new ModelGuideImageUpdate(Optional.of(visible), Optional.empty(), Optional.empty()));
        }

        @Override
        public ModelGuideImage update(final GuideImageId id, final ModelGuideImageUpdate update) {
            final ModelGuideImage existing = images.get(id);
            if (existing == null) {
                throw new NoSuchElementException("Guide image not found: " + id.value());
            }
            pushUndoSnapshot();
            final ModelGuideImage updated = new ModelGuideImage(
                    existing.id(),
                    existing.name(),
                    update.visible().orElse(existing.visible()),
                    update.opacity().orElse(existing.opacity()),
                    update.transform().orElse(existing.transform()),
                    existing.width(),
                    existing.height(),
                    existing.artMeshId());
            images.put(id, updated);
            return updated;
        }

        @Override
        public boolean remove(final GuideImageId id) {
            if (!images.containsKey(id)) {
                return false;
            }
            pushUndoSnapshot();
            images.remove(id);
            return true;
        }

        @Override
        public void attachChangeCallback(final Runnable onHostChange) {
            this.callback = onHostChange;
        }

        @Override
        public void detachCallbacks() {
            this.detachCount++;
            this.callback = null;
        }
    }
}
