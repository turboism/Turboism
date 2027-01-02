package dev.turboism.adapter.cubism.optimization.warpdeform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditModelTopologyCache;
import dev.turboism.adapter.cubism.optimization.warpdeform.engine.EditOverlayElisionCoordinator;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.EditSubtreeHandles;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.HostLazyValue;
import dev.turboism.adapter.cubism.optimization.warpdeform.hostops.HostOps;
import dev.turboism.core.reflect.HostHandles;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Unit tests for pass-level {@code FrameGlobalState} short-circuit reuse, paired
 * {@code tryElideOverlay} / {@code recordUpdatedOverlay} handoff, and pre-indexed
 * {@code gDeformerGuids} lookups in {@link EditOverlayElisionCoordinator}.
 */
final class EditOverlayFrameStateReuseTest {

    @Test
    void activeSelectionDrawPassShortCircuitsCaptureFrameGlobalToOncePerPass() throws Throwable {
        final StubHost host = new StubHost(false);
        final EditOverlayElisionCoordinator coordinator = host.createCoordinator();
        final int deformerCount = 24;
        final List<StubWarpDeformer> deformers = host.createWarpDeformers(deformerCount, "UNRELATED_PARENT");

        // Pass 1: cold cache, every deformer misses tryElideOverlay and runs recordUpdatedOverlay.
        assertFalse(coordinator.tryElideSelectionDraw(host.viewHolder));
        host.resetCaptureCounters();

        for (final StubWarpDeformer deformer : deformers) {
            assertFalse(
                    coordinator.tryElideOverlay(
                            deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack),
                    "first pass must miss overlay cache");
            coordinator.recordUpdatedOverlay(deformer, false, true, host.rotModeAuto, host.actionPack);
        }

        assertEquals(1, host.getSelectorCalls.get(), "editModeMainGetSelector must be called once per pass");
        assertEquals(1, host.getSelectedObjectsCalls.get(), "selectorGetSelectedObjects must be called once per pass");
        assertEquals(1, host.getSelectedCalls.get(), "actionPackGetSelected must be called once per pass");
        assertEquals(1, host.getFCalls.get(), "actionPackGetF must be called once per pass");
        assertEquals(1, host.getGCalls.get(), "actionPackGetG must be called once per pass");

        coordinator.recordSelectionDraw(host.viewHolder);

        // Pass 2: unchanged global state inside a new selection-draw pass (model timestamp bumped so
        // selectionDraw itself runs natively, while deformer overlays are elided).
        host.modelLastUpdatedTime++;
        assertFalse(coordinator.tryElideSelectionDraw(host.viewHolder));
        host.resetCaptureCounters();

        for (final StubWarpDeformer deformer : deformers) {
            assertTrue(
                    coordinator.tryElideOverlay(
                            deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack),
                    "second pass with identical global/geometry state must elide");
        }

        assertEquals(1, host.getSelectorCalls.get(), "elision pass must capture frame global state only once");
        assertEquals(1, host.getSelectedObjectsCalls.get());
        assertEquals(1, host.getSelectedCalls.get());
        assertEquals(1, host.getFCalls.get());
        assertEquals(1, host.getGCalls.get());

        coordinator.recordSelectionDraw(host.viewHolder);

        // Pass 3: hovering changes after recordSelectionDraw -> pass ended, so fresh global state is captured.
        host.hovering = new Object();
        host.modelLastUpdatedTime++;
        assertFalse(coordinator.tryElideSelectionDraw(host.viewHolder));
        host.resetCaptureCounters();

        assertFalse(
                coordinator.tryElideOverlay(
                        deformers.get(0), host.sceneGraph, false, true, host.rotModeAuto, host.actionPack),
                "hover change between passes must invalidate prior overlay signature");
        assertEquals(1, host.getSelectorCalls.get());
        coordinator.recordSelectionDraw(host.viewHolder);
    }

