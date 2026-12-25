package dev.turboism.adapter.cubism.optimization.clipmask;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.BiPredicate;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Drives both clipping-mask bridges against a compiled mirror of the reviewed 5.3 host.
 *
 * <p>Camera zoom and pan re-enter the whole mask path every frame, so these tests pin the two
 * properties the fast path must keep: the per-frame memo removes the repeated component walks,
 * viewport driver reads and vertex scans, and the frame boundary drops everything measured with
 * the previous camera so a pan is never cleared against stale screen bounds.</p>
 */
final class ClipMaskBridgeHostFastPathTest {

    private static final int GL_VIEWPORT = 0x0BA2;
    private static final int GL_SCISSOR_BOX = 0x0C10;
    private static final int GL_SCISSOR_TEST = 0x0C11;
    private static final int GL_COLOR_BUFFER_BIT = 0x4000;

    @TempDir
    Path root;

    private URLClassLoader loader;
    private Object host;
    private ClipMaskDeduplicationBridge dedupe;
    private ClipMaskScissorBridge scissor;

    @BeforeEach
    void setUp() throws Exception {
        installHost(true);
    }

    /** Compiles and installs the fixture host; {@code renderUnit} mirrors the 5.3 material setters. */
    private void installHost(final boolean renderUnit) throws Exception {
        closeHost();
        loader = host(renderUnit);
        host = loader.loadClass("fixture.Host").getConstructor().newInstance();
        dedupe = new ClipMaskDeduplicationBridge(loader, "5.3.04");
        scissor = new ClipMaskScissorBridge(loader, "5.3.04");
        dedupe.attachScissorBridge(scissor);
        dedupe.install();
        scissor.install();
    }

    private void closeHost() throws Exception {
        if (dedupe != null) dedupe.close();
        if (scissor != null) scissor.close();
        if (loader != null) loader.close();
        dedupe = null;
        scissor = null;
        loader = null;
    }

    @AfterEach
    void tearDown() throws Exception {
        closeHost();
    }

    @Test
    void dedupeHitReusesTheMaskTextureAndHoldsTheLeaseUntilTheFrameEnds() throws Exception {
        final Object renderSystem = call("renderSystem");
        final Object rendererA = call("renderer", 0);
        final Object rendererB = call("renderer", 1);

        // First renderer of the mask set renders the mask pass (the scissor bridge is not
        // attached here, so this test only exercises the dedupe consult).
        assertFalse(entry().test(renderSystem, rendererA));
        call("bindLease", renderSystem);
        call("glClear", GL_COLOR_BUFFER_BIT);
        exit().accept(renderSystem, rendererA);
        assertEquals(1, field("clearCalls"));
        assertEquals(1L, dedupe.snapshot().get("dedupeMisses"));

        // Second renderer of the same mask set is served from the cached attachment.
        assertTrue(entry().test(renderSystem, rendererB));
        assertEquals(1, field("clearCalls"), "a dedupe hit must not clear the mask attachment again");
        assertEquals(2, count("clipWalks"), "each renderer's component list is walked once per frame");
        assertNotNull(call("leaseField"), "the cached lease must be installed on the render system");
        assertEquals(1L, dedupe.snapshot().get("dedupeHits"));
        assertEquals(1.0f / 1920.0f, (float) call("materialScaleX", 1), 1.0e-6f);
        assertEquals(0.0f, (float) call("materialInvert", 1), 1.0e-6f);

        // endClipping must not return a lease the cache still holds.
        assertTrue(release().test(renderSystem));
        assertNull(call("leaseField"));

        // The frame boundary returns every held lease to the pool exactly once while keeping
        // live renderers in the cross-frame weak cache until close() or GC.
        frame().run();
        assertEquals(1, count("poolReleases"));
        assertEquals(1L, dedupe.snapshot().get("frames"));
        assertEquals(2L, dedupe.snapshot().get("cachedRenderers"));
    }

    @Test
    void steadyStateMultiFrameReusesCachedClippingWithoutComponentWalks() throws Exception {
        final Object renderSystem = call("renderSystem");
        final Object rendererA = call("renderer", 0);
        final Object rendererB = call("renderer", 1);

        // Frame 1 resolves both renderers once via findClipping().
        pass(renderSystem, rendererA);
        assertTrue(entry().test(renderSystem, rendererB));
        assertTrue(release().test(renderSystem));
        frame().run();
        assertEquals(2, count("clipWalks"), "frame 1 walks each renderer's component list once");
        assertEquals(1L, dedupe.snapshot().get("dedupeHits"));
        assertEquals(2L, dedupe.snapshot().get("cachedRenderers"));

        // Frames 2 and 3 reuse the cross-frame weak cache with zero additional component walks.
        for (int frameIndex = 2; frameIndex <= 3; frameIndex++) {
            pass(renderSystem, rendererA);
            assertTrue(entry().test(renderSystem, rendererB));
            assertTrue(release().test(renderSystem));
            frame().run();
            assertEquals(2, count("clipWalks"), "steady-state frame " + frameIndex + " must not re-walk components");
            assertEquals((long) frameIndex, dedupe.snapshot().get("dedupeHits"));
        }

        dedupe.close();
        assertEquals(0L, dedupe.snapshot().get("cachedRenderers"), "close() must clear the cross-frame cache");
    }

