package dev.turboism.adapter.cubism.editor.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.adapter.cubism.editor.physics.PhysicsAuthoringRuntime;
import dev.turboism.adapter.cubism.optimization.baking.AnimationBakingBridge;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.mapping.verification.resolver.VerifiedAccessException;
import dev.turboism.mapping.verification.resolver.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorParameterControllerReadSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerTimelineSelectorContract;
import dev.turboism.mapping.verification.selector.EditorParameterControllerWriteSelectorContract;
import dev.turboism.sdk.cubism.model.ParameterControllers;
import dev.turboism.ui.host.EdtDispatch;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntConsumer;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;

/**
 * Verifies identity-set track deduplication in {@link ParameterControllerHostSupport}
 * and empty/duplicate group handling + session/callback ordering in {@link ParameterControllerReadSupport}.
 */
final class ParameterControllerHostAndReadSupportTest {

    @Test
    void collectParamCtrlTracksInSceneDeduplicatesByIdentityAndPreservesOrderOnProviderAndRecursivePaths() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver providerResolver = host.resolver(true);
        final TestSupport supportWithProvider = new TestSupport(providerResolver);

        final int trackCount = 500;
        final List<CollidingEqualsTrack> distinct = new ArrayList<>(trackCount);
        for (int i = 0; i < trackCount; i++) {
            distinct.add(new CollidingEqualsTrack("track-" + i));
        }

        // Provider path: currentTrack first, then all tracks with interleaved duplicate references and nulls.
        // CollidingEqualsTrack.equals() always returns true, proving IdentityHashMap (==) semantics.
        final CollidingEqualsTrack currentTrack = distinct.get(7);
        final List<Object> provided = new ArrayList<>(trackCount * 2 + 2);
        provided.add(null);
        for (int i = 0; i < trackCount; i++) {
            provided.add(distinct.get(i));
            if (i % 3 == 0) {
                provided.add(distinct.get(i));
            }
        }
        provided.add(currentTrack);
        final FakeProviderScene providerScene = new FakeProviderScene(provided, null);

        final List<Object> providerResult =
                supportWithProvider.collectParamCtrlTracksInScene(providerResolver, providerScene, currentTrack);
        assertEquals(trackCount, providerResult.size());
        assertSame(currentTrack, providerResult.get(0));
        int expectedIdx = 1;
        for (int i = 0; i < trackCount; i++) {
            if (i == 7) {
                continue;
            }
            assertSame(distinct.get(i), providerResult.get(expectedIdx++));
        }

        // Recursive path: scene does not use track provider, traverses nested groups with duplicate references.
        final VerifiedMemberResolver recursiveResolver = host.resolver(false);
        final TestSupport supportRecursive = new TestSupport(recursiveResolver);
        final FakeTrackGroup childGroupA =
                new FakeTrackGroup(List.of(distinct.get(0), distinct.get(1), distinct.get(0)));
        final FakeTrackGroup childGroupB =
                new FakeTrackGroup(List.of(distinct.get(1), distinct.get(2), distinct.get(3)));
        final FakeTrackGroup rootGroup =
                new FakeTrackGroup(List.of(childGroupA, distinct.get(2), childGroupB, distinct.get(4)));
        final FakeRecursiveScene recursiveScene = new FakeRecursiveScene(rootGroup);

