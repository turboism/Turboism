package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.ReviewedResourceTable;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyStatus;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutFailureCode;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSnapshot;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasOutline;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPlacement;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.test.Stubs;
import java.awt.geom.AffineTransform;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Regression tests and microbenchmark for single-projection coordinator apply, hoisted outline
 * reflection lookups, and event-driven geometry-fingerprinted outline caching.
 */
class TextureAtlasProjectionOutlineCacheTest {

    @Test
    void folderAtlasFlowUnionsOnceOnColdModelAndZeroTimesOnSecondRun() {
        final MutableFixture fixture = new MutableFixture(4, 1);
        final TextureAtlasDataModelCapture capture = new TextureAtlasDataModelCapture();
        capture.capture(fixture.data);
        final VerifiedTextureAtlasLayoutProvider provider = new VerifiedTextureAtlasLayoutProvider(
                resolver("5.3.02"), "session-folder", capture, profile("5.3.02"), () -> false);
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final RuntimeTextureAtlasLayoutService service = service(coordinator);

        // Cold FolderAtlasAction flow: current() + apply() -> 1 union per image (4 total, not 12).
        final long unionsBeforeFirst = TextureAtlasOutlineExtractor.unionCallCount();
        final TextureAtlasLayoutSnapshot firstSnapshot = service.current().orElseThrow();
        final long unionsAfterCurrent = TextureAtlasOutlineExtractor.unionCallCount() - unionsBeforeFirst;
        assertEquals(4, unionsAfterCurrent, "cold current() must compute one union per meshed image");
        assertEquals(1, fixture.source.textureManager.handlerCalls.get(), "handler lookup must be hoisted");
        assertEquals(1, fixture.source.textureManager.handler.drawableUsesCalls.get(), "drawable-uses must be hoisted");

        final TextureAtlasLayoutPlan plan1 = movedPlan(firstSnapshot, 2);
        final long unionsBeforeApply1 = TextureAtlasOutlineExtractor.unionCallCount();
        final var result1 = service.apply(firstSnapshot.target(), plan1);
        assertEquals(Optional.of(TextureAtlasLayoutApplyStatus.APPLIED), result1.status());
        assertEquals(
                0,
                TextureAtlasOutlineExtractor.unionCallCount() - unionsBeforeApply1,
                "apply() must reuse cached outlines with zero union calls");
        // Coordinator apply() executes prepareApply() once and applyPrepared() without a second project().
        assertEquals(
                2,
                fixture.source.textureManager.handlerCalls.get(),
                "current() + coordinator.apply() must only perform two projections total (not three)");

        // Second consecutive FolderAtlasAction flow on unchanged meshes -> 0 union calls.
        final long unionsBeforeSecond = TextureAtlasOutlineExtractor.unionCallCount();
        final TextureAtlasLayoutSnapshot secondSnapshot = service.current().orElseThrow();
        final TextureAtlasLayoutPlan plan2 = movedPlan(secondSnapshot, 4);
        final var result2 = service.apply(secondSnapshot.target(), plan2);
        assertEquals(Optional.of(TextureAtlasLayoutApplyStatus.APPLIED), result2.status());
        assertEquals(
                0,
                TextureAtlasOutlineExtractor.unionCallCount() - unionsBeforeSecond,
                "second consecutive layout with unchanged meshes must trigger zero union calls");
        assertEquals(firstSnapshot.items(), secondSnapshot.items());
    }

    @Test
    void mcpWriteFlowUnionsOnceAcrossCaptureVerifyApplyAndReadback() {
        final MutableFixture fixture = new MutableFixture(3, 1);
        final TextureAtlasDataModelCapture capture = new TextureAtlasDataModelCapture();
        capture.capture(fixture.data);
        final VerifiedTextureAtlasLayoutProvider provider = new VerifiedTextureAtlasLayoutProvider(
                resolver("5.3.02"), "session-mcp", capture, profile("5.3.02"), () -> false);
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final RuntimeTextureAtlasLayoutService service = service(coordinator);

        final long unionsBefore = TextureAtlasOutlineExtractor.unionCallCount();
        // 1. Initial MCP capture()
        final TextureAtlasLayoutSnapshot initial = service.current().orElseThrow();
        assertEquals(3, TextureAtlasOutlineExtractor.unionCallCount() - unionsBefore);

        // 2. MCP verify() pre-write capture()
        final TextureAtlasLayoutSnapshot verified = service.current().orElseThrow();
        assertEquals(initial.items(), verified.items());
        assertEquals(3, TextureAtlasOutlineExtractor.unionCallCount() - unionsBefore);

        // 3. MCP service.apply()
        final TextureAtlasLayoutPlan plan = movedPlan(initial, 3);
        final var applyResult = service.apply(initial.target(), plan);
        assertEquals(Optional.of(TextureAtlasLayoutApplyStatus.APPLIED), applyResult.status());
        assertEquals(3, TextureAtlasOutlineExtractor.unionCallCount() - unionsBefore);

        // 4. MCP post-write readback capture()
        final TextureAtlasLayoutSnapshot readback = service.current().orElseThrow();
        assertEquals(plan, readback.currentPlan());
        assertEquals(initial.items(), readback.items());
        assertEquals(
                3,
                TextureAtlasOutlineExtractor.unionCallCount() - unionsBefore,
                "entire MCP capture -> verify -> apply -> readback flow must execute only 1 full-model union");
    }