    @Test
    void crossFrameIsRemoveToggleReplacementAndLateAdditionTakeEffectImmediately() throws Exception {
        final Object renderSystem = call("renderSystem");
        final Object rendererA = call("renderer", 0);
        final Object rendererB = call("renderer", 1);
        final Object rendererC = call("renderer", 2);

        // Frame 1: cache rendererA.
        pass(renderSystem, rendererA);
        frame().run();
        assertEquals(1, count("clipWalks"));

        // Frame 2: mark rendererA's GClipping as removed -> immediate fallback detects removal.
        call("setRemove", 0, true);
        assertFalse(entry().test(renderSystem, rendererA));
        assertEquals(2, count("clipWalks"), "isRemove=true must fall back to findClipping()");
        // Second consult in the same frame memoizes removed state without re-walking.
        assertFalse(entry().test(renderSystem, rendererA));
        assertEquals(2, count("clipWalks"));
        frame().run();

        // Frame 3: clear remove flag -> next frame immediately resumes clipping and deduping.
        call("setRemove", 0, false);
        pass(renderSystem, rendererA);
        assertEquals(2, count("clipWalks"), "clearing isRemove on the same GClipping avoids re-walk");
        assertTrue(entry().test(renderSystem, rendererB));
        assertEquals(1L, dedupe.snapshot().get("dedupeHits"));
        frame().run();

        // Frame 4: replace rendererA's GClipping (marking old removed) with a new GClipping using only mask 0.
        call("replaceClippingWithSingleMask", 0, 0);
        pass(renderSystem, rendererA);
        assertFalse(
                entry().test(renderSystem, rendererB),
                "rendererB still has 2 masks and must not dedupe against rendererA's replaced 1-mask clipping");
        assertTrue(
                entry().test(renderSystem, rendererC),
                "rendererC shares the replaced 1-mask set and must dedupe immediately");
        assertEquals(2L, dedupe.snapshot().get("dedupeHits"));

        // Unclipped renderer is memoized only for the current frame, not across frames.
        final Object unclipped = call("newUnclippedRenderer");
        final int walksBeforeUnclipped = count("clipWalks");
        assertFalse(entry().test(renderSystem, unclipped));
        assertEquals(walksBeforeUnclipped + 1, count("clipWalks"));
        assertFalse(entry().test(renderSystem, unclipped));
        assertEquals(walksBeforeUnclipped + 1, count("clipWalks"), "NO_CLIP is memoized within the current frame");
        frame().run();

        // Frame 5: attaching a GClipping to the previously unclipped renderer takes effect immediately.
        call("attachClippingWithSingleMask", unclipped, 0);
        pass(renderSystem, rendererC);
        assertTrue(
                entry().test(renderSystem, unclipped), "newly attached GClipping must be discovered on the next frame");
        assertEquals(3L, dedupe.snapshot().get("dedupeHits"));
        frame().run();
    }

    @Test
    void olderHostWithoutTheRenderUnitParameterStillAppliesTheCachedMask() throws Exception {
        installHost(false);
        final Object renderSystem = call("renderSystem");
        final Object rendererA = call("renderer", 0);
        final Object rendererB = call("renderer", 1);

        pass(renderSystem, rendererA);
        assertEquals(1L, dedupe.snapshot().get("dedupeMisses"));
        assertTrue(entry().test(renderSystem, rendererB), "the 5.0-5.2 setter shape still dedupes");
        assertEquals(1.0f / 1080.0f, (float) call("materialScaleY", 1), 1.0e-6f);
        assertEquals(1.0f / 1920.0f, (float) call("materialScaleX", 1), 1.0e-6f);
    }

    @Test
    void scissorClearReadsTheViewportAndEachMeshOncePerFrame() throws Exception {
        final Object renderSystem = call("renderSystem");
        final Object rendererA = call("renderer", 0);

        // First use of a pooled attachment keeps the original full clear.
        pass(renderSystem, rendererA);
        assertEquals(0, field("scissorCalls"), "the untracked attachment is cleared in full");
        assertEquals(1, field("isEnabledQueries"), "the first frame queries GL_SCISSOR_TEST once");
        frame().run();

        // From the second frame on the dirty rectangle is known and the clear is scissored.
        pass(renderSystem, rendererA);
        assertEquals(2, field("viewportQueries"), "one viewport read serves each frame");
        assertEquals(2, field("isEnabledQueries"), "one scissor-state read serves each frame");
        assertEquals(4, count("meshReads"), "each mask silhouette is scanned once per frame");
        assertEquals(1, field("scissorCalls"));
        assertEquals(1, field("enableCalls"));
        assertEquals(1, field("disableCalls"), "the previous scissor state is restored after the clear");
        assertEquals(1L, scissor.snapshot().get("scissorPasses"));

        // A different mask set in the same frame reuses the memoized silhouette.
        pass(renderSystem, call("renderer", 2));
        assertEquals(2, field("viewportQueries"), "the second pass reuses the frame's viewport");
        assertEquals(2, field("isEnabledQueries"), "the second pass reuses the frame's scissor state");
        assertEquals(4, count("meshReads"), "the shared mask mesh is not scanned again");
        assertEquals(2, field("scissorCalls"));
        assertEquals(2L, scissor.snapshot().get("scissorPasses"));
    }

