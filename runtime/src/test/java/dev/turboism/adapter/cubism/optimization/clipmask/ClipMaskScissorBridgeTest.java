package dev.turboism.adapter.cubism.optimization.clipmask;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.objectweb.asm.Opcodes.*;

import java.lang.ref.WeakReference;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;

/** Slot lifecycle and default preference for the scissor bridge on a synthetic reviewed layout. */
final class ClipMaskScissorBridgeTest {

    private static final class Loader extends ClassLoader {
        Loader() {
            super(ClipMaskScissorBridgeTest.class.getClassLoader());
        }

        Class<?> define(final String name, final byte[] bytes) {
            return defineClass(name.replace('/', '.'), bytes, 0, bytes.length);
        }
    }

    @AfterEach
    void clearPreference() {
        System.clearProperty(ClipMaskScissorBridge.ENABLE_PROPERTY);
        ClipMaskScissorBridge.setConfiguredDefault(true);
    }

    @Test
    void installOccupiesAndCloseClearsAllSlots() throws Exception {
        final Loader loader = syntheticHost();
        final ClipMaskScissorBridge bridge = new ClipMaskScissorBridge(loader, "5.3.04");
        assertTrue(ClipMaskScissorBridge.enabledByPreference());
        bridge.install();

        final Properties properties = System.getProperties();
        assertTrue(properties.get(ClipMaskScissorBridge.CLEAR_PROPERTY) instanceof Function);
        assertTrue(properties.get(ClipMaskScissorBridge.STATS_PROPERTY) instanceof Supplier);
        assertThrows(IllegalStateException.class, bridge::install);

        final Map<String, Long> stats = bridge.snapshot();
        assertTrue(stats.get("active") == 1L);
        assertTrue(stats.get("enabled") == 1L);
        assertTrue(stats.get("clearPasses") == 0L);

        bridge.close();
        assertNull(properties.get(ClipMaskScissorBridge.CLEAR_PROPERTY));
        assertNull(properties.get(ClipMaskScissorBridge.STATS_PROPERTY));
        assertFalse(bridge.snapshot().get("active") == 1L);
    }

    @Test
    void explicitPreferenceCanDisableWithoutRemovingTheHook() throws Exception {
        final Loader loader = syntheticHost();
        final ClipMaskScissorBridge bridge = new ClipMaskScissorBridge(loader, "5.3.04");
        System.setProperty(ClipMaskScissorBridge.ENABLE_PROPERTY, "false");
        bridge.install();
        assertTrue(bridge.snapshot().get("enabled") == 0L);
        bridge.close();
    }

