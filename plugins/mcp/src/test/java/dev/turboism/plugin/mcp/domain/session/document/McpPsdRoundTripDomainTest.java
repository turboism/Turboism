package dev.turboism.plugin.mcp.domain.session.document;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.plugin.mcp.domain.common.McpToolCatalog;
import dev.turboism.plugin.mcp.support.McpOperationEffect;
import dev.turboism.plugin.mcp.transport.McpExecutionBridge;
import dev.turboism.plugin.mcp.transport.McpRequestRegistry;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.history.CubismHistory;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.RawTexture;
import dev.turboism.sdk.cubism.psd.PsdEditFile;
import dev.turboism.sdk.cubism.psd.PsdExportResult;
import dev.turboism.sdk.cubism.psd.PsdFileRevision;
import dev.turboism.sdk.cubism.psd.PsdReplaceResult;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/** Unit tests for session-scoped async PSD round-trip tools. */
final class McpPsdRoundTripDomainTest {

    @Test
    void exportObserveSaveReplaceAndReleaseUseOpaqueTokensWithoutFilesystemPaths() {
        final PsdHarness harness = new PsdHarness();
        final McpPsdRoundTripDomain domain = new McpPsdRoundTripDomain(harness.facade(), harness.execution());
        final McpToolCatalog tools = domain.tools();

        // Tool registrations: status is READ+eligible, export/replace/release are ineligible.
        assertFalse(tools.registration(McpPsdRoundTripDomain.EXPORT).transactionEligible());
        assertEquals(
                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                tools.registration(McpPsdRoundTripDomain.EXPORT).effect());
        assertTrue(tools.registration(McpPsdRoundTripDomain.STATUS).transactionEligible());
        assertEquals(
                McpOperationEffect.READ,
                tools.registration(McpPsdRoundTripDomain.STATUS).effect());
        assertFalse(tools.registration(McpPsdRoundTripDomain.REPLACE).transactionEligible());
        assertEquals(
                McpOperationEffect.UNDOABLE_WRITE,
                tools.registration(McpPsdRoundTripDomain.REPLACE).effect());
        assertFalse(tools.registration(McpPsdRoundTripDomain.RELEASE).transactionEligible());
        assertEquals(
                McpOperationEffect.EXTERNAL_SIDE_EFFECT,
                tools.registration(McpPsdRoundTripDomain.RELEASE).effect());

        // Schemas must never expose filesystem path fields.
        for (Map<String, Object> def : tools.definitions()) {
            final String serialized = Json.stringify(def).toLowerCase();
            assertFalse(serialized.contains("\"path\""), "Schema must not expose path field: " + def.get("name"));
            assertFalse(
                    serialized.contains("\"filepath\""), "Schema must not expose filePath field: " + def.get("name"));
        }

        // 1. Export in session-A.
        final Map<String, Object> exportStart = callInSession(
                tools,
                "session-A",
                McpPsdRoundTripDomain.EXPORT,
                Map.of("expectedState", harness.expectedState(), "rawImageId", "raw-1"));
        assertEquals(Boolean.TRUE, exportStart.get("ok"), exportStart.toString());
        final String exportJobId = (String) exportStart.get("jobId");
        assertNotNull(exportJobId);
        assertEquals("RUNNING", exportStart.get("status"));

        // Complete export with fake PsdEditFile + initial revision.
        final PsdFileRevision rev0 = new FakeRevision("r0");
        harness.exportFuture.complete(new PsdExportResult(
                PsdExportResult.Status.EXPORTED,
                "SAVED_UNVERIFIED",
                new RawImageId("raw-1"),
                Optional.of(harness.editFile),
                Optional.of(rev0)));

        // 2. Poll job status in session-A.
        final Map<String, Object> exportDone =
                callInSession(tools, "session-A", McpPsdRoundTripDomain.STATUS, Map.of("jobId", exportJobId));
        assertEquals(Boolean.TRUE, exportDone.get("ok"), exportDone.toString());
        assertEquals("EXPORTED", exportDone.get("status"));
        final String handleId = (String) exportDone.get("handleId");
        final String initialRevId = (String) exportDone.get("revisionId");
        assertNotNull(handleId);
        assertNotNull(initialRevId);
        assertFalse(Json.stringify(exportDone).contains("/tmp/"), "No filesystem path may leak");

        // 3. Foreign session cannot read job or handle status or replace/release.
        final Map<String, Object> foreignJob =
                callInSession(tools, "session-B", McpPsdRoundTripDomain.STATUS, Map.of("jobId", exportJobId));
        assertEquals(Boolean.FALSE, foreignJob.get("ok"));
        assertEquals("UNKNOWN_JOB", foreignJob.get("code"));

        final Map<String, Object> foreignHandle =
                callInSession(tools, "session-B", McpPsdRoundTripDomain.STATUS, Map.of("handleId", handleId));
        assertEquals(Boolean.FALSE, foreignHandle.get("ok"));
        assertEquals("UNKNOWN_HANDLE", foreignHandle.get("code"));

        final Map<String, Object> foreignRelease =
                callInSession(tools, "session-B", McpPsdRoundTripDomain.RELEASE, Map.of("handleId", handleId));
        assertEquals(Boolean.FALSE, foreignRelease.get("ok"));
        assertEquals("UNKNOWN_HANDLE", foreignRelease.get("code"));
        assertEquals(0, harness.stopCount.get(), "Foreign release must not stop handle");

        // 4. Observe external save -> new opaque revisionId appears on handle status.
        final PsdFileRevision rev1 = new FakeRevision("r1");
        harness.emitSave(rev1);

        final Map<String, Object> handleStatus =
                callInSession(tools, "session-A", McpPsdRoundTripDomain.STATUS, Map.of("handleId", handleId));
        assertEquals(Boolean.TRUE, handleStatus.get("ok"), handleStatus.toString());
        final String latestRevId = (String) handleStatus.get("latestRevisionId");
        assertNotNull(latestRevId);
        assertNotEquals(initialRevId, latestRevId);

        // 5. Unknown revisionId is rejected before native replace is invoked.
        final Map<String, Object> badRevision = callInSession(
                tools,
                "session-A",
                McpPsdRoundTripDomain.REPLACE,
                Map.of(
                        "expectedState",
                        harness.expectedState(),
                        "rawImageId",
                        "raw-1",
                        "handleId",
                        handleId,
                        "revisionId",
                        "non-existent-rev"));
        assertEquals(Boolean.FALSE, badRevision.get("ok"));
        assertEquals("UNKNOWN_REVISION", badRevision.get("code"));
        assertEquals(0, harness.replaceCalls.get());

        // 6. Replace with valid handleId + latestRevId dispatches exact native objects.
        final Map<String, Object> replaceStart = callInSession(
                tools,
                "session-A",
                McpPsdRoundTripDomain.REPLACE,
                Map.of(
                        "expectedState",
                        harness.expectedState(),
                        "rawImageId",
                        "raw-1",
                        "handleId",
                        handleId,
                        "revisionId",
                        latestRevId));
        assertEquals(Boolean.TRUE, replaceStart.get("ok"), replaceStart.toString());
        final String replaceJobId = (String) replaceStart.get("jobId");
        assertEquals(1, harness.replaceCalls.get());
        assertEquals(rev1, harness.lastReplaceRevision.get());

        harness.replaceFuture.complete(new PsdReplaceResult(
                PsdReplaceResult.Status.APPLIED,
                "REPLACED",
                new RawImageId("raw-1"),
                Optional.of(new RawImageId("raw-1")),
                Optional.of(rev1),
                Optional.empty()));

        final Map<String, Object> replaceDone =
                callInSession(tools, "session-A", McpPsdRoundTripDomain.STATUS, Map.of("jobId", replaceJobId));
        assertEquals(Boolean.TRUE, replaceDone.get("ok"), replaceDone.toString());
        assertEquals("APPLIED", replaceDone.get("status"));
        assertEquals(latestRevId, replaceDone.get("consumedRevisionId"));

        // 7. Release stops the PsdEditFile and revokes the handle.
        final Map<String, Object> released =
                callInSession(tools, "session-A", McpPsdRoundTripDomain.RELEASE, Map.of("handleId", handleId));
        assertEquals(Boolean.TRUE, released.get("ok"), released.toString());
        assertEquals(Boolean.TRUE, released.get("released"));
        assertEquals(1, harness.stopCount.get());

        final Map<String, Object> afterRelease =
                callInSession(tools, "session-A", McpPsdRoundTripDomain.STATUS, Map.of("handleId", handleId));
        assertEquals(Boolean.FALSE, afterRelease.get("ok"));
        assertEquals("UNKNOWN_HANDLE", afterRelease.get("code"));

        domain.close();
    }

