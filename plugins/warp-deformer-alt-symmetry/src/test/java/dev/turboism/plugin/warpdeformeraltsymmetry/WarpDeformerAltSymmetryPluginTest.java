package dev.turboism.plugin.warpdeformeraltsymmetry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformers;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.sdk.cubism.warp.WarpAltMirrorParticipation;
import dev.turboism.sdk.cubism.warp.WarpAltMirrorParticipation.FallbackGestureEvent;
import dev.turboism.sdk.cubism.warp.WarpAltMirrorParticipation.FallbackGesturePhase;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.Registration;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

final class WarpDeformerAltSymmetryPluginTest {

    @Test
    void fallbackGesturesWorkWhenNativeMirrorBecomesInactiveMidSession() {
        final AtomicBoolean nativeActive = new AtomicBoolean(true);
        final AtomicInteger fallbackSubscriptions = new AtomicInteger();
        final AtomicReference<Consumer<FallbackGestureEvent>> listenerRef = new AtomicReference<>();
        final AtomicBoolean fallbackClosed = new AtomicBoolean();
        final WarpAltMirrorParticipation participation = new WarpAltMirrorParticipation() {
            @Override
            public Registration participate() {
                return () -> {};
            }

            @Override
            public boolean nativeMirrorActive() {
                return nativeActive.get();
            }

            @Override
            public Registration subscribeFallbackGestures(final Consumer<FallbackGestureEvent> listener) {
                fallbackSubscriptions.incrementAndGet();
                listenerRef.set(listener);
                return () -> fallbackClosed.set(true);
            }
        };

        final FakeWarpDeformer moved = new FakeWarpDeformer(
                "warp-moved",
                new WarpGrid(
                        1,
                        1,
                        false,
                        List.of(
                                new Point2(0.0f, 0.0f),
                                new Point2(10.0f, 0.0f),
                                new Point2(0.0f, 10.0f),
                                new Point2(10.0f, 10.0f))));

        final WarpDeformerAltSymmetryPlugin plugin = new WarpDeformerAltSymmetryPlugin();
        plugin.init(stubContext(participation, List.of(moved)));
        plugin.enable();

        assertEquals(1, fallbackSubscriptions.get(), "enable() must always register fallback gesture channel");
        final Consumer<FallbackGestureEvent> listener = listenerRef.get();
        assertNotNull(listener);

        // While native mirror is active, fallback press must defer to native hook.
        listener.accept(new FallbackGestureEvent(FallbackGesturePhase.PRESSED, 1));
        moved.setGrid(moved.grid().withControlPoint(0, 1.0f, 0.5f));
        listener.accept(new FallbackGestureEvent(FallbackGesturePhase.RELEASED, 0));
        assertEquals(0, moved.replaceCalls.get(), "fallback must not apply while native mirror is active");

        // Native mirror becomes inactive mid-session -> fallback gesture must now mirror control points.
        nativeActive.set(false);
        listener.accept(new FallbackGestureEvent(FallbackGesturePhase.PRESSED, 1));
        moved.setGrid(moved.grid().withControlPoint(0, 3.0f, 2.0f));
        listener.accept(new FallbackGestureEvent(FallbackGesturePhase.RELEASED, 0));
        assertEquals(1, moved.replaceCalls.get(), "fallback gesture must mirror after mid-session native deactivation");
        assertEquals(8.0f, moved.grid().controlPoints().get(1).x(), 1e-5f);
        assertEquals(1.5f, moved.grid().controlPoints().get(1).y(), 1e-5f);

        plugin.disable();
        assertTrue(fallbackClosed.get(), "disable() must close fallback registration");
    }