    @Test
    @SuppressWarnings("unchecked")
    void eventDrivenConfigRefreshUpdatesLiveBridgesWithoutPollingOnFrameBoundary() throws Exception {
        final Loader loader = syntheticHost();
        final ClipMaskScissorBridge bridge = new ClipMaskScissorBridge(loader, "5.3.04");
        bridge.install();
        try {
            final Function<Object, Consumer<Boolean>> clearSlot = (Function<Object, Consumer<Boolean>>)
                    System.getProperties().get(ClipMaskScissorBridge.CLEAR_PROPERTY);
            final Object gl = newSyntheticGl(loader, 1000, 1000);
            final Object texture = newSyntheticTexture(loader, 1000, 1000, 7);
            final SyntheticScene scene = newSyntheticScene(loader, gl, texture);

            assertEquals(1L, bridge.snapshot().get("enabled"));

            // setConfiguredDefault(false) updates active bridges immediately.
            ClipMaskScissorBridge.setConfiguredDefault(false);
            assertEquals(0L, bridge.snapshot().get("enabled"));
            bridge.beganPass(scene.renderSystem(), scene.clippedRenderer());
            assertNull(clearSlot.apply(scene.context()), "disabled bridge must skip scissor clear immediately");
            bridge.endedPass();

            // setConfiguredDefault(true) re-enables active bridges immediately.
            ClipMaskScissorBridge.setConfiguredDefault(true);
            assertEquals(1L, bridge.snapshot().get("enabled"));
            bridge.beganPass(scene.renderSystem(), scene.clippedRenderer());
            final Consumer<Boolean> enabledRestore = clearSlot.apply(scene.context());
            assertNotNull(enabledRestore, "re-enabled bridge must resume scissor clear immediately");
            enabledRestore.accept(Boolean.TRUE);
            bridge.endedPass();

            // Mutating ENABLE_PROPERTY without refreshEnabled() is NOT polled by endedFrame().
            System.setProperty(ClipMaskScissorBridge.ENABLE_PROPERTY, "false");
            bridge.endedFrame();
            assertEquals(
                    1L,
                    bridge.snapshot().get("enabled"),
                    "endedFrame() must not poll System.getProperty(ENABLE_PROPERTY)");

            // Calling refreshEnabled() propagates the property override immediately to live bridges.
            assertFalse(ClipMaskScissorBridge.refreshEnabled());
            assertEquals(0L, bridge.snapshot().get("enabled"));
            bridge.beganPass(scene.renderSystem(), scene.clippedRenderer());
            assertNull(clearSlot.apply(scene.context()), "refreshEnabled() must disable live bridge");
            bridge.endedPass();

            // Clearing ENABLE_PROPERTY and refreshing restores enabled state.
            System.clearProperty(ClipMaskScissorBridge.ENABLE_PROPERTY);
            assertTrue(ClipMaskScissorBridge.refreshEnabled());
            assertEquals(1L, bridge.snapshot().get("enabled"));
        } finally {
            bridge.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void abortPendingRestoresScissorStateOnCloseAndFailedClear() throws Exception {
        final Loader loader = syntheticHost();
        final ClipMaskScissorBridge bridge = new ClipMaskScissorBridge(loader, "5.3.04");
        bridge.install();
        try {
            final AtomicBoolean scissorEnabled = new AtomicBoolean(true);
            final int[] scissorBox = {12, 34, 200, 150};
            final AtomicInteger enableCalls = new AtomicInteger();
            final AtomicInteger disableCalls = new AtomicInteger();
            final AtomicInteger scissorCalls = new AtomicInteger();

            final Object gl = Proxy.newProxyInstance(
                    loader, new Class<?>[] {loader.loadClass("com.jogamp.opengl.GL")}, (proxy, method, args) -> {
                        switch (method.getName()) {
                            case "glGetIntegerv" -> {
                                final int pname = (int) args[0];
                                final int[] out = (int[]) args[1];
                                final int offset = (int) args[2];
                                if (pname == 0x0BA2) {
                                    out[offset] = 0;
                                    out[offset + 1] = 0;
                                    out[offset + 2] = 1000;
                                    out[offset + 3] = 1000;
                                } else if (pname == 0x0C10) {
                                    System.arraycopy(scissorBox, 0, out, offset, 4);
                                }
                                return null;
                            }
                            case "glIsEnabled" -> {
                                return scissorEnabled.get();
                            }
                            case "glEnable" -> {
                                enableCalls.incrementAndGet();
                                scissorEnabled.set(true);
                                return null;
                            }
                            case "glDisable" -> {
                                disableCalls.incrementAndGet();
                                scissorEnabled.set(false);
                                return null;
                            }
                            case "glScissor" -> {
                                scissorCalls.incrementAndGet();
                                scissorBox[0] = (int) args[0];
                                scissorBox[1] = (int) args[1];
                                scissorBox[2] = (int) args[2];
                                scissorBox[3] = (int) args[3];
                                return null;
                            }
                            default -> throw new UnsupportedOperationException(method.getName());
                        }
                    });

            final Object texture = Proxy.newProxyInstance(
                    loader,
                    new Class<?>[] {loader.loadClass("com.live2d.graphics3d.texture.GRenderTexture")},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getWidth", "getHeight" -> 1000;
                        case "getGlTextureName" -> 7;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            final Object lease = Proxy.newProxyInstance(
                    loader,
                    new Class<?>[] {loader.loadClass("com.live2d.graphics3d.rendering.a")},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "a" -> gl;
                        case "b" -> texture;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });

            final Class<?> renderSystemClass = loader.loadClass("com.live2d.graphics3d.rendering.e");
            final Object renderSystem = renderSystemClass.getConstructor().newInstance();
            renderSystemClass.getField("f").set(renderSystem, lease);

            final float[] identity = {
                1, 0, 0, 0,
                0, 1, 0, 0,
                0, 0, 1, 0,
                0, 0, 0, 1
            };
            final Object matrix = Proxy.newProxyInstance(
                    loader,
                    new Class<?>[] {loader.loadClass("com.live2d.graphics3d.type.GMatrix44")},
                    (proxy, method, args) -> identity);
            final Object camera = Proxy.newProxyInstance(
                    loader,
                    new Class<?>[] {loader.loadClass("com.live2d.graphics3d.GCamera")},
                    (proxy, method, args) -> matrix);
            final Object context = Proxy.newProxyInstance(
                    loader,
                    new Class<?>[] {loader.loadClass("com.live2d.graphics3d.a")},
                    (proxy, method, args) -> camera);
            final Object mesh = Proxy.newProxyInstance(
                    loader,
                    new Class<?>[] {loader.loadClass("com.live2d.graphics3d.mesh.a")},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getPositions" -> new float[] {-0.25f, -0.25f, 0.25f, 0.25f};
                        case "getStep" -> 2;
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            final Object container = Proxy.newProxyInstance(
                    loader,
                    new Class<?>[] {loader.loadClass("com.live2d.graphics3d.component.GMeshContainer")},
                    (proxy, method, args) -> mesh);
            final Object transform = Proxy.newProxyInstance(
                    loader,
                    new Class<?>[] {loader.loadClass("com.live2d.graphics3d.component.GTransform")},
                    (proxy, method, args) -> matrix);

            final Object[] maskEntityHolder = new Object[1];
            final Object maskRenderer = Proxy.newProxyInstance(
                    loader,
                    new Class<?>[] {loader.loadClass("com.live2d.graphics3d.component.GMeshRenderer")},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getMeshContainer" -> container;
                        case "getEntity" -> maskEntityHolder[0];
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            final Object maskEntity = Proxy.newProxyInstance(
                    loader,
                    new Class<?>[] {loader.loadClass("com.live2d.graphics3d.entity.GEntity")},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getRenderer" -> maskRenderer;
                        case "getTransform" -> transform;
                        case "getComponents" -> componentsProxy(loader, List.of());
                        default -> throw new UnsupportedOperationException(method.getName());
                    });
            maskEntityHolder[0] = maskEntity;

            final Object clipping = Proxy.newProxyInstance(
                    loader,
                    new Class<?>[] {loader.loadClass("com.live2d.graphics3d.component.GClipping")},
                    (proxy, method, args) -> List.of(maskEntity));
            final Object clippedEntity = Proxy.newProxyInstance(
                    loader,
                    new Class<?>[] {loader.loadClass("com.live2d.graphics3d.entity.GEntity")},
                    (proxy, method, args) -> switch (method.getName()) {
                        case "getComponents" ->
                            componentsProxy(loader, (Iterable<Object>)
                                    () -> List.of(clipping).iterator());
                        default -> null;
                    });
            final Object clippedRenderer = Proxy.newProxyInstance(
                    loader,
                    new Class<?>[] {loader.loadClass("com.live2d.graphics3d.component.AGRenderer")},
                    (proxy, method, args) -> clippedEntity);

            final Function<Object, Consumer<Boolean>> clearSlot = (Function<Object, Consumer<Boolean>>)
                    System.getProperties().get(ClipMaskScissorBridge.CLEAR_PROPERTY);

            // First pass: full clear (disables host scissor), completes normally and tracks dirty rect.
            bridge.beganPass(renderSystem, clippedRenderer);
            final Consumer<Boolean> firstRestore = clearSlot.apply(context);
            assertNotNull(firstRestore);
            assertFalse(scissorEnabled.get(), "full clear disables host scissor before glClear");
            firstRestore.accept(Boolean.TRUE);
            assertTrue(scissorEnabled.get(), "normal afterClear restores host scissor");
            assertEquals(1L, bridge.snapshot().get("trackedTextures"));
            bridge.endedPass();

            // Second pass: scissored clear, then failed glClear (Boolean.FALSE) -> restores box and drops dirty rect.
            bridge.beganPass(renderSystem, clippedRenderer);
            final Consumer<Boolean> failedRestore = clearSlot.apply(context);
            assertNotNull(failedRestore);
            assertTrue(scissorBox[0] != 12 || scissorBox[2] != 200, "scissored clear mutates scissor box");
            failedRestore.accept(Boolean.FALSE);
            assertTrue(scissorEnabled.get());
            assertEquals(12, scissorBox[0]);
            assertEquals(34, scissorBox[1]);
            assertEquals(200, scissorBox[2]);
            assertEquals(150, scissorBox[3]);
            assertEquals(0L, bridge.snapshot().get("trackedTextures"), "failed clear drops dirty tracking");
            bridge.endedPass();

            // Third pass: full clear disabled host scissor, then bridge.close() triggers abortPending().
            bridge.beganPass(renderSystem, clippedRenderer);
            assertNotNull(clearSlot.apply(context));
            assertFalse(scissorEnabled.get(), "full clear disabled scissor");
            bridge.close();
            assertTrue(scissorEnabled.get(), "close() abortPending must restore prior GL_SCISSOR_TEST");
            assertEquals(12, scissorBox[0]);
            assertEquals(34, scissorBox[1]);
            assertEquals(200, scissorBox[2]);
            assertEquals(150, scissorBox[3]);
            assertTrue(enableCalls.get() >= 3 && disableCalls.get() >= 2 && scissorCalls.get() >= 4);
        } finally {
            bridge.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void textureAndGlBecomeCollectibleAfterEndedPassAndEndedFrame() throws Exception {
        final Loader loader = syntheticHost();
        final ClipMaskScissorBridge bridge = new ClipMaskScissorBridge(loader, "5.3.04");
        bridge.install();
        try {
            final Function<Object, Consumer<Boolean>> clearSlot = (Function<Object, Consumer<Boolean>>)
                    System.getProperties().get(ClipMaskScissorBridge.CLEAR_PROPERTY);

            final WeakReference<?>[] refs = runCompletedPassAndDropReferences(bridge, clearSlot, loader);
            assertEquals(1L, bridge.snapshot().get("trackedTextures"));

            // After endedPass(), pending and current pass references are cleared and dirtyTextures holds only weak
            // keys.
            assertCollected(refs[0], "GRenderTexture after endedPass()");

            // endedFrame() clears viewportGl and expunges stale dirty-texture entries synchronously.
            bridge.endedFrame();
            assertEquals(0L, bridge.snapshot().get("trackedTextures"));
            assertCollected(refs[1], "GL after endedFrame()");
        } finally {
            bridge.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void textureAndGlBecomeCollectibleAfterFailedClear() throws Exception {
        final Loader loader = syntheticHost();
        final ClipMaskScissorBridge bridge = new ClipMaskScissorBridge(loader, "5.3.04");
        bridge.install();
        try {
            final Function<Object, Consumer<Boolean>> clearSlot = (Function<Object, Consumer<Boolean>>)
                    System.getProperties().get(ClipMaskScissorBridge.CLEAR_PROPERTY);

            final WeakReference<?>[] refs = runFailedPassAndDropReferences(bridge, clearSlot, loader);
            assertEquals(0L, bridge.snapshot().get("trackedTextures"));
            assertCollected(refs[0], "GRenderTexture after failed clear");

            bridge.endedFrame();
            assertCollected(refs[1], "GL after failed clear and endedFrame()");
        } finally {
            bridge.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void textureAndGlBecomeCollectibleAfterClose() throws Exception {
        final Loader loader = syntheticHost();
        final ClipMaskScissorBridge bridge = new ClipMaskScissorBridge(loader, "5.3.04");
        bridge.install();
        try {
            final Function<Object, Consumer<Boolean>> clearSlot = (Function<Object, Consumer<Boolean>>)
                    System.getProperties().get(ClipMaskScissorBridge.CLEAR_PROPERTY);

            final WeakReference<?>[] refs = beginInFlightPassAndDropReferences(bridge, clearSlot, loader);
            bridge.close();
            assertEquals(0L, bridge.snapshot().get("trackedTextures"));
            assertCollected(refs[0], "GRenderTexture after close()");
            assertCollected(refs[1], "GL after close()");
        } finally {
            bridge.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void liveTexturesReuseDirtyRectanglesAcrossFramesAndClearedGlForcesFullClear() throws Exception {
        final Loader loader = syntheticHost();
        final ClipMaskScissorBridge bridge = new ClipMaskScissorBridge(loader, "5.3.04");
        bridge.install();
        try {
            final Function<Object, Consumer<Boolean>> clearSlot = (Function<Object, Consumer<Boolean>>)
                    System.getProperties().get(ClipMaskScissorBridge.CLEAR_PROPERTY);
            final Object liveTexture = newSyntheticTexture(loader, 1000, 1000, 7);

            // Frame 1 and Frame 2 with the same live GL + texture reuse the dirty rectangle across frames.
            final WeakReference<Object> firstGlRef =
                    runTwoFramesWithLiveTextureAndDropGl(bridge, clearSlot, loader, liveTexture);
            assertEquals(1L, bridge.snapshot().get("fullClearPasses"));
            assertEquals(1L, bridge.snapshot().get("scissorPasses"));
            assertEquals(1L, bridge.snapshot().get("trackedTextures"));

            // Once the first GL context is collected while the texture stays alive, the stale entry cannot match.
            assertCollected(firstGlRef, "first GL after endedFrame()");

            // Next pass with the same live texture and a fresh GL context triggers a safe full clear, then reuses it.
            final Object secondGl = newSyntheticGl(loader, 1000, 1000);
            final SyntheticScene scene = newSyntheticScene(loader, secondGl, liveTexture);
            runSinglePass(bridge, clearSlot, scene, Boolean.TRUE);
            assertEquals(2L, bridge.snapshot().get("fullClearPasses"));
            assertEquals(1L, bridge.snapshot().get("scissorPasses"));
            assertEquals(1L, bridge.snapshot().get("trackedTextures"));

            bridge.endedFrame();
            runSinglePass(bridge, clearSlot, scene, Boolean.TRUE);
            assertEquals(2L, bridge.snapshot().get("fullClearPasses"));
            assertEquals(2L, bridge.snapshot().get("scissorPasses"));
            assertEquals(1L, bridge.snapshot().get("trackedTextures"));
        } finally {
            bridge.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void nonPositiveViewportClearsCachedViewportGl() throws Exception {
        final Loader loader = syntheticHost();
        final ClipMaskScissorBridge bridge = new ClipMaskScissorBridge(loader, "5.3.04");
        bridge.install();
        try {
            final Function<Object, Consumer<Boolean>> clearSlot = (Function<Object, Consumer<Boolean>>)
                    System.getProperties().get(ClipMaskScissorBridge.CLEAR_PROPERTY);

            final WeakReference<?>[] firstRefs = runCompletedPassAndDropReferences(bridge, clearSlot, loader);
            // Second pass in the same frame reports a 0x0 viewport, invalidating viewportGl without endedFrame().
            final Object zeroViewportGl = newSyntheticGl(loader, 0, 0);
            final Object texture = newSyntheticTexture(loader, 1000, 1000, 9);
            final SyntheticScene zeroViewportScene = newSyntheticScene(loader, zeroViewportGl, texture);
            runSinglePass(bridge, clearSlot, zeroViewportScene, Boolean.TRUE);

            assertCollected(firstRefs[0], "first GRenderTexture");
            assertCollected(firstRefs[1], "first GL after non-positive viewport invalidation");
        } finally {
            bridge.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void pooledFrameContainersReleaseHostReferencesAfterEndedFrameAndClose() throws Exception {
        final Loader loader = syntheticHost();
        final ClipMaskScissorBridge bridge = new ClipMaskScissorBridge(loader, "5.3.04");
        bridge.install();
        try {
            final Function<Object, Consumer<Boolean>> clearSlot = (Function<Object, Consumer<Boolean>>)
                    System.getProperties().get(ClipMaskScissorBridge.CLEAR_PROPERTY);

            // Frame 1: populate frame caches and recycle containers into the pools on endedFrame().
            final WeakReference<?>[] frame1Refs = runCompletedPassAndDropAllHostRefs(bridge, clearSlot, loader);
            bridge.endedFrame();
            assertCollected(frame1Refs[0], "Frame 1 GRenderTexture after endedFrame()");
            assertCollected(frame1Refs[1], "Frame 1 GL after endedFrame()");
            assertCollected(frame1Refs[2], "Frame 1 GCamera after endedFrame()");
            assertCollected(frame1Refs[3], "Frame 1 matrix values after endedFrame()");

            // Frame 2: borrow pooled containers, complete the pass, and recycle back into pools on endedFrame().
            final WeakReference<?>[] frame2Refs = runCompletedPassAndDropAllHostRefs(bridge, clearSlot, loader);
            bridge.endedFrame();
            assertCollected(frame2Refs[0], "Frame 2 GRenderTexture after endedFrame()");
            assertCollected(frame2Refs[1], "Frame 2 GL after endedFrame()");
            assertCollected(frame2Refs[2], "Frame 2 GCamera after endedFrame()");
            assertCollected(frame2Refs[3], "Frame 2 matrix values after endedFrame()");

            // Frame 3: borrow pooled containers in an in-flight pass, then close() must clear pools and release all.
            final WeakReference<?>[] inFlightRefs = beginInFlightPassAndDropAllHostRefs(bridge, clearSlot, loader);
            bridge.close();
            assertCollected(inFlightRefs[0], "in-flight GRenderTexture after close()");
            assertCollected(inFlightRefs[1], "in-flight GL after close()");
            assertCollected(inFlightRefs[2], "in-flight GCamera after close()");
            assertCollected(inFlightRefs[3], "in-flight matrix values after close()");
        } finally {
            bridge.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void snapshotPassSkipsClippingLookupAndMatchesFallbackBounds() throws Exception {
        final Loader loader = syntheticHost();
        final ClipMaskScissorBridge bridge = new ClipMaskScissorBridge(loader, "5.3.04");
        bridge.install();
        try {
            final Function<Object, Consumer<Boolean>> clearSlot = (Function<Object, Consumer<Boolean>>)
                    System.getProperties().get(ClipMaskScissorBridge.CLEAR_PROPERTY);

            final int[] appliedScissorBox = new int[4];
            final AtomicInteger entityCalls = new AtomicInteger();
            final AtomicInteger componentsCalls = new AtomicInteger();
            final AtomicInteger validMasksCalls = new AtomicInteger();

            final Object gl = newTrackingGl(loader, 1000, 1000, appliedScissorBox);
            final Object texture = newSyntheticTexture(loader, 1000, 1000, 7);
            final TrackedScene scene =
                    newTrackedScene(loader, gl, texture, entityCalls, componentsCalls, validMasksCalls, false);

            // Frame 1 (fallback): warm up dirty rectangle with full clear.
            bridge.beganPass(scene.renderSystem(), scene.clippedRenderer());
            final Consumer<Boolean> warmRestore = clearSlot.apply(scene.context());
            assertNotNull(warmRestore);
            warmRestore.accept(Boolean.TRUE);
            bridge.endedPass();
            bridge.endedFrame();

            // Frame 2 (fallback): scissored clear using 2-arg beganPass.
            entityCalls.set(0);
            componentsCalls.set(0);
            validMasksCalls.set(0);
            bridge.beganPass(scene.renderSystem(), scene.clippedRenderer());
            final Consumer<Boolean> fallbackRestore = clearSlot.apply(scene.context());
            assertNotNull(fallbackRestore);
            final int[] fallbackBox = appliedScissorBox.clone();
            fallbackRestore.accept(Boolean.TRUE);
            bridge.endedPass();
            bridge.endedFrame();
            assertEquals(1, entityCalls.get(), "fallback path reads clipped renderer entity");
            assertEquals(1, componentsCalls.get(), "fallback path reads clipped entity components");
            assertEquals(1, validMasksCalls.get(), "fallback path reads valid masks");
            assertEquals(1L, bridge.snapshot().get("scissorPasses"));

            // Frame 3 (snapshot): 4-arg beganPass with trailing unused slot skips all 3 lookups.
            entityCalls.set(0);
            componentsCalls.set(0);
            validMasksCalls.set(0);
            final Object[] snapshot = new Object[] {scene.maskEntity(), null};
            bridge.beganPass(scene.renderSystem(), scene.clippedRenderer(), snapshot, 1);
            final Consumer<Boolean> snapshotRestore = clearSlot.apply(scene.context());
            assertNotNull(snapshotRestore);
            final int[] snapshotBox = appliedScissorBox.clone();
            snapshotRestore.accept(Boolean.TRUE);
            bridge.endedPass();

            assertEquals(0, entityCalls.get(), "snapshot pass must not call rendererEntity on clipped renderer");
            assertEquals(0, componentsCalls.get(), "snapshot pass must not call entityComponents");
            assertEquals(0, validMasksCalls.get(), "snapshot pass must not call clippingValidMasks");
            assertArrayEquals(fallbackBox, snapshotBox, "snapshot scissor box must match fallback");
            assertEquals(2L, bridge.snapshot().get("scissorPasses"));
            assertEquals(0L, bridge.snapshot().get("failures"));
        } finally {
            bridge.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void invalidAndNullSnapshotsFallBackSafelyAndReentrantBeganPassOverwritesState() throws Exception {
        final Loader loader = syntheticHost();
        final ClipMaskScissorBridge bridge = new ClipMaskScissorBridge(loader, "5.3.04");
        bridge.install();
        try {
            final Function<Object, Consumer<Boolean>> clearSlot = (Function<Object, Consumer<Boolean>>)
                    System.getProperties().get(ClipMaskScissorBridge.CLEAR_PROPERTY);

            final int[] appliedScissorBox = new int[4];
            final AtomicInteger entityCalls = new AtomicInteger();
            final AtomicInteger componentsCalls = new AtomicInteger();
            final AtomicInteger validMasksCalls = new AtomicInteger();

            final Object gl = newTrackingGl(loader, 1000, 1000, appliedScissorBox);
            final Object texture = newSyntheticTexture(loader, 1000, 1000, 7);
            final TrackedScene scene =
                    newTrackedScene(loader, gl, texture, entityCalls, componentsCalls, validMasksCalls, false);

            // Warm up dirty tracking.
            bridge.beganPass(scene.renderSystem(), scene.clippedRenderer(), new Object[] {scene.maskEntity()}, 1);
            clearSlot.apply(scene.context()).accept(Boolean.TRUE);
            bridge.endedPass();
            bridge.endedFrame();

            // Invalid maskCount (0 and > masks.length) normalizes to fallback without throwing.
            entityCalls.set(0);
            bridge.beganPass(scene.renderSystem(), scene.clippedRenderer(), new Object[] {scene.maskEntity()}, 0);
            clearSlot.apply(scene.context()).accept(Boolean.TRUE);
            bridge.endedPass();
            assertEquals(1, entityCalls.get(), "maskCount <= 0 falls back to clipping lookup");
            assertEquals(1L, bridge.snapshot().get("scissorPasses"));

            entityCalls.set(0);
            bridge.beganPass(scene.renderSystem(), scene.clippedRenderer(), new Object[] {scene.maskEntity()}, 5);
            clearSlot.apply(scene.context()).accept(Boolean.TRUE);
            bridge.endedPass();
            assertEquals(1, entityCalls.get(), "maskCount > masks.length falls back to clipping lookup");
            assertEquals(2L, bridge.snapshot().get("scissorPasses"));

            // Null element inside snapshot forces full clear (maskBounds returns null) and drops dirty rect.
            final long fullClearsBeforeNull = bridge.snapshot().get("fullClearPasses");
            entityCalls.set(0);
            bridge.beganPass(scene.renderSystem(), scene.clippedRenderer(), new Object[] {null}, 1);
            clearSlot.apply(scene.context()).accept(Boolean.TRUE);
            bridge.endedPass();
            assertEquals(0, entityCalls.get(), "null element in snapshot is handled directly without fallback lookup");
            assertEquals(fullClearsBeforeNull + 1L, bridge.snapshot().get("fullClearPasses"));
            assertEquals(0L, bridge.snapshot().get("trackedTextures"));

            // Re-entrant beganPass without endedPass aborts pending state and overwrites currentMasks.
            bridge.beganPass(scene.renderSystem(), scene.clippedRenderer(), new Object[] {scene.maskEntity()}, 1);
            clearSlot.apply(scene.context()).accept(Boolean.TRUE);
            bridge.endedPass();
            assertEquals(1L, bridge.snapshot().get("trackedTextures"));

            bridge.beganPass(scene.renderSystem(), scene.clippedRenderer(), new Object[] {null}, 1);
            assertNotNull(clearSlot.apply(scene.context()));
            // Re-enter without calling afterClear or endedPass.
            bridge.beganPass(scene.renderSystem(), scene.clippedRenderer(), new Object[] {scene.maskEntity()}, 1);
            assertEquals(0L, bridge.snapshot().get("trackedTextures"), "re-entrant beganPass must abort pending");
            clearSlot.apply(scene.context()).accept(Boolean.TRUE);
            bridge.endedPass();
            assertEquals(1L, bridge.snapshot().get("trackedTextures"), "new valid snapshot must succeed cleanly");
            assertEquals(0L, bridge.snapshot().get("failures"));
        } finally {
            bridge.close();
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void fallbackPathUsesIndexedAccessForRandomAccessLists() throws Exception {
        final Loader loader = syntheticHost();
        final ClipMaskScissorBridge bridge = new ClipMaskScissorBridge(loader, "5.3.04");
        bridge.install();
        try {
            final Function<Object, Consumer<Boolean>> clearSlot = (Function<Object, Consumer<Boolean>>)
                    System.getProperties().get(ClipMaskScissorBridge.CLEAR_PROPERTY);

            final int[] appliedScissorBox = new int[4];
            final AtomicInteger entityCalls = new AtomicInteger();
            final AtomicInteger componentsCalls = new AtomicInteger();
            final AtomicInteger validMasksCalls = new AtomicInteger();

            final Object gl = newTrackingGl(loader, 1000, 1000, appliedScissorBox);
            final Object texture = newSyntheticTexture(loader, 1000, 1000, 7);
            final TrackedScene scene =
                    newTrackedScene(loader, gl, texture, entityCalls, componentsCalls, validMasksCalls, true);

            bridge.beganPass(scene.renderSystem(), scene.clippedRenderer());
            final Consumer<Boolean> restore = clearSlot.apply(scene.context());
            assertNotNull(restore);
            restore.accept(Boolean.TRUE);
            bridge.endedPass();

            assertEquals(1, entityCalls.get());
            assertEquals(1, componentsCalls.get());
            assertEquals(1, validMasksCalls.get());
            assertEquals(1L, bridge.snapshot().get("clearPasses"));
            assertEquals(0L, bridge.snapshot().get("failures"));
        } finally {
            bridge.close();
        }
    }

    @Test
    void endedPassAndCloseReleaseSnapshotMaskReferences() throws Exception {
        final Loader loader = syntheticHost();
        final ClipMaskScissorBridge bridge = new ClipMaskScissorBridge(loader, "5.3.04");
        bridge.install();
        try {
            final WeakReference<Object[]> afterEndedPass = beginSnapshotPassAndEnd(bridge, true);
            assertCollected(afterEndedPass, "currentMasks array after endedPass()");

            final WeakReference<Object[]> afterClose = beginSnapshotPassAndEnd(bridge, false);
            bridge.close();
            assertCollected(afterClose, "currentMasks array after close()");
        } finally {
            bridge.close();
        }
    }

    private static WeakReference<Object[]> beginSnapshotPassAndEnd(
            final ClipMaskScissorBridge bridge, final boolean endPass) {
        final Object[] snapshot = new Object[] {new Object()};
        bridge.beganPass(new Object(), new Object(), snapshot, 1);
        if (endPass) {
            bridge.endedPass();
        }
        return new WeakReference<>(snapshot);
    }

    private static Object newTrackingGl(
            final Loader loader, final int viewportWidth, final int viewportHeight, final int[] lastScissorBox)
            throws Exception {
        final AtomicBoolean scissorEnabled = new AtomicBoolean(false);
        final int[] scissorBox = {0, 0, viewportWidth, viewportHeight};
        return Proxy.newProxyInstance(
                loader, new Class<?>[] {loader.loadClass("com.jogamp.opengl.GL")}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "glGetIntegerv" -> {
                            final int pname = (int) args[0];
                            final int[] out = (int[]) args[1];
                            final int offset = (int) args[2];
                            if (pname == 0x0BA2) {
                                out[offset] = 0;
                                out[offset + 1] = 0;
                                out[offset + 2] = viewportWidth;
                                out[offset + 3] = viewportHeight;
                            } else if (pname == 0x0C10) {
                                System.arraycopy(scissorBox, 0, out, offset, 4);
                            }
                            return null;
                        }
                        case "glIsEnabled" -> {
                            return scissorEnabled.get();
                        }
                        case "glEnable" -> {
                            scissorEnabled.set(true);
                            return null;
                        }
                        case "glDisable" -> {
                            scissorEnabled.set(false);
                            return null;
                        }
                        case "glScissor" -> {
                            scissorBox[0] = (int) args[0];
                            scissorBox[1] = (int) args[1];
                            scissorBox[2] = (int) args[2];
                            scissorBox[3] = (int) args[3];
                            System.arraycopy(scissorBox, 0, lastScissorBox, 0, 4);
                            return null;
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    }
                });
    }

    private static TrackedScene newTrackedScene(
            final Loader loader,
            final Object gl,
            final Object texture,
            final AtomicInteger entityCalls,
            final AtomicInteger componentsCalls,
            final AtomicInteger validMasksCalls,
            final boolean forbidIterators)
            throws Exception {
        final Object lease = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.rendering.a")},
                (proxy, method, args) -> switch (method.getName()) {
                    case "a" -> gl;
                    case "b" -> texture;
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final Class<?> renderSystemClass = loader.loadClass("com.live2d.graphics3d.rendering.e");
        final Object renderSystem = renderSystemClass.getConstructor().newInstance();
        renderSystemClass.getField("f").set(renderSystem, lease);

        final float[] identity = {
            1, 0, 0, 0,
            0, 1, 0, 0,
            0, 0, 1, 0,
            0, 0, 0, 1
        };
        final Object matrix = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.type.GMatrix44")},
                (proxy, method, args) -> identity);
        final Object camera = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.GCamera")},
                (proxy, method, args) -> matrix);
        final Object context = Proxy.newProxyInstance(
                loader, new Class<?>[] {loader.loadClass("com.live2d.graphics3d.a")}, (proxy, method, args) -> camera);
        final Object mesh = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.mesh.a")},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getPositions" -> new float[] {-0.25f, -0.25f, 0.25f, 0.25f};
                    case "getStep" -> 2;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final Object container = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.component.GMeshContainer")},
                (proxy, method, args) -> mesh);
        final Object transform = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.component.GTransform")},
                (proxy, method, args) -> matrix);

        final Object[] maskEntityHolder = new Object[1];
        final Object maskRenderer = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.component.GMeshRenderer")},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getMeshContainer" -> container;
                    case "getEntity" -> maskEntityHolder[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final Object maskEntity = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.entity.GEntity")},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getRenderer" -> maskRenderer;
                    case "getTransform" -> transform;
                    case "getComponents" -> componentsProxy(loader, List.of());
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        maskEntityHolder[0] = maskEntity;

        final List<Object> maskList =
                forbidIterators ? new NoIteratorRandomAccessList<>(List.of(maskEntity)) : List.of(maskEntity);
        final Object clipping = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.component.GClipping")},
                (proxy, method, args) -> {
                    validMasksCalls.incrementAndGet();
                    return maskList;
                });
        final Object components = componentsProxy(
                loader,
                forbidIterators
                        ? new NoIteratorRandomAccessList<>(List.of(clipping))
                        : (Iterable<Object>) () -> List.of(clipping).iterator());
        final Object clippedEntity = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.entity.GEntity")},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getComponents" -> {
                        componentsCalls.incrementAndGet();
                        yield components;
                    }
                    default -> null;
                });
        final Object clippedRenderer = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.component.AGRenderer")},
                (proxy, method, args) -> {
                    entityCalls.incrementAndGet();
                    return clippedEntity;
                });
        return new TrackedScene(renderSystem, clippedRenderer, maskEntity, context);
    }

    private record TrackedScene(Object renderSystem, Object clippedRenderer, Object maskEntity, Object context) {}

    private static final class NoIteratorRandomAccessList<E> extends ArrayList<E> {
        NoIteratorRandomAccessList(final List<E> elements) {
            super(elements);
        }

        @Override
        public Iterator<E> iterator() {
            throw new AssertionError("iterator() must not be called on RandomAccess list");
        }
    }

    private static WeakReference<?>[] runCompletedPassAndDropAllHostRefs(
            final ClipMaskScissorBridge bridge,
            final Function<Object, Consumer<Boolean>> clearSlot,
            final Loader loader)
            throws Exception {
        final Object gl = newSyntheticGl(loader, 1000, 1000);
        final Object texture = newSyntheticTexture(loader, 1000, 1000, 7);
        final SyntheticScene scene = newSyntheticScene(loader, gl, texture);
        runSinglePass(bridge, clearSlot, scene, Boolean.TRUE);
        return new WeakReference<?>[] {
            new WeakReference<>(texture),
            new WeakReference<>(gl),
            new WeakReference<>(scene.camera()),
            new WeakReference<>(scene.matrixValues())
        };
    }

    private static WeakReference<?>[] beginInFlightPassAndDropAllHostRefs(
            final ClipMaskScissorBridge bridge,
            final Function<Object, Consumer<Boolean>> clearSlot,
            final Loader loader)
            throws Exception {
        final Object gl = newSyntheticGl(loader, 1000, 1000);
        final Object texture = newSyntheticTexture(loader, 1000, 1000, 7);
        final SyntheticScene scene = newSyntheticScene(loader, gl, texture);
        bridge.beganPass(scene.renderSystem(), scene.clippedRenderer());
        assertNotNull(clearSlot.apply(scene.context()));
        return new WeakReference<?>[] {
            new WeakReference<>(texture),
            new WeakReference<>(gl),
            new WeakReference<>(scene.camera()),
            new WeakReference<>(scene.matrixValues())
        };
    }

    private static WeakReference<?>[] runCompletedPassAndDropReferences(
            final ClipMaskScissorBridge bridge,
            final Function<Object, Consumer<Boolean>> clearSlot,
            final Loader loader)
            throws Exception {
        final Object gl = newSyntheticGl(loader, 1000, 1000);
        final Object texture = newSyntheticTexture(loader, 1000, 1000, 7);
        final SyntheticScene scene = newSyntheticScene(loader, gl, texture);
        runSinglePass(bridge, clearSlot, scene, Boolean.TRUE);
        return new WeakReference<?>[] {new WeakReference<>(texture), new WeakReference<>(gl)};
    }

    private static WeakReference<?>[] runFailedPassAndDropReferences(
            final ClipMaskScissorBridge bridge,
            final Function<Object, Consumer<Boolean>> clearSlot,
            final Loader loader)
            throws Exception {
        final Object gl = newSyntheticGl(loader, 1000, 1000);
        final Object texture = newSyntheticTexture(loader, 1000, 1000, 7);
        final SyntheticScene scene = newSyntheticScene(loader, gl, texture);
        runSinglePass(bridge, clearSlot, scene, Boolean.FALSE);
        return new WeakReference<?>[] {new WeakReference<>(texture), new WeakReference<>(gl)};
    }

    private static WeakReference<?>[] beginInFlightPassAndDropReferences(
            final ClipMaskScissorBridge bridge,
            final Function<Object, Consumer<Boolean>> clearSlot,
            final Loader loader)
            throws Exception {
        final Object gl = newSyntheticGl(loader, 1000, 1000);
        final Object texture = newSyntheticTexture(loader, 1000, 1000, 7);
        final SyntheticScene scene = newSyntheticScene(loader, gl, texture);
        bridge.beganPass(scene.renderSystem(), scene.clippedRenderer());
        assertNotNull(clearSlot.apply(scene.context()));
        return new WeakReference<?>[] {new WeakReference<>(texture), new WeakReference<>(gl)};
    }

    private static WeakReference<Object> runTwoFramesWithLiveTextureAndDropGl(
            final ClipMaskScissorBridge bridge,
            final Function<Object, Consumer<Boolean>> clearSlot,
            final Loader loader,
            final Object liveTexture)
            throws Exception {
        final Object firstGl = newSyntheticGl(loader, 1000, 1000);
        final SyntheticScene scene = newSyntheticScene(loader, firstGl, liveTexture);
        runSinglePass(bridge, clearSlot, scene, Boolean.TRUE);
        bridge.endedFrame();
        runSinglePass(bridge, clearSlot, scene, Boolean.TRUE);
        bridge.endedFrame();
        return new WeakReference<>(firstGl);
    }

    private static void runSinglePass(
            final ClipMaskScissorBridge bridge,
            final Function<Object, Consumer<Boolean>> clearSlot,
            final SyntheticScene scene,
            final Boolean clearResult) {
        bridge.beganPass(scene.renderSystem(), scene.clippedRenderer());
        final Consumer<Boolean> restore = clearSlot.apply(scene.context());
        assertNotNull(restore);
        restore.accept(clearResult);
        bridge.endedPass();
    }

    private static Object newSyntheticGl(final Loader loader, final int viewportWidth, final int viewportHeight)
            throws Exception {
        final AtomicBoolean scissorEnabled = new AtomicBoolean(false);
        final int[] scissorBox = {0, 0, viewportWidth, viewportHeight};
        return Proxy.newProxyInstance(
                loader, new Class<?>[] {loader.loadClass("com.jogamp.opengl.GL")}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "glGetIntegerv" -> {
                            final int pname = (int) args[0];
                            final int[] out = (int[]) args[1];
                            final int offset = (int) args[2];
                            if (pname == 0x0BA2) {
                                out[offset] = 0;
                                out[offset + 1] = 0;
                                out[offset + 2] = viewportWidth;
                                out[offset + 3] = viewportHeight;
                            } else if (pname == 0x0C10) {
                                System.arraycopy(scissorBox, 0, out, offset, 4);
                            }
                            return null;
                        }
                        case "glIsEnabled" -> {
                            return scissorEnabled.get();
                        }
                        case "glEnable" -> {
                            scissorEnabled.set(true);
                            return null;
                        }
                        case "glDisable" -> {
                            scissorEnabled.set(false);
                            return null;
                        }
                        case "glScissor" -> {
                            scissorBox[0] = (int) args[0];
                            scissorBox[1] = (int) args[1];
                            scissorBox[2] = (int) args[2];
                            scissorBox[3] = (int) args[3];
                            return null;
                        }
                        default -> throw new UnsupportedOperationException(method.getName());
                    }
                });
    }

    private static Object newSyntheticTexture(
            final Loader loader, final int width, final int height, final int glTextureName) throws Exception {
        return Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.texture.GRenderTexture")},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getWidth" -> width;
                    case "getHeight" -> height;
                    case "getGlTextureName" -> glTextureName;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static SyntheticScene newSyntheticScene(final Loader loader, final Object gl, final Object texture)
            throws Exception {
        final Object lease = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.rendering.a")},
                (proxy, method, args) -> switch (method.getName()) {
                    case "a" -> gl;
                    case "b" -> texture;
                    default -> throw new UnsupportedOperationException(method.getName());
                });

        final Class<?> renderSystemClass = loader.loadClass("com.live2d.graphics3d.rendering.e");
        final Object renderSystem = renderSystemClass.getConstructor().newInstance();
        renderSystemClass.getField("f").set(renderSystem, lease);

        final float[] identity = {
            1, 0, 0, 0,
            0, 1, 0, 0,
            0, 0, 1, 0,
            0, 0, 0, 1
        };
        final Object matrix = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.type.GMatrix44")},
                (proxy, method, args) -> identity);
        final Object camera = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.GCamera")},
                (proxy, method, args) -> matrix);
        final Object context = Proxy.newProxyInstance(
                loader, new Class<?>[] {loader.loadClass("com.live2d.graphics3d.a")}, (proxy, method, args) -> camera);
        final Object mesh = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.mesh.a")},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getPositions" -> new float[] {-0.25f, -0.25f, 0.25f, 0.25f};
                    case "getStep" -> 2;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final Object container = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.component.GMeshContainer")},
                (proxy, method, args) -> mesh);
        final Object transform = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.component.GTransform")},
                (proxy, method, args) -> matrix);

        final Object[] maskEntityHolder = new Object[1];
        final Object maskRenderer = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.component.GMeshRenderer")},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getMeshContainer" -> container;
                    case "getEntity" -> maskEntityHolder[0];
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final Object maskEntity = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.entity.GEntity")},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getRenderer" -> maskRenderer;
                    case "getTransform" -> transform;
                    case "getComponents" -> componentsProxy(loader, List.of());
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        maskEntityHolder[0] = maskEntity;

        final Object clipping = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.component.GClipping")},
                (proxy, method, args) -> List.of(maskEntity));
        final Object clippedEntity = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.entity.GEntity")},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getComponents" ->
                        componentsProxy(loader, (Iterable<Object>)
                                () -> List.of(clipping).iterator());
                    default -> null;
                });
        final Object clippedRenderer = Proxy.newProxyInstance(
                loader,
                new Class<?>[] {loader.loadClass("com.live2d.graphics3d.component.AGRenderer")},
                (proxy, method, args) -> clippedEntity);
        return new SyntheticScene(renderSystem, clippedRenderer, context, camera, identity);
    }

    private static void assertCollected(final WeakReference<?> ref, final String label) {
        for (int attempt = 0; attempt < 50 && ref.get() != null; attempt++) {
            System.gc();
            try {
                Thread.sleep(10L);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        assertNull(ref.get(), label + " should be garbage-collectible");
    }

    private record SyntheticScene(
            Object renderSystem, Object clippedRenderer, Object context, Object camera, float[] matrixValues) {}

    private static Loader syntheticHost() throws Exception {
        final Loader loader = new Loader();
        loader.define(
                "com/live2d/graphics3d/rendering/a",
                interfaceClass(
                        "com/live2d/graphics3d/rendering/a",
                        new Method("a", "()Lcom/jogamp/opengl/GL;"),
                        new Method("b", "()Lcom/live2d/graphics3d/texture/GRenderTexture;")));
        loader.define(
                "com/jogamp/opengl/GL",
                interfaceClass(
                        "com/jogamp/opengl/GL",
                        new Method("glGetIntegerv", "(I[II)V"),
                        new Method("glIsEnabled", "(I)Z"),
                        new Method("glEnable", "(I)V"),
                        new Method("glDisable", "(I)V"),
                        new Method("glScissor", "(IIII)V")));
        loader.define(
                "com/live2d/graphics3d/texture/GRenderTexture",
                interfaceClass(
                        "com/live2d/graphics3d/texture/GRenderTexture",
                        new Method("getWidth", "()I"),
                        new Method("getHeight", "()I"),
                        new Method("getGlTextureName", "()I")));
        loader.define(
                "com/live2d/graphics3d/type/GMatrix44",
                interfaceClass("com/live2d/graphics3d/type/GMatrix44", new Method("a", "()[F")));
        loader.define(
                "com/live2d/graphics3d/GCamera",
                interfaceClass(
                        "com/live2d/graphics3d/GCamera",
                        new Method("getProjectionMatrix", "()Lcom/live2d/graphics3d/type/GMatrix44;"),
                        new Method("getWorldToCameraMatrix", "()Lcom/live2d/graphics3d/type/GMatrix44;")));
        loader.define(
                "com/live2d/graphics3d/a",
                interfaceClass("com/live2d/graphics3d/a", new Method("b", "()Lcom/live2d/graphics3d/GCamera;")));
        loader.define(
                "com/live2d/graphics3d/component/GTransform",
                interfaceClass(
                        "com/live2d/graphics3d/component/GTransform",
                        new Method("getLocalToWorldMatrix", "()Lcom/live2d/graphics3d/type/GMatrix44;")));
        loader.define(
                "com/live2d/graphics3d/component/GClipping",
                interfaceClass(
                        "com/live2d/graphics3d/component/GClipping",
                        new Method("getClippingVaildMasks", "()Ljava/util/List;")));
        loader.define(
                "com/live2d/graphics3d/component/GMeshContainer",
                interfaceClass(
                        "com/live2d/graphics3d/component/GMeshContainer",
                        new Method("getMesh", "()Lcom/live2d/graphics3d/mesh/a;")));
        loader.define(
                "com/live2d/graphics3d/mesh/a",
                interfaceClass(
                        "com/live2d/graphics3d/mesh/a",
                        new Method("getPositions", "()[F"),
                        new Method("getStep", "()I")));
        loader.define(
                "com/live2d/graphics3d/entity/Components",
                interfaceClass("com/live2d/graphics3d/entity/Components", new String[] {"java/lang/Iterable"}));
        loader.define(
                "com/live2d/graphics3d/entity/GEntity",
                interfaceClass(
                        "com/live2d/graphics3d/entity/GEntity",
                        new Method("getComponents", "()Lcom/live2d/graphics3d/entity/Components;"),
                        new Method("getRenderer", "()Lcom/live2d/graphics3d/component/AGRenderer;"),
                        new Method("getTransform", "()Lcom/live2d/graphics3d/component/GTransform;")));
        loader.define(
                "com/live2d/graphics3d/component/AGRenderer",
                interfaceClass(
                        "com/live2d/graphics3d/component/AGRenderer",
                        new Method("getEntity", "()Lcom/live2d/graphics3d/entity/GEntity;")));
        loader.define(
                "com/live2d/graphics3d/component/GMeshRenderer",
                interfaceClass(
                        "com/live2d/graphics3d/component/GMeshRenderer",
                        new String[] {"com/live2d/graphics3d/component/AGRenderer"},
                        new Method("getMeshContainer", "()Lcom/live2d/graphics3d/component/GMeshContainer;")));
        loader.define("com/live2d/graphics3d/rendering/e", renderSystemClass());
        return loader;
    }

    private static byte[] renderSystemClass() {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(V17, ACC_PUBLIC, "com/live2d/graphics3d/rendering/e", null, "java/lang/Object", null);
        writer.visitField(ACC_PUBLIC, "f", "Lcom/live2d/graphics3d/rendering/a;", null, null)
                .visitEnd();
        final MethodVisitor constructor = writer.visitMethod(ACC_PUBLIC, "<init>", "()V", null, null);
        constructor.visitCode();
        constructor.visitVarInsn(ALOAD, 0);
        constructor.visitMethodInsn(INVOKESPECIAL, "java/lang/Object", "<init>", "()V", false);
        constructor.visitInsn(RETURN);
        constructor.visitMaxs(1, 1);
        constructor.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] interfaceClass(final String name, final Method... methods) {
        return interfaceClass(name, null, methods);
    }

    private static byte[] interfaceClass(final String name, final String[] interfaces, final Method... methods) {
        final ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES | ClassWriter.COMPUTE_MAXS);
        writer.visit(V17, ACC_PUBLIC | ACC_ABSTRACT | ACC_INTERFACE, name, null, "java/lang/Object", interfaces);
        for (final Method method : methods) {
            final MethodVisitor visitor =
                    writer.visitMethod(ACC_PUBLIC | ACC_ABSTRACT, method.name(), method.descriptor(), null, null);
            visitor.visitEnd();
        }
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static Object componentsProxy(final Loader loader, final Iterable<Object> backing) throws Exception {
        final Class<?> componentsType = loader.loadClass("com.live2d.graphics3d.entity.Components");
        final Class<?>[] interfaces = backing instanceof List<?> && backing instanceof java.util.RandomAccess
                ? new Class<?>[] {componentsType, List.class, java.util.RandomAccess.class}
                : new Class<?>[] {componentsType};
        return Proxy.newProxyInstance(loader, interfaces, (proxy, method, args) -> method.invoke(backing, args));
    }

    private record Method(String name, String descriptor) {}
}
