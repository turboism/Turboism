package dev.turboism.plugin.shapepasteworkbench.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.plugin.shapepasteworkbench.domain.ShapePasteCapabilities;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePasteModelSnapshot;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePasteModelSnapshot.SelectableObject;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePastePreset;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePastePresetStore;
import dev.turboism.plugin.shapepasteworkbench.domain.ShapePasteSessionManager;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.MirrorAxis;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.PasteBlendSettingsSnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeBlendPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeConstraintPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopyEntry;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopyPasteResult;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeCopySnapshot;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeMappedPasteRequest;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapeObjectKind;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.ShapePasteAttributeFilter;
import dev.turboism.sdk.cubism.shapecopypaste.ShapeCopyPasteService.Status;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies {@link ShapePasteWorkbenchDialog} under Xvfb across {@code 5.3.05} full-feature mode,
 * {@code 5.1.03} degraded gating mode, host settings sync, and {@code INVALID_STATE} /
 * {@code TYPE_MISMATCH} error recovery.
 */
final class ShapePasteWorkbenchUiTest {

    @Test
    void fullFeatureModeSupportsAttributesMirrorHostSyncAndPaste() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires Xvfb display");
        final Properties en = loadEnglishBundle();
        final FakeShapeService service = new FakeShapeService("5.3.05");
        final ShapePasteSessionManager sessionManager = new ShapePasteSessionManager();
        final ShapePastePresetStore presetStore = new ShapePastePresetStore();
        final ShapePasteModelSnapshot snapshot = sampleSnapshot("5.3.05");