    @Test
    void abortedSelectionDrawPassAndCrossThreadCallsNeverReuseStalePassState() throws Throwable {
        final StubHost host = new StubHost(false);
        final EditOverlayElisionCoordinator coordinator = host.createCoordinator();
        final StubWarpDeformer deformer =
                host.createWarpDeformers(1, "PARENT_A").get(0);

        // Warm up entry during pass 1, then simulate native updateSelectionDraw throwing before recordSelectionDraw.
        assertFalse(coordinator.tryElideSelectionDraw(host.viewHolder));
        assertFalse(
                coordinator.tryElideOverlay(deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack));
        coordinator.recordUpdatedOverlay(deformer, false, true, host.rotModeAuto, host.actionPack);

        // While pass 1 is still marked active on this thread, a different thread must NOT hit the pass fast path.
        host.resetCaptureCounters();
        final AtomicBoolean workerElided = new AtomicBoolean();
        final AtomicReference<Throwable> workerError = new AtomicReference<>();
        final Thread worker = new Thread(() -> {
            try {
                workerElided.set(coordinator.tryElideOverlay(
                        deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack));
            } catch (Throwable t) {
                workerError.set(t);
            }
        });
        worker.start();
        worker.join();
        assertEquals(null, workerError.get());
        assertTrue(workerElided.get());
        assertEquals(1, host.getSelectorCalls.get(), "other thread must bypass active pass fast path");

        // Mutate hovering without ever calling recordSelectionDraw (aborted pass), then enter next pass with null
        // viewHolder (early return path). Entry to tryElideSelectionDraw must unconditionally clear stale pass state.
        host.hovering = new Object();
        assertFalse(coordinator.tryElideSelectionDraw(null));

        host.resetCaptureCounters();
        assertFalse(
                coordinator.tryElideOverlay(deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack),
                "stale pass state must be cleared on tryElideSelectionDraw entry even on early return");
        assertEquals(1, host.getSelectorCalls.get(), "post-abort overlay call must re-capture global state");

        // Also verify clearCaches resets an active pass.
        assertFalse(coordinator.tryElideSelectionDraw(host.viewHolder));
        assertFalse(
                coordinator.tryElideOverlay(deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack));
        coordinator.clearCaches();
        host.resetCaptureCounters();
        assertFalse(
                coordinator.tryElideOverlay(deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack));
        assertEquals(1, host.getSelectorCalls.get(), "clearCaches must clear active pass state and memo");
    }

    @Test
    void outsideSelectionDrawPassPairsHandoffOnceAndDetectsEveryGlobalStateMutation() throws Throwable {
        final StubHost host = new StubHost(false);
        final EditOverlayElisionCoordinator coordinator = host.createCoordinator();
        final StubWarpDeformer deformer =
                host.createWarpDeformers(1, "PARENT_A").get(0);

        // Direct call without tryElideSelectionDraw: paired tryElideOverlay(false) + recordUpdatedOverlay captures
        // once.
        host.resetCaptureCounters();
        assertFalse(
                coordinator.tryElideOverlay(deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack));
        coordinator.recordUpdatedOverlay(deformer, false, true, host.rotModeAuto, host.actionPack);

        assertEquals(1, host.getSelectorCalls.get(), "paired tryElideOverlay + recordUpdatedOverlay must capture once");
        assertEquals(1, host.getSelectedObjectsCalls.get());
        assertEquals(1, host.getSelectedCalls.get());
        assertEquals(1, host.getFCalls.get());
        assertEquals(1, host.getGCalls.get());

        // Same state outside pass: re-validates full state and elides.
        host.resetCaptureCounters();
        assertTrue(
                coordinator.tryElideOverlay(deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack));
        assertEquals(1, host.getSelectorCalls.get(), "outside pass must still validate fresh global state");

        // 1) Mutate hovering -> must immediately miss elision and generate new globalSig.
        host.hovering = new Object();
        assertFalse(
                coordinator.tryElideOverlay(deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack),
                "hovering change must invalidate globalSig outside pass");
        coordinator.recordUpdatedOverlay(deformer, false, true, host.rotModeAuto, host.actionPack);
        assertTrue(
                coordinator.tryElideOverlay(deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack));

        // 2) Mutate selectedObjects -> must immediately miss elision.
        host.selectedObjects = List.of(new Object());
        assertFalse(
                coordinator.tryElideOverlay(deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack),
                "selectedObjects change must invalidate globalSig outside pass");
        coordinator.recordUpdatedOverlay(deformer, false, true, host.rotModeAuto, host.actionPack);
        assertTrue(
                coordinator.tryElideOverlay(deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack));

        // 3) Mutate cameraScale -> must immediately miss elision.
        host.cameraScale = 2.5f;
        assertFalse(
                coordinator.tryElideOverlay(deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack),
                "cameraScale change must invalidate globalSig outside pass");
        coordinator.recordUpdatedOverlay(deformer, false, true, host.rotModeAuto, host.actionPack);
        assertTrue(
                coordinator.tryElideOverlay(deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack));

        // 4) Mutate showChildUnderWarp -> must immediately miss elision.
        host.showChildUnderWarp = true;
        assertFalse(
                coordinator.tryElideOverlay(deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack),
                "showChildUnderWarp change must invalidate globalSig outside pass");
        coordinator.recordUpdatedOverlay(deformer, false, true, host.rotModeAuto, host.actionPack);
        assertTrue(
                coordinator.tryElideOverlay(deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack));

        // Mismatched recordUpdatedOverlay arguments must not consume stashed frame from a different call.
        host.hovering = new Object();
        host.resetCaptureCounters();
        assertFalse(
                coordinator.tryElideOverlay(deformer, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack));
        coordinator.recordUpdatedOverlay(deformer, true, true, host.rotModeAuto, host.actionPack);
        assertEquals(
                2,
                host.getSelectorCalls.get(),
                "mismatched recordUpdatedOverlay inputs must fall back to captureFrameGlobal");
    }