    @Test
    void dropSessionAndCloseInvokeStopOnOwnedHandlesOnly() {
        final PsdHarness harness = new PsdHarness();
        final McpPsdRoundTripDomain domain = new McpPsdRoundTripDomain(harness.facade(), harness.execution());
        final McpToolCatalog tools = domain.tools();

        final Map<String, Object> start = callInSession(
                tools,
                "session-A",
                McpPsdRoundTripDomain.EXPORT,
                Map.of("expectedState", harness.expectedState(), "rawImageId", "raw-1"));
        assertEquals(Boolean.TRUE, start.get("ok"));
        harness.exportFuture.complete(new PsdExportResult(
                PsdExportResult.Status.EXPORTED,
                "SAVED_UNVERIFIED",
                new RawImageId("raw-1"),
                Optional.of(harness.editFile),
                Optional.of(new FakeRevision("r0"))));

        // Dropping an unrelated session must not release session-A's handle.
        domain.dropSession("session-B");
        assertEquals(0, harness.stopCount.get());

        // Dropping session-A must invoke PsdEditFile#stop() once.
        domain.dropSession("session-A");
        assertEquals(1, harness.stopCount.get());

        // Closing afterwards is idempotent.
        domain.close();
        assertEquals(1, harness.stopCount.get());
    }

