package dev.turboism.plugin.skinningweighttools.ui;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeFalse;

import dev.turboism.plugin.skinningweighttools.domain.SkinningCanvasOverlayCoordinator;
import dev.turboism.plugin.skinningweighttools.domain.SkinningCleanupPreset;
import dev.turboism.plugin.skinningweighttools.domain.SkinningModelSnapshot;
import dev.turboism.plugin.skinningweighttools.domain.SkinningModelSnapshot.ArtMeshItem;
import dev.turboism.plugin.skinningweighttools.domain.SkinningModelSnapshot.GlueItem;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.BudgetExceededException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexPolicy;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.EmptyVertexWeightsException;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.GeometrySpace;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.TransferMode;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupRequest;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightCleanupResult;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferApplyResult;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferPreview;
import dev.turboism.sdk.cubism.skinning.SkinningWeightTransferService.WeightTransferRequest;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.CanvasOverlayPointerListener;
import dev.turboism.sdk.ui.CanvasOverlayScene;
import dev.turboism.sdk.ui.CanvasOverlaySurface;
import dev.turboism.sdk.ui.OverlayContribution;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * End-to-end Xvfb Swing UI tests for {@link SkinningWeightWorkbenchDialog}, covering transfer
 * preview &amp; apply, unmatched-vertex canvas overlay publication &amp; graceful fallback,
 * cleanup dry-run &amp; apply, {@link EmptyVertexWeightsException} and
 * {@link BudgetExceededException} feedback, and optional PNG screenshot capture.
 */
final class SkinningWeightWorkbenchUiTest {

    @Test
    void exercisesTransferAndCleanupTabsOverlayFallbackAndErrorReporting() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires Xvfb display");

        final Properties bundle = loadBundle("en");
        final SkinningModelSnapshot snapshot = sampleSnapshot();
        final AtomicInteger applyTransferCalls = new AtomicInteger();
        final AtomicInteger applyCleanupCalls = new AtomicInteger();
        final AtomicBoolean throwBudget = new AtomicBoolean(false);
        final AtomicBoolean throwEmptyVertex = new AtomicBoolean(false);
        final AtomicReference<CanvasOverlayScene> publishedScene = new AtomicReference<>();

        final SkinningWeightTransferService service = new SkinningWeightTransferService() {
            @Override
            public WeightTransferPreview previewWeightTransfer(final WeightTransferRequest request) {
                if (throwBudget.get()) {
                    throw new BudgetExceededException("source vertices 150000 exceeds MAX_SOURCE_VERTICES (100000)");
                }
                return new WeightTransferPreview(
                        request.sourceArtMeshId(),
                        request.targetArtMeshId(),
                        request.mode(),
                        request.geometrySpace(),
                        2,
                        2,
                        List.of(2, 3),
                        true,
                        List.of("Glue_Coat_L"),
                        1,
                        6,
                        4);
            }

            @Override
            public WeightTransferApplyResult applyWeightTransfer(final WeightTransferRequest request) {
                applyTransferCalls.incrementAndGet();
                return new WeightTransferApplyResult(
                        request.sourceArtMeshId(),
                        request.targetArtMeshId(),
                        request.mode(),
                        request.geometrySpace(),
                        true,
                        2,
                        2,
                        List.of(2, 3),
                        false,
                        List.of("Glue_Coat_L", "Glue_Coat_New"),
                        List.of("Glue_Coat_New"),
                        6,
                        4);
            }

            @Override
            public WeightCleanupResult cleanupWeights(final WeightCleanupRequest request) {
                if (throwEmptyVertex.get() && request.emptyVertexPolicy() == EmptyVertexPolicy.REJECT) {
                    throw new EmptyVertexWeightsException(2, "All bindings below cutoff 0.90");
                }
                if (!request.dryRun()) {
                    applyCleanupCalls.incrementAndGet();
                }
                return new WeightCleanupResult(
                        request.artMeshId(), request.dryRun(), true, 4, 3, 5, 1, List.of("Glue_Coat_L"), 11, 6);
            }
        };

        final SkinningCanvasOverlayCoordinator coordinator = new SkinningCanvasOverlayCoordinator();
        coordinator.attachSurfaceForTest(new CanvasOverlaySurface() {
            @Override
            public OverlayContribution contribution() {
                return new OverlayContribution("test-overlay", "modeling-canvas", 1);
            }

            @Override
            public void setScene(final CanvasOverlayScene scene) {
                publishedScene.set(scene);
            }

            @Override
            public Registration setPointerListener(final CanvasOverlayPointerListener listener) {
                return () -> {};
            }

            @Override
            public boolean isRenderReady() {
                return true;
            }

            @Override
            public boolean isPointerDispatchReady() {
                return false;
            }

            @Override
            public void close() {}
        });

        final String captureDir =
                System.getProperty("turboism.captureWorkbenchDir", System.getenv("TURBOISM_CAPTURE_WORKBENCH_DIR"));