    @Test
    void scissorStateIsCachedPerAttachmentAndInvalidatedOnFrameBoundarySwitchAndAbort() throws Exception {
        final Object renderSystem = call("renderSystem");
        final Object rendererA = call("renderer", 0);
        final Object rendererC = call("renderer", 2);
        call("hostScissor", 10, 20, 640, 480, true);

        // Frame 1, 1920x1080 attachment: first pass queries GL_SCISSOR_TEST and GL_SCISSOR_BOX once.
        call("selectAttachment", 0);
        call("setViewport", 0, 0, 1920, 1080);
        pass(renderSystem, rendererA);
        assertEquals(1, field("isEnabledQueries"));
        assertEquals(1, field("scissorBoxQueries"));
        assertEquals(10, field("currentScissorX"));
        assertEquals(640, field("currentScissorWidth"));

        // Second pass on the same GL context and attachment size in the same frame hits the cache.
        pass(renderSystem, rendererC);
        assertEquals(1, field("isEnabledQueries"), "same attachment in same frame must reuse cached scissor state");
        assertEquals(1, field("scissorBoxQueries"), "same attachment in same frame must reuse cached scissor box");
        assertEquals(10, field("currentScissorX"));
        assertEquals(640, field("currentScissorWidth"));

        // Mid-frame attachment switch invalidates the scissor state cache and re-queries once for the new size.
        call("selectAttachment", 1);
        call("setViewport", 0, 0, 640, 360);
        scissorPass(renderSystem, rendererC);
        assertEquals(2, field("isEnabledQueries"), "switching attachment dimensions must re-query GL_SCISSOR_TEST");
        assertEquals(2, field("scissorBoxQueries"), "switching attachment dimensions must re-query GL_SCISSOR_BOX");

        // Another pass on the 640x360 attachment in the same frame hits the cache again.
        scissorPass(renderSystem, rendererA);
        assertEquals(2, field("isEnabledQueries"));
        assertEquals(2, field("scissorBoxQueries"));

        // Frame boundary invalidates the cache so updated host scissor state is observed on the next frame.
        frame().run();
        call("selectAttachment", 0);
        call("setViewport", 0, 0, 1920, 1080);
        call("hostScissor", 30, 40, 500, 300, true);
        pass(renderSystem, rendererA);
        assertEquals(3, field("isEnabledQueries"), "endedFrame must invalidate cached scissor state");
        assertEquals(3, field("scissorBoxQueries"), "endedFrame must invalidate cached scissor box");
        assertEquals(30, field("currentScissorX"));
        assertEquals(40, field("currentScissorY"));
        assertEquals(500, field("currentScissorWidth"));
        assertEquals(300, field("currentScissorHeight"));

        pass(renderSystem, rendererC);
        assertEquals(3, field("isEnabledQueries"));
        assertEquals(3, field("scissorBoxQueries"));

        // Failed clear triggers abortPending(), which must invalidate cached scissor state within the same frame.
        scissor.beganPass(renderSystem, rendererA);
        call("bindLease", renderSystem);
        final Consumer<Boolean> failedRestore = clear().apply(call("context"));
        assertNotNull(failedRestore);
        failedRestore.accept(Boolean.FALSE);
        scissor.endedPass();

        call("hostScissor", 50, 60, 400, 250, true);
        scissorPass(renderSystem, rendererA);
        assertEquals(4, field("isEnabledQueries"), "failed clear abortPending must invalidate cached scissor state");
        assertEquals(4, field("scissorBoxQueries"));
        assertEquals(50, field("currentScissorX"));
        assertEquals(60, field("currentScissorY"));
        assertEquals(400, field("currentScissorWidth"));
        assertEquals(250, field("currentScissorHeight"));

        // Abandoned pass (endedPass without afterClear) also triggers abortPending() and invalidates the cache.
        scissor.beganPass(renderSystem, rendererC);
        call("bindLease", renderSystem);
        assertNotNull(clear().apply(call("context")));
        scissor.endedPass();

        call("hostScissor", 70, 80, 320, 240, true);
        scissorPass(renderSystem, rendererC);
        assertEquals(5, field("isEnabledQueries"), "abandoned pass abortPending must invalidate cached scissor state");
        assertEquals(5, field("scissorBoxQueries"));
        assertEquals(70, field("currentScissorX"));
        assertEquals(80, field("currentScissorY"));
        assertEquals(320, field("currentScissorWidth"));
        assertEquals(240, field("currentScissorHeight"));
    }

    private void scissorPass(final Object renderSystem, final Object renderer) throws Exception {
        scissor.beganPass(renderSystem, renderer);
        runClear(renderSystem);
        scissor.endedPass();
    }

    @Test
    void cameraPanClearsAgainstTheNewScreenBoundsOnTheNextFrame() throws Exception {
        final Object renderSystem = call("renderSystem");
        final Object rendererA = call("renderer", 0);

        pass(renderSystem, rendererA);
        frame().run();
        pass(renderSystem, rendererA);
        final int[] before = scissorRect();
        frame().run();

        // A pan moves every mask on screen; stale frame data would keep the old rectangle.
        call("pan", 120.0f);
        pass(renderSystem, rendererA);
        final int[] after = scissorRect();

        assertEquals(3, field("viewportQueries"), "the viewport cache is frame-scoped");
        assertEquals(6, count("meshReads"), "silhouettes are rescanned after the frame boundary");
        assertTrue(after[2] > before[2], "the panned rectangle must extend past the first frame's");
        assertEquals(before[0], after[0], "the union keeps the earlier dirty column");
    }

    @Test
    void maskSetSwapWithinOneFrameIsNeverDedupedAgainstTheOldDigest() throws Exception {
        final Object renderSystem = call("renderSystem");
        final Object rendererA = call("renderer", 0);
        final Object rendererB = call("renderer", 1);

        pass(renderSystem, rendererA);
        assertEquals(1L, dedupe.snapshot().get("dedupeMisses"));

        // The host swaps renderer B's mask set while the frame is still open.
        call("dropMaskFrom", 1);
        assertFalse(entry().test(renderSystem, rendererB), "a changed mask set must render its own pass");
        assertEquals(0L, dedupe.snapshot().get("dedupeHits"));
    }

    @Test
    void hostScissorStateIsReadAndRestoredAroundTheClear() throws Exception {
        final Object renderSystem = call("renderSystem");
        final Object rendererA = call("renderer", 0);
        call("hostScissor", 10, 20, 640, 480, true);

        // The untracked attachment takes the full clear, which must drop the host's scissor
        // and put it back afterwards.
        pass(renderSystem, rendererA);
        assertEquals(1, field("disableCalls"));
        assertEquals(1, field("enableCalls"));
        assertEquals(1, field("scissorCalls"));
        assertEquals(10, field("currentScissorX"));
        assertEquals(20, field("currentScissorY"));
        assertEquals(640, field("currentScissorWidth"));
        assertEquals(480, field("currentScissorHeight"));
        frame().run();

        // The scissored clear narrows the box and restores the host's enabled state.
        pass(renderSystem, rendererA);
        assertEquals(1, field("disableCalls"), "a scissored clear never disables the test");
        assertEquals(3, field("enableCalls"));
        assertEquals(3, field("scissorCalls"));
        assertEquals(10, field("currentScissorX"));
        assertEquals(640, field("currentScissorWidth"));
    }

    @Test
    void offscreenPanNeverPassesNegativeScissorDimensions() throws Exception {
        final Object renderSystem = call("renderSystem");
        final Object rendererA = call("renderer", 0);

        pass(renderSystem, rendererA);
        frame().run();

        // Panning far offscreen must clamp to a valid non-negative scissor rectangle.
        call("pan", 10_000.0f);
        pass(renderSystem, rendererA);
        frame().run();

        // Next pass with the mask still offscreen uses an empty non-negative scissor box.
        pass(renderSystem, rendererA);
        assertEquals(0L, scissor.snapshot().get("failures"));
        assertTrue(field("currentScissorWidth") >= 0);
        assertTrue(field("currentScissorHeight") >= 0);
    }