    @Test
    void preIndexedGDeformerGuidsAvoidsQuadraticGetGuidCallsInModernOverlayPath() throws Throwable {
        final StubHost host = new StubHost(false);
        final EditOverlayElisionCoordinator coordinator = host.createCoordinator();

        final int gCount = 40;
        final List<StubWarpDeformer> gParents = new ArrayList<>();
        for (int i = 0; i < gCount; i++) {
            gParents.add(new StubWarpDeformer("G_PARENT_" + i, "ROOT"));
        }
        final List<Object> gList = new ArrayList<>(gParents);
        gList.add(null);
        gList.add(new StubWarpDeformer(null, "ROOT"));
        host.gDeformers = gList;

        final int childCount = 30;
        final List<StubWarpDeformer> children = new ArrayList<>();
        for (int i = 0; i < childCount; i++) {
            final String targetGuid = (i % 3 == 0) ? "G_PARENT_" + (i % gCount) : "OTHER_PARENT_" + i;
            children.add(new StubWarpDeformer("CHILD_" + i, targetGuid));
        }

        // Pass 1: warm up all children entries with the same gList.
        assertFalse(coordinator.tryElideSelectionDraw(host.viewHolder));
        for (final StubWarpDeformer child : children) {
            assertFalse(coordinator.tryElideOverlay(
                    child, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack));
            coordinator.recordUpdatedOverlay(child, false, true, host.rotModeAuto, host.actionPack);
        }
        coordinator.recordSelectionDraw(host.viewHolder);

        // Pass 2: rebuild FrameGlobalState with a new actionSig (hover change would miss entry.lastGlobalSig, so keep
        // globalSig matching by clearing cachedGlobalValid via coordinator? Instead, just verify pass 2 elides
        // unaffected children and rejects affected children without calling deformerGetGuid on gParents again!).
        // First verify on a fresh coordinator where gList is built during pass 2:
        host.resetGuidCounters();
        host.modelLastUpdatedTime++;
        assertFalse(coordinator.tryElideSelectionDraw(host.viewHolder));
        int elidedCount = 0;
        int affectedCount = 0;
        for (int i = 0; i < childCount; i++) {
            final StubWarpDeformer child = children.get(i);
            final boolean elided =
                    coordinator.tryElideOverlay(child, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack);
            if (i % 3 == 0) {
                assertFalse(elided, "child targeting a G parent deformer must not be elided");
                affectedCount++;
            } else {
                assertTrue(elided, "unaffected child deformer must be elided");
                elidedCount++;
            }
        }
        coordinator.recordSelectionDraw(host.viewHolder);

        assertEquals(10, affectedCount);
        assertEquals(20, elidedCount);
        for (final StubWarpDeformer parent : gParents) {
            assertEquals(
                    0,
                    parent.getGuidCalls.get(),
                    "cached actionSig must not invoke deformerGetGuid on gRaw elements inside deformer loop");
        }

        // Now force actionSig rebuild (new gList with different parent order) on a fresh pass and verify each gParent
        // has deformerGetGuid invoked at most once (O(|G|)), never O(D * |G|).
        final List<StubWarpDeformer> reversedG = new ArrayList<>(gParents);
        Collections.reverse(reversedG);
        host.gDeformers = new ArrayList<>(reversedG);
        // Warm entries with reversedG first by recording them, then check a fresh coordinator build count.
        final EditOverlayElisionCoordinator freshCoordinator = host.createCoordinator();
        host.resetGuidCounters();

        assertFalse(freshCoordinator.tryElideSelectionDraw(host.viewHolder));
        for (final StubWarpDeformer child : children) {
            freshCoordinator.tryElideOverlay(child, host.sceneGraph, false, true, host.rotModeAuto, host.actionPack);
            freshCoordinator.recordUpdatedOverlay(child, false, true, host.rotModeAuto, host.actionPack);
        }
        freshCoordinator.recordSelectionDraw(host.viewHolder);

        for (final StubWarpDeformer parent : gParents) {
            assertEquals(
                    1,
                    parent.getGuidCalls.get(),
                    "deformerGetGuid must be called exactly once per gRaw element when building FrameGlobalState");
        }
    }

