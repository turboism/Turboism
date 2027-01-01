package dev.turboism.plugin.mcp.domain;

import static org.junit.jupiter.api.Assertions.*;

import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.domain.mesh.artmesh.McpArtMeshGeometryDomain;
import dev.turboism.plugin.mcp.domain.visual.McpRenderDomain;
import dev.turboism.plugin.mcp.domain.visual.McpVisualInspectDomain;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.support.McpVersionSupport;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.*;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * Verifies that all six visual and geometry MCP inspection tools split execution into a brief
 * EDT snapshot phase and an off-EDT compute phase, keeping {@link McpExecutionAffinity#UI_THREAD}
 * routing, exact PNG/metadata parity, cancellation checks, and safe in-process EDT invocation.
 */
final class McpUiSnapshotOffloadTest {

    private final List<InstrumentingUiScheduler> schedulers = new ArrayList<>();

    @AfterEach
    void tearDown() {
        for (InstrumentingUiScheduler scheduler : schedulers) {
            scheduler.close();
        }
        schedulers.clear();
    }

    private InstrumentingUiScheduler newScheduler() {
        final InstrumentingUiScheduler scheduler = new InstrumentingUiScheduler();
        schedulers.add(scheduler);
        return scheduler;
    }

    @Test
    void typedUiSnapshotRunsPrepareAndComputeOffUiThreadAndChecksCancellation() {
        final InstrumentingUiScheduler ui = newScheduler();
        final McpExecutionBridge execution = new McpExecutionBridge(ui);
        final AtomicBoolean prepareOnUi = new AtomicBoolean();
        final AtomicBoolean snapshotOnUi = new AtomicBoolean();
        final AtomicBoolean computeOnUi = new AtomicBoolean();
        final AtomicInteger computeCalls = new AtomicInteger();

        final Map<String, Object> def = Map.of(
                "name",
                "test.two_phase",
                "title",
                "Two Phase",
                "description",
                "Two phase test tool",
                "inputSchema",
                Map.of("type", "object", "properties", Map.of(), "additionalProperties", true),
                "outputSchema",
                Map.of(
                        "type",
                        "object",
                        "properties",
                        Map.of("ok", Map.of("type", "boolean")),
                        "additionalProperties",
                        false));

        final McpRegisteredTool tool = McpRegisteredTool.typedUiSnapshot(
                def,
                McpOperationEffect.READ,
                false,
                McpVersionSupport.unscoped(),
                execution,
                args -> {
                    prepareOnUi.set(ui.isOnUiThread());
                    if (Boolean.TRUE.equals(args.get("invalid"))) {
                        return new McpRegisteredTool.PrepareResult.Complete<>(Map.of("ok", false));
                    }
                    return new McpRegisteredTool.PrepareResult.Ready<>(args.getOrDefault("value", "ok"));
                },
                input -> {
                    snapshotOnUi.set(ui.isOnUiThread());
                    return "snap:" + input;
                },
                snap -> {
                    computeOnUi.set(ui.isOnUiThread());
                    computeCalls.incrementAndGet();
                    return Map.of("ok", true, "value", snap);
                });

        assertEquals(McpExecutionAffinity.UI_THREAD, tool.affinity());

        // 1. Standalone invocation: prepare off-UI, snapshot on-UI, compute off-UI.
        ui.resetMetrics();
        final Map<String, Object> result = tool.invokePublic(Map.of("value", "hello"));
        assertEquals(true, result.get("ok"));
        assertEquals("snap:hello", result.get("value"));
        assertEquals(1, ui.dispatchCount());
        assertFalse(prepareOnUi.get(), "prepare must run off the UI thread");
        assertTrue(snapshotOnUi.get(), "snapshot must run on the UI thread");
        assertFalse(computeOnUi.get(), "compute must run off the UI thread");
        assertEquals(1, computeCalls.get());

        // 2. Pre-EDT argument rejection must not hop onto UiScheduler.
        ui.resetMetrics();
        final Map<String, Object> invalid = tool.invokePublic(Map.of("invalid", true));
        assertEquals(false, invalid.get("ok"));
        assertEquals(0, ui.dispatchCount(), "invalid arguments must fail before hopping to the UI thread");

        // 3. In-process invokeRaw runs sequentially on caller thread without re-enqueuing.
        ui.resetMetrics();
        final Map<String, Object> raw = tool.invokeRaw(Map.of("value", "raw"));
        assertEquals(true, raw.get("ok"));
        assertEquals("snap:raw", raw.get("value"));
        assertEquals(0, ui.dispatchCount(), "invokeRaw must not enqueue onto UiScheduler");

        // 4. Cancellation after snapshot must skip compute and throw CancellationException.
        final McpRequestRegistry registry = new McpRequestRegistry();
        final AtomicInteger cancelComputeCalls = new AtomicInteger();
        final McpRegisteredTool cancellable = McpRegisteredTool.typedUiSnapshot(
                def,
                McpOperationEffect.READ,
                false,
                McpVersionSupport.unscoped(),
                execution,
                args -> {
                    assertTrue(ui.isOnUiThread());
                    registry.cancel("s1", "req-1");
                    return "snap";
                },
                snap -> {
                    cancelComputeCalls.incrementAndGet();
                    return Map.of("ok", true);
                });
        try (McpRequestRegistry.Scope ignored = registry.enter("s1", "req-1")) {
            assertThrows(CancellationException.class, () -> cancellable.invokePublic(Map.of()));
        }
        assertEquals(0, cancelComputeCalls.get(), "cancelled request must not run compute phase");
    }

    @Test
    void allSixHandlersRunComputeOffUiThreadWithExactParityAndNoOffEdtHostReads() {
        final InstrumentingUiScheduler ui = newScheduler();
        final Fixture fixture = new Fixture(ui, 512, 12);

        // 1. turboism.render.capture (512x512)
        verifyToolOffloadAndParity(
                ui,
                fixture.renderCatalog.registration(McpRenderDomain.CAPTURE),
                Map.of("width", 512, "height", 512),
                fixture);

        // 2. turboism.render.art_mesh (texture & deformed)
        verifyToolOffloadAndParity(
                ui,
                fixture.visualCatalog.registration(McpVisualInspectDomain.ART_MESH),
                Map.of("artMeshId", "mesh_0", "mode", "texture", "maxDimension", 512, "padding", 8),
                fixture);
        verifyToolOffloadAndParity(
                ui,
                fixture.visualCatalog.registration(McpVisualInspectDomain.ART_MESH),
                Map.of("artMeshId", "mesh_0", "mode", "deformed", "maxDimension", 512, "padding", 8),
                fixture);

        // 3. turboism.render.texture_atlas (512x512 atlas -> 256 with bounds)
        verifyToolOffloadAndParity(
                ui,
                fixture.visualCatalog.registration(McpVisualInspectDomain.TEXTURE_ATLAS),
                Map.of("atlasId", "atlas-0", "maxDimension", 256, "showMeshBounds", true),
                fixture);

        // 4. turboism.render.deformer (12-mesh composite with bounds)
        verifyToolOffloadAndParity(
                ui,
                fixture.visualCatalog.registration(McpVisualInspectDomain.DEFORMER),
                Map.of("deformerId", "root_deformer", "maxDimension", 512, "padding", 16, "showBounds", true),
                fixture);

        // 5. turboism.authoring.meshes.inspect_texture (with contours and mesh overlay)
        verifyToolOffloadAndParity(
                ui,
                fixture.geometryCatalog.registration(McpArtMeshGeometryDomain.INSPECT_TEXTURE),
                Map.of("artMeshId", "mesh_0", "maxDimension", 512, "overlayMesh", true, "includeContours", true),
                fixture);

        // 6. turboism.authoring.meshes.inspect_silhouette (with body overview & wireframe overlay)
        verifyToolOffloadAndParity(
                ui,
                fixture.geometryCatalog.registration(McpArtMeshGeometryDomain.INSPECT_SILHOUETTE),
                Map.of(
                        "artMeshId",
                        "mesh_0",
                        "maxDimension",
                        512,
                        "includeBodyOverview",
                        true,
                        "bodyOverviewMaxDimension",
                        384,
                        "overlayCurrentMesh",
                        true),
                fixture);

        // 7. turboism.render.inspect (full-model inspect with overlays)
        verifyToolOffloadAndParity(
                ui,
                fixture.visualCatalog.registration(McpVisualInspectDomain.INSPECT),
                Map.of(
                        "maxDimension",
                        512,
                        "overlays",
                        Map.of("wireframe", true, "strain", true, "deformers", true, "bounds", true)),
                fixture);

        // 8. turboism.render.pick (CPU hit-picking in model space, JSON-only)
        verifyToolOffloadAndParity(
                ui,
                fixture.visualCatalog.registration(McpVisualInspectDomain.PICK),
                Map.of(
                        "coordinateSpace",
                        "model",
                        "points",
                        List.of(Map.of("x", 0.0, "y", 0.0), Map.of("x", 0.2, "y", -0.1))),
                fixture,
                false);
    }

    @Test
    void benchmarkBeforeVsAfterEdtHoldTime() {
        final InstrumentingUiScheduler ui = newScheduler();
        final Fixture stdFixture = new Fixture(ui, 512, 12);
        final Fixture atlas4kFixture = new Fixture(ui, 4096, 8);

        final List<BenchmarkCase> cases = List.of(
                new BenchmarkCase(
                        "capture 512x512",
                        stdFixture.renderCatalog.registration(McpRenderDomain.CAPTURE),
                        stdFixture.execution,
                        Map.of("width", 512, "height", 512)),
                new BenchmarkCase(
                        "capture 1024x1024",
                        stdFixture.renderCatalog.registration(McpRenderDomain.CAPTURE),
                        stdFixture.execution,
                        Map.of("width", 1024, "height", 1024)),
                new BenchmarkCase(
                        "texture_atlas 4096->1024",
                        atlas4kFixture.visualCatalog.registration(McpVisualInspectDomain.TEXTURE_ATLAS),
                        atlas4kFixture.execution,
                        Map.of("atlasId", "atlas-0", "maxDimension", 1024, "showMeshBounds", true)),
                new BenchmarkCase(
                        "deformer 12-mesh 512x512",
                        stdFixture.visualCatalog.registration(McpVisualInspectDomain.DEFORMER),
                        stdFixture.execution,
                        Map.of("deformerId", "root_deformer", "maxDimension", 512, "padding", 16, "showBounds", true)),
                new BenchmarkCase(
                        "inspect_silhouette + bodyOverview",
                        stdFixture.geometryCatalog.registration(McpArtMeshGeometryDomain.INSPECT_SILHOUETTE),
                        stdFixture.execution,
                        Map.of(
                                "artMeshId",
                                "mesh_0",
                                "maxDimension",
                                512,
                                "includeBodyOverview",
                                true,
                                "bodyOverviewMaxDimension",
                                384,
                                "overlayCurrentMesh",
                                true)));

        final StringBuilder report = new StringBuilder();
        report.append("\n=== MCP EDT Hold Time Benchmark (Before whole-UI vs After split snapshot/compute) ===\n");
        report.append(String.format(
                "%-35s | %12s | %12s | %10s | %12s | %12s%n",
                "Scenario", "Before EDT", "After EDT", "EDT Drop", "Before Wall", "After Wall"));

        for (BenchmarkCase bc : cases) {
            // Warmup once in both modes to avoid JIT/ImageIO first-call skew.
            bc.tool.invokePublic(bc.args);
            bc.execution.ui(() -> bc.tool.invokeRaw(bc.args));

            final int iterations = 3;
            long beforeEdtNanos = 0;
            long beforeWallNanos = 0;
            long afterEdtNanos = 0;
            long afterWallNanos = 0;

            for (int i = 0; i < iterations; i++) {
                ui.resetMetrics();
                final long t0 = System.nanoTime();
                final Map<String, Object> beforeRes = bc.execution.ui(() -> bc.tool.invokeRaw(bc.args));
                beforeWallNanos += System.nanoTime() - t0;
                ui.awaitIdle();
                beforeEdtNanos += ui.uiHoldNanos();
                assertEquals(false, beforeRes.get("isError"), bc.label + " before failed: " + beforeRes);

                ui.resetMetrics();
                final long t1 = System.nanoTime();
                final Map<String, Object> afterRes = bc.tool.invokePublic(bc.args);
                afterWallNanos += System.nanoTime() - t1;
                ui.awaitIdle();
                afterEdtNanos += ui.uiHoldNanos();
                assertEquals(false, afterRes.get("isError"), bc.label + " after failed: " + afterRes);
            }

            final double beforeEdtMs = (beforeEdtNanos / (double) iterations) / 1_000_000.0;
            final double afterEdtMs = (afterEdtNanos / (double) iterations) / 1_000_000.0;
            final double beforeWallMs = (beforeWallNanos / (double) iterations) / 1_000_000.0;
            final double afterWallMs = (afterWallNanos / (double) iterations) / 1_000_000.0;
            final double dropPct = beforeEdtNanos > 0 ? (1.0 - ((double) afterEdtNanos / beforeEdtNanos)) * 100.0 : 0.0;

            report.append(String.format(
                    "%-35s | %9.2f ms | %9.2f ms | %8.1f%% | %9.2f ms | %9.2f ms%n",
                    bc.label, beforeEdtMs, afterEdtMs, dropPct, beforeWallMs, afterWallMs));

            assertTrue(
                    dropPct >= 80.0,
                    bc.label + " expected >=80% EDT hold time reduction, got " + String.format("%.1f%%", dropPct)
                            + " (before=" + beforeEdtMs + "ms, after=" + afterEdtMs + "ms)");
        }
        System.out.println(report);
    }

    private static void verifyToolOffloadAndParity(
            final InstrumentingUiScheduler ui,
            final McpRegisteredTool tool,
            final Map<String, Object> args,
            final Fixture fixture) {
        verifyToolOffloadAndParity(ui, tool, args, fixture, true);
    }

    private static void verifyToolOffloadAndParity(
            final InstrumentingUiScheduler ui,
            final McpRegisteredTool tool,
            final Map<String, Object> args,
            final Fixture fixture,
            final boolean expectImage) {
        assertEquals(McpExecutionAffinity.UI_THREAD, tool.affinity(), tool.name() + " must retain UI_THREAD affinity");

        // Warmup once so classloading/ImageIO initialization does not distort timing.
        tool.invokePublic(args);
        ui.awaitIdle();

        ui.resetMetrics();
        fixture.offEdtHostCalls.set(0);
        final long startNanos = System.nanoTime();
        final Map<String, Object> publicEnvelope = tool.invokePublic(args);
        final long endNanos = System.nanoTime();
        ui.awaitIdle();
        final long totalNanos = endNanos - startNanos;
        final long uiHoldNanos = ui.uiHoldNanos();
        final long postUiNanos = endNanos - ui.lastUiExitNanos();

        assertEquals(false, publicEnvelope.get("isError"), tool.name() + " returned error: " + publicEnvelope);
        assertEquals(1, ui.dispatchCount(), tool.name() + " should execute exactly one UI snapshot dispatch");
        assertEquals(0, fixture.offEdtHostCalls.get(), tool.name() + " must never touch host objects off the EDT");
        if (expectImage) {
            assertTrue(
                    postUiNanos > uiHoldNanos,
                    tool.name() + " compute work must run after UiScheduler exits (uiHold=" + uiHoldNanos
                            + "ns, postUi=" + postUiNanos + "ns, total=" + totalNanos + "ns)");
        } else {
            // Fast JSON-only tools (such as CPU hit-picking) can finish their off-EDT compute phase
            // before InstrumentingUiScheduler's finally block writes lastExitNanos; verify the UI
            // snapshot ran within the call window without relying on cross-thread nanosecond races.
            assertTrue(uiHoldNanos > 0L, tool.name() + " UI snapshot must execute on UiScheduler");
            assertTrue(
                    ui.lastUiExitNanos() >= startNanos,
                    tool.name() + " UI snapshot exit timestamp must be recorded after invocation start");
        }

        // Execute in-process raw path ON the UI thread (simulating an EDT caller like McpPoseGridDomain)
        // and verify byte-identical PNGs and identical structured metadata.
        ui.resetMetrics();
        fixture.offEdtHostCalls.set(0);
        final Map<String, Object> rawEnvelope = fixture.execution.ui(() -> tool.invokeRaw(args));
        assertEquals(false, rawEnvelope.get("isError"), tool.name() + " raw returned error: " + rawEnvelope);
        assertEquals(1, ui.dispatchCount(), tool.name() + " invokeRaw must not re-enqueue onto UiScheduler");
        assertEquals(0, fixture.offEdtHostCalls.get());

        if (expectImage) {
            assertEquals(
                    extractImages(rawEnvelope),
                    extractImages(publicEnvelope),
                    tool.name() + " must produce byte-equivalent PNGs");
        }
        assertEquals(
                normalizeMetadata(rawEnvelope),
                normalizeMetadata(publicEnvelope),
                tool.name() + " must produce identical structured metadata");
    }

    @SuppressWarnings("unchecked")
    private static List<String> extractImages(final Map<String, Object> envelope) {
        final List<Map<String, Object>> content = (List<Map<String, Object>>) envelope.get("content");
        final List<String> images = new ArrayList<>();
        for (Map<String, Object> block : content) {
            if ("image".equals(block.get("type"))) {
                images.add((String) block.get("data"));
            }
        }
        assertFalse(images.isEmpty(), "expected at least one PNG image block");
        return images;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> normalizeMetadata(final Map<String, Object> envelope) {
        final Map<String, Object> copy = new LinkedHashMap<>((Map<String, Object>) envelope.get("structuredContent"));
        copy.remove("captureId");
        copy.remove("capturedAt");
        return copy;
    }

    private record BenchmarkCase(
            String label, McpRegisteredTool tool, McpExecutionBridge execution, Map<String, Object> args) {}

    /** Single-threaded UiScheduler that measures exact EDT hold duration and thread identity. */
    private static final class InstrumentingUiScheduler implements UiScheduler, AutoCloseable {
        private final AtomicReference<Thread> uiThread = new AtomicReference<>();
        private final ExecutorService executor = Executors.newSingleThreadExecutor(runnable -> {
            final Thread thread = new Thread(runnable, "mcp-test-ui-edt");
            thread.setDaemon(true);
            uiThread.set(thread);
            return thread;
        });
        private final AtomicInteger dispatches = new AtomicInteger();
        private final AtomicLong holdNanos = new AtomicLong();
        private final AtomicLong lastExitNanos = new AtomicLong();

        boolean isOnUiThread() {
            return Thread.currentThread() == uiThread.get();
        }

        void resetMetrics() {
            awaitIdle();
            dispatches.set(0);
            holdNanos.set(0);
            lastExitNanos.set(0);
        }

        void awaitIdle() {
            try {
                executor.submit(() -> {}).get(5, TimeUnit.SECONDS);
            } catch (Exception failure) {
                throw new AssertionError("UI scheduler did not drain", failure);
            }
        }

        int dispatchCount() {
            return dispatches.get();
        }

        long uiHoldNanos() {
            return holdNanos.get();
        }

        long lastUiExitNanos() {
            return lastExitNanos.get();
        }

        @Override
        public Registration runOnUiThread(final Runnable action) {
            dispatches.incrementAndGet();
            executor.execute(() -> {
                final long start = System.nanoTime();
                try {
                    action.run();
                } finally {
                    final long end = System.nanoTime();
                    holdNanos.addAndGet(end - start);
                    lastExitNanos.set(end);
                }
            });
            return () -> {};
        }

        @Override
        public Registration runOnUiThreadLater(final Runnable action, final Duration delay) {
            return runOnUiThread(action);
        }

        @Override
        public void close() {
            executor.shutdownNow();
            try {
                executor.awaitTermination(2, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /** Thread-checked fake Cubism host exposing realistic textures and meshes for all 6 tools. */
    private static final class Fixture {
        final InstrumentingUiScheduler ui;
        final AtomicInteger offEdtHostCalls = new AtomicInteger();
        final McpExecutionBridge execution;
        final McpToolCatalog renderCatalog;
        final McpToolCatalog visualCatalog;
        final McpToolCatalog geometryCatalog;
        final TexturePixels atlasRaster;
        final int[] cachedRender512;
        final int[] cachedRender1024;

        Fixture(final InstrumentingUiScheduler ui, final int atlasSize, final int meshCount) {
            this.ui = ui;
            this.execution = new McpExecutionBridge(ui);
            this.atlasRaster = createPatternTexture(atlasSize);
            this.cachedRender512 = createPatternPixels(512, 512);
            this.cachedRender1024 = createPatternPixels(1024, 1024);

            final List<Drawable> drawables = new ArrayList<>(meshCount);
            final Map<String, Drawable> drawableById = new LinkedHashMap<>();
            for (int i = 0; i < meshCount; i++) {
                final String id = "mesh_" + i;
                final Drawable d = drawableProxy(id, "Mesh " + i, i, meshCount);
                drawables.add(d);
                drawableById.put(id, d);
            }

            final Deformer rootDeformer = deformerProxy("root_deformer", "Root Warp", null);
            final Deformer childDeformer = deformerProxy("child_deformer", "Child Warp", "root_deformer");
            final Map<String, Deformer> deformers = Map.of(
                    "root_deformer", rootDeformer,
                    "child_deformer", childDeformer);

            final AtlasTexture atlas = (AtlasTexture) Proxy.newProxyInstance(
                    AtlasTexture.class.getClassLoader(), new Class<?>[] {AtlasTexture.class}, (p, m, a) -> {
                        checkUiThread();
                        return switch (m.getName()) {
                            case "id" -> new TextureAtlasId("atlas-0");
                            case "name" -> "Atlas 0";
                            case "width", "height" -> atlasSize;
                            default -> throw new UnsupportedOperationException(m.getName());
                        };
                    });

            final Drawables drawablesProxy = (Drawables) Proxy.newProxyInstance(
                    Drawables.class.getClassLoader(), new Class<?>[] {Drawables.class}, (p, m, a) -> {
                        checkUiThread();
                        return switch (m.getName()) {
                            case "all" -> drawables;
                            case "find" -> {
                                final Drawable d = drawableById.get(((ArtMeshId) a[0]).value());
                                if (d == null) throw new NoSuchElementException(a[0].toString());
                                yield d;
                            }
                            default -> throw new UnsupportedOperationException(m.getName());
                        };
                    });

            final Deformers deformersProxy = (Deformers) Proxy.newProxyInstance(
                    Deformers.class.getClassLoader(), new Class<?>[] {Deformers.class}, (p, m, a) -> {
                        checkUiThread();
                        return switch (m.getName()) {
                            case "all" -> List.of(rootDeformer, childDeformer);
                            case "find" -> {
                                final Deformer d = deformers.get(((DeformerId) a[0]).value());
                                if (d == null) throw new NoSuchElementException(a[0].toString());
                                yield d;
                            }
                            default -> throw new UnsupportedOperationException(m.getName());
                        };
                    });

            final ModelTextures texturesProxy = (ModelTextures) Proxy.newProxyInstance(
                    ModelTextures.class.getClassLoader(), new Class<?>[] {ModelTextures.class}, (p, m, a) -> {
                        checkUiThread();
                        return switch (m.getName()) {
                            case "textureAtlases" -> List.of(atlas);
                            case "atlasPixels" -> Optional.of(atlasRaster);
                            case "textureInput" ->
                                Optional.of(new ArtMeshTextureInput(
                                        (ArtMeshId) a[0],
                                        new ModelId("model-guid-1"),
                                        1L,
                                        ArtMeshTextureInput.Kind.TEXTURE_ATLAS_REGION,
                                        Optional.empty(),
                                        Optional.of(new TextureAtlasId("atlas-0"))));
                            default -> throw new UnsupportedOperationException(m.getName());
                        };
                    });

            final Parameters parametersProxy = (Parameters) Proxy.newProxyInstance(
                    Parameters.class.getClassLoader(), new Class<?>[] {Parameters.class}, (p, m, a) -> {
                        checkUiThread();
                        if ("all".equals(m.getName())) return List.<Parameter>of();
                        throw new UnsupportedOperationException(m.getName());
                    });

            final Parts partsProxy = (Parts)
                    Proxy.newProxyInstance(Parts.class.getClassLoader(), new Class<?>[] {Parts.class}, (p, m, a) -> {
                        checkUiThread();
                        if ("all".equals(m.getName())) return List.<Part>of();
                        throw new UnsupportedOperationException(m.getName());
                    });

            final CubismModel modelProxy = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (p, m, a) -> {
                        checkUiThread();
                        return switch (m.getName()) {
                            case "id" -> new ModelId("model-guid-1");
                            case "drawables" -> drawablesProxy;
                            case "deformers" -> deformersProxy;
                            case "textures" -> texturesProxy;
                            case "parameters" -> parametersProxy;
                            case "parts" -> partsProxy;
                            case "renderPixels" -> {
                                final int w = (Integer) a[0];
                                final int h = (Integer) a[1];
                                final int[] src = (w == 512 && h == 512)
                                        ? cachedRender512
                                        : (w == 1024 && h == 1024) ? cachedRender1024 : createPatternPixels(w, h);
                                yield new CubismRenderedPixels(w, h, src);
                            }
                            default -> throw new UnsupportedOperationException(m.getName());
                        };
                    });

            final CubismModelAccess modelsProxy = (CubismModelAccess) Proxy.newProxyInstance(
                    CubismModelAccess.class.getClassLoader(), new Class<?>[] {CubismModelAccess.class}, (p, m, a) -> {
                        checkUiThread();
                        if ("active".equals(m.getName())) return modelProxy;
                        throw new UnsupportedOperationException(m.getName());
                    });

            final dev.turboism.sdk.cubism.history.CubismHistory historyProxy =
                    (dev.turboism.sdk.cubism.history.CubismHistory) Proxy.newProxyInstance(
                            dev.turboism.sdk.cubism.history.CubismHistory.class.getClassLoader(),
                            new Class<?>[] {dev.turboism.sdk.cubism.history.CubismHistory.class},
                            (p, m, a) -> {
                                checkUiThread();
                                if ("snapshot".equals(m.getName())) {
                                    return new HistorySnapshot(
                                            HistorySnapshot.Availability.AVAILABLE, 1L, 1, 0, List.of(), false, false);
                                }
                                throw new UnsupportedOperationException(m.getName());
                            });

            final ModelSnapshot modelSnapshot =
                    new ModelSnapshot("model-1", "TestModel", List.of(), List.of(), List.of(), List.of());
            final DocumentSnapshot documentSnapshot = new DocumentSnapshot(
                    "doc-1", "TestModel", "TestModel.cmo3", Optional.empty(), Optional.of(modelSnapshot));

            final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (p, m, a) -> {
                        checkUiThread();
                        return switch (m.getName()) {
                            case "activeModelDocument" -> Optional.of(documentSnapshot);
                            case "activeModel" -> Optional.of(modelSnapshot);
                            case "model" -> modelsProxy;
                            case "history" -> historyProxy;
                            default -> throw new UnsupportedOperationException(m.getName());
                        };
                    });

            final SelectionQueryService selectionQuery = new SelectionQueryService() {
                @Override
                public SelectionSummary currentSelection() {
                    checkUiThread();
                    return SelectionSummary.empty();
                }

                @Override
                public List<ModelObjectId> selectedIds(final HierarchyNode.Kind kind) {
                    checkUiThread();
                    return kind == HierarchyNode.Kind.ART_MESH ? List.of(new ModelObjectId("mesh_0")) : List.of();
                }
            };

            final McpRenderDomain renderDomain = new McpRenderDomain(facade, execution);
            final McpVisualInspectDomain visualDomain = new McpVisualInspectDomain(facade, execution, renderDomain);
            final McpArtMeshGeometryDomain geometryDomain =
                    new McpArtMeshGeometryDomain(facade, selectionQuery, execution, () -> {
                        checkUiThread();
                        return new McpStoredAuthoringDomain.Context(modelProxy, Map.of());
                    });

            this.renderCatalog = renderDomain.tools();
            this.visualCatalog = visualDomain.tools();
            this.geometryCatalog = geometryDomain.tools();
        }

        private void checkUiThread() {
            if (!ui.isOnUiThread()) {
                offEdtHostCalls.incrementAndGet();
            }
        }

        private Drawable drawableProxy(final String id, final String name, final int index, final int total) {
            final float offset = (index - total / 2.0F) * 0.15F;
            final float[] positions = {
                -0.4F + offset, -0.4F, 0.4F + offset, -0.4F, 0.4F + offset, 0.4F, -0.4F + offset, 0.4F
            };
            final float[] uvs = {0.1F, 0.1F, 0.9F, 0.1F, 0.9F, 0.9F, 0.1F, 0.9F};
            final int[] indices = {0, 1, 2, 0, 2, 3};
            final ArtMeshGeometry geometry = new ArtMeshGeometry(
                    List.of(
                            new Point2(positions[0], positions[1]),
                            new Point2(positions[2], positions[3]),
                            new Point2(positions[4], positions[5]),
                            new Point2(positions[6], positions[7])),
                    List.of(
                            new Point2(uvs[0], uvs[1]),
                            new Point2(uvs[2], uvs[3]),
                            new Point2(uvs[4], uvs[5]),
                            new Point2(uvs[6], uvs[7])),
                    List.of(0, 1, 2, 0, 2, 3));
            final ArtMeshAuthoringSnapshot authoringSnapshot = new ArtMeshAuthoringSnapshot(
                    new ArtMeshId(id), "guid-" + id, geometry, List.of(), List.of(), List.of(), List.of());
            final String parentDef = index % 2 == 0 ? "root_deformer" : "child_deformer";
            return (Drawable) Proxy.newProxyInstance(
                    Drawable.class.getClassLoader(), new Class<?>[] {Drawable.class}, (p, m, a) -> {
                        checkUiThread();
                        return switch (m.getName()) {
                            case "id" -> new ArtMeshId(id);
                            case "name" -> name;
                            case "guid" -> "guid-" + id;
                            case "parentDeformerId" -> Optional.of(new DeformerId(parentDef));
                            case "parentPartId" -> Optional.empty();
                            case "drawOrder" -> 100 + index * 10;
                            case "getOpacity" -> 1.0F;
                            case "visible", "visibleInHierarchy" -> true;
                            case "blendMode" -> BlendMode.NORMAL;
                            case "multiplyColor", "screenColor" -> null;
                            case "textureIndex" -> 0;
                            case "texturePixels" -> Optional.of(atlasRaster);
                            case "vertexPositions" -> floatSeq(positions);
                            case "vertexUvs" -> floatSeq(uvs);
                            case "indices" -> intSeq(indices);
                            case "geometry" -> geometry;
                            case "authoringSnapshot" -> authoringSnapshot;
                            case "evaluationSnapshot" ->
                                new ArtMeshEvaluationSnapshot(
                                        new ArtMeshId(id),
                                        "guid-" + id,
                                        Optional.of(new ArtMeshEvaluationSnapshot.Form(
                                                geometry.positions(), 100 + index * 10, "CANVAS", true)),
                                        new ArtMeshEvaluationSnapshot.ParameterState(0, List.of()),
                                        new ArtMeshEvaluationSnapshot.ParameterState(0, List.of()),
                                        0L);
                            default -> throw new UnsupportedOperationException(m.getName());
                        };
                    });
        }

        private Deformer deformerProxy(final String id, final String name, final String parentId) {
            final List<Point2> pts = List.of(
                    new Point2(-1.0F, -1.0F), new Point2(1.0F, -1.0F), new Point2(-1.0F, 1.0F), new Point2(1.0F, 1.0F));
            final WarpEvaluationSnapshot warpSnap = new WarpEvaluationSnapshot(
                    new DeformerId(id),
                    "guid-" + id,
                    1,
                    1,
                    false,
                    pts,
                    pts,
                    Optional.empty(),
                    false,
                    true,
                    false,
                    false);
            return (Deformer) Proxy.newProxyInstance(
                    WarpDeformer.class.getClassLoader(), new Class<?>[] {WarpDeformer.class}, (p, m, a) -> {
                        checkUiThread();
                        return switch (m.getName()) {
                            case "id" -> new DeformerId(id);
                            case "name" -> name;
                            case "parentDeformerId" ->
                                parentId == null ? Optional.empty() : Optional.of(new DeformerId(parentId));
                            case "parentPartId" -> Optional.empty();
                            case "visible", "visibleInHierarchy" -> true;
                            case "evaluationSnapshot" -> warpSnap;
                            default -> throw new UnsupportedOperationException(m.getName());
                        };
                    });
        }

        private FloatSequence floatSeq(final float[] values) {
            return (FloatSequence) Proxy.newProxyInstance(
                    FloatSequence.class.getClassLoader(), new Class<?>[] {FloatSequence.class}, (p, m, a) -> {
                        checkUiThread();
                        return switch (m.getName()) {
                            case "size" -> values.length;
                            case "get" -> values[(Integer) a[0]];
                            default -> throw new UnsupportedOperationException(m.getName());
                        };
                    });
        }

        private IntSequence intSeq(final int[] values) {
            return (IntSequence) Proxy.newProxyInstance(
                    IntSequence.class.getClassLoader(), new Class<?>[] {IntSequence.class}, (p, m, a) -> {
                        checkUiThread();
                        return switch (m.getName()) {
                            case "size" -> values.length;
                            case "get" -> values[(Integer) a[0]];
                            default -> throw new UnsupportedOperationException(m.getName());
                        };
                    });
        }

        private static TexturePixels createPatternTexture(final int size) {
            final int[] argb = new int[size * size];
            final double cx = size * 0.5;
            final double cy = size * 0.5;
            final double r = size * 0.35;
            final double r2 = r * r;
            for (int y = 0; y < size; y++) {
                final double dy = y - cy;
                for (int x = 0; x < size; x++) {
                    final double dx = x - cx;
                    if (dx * dx + dy * dy <= r2) {
                        final int red = (x * 255) / size;
                        final int green = (y * 255) / size;
                        final int blue = ((x ^ y) & 0xFF);
                        argb[y * size + x] = (0xFF << 24) | (red << 16) | (green << 8) | blue;
                    }
                }
            }
            return new TexturePixels(size, size, argb, new double[] {size, 0.0, 0.0, 0.0, size, 0.0});
        }

        private static int[] createPatternPixels(final int width, final int height) {
            final int[] argb = new int[width * height];
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    final int red = (x * 255) / width;
                    final int green = (y * 255) / height;
                    final int blue = ((x * 7 + y * 13) & 0xFF);
                    argb[y * width + x] = (0xFF << 24) | (red << 16) | (green << 8) | blue;
                }
            }
            return argb;
        }
    }
}