    @Test
    void midFrameViewportAndAttachmentSwitchRecomputesScissorRectangles() throws Exception {
        final Object renderSystem = call("renderSystem");
        final Object rendererA = call("renderer", 0);
        final Object rendererC = call("renderer", 2);

        // Frame 1: warm up both pooled attachments so each has a tracked dirty rectangle.
        call("selectAttachment", 0);
        call("setViewport", 0, 0, 1920, 1080);
        pass(renderSystem, rendererA);

        call("selectAttachment", 1);
        call("setViewport", 0, 0, 640, 360);
        pass(renderSystem, rendererC);
        frame().run();

        // Frame 2: same camera, first render into 1920x1080 attachment.
        call("selectAttachment", 0);
        call("setViewport", 0, 0, 1920, 1080);
        pass(renderSystem, rendererA);
        final int[] rect1920 = scissorRect();
        assertEquals(1L, scissor.snapshot().get("scissorPasses"));

        // Mid-frame (no frame boundary): switch to 640x360 attachment & viewport with the same camera.
        // rendererC shares masks.get(0) with rendererA, so stale memoized bounds would be outside 640x360.
        call("selectAttachment", 1);
        call("setViewport", 0, 0, 640, 360);
        pass(renderSystem, rendererC);
        final int[] rect640 = scissorRect();

        assertEquals(4, field("viewportQueries"), "switching attachment dimensions must re-read GL_VIEWPORT");
        assertEquals(2L, scissor.snapshot().get("scissorPasses"));
        assertTrue(rect640[0] >= 0 && rect640[1] >= 0, "fresh scissor origin must be non-negative");
        assertTrue(rect640[2] <= 640 && rect640[3] <= 360, "fresh scissor bounds must fit within 640x360 viewport");
        assertTrue(
                rect640[0] < rect1920[0] && rect640[2] < rect1920[2],
                "mid-frame viewport shrink must recompute smaller X bounds instead of reusing 1920x1080 memo");
        assertTrue(
                rect640[1] < rect1920[1] && rect640[3] < rect1920[3],
                "mid-frame viewport shrink must recompute smaller Y bounds instead of reusing 1920x1080 memo");

        // Invalid / zero-size GL_VIEWPORT mid-frame must clear cached projected rects and fall back to full clear.
        frame().run();
        call("selectAttachment", 0);
        call("setViewport", 0, 0, 1920, 1080);
        pass(renderSystem, rendererA);
        assertEquals(2L, scissor.snapshot().get("cachedRects"));

        final long fullClearsBeforeInvalid = scissor.snapshot().get("fullClearPasses");
        call("selectAttachment", 2);
        call("setViewport", 0, 0, 0, 0);
        pass(renderSystem, rendererC);
        assertEquals(0L, scissor.snapshot().get("cachedRects"), "invalid viewport must clear rectByMaskEntity");
        assertEquals(
                fullClearsBeforeInvalid + 1L,
                scissor.snapshot().get("fullClearPasses"),
                "invalid viewport must fall back to a full clear");
    }

    @Test
    void abortPendingAndFailedClearRestoreScissorStateAndEvictDirtyRect() throws Exception {
        final Object renderSystem = call("renderSystem");
        final Object rendererA = call("renderer", 0);

        // Frame 1: establish dirty-rect tracking for the pooled attachment.
        pass(renderSystem, rendererA);
        frame().run();
        assertEquals(1L, scissor.snapshot().get("trackedTextures"));

        // Case 1: prior scissor disabled; clear throws -> restore.accept(Boolean.FALSE).
        assertFalse(entry().test(renderSystem, rendererA));
        call("bindLease", renderSystem);
        final Consumer<Boolean> restoreAfterThrow = clear().apply(call("context"));
        assertNotNull(restoreAfterThrow);
        assertTrue(booleanField("scissorEnabled"), "scissored clear enables GL_SCISSOR_TEST before glClear");
        final long clearPassesBeforeThrow = scissor.snapshot().get("clearPasses");
        restoreAfterThrow.accept(Boolean.FALSE);

        assertFalse(booleanField("scissorEnabled"), "failed clear must restore prior disabled GL_SCISSOR_TEST");
        assertEquals(0L, scissor.snapshot().get("trackedTextures"), "failed clear must evict dirty tracking");
        assertEquals(clearPassesBeforeThrow, scissor.snapshot().get("clearPasses"), "failed clear is not counted");
        exit().accept(renderSystem, rendererA);
        frame().run();

        // Next pass must perform a full clear because dirty tracking was evicted.
        final long fullClearsBeforeRecovery = scissor.snapshot().get("fullClearPasses");
        final long scissorPassesBeforeRecovery = scissor.snapshot().get("scissorPasses");
        pass(renderSystem, rendererA);
        assertEquals(fullClearsBeforeRecovery + 1L, scissor.snapshot().get("fullClearPasses"));
        assertEquals(scissorPassesBeforeRecovery, scissor.snapshot().get("scissorPasses"));
        frame().run();

        // Case 2: prior host scissor enabled with a custom box; pass aborts via endedPass() without afterClear.
        call("hostScissor", 10, 20, 640, 480, true);
        assertFalse(entry().test(renderSystem, rendererA));
        call("bindLease", renderSystem);
        final Consumer<Boolean> abandonedRestore = clear().apply(call("context"));
        assertNotNull(abandonedRestore);
        // Abandon the pass without invoking abandonedRestore; exit() triggers endedPass() -> abortPending().
        exit().accept(renderSystem, rendererA);

        assertTrue(booleanField("scissorEnabled"), "abortPending must restore enabled GL_SCISSOR_TEST");
        assertEquals(10, field("currentScissorX"), "abortPending must restore previous scissor X");
        assertEquals(20, field("currentScissorY"), "abortPending must restore previous scissor Y");
        assertEquals(640, field("currentScissorWidth"), "abortPending must restore previous scissor width");
        assertEquals(480, field("currentScissorHeight"), "abortPending must restore previous scissor height");
        assertEquals(0L, scissor.snapshot().get("trackedTextures"), "abortPending must evict dirty tracking");
        frame().run();

        // Case 3: null status also aborts and restores scissor state.
        pass(renderSystem, rendererA);
        frame().run();
        call("hostScissor", 15, 25, 300, 200, true);
        assertFalse(entry().test(renderSystem, rendererA));
        call("bindLease", renderSystem);
        final Consumer<Boolean> nullStatusRestore = clear().apply(call("context"));
        assertNotNull(nullStatusRestore);
        nullStatusRestore.accept(null);

        assertTrue(booleanField("scissorEnabled"));
        assertEquals(15, field("currentScissorX"));
        assertEquals(25, field("currentScissorY"));
        assertEquals(300, field("currentScissorWidth"));
        assertEquals(200, field("currentScissorHeight"));
        assertEquals(0L, scissor.snapshot().get("trackedTextures"));
        exit().accept(renderSystem, rendererA);
    }

