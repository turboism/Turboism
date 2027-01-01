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
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.model.ArtMeshAuthoringSnapshot;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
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
import dev.turboism.test.fake.FakeDrawable;
import dev.turboism.test.fake.FakeModel;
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

                // Apply transfer -> commits once, clears overlay, and preserves apply feedback
                final WeightTransferApplyResult applyResult = transfer.applyTransferNow();
                assertNotNull(applyResult);
                assertEquals(1, applyTransferCalls.get());
                assertTrue(publishedScene.get().isEmpty(), "Overlay must clear after apply");
                assertTrue(transfer.previewTextForTest().contains("Transfer Applied:"));
                assertTrue(transfer.previewTextForTest().contains("Changed weights: 4"));
                assertTrue(transfer.previewTextForTest().contains("Glue_Coat_New"));
                assertTrue(transfer.statusTextForTest()
                        .contains("Transfer applied: 2 Glues updated (1 created), 4 weights changed"));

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

                // Valid cleanup apply -> preserves apply summary and completion status
                cleanup.applyPreset(SkinningCleanupPreset.LIMIT_4);
                final WeightCleanupResult applied = cleanup.executeCleanup(false);
                assertNotNull(applied);
                assertFalse(applied.dryRun());
                assertEquals(1, applyCleanupCalls.get());
                assertTrue(cleanup.resultTextForTest().contains("Cleanup Applied:"));
                assertTrue(cleanup.resultTextForTest().contains("Pruned bindings: 5"));
                assertTrue(
                        cleanup.statusTextForTest().contains("Cleanup applied: pruned 5 bindings across 3 vertices"));
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void preservesGlueSelectionAcrossFilterAndRefreshAndResetsOnModelSwitchOrManualRefresh() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires Xvfb display");

        final Properties bundle = loadBundle("en");
        final SkinningModelSnapshot snapshot1 = sampleSnapshot();
        final SkinningModelSnapshot snapshot2 = new SkinningModelSnapshot(
                "model-hero-2",
                "HeroCharacter_v3",
                snapshot1.artMeshes(),
                snapshot1.glues(),
                snapshot1.sourcePositionsByMeshId(),
                snapshot1.keyformPositionsByMeshId());
        final AtomicReference<Optional<SkinningModelSnapshot>> activeSnapshot =
                new AtomicReference<>(Optional.of(snapshot1));

        final SkinningWeightTransferService service = new SkinningWeightTransferService() {
            @Override
            public WeightTransferPreview previewWeightTransfer(final WeightTransferRequest request) {
                return new WeightTransferPreview(
                        request.sourceArtMeshId(),
                        request.targetArtMeshId(),
                        request.mode(),
                        request.geometrySpace(),
                        4,
                        0,
                        List.of(),
                        false,
                        List.of("Glue_Coat_L"),
                        0,
                        4,
                        4);
            }

            @Override
            public WeightTransferApplyResult applyWeightTransfer(final WeightTransferRequest request) {
                return new WeightTransferApplyResult(
                        request.sourceArtMeshId(),
                        request.targetArtMeshId(),
                        request.mode(),
                        request.geometrySpace(),
                        true,
                        4,
                        0,
                        List.of(),
                        false,
                        List.of("Glue_Coat_L"),
                        List.of(),
                        4,
                        4);
            }

            @Override
            public WeightCleanupResult cleanupWeights(final WeightCleanupRequest request) {
                return new WeightCleanupResult(
                        request.artMeshId(), request.dryRun(), true, 4, 2, 3, 0, List.of("Glue_Coat_L"), 8, 5);
            }
        };

        final SkinningCanvasOverlayCoordinator coordinator = new SkinningCanvasOverlayCoordinator();
        SwingUtilities.invokeAndWait(() -> {
            final SkinningWeightWorkbenchDialog dialog = new SkinningWeightWorkbenchDialog(
                    null,
                    snapshot1,
                    key -> bundle.getProperty(key, key),
                    List::of,
                    activeSnapshot::get,
                    () -> Optional.of(service),
                    coordinator,
                    null,
                    () -> {});
            try {
                final WeightTransferPanel transfer = dialog.transferPanel();
                final WeightCleanupPanel cleanup = dialog.cleanupPanel();

                // Select Glue on Transfer tab, apply transfer -> selection and transfer feedback preserved, cleanup
                // reset
                transfer.selectTargetGlueIdsForTest(List.of("Glue_Sleeve_L"));
                assertEquals(List.of("Glue_Sleeve_L"), transfer.selectedTargetGlueIdsForTest());
                assertNotNull(cleanup.executeCleanup(true));
                assertTrue(cleanup.resultTextForTest().contains("Dry-Run Preview:"));

                assertNotNull(transfer.applyTransferNow());
                assertEquals(List.of("Glue_Sleeve_L"), transfer.selectedTargetGlueIdsForTest());
                assertTrue(transfer.previewTextForTest().contains("Transfer Applied:"));
                assertTrue(transfer.statusTextForTest().contains("Transfer applied:"));
                assertEquals(bundle.getProperty("cleanup.preview.empty"), cleanup.resultTextForTest());
                assertEquals(bundle.getProperty("cleanup.status.ready"), cleanup.statusTextForTest());

                // Select Glue on Cleanup tab, filter matching query, apply cleanup -> selection and cleanup feedback
                // preserved
                cleanup.artMeshSelectorForTest().selectArtMeshId("ArtMesh_Coat_Retopo");
                cleanup.selectGlueIdsForTest(List.of("Glue_Coat_L"));
                assertEquals(List.of("Glue_Coat_L"), cleanup.selectedGlueIdsForTest());
                cleanup.setGlueFilterForTest("Coat");
                assertEquals(List.of("Glue_Coat_L"), cleanup.selectedGlueIdsForTest());

                assertNotNull(cleanup.executeCleanup(false));
                assertEquals(List.of("Glue_Coat_L"), cleanup.selectedGlueIdsForTest());
                assertTrue(cleanup.resultTextForTest().contains("Cleanup Applied:"));
                assertTrue(cleanup.statusTextForTest().contains("Cleanup applied:"));
                assertEquals(bundle.getProperty("transfer.preview.empty"), transfer.previewTextForTest());
                assertEquals(bundle.getProperty("transfer.status.ready"), transfer.statusTextForTest());

                // Manual refresh resets both tabs
                dialog.refreshFromActiveModel();
                assertEquals(bundle.getProperty("cleanup.preview.empty"), cleanup.resultTextForTest());
                assertEquals(bundle.getProperty("cleanup.status.ready"), cleanup.statusTextForTest());
                assertEquals(List.of("Glue_Coat_L"), cleanup.selectedGlueIdsForTest());

                // Model switch during commit resets feedback instead of keeping old model summary
                activeSnapshot.set(Optional.of(snapshot2));
                assertNotNull(transfer.applyTransferNow());
                assertEquals("model-hero-2", dialog.boundModelId());
                assertEquals(bundle.getProperty("transfer.preview.empty"), transfer.previewTextForTest());
                assertEquals(bundle.getProperty("transfer.status.ready"), transfer.statusTextForTest());

                // Empty snapshot during commit marks model unavailable
                activeSnapshot.set(Optional.empty());
                assertNotNull(transfer.applyTransferNow());
                assertTrue(dialog.isModelUnavailable());
            } finally {
                dialog.dispose();
            }
        });
    }

    @Test
    void dryRunPreviewReadsOnlySingleTargetGeometryLazilyAndSkipsWhenNoUnmatchedVertices() throws Exception {
        assumeFalse(GraphicsEnvironment.isHeadless(), "Swing UI test requires Xvfb display");

        final Properties bundle = loadBundle("en");
        final AtomicInteger sourceAuthoringCalls = new AtomicInteger();
        final AtomicInteger sourceGeometryCalls = new AtomicInteger();
        final AtomicInteger targetAuthoringCalls = new AtomicInteger();
        final AtomicInteger targetGeometryCalls = new AtomicInteger();
        final AtomicInteger extraAuthoringCalls = new AtomicInteger();
        final AtomicInteger extraGeometryCalls = new AtomicInteger();

        final ArtMeshGeometry sourceGeom = new ArtMeshGeometry(
                List.of(new Point2(1, 2), new Point2(3, 4), new Point2(5, 6)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(0, 1)),
                List.of(0, 1, 2));
        final ArtMeshGeometry keyformGeom = new ArtMeshGeometry(
                List.of(new Point2(11, 12), new Point2(13, 14), new Point2(15, 16)),
                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(0, 1)),
                List.of(0, 1, 2));

        final FakeModel model = new FakeModel() {
            @Override
            public Drawables drawables() {
                return new Drawables() {
                    @Override
                    public List<Drawable> all() {
                        return List.copyOf(drawables);
                    }

                    @Override
                    public Drawable find(final ArtMeshId id) {
                        for (final Drawable d : drawables) {
                            if (d.id().equals(id)) {
                                return d;
                            }
                        }
                        throw new java.util.NoSuchElementException(id.value());
                    }
                };
            }
        };
        model.drawables.add(countingGeometryDrawable(
                "ArtMesh_Source", "Source Coat", sourceGeom, keyformGeom, sourceAuthoringCalls, sourceGeometryCalls));
        model.drawables.add(countingGeometryDrawable(
                "ArtMesh_Target", "Target Coat", sourceGeom, keyformGeom, targetAuthoringCalls, targetGeometryCalls));
        model.drawables.add(countingGeometryDrawable(
                "ArtMesh_Extra", "Extra Sleeve", sourceGeom, keyformGeom, extraAuthoringCalls, extraGeometryCalls));

        final SkinningModelSnapshot captured = SkinningModelSnapshot.capture(model);
        assertEquals(0, sourceAuthoringCalls.get());
        assertEquals(0, sourceGeometryCalls.get());
        assertEquals(0, targetAuthoringCalls.get());
        assertEquals(0, targetGeometryCalls.get());
        assertEquals(0, extraAuthoringCalls.get());
        assertEquals(0, extraGeometryCalls.get());
        assertEquals("Target Coat (ArtMesh_Target)", captured.artMeshes().get(1).displayLabel());

        final AtomicReference<List<Integer>> unmatchedIndices = new AtomicReference<>(List.of());
        final AtomicReference<CanvasOverlayScene> publishedScene = new AtomicReference<>();

        final SkinningWeightTransferService service = new SkinningWeightTransferService() {
            @Override
            public WeightTransferPreview previewWeightTransfer(final WeightTransferRequest request) {
                final List<Integer> unmatched = unmatchedIndices.get();
                return new WeightTransferPreview(
                        request.sourceArtMeshId(),
                        request.targetArtMeshId(),
                        request.mode(),
                        request.geometrySpace(),
                        3 - unmatched.size(),
                        unmatched.size(),
                        unmatched,
                        false,
                        List.of(),
                        0,
                        3,
                        3 - unmatched.size());
            }

            @Override
            public WeightTransferApplyResult applyWeightTransfer(final WeightTransferRequest request) {
                throw new UnsupportedOperationException();
            }

            @Override
            public WeightCleanupResult cleanupWeights(final WeightCleanupRequest request) {
                throw new UnsupportedOperationException();
            }
        };

        final SkinningCanvasOverlayCoordinator coordinator = new SkinningCanvasOverlayCoordinator();
        coordinator.attachSurfaceForTest(new CanvasOverlaySurface() {
            @Override
            public OverlayContribution contribution() {
                return new OverlayContribution("test-lazy", "modeling-canvas", 1);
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

        SwingUtilities.invokeAndWait(() -> {
            final SkinningWeightWorkbenchDialog dialog = new SkinningWeightWorkbenchDialog(
                    null,
                    captured,
                    key -> bundle.getProperty(key, key),
                    List::of,
                    () -> Optional.of(SkinningModelSnapshot.capture(model)),
                    () -> Optional.of(service),
                    (artMeshId, space) -> SkinningModelSnapshot.readTargetVertexPositions(model, artMeshId, space),
                    coordinator,
                    null,
                    () -> {});
            try {
                final WeightTransferPanel transfer = dialog.transferPanel();
                assertEquals(3, transfer.sourceSelectorForTest().visibleItemCount());
                assertEquals(
                        Optional.of("ArtMesh_Target"),
                        transfer.targetSelectorForTest().selectedArtMeshId());

                // 1. Empty unmatched list -> 0 geometry reads on any drawable
                unmatchedIndices.set(List.of());
                transfer.setTransferOptionsForTest(
                        TransferMode.INTERPOLATE, GeometrySpace.SOURCE, "0.05", false, "", true);
                assertNotNull(transfer.runPreviewNow());
                assertEquals(0, targetAuthoringCalls.get());
                assertEquals(0, targetGeometryCalls.get());
                assertEquals(0, sourceAuthoringCalls.get());
                assertEquals(0, extraAuthoringCalls.get());

                // 2. Non-empty unmatched list in SOURCE space -> 1 authoringSnapshot() call on target only
                unmatchedIndices.set(List.of(1, 2));
                assertNotNull(transfer.runPreviewNow());
                assertEquals(1, targetAuthoringCalls.get());
                assertEquals(0, targetGeometryCalls.get());
                assertEquals(0, sourceAuthoringCalls.get());
                assertEquals(0, sourceGeometryCalls.get());
                assertEquals(0, extraAuthoringCalls.get());
                assertEquals(0, extraGeometryCalls.get());
                assertEquals(
                        List.of(new Point2(3, 4), new Point2(5, 6)),
                        publishedScene.get().pointLayers().get(0).points());

                // 3. Switch to CURRENT_KEYFORM -> 1 geometry() call on target only
                transfer.setTransferOptionsForTest(
                        TransferMode.INTERPOLATE, GeometrySpace.CURRENT_KEYFORM, "0.05", false, "", true);
                assertNotNull(transfer.runPreviewNow());
                assertEquals(1, targetAuthoringCalls.get());
                assertEquals(1, targetGeometryCalls.get());
                assertEquals(0, sourceGeometryCalls.get());
                assertEquals(0, extraGeometryCalls.get());
                assertEquals(
                        List.of(new Point2(13, 14), new Point2(15, 16)),
                        publishedScene.get().pointLayers().get(0).points());
            } finally {
                dialog.dispose();
            }
        });
    }

    private static FakeDrawable countingGeometryDrawable(
            final String id,
            final String name,
            final ArtMeshGeometry sourceGeom,
            final ArtMeshGeometry keyformGeom,
            final AtomicInteger authoringCalls,
            final AtomicInteger geometryCalls) {
        return new FakeDrawable(id, name) {
            @Override
            public ArtMeshAuthoringSnapshot authoringSnapshot() {
                authoringCalls.incrementAndGet();
                return new ArtMeshAuthoringSnapshot(
                        id(), "src-" + id, sourceGeom, List.of(), List.of(), List.of(), List.of());
            }

            @Override
            public ArtMeshGeometry geometry() {
                geometryCalls.incrementAndGet();
                return keyformGeom;
            }
        };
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