    @Test
    void preIndexedGDeformerGuidsAvoidsQuadraticGetGuidCallsInLegacyOverlayLoop() throws Throwable {
        final StubHost host = new StubHost(true);
        final EditOverlayElisionCoordinator coordinator = host.createCoordinator();

        final int gCount = 40;
        final List<StubWarpDeformer> gParents = new ArrayList<>();
        for (int i = 0; i < gCount; i++) {
            gParents.add(new StubWarpDeformer("G_PARENT_" + i, "ROOT"));
        }
        host.gDeformers = new ArrayList<>(gParents);

        final int childCount = 30;
        final List<StubWarpDeformer> children = new ArrayList<>();
        for (int i = 0; i < childCount; i++) {
            final String targetGuid = (i % 5 == 0) ? "G_PARENT_" + (i % gCount) : "UNRELATED_" + i;
            children.add(new StubWarpDeformer("CHILD_" + i, targetGuid));
        }
        host.deformers = new ArrayList<>(children);

        // Record baseline legacy overlay loop.
        host.resetGuidCounters();
        coordinator.recordLegacyOverlayLoop(host.jView);
        for (final StubWarpDeformer parent : gParents) {
            assertEquals(
                    1,
                    parent.getGuidCalls.get(),
                    "recordLegacyOverlayLoop must call deformerGetGuid once per gRaw element");
        }

        // Run tryElideLegacyOverlayLoop with D visible deformers and G parent deformers.
        host.resetGuidCounters();
        host.warpDrawUpdateCalls.set(0);
        assertTrue(coordinator.tryElideLegacyOverlayLoop(host.jView));

        // 6 of 30 children (i = 0, 5, 10, 15, 20, 25) target a G parent and must invoke warpDrawUpdate;
        // the other 24 must be elided.
        assertEquals(6, host.warpDrawUpdateCalls.get(), "only G-affected children should update draw in legacy loop");
        assertEquals(24L, coordinator.overlayElisions.sum(), "unaffected children should be elided in legacy loop");
        for (final StubWarpDeformer parent : gParents) {
            assertEquals(
                    0,
                    parent.getGuidCalls.get(),
                    "tryElideLegacyOverlayLoop must use O(1) gDeformerGuids lookup instead of scanning gRaw");
        }
    }

    private static final class StubHost {
        final boolean legacyOverlayModel;
        final Object viewHolder = new Object();
        final Object jView = new Object();
        final Object modelingView = new Object();
        final Object completePack = new Object();
        final Object model = new Object();
        final Object paramSet = new Object();
        final Object developSetting = new Object();
        final Object appearanceSetting = new Object();
        final Object canvasSetting = new Object();
        final Object deformerSetting = new Object();
        final Object rotSetting = new Object();
        final Object devSetting = new Object();
        final Object appSetting = new Object();
        final Object warpO = new Object();
        final Object cameraManager = new Object();
        final StubSceneGraph sceneGraph = new StubSceneGraph();
        final Object editMode = new Object();
        final Object selector = new Object();
        final Object actionPack = new Object();
        final Object rotModeAuto = new Object();
        final Object rotModeBone = new Object();

        long modelLastUpdatedTime = 1L;
        int paramSetVersion = 1;
        Object hovering = null;
        List<Object> selectedObjects = List.of();
        Set<Object> selectedGuids = new HashSet<>();
        List<Object> rSelected = List.of();
        List<Object> fDeformers = List.of();
        List<Object> gDeformers = List.of();
        List<Object> deformers = List.of();
        boolean hideSelected = false;
        boolean isDeformerVisible = true;
        boolean showChildUnderWarp = false;
        boolean ctrlChildMode = true;
        float cameraScale = 1.0f;