    @Test
    void dedupeMissPassesMaskSnapshotToScissorBridgeWithoutDuplicateHostLookups() throws Exception {
        final Object renderSystem = call("renderSystem");
        final Object rendererA = call("renderer", 0);

        // Frame 1: warm up dirty tracking on the pooled mask attachment.
        pass(renderSystem, rendererA);
        frame().run();

        // Frame 2: joint dedupe -> scissor pass must not repeat rendererEntity, entityComponents, or
        // clippingValidMasks during beforeClear().
        assertFalse(entry().test(renderSystem, rendererA));
        final int entityCallsBeforeClear = count("clippedEntityCalls");
        final int clipWalksBeforeClear = count("clipWalks");
        final int validMaskReadsBeforeClear = count("validMaskReads");
        runClear(renderSystem);
        assertEquals(
                entityCallsBeforeClear,
                count("clippedEntityCalls"),
                "scissor clear must not re-invoke rendererEntity when snapshot was passed");
        assertEquals(
                clipWalksBeforeClear,
                count("clipWalks"),
                "scissor clear must not re-invoke entityComponents when snapshot was passed");
        assertEquals(
                validMaskReadsBeforeClear,
                count("validMaskReads"),
                "scissor clear must not re-invoke clippingValidMasks when snapshot was passed");
        final int[] snapshotRect = scissorRect();
        exit().accept(renderSystem, rendererA);
        frame().run();

        // Frame 3: standalone 2-arg beganPass fallback must produce the exact same scissor rectangle.
        final int entityCallsBeforeFallback = count("clippedEntityCalls");
        final int clipWalksBeforeFallback = count("clipWalks");
        final int validMaskReadsBeforeFallback = count("validMaskReads");
        scissorPass(renderSystem, rendererA);
        assertEquals(entityCallsBeforeFallback + 1, count("clippedEntityCalls"));
        assertEquals(clipWalksBeforeFallback + 1, count("clipWalks"));
        assertEquals(validMaskReadsBeforeFallback + 1, count("validMaskReads"));
        final int[] fallbackRect = scissorRect();

        assertArrayEquals(fallbackRect, snapshotRect, "snapshot pass-through must produce identical scissor bounds");
        assertEquals(2L, scissor.snapshot().get("scissorPasses"));
        assertEquals(0L, scissor.snapshot().get("failures"));
    }

    /** Runs one full mask pass the way the host does: entry, bracket, clear, restore, exit. */
    private void pass(final Object renderSystem, final Object renderer) throws Exception {
        assertFalse(entry().test(renderSystem, renderer));
        runClear(renderSystem);
        exit().accept(renderSystem, renderer);
    }

    /** Runs the woven clear bracket the way the host calls it: setup, clear, restore. */
    private void runClear(final Object renderSystem) throws Exception {
        call("bindLease", renderSystem);
        final Consumer<Boolean> restore = clear().apply(call("context"));
        assertNotNull(restore, "the scissored clear must hand back its restore action");
        call("glClear", GL_COLOR_BUFFER_BIT);
        restore.accept(Boolean.TRUE);
    }

    @SuppressWarnings("unchecked")
    private BiPredicate<Object, Object> entry() {
        return (BiPredicate<Object, Object>) System.getProperties().get(ClipMaskDeduplicationBridge.DEDUPE_PROPERTY);
    }

    @SuppressWarnings("unchecked")
    private BiConsumer<Object, Object> exit() {
        return (BiConsumer<Object, Object>) System.getProperties().get(ClipMaskDeduplicationBridge.RECORD_PROPERTY);
    }

    @SuppressWarnings("unchecked")
    private Predicate<Object> release() {
        return (Predicate<Object>) System.getProperties().get(ClipMaskDeduplicationBridge.RELEASE_PROPERTY);
    }

    private Runnable frame() {
        return (Runnable) System.getProperties().get(ClipMaskDeduplicationBridge.FRAME_PROPERTY);
    }

    @SuppressWarnings("unchecked")
    private Function<Object, Consumer<Boolean>> clear() {
        return (Function<Object, Consumer<Boolean>>) System.getProperties().get(ClipMaskScissorBridge.CLEAR_PROPERTY);
    }

    private int[] scissorRect() throws Exception {
        final int x = field("currentScissorX");
        final int y = field("currentScissorY");
        return new int[] {x, y, x + field("currentScissorWidth"), y + field("currentScissorHeight")};
    }

    private int count(final String name) throws Exception {
        return ((Number) call(name)).intValue();
    }

    private Object call(final String name, final Object... arguments) throws Exception {
        for (final var method : host.getClass().getMethods()) {
            if (method.getName().equals(name) && method.getParameterCount() == arguments.length) {
                return method.invoke(host, arguments);
            }
        }
        throw new NoSuchMethodException(name);
    }

    private int field(final String name) throws Exception {
        return host.getClass().getField(name).getInt(host);
    }

    private boolean booleanField(final String name) throws Exception {
        return host.getClass().getField(name).getBoolean(host);
    }