    @Test
    void replacePsdPopulatesLayerDiffAndMeshCoverageSummaryWhenRelationsAndPixelsAvailable() {
        final PsdHarness harness = new PsdHarness();
        final var rawBefore = new RawImageId("raw-1");
        final var rawAfter = new RawImageId("raw-2");
        final var imgId = new dev.turboism.sdk.cubism.id.ModelImageId("img-1");
        final var meshClipped = new dev.turboism.sdk.cubism.id.ArtMeshId("mesh-clipped");
        final var meshCovered = new dev.turboism.sdk.cubism.id.ArtMeshId("mesh-covered");

        final var retainedBefore = new dev.turboism.sdk.cubism.model.RawLayerDetails(
                new dev.turboism.sdk.cubism.id.RawLayerId("rl-1"),
                rawBefore,
                dev.turboism.sdk.cubism.model.RawLayerDetails.EntryKind.PIXEL,
                "Face",
                Optional.of("10"),
                List.of());
        final var removed = new dev.turboism.sdk.cubism.model.RawLayerDetails(
                new dev.turboism.sdk.cubism.id.RawLayerId("rl-2"),
                rawBefore,
                dev.turboism.sdk.cubism.model.RawLayerDetails.EntryKind.PIXEL,
                "OldHat",
                Optional.of("11"),
                List.of());
        final var retainedAfter = new dev.turboism.sdk.cubism.model.RawLayerDetails(
                new dev.turboism.sdk.cubism.id.RawLayerId("rl-1"),
                rawAfter,
                dev.turboism.sdk.cubism.model.RawLayerDetails.EntryKind.PIXEL,
                "Face",
                Optional.of("10"),
                List.of());
        final var added = new dev.turboism.sdk.cubism.model.RawLayerDetails(
                new dev.turboism.sdk.cubism.id.RawLayerId("rl-3"),
                rawAfter,
                dev.turboism.sdk.cubism.model.RawLayerDetails.EntryKind.PIXEL,
                "NewHat",
                Optional.of("12"),
                List.of());

        final dev.turboism.sdk.cubism.model.ModelImageEntry imgEntry =
                new dev.turboism.sdk.cubism.model.ModelImageEntry() {
                    @Override
                    public dev.turboism.sdk.cubism.id.ModelImageId id() {
                        return imgId;
                    }

                    @Override
                    public String name() {
                        return "Face";
                    }

                    @Override
                    public int width() {
                        return 16;
                    }

                    @Override
                    public int height() {
                        return 16;
                    }
                };
        final RawTexture rawBeforeTex = new RawTexture() {
            @Override
            public RawImageId id() {
                return rawBefore;
            }

            @Override
            public String name() {
                return "char.psd";
            }

            @Override
            public int width() {
                return 16;
            }

            @Override
            public int height() {
                return 16;
            }
        };
        final RawTexture rawAfterTex = new RawTexture() {
            @Override
            public RawImageId id() {
                return rawAfter;
            }

            @Override
            public String name() {
                return "char.psd";
            }

            @Override
            public int width() {
                return 16;
            }

            @Override
            public int height() {
                return 16;
            }
        };

        harness.beforeRelations = new dev.turboism.sdk.cubism.model.TextureRelationsSnapshot(
                dev.turboism.sdk.cubism.model.TextureRelationsSnapshot.Availability.AVAILABLE,
                "doc-1",
                1L,
                1L,
                List.of(new dev.turboism.sdk.cubism.model.RawImageDetails(
                        rawBeforeTex,
                        dev.turboism.sdk.cubism.model.RawImageDetails.SourceKind.PSD,
                        List.of(retainedBefore, removed),
                        false,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())),
                List.of(new dev.turboism.sdk.cubism.model.ModelImageRelation(
                        imgId,
                        imgEntry,
                        List.of(rawBefore),
                        Optional.of(rawBefore),
                        Map.of(),
                        List.of(meshClipped, meshCovered))),
                List.of(),
                List.of());

        final var afterRelations = new dev.turboism.sdk.cubism.model.TextureRelationsSnapshot(
                dev.turboism.sdk.cubism.model.TextureRelationsSnapshot.Availability.AVAILABLE,
                "doc-1",
                1L,
                2L,
                List.of(new dev.turboism.sdk.cubism.model.RawImageDetails(
                        rawAfterTex,
                        dev.turboism.sdk.cubism.model.RawImageDetails.SourceKind.PSD,
                        List.of(retainedAfter, added),
                        true,
                        Optional.empty(),
                        Optional.empty(),
                        Optional.empty())),
                List.of(new dev.turboism.sdk.cubism.model.ModelImageRelation(
                        imgId,
                        imgEntry,
                        List.of(rawAfter),
                        Optional.of(rawAfter),
                        Map.of(),
                        List.of(meshClipped, meshCovered))),
                List.of(),
                List.of());

        final int[] argb = new int[16 * 16];
        java.util.Arrays.fill(argb, 0xFFFFFFFF);
        final var tex = new dev.turboism.sdk.cubism.model.TexturePixels(16, 16, argb);
        final var halfQuad = new dev.turboism.sdk.cubism.model.ArtMeshGeometry(
                List.of(
                        new dev.turboism.sdk.cubism.model.Point2(0f, 0f),
                        new dev.turboism.sdk.cubism.model.Point2(0.5f, 0f),
                        new dev.turboism.sdk.cubism.model.Point2(0.5f, 1f),
                        new dev.turboism.sdk.cubism.model.Point2(0f, 1f)),
                List.of(
                        new dev.turboism.sdk.cubism.model.Point2(0f, 0f),
                        new dev.turboism.sdk.cubism.model.Point2(0.5f, 0f),
                        new dev.turboism.sdk.cubism.model.Point2(0.5f, 1f),
                        new dev.turboism.sdk.cubism.model.Point2(0f, 1f)),
                List.of(0, 1, 2, 0, 2, 3));
        final var fullQuad = new dev.turboism.sdk.cubism.model.ArtMeshGeometry(
                List.of(
                        new dev.turboism.sdk.cubism.model.Point2(0f, 0f),
                        new dev.turboism.sdk.cubism.model.Point2(1f, 0f),
                        new dev.turboism.sdk.cubism.model.Point2(1f, 1f),
                        new dev.turboism.sdk.cubism.model.Point2(0f, 1f)),
                List.of(
                        new dev.turboism.sdk.cubism.model.Point2(0f, 0f),
                        new dev.turboism.sdk.cubism.model.Point2(1f, 0f),
                        new dev.turboism.sdk.cubism.model.Point2(1f, 1f),
                        new dev.turboism.sdk.cubism.model.Point2(0f, 1f)),
                List.of(0, 1, 2, 0, 2, 3));
        harness.meshGeometries.put(meshClipped, halfQuad);
        harness.meshGeometries.put(meshCovered, fullQuad);
        harness.meshPixels.put(meshClipped, tex);
        harness.meshPixels.put(meshCovered, tex);

        final McpPsdRoundTripDomain domain = new McpPsdRoundTripDomain(harness.facade(), harness.execution());
        final McpToolCatalog tools = domain.tools();

        final Map<String, Object> exportStart = callInSession(
                tools,
                "session-A",
                McpPsdRoundTripDomain.EXPORT,
                Map.of("expectedState", harness.expectedState(), "rawImageId", "raw-1"));
        final String exportJobId = (String) exportStart.get("jobId");
        final PsdFileRevision rev0 = new FakeRevision("r0");
        harness.exportFuture.complete(new PsdExportResult(
                PsdExportResult.Status.EXPORTED, "SAVED", rawBefore, Optional.of(harness.editFile), Optional.of(rev0)));
        final Map<String, Object> exportDone =
                callInSession(tools, "session-A", McpPsdRoundTripDomain.STATUS, Map.of("jobId", exportJobId));
        final String handleId = (String) exportDone.get("handleId");
        final String revId = (String) exportDone.get("revisionId");

        final Map<String, Object> replaceStart = callInSession(
                tools,
                "session-A",
                McpPsdRoundTripDomain.REPLACE,
                Map.of(
                        "expectedState",
                        harness.expectedState(),
                        "rawImageId",
                        "raw-1",
                        "handleId",
                        handleId,
                        "revisionId",
                        revId));
        final String replaceJobId = (String) replaceStart.get("jobId");

        harness.replaceFuture.complete(new PsdReplaceResult(
                PsdReplaceResult.Status.APPLIED,
                "REPLACED",
                rawBefore,
                Optional.of(rawAfter),
                Optional.of(rev0),
                Optional.of(afterRelations)));

        final Map<String, Object> replaceDone =
                callInSession(tools, "session-A", McpPsdRoundTripDomain.STATUS, Map.of("jobId", replaceJobId));
        assertEquals("APPLIED", replaceDone.get("status"));

        final Map<String, Object> layerDiff = object(replaceDone.get("layerDiff"));
        assertNotNull(layerDiff, "layerDiff must be populated");
        assertEquals(1, ((Number) layerDiff.get("addedCount")).intValue());
        assertEquals(1, ((Number) layerDiff.get("removedCount")).intValue());
        assertEquals(1, ((Number) layerDiff.get("retainedCount")).intValue());
        assertEquals(List.of("mesh-clipped", "mesh-covered"), layerDiff.get("affectedArtMeshIds"));

        final Map<String, Object> coverage = object(replaceDone.get("meshCoverageSummary"));
        assertNotNull(coverage, "meshCoverageSummary must be populated");
        assertEquals("ANALYZED", coverage.get("status"));
        assertEquals(2, ((Number) coverage.get("analyzedMeshes")).intValue());
        assertEquals(1, ((Number) coverage.get("uncoveredAlertCount")).intValue());

        domain.close();
    }