        final AtomicReference<ShapePasteWorkbenchDialog> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            final ShapePasteWorkbenchDialog dialog = new ShapePasteWorkbenchDialog(
                    null,
                    snapshot,
                    key -> en.getProperty(key, key),
                    () -> List.of("ArtMesh_EyeL", "Warp_FaceL"),
                    () -> Optional.of(snapshot),
                    () -> Optional.of(service),
                    () -> null,
                    sessionManager,
                    presetStore,
                    null,
                    () -> {},
                    Runnable::run);
            dialog.setVisible(true);
            ref.set(dialog);
        });

        try {
            final ShapePasteWorkbenchDialog dialog = ref.get();
            SwingUtilities.invokeAndWait(() -> {
                assertTrue(dialog.areAttributeControlsEnabledForTest(), "5.3.05 must enable 11-attribute controls");
                assertTrue(dialog.areMirrorControlsEnabledForTest(), "5.3.05 must enable mirror controls");

                // Capture selection
                dialog.captureFromCurrentSelection();
                assertTrue(sessionManager.activeSession().isPresent());
                assertEquals(2, dialog.capturedEntryCountForTest());

                // Read host settings
                dialog.readHostBlendSettings();
                assertEquals(0.8f, dialog.currentBlendWeight(), 0.01f);

                // Select built-in Mirror X (Positions Only) preset
                assertTrue(dialog.selectPresetById(ShapePastePreset.BUILTIN_POSITIONS_MIRROR_HORIZONTAL));
                assertTrue(dialog.currentAttributeFilter().positions());
                assertFalse(dialog.currentAttributeFilter().opacity());
                assertTrue(dialog.currentMirrorConfig().enabled());
                assertEquals(MirrorAxis.HORIZONTAL, dialog.currentMirrorConfig().axis());

                dialog.targetSelectorForTest().selectObjectIds(List.of("ArtMesh_EyeR", "Warp_FaceR"));

                captureScreenshotIfRequested(dialog, "shape-paste-workbench-5.3.05.png");

                // Execute paste
                final Optional<ShapeCopyPasteResult> result = dialog.applyPasteNow();
                assertTrue(result.isPresent());
                assertTrue(result.get().executed());
                assertEquals(1, service.pasteRequests.size());
                final ShapeBlendPasteRequest req = service.pasteRequests.get(0);
                assertTrue(req.attributeFilter().positions());
                assertFalse(req.attributeFilter().opacity());
                assertTrue(req.mirrorConfig().enabled());
                assertEquals(MirrorAxis.HORIZONTAL, req.mirrorConfig().axis());
                assertEquals(List.of("ArtMesh_EyeR", "Warp_FaceR"), req.targetObjectIds());
                assertTrue(dialog.statusTextForTest().contains("Undo: Paste Shape"));

                // Verify INVALID_STATE error recovery preserves attribute filter & session
                final ShapePasteAttributeFilter beforeErrorFilter = dialog.currentAttributeFilter();
                service.nextPasteStatus = Status.INVALID_STATE;
                dialog.applyPasteNow();
                assertEquals(beforeErrorFilter, dialog.currentAttributeFilter());
                assertTrue(sessionManager.activeSession().isPresent());
                assertTrue(dialog.statusTextForTest().toLowerCase().contains("canvas"));

                // Verify TYPE_MISMATCH error recovery
                service.nextPasteStatus = Status.TYPE_MISMATCH;
                dialog.applyPasteNow();
                assertEquals(beforeErrorFilter, dialog.currentAttributeFilter());
                assertTrue(dialog.statusTextForTest().toLowerCase().contains("match"));
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (ref.get() != null) {
                    ref.get().dispose();
                }
            });
        }
    }

    @Test
    void degradedPre52ModeDisablesAdvancedControlsAndStillAllowsCoreBlendPaste() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires Xvfb display");
        final Properties en = loadEnglishBundle();
        final FakeShapeService service = new FakeShapeService("5.1.03");
        final ShapePasteSessionManager sessionManager = new ShapePasteSessionManager();
        final ShapePastePresetStore presetStore = new ShapePastePresetStore();
        final ShapePasteModelSnapshot snapshot = sampleSnapshot("5.1.03");

        final AtomicReference<ShapePasteWorkbenchDialog> ref = new AtomicReference<>();
        SwingUtilities.invokeAndWait(() -> {
            final ShapePasteWorkbenchDialog dialog = new ShapePasteWorkbenchDialog(
                    null,
                    snapshot,
                    key -> en.getProperty(key, key),
                    () -> List.of("ArtMesh_EyeL"),
                    () -> Optional.of(snapshot),
                    () -> Optional.of(service),
                    () -> null,
                    sessionManager,
                    presetStore,
                    null,
                    () -> {},
                    Runnable::run);
            dialog.setVisible(true);
            ref.set(dialog);
        });

        try {
            final ShapePasteWorkbenchDialog dialog = ref.get();
            SwingUtilities.invokeAndWait(() -> {
                assertFalse(dialog.areAttributeControlsEnabledForTest(), "5.1.03 must disable 11-attribute controls");
                assertFalse(dialog.areMirrorControlsEnabledForTest(), "5.1.03 must disable mirror controls");

                dialog.captureFromCurrentSelection();
                dialog.targetSelectorForTest().selectObjectIds(List.of("ArtMesh_EyeR"));

                captureScreenshotIfRequested(dialog, "shape-paste-workbench-5.1.03.png");

                dialog.applyPasteNow();
                assertEquals(1, service.pasteRequests.size());
                final ShapeBlendPasteRequest req = service.pasteRequests.get(0);
                assertEquals(ShapePasteAttributeFilter.all(), req.attributeFilter());
                assertFalse(req.mirrorConfig().enabled());
                assertEquals(MirrorAxis.NONE, req.mirrorConfig().axis());
            });
        } finally {
            SwingUtilities.invokeAndWait(() -> {
                if (ref.get() != null) {
                    ref.get().dispose();
                }
            });
        }
    }

    private static void captureScreenshotIfRequested(final ShapePasteWorkbenchDialog dialog, final String filename) {
        final String dir =
                System.getProperty("shapePasteWorkbench.screenshotDir", System.getenv("SHAPE_PASTE_SCREENSHOT_DIR"));
        if (dir == null || dir.isBlank()) {
            return;
        }
        dialog.validate();
        final int w = Math.max(1, dialog.getWidth());
        final int h = Math.max(1, dialog.getHeight());
        final BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D g2 = img.createGraphics();
        try {
            dialog.paint(g2);
        } finally {
            g2.dispose();
        }
        try {
            final Path out = Path.of(dir, filename);
            Files.createDirectories(out.getParent());
            ImageIO.write(img, "png", out.toFile());
        } catch (final IOException ex) {
            throw new IllegalStateException("Failed to write screenshot " + filename, ex);
        }
    }

    private static ShapePasteModelSnapshot sampleSnapshot(final String version) {
        final ShapePasteCapabilities cap = ShapePasteCapabilities.forVersion(version);
        final List<SelectableObject> entries = new ArrayList<>();
        entries.add(new SelectableObject("ArtMesh_EyeL", "Eye Left", ShapeObjectKind.ART_MESH));
        entries.add(new SelectableObject("ArtMesh_EyeR", "Eye Right", ShapeObjectKind.ART_MESH));
        entries.add(new SelectableObject("Warp_FaceL", "Face Warp L", ShapeObjectKind.WARP_DEFORMER));
        entries.add(new SelectableObject("Warp_FaceR", "Face Warp R", ShapeObjectKind.WARP_DEFORMER));
        entries.add(new SelectableObject("Rot_Head", "Head Rotation", ShapeObjectKind.ROTATION_DEFORMER));
        if (cap.supportsPartAndAliasObjects()) {
            entries.add(new SelectableObject("Part_Head", "Head Part", ShapeObjectKind.PART));
        }
        return new ShapePasteModelSnapshot("model-haru", "Haru_Demo.cmo3", cap, entries);
    }

    private static Properties loadEnglishBundle() throws IOException {
        try (InputStream in = ShapePasteWorkbenchUiTest.class
                .getClassLoader()
                .getResourceAsStream("META-INF/turboism/i18n/messages_en.properties")) {
            final Properties props = new Properties();
            if (in != null) {
                props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            }
            return props;
        }
    }

    private static final class FakeShapeService implements ShapeCopyPasteService {

        private final String version;
        private final AtomicInteger copyCounter = new AtomicInteger();
        private final List<ShapeBlendPasteRequest> pasteRequests = new ArrayList<>();
        private Status nextPasteStatus = Status.EXECUTED;
        private PasteBlendSettingsSnapshot hostSettings;

        private FakeShapeService(final String version) {
            this.version = version;
            this.hostSettings = new PasteBlendSettingsSnapshot(false, 0.8f, true, version);
        }

        @Override
        public ShapeCopySnapshot copyShapes(final List<String> objectIds) {
            final int id = copyCounter.incrementAndGet();
            final List<ShapeCopyEntry> entries = objectIds.stream()
                    .map(oid -> new ShapeCopyEntry(
                            oid,
                            oid.startsWith("Warp") ? ShapeObjectKind.WARP_DEFORMER : ShapeObjectKind.ART_MESH,
                            24,
                            0))
                    .toList();
            return new ShapeCopySnapshot("sess-" + id, entries, version);
        }

        @Override
        public ShapeCopyPasteResult blendPaste(final ShapeBlendPasteRequest request) {
            pasteRequests.add(request);
            if (nextPasteStatus != Status.EXECUTED) {
                return new ShapeCopyPasteResult(
                        nextPasteStatus,
                        List.of(),
                        request.blendWeight(),
                        request.overwriteKeyform(),
                        "",
                        nextPasteStatus.name());
            }
            return new ShapeCopyPasteResult(
                    Status.EXECUTED,
                    request.targetObjectIds(),
                    request.blendWeight(),
                    request.overwriteKeyform(),
                    "Paste Shape",
                    "");
        }

        @Override
        public ShapeCopyPasteResult mappedPaste(final ShapeMappedPasteRequest request) {
            return new ShapeCopyPasteResult(
                    Status.UNSUPPORTED_VERSION, List.of(), request.blendWeight(), request.overwriteKeyform(), "", "");
        }

        @Override
        public ShapeCopyPasteResult constraintPaste(final ShapeConstraintPasteRequest request) {
            return new ShapeCopyPasteResult(Status.UNSUPPORTED_VERSION, List.of(), 1.0f, true, "", "");
        }

        @Override
        public PasteBlendSettingsSnapshot pasteBlendSettings() {
            return hostSettings;
        }

        @Override
        public PasteBlendSettingsSnapshot updatePasteBlendSettings(
                final boolean overwriteKeyform, final float blendWeight) {
            hostSettings = new PasteBlendSettingsSnapshot(overwriteKeyform, blendWeight, true, version);
            return hostSettings;
        }

        @Override
        public boolean releaseSession(final String sessionId) {
            return true;
        }
    }
}
