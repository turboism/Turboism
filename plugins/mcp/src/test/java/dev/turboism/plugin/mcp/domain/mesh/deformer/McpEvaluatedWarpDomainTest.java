package dev.turboism.plugin.mcp.domain.mesh.deformer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpAuthoringSnapshotStore;
import dev.turboism.plugin.mcp.domain.common.McpStoredAuthoringDomain;
import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.transport.McpExecutionAffinity;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRegisteredTool;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.Canvas;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpEvaluationSnapshot;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

final class McpEvaluatedWarpDomainTest {

    private static final String DOC_ID = "doc-1";
    private static final String MODEL_ID = "model-1";
    private static final String WARP_ID = "D_WARP_1";

    @Test
    @SuppressWarnings("unchecked")
    void readsEvaluatedWarpWithCanvasMetricsAndWritesBackWithCasAndIdempotency() {
        final AtomicReference<WarpEvaluationSnapshot> currentSnapshot =
                new AtomicReference<>(new WarpEvaluationSnapshot(
                        new DeformerId(WARP_ID),
                        "guid-warp-1",
                        1,
                        1,
                        true,
                        List.of(
                                new Point2(100f, 200f),
                                new Point2(300f, 200f),
                                new Point2(100f, 400f),
                                new Point2(300f, 400f)),
                        List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(0f, 1f), new Point2(1f, 1f)),
                        Optional.of("form-guid-default"),
                        true,
                        true,
                        false,
                        true));