    private static Map<String, Object> callInSession(
            final McpToolCatalog tools,
            final String sessionId,
            final String tool,
            final Map<String, Object> arguments) {
        return McpRequestRegistry.inSession(
                sessionId, () -> object(tools.call(tool, arguments).get("structuredContent")));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> object(final Object value) {
        return (Map<String, Object>) value;
    }

    private record FakeRevision(String token) implements PsdFileRevision {}

    private static final class PsdHarness {
        final CompletableFuture<PsdExportResult> exportFuture = new CompletableFuture<>();
        final CompletableFuture<PsdReplaceResult> replaceFuture = new CompletableFuture<>();
        final AtomicInteger stopCount = new AtomicInteger();
        final AtomicInteger replaceCalls = new AtomicInteger();
        final AtomicReference<PsdFileRevision> lastReplaceRevision = new AtomicReference<>();
        final List<Consumer<PsdFileRevision>> listeners = new ArrayList<>();
        dev.turboism.sdk.cubism.model.TextureRelationsSnapshot beforeRelations;
        final Map<dev.turboism.sdk.cubism.id.ArtMeshId, dev.turboism.sdk.cubism.model.ArtMeshGeometry> meshGeometries =
                new java.util.LinkedHashMap<>();
        final Map<dev.turboism.sdk.cubism.id.ArtMeshId, dev.turboism.sdk.cubism.model.TexturePixels> meshPixels =
                new java.util.LinkedHashMap<>();

        final PsdEditFile editFile = (PsdEditFile) Proxy.newProxyInstance(
                PsdEditFile.class.getClassLoader(),
                new Class<?>[] {PsdEditFile.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "observeSaves" -> {
                        @SuppressWarnings("unchecked")
                        final Consumer<PsdFileRevision> listener = (Consumer<PsdFileRevision>) args[0];
                        listeners.add(listener);
                        yield (Registration) () -> listeners.remove(listener);
                    }
                    case "stop" -> {
                        stopCount.incrementAndGet();
                        yield null;
                    }
                    case "toString" -> "FakePsdEditFile";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == args[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        void emitSave(final PsdFileRevision revision) {
            for (Consumer<PsdFileRevision> listener : List.copyOf(listeners)) {
                listener.accept(revision);
            }
        }

        McpExecutionBridge execution() {
            return new McpExecutionBridge(FakeDirectUiScheduler.immediateWithUnsupportedLater());
        }

        Map<String, Object> expectedState() {
            return Map.of("documentId", "doc-1", "modelId", "model-1", "historyGeneration", 1, "historyRevision", 0);
        }

        CubismFacade facade() {
            final RawTexture raw = (RawTexture) Proxy.newProxyInstance(
                    RawTexture.class.getClassLoader(),
                    new Class<?>[] {RawTexture.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "id" -> new RawImageId("raw-1");
                        case "name" -> "Raw One";
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            final ModelTextures textures = (ModelTextures) Proxy.newProxyInstance(
                    ModelTextures.class.getClassLoader(),
                    new Class<?>[] {ModelTextures.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "rawImages" -> List.of(raw);
                        case "relations" ->
                            beforeRelations != null
                                    ? beforeRelations
                                    : dev.turboism.sdk.cubism.model.TextureRelationsSnapshot.unavailable();
                        case "observeArtMeshTextureInput" -> {
                            final var id = (dev.turboism.sdk.cubism.id.ArtMeshId) args[0];
                            yield Optional.of(new dev.turboism.sdk.cubism.model.ArtMeshTextureInput(
                                    id,
                                    new dev.turboism.sdk.cubism.id.ModelId("model-1"),
                                    1,
                                    dev.turboism.sdk.cubism.model.ArtMeshTextureInput.Kind.MODEL_IMAGE,
                                    Optional.of(new dev.turboism.sdk.cubism.id.ModelImageId("img-1")),
                                    Optional.empty()));
                        }
                        case "exportRawImagePsd" -> (CompletionStage<PsdExportResult>) exportFuture;
                        case "replaceRawImagePsd" -> {
                            replaceCalls.incrementAndGet();
                            lastReplaceRevision.set((PsdFileRevision) args[2]);
                            yield (CompletionStage<PsdReplaceResult>) replaceFuture;
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            final dev.turboism.sdk.cubism.model.Drawables drawables =
                    (dev.turboism.sdk.cubism.model.Drawables) Proxy.newProxyInstance(
                            dev.turboism.sdk.cubism.model.Drawables.class.getClassLoader(),
                            new Class<?>[] {dev.turboism.sdk.cubism.model.Drawables.class},
                            (proxy, method, args) -> {
                                if ("find".equals(method.getName()) && args != null && args.length == 1) {
                                    final var id = (dev.turboism.sdk.cubism.id.ArtMeshId) args[0];
                                    final var geom = meshGeometries.get(id);
                                    if (geom == null) throw new java.util.NoSuchElementException(id.value());
                                    final var px = Optional.ofNullable(meshPixels.get(id));
                                    return Proxy.newProxyInstance(
                                            dev.turboism.sdk.cubism.model.Drawable.class.getClassLoader(),
                                            new Class<?>[] {dev.turboism.sdk.cubism.model.Drawable.class},
                                            (dp, dm, da) -> switch (dm.getName()) {
                                                case "id" -> id;
                                                case "geometry" -> geom;
                                                case "texturePixels" -> px;
                                                default -> throw new UnsupportedOperationException(dm.getName());
                                            });
                                }
                                throw new UnsupportedOperationException(method.getName());
                            });
            final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                    CubismModel.class.getClassLoader(),
                    new Class<?>[] {CubismModel.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "id" -> "model-1";
                        case "textures" -> textures;
                        case "drawables" -> drawables;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            final CubismHistory history = (CubismHistory) Proxy.newProxyInstance(
                    CubismHistory.class.getClassLoader(),
                    new Class<?>[] {CubismHistory.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "snapshot" ->
                            new HistorySnapshot(
                                    HistorySnapshot.Availability.AVAILABLE, 1L, 0L, 0, List.of(), false, false);
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            final DocumentSnapshot doc = new DocumentSnapshot(
                    "doc-1",
                    "Doc One",
                    "model.cmo3",
                    Optional.empty(),
                    Optional.of(new ModelSnapshot("model-1", "Model One", List.of(), List.of(), List.of(), List.of())),
                    DocumentKind.MODEL,
                    Optional.empty(),
                    Optional.empty());
            return (CubismFacade) Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "activeDocument" -> Optional.of(doc);
                        case "model" -> (CubismModelAccess) () -> model;
                        case "history" -> history;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
        }
    }
}