        final AtomicInteger getSelectorCalls = new AtomicInteger();
        final AtomicInteger getSelectedObjectsCalls = new AtomicInteger();
        final AtomicInteger getSelectedCalls = new AtomicInteger();
        final AtomicInteger getFCalls = new AtomicInteger();
        final AtomicInteger getGCalls = new AtomicInteger();
        final AtomicInteger warpDrawUpdateCalls = new AtomicInteger();

        StubHost(final boolean legacyOverlayModel) {
            this.legacyOverlayModel = legacyOverlayModel;
        }

        void resetCaptureCounters() {
            getSelectorCalls.set(0);
            getSelectedObjectsCalls.set(0);
            getSelectedCalls.set(0);
            getFCalls.set(0);
            getGCalls.set(0);
        }

        void resetGuidCounters() {
            for (final Object g : gDeformers) {
                if (g instanceof StubWarpDeformer wd) {
                    wd.getGuidCalls.set(0);
                }
            }
        }

        List<StubWarpDeformer> createWarpDeformers(final int count, final String targetGuid) {
            final List<StubWarpDeformer> list = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                list.add(new StubWarpDeformer("DEF_" + i, targetGuid));
            }
            return list;
        }

        EditOverlayElisionCoordinator createCoordinator() throws Throwable {
            final EditSubtreeHandles handles = allocateHandles();
            final EditModelTopologyCache topologyCache = allocateTopologyCache();
            return new EditOverlayElisionCoordinator(handles, () -> topologyCache, () -> {});
        }

        private EditModelTopologyCache allocateTopologyCache() throws Exception {
            final Class<?> unsafeCls = Class.forName("sun.misc.Unsafe");
            final Field theUnsafe = unsafeCls.getDeclaredField("theUnsafe");
            theUnsafe.setAccessible(true);
            final Object unsafe = theUnsafe.get(null);
            final EditModelTopologyCache cache = (EditModelTopologyCache)
                    unsafeCls.getMethod("allocateInstance", Class.class).invoke(unsafe, EditModelTopologyCache.class);
            setField(cache, "viewContextRef", new java.lang.ref.WeakReference<>(modelingView));
            setField(
                    cache,
                    "deformerEpochs",
                    new dev.turboism.adapter.cubism.optimization.WeakIdentityMap<Object, Long>());
            return cache;
        }