        final List<Object> recursiveResult =
                supportRecursive.collectParamCtrlTracksInScene(recursiveResolver, recursiveScene, distinct.get(2));
        assertEquals(5, recursiveResult.size());
        assertSame(distinct.get(2), recursiveResult.get(0));
        assertSame(distinct.get(0), recursiveResult.get(1));
        assertSame(distinct.get(1), recursiveResult.get(2));
        assertSame(distinct.get(3), recursiveResult.get(3));
        assertSame(distinct.get(4), recursiveResult.get(4));
    }

    @Test
    void previewBakeOnEdtSkipsEmptyGroupsDeduplicatesRepeatedGroupsAndPreservesSessionAndCallbackOrder() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = host.resolver(true);
        final TestSupport support = new TestSupport(resolver);
        final List<String> order = new ArrayList<>();
        final PhysicsAuthoringRuntime authoringRuntime = new PhysicsAuthoringRuntime(
                write -> {}, resolver, (source, description) -> order.add("commit:" + source));
        final FakeProviderScene scene = new FakeProviderScene(List.of(), null);
        final Object model = new Object();

        // 1. Empty calculation groups: safely returns (0, [], true), skips host previewBake, skips callbacks.
        host.bakeUtils.groupsToReturn = List.of();
        final AtomicInteger afterBakeEmptyCalls = new AtomicInteger();
        final ParameterControllers.PreviewBakeResult emptyResult = support.previewBakeForScene(
                (id, m) -> {}, null, authoringRuntime, "model-1", scene, model, afterBakeEmptyCalls::incrementAndGet);
        assertTrue(emptyResult.succeeded());
        assertEquals(0, emptyResult.bakedGroupCount());
        assertEquals(List.of(), emptyResult.bakedHeadControllerGuids());
        assertEquals(0, host.bakeUtils.previewBakeCalls);
        assertEquals(0, afterBakeEmptyCalls.get());
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
        assertTrue(order.isEmpty());

        // 2. Calculation infos that all resolve to null groups: also skips host previewBake.
        host.bakeUtils.groupsToReturn = List.of(new FakeCalcGroupInfo(null));
        final ParameterControllers.PreviewBakeResult nullGroupResult = support.previewBakeForScene(
                (id, m) -> {}, null, authoringRuntime, "model-1", scene, model, afterBakeEmptyCalls::incrementAndGet);
        assertTrue(nullGroupResult.succeeded());
        assertEquals(0, nullGroupResult.bakedGroupCount());
        assertEquals(0, host.bakeUtils.previewBakeCalls);
        assertEquals(0, afterBakeEmptyCalls.get());
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());

        // 3. Non-empty with duplicate group references: deduplicates by identity, pairs AnimationBakingBridge
        //    session around host previewBake, then runs afterBakeSucceeded before notifyCommitted.
        final FakeGroup groupA = new FakeGroup("head-a");
        final FakeGroup groupB = new FakeGroup("head-b");
        host.bakeUtils.groupsToReturn =
                List.of(new FakeCalcGroupInfo(groupA), new FakeCalcGroupInfo(groupA), new FakeCalcGroupInfo(groupB));
        host.bakeUtils.onPreviewBake = passedGroups -> {
            order.add("host-previewBake:depth=" + AnimationBakingBridge.activeSessionDepth() + ":size="
                    + passedGroups.size());
        };

        final ParameterControllers.PreviewBakeResult nonEmptyResult = support.previewBakeForScene(
                (id, m) -> {},
                null,
                authoringRuntime,
                "model-1",
                scene,
                model,
                () -> order.add("afterBake:depth=" + AnimationBakingBridge.activeSessionDepth()));

        assertTrue(nonEmptyResult.succeeded());
        assertEquals(2, nonEmptyResult.bakedGroupCount());
        assertEquals(List.of("head-a", "head-b"), nonEmptyResult.bakedHeadControllerGuids());
        assertEquals(1, host.bakeUtils.previewBakeCalls);
        assertEquals(Boolean.FALSE, host.bakeUtils.lastApplyFlag);
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
        assertEquals(
                List.of(
                        "host-previewBake:depth=1:size=2",
                        "afterBake:depth=0",
                        "commit:model-1:parameter-controller:preview-bake"),
                order);
    }

    @Test
    void bakeForSceneFiltersByHeadControllerGuidsValidatesInputsAndGuardsMissingCFrame() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = host.resolver(true);
        final TestSupport support = new TestSupport(resolver);
        final List<String> order = new ArrayList<>();
        final PhysicsAuthoringRuntime authoringRuntime = new PhysicsAuthoringRuntime(
                write -> {}, resolver, (source, description) -> order.add("commit:" + source));
        final FakeProviderScene scene = new FakeProviderScene(List.of(), null);
        final Object model = new Object();

        final FakeGroup groupA = new FakeGroup("head-a");
        final FakeGroup groupB = new FakeGroup("head-b");
        final FakeGroup groupC = new FakeGroup("head-c");
        host.bakeUtils.groupsToReturn =
                List.of(new FakeCalcGroupInfo(groupA), new FakeCalcGroupInfo(groupB), new FakeCalcGroupInfo(groupC));

        // 1. Empty filter collection -> early exit with 0 host calls.
        final ParameterControllers.PreviewBakeResult emptyFilter = support.bakeForScene(
                (id, m) -> {}, null, authoringRuntime, "model-1", scene, model, List.of(), () -> order.add("after"));
        assertTrue(emptyFilter.succeeded());
        assertEquals(0, emptyFilter.bakedGroupCount());
        assertEquals(List.of(), emptyFilter.bakedHeadControllerGuids());
        assertEquals(0, host.bakeUtils.previewBakeCalls);
        assertTrue(order.isEmpty());

        // 2. Filter single & multiple with duplicates in reverse order -> preserves host order, deduplicates, passes
        // FALSE.
        final ParameterControllers.PreviewBakeResult filtered = support.bakeForScene(
                (id, m) -> {},
                null,
                authoringRuntime,
                "model-1",
                scene,
                model,
                List.of("head-c", "head-a", "head-c"),
                () -> order.add("after"));
        assertTrue(filtered.succeeded());
        assertEquals(2, filtered.bakedGroupCount());
        assertEquals(List.of("head-a", "head-c"), filtered.bakedHeadControllerGuids());
        assertEquals(1, host.bakeUtils.previewBakeCalls);
        assertEquals(Boolean.FALSE, host.bakeUtils.lastApplyFlag);

        // 3. Reject blank / unknown GUIDs with IllegalArgumentException and 0 extra host calls.
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> support.bakeForScene(
                        (id, m) -> {}, null, authoringRuntime, "model-1", scene, model, List.of(" "), null));
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class,
                () -> support.bakeForScene(
                        (id, m) -> {}, null, authoringRuntime, "model-1", scene, model, List.of("head-unknown"), null));
        assertEquals(1, host.bakeUtils.previewBakeCalls);

        // 4. Missing active CFrame -> pre-guard short-circuits with diagnostic IllegalStateException and 0 host calls.
        host.windowHolder.activeFrame = null;
        final IllegalStateException missingFrame = org.junit.jupiter.api.Assertions.assertThrows(
                IllegalStateException.class,
                () -> support.bakeForScene((id, m) -> {}, null, authoringRuntime, "model-1", scene, model, null, null));
        assertTrue(missingFrame.getMessage().contains("CFrame"));
        assertEquals(1, host.bakeUtils.previewBakeCalls);
    }

    @Test
    void previewSceneCacheOperationsRefreshHeadlesslyWithoutCFrameAndSupportEarlyExits() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = host.resolver(true);
        final TestSupport support = new TestSupport(resolver);
        final FakeProviderScene scene = new FakeProviderScene(List.of(), null);
        final Object model = new Object();

        host.bakeUtils.frameCached.add(12);
        assertTrue(support.hasPreviewCacheForFrameForScene(scene, 12));
        org.junit.jupiter.api.Assertions.assertFalse(support.hasPreviewCacheForFrameForScene(scene, 13));

        // 1. >3 uncached frames (workspace [0..5] = 6 frames, 0 cached) and missing active CFrame:
        //    succeeds headlessly and synchronously refreshes frames 0..5 in ascending order without permanent bake.
        host.windowHolder.activeFrame = null;
        scene.movieInfo.workspaceStart = 0;
        scene.movieInfo.workspaceEnd = 5;
        host.bakeUtils.frameCached.clear();
        assertTrue(support.refreshPreviewCacheForScene((id, m) -> {}, "model-1", scene, model));
        assertEquals(List.of(0, 1, 2, 3, 4, 5), host.bakeUtils.refreshedFrames);
        assertEquals(0, host.bakeUtils.previewBakeCalls);

        // 2. Fully cached workspace -> early exit returns true with 0 additional per-frame calls.
        host.bakeUtils.refreshedFrames.clear();
        assertTrue(support.refreshPreviewCacheForScene((id, m) -> {}, "model-1", scene, model));
        assertEquals(List.of(), host.bakeUtils.refreshedFrames);

        // 3. Empty workspace (workspaceEnd < workspaceStart) -> early exit returns true with 0 calls.
        scene.movieInfo.workspaceStart = 10;
        scene.movieInfo.workspaceEnd = 5;
        assertTrue(support.refreshPreviewCacheForScene((id, m) -> {}, "model-1", scene, model));
        assertEquals(List.of(), host.bakeUtils.refreshedFrames);

        // 4. Clear preview cache invalidates frames without invoking permanent bake.
        support.clearPreviewCacheForScene((id, m) -> {}, "model-1", scene, model);
        assertEquals(1, host.bakeUtils.clearPreviewCacheCalls);
        assertEquals(0, host.bakeUtils.previewBakeCalls);

        // 5. Negative frame rejected.
        org.junit.jupiter.api.Assertions.assertThrows(
                IllegalArgumentException.class, () -> support.hasPreviewCacheForFrameForScene(scene, -1));

        // 6. Missing CSceneInstance throws explicit IllegalStateException with 0 extra host calls.
        scene.sceneInstances = List.of();
        final IllegalStateException missingInstance = org.junit.jupiter.api.Assertions.assertThrows(
                IllegalStateException.class,
                () -> support.refreshPreviewCacheForScene((id, m) -> {}, "model-1", scene, model));
        assertTrue(missingInstance.getMessage().contains("CSceneInstance"));
        assertEquals(List.of(), host.bakeUtils.refreshedFrames);
    }

    @Test
    void refreshPreviewCacheFromBackgroundThreadDispatchesBoundedBatchesWithBakeSessionLifecycle() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = host.resolver(true);
        final TestSupport support = new TestSupport(resolver);
        final FakeProviderScene scene = new FakeProviderScene(List.of(), null);
        final Object model = new Object();

        final int batchSize = ParameterControllerBakeAndCacheOps.PREVIEW_CACHE_BATCH_MAX_FRAMES;
        final int totalFrames = batchSize * 2 + 8; // 3 full/partial batches
        scene.movieInfo.workspaceStart = 0;
        scene.movieInfo.workspaceEnd = totalFrames - 1;
        host.bakeUtils.frameCached.clear();

        final List<Integer> guardDepths = new ArrayList<>();
        final AtomicBoolean allFramesSawActiveBakeSession = new AtomicBoolean(true);
        host.bakeUtils.onRefreshPreviewCacheFrame = frame -> {
            if (!AnimationBakingBridge.isBakingActive() || AnimationBakingBridge.activeSessionDepth() != 1) {
                allFramesSawActiveBakeSession.set(false);
            }
        };

        final long dispatchesBefore = EdtDispatch.threadContention().calls();
        assertTrue(support.refreshPreviewCacheForScene(
                (id, m) -> guardDepths.add(AnimationBakingBridge.activeSessionDepth()), "model-1", scene, model));
        final long dispatchesAfter = EdtDispatch.threadContention().calls();

        // 1 init dispatch + 3 batch dispatches = 4 off-EDT dispatches.
        assertEquals(4L, dispatchesAfter - dispatchesBefore);
        assertEquals(totalFrames, host.bakeUtils.refreshedFrames.size());
        for (int i = 0; i < totalFrames; i++) {
            assertEquals(i, host.bakeUtils.refreshedFrames.get(i));
        }
        assertTrue(allFramesSawActiveBakeSession.get(), "every refreshed frame must run inside an active bake session");
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
        // Init checks guard at depth 0; each of the 3 batches checks guard before enterBakeSession (depth 0)
        // and before exitBakeSession (depth 1), proving the session exited cleanly between every batch.
        assertEquals(List.of(0, 0, 1, 0, 1, 0, 1), guardDepths);
    }

    @Test
    void refreshPreviewCacheAbortsRemainingBatchesWhenModelGuardBecomesStaleBetweenBatches() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = host.resolver(true);
        final TestSupport support = new TestSupport(resolver);
        final FakeProviderScene scene = new FakeProviderScene(List.of(), null);
        final Object model = new Object();

        final int batchSize = ParameterControllerBakeAndCacheOps.PREVIEW_CACHE_BATCH_MAX_FRAMES;
        scene.movieInfo.workspaceStart = 0;
        scene.movieInfo.workspaceEnd = batchSize * 3 - 1;
        host.bakeUtils.frameCached.clear();

        final AtomicInteger guardCalls = new AtomicInteger();
        final IllegalStateException stale = assertThrows(
                IllegalStateException.class,
                () -> support.refreshPreviewCacheForScene(
                        (id, m) -> {
                            // Call 1: init, Call 2: batch 1 start, Call 3: batch 1 end, Call 4: batch 2 start -> stale!
                            if (guardCalls.incrementAndGet() == 4) {
                                throw new IllegalStateException("model-stale-between-batches");
                            }
                        },
                        "model-1",
                        scene,
                        model));
        assertTrue(stale.getMessage().contains("model-stale-between-batches"));
        assertEquals(batchSize, host.bakeUtils.refreshedFrames.size());
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
    }

    @Test
    void refreshPreviewCacheExitsBakeSessionInFinallyWhenFrameRefreshThrows() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = host.resolver(true);
        final TestSupport support = new TestSupport(resolver);
        final FakeProviderScene scene = new FakeProviderScene(List.of(), null);
        final Object model = new Object();

        scene.movieInfo.workspaceStart = 0;
        scene.movieInfo.workspaceEnd = 5;
        host.bakeUtils.frameCached.clear();
        host.bakeUtils.onRefreshPreviewCacheFrame = frame -> {
            assertTrue(AnimationBakingBridge.isBakingActive());
            if (frame == 2) {
                throw new IllegalStateException("simulated-frame-refresh-failure");
            }
        };

        assertThrows(
                VerifiedAccessException.class,
                () -> support.refreshPreviewCacheForScene((id, m) -> {}, "model-1", scene, model));
        assertEquals(List.of(0, 1), host.bakeUtils.refreshedFrames);
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
    }

    @Test
    void refreshPreviewCacheStopsDispatchingWhenBackgroundThreadInterruptedBetweenBatches() {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = host.resolver(true);
        final TestSupport support = new TestSupport(resolver);
        final FakeProviderScene scene = new FakeProviderScene(List.of(), null);
        final Object model = new Object();

        final int batchSize = ParameterControllerBakeAndCacheOps.PREVIEW_CACHE_BATCH_MAX_FRAMES;
        scene.movieInfo.workspaceStart = 0;
        scene.movieInfo.workspaceEnd = batchSize * 3 - 1;
        host.bakeUtils.frameCached.clear();

        final Thread callerThread = Thread.currentThread();
        host.bakeUtils.onRefreshPreviewCacheFrame = frame -> {
            if (frame == 0) {
                // Interrupt caller while batch 1 is running on the EDT; EdtDispatch defers & restores interrupt.
                callerThread.interrupt();
            }
        };

        final long dispatchesBefore = EdtDispatch.threadContention().calls();
        try {
            assertFalse(support.refreshPreviewCacheForScene((id, m) -> {}, "model-1", scene, model));
            assertTrue(Thread.currentThread().isInterrupted(), "interrupt flag must be preserved");
        } finally {
            Thread.interrupted();
        }
        final long dispatchesAfter = EdtDispatch.threadContention().calls();

        // Only init + batch 1 were dispatched; batch 2 and batch 3 were never enqueued.
        assertEquals(2L, dispatchesAfter - dispatchesBefore);
        assertEquals(batchSize, host.bakeUtils.refreshedFrames.size());
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
    }

    @Test
    void refreshPreviewCacheOnEdtRunsInlineInSingleBakeSession() throws Exception {
        final FakeHost host = new FakeHost();
        final VerifiedMemberResolver resolver = host.resolver(true);
        final TestSupport support = new TestSupport(resolver);
        final FakeProviderScene scene = new FakeProviderScene(List.of(), null);
        final Object model = new Object();

        final int totalFrames = ParameterControllerBakeAndCacheOps.PREVIEW_CACHE_BATCH_MAX_FRAMES * 2 + 5;
        scene.movieInfo.workspaceStart = 0;
        scene.movieInfo.workspaceEnd = totalFrames - 1;
        host.bakeUtils.frameCached.clear();

        final List<Integer> guardDepths = new ArrayList<>();
        final AtomicBoolean allFramesSawActiveBakeSession = new AtomicBoolean(true);
        host.bakeUtils.onRefreshPreviewCacheFrame = frame -> {
            if (!AnimationBakingBridge.isBakingActive() || AnimationBakingBridge.activeSessionDepth() != 1) {
                allFramesSawActiveBakeSession.set(false);
            }
        };

        final AtomicBoolean result = new AtomicBoolean();
        SwingUtilities.invokeAndWait(() -> {
            final long dispatchesBefore = EdtDispatch.threadContention().calls();
            result.set(support.refreshPreviewCacheForScene(
                    (id, m) -> guardDepths.add(AnimationBakingBridge.activeSessionDepth()), "model-1", scene, model));
            assertEquals(dispatchesBefore, EdtDispatch.threadContention().calls());
        });

        assertTrue(result.get());
        assertEquals(totalFrames, host.bakeUtils.refreshedFrames.size());
        assertTrue(allFramesSawActiveBakeSession.get());
        assertFalse(AnimationBakingBridge.isBakingActive());
        assertEquals(0, AnimationBakingBridge.activeSessionDepth());
        // Single inline pass: guard runs once at start (depth 0) and once at end in the same session (depth 1).
        assertEquals(List.of(0, 1), guardDepths);
    }

    private static final class TestSupport {
        private final ParameterControllerHostSupport hostSupport;
        private final ParameterControllerReadSupport readSupport;

        TestSupport(final VerifiedMemberResolver resolver) {
            this.hostSupport = new ParameterControllerHostSupport(new ParameterControllerContext(resolver));
            this.readSupport = new ParameterControllerReadSupport(
                    hostSupport, new ParameterControllerBakeAndCacheOps(hostSupport));
        }

        List<Object> collectParamCtrlTracksInScene(
                final VerifiedMemberResolver resolver, final Object scene, final Object currentTrack) {
            return hostSupport.collectParamCtrlTracksInScene(resolver, scene, currentTrack);
        }

        ParameterControllers.PreviewBakeResult previewBakeForScene(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                        authoringCoordinator,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object scene,
                final Object model,
                final Runnable afterBakeSucceeded) {
            return readSupport.previewBakeForScene(
                    modelGuard, authoringCoordinator, authoringRuntime, identity, scene, model, afterBakeSucceeded);
        }

        ParameterControllers.PreviewBakeResult bakeForScene(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringTransactionCoordinator
                        authoringCoordinator,
                final PhysicsAuthoringRuntime authoringRuntime,
                final String identity,
                final Object scene,
                final Object model,
                final java.util.Collection<String> headControllerGuids,
                final Runnable afterBakeSucceeded) {
            return readSupport.bakeForScene(
                    modelGuard,
                    authoringCoordinator,
                    authoringRuntime,
                    identity,
                    scene,
                    model,
                    headControllerGuids,
                    afterBakeSucceeded);
        }

        boolean hasPreviewCacheForFrameForScene(final Object scene, final int frame) {
            return readSupport.hasPreviewCacheForFrameForScene(scene, frame);
        }

        boolean refreshPreviewCacheForScene(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final String identity,
                final Object scene,
                final Object model) {
            return readSupport.refreshPreviewCacheForScene(modelGuard, identity, scene, model);
        }

        void clearPreviewCacheForScene(
                final dev.turboism.adapter.cubism.editor.host.EditorModelGuard modelGuard,
                final String identity,
                final Object scene,
                final Object model) {
            readSupport.clearPreviewCacheForScene(modelGuard, identity, scene, model);
        }
    }

    public static final class CollidingEqualsTrack {
        final String name;

        CollidingEqualsTrack(final String name) {
            this.name = name;
        }

        @Override
        public boolean equals(final Object other) {
            return other instanceof CollidingEqualsTrack;
        }

        @Override
        public int hashCode() {
            return 42;
        }
    }

    public static final class FakeTrackGroup {
        private final List<Object> children;

        FakeTrackGroup(final List<Object> children) {
            this.children = children;
        }

        public List<Object> children() {
            return children;
        }
    }

    public static final class FakeMovieInfo {
        int workspaceStart = 0;
        int workspaceEnd = 5;

        public int workspaceStart() {
            return workspaceStart;
        }

        public int workspaceEnd() {
            return workspaceEnd;
        }
    }

    public static final class FakeProviderScene {
        private final List<Object> allTracks;
        private final Object rootTrack;
        final FakeMovieInfo movieInfo = new FakeMovieInfo();
        List<Object> sceneInstances = List.of("scene-instance-1");

        FakeProviderScene(final List<Object> allTracks, final Object rootTrack) {
            this.allTracks = allTracks;
            this.rootTrack = rootTrack;
        }

        public List<Object> allTracks() {
            return allTracks;
        }

        public Object rootTrack() {
            return rootTrack;
        }

        public List<Object> sceneInstances() {
            return sceneInstances;
        }

        public FakeMovieInfo movieInfo() {
            return movieInfo;
        }
    }

    public static final class FakeRecursiveScene {
        private final Object rootTrack;

        FakeRecursiveScene(final Object rootTrack) {
            this.rootTrack = rootTrack;
        }

        public Object rootTrack() {
            return rootTrack;
        }
    }

    public static final class FakeGuid {
        private final String value;

        FakeGuid(final String value) {
            this.value = value;
        }

        public String value() {
            return value;
        }
    }

    public static final class FakeGroup {
        private final FakeGuid headGuid;

        FakeGroup(final String headGuid) {
            this.headGuid = new FakeGuid(headGuid);
        }

        public FakeGuid headGuid() {
            return headGuid;
        }
    }

    public static final class FakeCalcGroupInfo {
        private final FakeGroup group;

        FakeCalcGroupInfo(final FakeGroup group) {
            this.group = group;
        }

        public FakeGroup groupFromScene(final Object scene) {
            return group;
        }
    }

    public static final class FakeWindowHolder {
        public static FakeWindowHolder INSTANCE;
        Object activeFrame = new Object();

        public Object activeFrame() {
            return activeFrame;
        }
    }

    public static final class FakeBakeUtils {
        public static FakeBakeUtils INSTANCE;
        List<FakeCalcGroupInfo> groupsToReturn = List.of();
        int previewBakeCalls;
        Boolean lastApplyFlag;
        int clearPreviewCacheCalls;
        final List<Integer> refreshedFrames = new ArrayList<>();
        final Set<Integer> frameCached = new java.util.HashSet<>();
        java.util.function.Consumer<List<Object>> onPreviewBake;
        IntConsumer onRefreshPreviewCacheFrame;

        public List<FakeCalcGroupInfo> bakeGroups(final Object scene) {
            return groupsToReturn;
        }

        public boolean previewBake(final Object scene, final List<Object> groups, final boolean apply) {
            previewBakeCalls++;
            lastApplyFlag = apply;
            if (onPreviewBake != null) {
                onPreviewBake.accept(groups);
            }
            return true;
        }

        public void clearPreviewCache(final Object scene) {
            clearPreviewCacheCalls++;
            frameCached.clear();
        }

        public boolean hasPreviewCacheForFrame(final Object scene, final int frame) {
            return frameCached.contains(frame);
        }

        public int countPreviewCachedFrames(final Object scene, final Object intRange) {
            if (intRange instanceof kotlin.ranges.IntRange range) {
                int count = 0;
                for (int f = range.getFirst(); f <= range.getLast(); f++) {
                    if (frameCached.contains(f)) {
                        count++;
                    }
                }
                return count;
            }
            return frameCached.size();
        }

        public Object refreshPreviewCacheFrame(final Object sceneInstance, final int frame) {
            if (onRefreshPreviewCacheFrame != null) {
                onRefreshPreviewCacheFrame.accept(frame);
            }
            refreshedFrames.add(frame);
            frameCached.add(frame);
            return new Object();
        }
    }

    private static final class FakeHost {
        final FakeBakeUtils bakeUtils = new FakeBakeUtils();
        final FakeWindowHolder windowHolder = new FakeWindowHolder();

        FakeHost() {
            FakeBakeUtils.INSTANCE = bakeUtils;
            FakeWindowHolder.INSTANCE = windowHolder;
        }

        VerifiedMemberResolver resolver(final boolean authorizeTimelineProvider) {
            final Map<String, StaticSelector> selectors = new LinkedHashMap<>();
            add(
                    selectors,
                    StaticSelector.classSelector(
                            "cubism.editor-model.param-ctrl-track-provider.class",
                            EditorTestFixtures.internal(FakeProviderScene.class)));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.param-ctrl-track-provider.all-tracks",
                            FakeProviderScene.class,
                            "allTracks",
                            "()Ljava/util/List;"));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.scene-source.root-track",
                            FakeRecursiveScene.class,
                            "rootTrack",
                            "()Ljava/lang/Object;"));
            add(
                    selectors,
                    StaticSelector.classSelector(
                            "cubism.editor-model.param-ctrl-track-source.class",
                            EditorTestFixtures.internal(CollidingEqualsTrack.class)));
            add(
                    selectors,
                    StaticSelector.classSelector(
                            "cubism.editor-model.track-group.class",
                            EditorTestFixtures.internal(FakeTrackGroup.class)));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.track-group.children",
                            FakeTrackGroup.class,
                            "children",
                            "()Ljava/util/List;"));
            add(
                    selectors,
                    StaticSelector.field(
                            "cubism.editor-model.param-ctrl-bake-utils.instance",
                            EditorTestFixtures.internal(FakeBakeUtils.class),
                            "INSTANCE",
                            EditorTestFixtures.type(FakeBakeUtils.class),
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.param-ctrl-bake-utils.bake-groups",
                            FakeBakeUtils.class,
                            "bakeGroups",
                            "(Ljava/lang/Object;)Ljava/util/List;"));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.param-ctrl-bake-utils.preview-bake",
                            FakeBakeUtils.class,
                            "previewBake",
                            "(Ljava/lang/Object;Ljava/util/List;Z)Z"));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.param-ctrl-bake-utils.clear-preview-cache",
                            FakeBakeUtils.class,
                            "clearPreviewCache",
                            "(Ljava/lang/Object;)V"));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.param-ctrl-bake-utils.preview-cache-frame",
                            FakeBakeUtils.class,
                            "hasPreviewCacheForFrame",
                            "(Ljava/lang/Object;I)Z"));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.param-ctrl-bake-utils.preview-cache-range",
                            FakeBakeUtils.class,
                            "countPreviewCachedFrames",
                            "(Ljava/lang/Object;Ljava/lang/Object;)I"));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.param-ctrl-bake-utils.refresh-preview-cache-frame",
                            FakeBakeUtils.class,
                            "refreshPreviewCacheFrame",
                            "(Ljava/lang/Object;I)Ljava/lang/Object;"));
            add(
                    selectors,
                    StaticSelector.field(
                            "cubism.editor-model.editor-window-holder.instance",
                            EditorTestFixtures.internal(FakeWindowHolder.class),
                            "INSTANCE",
                            EditorTestFixtures.type(FakeWindowHolder.class),
                            StaticSelector.ACCESS_PUBLIC | StaticSelector.ACCESS_STATIC));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.editor-window-holder.active-frame",
                            FakeWindowHolder.class,
                            "activeFrame",
                            "()Ljava/lang/Object;"));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.scene-source.scene-instances",
                            FakeProviderScene.class,
                            "sceneInstances",
                            "()Ljava/util/List;"));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.scene-source.movie-info",
                            FakeProviderScene.class,
                            "movieInfo",
                            "()" + EditorTestFixtures.type(FakeMovieInfo.class)));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.movie-info.workspace-start",
                            FakeMovieInfo.class,
                            "workspaceStart",
                            "()I"));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.movie-info.workspace-end",
                            FakeMovieInfo.class,
                            "workspaceEnd",
                            "()I"));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.param-ctrl-calc-group-info.group-from-scene",
                            FakeCalcGroupInfo.class,
                            "groupFromScene",
                            "(Ljava/lang/Object;)" + EditorTestFixtures.type(FakeGroup.class)));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.param-ctrl-group.head-guid",
                            FakeGroup.class,
                            "headGuid",
                            "()" + EditorTestFixtures.type(FakeGuid.class)));
            add(
                    selectors,
                    EditorTestFixtures.method(
                            "cubism.editor-model.guid.value", FakeGuid.class, "value", "()Ljava/lang/String;"));

            final Set<String> capabilities = authorizeTimelineProvider
                    ? Set.of(
                            EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
                            EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                            EditorParameterControllerTimelineSelectorContract.CAPABILITY_ID)
                    : Set.of(
                            EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
                            EditorParameterControllerWriteSelectorContract.CAPABILITY_ID);
            final Map<String, List<String>> capabilityAliases = new LinkedHashMap<>();
            capabilityAliases.put(
                    EditorParameterControllerReadSelectorContract.CAPABILITY_ID,
                    List.copyOf(EditorParameterControllerReadSelectorContract.REQUIRED_ALIASES));
            capabilityAliases.put(
                    EditorParameterControllerWriteSelectorContract.CAPABILITY_ID,
                    List.copyOf(EditorParameterControllerWriteSelectorContract.REQUIRED_ALIASES));
            if (authorizeTimelineProvider) {
                capabilityAliases.put(
                        EditorParameterControllerTimelineSelectorContract.CAPABILITY_ID,
                        List.copyOf(EditorParameterControllerTimelineSelectorContract.REQUIRED_ALIASES));
            }
            for (final List<String> aliases : capabilityAliases.values()) {
                for (final String alias : aliases) {
                    selectors.putIfAbsent(
                            alias, StaticSelector.classSelector(alias, EditorTestFixtures.internal(Object.class)));
                }
            }

            return TestVerifiedResolvers.create(
                    "5.3.05",
                    EditorParameterControllerWriteSelectorContract.ADAPTER_SLICE_ID,
                    capabilities,
                    capabilityAliases,
                    List.copyOf(selectors.values()),
                    ParameterControllerHostAndReadSupportTest.class.getClassLoader());
        }

        private static void add(final Map<String, StaticSelector> map, final StaticSelector selector) {
            map.put(selector.alias(), selector);
        }
    }
}