        SwingUtilities.invokeAndWait(() -> {
            final SkinningWeightWorkbenchDialog dialog = new SkinningWeightWorkbenchDialog(
                    null,
                    snapshot,
                    key -> bundle.getProperty(key, key),
                    List::of,
                    () -> Optional.of(snapshot),
                    () -> Optional.of(service),
                    coordinator,
                    null,
                    () -> {});
            try {
                dialog.setVisible(true);
                dialog.validate();

                // --- Tab 0: Weight Transfer preview (read-only) + canvas overlay ---
                final WeightTransferPanel transfer = dialog.transferPanel();
                transfer.setTransferOptionsForTest(
                        TransferMode.INTERPOLATE, GeometrySpace.SOURCE, "0.05", false, "", true);
                transfer.setPostCleanupForTest(true, "4", "0.01", EmptyVertexPolicy.KEEP_DOMINANT, "");
                final WeightTransferPreview preview = transfer.runPreviewNow();
                assertNotNull(preview);
                assertEquals(0, applyTransferCalls.get(), "Preview must not mutate model");
                assertNotNull(publishedScene.get());
                assertEquals(
                        2, publishedScene.get().pointLayers().get(0).points().size());
                assertTrue(transfer.previewTextForTest().contains("truncated"));
                assertTrue(transfer.previewTextForTest().contains("highlighted on the modeling canvas"));

                captureScreenshot(dialog, captureDir, "skinning-workbench-transfer.png");

                // Apply transfer -> commits once and clears overlay
                final WeightTransferApplyResult applyResult = transfer.applyTransferNow();
                assertNotNull(applyResult);
                assertEquals(1, applyTransferCalls.get());
                assertTrue(publishedScene.get().isEmpty(), "Overlay must clear after apply");

                // BudgetExceededException reporting
                throwBudget.set(true);
                assertNull(transfer.runPreviewNow());
                assertTrue(transfer.previewTextForTest().contains("MAX_SOURCE_VERTICES"));
                throwBudget.set(false);

                // Graceful degradation when overlay surface is unavailable
                coordinator.attachSurfaceForTest(null);
                assertNotNull(transfer.runPreviewNow());
                assertTrue(transfer.previewTextForTest().contains("text mode"));

                // --- Tab 1: Weight Cleanup dry-run, REJECT exception, and apply ---
                dialog.openCleanupPreset(SkinningCleanupPreset.PRUNE_001);
                final WeightCleanupPanel cleanup = dialog.cleanupPanel();
                final WeightCleanupResult dryRun = cleanup.executeCleanup(true);
                assertNotNull(dryRun);
                assertTrue(dryRun.dryRun());
                assertEquals(0, applyCleanupCalls.get(), "Dry-run must not mutate model");

                captureScreenshot(dialog, captureDir, "skinning-workbench-cleanup.png");

                // REJECT policy throws EmptyVertexWeightsException with vertex index #2
                throwEmptyVertex.set(true);
                cleanup.setParametersForTest("4", "0.90", EmptyVertexPolicy.REJECT, "");
                assertNull(cleanup.executeCleanup(false));
                assertEquals(0, applyCleanupCalls.get(), "Rejected cleanup must not mutate model");
                assertTrue(cleanup.resultTextForTest().contains("#2"));
                throwEmptyVertex.set(false);

                // Valid cleanup apply
                cleanup.applyPreset(SkinningCleanupPreset.LIMIT_4);
                final WeightCleanupResult applied = cleanup.executeCleanup(false);
                assertNotNull(applied);
                assertFalse(applied.dryRun());
                assertEquals(1, applyCleanupCalls.get());
            } finally {
                dialog.dispose();
            }
        });
    }

    private static SkinningModelSnapshot sampleSnapshot() {
        final List<Point2> pts =
                List.of(new Point2(-100, 100), new Point2(100, 100), new Point2(100, -100), new Point2(-100, -100));
        return new SkinningModelSnapshot(
                "model-hero-1",
                "HeroCharacter_v2",
                List.of(
                        new ArtMeshItem("ArtMesh_Coat_Old", "Coat (Original)", 4),
                        new ArtMeshItem("ArtMesh_Coat_Retopo", "Coat (Retopo)", 4),
                        new ArtMeshItem("ArtMesh_Sleeve_L", "Left Sleeve", 4)),
                List.of(
                        new GlueItem("Glue_Coat_L", "Coat Left Seam", "ArtMesh_Coat_Old", "ArtMesh_Coat_Retopo", 6),
                        new GlueItem("Glue_Sleeve_L", "Sleeve Seam", "ArtMesh_Coat_Retopo", "ArtMesh_Sleeve_L", 4)),
                Map.of("ArtMesh_Coat_Old", pts, "ArtMesh_Coat_Retopo", pts, "ArtMesh_Sleeve_L", pts),
                Map.of("ArtMesh_Coat_Old", pts, "ArtMesh_Coat_Retopo", pts, "ArtMesh_Sleeve_L", pts));
    }

    private static void captureScreenshot(
            final SkinningWeightWorkbenchDialog dialog, final String captureDir, final String fileName) {
        if (captureDir == null || captureDir.isBlank()) {
            return;
        }
        try {
            final File dir = new File(captureDir);
            if (!dir.exists()) {
                dir.mkdirs();
            }
            final BufferedImage image =
                    new BufferedImage(dialog.getWidth(), dialog.getHeight(), BufferedImage.TYPE_INT_ARGB);
            final Graphics2D g2 = image.createGraphics();
            try {
                dialog.paint(g2);
            } finally {
                g2.dispose();
            }
            ImageIO.write(image, "png", new File(dir, fileName));
        } catch (final IOException ex) {
            throw new RuntimeException("Failed to write screenshot " + fileName, ex);
        }
    }

    private static Properties loadBundle(final String locale) throws IOException {
        final String path = "META-INF/turboism/i18n/messages_" + locale + ".properties";
        try (InputStream in =
                SkinningWeightWorkbenchUiTest.class.getClassLoader().getResourceAsStream(path)) {
            assertNotNull(in, "Missing bundle: " + path);
            final Properties props = new Properties();
            props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            return props;
        }
    }
}