    @Test
    void fallbackChannelMirrorsOnlyChangedWarpDeformerAndSkipsUnchangedOnes() {
        final AtomicReference<Consumer<FallbackGestureEvent>> listenerRef = new AtomicReference<>();
        final AtomicBoolean fallbackClosed = new AtomicBoolean();
        final WarpAltMirrorParticipation participation = new WarpAltMirrorParticipation() {
            @Override
            public Registration participate() {
                return () -> {};
            }

            @Override
            public boolean nativeMirrorActive() {
                return false;
            }

            @Override
            public Registration subscribeFallbackGestures(final Consumer<FallbackGestureEvent> listener) {
                listenerRef.set(listener);
                return () -> fallbackClosed.set(true);
            }
        };

        final FakeWarpDeformer moved = new FakeWarpDeformer(
                "warp-moved",
                new WarpGrid(
                        1,
                        1,
                        false,
                        List.of(
                                new Point2(0.0f, 0.0f),
                                new Point2(10.0f, 0.0f),
                                new Point2(0.0f, 10.0f),
                                new Point2(10.0f, 10.0f))));
        final FakeWarpDeformer unchanged = new FakeWarpDeformer(
                "warp-unchanged",
                new WarpGrid(
                        1,
                        1,
                        false,
                        List.of(
                                new Point2(0.0f, 0.0f),
                                new Point2(10.0f, 0.0f),
                                new Point2(0.0f, 10.0f),
                                new Point2(10.0f, 10.0f))));

        final WarpDeformerAltSymmetryPlugin plugin = new WarpDeformerAltSymmetryPlugin();
        plugin.init(stubContext(participation, List.of(moved, unchanged)));
        plugin.enable();

        final Consumer<FallbackGestureEvent> listener = listenerRef.get();
        assertNotNull(listener, "native inactive must subscribe to fallback gestures");

        // Arm on press, drag one control point on `moved` only, then release.
        listener.accept(new FallbackGestureEvent(FallbackGesturePhase.PRESSED, 1));
        moved.setGrid(moved.grid().withControlPoint(0, 2.0f, 1.0f));
        listener.accept(new FallbackGestureEvent(FallbackGesturePhase.RELEASED, 0));

        assertEquals(1, moved.replaceCalls.get(), "changed deformer must receive exactly one replaceGrid write");
        assertEquals(0, unchanged.replaceCalls.get(), "unchanged deformer must be skipped without replaceGrid");
        assertEquals(8.0f, moved.grid().controlPoints().get(1).x(), 1e-5f);
        assertEquals(1.0f, moved.grid().controlPoints().get(1).y(), 1e-5f);

        plugin.disable();
        assertTrue(fallbackClosed.get(), "disable() must close the fallback gesture registration");
    }

    private static PluginContext stubContext(
            final WarpAltMirrorParticipation participation, final List<FakeWarpDeformer> deformers) {
        final DisposableScope scope = new DisposableScope();
        final PluginLogger logger = (PluginLogger) Proxy.newProxyInstance(
                PluginLogger.class.getClassLoader(), new Class<?>[] {PluginLogger.class}, (p, m, a) -> null);
        final PluginServiceDirectory services = (PluginServiceDirectory) Proxy.newProxyInstance(
                PluginServiceDirectory.class.getClassLoader(),
                new Class<?>[] {PluginServiceDirectory.class},
                (p, m, a) -> {
                    if ("require".equals(m.getName()) && a[0] == WarpAltMirrorParticipation.class) {
                        return participation;
                    }
                    throw new UnsupportedOperationException("service unavailable: " + m.getName());
                });
        final List<WarpDeformer> warpProxies = new ArrayList<>();
        for (final FakeWarpDeformer fake : deformers) {
            warpProxies.add(fake.asProxy());
        }
        final WarpDeformers collection = (WarpDeformers) Proxy.newProxyInstance(
                WarpDeformers.class.getClassLoader(),
                new Class<?>[] {WarpDeformers.class},
                (p, m, a) -> "all".equals(m.getName()) ? warpProxies : null);
        final CubismModel model = (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (p, m, a) -> switch (m.getName()) {
                    case "openReadScope" -> (CubismModel.ReadScope) () -> {};
                    case "warpDeformers" -> collection;
                    default -> null;
                });
        final CubismModelAccess modelAccess = (CubismModelAccess) Proxy.newProxyInstance(
                CubismModelAccess.class.getClassLoader(),
                new Class<?>[] {CubismModelAccess.class},
                (p, m, a) -> "active".equals(m.getName()) ? model : null);
        final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (p, m, a) -> "model".equals(m.getName()) ? modelAccess : null);
        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (p, m, a) -> switch (m.getName()) {
                    case "logger" -> logger;
                    case "services" -> services;
                    case "disposableScope" -> scope;
                    case "cubism" -> cubism;
                    default -> null;
                });
    }

    private static final class FakeWarpDeformer {
        private final DeformerId id;
        private WarpGrid grid;
        private final AtomicInteger replaceCalls = new AtomicInteger();

        private FakeWarpDeformer(final String id, final WarpGrid grid) {
            this.id = new DeformerId(id);
            this.grid = grid;
        }

        private WarpGrid grid() {
            return grid;
        }

        private void setGrid(final WarpGrid next) {
            this.grid = next;
        }

        private WarpDeformer asProxy() {
            return (WarpDeformer) Proxy.newProxyInstance(
                    WarpDeformer.class.getClassLoader(),
                    new Class<?>[] {WarpDeformer.class},
                    (p, m, a) -> switch (m.getName()) {
                        case "id" -> id;
                        case "grid" -> grid;
                        case "replaceGrid" -> {
                            replaceCalls.incrementAndGet();
                            grid = (WarpGrid) a[0];
                            yield null;
                        }
                        default -> null;
                    });
        }
    }
}