    @Test
    void geometryMutationsInvalidateOnlyAffectedImageAndRejectStaleTarget() {
        final MutableFixture fixture = new MutableFixture(3, 1);
        final TextureAtlasDataModelCapture capture = new TextureAtlasDataModelCapture();
        capture.capture(fixture.data);
        final VerifiedTextureAtlasLayoutProvider provider = new VerifiedTextureAtlasLayoutProvider(
                resolver("5.3.02"), "session-mut", capture, profile("5.3.02"), () -> false);
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final RuntimeTextureAtlasLayoutService service = service(coordinator);

        // Warm cache
        TextureAtlasLayoutSnapshot snapshot = service.current().orElseThrow();
        final TextureAtlasOutline originalOutline0 = itemById(snapshot, "img-0").outline();
        assertNotNull(originalOutline0);

        // 1. In-place ArtMesh float[] positions mutation on img-0
        final MutableMesh mesh0 = fixture.meshesForImage(0).get(0);
        mesh0.positions[2] = 6.0f;
        mesh0.positions[4] = 6.0f;
        long before = TextureAtlasOutlineExtractor.unionCallCount();
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.TARGET_STALE),
                service.apply(snapshot.target(), movedPlan(snapshot, 1)).failureCode());
        assertEquals(
                1,
                TextureAtlasOutlineExtractor.unionCallCount() - before,
                "only the mutated image should be recomputed");
        snapshot = service.current().orElseThrow();
        assertNotEquals(originalOutline0, itemById(snapshot, "img-0").outline());

        // 2. In-place ArtMesh int[] indices mutation on img-1 (collapse second triangle to degenerate)
        final MutableMesh mesh1 = fixture.meshesForImage(1).get(0);
        mesh1.indices[5] = 1;
        before = TextureAtlasOutlineExtractor.unionCallCount();
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.TARGET_STALE),
                service.apply(snapshot.target(), movedPlan(snapshot, 1)).failureCode());
        assertEquals(1, TextureAtlasOutlineExtractor.unionCallCount() - before);
        snapshot = service.current().orElseThrow();

        // 3. Image dimensions mutation on img-2 (crop width below mesh extent)
        final MutableImage img2 = fixture.source.textureManager.images.get(2);
        img2.width = 2;
        before = TextureAtlasOutlineExtractor.unionCallCount();
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.TARGET_STALE),
                service.apply(snapshot.target(), movedPlan(snapshot, 1)).failureCode());
        assertEquals(1, TextureAtlasOutlineExtractor.unionCallCount() - before);
        snapshot = service.current().orElseThrow();

        // 4. localToCanvas AffineTransform mutation on img-0
        final MutableImage img0 = fixture.source.textureManager.images.get(0);
        img0.localToCanvas.translate(1.5, 0.0);
        before = TextureAtlasOutlineExtractor.unionCallCount();
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.TARGET_STALE),
                service.apply(snapshot.target(), movedPlan(snapshot, 1)).failureCode());
        assertEquals(1, TextureAtlasOutlineExtractor.unionCallCount() - before);
        snapshot = service.current().orElseThrow();

        // 5. ArtMesh source list order change on img-0
        final MutableMesh extraMesh =
                new MutableMesh(new float[] {0, 0, 2, 0, 2, 2, 0, 2}, new int[] {0, 1, 2, 0, 2, 3});
        final List<MutableMesh> list0 = fixture.meshesForImage(0);
        list0.add(extraMesh);
        before = TextureAtlasOutlineExtractor.unionCallCount();
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.TARGET_STALE),
                service.apply(snapshot.target(), movedPlan(snapshot, 1)).failureCode());
        assertEquals(1, TextureAtlasOutlineExtractor.unionCallCount() - before);
        snapshot = service.current().orElseThrow();

        // Swap source order: [mesh0, extraMesh] -> [extraMesh, mesh0] triggers fingerprint miss
        final MutableMesh first = list0.remove(0);
        list0.add(first);
        before = TextureAtlasOutlineExtractor.unionCallCount();
        service.current().orElseThrow();
        assertEquals(1, TextureAtlasOutlineExtractor.unionCallCount() - before);
    }

    @Test
    void lifecycleEventsClearOutlineCacheSynchronously() {
        // 1. Direct-binding document switch (directGeneration increment)
        final MutableFixture firstDoc = new MutableFixture(2, 1);
        final TextureAtlasDataModelCapture directCapture = new TextureAtlasDataModelCapture();
        final VerifiedTextureAtlasLayoutProvider directProvider = new VerifiedTextureAtlasLayoutProvider(
                resolver("5.3.02"), "session-direct", directCapture, profile("5.3.02"), () -> false);
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(directProvider);
        final RuntimeTextureAtlasLayoutService service = service(coordinator);

        final TextureAtlasLayoutSnapshot doc1Snap = service.current().orElseThrow();
        assertEquals(2, directProvider.cachedOutlineCountForTest());

        // Switch active host document -> directGeneration increments and clears cache
        final MutableFixture secondDoc = new MutableFixture(2, 1);
        assertEquals(
                Optional.of(TextureAtlasLayoutFailureCode.TARGET_STALE),
                service.apply(doc1Snap.target(), movedPlan(doc1Snap, 1)).failureCode());
        final long unionsBeforeDoc2 = TextureAtlasOutlineExtractor.unionCallCount();
        // Cache was already populated for secondDoc during the stale check above; capture event clears it
        directCapture.capture(secondDoc.data);
        assertEquals(0, directProvider.cachedOutlineCountForTest(), "capture() must clear outline cache synchronously");
        assertNotNull(service.current().orElseThrow());
        assertEquals(2, TextureAtlasOutlineExtractor.unionCallCount() - unionsBeforeDoc2);

        // 2. Coordinator deactivate() clears cache synchronously
        assertEquals(2, directProvider.cachedOutlineCountForTest());
        coordinator.deactivate();
        assertEquals(0, directProvider.cachedOutlineCountForTest(), "deactivate() must clear outline cache");

        // 3. Coordinator close() clears cache synchronously
        final TextureAtlasDataModelCapture closeCapture = new TextureAtlasDataModelCapture();
        closeCapture.capture(firstDoc.data);
        Host.document = firstDoc.document;
        final VerifiedTextureAtlasLayoutProvider closingProvider = new VerifiedTextureAtlasLayoutProvider(
                resolver("5.3.02"), "session-close", closeCapture, profile("5.3.02"), () -> false);
        coordinator.connect(closingProvider);
        assertNotNull(service.current().orElseThrow());
        assertEquals(2, closingProvider.cachedOutlineCountForTest());
        coordinator.close();
        assertEquals(0, closingProvider.cachedOutlineCountForTest(), "close() must clear outline cache");

        // 4. TextureAtlasDataModelCapture.close() clears cache synchronously
        final TextureAtlasDataModelCapture captureToClose = new TextureAtlasDataModelCapture();
        captureToClose.capture(firstDoc.data);
        final VerifiedTextureAtlasLayoutProvider standaloneProvider = new VerifiedTextureAtlasLayoutProvider(
                resolver("5.3.02"), "session-capture-close", captureToClose, profile("5.3.02"), () -> false);
        assertTrue(standaloneProvider.current().isPresent());
        assertEquals(2, standaloneProvider.cachedOutlineCountForTest());
        captureToClose.close();
        assertEquals(0, standaloneProvider.cachedOutlineCountForTest(), "capture.close() must clear outline cache");
    }

    @Test
    void cachedOutlinePreservesImmutabilityAndBitExactEquivalence() {
        final MutableFixture fixture = new MutableFixture(2, 2);
        final TextureAtlasDataModelCapture capture = new TextureAtlasDataModelCapture();
        capture.capture(fixture.data);
        final VerifiedTextureAtlasLayoutProvider provider = new VerifiedTextureAtlasLayoutProvider(
                resolver("5.3.02"), "session-eq", capture, profile("5.3.02"), () -> false);

        final TextureAtlasAuthoringState cold = provider.current().orElseThrow();
        final TextureAtlasAuthoringState warm = provider.current().orElseThrow();
        assertEquals(cold, warm);
        assertEquals(cold.hashCode(), warm.hashCode());

        final TextureAtlasOutline warmOutline = warm.items().get(0).outline();
        assertNotNull(warmOutline);
        final double[][] firstRing = warmOutline.rings().get(0);
        final double originalX = firstRing[0][0];
        firstRing[0][0] = -99999.0;

        final TextureAtlasAuthoringState afterMutation = provider.current().orElseThrow();
        assertEquals(originalX, afterMutation.items().get(0).outline().rings().get(0)[0][0]);
        assertEquals(cold.items().get(0).outline(), afterMutation.items().get(0).outline());
    }

    @Test
    void allReviewedCubismVersionsReuseCachedOutlinesAcrossCurrentAndApply() {
        final Set<String> allVersions =
                ReviewedResourceTable.supportedVersions("host-symbols", "textureAtlasNativeInvocation.supportedSince");
        assertEquals(
                dev.turboism.mapping.verification.contract.ReviewedHostArtifacts.reviewedCubismVersions(),
                allVersions,
                "expected all reviewed Cubism versions");
        for (final String version : allVersions) {
            final VerifiedTextureAtlasSelectorContract.Profile profile = profile(version);
            final MutableFixture fixture = new MutableFixture(2, 1);
            final TextureAtlasDataModelCapture capture = new TextureAtlasDataModelCapture();
            capture.capture(fixture.data);
            final VerifiedTextureAtlasLayoutProvider provider = new VerifiedTextureAtlasLayoutProvider(
                    resolver(profile.cubismVersion()),
                    "session-" + profile.cubismVersion(),
                    capture,
                    profile,
                    () -> false);
            final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
            coordinator.connect(provider);
            final RuntimeTextureAtlasLayoutService service = service(coordinator);

            final long before = TextureAtlasOutlineExtractor.unionCallCount();
            final TextureAtlasLayoutSnapshot snapshot = service.current().orElseThrow();
            assertEquals(2, TextureAtlasOutlineExtractor.unionCallCount() - before, profile.cubismVersion());
            assertTrue(
                    snapshot.items().stream().allMatch(item -> item.outline() != null),
                    profile.cubismVersion() + " must extract contours");

            final var result = service.apply(snapshot.target(), movedPlan(snapshot, 2));
            assertEquals(Optional.of(TextureAtlasLayoutApplyStatus.APPLIED), result.status(), profile.cubismVersion());
            assertEquals(
                    2,
                    TextureAtlasOutlineExtractor.unionCallCount() - before,
                    profile.cubismVersion() + " apply must hit outline cache");
            assertEquals(snapshot.items(), service.current().orElseThrow().items(), profile.cubismVersion());
            assertEquals(
                    2,
                    TextureAtlasOutlineExtractor.unionCallCount() - before,
                    profile.cubismVersion() + " readback must hit outline cache");
        }
    }

    @Test
    void microbenchmarkLargeModelShowsReproducibleLatencyAndUnionReduction() {
        // 120 images x 10x10 quad grid (200 triangles per image) = 24,000 triangles
        final int imageCount = 120;
        final int gridEdge = 10;
        final MutableFixture fixture = new MutableFixture(imageCount, gridEdge);
        final TextureAtlasDataModelCapture capture = new TextureAtlasDataModelCapture();
        capture.capture(fixture.data);
        final VerifiedTextureAtlasLayoutProvider provider = new VerifiedTextureAtlasLayoutProvider(
                resolver("5.3.02"), "session-bench", capture, profile("5.3.02"), () -> false);
        final TextureAtlasLayoutCoordinator coordinator = new TextureAtlasLayoutCoordinator();
        coordinator.connect(provider);
        final RuntimeTextureAtlasLayoutService service = service(coordinator);

        // Cold pass (builds outlines once)
        final long unionsBeforeCold = TextureAtlasOutlineExtractor.unionCallCount();
        final long coldStartNs = System.nanoTime();
        final TextureAtlasLayoutSnapshot coldSnapshot = service.current().orElseThrow();
        final long coldCurrentNs = System.nanoTime() - coldStartNs;
        final long coldUnions = TextureAtlasOutlineExtractor.unionCallCount() - unionsBeforeCold;
        assertEquals(imageCount, coldUnions);

        // Cached apply() + readback current()
        final TextureAtlasLayoutPlan plan1 = movedPlan(coldSnapshot, 1);
        final long unionsBeforeWarm = TextureAtlasOutlineExtractor.unionCallCount();
        assertEquals(
                Optional.of(TextureAtlasLayoutApplyStatus.APPLIED),
                service.apply(coldSnapshot.target(), plan1).status());
        final long warmReadStartNs = System.nanoTime();
        final TextureAtlasLayoutSnapshot warmSnapshot = service.current().orElseThrow();
        final long warmReadbackNs = System.nanoTime() - warmReadStartNs;
        final long warmUnions = TextureAtlasOutlineExtractor.unionCallCount() - unionsBeforeWarm;

        assertEquals(0, warmUnions, "cached apply() + readback must execute 0 unions");
        assertEquals(coldSnapshot.items(), warmSnapshot.items());
        // Cached readback should be faster than cold outline extraction
        assertTrue(
                warmReadbackNs < coldCurrentNs,
                String.format(
                        "expected cached readback (%.2f ms) < cold current (%.2f ms)",
                        warmReadbackNs / 1e6, coldCurrentNs / 1e6));
        System.out.printf(
                "[TextureAtlasProjectionOutlineCacheTest] %d images, %d triangles: cold current=%.2f ms (%d unions), "
                        + "warm readback=%.2f ms (%d unions), speedup=%.1fx%n",
                imageCount,
                imageCount * gridEdge * gridEdge * 2,
                coldCurrentNs / 1e6,
                coldUnions,
                warmReadbackNs / 1e6,
                warmUnions,
                (double) coldCurrentNs / Math.max(1L, warmReadbackNs));
    }

    private static TextureAtlasLayoutItem itemById(final TextureAtlasLayoutSnapshot snapshot, final String id) {
        return snapshot.items().stream()
                .filter(item -> item.textureId().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private static TextureAtlasLayoutPlan movedPlan(final TextureAtlasLayoutSnapshot snapshot, final int shiftX) {
        final List<TextureAtlasPlacement> placements = snapshot.currentPlan().placements().stream()
                .map(p -> new TextureAtlasPlacement(
                        p.textureId(), p.pageIndex(), p.x() + shiftX, p.y(), p.width(), p.height(), p.rotated()))
                .toList();
        return new TextureAtlasLayoutPlan(
                snapshot.constraints().pageWidth(),
                snapshot.constraints().pageHeight(),
                snapshot.currentPlan().pageCount(),
                snapshot.currentPlan().pageNames(),
                placements,
                1D,
                List.of());
    }

    private static RuntimeTextureAtlasLayoutService service(final TextureAtlasLayoutCoordinator coordinator) {
        final List<PluginPermission> permissions = List.of(
                Stubs.permission(RuntimeTextureAtlasLayoutService.READ_PERMISSION, "test", "test"),
                Stubs.permission(RuntimeTextureAtlasLayoutService.WRITE_PERMISSION, "test", "test"));
        return new RuntimeTextureAtlasLayoutService(
                coordinator,
                new CubismPermissionGate("plugin.atlas-cache-test", permissions, event -> {}, Clock.systemUTC()));
    }

    private static VerifiedTextureAtlasSelectorContract.Profile profile(final String version) {
        return VerifiedTextureAtlasSelectorContract.profileFor(version).orElseThrow();
    }

    private static VerifiedMemberResolver resolver(final String version) {
        final List<StaticSelector> selectors = List.of(
                StaticSelector.classSelector("cubism.editor-model.modeling-document.class", internal(Document.class)),
                method(
                        "cubism.editor-model.modeling-document.model-source",
                        Document.class,
                        "modelSource",
                        desc(ModelSource.class)),
                method("cubism.editor-model.model-source.guid", ModelSource.class, "guid", desc(Id.class)),
                method("cubism.editor-model.guid.value", Id.class, "value", "()Ljava/lang/String;"),
                StaticSelector.classSelector("cubism.texture-atlas.data-model.class", internal(DataModel.class)),
                method("cubism.texture-atlas.data-model.document", DataModel.class, "document", desc(Document.class)),
                method(
                        "cubism.texture-atlas.data-model.model-source",
                        DataModel.class,
                        "modelSource",
                        desc(ModelSource.class)),
                method(
                        "cubism.texture-atlas.model-source.texture-manager",
                        ModelSource.class,
                        "textureManager",
                        desc(TextureManager.class)),
                method(
                        "cubism.texture-atlas.texture-manager.images",
                        TextureManager.class,
                        "images",
                        "()Ljava/util/List;"),
                method(
                        "cubism.editor-model.texture-manager.handler",
                        TextureManager.class,
                        "handler",
                        desc(TextureManagerHandler.class)),
                method(
                        "cubism.texture-atlas.texture-manager-handler.drawable-uses",
                        TextureManagerHandler.class,
                        "drawableUses",
                        "()Ljava/util/HashMap;"),
                method(
                        "cubism.texture-atlas.texture-manager.atlases",
                        TextureManager.class,
                        "atlases",
                        "()Ljava/util/List;"),
                StaticSelector.field(
                        "cubism.texture-atlas.texture-input-relink.helper-instance",
                        internal(TextureInputRelinkHelper.class),
                        "INSTANCE",
                        type(TextureInputRelinkHelper.class),
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                method(
                        "cubism.texture-atlas.texture-input-relink.rebuild",
                        TextureInputRelinkHelper.class,
                        "rebuild",
                        "(" + type(ModelSource.class) + ")V"),
                StaticSelector.staticMethod(
                        "cubism.editor-model.model-source.verify",
                        internal(ModelSource.class),
                        "verifyDefault",
                        "(" + type(ModelSource.class) + "ZLjava/lang/Object;ILjava/lang/Object;)V",
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                method(
                        "cubism.texture-atlas.texture-manager.change-input-to-atlas",
                        TextureManager.class,
                        "changeInputToAtlas",
                        "()V"),
                method("cubism.texture-atlas.texture-manager.reinit-input", TextureManager.class, "reinitInput", "()V"),
                StaticSelector.classSelector("cubism.texture-atlas.atlas.class", internal(Atlas.class)),
                StaticSelector.constructor(
                        "cubism.texture-atlas.atlas.create",
                        internal(Atlas.class),
                        "(" + type(ModelSource.class) + "Ljava/lang/String;II)V",
                        StaticSelector.ACCESS_PUBLIC),
                method("cubism.texture-atlas.atlas.name", Atlas.class, "name", "()Ljava/lang/String;"),
                method("cubism.texture-atlas.atlas.width", Atlas.class, "width", "()I"),
                method("cubism.texture-atlas.atlas.height", Atlas.class, "height", "()I"),
                method("cubism.texture-atlas.atlas.entries", Atlas.class, "entries", "()Ljava/util/List;"),
                method(
                        "cubism.texture-atlas.atlas.update-texture",
                        Atlas.class,
                        "updateTexture",
                        "(ZZLjava/lang/Object;)V"),
                StaticSelector.classSelector("cubism.texture-atlas.entry.class", internal(Entry.class)),
                StaticSelector.constructor(
                        "cubism.texture-atlas.entry.create",
                        internal(Entry.class),
                        "(" + type(Atlas.class) + type(Id.class) + type(Affine.class) + ")V",
                        StaticSelector.ACCESS_PUBLIC),
                method("cubism.texture-atlas.entry.image", Entry.class, "image", desc(MutableImage.class)),
                method("cubism.texture-atlas.entry.transform", Entry.class, "transform", desc(Affine.class)),
                StaticSelector.classSelector("cubism.texture-atlas.image.class", internal(MutableImage.class)),
                method("cubism.texture-atlas.image.guid", MutableImage.class, "guid", desc(Id.class)),
                method("cubism.texture-atlas.image.width", MutableImage.class, "width", "()I"),
                method("cubism.texture-atlas.image.height", MutableImage.class, "height", "()I"),
                method(
                        "cubism.texture-atlas.image.local-to-canvas",
                        MutableImage.class,
                        "localToCanvas",
                        "()Ljava/awt/geom/AffineTransform;"),
                StaticSelector.classSelector("cubism.editor-model.art-mesh-source.class", internal(MutableMesh.class)),
                method("cubism.editor-model.art-mesh-source.positions", MutableMesh.class, "positions", "()[F"),
                method("cubism.editor-model.art-mesh-source.indices", MutableMesh.class, "indices", "()[I"),
                StaticSelector.classSelector("cubism.texture-atlas.affine.class", internal(Affine.class)),
                StaticSelector.constructor(
                        "cubism.texture-atlas.affine.create",
                        internal(Affine.class),
                        "()V",
                        StaticSelector.ACCESS_PUBLIC),
                method("cubism.texture-atlas.affine.translate", Affine.class, "translate", "(FF)V"),
                method(
                        "cubism.editor-model.modeling-document.edit-mode",
                        Document.class,
                        "editMode",
                        desc(EditMode.class)),
                method(
                        "cubism.editor-model.edit-mode.begin",
                        EditMode.class,
                        "beginEdit",
                        "(Ljava/lang/String;)" + type(GroupUndo.class)),
                method("cubism.editor-model.edit-mode.end", EditMode.class, "endEdit", "(ZLjava/lang/Object;)Z"),
                StaticSelector.constructor(
                        "cubism.texture-atlas.undo.create",
                        internal(AtlasUndo.class),
                        "(Ljava/lang/String;" + type(ModelSource.class) + "Ljava/util/List;Ljava/util/List;)V",
                        StaticSelector.ACCESS_PUBLIC),
                method("cubism.texture-atlas.undo.force-redo", AtlasUndo.class, "forceRedo", "()V"),
                method(
                        "cubism.texture-atlas.group-undo.add",
                        GroupUndo.class,
                        "plusAssign",
                        "(" + type(AtlasUndo.class) + ")V"),
                StaticSelector.staticMethod(
                        "cubism.editor-model.app-controller.instance",
                        internal(Host.class),
                        "instance",
                        desc(Host.class),
                        StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC),
                method(
                        "cubism.editor-model.app-controller.current-document",
                        Host.class,
                        "currentDocument",
                        desc(Document.class)),
                method(
                        "cubism.editor-model.app-controller.complete-pack",
                        Host.class,
                        "completePack",
                        desc(CompletePack.class)),
                StaticSelector.classSelector("cubism.editor-model.undo-listener.class", internal(UndoListener.class)),
                method(
                        "cubism.editor-model.undo.add-listener",
                        AtlasUndo.class,
                        "addListener",
                        "(" + type(UndoListener.class) + ")Z"),
                method(
                        "cubism.editor-model.model-source.update-instances",
                        ModelSource.class,
                        "updateInstances",
                        "()V"),
                method("cubism.editor-model.complete-pack.repaint-canvas", CompletePack.class, "repaintCanvas", "(Z)V"),
                method("cubism.editor-model.modeling-document.mark-dirty", Document.class, "markDirty", "()V"));
        return TestVerifiedResolvers.create(
                version,
                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                Set.of(VerifiedTextureAtlasSelectorContract.CAPABILITY_ID),
                selectors,
                Host.class.getClassLoader());
    }

    private static StaticSelector method(
            final String alias, final Class<?> owner, final String name, final String descriptor) {
        return StaticSelector.method(alias, internal(owner), name, descriptor, StaticSelector.ACCESS_PUBLIC);
    }

    private static String internal(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    private static String type(final Class<?> type) {
        return "L" + internal(type) + ";";
    }

    private static String desc(final Class<?> type) {
        return "()" + type(type);
    }

    public static final class Host {
        private static final Host INSTANCE = new Host();
        static Document document;

        public static Host instance() {
            return INSTANCE;
        }

        public Document currentDocument() {
            return document;
        }

        public CompletePack completePack() {
            return document.completePack;
        }
    }

    public static final class Document {
        final ModelSource source;
        final EditMode editMode = new EditMode();
        final CompletePack completePack = new CompletePack();

        Document(final ModelSource source) {
            this.source = source;
        }

        public ModelSource modelSource() {
            return source;
        }

        public EditMode editMode() {
            return editMode;
        }

        public void markDirty() {}
    }

    public static final class CompletePack {
        public void repaintCanvas(final boolean immediate) {}
    }

    public static final class EditMode {
        public GroupUndo beginEdit(final String name) {
            return new GroupUndo();
        }

        public boolean endEdit(final boolean rollback, final Object callback) {
            return true;
        }
    }

    public static final class GroupUndo {
        public void plusAssign(final AtlasUndo undo) {}
    }

    @FunctionalInterface
    public interface UndoListener {
        void onUndoRedo();
    }

    public static final class AtlasUndo {
        private final TextureManager textureManager;
        private final List<Atlas> after;

        public AtlasUndo(
                final String name, final ModelSource source, final List<Atlas> before, final List<Atlas> after) {
            this.textureManager = source.textureManager;
            this.after = List.copyOf(after);
        }

        public boolean addListener(final UndoListener value) {
            return true;
        }

        public void forceRedo() {
            textureManager.atlases.clear();
            textureManager.atlases.addAll(after);
        }
    }

    public static final class TextureInputRelinkHelper {
        public static final TextureInputRelinkHelper INSTANCE = new TextureInputRelinkHelper();

        public void rebuild(final ModelSource source) {}
    }

    public static final class ModelSource {
        final Id guid = new Id("model-cache-test");
        final TextureManager textureManager = new TextureManager();

        public static void verifyDefault(
                final ModelSource source,
                final boolean deep,
                final Object verifier,
                final int mask,
                final Object marker) {}

        public Id guid() {
            return guid;
        }

        public TextureManager textureManager() {
            return textureManager;
        }

        public void updateInstances() {}
    }

    public static final class TextureManager {
        final List<MutableImage> images = new ArrayList<>();
        final List<Atlas> atlases = new ArrayList<>();
        final TextureManagerHandler handler = new TextureManagerHandler();
        final AtomicInteger handlerCalls = new AtomicInteger();

        public List<MutableImage> images() {
            return images;
        }

        public TextureManagerHandler handler() {
            handlerCalls.incrementAndGet();
            return handler;
        }

        public List<Atlas> atlases() {
            return atlases;
        }

        public void changeInputToAtlas() {}

        public void reinitInput() {}
    }

    public static final class TextureManagerHandler {
        final HashMap<Id, List<MutableMesh>> drawableUses = new HashMap<>();
        final AtomicInteger drawableUsesCalls = new AtomicInteger();

        public HashMap<Id, List<MutableMesh>> drawableUses() {
            drawableUsesCalls.incrementAndGet();
            return drawableUses;
        }
    }

    public static final class DataModel {
        final Document document;
        final ModelSource source;

        DataModel(final Document document, final ModelSource source) {
            this.document = document;
            this.source = source;
        }

        public Document document() {
            return document;
        }

        public ModelSource modelSource() {
            return source;
        }
    }

    public static final class Atlas {
        final String name;
        final int width;
        final int height;
        final List<Entry> entries = new ArrayList<>();

        public Atlas(final ModelSource source, final String name, final int width, final int height) {
            this.name = name;
            this.width = width;
            this.height = height;
        }

        public void updateTexture(boolean generate, boolean highQuality, Object progress) {}

        public String name() {
            return name;
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }

        public List<Entry> entries() {
            return entries;
        }
    }

    public static final class Entry {
        final MutableImage image;
        final Affine transform;

        public Entry(final Atlas atlas, final Id imageId, final Affine transform) {
            this.image = Host.document.source.textureManager.images.stream()
                    .filter(value -> value.guid == imageId)
                    .findFirst()
                    .orElseThrow();
            this.transform = new Affine(transform);
        }

        public MutableImage image() {
            return image;
        }

        public Affine transform() {
            return new Affine(transform);
        }
    }

    public static final class Affine extends AffineTransform {
        public Affine() {}

        Affine(final AffineTransform value) {
            super(value);
        }

        public void translate(final float x, final float y) {
            super.translate(x, y);
        }
    }

    public static final class MutableImage {
        final Id guid;
        int width;
        int height;
        final AffineTransform localToCanvas = new AffineTransform();

        MutableImage(final String id, final int width, final int height) {
            this.guid = new Id(id);
            this.width = width;
            this.height = height;
        }

        public Id guid() {
            return guid;
        }

        public int width() {
            return width;
        }

        public int height() {
            return height;
        }

        public AffineTransform localToCanvas() {
            return new AffineTransform(localToCanvas);
        }
    }

    public static final class MutableMesh {
        final float[] positions;
        final int[] indices;

        MutableMesh(final float[] positions, final int[] indices) {
            this.positions = positions;
            this.indices = indices;
        }

        public float[] positions() {
            return positions;
        }

        public int[] indices() {
            return indices;
        }
    }

    public static final class Id {
        final String value;

        Id(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    private static final class MutableFixture {
        final ModelSource source = new ModelSource();
        final Document document = new Document(source);
        final DataModel data = new DataModel(document, source);

        MutableFixture(final int imageCount, final int gridEdge) {
            Host.document = document;
            final int imgSize = 16;
            final int colsPerRow = Math.max(1, (int) Math.ceil(Math.sqrt(imageCount)));
            final int atlasEdge = Math.max(64, (colsPerRow + 2) * (imgSize + 8));
            final Atlas atlas = new Atlas(source, "atlas-0", atlasEdge, atlasEdge);
            for (int idx = 0; idx < imageCount; idx++) {
                final MutableImage image = new MutableImage("img-" + idx, imgSize, imgSize);
                source.textureManager.images.add(image);
                final MutableMesh mesh = gridMesh(gridEdge, imgSize);
                final List<MutableMesh> list = new ArrayList<>();
                list.add(mesh);
                source.textureManager.handler.drawableUses.put(image.guid, list);
                final int x = (idx % colsPerRow) * (imgSize + 4);
                final int y = (idx / colsPerRow) * (imgSize + 4);
                atlas.entries.add(new Entry(atlas, image.guid, new Affine(AffineTransform.getTranslateInstance(x, y))));
            }
            source.textureManager.atlases.add(atlas);
        }

        List<MutableMesh> meshesForImage(final int index) {
            return source.textureManager.handler.drawableUses.get(source.textureManager.images.get(index).guid);
        }

        private static MutableMesh gridMesh(final int gridEdge, final int imgSize) {
            final int stride = gridEdge + 1;
            final float[] xy = new float[stride * stride * 2];
            final double step = (imgSize - 2.0) / gridEdge;
            for (int r = 0; r <= gridEdge; r++) {
                for (int c = 0; c <= gridEdge; c++) {
                    final int at = (r * stride + c) * 2;
                    xy[at] = (float) (1.0 + c * step);
                    xy[at + 1] = (float) (1.0 + r * step);
                }
            }
            final int[] indices = new int[gridEdge * gridEdge * 6];
            int k = 0;
            for (int r = 0; r < gridEdge; r++) {
                for (int c = 0; c < gridEdge; c++) {
                    final int v00 = r * stride + c;
                    final int v10 = v00 + 1;
                    final int v01 = v00 + stride;
                    final int v11 = v01 + 1;
                    indices[k++] = v00;
                    indices[k++] = v10;
                    indices[k++] = v11;
                    indices[k++] = v00;
                    indices[k++] = v11;
                    indices[k++] = v01;
                }
            }
            return new MutableMesh(xy, indices);
        }
    }
}