        final WarpDeformer warp = (WarpDeformer) Proxy.newProxyInstance(
                WarpDeformer.class.getClassLoader(),
                new Class<?>[] {WarpDeformer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new DeformerId(WARP_ID);
                    case "parentPartId" -> Optional.of(new PartId("PartHead"));
                    case "parentDeformerId" -> Optional.of(new DeformerId("D_PARENT"));
                    case "evaluationSnapshot" -> currentSnapshot.get();
                    case "setCurrentKeyformCanvasPositions" -> {
                        final WarpEvaluationSnapshot expected = (WarpEvaluationSnapshot) args[0];
                        final List<Point2> updatedCanvas = (List<Point2>) args[1];
                        assertEquals(currentSnapshot.get(), expected);
                        currentSnapshot.set(new WarpEvaluationSnapshot(
                                expected.deformerId(),
                                expected.sourceGuid(),
                                expected.rows(),
                                expected.columns(),
                                expected.quadTransform(),
                                updatedCanvas,
                                expected.localControlPoints(),
                                expected.currentKeyformGuid(),
                                expected.currentKeyformStored(),
                                expected.currentKeyformIsDefault(),
                                expected.defaultKeyformLocked(),
                                expected.hasMorphTargets()));
                        yield null;
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final Canvas canvas = (Canvas) Proxy.newProxyInstance(
                Canvas.class.getClassLoader(),
                new Class<?>[] {Canvas.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "widthPixels" -> 2048f;
                    case "heightPixels" -> 2048f;
                    case "originXPixels" -> 1024f;
                    case "originYPixels" -> 1024f;
                    case "pixelsPerUnit" -> 1024f;
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final Deformers deformers = (Deformers) Proxy.newProxyInstance(
                Deformers.class.getClassLoader(),
                new Class<?>[] {Deformers.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "find" -> warp;
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "deformers" -> deformers;
                    case "canvas" -> canvas;
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final AuthoringTransactionService txService = (AuthoringTransactionService) Proxy.newProxyInstance(
                AuthoringTransactionService.class.getClassLoader(),
                new Class<?>[] {AuthoringTransactionService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "execute" -> {
                        final var options = (AuthoringTransactionOptions) args[0];
                        final var work = (AuthoringTransactionWork<?>) args[1];
                        final Object value = work.run();
                        final HistorySnapshot snap = HistorySnapshot.unavailable();
                        final var receipt = new AuthoringTransactionReceipt(
                                "tx-1", options.label(), snap, snap, Optional.of("hist-entry-1"));
                        yield AuthoringTransactionResult.committed(value, receipt);
                    }
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "authoringTransactions" -> txService;
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final Map<String, Object> binding = Map.of(
                "documentId",
                DOC_ID,
                "modelId",
                MODEL_ID,
                "historyGeneration",
                1,
                "historyRevision",
                1,
                "historyDocumentBinding",
                "doc-bind",
                "historyManagerBinding",
                "mgr-bind");
        final UiScheduler inlineScheduler = new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                work.run();
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                work.run();
                return () -> {};
            }
        };
        final McpExecutionBridge direct = new McpExecutionBridge(inlineScheduler);
        final McpToolCatalog catalog = new McpEvaluatedWarpDomain(
                        facade,
                        new McpAuthoringSnapshotStore(),
                        direct,
                        () -> new McpStoredAuthoringDomain.Context(model, binding))
                .tools();

        final Map<String, Object> readResult =
                McpRequestRegistry.inSession("test-session", () -> (Map<String, Object>) catalog.call(
                                McpEvaluatedWarpDomain.READ,
                                Map.of("documentId", DOC_ID, "modelId", MODEL_ID, "objectId", WARP_ID))
                        .get("structuredContent"));
        assertEquals(Boolean.TRUE, readResult.get("ok"));
        final String snapshotId = (String) readResult.get("snapshotId");
        assertNotNull(snapshotId);
        final List<Map<String, Object>> rows = (List<Map<String, Object>>) readResult.get("rows");
        assertEquals(2, rows.size());
        assertEquals("warp_evaluated_meta", rows.get(0).get("kind"));
        assertEquals(Boolean.TRUE, rows.get(0).get("hasMorphTargets"));
        assertEquals(2048.0, ((Map<String, Object>) rows.get(0).get("canvas")).get("widthPixels"));

        final List<Map<String, Object>> targetPoints = List.of(
                Map.of("x", 110.0, "y", 210.0),
                Map.of("x", 310.0, "y", 210.0),
                Map.of("x", 110.0, "y", 410.0),
                Map.of("x", 310.0, "y", 410.0));
        final Map<String, Object> writeArgs = Map.of(
                "documentId", DOC_ID,
                "modelId", MODEL_ID,
                "operationId", "op-warp-1",
                "objectId", WARP_ID,
                "snapshotId", snapshotId,
                "canvasControlPoints", targetPoints);

        final Map<String, Object> writeResult = McpRequestRegistry.inSession("test-session", () -> (Map<String, Object>)
                catalog.call(McpEvaluatedWarpDomain.WRITE, writeArgs).get("structuredContent"));
        assertEquals(Boolean.TRUE, writeResult.get("ok"), () -> "writeResult=" + writeResult);
        assertEquals("APPLIED", writeResult.get("outcome"));
        assertEquals(Boolean.TRUE, writeResult.get("readbackVerified"));
        assertEquals(0.0, ((Number) writeResult.get("maxCanvasResidual")).doubleValue(), 1.0E-5);

        // Idempotent replay with same operationId and payload returns cached result without re-executing.
        final Map<String, Object> replay = McpRequestRegistry.inSession("test-session", () -> (Map<String, Object>)
                catalog.call(McpEvaluatedWarpDomain.WRITE, writeArgs).get("structuredContent"));
        assertEquals(writeResult, replay);

        // Same operationId with different payload fails with OPERATION_ID_CONFLICT.
        final Map<String, Object> conflict =
                McpRequestRegistry.inSession("test-session", () -> (Map<String, Object>) catalog.call(
                                McpEvaluatedWarpDomain.WRITE,
                                Map.of(
                                        "documentId", DOC_ID,
                                        "modelId", MODEL_ID,
                                        "operationId", "op-warp-1",
                                        "objectId", WARP_ID,
                                        "snapshotId", snapshotId,
                                        "canvasControlPoints",
                                                List.of(
                                                        Map.of("x", 0.0, "y", 0.0),
                                                        Map.of("x", 1.0, "y", 0.0),
                                                        Map.of("x", 0.0, "y", 1.0),
                                                        Map.of("x", 1.0, "y", 1.0))))
                        .get("structuredContent"));
        assertFalse((Boolean) conflict.get("ok"));
        assertEquals("OPERATION_ID_CONFLICT", ((Map<String, Object>) conflict.get("error")).get("code"));
    }

    @Test
    @SuppressWarnings("unchecked")
    void offloadsEvaluatedWarpReadProjectionAndPaginationOffUiThreadAndRejectsInvalidRequestsBeforeEdt() {
        final AtomicReference<Thread> uiThread = new AtomicReference<>();
        final AtomicInteger uiDispatches = new AtomicInteger();
        final ExecutorService uiExecutor = Executors.newSingleThreadExecutor(runnable -> {
            final Thread thread = new Thread(runnable, "test-evaluated-warp-ui");
            thread.setDaemon(true);
            uiThread.set(thread);
            return thread;
        });
        final UiScheduler ui = new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                uiDispatches.incrementAndGet();
                final var future = uiExecutor.submit(work);
                return () -> future.cancel(false);
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                throw new UnsupportedOperationException("Delayed UI scheduling is not used");
            }
        };
        try {
            final AtomicBoolean storeClockOnUi = new AtomicBoolean(false);
            final AtomicBoolean hostReadOffUi = new AtomicBoolean(false);
            final AtomicInteger nativeReads = new AtomicInteger();
            final Runnable assertUi = () -> {
                if (Thread.currentThread() != uiThread.get()) hostReadOffUi.set(true);
            };
            final WarpEvaluationSnapshot snapshot = new WarpEvaluationSnapshot(
                    new DeformerId(WARP_ID),
                    "guid-warp-1",
                    1,
                    1,
                    true,
                    List.of(
                            new Point2(100f, 200f),
                            new Point2(300f, 200f),
                            new Point2(100f, 400f),
                            new Point2(300f, 400f)),
                    List.of(new Point2(0f, 0f), new Point2(1f, 0f), new Point2(0f, 1f), new Point2(1f, 1f)),
                    Optional.of("form-guid-default"),
                    true,
                    true,
                    false,
                    false);
            final WarpDeformer warp = (WarpDeformer) Proxy.newProxyInstance(
                    WarpDeformer.class.getClassLoader(), new Class<?>[] {WarpDeformer.class}, (proxy, method, args) -> {
                        assertUi.run();
                        return switch (method.getName()) {
                            case "parentPartId" -> Optional.of(new PartId("PartHead"));
                            case "parentDeformerId" -> Optional.of(new DeformerId("D_PARENT"));
                            case "evaluationSnapshot" -> {
                                nativeReads.incrementAndGet();
                                yield snapshot;
                            }
                            default -> throw new UnsupportedOperationException(method.getName());
                        };
                    });
            final Canvas canvas = (Canvas) Proxy.newProxyInstance(
                    Canvas.class.getClassLoader(), new Class<?>[] {Canvas.class}, (proxy, method, args) -> {
                        assertUi.run();
                        return switch (method.getName()) {
                            case "widthPixels" -> 2048f;
                            case "heightPixels" -> 2048f;
                            case "originXPixels" -> 1024f;
                            case "originYPixels" -> 1024f;
                            case "pixelsPerUnit" -> 1024f;
                            default -> throw new UnsupportedOperationException(method.getName());
                        };
                    });
            final Deformers deformers = (Deformers) Proxy.newProxyInstance(
                    Deformers.class.getClassLoader(), new Class<?>[] {Deformers.class}, (proxy, method, args) -> {
                        assertUi.run();
                        if ("find".equals(method.getName())) return warp;
                        throw new UnsupportedOperationException(method.getName());
                    });
            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (proxy, method, args) -> {
                        assertUi.run();
                        return switch (method.getName()) {
                            case "deformers" -> deformers;
                            case "canvas" -> canvas;
                            default -> throw new UnsupportedOperationException(method.getName());
                        };
                    });
            final CubismFacade facade = (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                        throw new UnsupportedOperationException(method.getName());
                    });
            final Map<String, Object> binding = Map.of(
                    "documentId",
                    DOC_ID,
                    "modelId",
                    MODEL_ID,
                    "historyGeneration",
                    1,
                    "historyRevision",
                    1,
                    "historyDocumentBinding",
                    "doc-bind",
                    "historyManagerBinding",
                    "mgr-bind");
            final var store = new McpAuthoringSnapshotStore(() -> {
                if (Thread.currentThread() == uiThread.get()) storeClockOnUi.set(true);
                return 1_000L;
            });
            final McpToolCatalog catalog = new McpEvaluatedWarpDomain(facade, store, new McpExecutionBridge(ui), () -> {
                        assertUi.run();
                        return new McpStoredAuthoringDomain.Context(model, binding);
                    })
                    .tools();

            final McpRegisteredTool readTool = catalog.registration(McpEvaluatedWarpDomain.READ);
            assertEquals(McpExecutionAffinity.UI_THREAD, readTool.affinity());
            assertTrue(readTool.transactionEligible());

            // Pre-EDT invalid arguments and missing snapshotId fail with zero UI dispatches.
            final var badOffset = McpRequestRegistry.inSession("test-session", () -> (Map<String, Object>) catalog.call(
                            McpEvaluatedWarpDomain.READ,
                            Map.of("documentId", DOC_ID, "modelId", MODEL_ID, "objectId", WARP_ID, "offset", 1))
                    .get("structuredContent"));
            assertFalse((Boolean) badOffset.get("ok"));
            assertEquals("INVALID_ARGUMENT", ((Map<String, Object>) badOffset.get("error")).get("code"));

            final var missingSnapshot =
                    McpRequestRegistry.inSession("test-session", () -> (Map<String, Object>) catalog.call(
                                    McpEvaluatedWarpDomain.READ,
                                    Map.of(
                                            "documentId",
                                            DOC_ID,
                                            "modelId",
                                            MODEL_ID,
                                            "objectId",
                                            WARP_ID,
                                            "snapshotId",
                                            "missing-warp-snap"))
                            .get("structuredContent"));
            assertFalse((Boolean) missingSnapshot.get("ok"));
            assertEquals("NOT_FOUND", ((Map<String, Object>) missingSnapshot.get("error")).get("code"));
            assertEquals(0, uiDispatches.get(), "Pre-EDT validation errors must not dispatch onto the UI thread");

            // Page-0 read captures on UI thread and projects/stores/encodes off UI thread.
            final var first = McpRequestRegistry.inSession("test-session", () -> (Map<String, Object>) catalog.call(
                            McpEvaluatedWarpDomain.READ,
                            Map.of("documentId", DOC_ID, "modelId", MODEL_ID, "objectId", WARP_ID, "limit", 1))
                    .get("structuredContent"));
            assertEquals(Boolean.TRUE, first.get("ok"), first.toString());
            assertEquals(1, uiDispatches.get());
            assertEquals(1, nativeReads.get());
            assertFalse(hostReadOffUi.get(), "Host reads must run on the UI thread");
            assertFalse(storeClockOnUi.get(), "Snapshot store put must run off the UI thread");

            // Cached pagination verifies binding on UI thread and encodes page off UI thread.
            uiDispatches.set(0);
            storeClockOnUi.set(false);
            hostReadOffUi.set(false);
            final var page2 = McpRequestRegistry.inSession("test-session", () -> (Map<String, Object>) catalog.call(
                            McpEvaluatedWarpDomain.READ,
                            Map.of(
                                    "documentId",
                                    DOC_ID,
                                    "modelId",
                                    MODEL_ID,
                                    "objectId",
                                    WARP_ID,
                                    "snapshotId",
                                    first.get("snapshotId"),
                                    "offset",
                                    1,
                                    "limit",
                                    1))
                    .get("structuredContent"));
            assertEquals(Boolean.TRUE, page2.get("ok"), page2.toString());
            assertEquals(1, uiDispatches.get());
            assertEquals(1, nativeReads.get(), "Cached pagination must not re-read warp.evaluationSnapshot()");
            assertFalse(hostReadOffUi.get(), "Context binding check must run on the UI thread");
            assertFalse(storeClockOnUi.get(), "Snapshot store get must run off the UI thread");
        } finally {
            uiExecutor.shutdownNow();
            try {
                uiExecutor.awaitTermination(5, TimeUnit.SECONDS);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