        private EditSubtreeHandles allocateHandles() throws Throwable {
            final Class<?> unsafeCls = Class.forName("sun.misc.Unsafe");
            final Field theUnsafe = unsafeCls.getDeclaredField("theUnsafe");
            theUnsafe.setAccessible(true);
            final Object unsafe = theUnsafe.get(null);
            final EditSubtreeHandles h = (EditSubtreeHandles)
                    unsafeCls.getMethod("allocateInstance", Class.class).invoke(unsafe, EditSubtreeHandles.class);

            final MethodHandles.Lookup lookup = MethodHandles.lookup();
            final MethodType objUnary = MethodType.methodType(Object.class, Object.class);
            final MethodType boolUnary = MethodType.methodType(boolean.class, Object.class);
            final MethodType intUnary = MethodType.methodType(int.class, Object.class);
            final MethodType floatUnary = MethodType.methodType(float.class, Object.class);

            setField(h, "modelingViewClass", modelingView.getClass());
            setField(h, "editModeMainClass", editMode.getClass());
            setField(h, "actionPackClass", actionPack.getClass());
            setField(h, "warpDeformerClass", StubWarpDeformer.class);
            setField(h, "rotDeformerClass", StubRotDeformer.class);
            setField(h, "warpDrawClass", StubWarpDraw.class);
            setField(h, "rotDrawNormalClass", StubRotDrawNormal.class);
            setField(h, "rotDrawBoneClass", StubRotDrawBone.class);
            setField(h, "legacyOverlayModel", legacyOverlayModel);

            setField(h, "getAppSetting", MethodHandles.constant(Object.class, appSetting));
            final HostLazyValue resolvedWarpO = HostLazyValue.missing();
            setField(resolvedWarpO, "value", warpO);
            setField(resolvedWarpO, "resolved", true);
            setField(h, "warpOInstance", resolvedWarpO);
            setField(h, "utilBInstance", HostLazyValue.missing());
            setField(h, "rotModeBoneField", HostHandles.field(StubRotModeFields.class, "BONE"));
            setField(h, "rotModeAutoField", HostHandles.field(StubRotModeFields.class, "AUTO"));
            StubRotModeFields.BONE = rotModeBone;
            StubRotModeFields.AUTO = rotModeAuto;

            setField(h, "overlayViewGetModelingView", bindUnary(lookup, "getModelingView", objUnary));
            setField(h, "overlayViewGetCompletePack", bindUnary(lookup, "getCompletePack", objUnary));
            setField(h, "overlayViewGetModel", bindUnary(lookup, "getModel", objUnary));
            setField(h, "jViewGetModelingView", bindUnary(lookup, "getModelingView", objUnary));
            setField(h, "completePackGetCurrentViewContext", bindUnary(lookup, "getModelingView", objUnary));
            setField(h, "modelingViewGetDevelopSetting", bindUnary(lookup, "getDevelopSetting", objUnary));
            setField(h, "developSettingGetC", bindUnary(lookup, "returnTrue", boolUnary));
            setField(h, "modelingViewGetAppearanceSetting", bindUnary(lookup, "getAppearanceSetting", objUnary));
            setField(h, "appearanceSettingGetA", bindUnary(lookup, "returnTrue", boolUnary));
            setField(h, "modelingViewGetLastActionPack", bindUnary(lookup, "getActionPack", objUnary));
            setField(h, "modelingViewGetSceneGraph", bindUnary(lookup, "getSceneGraph", objUnary));
            setField(h, "modelingViewIsDrawableLocked", bindUnary(lookup, "returnFalse", boolUnary));
            setField(h, "modelingViewIsDrawableEditable", bindUnary(lookup, "returnTrue", boolUnary));
            setField(h, "modelingViewIsDeformerVisible", bindUnary(lookup, "isDeformerVisible", boolUnary));
            setField(h, "modelingViewIsBoundingBoxVisible", bindUnary(lookup, "returnFalse", boolUnary));
            setField(h, "modelingViewIsGridVisible", bindUnary(lookup, "returnFalse", boolUnary));
            setField(h, "modelingViewIsControllerVisible", bindUnary(lookup, "returnFalse", boolUnary));
            setField(h, "modelingViewGetCameraManager", bindUnary(lookup, "getCameraManager", objUnary));
            setField(h, "cameraGetScale", bindUnary(lookup, "getCameraScale", floatUnary));
            setField(h, "viewGetEditMode", bindUnary(lookup, "getEditMode", objUnary));

            setField(h, "appSettingGetCanvas", bindUnary(lookup, "getCanvasSetting", objUnary));
            setField(h, "canvasSettingGetHideSelected", bindUnary(lookup, "isHideSelected", boolUnary));
            setField(h, "appSettingGetDeformer", bindUnary(lookup, "getDeformerSetting", objUnary));
            setField(h, "deformerSettingGetRotDeformer", bindUnary(lookup, "getRotSetting", objUnary));
            setField(h, "rotSettingGetMode", bindUnary(lookup, "getRotMode", objUnary));
            setField(h, "appSettingGetDev", bindUnary(lookup, "getDevSetting", objUnary));
            setField(h, "devSettingGetShowChildUnderWarp", bindUnary(lookup, "isShowChildUnderWarp", boolUnary));
            setField(h, "warpOIsCtrlChildMode", bindUnary(lookup, "isCtrlChildMode", boolUnary));

            setField(h, "actionPackGetEditMode", bindUnary(lookup, "getEditMode", objUnary));
            setField(h, "editModeMainGetSelector", bindUnary(lookup, "getSelector", objUnary));
            setField(h, "selectorGetHoveringObject", bindUnary(lookup, "getHovering", objUnary));
            setField(h, "selectorGetSelectedCount", bindUnary(lookup, "getSelectedCount", intUnary));
            setField(h, "selectorGetSelectedObjects", bindUnary(lookup, "getSelectedObjects", objUnary));
            setField(
                    h,
                    "selectorIsSelected",
                    lookup.bind(
                            this, "isGuidSelected", MethodType.methodType(boolean.class, Object.class, Object.class)));
            setField(h, "actionPackGetSelected", bindUnary(lookup, "getRSelected", objUnary));
            setField(h, "actionPackGetS", bindUnary(lookup, "getRSelected", objUnary));
            setField(h, "actionPackGetF", bindUnary(lookup, "getFDeformers", objUnary));
            setField(h, "actionPackGetG", bindUnary(lookup, "getGDeformers", objUnary));
            setField(h, "actionPackGetDeformers", bindUnary(lookup, "getDeformers", objUnary));
            setField(h, "actionPackGetL", bindUnary(lookup, "returnFalse", boolUnary));
            setField(h, "actionPackGetM", bindUnary(lookup, "returnFalse", boolUnary));

            setField(h, "deformerGetGuid", bindUnary(lookup, "getDeformerGuid", objUnary));
            setField(h, "deformerGetTargetGuid", bindUnary(lookup, "getDeformerTargetGuid", objUnary));
            setField(h, "deformerGetSource", bindUnary(lookup, "getDeformerSource", objUnary));
            setField(h, "deformerGetDirtyDeformedForm", bindUnary(lookup, "returnFalse", boolUnary));
            setField(h, "deformerGetCalculatedForm", bindUnary(lookup, "getDeformerForm", objUnary));
            setField(h, "deformerGetDeformedForm", bindUnary(lookup, "getDeformerForm", objUnary));
            setField(h, "deformerGetInterpolatedForm", bindUnary(lookup, "getDeformerForm", objUnary));
            setField(h, "deformerGetChildren", bindUnary(lookup, "getDeformerChildren", objUnary));
            setField(h, "sourceIsVisibleHierarchy", bindUnary(lookup, "returnTrue", boolUnary));
            setField(h, "sourceGetUpdateVersion", bindUnary(lookup, "returnOne", intUnary));
            setField(h, "formGetEditVersion", bindUnary(lookup, "returnOne", intUnary));
            setField(
                    h,
                    "warpFormGetPositions",
                    lookup.bind(this, "getWarpPositions", MethodType.methodType(float[].class, Object.class)));

            setField(h, "entityGetParent", bindUnary(lookup, "getEntityParent", objUnary));
            setField(h, "entityGetEnabled", bindUnary(lookup, "getEntityEnabled", boolUnary));
            setField(
                    h,
                    "entitySetEnabled",
                    lookup.bind(
                            this, "setEntityEnabled", MethodType.methodType(void.class, Object.class, boolean.class)));
            setField(
                    h,
                    "sceneGraphSetVolatile",
                    lookup.bind(
                            this,
                            "sceneGraphSetVolatile",
                            MethodType.methodType(void.class, Object.class, Object.class)));
            setField(h, "sceneGraphWillRenderField", HostHandles.field(StubSceneGraph.class, "willRender"));
            setField(
                    h,
                    "warpDrawUpdate",
                    lookup.bind(
                            this,
                            "warpDrawUpdate",
                            MethodType.methodType(void.class, Object.class, Object.class, boolean.class)));

            final HostOps hostOps = (HostOps) Proxy.newProxyInstance(
                    HostOps.class.getClassLoader(),
                    new Class<?>[] {HostOps.class},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "modelGetParameterSet" -> paramSet;
                        case "modelGetLastUpdatedTime" -> modelLastUpdatedTime;
                        case "paramSetGetUpdateVersion" -> paramSetVersion;
                        default -> null;
                    });
            setField(h, "acc", hostOps);