    private URLClassLoader host(final boolean renderUnit) throws Exception {
        final List<String> files = new ArrayList<>();
        source(files, "com/jogamp/opengl/GL.java", """
                package com.jogamp.opengl;
                public interface GL {
                    void glGetIntegerv(int name, int[] values, int offset);
                    boolean glIsEnabled(int name);
                    void glEnable(int name);
                    void glDisable(int name);
                    void glScissor(int x, int y, int width, int height);
                }
                """);
        source(files, "com/jogamp/opengl/GL3.java", """
                package com.jogamp.opengl;
                public interface GL3 extends GL {
                    void glClear(int mask);
                }
                """);
        source(files, "com/live2d/graphics3d/type/GVector2.java", """
                package com.live2d.graphics3d.type;
                public class GVector2 {
                    private final float x;
                    private final float y;
                    public GVector2(float x, float y) { this.x = x; this.y = y; }
                    public float getX() { return x; }
                    public float getY() { return y; }
                }
                """);
        source(files, "com/live2d/graphics3d/type/GMatrix44.java", """
                package com.live2d.graphics3d.type;
                public class GMatrix44 {
                    private final float[] values = new float[16];
                    public GMatrix44() { values[0] = 1; values[5] = 1; values[10] = 1; values[15] = 1; }
                    public float[] a() { return values; }
                    public GMatrix44 scale(float x, float y) { values[0] = x; values[5] = y; return this; }
                }
                """);
        source(files, "com/live2d/graphics3d/texture/GTexture.java", """
                package com.live2d.graphics3d.texture;
                public class GTexture {
                    private final int glTextureName;
                    public GTexture(int glTextureName) { this.glTextureName = glTextureName; }
                    public int getGlTextureName() { return glTextureName; }
                }
                """);
        source(files, "com/live2d/graphics3d/texture/GRenderTexture.java", """
                package com.live2d.graphics3d.texture;
                public class GRenderTexture extends GTexture {
                    private final int width;
                    private final int height;
                    public GRenderTexture(int glTextureName, int width, int height) {
                        super(glTextureName);
                        this.width = width;
                        this.height = height;
                    }
                    public int getWidth() { return width; }
                    public int getHeight() { return height; }
                }
                """);
        source(files, "com/live2d/graphics3d/material/GMaterial.java", materialSource(renderUnit));
        source(files, "com/live2d/graphics3d/mesh/a.java", """
                package com.live2d.graphics3d.mesh;
                public class a {
                    public float[] positions = new float[0];
                    public int step = 2;
                    public float[] getPositions() { fixture.Counters.meshReads++; return positions; }
                    public int getStep() { return step; }
                }
                """);
        source(files, "com/live2d/graphics3d/component/GTransform.java", """
                package com.live2d.graphics3d.component;
                import com.live2d.graphics3d.type.GMatrix44;
                public class GTransform {
                    public final GMatrix44 localToWorld = new GMatrix44();
                    public GMatrix44 getLocalToWorldMatrix() { return localToWorld; }
                }
                """);
        source(files, "com/live2d/graphics3d/component/GClipping.java", """
                package com.live2d.graphics3d.component;
                import com.live2d.graphics3d.entity.GEntity;
                public class GClipping {
                    public java.util.List<GEntity> masks = new java.util.ArrayList<>();
                    public boolean remove;
                    public boolean invert;
                    public int reads;
                    public java.util.List<GEntity> getClippingVaildMasks() {
                        reads++;
                        fixture.Counters.validMaskReads++;
                        return masks;
                    }
                    public boolean isRemove() { return remove; }
                    public boolean getInvert() { return invert; }
                }
                """);
        source(files, "com/live2d/graphics3d/component/GMeshContainer.java", """
                package com.live2d.graphics3d.component;
                import com.live2d.graphics3d.mesh.a;
                public class GMeshContainer {
                    public a mesh;
                    public a getMesh() { return mesh; }
                }
                """);
        source(files, "com/live2d/graphics3d/component/AGRenderer.java", """
                package com.live2d.graphics3d.component;
                import com.live2d.graphics3d.entity.GEntity;
                import com.live2d.graphics3d.material.GMaterial;
                public class AGRenderer {
                    public GEntity entity;
                    public GMaterial material;
                    public GEntity getEntity() {
                        if (getClass() == AGRenderer.class) {
                            fixture.Counters.clippedEntityCalls++;
                        }
                        return entity;
                    }
                    public GMaterial getCurMaterial() { return material; }
                }
                """);
        source(files, "com/live2d/graphics3d/component/GMeshRenderer.java", """
                package com.live2d.graphics3d.component;
                public class GMeshRenderer extends AGRenderer {
                    public GMeshContainer container;
                    public GMeshContainer getMeshContainer() { return container; }
                }
                """);
        source(files, "com/live2d/graphics3d/entity/Components.java", """
                package com.live2d.graphics3d.entity;
                import java.util.ArrayList;
                import java.util.Iterator;
                import java.util.List;
                public final class Components implements Iterable<Object> {
                    private final List<Object> items = new ArrayList<>();
                    public Components add(Object item) { items.add(item); return this; }
                    public Components clear() { items.clear(); return this; }
                    public Iterator<Object> iterator() { return items.iterator(); }
                }
                """);
        source(files, "com/live2d/graphics3d/entity/GEntity.java", """
                package com.live2d.graphics3d.entity;
                import com.live2d.graphics3d.component.AGRenderer;
                import com.live2d.graphics3d.component.GTransform;
                public class GEntity {
                    public final Components components = new Components();
                    public AGRenderer renderer;
                    public GTransform transform;
                    public Components getComponents() { fixture.Counters.clipWalks++; return components; }
                    public AGRenderer getRenderer() { return renderer; }
                    public GTransform getTransform() { return transform; }
                }
                """);
        source(files, "com/live2d/graphics3d/GCamera.java", """
                package com.live2d.graphics3d;
                import com.live2d.graphics3d.type.GMatrix44;
                public class GCamera {
                    public final GMatrix44 projection = new GMatrix44();
                    public final GMatrix44 worldToCamera = new GMatrix44();
                    public GMatrix44 getProjectionMatrix() { return projection; }
                    public GMatrix44 getWorldToCameraMatrix() { return worldToCamera; }
                }
                """);
        source(files, "com/live2d/graphics3d/a.java", """
                package com.live2d.graphics3d;
                import com.jogamp.opengl.GL3;
                public class a {
                    public GL3 gl;
                    public GCamera camera;
                    public GL3 a() { return gl; }
                    public GCamera b() { return camera; }
                }
                """);
        source(files, "com/live2d/graphics3d/rendering/a.java", """
                package com.live2d.graphics3d.rendering;
                import com.jogamp.opengl.GL;
                import com.live2d.graphics3d.texture.GRenderTexture;
                public final class a {
                    private final GL a;
                    private final GRenderTexture b;
                    public a(GL gl, GRenderTexture texture) { this.a = gl; this.b = texture; }
                    public GL a() { return a; }
                    public GRenderTexture b() { return b; }
                }
                """);
        source(files, "com/live2d/graphics3d/rendering/b.java", """
                package com.live2d.graphics3d.rendering;
                public final class b {
                    public static final b a = new b();
                    public int releases;
                    private b() {}
                    public void a(a lease) { releases++; }
                }
                """);
        source(files, "com/live2d/graphics3d/rendering/e.java", """
                package com.live2d.graphics3d.rendering;
                public final class e {
                    private a f;
                    public Object leaseField() { return f; }
                    public void leaseField(Object value) { f = (a) value; }
                }
                """);
        source(files, "fixture/Counters.java", """
                package fixture;
                public final class Counters {
                    public static int clipWalks;
                    public static int clippedEntityCalls;
                    public static int validMaskReads;
                    public static int meshReads;
                    private Counters() {}
                }
                """);
        source(files, "fixture/FixtureGl.java", glSource());
        source(files, "fixture/Host.java", hostSource());
        final Path classes = Files.createDirectories(root.resolve("classes"));
        final List<String> args = new ArrayList<>(List.of("-d", classes.toString()));
        args.addAll(files);
        assertEquals(0, ToolProvider.getSystemJavaCompiler().run(null, null, null, args.toArray(String[]::new)));
        // The fixture host stays isolated: it must not see this module's host fakes or plugins.
        return new URLClassLoader(new URL[] {classes.toUri().toURL()}, ClassLoader.getPlatformClassLoader());
    }