            return h;
        }

        private MethodHandle bindUnary(final MethodHandles.Lookup lookup, final String name, final MethodType type)
                throws ReflectiveOperationException {
            return lookup.bind(this, name, type);
        }

        Object getModelingView(final Object ignored) {
            return modelingView;
        }

        Object getCompletePack(final Object ignored) {
            return completePack;
        }

        Object getModel(final Object ignored) {
            return model;
        }

        Object getDevelopSetting(final Object ignored) {
            return developSetting;
        }

        Object getAppearanceSetting(final Object ignored) {
            return appearanceSetting;
        }

        Object getActionPack(final Object ignored) {
            return actionPack;
        }

        Object getSceneGraph(final Object ignored) {
            return sceneGraph;
        }

        Object getCameraManager(final Object ignored) {
            return cameraManager;
        }

        float getCameraScale(final Object ignored) {
            return cameraScale;
        }

        Object getCanvasSetting(final Object ignored) {
            return canvasSetting;
        }

        boolean isHideSelected(final Object ignored) {
            return hideSelected;
        }

        boolean isDeformerVisible(final Object ignored) {
            return isDeformerVisible;
        }

        Object getDeformerSetting(final Object ignored) {
            return deformerSetting;
        }

        Object getRotSetting(final Object ignored) {
            return rotSetting;
        }

        Object getRotMode(final Object ignored) {
            return rotModeAuto;
        }

        Object getDevSetting(final Object ignored) {
            return devSetting;
        }

        boolean isShowChildUnderWarp(final Object ignored) {
            return showChildUnderWarp;
        }

        boolean isCtrlChildMode(final Object ignored) {
            return ctrlChildMode;
        }

        Object getEditMode(final Object ignored) {
            return editMode;
        }

        Object getSelector(final Object ignored) {
            getSelectorCalls.incrementAndGet();
            return selector;
        }

        Object getHovering(final Object ignored) {
            return hovering;
        }

        int getSelectedCount(final Object ignored) {
            return selectedObjects.size();
        }

        Object getSelectedObjects(final Object ignored) {
            getSelectedObjectsCalls.incrementAndGet();
            return selectedObjects;
        }

        boolean isGuidSelected(final Object sel, final Object guid) {
            return selectedGuids.contains(guid);
        }

        Object getRSelected(final Object ignored) {
            getSelectedCalls.incrementAndGet();
            return rSelected;
        }

        Object getFDeformers(final Object ignored) {
            getFCalls.incrementAndGet();
            return fDeformers;
        }

        Object getGDeformers(final Object ignored) {
            getGCalls.incrementAndGet();
            return gDeformers;
        }

        Object getDeformers(final Object ignored) {
            return deformers;
        }

        Object getDeformerGuid(final Object deformer) {
            final StubWarpDeformer wd = (StubWarpDeformer) deformer;
            wd.getGuidCalls.incrementAndGet();
            return wd.guid;
        }

        Object getDeformerTargetGuid(final Object deformer) {
            return ((StubWarpDeformer) deformer).targetGuid;
        }

        Object getDeformerSource(final Object deformer) {
            return ((StubWarpDeformer) deformer).source;
        }

        Object getDeformerForm(final Object deformer) {
            return ((StubWarpDeformer) deformer).form;
        }

        Object getDeformerChildren(final Object deformer) {
            return ((StubWarpDeformer) deformer).children;
        }

        float[] getWarpPositions(final Object form) {
            return ((StubWarpForm) form).positions;
        }

        Object getEntityParent(final Object entity) {
            return ((StubWarpDraw) entity).parent;
        }

        boolean getEntityEnabled(final Object entity) {
            if (entity instanceof StubWarpDeformer wd) {
                return wd.enabled;
            }
            return ((StubWarpDraw) entity).enabled;
        }

        void setEntityEnabled(final Object entity, final boolean enabled) {
            if (entity instanceof StubWarpDeformer wd) {
                wd.enabled = enabled;
            } else {
                ((StubWarpDraw) entity).enabled = enabled;
            }
        }

        void sceneGraphSetVolatile(final Object sg, final Object entity) {
            ((StubSceneGraph) sg).willRender.add(entity);
        }

        void warpDrawUpdate(final Object draw, final Object pack, final boolean selected) {
            warpDrawUpdateCalls.incrementAndGet();
        }

        boolean returnTrue(final Object ignored) {
            return true;
        }

        boolean returnFalse(final Object ignored) {
            return false;
        }

        int returnOne(final Object ignored) {
            return 1;
        }

        private static void setField(final Object target, final String name, final Object value) throws Exception {
            final Field field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        }
    }

    private static final class StubRotModeFields {
        static Object BONE;
        static Object AUTO;
    }

    private static final class StubSceneGraph {
        final List<Object> willRender = new ArrayList<>();
    }

    private static final class StubWarpForm {
        final float[] positions = {0.0f, 0.0f, 1.0f, 1.0f};
    }

    private static final class StubWarpDraw {
        final Object parent;
        boolean enabled = true;

        StubWarpDraw(final Object parent) {
            this.parent = parent;
        }
    }

    private static final class StubWarpDeformer {
        final Object guid;
        final Object targetGuid;
        final Object source = new Object();
        final StubWarpForm form = new StubWarpForm();
        final StubWarpDraw draw;
        final List<Object> children;
        final AtomicInteger getGuidCalls = new AtomicInteger();
        boolean enabled = true;

        StubWarpDeformer(final Object guid, final Object targetGuid) {
            this.guid = guid;
            this.targetGuid = targetGuid;
            this.draw = new StubWarpDraw(this);
            this.children = List.of(draw);
        }
    }

    private static final class StubRotDeformer {}

    private static final class StubRotDrawNormal {}

    private static final class StubRotDrawBone {}
}