    /** 5.3 declares a trailing {@code Integer} render unit; 5.0-5.2 declare the setters without it. */
    private static String materialSource(final boolean renderUnit) {
        final String unit = renderUnit ? ", Integer unit" : "";
        return """
                package com.live2d.graphics3d.material;
                import com.live2d.graphics3d.texture.GTexture;
                import com.live2d.graphics3d.type.GVector2;
                public class GMaterial {
                    public GTexture mainTexture;
                    public GVector2 clippingMaskScale;
                    public float clippingMaskMin;
                    public float invertClippingMask;
                    public void setTexture(String name, GTexture texture) {
                        if ("_MainTex".equals(name)) mainTexture = texture;
                    }
                    public void setVector2(String name, GVector2 value%s) {
                        if ("clippingMaskScale".equals(name)) clippingMaskScale = value;
                    }
                    public void setFloat(String name, float value%s) {
                        if ("clippingMaskMin".equals(name)) clippingMaskMin = value;
                        if ("invertClippingMask".equals(name)) invertClippingMask = value;
                    }
                }
                """.formatted(unit, unit);
    }

    private static String hostSource() {
        return """
                package fixture;

                import com.jogamp.opengl.GL3;
                import com.live2d.graphics3d.GCamera;
                import com.live2d.graphics3d.component.AGRenderer;
                import com.live2d.graphics3d.component.GClipping;
                import com.live2d.graphics3d.component.GMeshContainer;
                import com.live2d.graphics3d.component.GMeshRenderer;
                import com.live2d.graphics3d.component.GTransform;
                import com.live2d.graphics3d.entity.GEntity;
                import com.live2d.graphics3d.material.GMaterial;
                import com.live2d.graphics3d.mesh.a;
                import com.live2d.graphics3d.texture.GRenderTexture;
                import java.util.ArrayList;
                import java.util.List;

                public final class Host {
                    public int viewportQueries;
                    public int isEnabledQueries;
                    public int scissorBoxQueries;
                    public int enableCalls;
                    public int disableCalls;
                    public int scissorCalls;
                    public int clearCalls;
                    public int clipWalks;
                    public int meshReads;
                    public int currentScissorX;
                    public int currentScissorY;
                    public int currentScissorWidth;
                    public int currentScissorHeight;
                    public int viewportX;
                    public int viewportY;
                    public int viewportWidth = 1920;
                    public int viewportHeight = 1080;
                    public boolean scissorEnabled;
                    private int hostScissorX;
                    private int hostScissorY;
                    private int hostScissorWidth;
                    private int hostScissorHeight;

                    public final com.live2d.graphics3d.rendering.e renderSystem =
                            new com.live2d.graphics3d.rendering.e();
                    public final GRenderTexture texture = new GRenderTexture(7, 1920, 1080);
                    public final GRenderTexture smallTexture = new GRenderTexture(8, 640, 360);
                    public final GRenderTexture tinyTexture = new GRenderTexture(9, 320, 180);
                    public final GCamera camera = new GCamera();
                    public final com.live2d.graphics3d.a context = new com.live2d.graphics3d.a();
                    public final List<GEntity> masks = new ArrayList<>();
                    public final AGRenderer[] renderers = new AGRenderer[3];
                    private final com.live2d.graphics3d.rendering.a[] leases;
                    private com.live2d.graphics3d.rendering.a lease;

                    public Host() {
                        final GL3 gl = new FixtureGl(this);
                        context.gl = gl;
                        context.camera = camera;
                        leases = new com.live2d.graphics3d.rendering.a[] {
                            new com.live2d.graphics3d.rendering.a(gl, texture),
                            new com.live2d.graphics3d.rendering.a(gl, smallTexture),
                            new com.live2d.graphics3d.rendering.a(gl, tinyTexture)
                        };
                        lease = leases[0];
                        for (int index = 0; index < 2; index++) {
                            final GEntity mask = new GEntity();
                            final GMeshRenderer renderer = new GMeshRenderer();
                            final GMeshContainer container = new GMeshContainer();
                            final a mesh = new a();
                            mesh.positions = new float[] {
                                -0.5f, -0.5f + index * 0.25f, 0.5f, -0.5f + index * 0.25f,
                                0.5f, 0.5f + index * 0.25f, -0.5f, 0.5f + index * 0.25f
                            };
                            container.mesh = mesh;
                            renderer.container = container;
                            renderer.entity = mask;
                            mask.renderer = renderer;
                            mask.transform = new GTransform();
                            masks.add(mask);
                        }
                        renderers[0] = clipped(masks);
                        renderers[1] = clipped(masks);
                        final List<GEntity> single = new ArrayList<>();
                        single.add(masks.get(0));
                        renderers[2] = clipped(single);
                    }

                    private AGRenderer clipped(final List<GEntity> maskSet) {
                        final AGRenderer renderer = new AGRenderer();
                        final GEntity entity = new GEntity();
                        final GClipping clipping = new GClipping();
                        clipping.masks = new ArrayList<>(maskSet);
                        entity.components.add(clipping);
                        renderer.entity = entity;
                        renderer.material = new GMaterial();
                        return renderer;
                    }

                    public Object renderSystem() { return renderSystem; }

                    public Object context() { return context; }

                    public Object renderer(int index) { return renderers[index]; }

                    public Object leaseField() { return renderSystem.leaseField(); }

                    public void bindLease(Object ignored) { renderSystem.leaseField(lease); }

                    public void selectAttachment(int index) { lease = leases[index]; }

                    public void setViewport(int x, int y, int width, int height) {
                        viewportX = x;
                        viewportY = y;
                        viewportWidth = width;
                        viewportHeight = height;
                    }

                    public float materialScaleX(int index) {
                        return renderers[index].material.clippingMaskScale.getX();
                    }

                    public float materialScaleY(int index) {
                        return renderers[index].material.clippingMaskScale.getY();
                    }

                    public float materialInvert(int index) {
                        return renderers[index].material.invertClippingMask;
                    }

                    public void dropMaskFrom(int index) {
                        for (final Object component : renderers[index].entity.components) {
                            ((GClipping) component).masks.remove(masks.get(1));
                        }
                    }

                    public void setRemove(int index, boolean removed) {
                        for (final Object component : renderers[index].entity.components) {
                            if (component instanceof GClipping clipping) {
                                clipping.remove = removed;
                            }
                        }
                    }

                    public void replaceClippingWithSingleMask(int index, int maskIndex) {
                        final GEntity entity = renderers[index].entity;
                        for (final Object component : entity.components) {
                            if (component instanceof GClipping oldClipping) {
                                oldClipping.remove = true;
                            }
                        }
                        entity.components.clear();
                        final GClipping replacement = new GClipping();
                        replacement.masks = new ArrayList<>();
                        replacement.masks.add(masks.get(maskIndex));
                        entity.components.add(replacement);
                    }

                    public Object newUnclippedRenderer() {
                        final AGRenderer renderer = new AGRenderer();
                        final GEntity entity = new GEntity();
                        renderer.entity = entity;
                        renderer.material = new GMaterial();
                        return renderer;
                    }

                    public void attachClippingWithSingleMask(Object rendererObj, int maskIndex) {
                        final AGRenderer renderer = (AGRenderer) rendererObj;
                        final GClipping clipping = new GClipping();
                        clipping.masks = new ArrayList<>();
                        clipping.masks.add(masks.get(maskIndex));
                        renderer.entity.components.add(clipping);
                    }

                    public void pan(float pixels) {
                        camera.worldToCamera.a()[12] = pixels * 2.0f / 1920.0f;
                    }

                    public int poolReleases() { return com.live2d.graphics3d.rendering.b.a.releases; }

                    public int clipWalks() { return Counters.clipWalks; }

                    public int clippedEntityCalls() { return Counters.clippedEntityCalls; }

                    public int validMaskReads() { return Counters.validMaskReads; }

                    public int meshReads() { return Counters.meshReads; }

                    public void hostScissor(int x, int y, int width, int height, boolean enabled) {
                        hostScissorX = x;
                        hostScissorY = y;
                        hostScissorWidth = width;
                        hostScissorHeight = height;
                        scissorEnabled = enabled;
                    }

                    public void glClear(int mask) { clearCalls++; }

                    int hostScissorX() { return hostScissorX; }

                    int hostScissorY() { return hostScissorY; }

                    int hostScissorWidth() { return hostScissorWidth; }

                    int hostScissorHeight() { return hostScissorHeight; }
                }
                """;
    }

    /** Host GL stand-in that counts the driver reads the bridges are allowed to make. */
    private static String glSource() {
        return """
                package fixture;

                import com.jogamp.opengl.GL3;

                final class FixtureGl implements GL3 {
                    private final Host host;
                    FixtureGl(Host host) { this.host = host; }
                    public void glGetIntegerv(int name, int[] values, int offset) {
                        if (name == 0x0BA2) {
                            host.viewportQueries++;
                            values[offset] = host.viewportX;
                            values[offset + 1] = host.viewportY;
                            values[offset + 2] = host.viewportWidth;
                            values[offset + 3] = host.viewportHeight;
                            return;
                        }
                        if (name == 0x0C10) {
                            host.scissorBoxQueries++;
                            values[offset] = host.hostScissorX();
                            values[offset + 1] = host.hostScissorY();
                            values[offset + 2] = host.hostScissorWidth();
                            values[offset + 3] = host.hostScissorHeight();
                        }
                    }
                    public boolean glIsEnabled(int name) { host.isEnabledQueries++; return host.scissorEnabled; }
                    public void glEnable(int name) { host.enableCalls++; host.scissorEnabled = true; }
                    public void glDisable(int name) { host.disableCalls++; host.scissorEnabled = false; }
                    public void glScissor(int x, int y, int width, int height) {
                        if (width < 0 || height < 0) {
                            throw new IllegalArgumentException("GL_INVALID_VALUE: " + width + "x" + height);
                        }
                        host.scissorCalls++;
                        host.currentScissorX = x;
                        host.currentScissorY = y;
                        host.currentScissorWidth = width;
                        host.currentScissorHeight = height;
                    }
                    public void glClear(int mask) { host.glClear(mask); }
                }
                """;
    }

    private void source(final List<String> files, final String name, final String content) throws Exception {
        final Path path = root.resolve(name);
        Files.createDirectories(path.getParent());
        Files.writeString(path, content);
        files.add(path.toString());
    }
}
