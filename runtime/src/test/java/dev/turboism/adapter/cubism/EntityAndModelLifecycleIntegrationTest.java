package dev.turboism.adapter.cubism;

import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.FIXED_CLOCK;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.emptySource;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.readPermission;
import static dev.turboism.adapter.cubism.CubismFacadeTestFixtures.writePermission;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.textureatlas.TextureAtlasLayoutCoordinator;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.model.AlphaComposition;
import dev.turboism.sdk.cubism.model.ArtMeshSmoothingSettings;
import dev.turboism.sdk.cubism.model.AutoMeshPresetCatalog;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.ColorComposition;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.ModelEditLevel;
import dev.turboism.sdk.cubism.model.ModelTargetVersion;
import dev.turboism.sdk.cubism.model.NativeAutoMeshOptions;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.modeling.EntityRenderingPropertyLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.ModelSettingsLifecycleEvent;
import dev.turboism.sdk.cubism.modeling.PartLockEvent;
import dev.turboism.sdk.cubism.modeling.PartVisibilityEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * End-to-end integration tests covering all 34 write paths across {@link PartVisibilityEvent},
 * {@link PartLockEvent}, {@link EntityRenderingPropertyLifecycleEvent} (28 writes), and
 * {@link ModelSettingsLifecycleEvent} (4 writes) through {@link CubismFacadeImpl}.
 */
final class EntityAndModelLifecycleIntegrationTest {

    private static final Color RED = new Color(1.0f, 0.0f, 0.0f, 1.0f);

    @Test
    void partVisibilityAndLockSupportTransformVetoReentrancyAndPostCloseRejection() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (PartLifecycleCoordinator partLifecycle = new PartLifecycleCoordinator();
                EditorObjectLifecycleCoordinator editorLifecycle = new EditorObjectLifecycleCoordinator()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            partLifecycle.attachEventBroker(broker);
            editorLifecycle.attachEventBroker(broker);

            final AtomicBoolean visibleState = new AtomicBoolean(true);
            final AtomicBoolean lockedState = new AtomicBoolean(false);
            final Part rawPart = proxyPart("PartVisLock", visibleState, lockedState, new CopyOnWriteArrayList<>());
            final CubismFacadeImpl facade = buildFacade(
                    proxyModel("Model1", rawPart, null, null, null, null, new CopyOnWriteArrayList<>()),
                    partLifecycle,
                    editorLifecycle);

            final AtomicBoolean veto = new AtomicBoolean(false);
            final AtomicBoolean triggerReentrant = new AtomicBoolean(false);
            final AtomicReference<Throwable> reentrantError = new AtomicReference<>();
            final AtomicReference<PartVisibilityEvent.Before> leakedVis = new AtomicReference<>();
            final AtomicReference<PartLockEvent.Before> leakedLock = new AtomicReference<>();
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicReference<CountDownLatch> latch = new AtomicReference<>(new CountDownLatch(2));

            final RuntimeEventBroker.Owner owner = broker.admit("integration.part.vislock");
            final Part part = facade.model().active().parts().find(new PartId("PartVisLock"));

            broker.subscribe(owner.key(), PartVisibilityEvent.Before.class, event -> {
                leakedVis.set(event);
                phases.add("vis:before:" + event.requestedVisible());
                if (triggerReentrant.get()) {
                    try {
                        part.setVisible(true);
                    } catch (Throwable t) {
                        reentrantError.set(t);
                    }
                    return;
                }
                if (veto.get()) {
                    event.cancel("vis-vetoed");
                }
            });
            broker.subscribe(owner.key(), PartVisibilityEvent.On.class, event -> {
                phases.add("vis:on:" + event.oldVisible() + "->" + event.newVisible());
                latch.get().countDown();
            });
            broker.subscribe(owner.key(), PartVisibilityEvent.After.class, event -> {
                phases.add("vis:after:" + event.finalVisible());
                latch.get().countDown();
            });
            broker.subscribe(owner.key(), PartLockEvent.Before.class, event -> {
                leakedLock.set(event);
                phases.add("lock:before:" + event.requestedLocked());
                if (veto.get()) {
                    event.cancel("lock-vetoed");
                }
            });
            broker.subscribe(owner.key(), PartLockEvent.On.class, event -> {
                phases.add("lock:on:" + event.oldLocked() + "->" + event.newLocked());
                latch.get().countDown();
            });
            broker.subscribe(owner.key(), PartLockEvent.After.class, event -> {
                phases.add("lock:after:" + event.finalLocked());
                latch.get().countDown();
            });
            owner.activate();

            // Allowed path
            part.setVisible(false);
            assertTrue(latch.get().await(5, TimeUnit.SECONDS), "Expected visibility On/After events, got " + phases);
            latch.set(new CountDownLatch(2));
            part.setLocked(true);
            assertTrue(latch.get().await(5, TimeUnit.SECONDS), "Expected lock On/After events, got " + phases);
            assertFalse(visibleState.get());
            assertTrue(lockedState.get());
            assertEquals(
                    List.of(
                            "vis:before:false",
                            "vis:on:true->false",
                            "vis:after:false",
                            "lock:before:true",
                            "lock:on:false->true",
                            "lock:after:true"),
                    phases);
            assertThrows(IllegalStateException.class, () -> leakedVis.get().cancel("too-late"));
            assertThrows(IllegalStateException.class, () -> leakedLock.get().cancel("too-late"));

            // Veto path
            phases.clear();
            veto.set(true);
            part.setVisible(true);
            part.setLocked(false);
            assertFalse(visibleState.get());
            assertTrue(lockedState.get());
            assertEquals(List.of("vis:before:true", "lock:before:false"), phases);

            // Reentrancy rejection
            veto.set(false);
            triggerReentrant.set(true);
            part.setVisible(true);
            assertTrue(
                    reentrantError.get() instanceof IllegalStateException,
                    () -> "Expected IllegalStateException on reentrant setVisible, got " + reentrantError.get());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void allTwentyEightEntityRenderingPropertyWritesFollowFourPhaseContractAndRespectVeto() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (PartLifecycleCoordinator partLifecycle = new PartLifecycleCoordinator();
                EditorObjectLifecycleCoordinator editorLifecycle = new EditorObjectLifecycleCoordinator()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            partLifecycle.attachEventBroker(broker);
            editorLifecycle.attachEventBroker(broker);

            final List<String> hostCalls = new CopyOnWriteArrayList<>();
            final Part rawPart = proxyPart("Part1", new AtomicBoolean(true), new AtomicBoolean(false), hostCalls);
            final Drawable rawDrawable = proxyDrawable("Mesh1", hostCalls);
            final Deformer rawDeformer = proxyDeformer("Def1", hostCalls);
            final WarpDeformer rawWarp = proxyWarpDeformer("Warp1", hostCalls);
            final AutoMeshPresetCatalog rawPresets = proxyAutoMeshPresets(hostCalls);
            final CubismModel rawModel =
                    proxyModel("Model1", rawPart, rawDrawable, rawDeformer, rawWarp, rawPresets, hostCalls);

            final CubismFacadeImpl facade = buildFacade(rawModel, partLifecycle, editorLifecycle);
            final CubismModel model = facade.model().active();
            final Part part = model.parts().find(new PartId("Part1"));
            final Drawable drawable = model.drawables().find(new ArtMeshId("Mesh1"));
            final Deformer deformer = model.deformers().find(new DeformerId("Def1"));
            final WarpDeformer warp = (WarpDeformer) model.deformers().find(new DeformerId("Warp1"));

            final List<WriteCase> all28 = List.of(
                    // 12 Part writes
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.PART,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_SHORT_NAME,
                            "Part1",
                            () -> part.setShortName(Optional.of("P1"))),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.PART,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_EDIT_COLOR,
                            "Part1",
                            () -> part.setEditColor(Optional.of(RED))),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.PART,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_SKETCH,
                            "Part1",
                            () -> part.setSketch(true)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.PART,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_DEFAULT_ORDER,
                            "Part1",
                            () -> part.setDefaultOrder(500)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.PART,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_MASK_IDS,
                            "Part1",
                            () -> part.setMaskIds(List.of(new ArtMeshId("Mesh1")))),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.PART,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_ALPHA_COMPOSITION,
                            "Part1",
                            () -> part.setAlphaComposition(AlphaComposition.OVER)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.PART,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_USE_OFFSCREEN,
                            "Part1",
                            () -> part.setUseOffscreen(true)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.PART,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_INVERT_CLIPPING_MASK,
                            "Part1",
                            () -> part.setInvertClippingMask(true)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.PART,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_ENABLE_DRAW_ORDER_GROUP,
                            "Part1",
                            () -> part.setEnableDrawOrderGroup(true)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.PART,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_MULTIPLY_COLOR,
                            "Part1",
                            () -> part.setMultiplyColor(RED)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.PART,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_SCREEN_COLOR,
                            "Part1",
                            () -> part.setScreenColor(RED)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.PART,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_COLOR_COMPOSITION,
                            "Part1",
                            () -> part.setColorComposition(ColorComposition.ADD)),
                    // 12 Drawable writes
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_CLIPPING_MASK_IDS,
                            "Mesh1",
                            () -> drawable.setClippingMaskIds(List.of(new ArtMeshId("Mesh1")))),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_INVERTED_MASK,
                            "Mesh1",
                            () -> drawable.setInvertedMask(true)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_DRAW_ORDER,
                            "Mesh1",
                            () -> drawable.setDrawOrder(500)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_CULLING,
                            "Mesh1",
                            () -> drawable.setCulling(true)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_USER_DATA,
                            "Mesh1",
                            () -> drawable.setUserData("tag")),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_SMOOTHING,
                            "Mesh1",
                            () -> drawable.setSmoothing(new ArtMeshSmoothingSettings(true, 2, false))),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_MESH_LOCKED,
                            "Mesh1",
                            () -> drawable.setMeshLocked(true)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_MULTIPLY_COLOR,
                            "Mesh1",
                            () -> drawable.setMultiplyColor(RED)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_SCREEN_COLOR,
                            "Mesh1",
                            () -> drawable.setScreenColor(RED)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_COLOR_COMPOSITION,
                            "Mesh1",
                            () -> drawable.setColorComposition(ColorComposition.MULTIPLY)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_ALPHA_COMPOSITION,
                            "Mesh1",
                            () -> drawable.setAlphaComposition(AlphaComposition.OVER)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_STORED_AUTO_MESH_OPTIONS,
                            "Mesh1",
                            () -> drawable.setStoredAutoMeshOptions(NativeAutoMeshOptions.standard())),
                    // 1 AutoMeshPresets write (must not trigger updateMesh)
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.DRAWABLE,
                            EntityRenderingPropertyLifecycleEvent.Operation.APPLY_AUTO_MESH_PRESET,
                            "Mesh1",
                            () -> model.autoMeshPresets().applyTo(drawable, "Standard")),
                    // 3 Deformer / WarpDeformer writes
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.DEFORMER,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_MULTIPLY_COLOR,
                            "Def1",
                            () -> deformer.setMultiplyColor(RED)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.DEFORMER,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_SCREEN_COLOR,
                            "Def1",
                            () -> deformer.setScreenColor(RED)),
                    new WriteCase(
                            EntityRenderingPropertyLifecycleEvent.EntityKind.DEFORMER,
                            EntityRenderingPropertyLifecycleEvent.Operation.SET_GLOBAL_BEZIER_EDIT_TYPE,
                            "Warp1",
                            () -> warp.setGlobalBezierEditType(WarpDeformer.BezierEditType.SMOOTH_1)));
            assertEquals(28, all28.size());

            final AtomicBoolean veto = new AtomicBoolean(false);
            final AtomicReference<EntityRenderingPropertyLifecycleEvent.BeforeVeto> lastBeforeVeto =
                    new AtomicReference<>();
            final List<String> events = new CopyOnWriteArrayList<>();
            final AtomicInteger semanticEvents = new AtomicInteger();
            final AtomicReference<CountDownLatch> latch = new AtomicReference<>();

            final RuntimeEventBroker.Owner owner = broker.admit("integration.entity.props");
            broker.subscribe(owner.key(), EntityRenderingPropertyLifecycleEvent.BeforeVeto.class, e -> {
                lastBeforeVeto.set(e);
                events.add("veto:" + e.entityKind() + ":" + e.operation() + ":" + e.targetId());
                if (veto.get()) {
                    e.cancel("blocked");
                }
            });
            broker.subscribe(owner.key(), EntityRenderingPropertyLifecycleEvent.Before.class, e -> {
                events.add("before:" + e.entityKind() + ":" + e.operation() + ":" + e.targetId());
            });
            broker.subscribe(owner.key(), EntityRenderingPropertyLifecycleEvent.On.class, e -> {
                events.add("on:" + e.entityKind() + ":" + e.operation() + ":" + e.targetId());
                latch.get().countDown();
            });
            broker.subscribe(owner.key(), EntityRenderingPropertyLifecycleEvent.After.class, e -> {
                assertTrue(e.succeeded());
                assertTrue(e.durationNanos() >= 0L);
                events.add("after:" + e.entityKind() + ":" + e.operation() + ":" + e.targetId());
                latch.get().countDown();
            });
            broker.subscribe(
                    owner.key(),
                    CubismOperationLifecycleEvent.Before.class,
                    ignored -> semanticEvents.incrementAndGet());
            owner.activate();

            // 1) Allowed pass for all 28 writes
            for (final WriteCase writeCase : all28) {
                events.clear();
                hostCalls.clear();
                latch.set(new CountDownLatch(2));
                writeCase.action().run();
                assertTrue(
                        latch.get().await(5, TimeUnit.SECONDS),
                        () -> "Missing On/After for " + writeCase.kind() + "/" + writeCase.operation());
                final String key = writeCase.kind() + ":" + writeCase.operation() + ":" + writeCase.targetId();
                assertEquals(List.of("veto:" + key, "before:" + key, "on:" + key, "after:" + key), events);
                assertFalse(hostCalls.isEmpty(), () -> "Expected host write for " + key);
                assertFalse(
                        hostCalls.contains("updateMesh"), "autoMeshPresets().applyTo() must not trigger updateMesh");
                assertThrows(
                        IllegalStateException.class, () -> lastBeforeVeto.get().cancel("post-close"));
            }

            // 2) Veto pass for all 28 writes
            veto.set(true);
            for (final WriteCase writeCase : all28) {
                events.clear();
                hostCalls.clear();
                semanticEvents.set(0);
                writeCase.action().run();
                final String key = writeCase.kind() + ":" + writeCase.operation() + ":" + writeCase.targetId();
                assertEquals(List.of("veto:" + key), events, "Veto must suppress Before/On/After for " + key);
                assertTrue(hostCalls.isEmpty(), "Veto must abort host write for " + key + "; got " + hostCalls);
                assertEquals(0, semanticEvents.get(), "Veto must suppress CubismOperationLifecycleEvent for " + key);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void allFourModelSettingsWritesFollowFourPhaseContractAndRespectVeto() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try (PartLifecycleCoordinator partLifecycle = new PartLifecycleCoordinator();
                EditorObjectLifecycleCoordinator editorLifecycle = new EditorObjectLifecycleCoordinator()) {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            partLifecycle.attachEventBroker(broker);
            editorLifecycle.attachEventBroker(broker);

            final List<String> hostCalls = new CopyOnWriteArrayList<>();
            final CubismModel rawModel = proxyModel("ModelA", null, null, null, null, null, hostCalls);
            final CubismFacadeImpl facade = buildFacade(rawModel, partLifecycle, editorLifecycle);
            final CubismModel model = facade.model().active();

            final List<SettingsCase> all4 = List.of(
                    new SettingsCase(
                            ModelSettingsLifecycleEvent.Operation.SET_NAME, "ModelA", () -> model.setName("ModelB")),
                    new SettingsCase(
                            ModelSettingsLifecycleEvent.Operation.SET_DEFAULT_KEYFORM_LOCKED,
                            "ModelA",
                            () -> model.setDefaultKeyformLocked(true)),
                    new SettingsCase(
                            ModelSettingsLifecycleEvent.Operation.SET_EDIT_LEVEL,
                            "ModelA",
                            () -> model.setEditLevel(ModelEditLevel.LEVEL_2)),
                    new SettingsCase(
                            ModelSettingsLifecycleEvent.Operation.SET_TARGET_VERSION,
                            "ModelA",
                            () -> model.setTargetVersion(ModelTargetVersion.CUBISM_5_0)));

            final AtomicBoolean veto = new AtomicBoolean(false);
            final AtomicReference<ModelSettingsLifecycleEvent.BeforeVeto> lastBeforeVeto = new AtomicReference<>();
            final List<String> events = new CopyOnWriteArrayList<>();
            final AtomicInteger semanticEvents = new AtomicInteger();
            final AtomicReference<CountDownLatch> latch = new AtomicReference<>();

            final RuntimeEventBroker.Owner owner = broker.admit("integration.model.settings");
            broker.subscribe(owner.key(), ModelSettingsLifecycleEvent.BeforeVeto.class, e -> {
                lastBeforeVeto.set(e);
                events.add("veto:" + e.operation() + ":" + e.targetId());
                if (veto.get()) {
                    e.cancel("settings-blocked");
                }
            });
            broker.subscribe(owner.key(), ModelSettingsLifecycleEvent.Before.class, e -> {
                events.add("before:" + e.operation() + ":" + e.targetId());
            });
            broker.subscribe(owner.key(), ModelSettingsLifecycleEvent.On.class, e -> {
                events.add("on:" + e.operation() + ":" + e.targetId());
                latch.get().countDown();
            });
            broker.subscribe(owner.key(), ModelSettingsLifecycleEvent.After.class, e -> {
                assertTrue(e.succeeded());
                assertTrue(e.durationNanos() >= 0L);
                events.add("after:" + e.operation() + ":" + e.targetId());
                latch.get().countDown();
            });
            broker.subscribe(
                    owner.key(),
                    CubismOperationLifecycleEvent.Before.class,
                    ignored -> semanticEvents.incrementAndGet());
            owner.activate();

            for (final SettingsCase settingsCase : all4) {
                events.clear();
                hostCalls.clear();
                latch.set(new CountDownLatch(2));
                settingsCase.action().run();
                assertTrue(latch.get().await(5, TimeUnit.SECONDS));
                final String key = settingsCase.operation() + ":" + settingsCase.targetId();
                assertEquals(List.of("veto:" + key, "before:" + key, "on:" + key, "after:" + key), events);
                assertFalse(hostCalls.isEmpty());
                assertThrows(
                        IllegalStateException.class, () -> lastBeforeVeto.get().cancel("post-close"));
            }

            veto.set(true);
            for (final SettingsCase settingsCase : all4) {
                events.clear();
                hostCalls.clear();
                semanticEvents.set(0);
                settingsCase.action().run();
                final String key = settingsCase.operation() + ":" + settingsCase.targetId();
                assertEquals(List.of("veto:" + key), events);
                assertTrue(hostCalls.isEmpty());
                assertEquals(0, semanticEvents.get());
            }
        } finally {
            scheduler.shutdown();
        }
    }

    private static CubismFacadeImpl buildFacade(
            final CubismModel delegate,
            final PartLifecycleCoordinator partLifecycle,
            final EditorObjectLifecycleCoordinator editorLifecycle) {
        return CubismFacadeImpl.builder(
                        emptySource(),
                        new CubismPermissionGate(
                                "plugin.demo",
                                List.of(readPermission(true), writePermission(true)),
                                ignored -> {},
                                FIXED_CLOCK))
                .modelAccess((CubismModelAccess) () -> delegate)
                .parameterLifecycle(new ParameterLifecycleCoordinator())
                .partLifecycle(partLifecycle)
                .textureAtlasLayouts(new TextureAtlasLayoutCoordinator())
                .editorObjectLifecycle(editorLifecycle)
                .activeScope(() -> true)
                .build();
    }

    private static CubismModel proxyModel(
            final String modelName,
            final Part part,
            final Drawable drawable,
            final Deformer deformer,
            final WarpDeformer warpDeformer,
            final AutoMeshPresetCatalog presets,
            final List<String> hostCalls) {
        final Parts parts = (Parts) Proxy.newProxyInstance(
                Parts.class.getClassLoader(), new Class<?>[] {Parts.class}, (p, m, a) -> {
                    if ("find".equals(m.getName())) {
                        return part;
                    }
                    if ("all".equals(m.getName())) {
                        return part == null ? List.of() : List.of(part);
                    }
                    throw new UnsupportedOperationException(m.getName());
                });
        final Drawables drawables = (Drawables) Proxy.newProxyInstance(
                Drawables.class.getClassLoader(), new Class<?>[] {Drawables.class}, (p, m, a) -> {
                    if ("find".equals(m.getName())) {
                        return drawable;
                    }
                    if ("all".equals(m.getName())) {
                        return drawable == null ? List.of() : List.of(drawable);
                    }
                    throw new UnsupportedOperationException(m.getName());
                });
        final Deformers deformers = (Deformers) Proxy.newProxyInstance(
                Deformers.class.getClassLoader(), new Class<?>[] {Deformers.class}, (p, m, a) -> {
                    if ("find".equals(m.getName())) {
                        final DeformerId id = (DeformerId) a[0];
                        if (warpDeformer != null && warpDeformer.id().equals(id)) {
                            return warpDeformer;
                        }
                        return deformer;
                    }
                    throw new UnsupportedOperationException(m.getName());
                });
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(), new Class<?>[] {CubismModel.class}, (p, m, a) -> {
                    return switch (m.getName()) {
                        case "id" -> new ModelId(modelName);
                        case "name" -> modelName;
                        case "defaultKeyformLocked" -> false;
                        case "editLevel" -> ModelEditLevel.LEVEL_2;
                        case "targetVersion" -> Optional.of(ModelTargetVersion.CUBISM_4_0);
                        case "parts" -> parts;
                        case "drawables" -> drawables;
                        case "deformers" -> deformers;
                        case "autoMeshPresets" -> presets;
                        case "setName", "setDefaultKeyformLocked", "setEditLevel", "setTargetVersion" -> {
                            hostCalls.add(m.getName());
                            yield null;
                        }
                        default -> throw new UnsupportedOperationException(m.getName());
                    };
                });
    }

    private static Part proxyPart(
            final String id, final AtomicBoolean visible, final AtomicBoolean locked, final List<String> hostCalls) {
        return (Part) Proxy.newProxyInstance(Part.class.getClassLoader(), new Class<?>[] {Part.class}, (p, m, a) -> {
            return switch (m.getName()) {
                case "id" -> new PartId(id);
                case "name" -> id;
                case "getOpacity" -> 1.0f;
                case "parentIndex" -> -1;
                case "visible" -> visible.get();
                case "locked" -> locked.get();
                case "setVisible" -> {
                    visible.set((Boolean) a[0]);
                    hostCalls.add("setVisible");
                    yield null;
                }
                case "setLocked" -> {
                    locked.set((Boolean) a[0]);
                    hostCalls.add("setLocked");
                    yield null;
                }
                default -> {
                    if (m.getName().startsWith("set")) {
                        hostCalls.add(m.getName());
                        yield m.getReturnType() == boolean.class ? Boolean.TRUE : null;
                    }
                    throw new UnsupportedOperationException(m.getName());
                }
            };
        });
    }

    private static Drawable proxyDrawable(final String id, final List<String> hostCalls) {
        return (Drawable) Proxy.newProxyInstance(
                Drawable.class.getClassLoader(), new Class<?>[] {Drawable.class}, (p, m, a) -> {
                    return switch (m.getName()) {
                        case "id" -> new ArtMeshId(id);
                        case "smoothing" -> ArtMeshSmoothingSettings.disabled();
                        case "meshLocked" -> false;
                        case "storedAutoMeshOptions" -> NativeAutoMeshOptions.standard();
                        case "updateMesh" -> {
                            hostCalls.add("updateMesh");
                            yield null;
                        }
                        default -> {
                            if (m.getName().startsWith("set")) {
                                hostCalls.add(m.getName());
                                yield m.getReturnType() == boolean.class ? Boolean.TRUE : null;
                            }
                            throw new UnsupportedOperationException(m.getName());
                        }
                    };
                });
    }

    private static Deformer proxyDeformer(final String id, final List<String> hostCalls) {
        return (Deformer) Proxy.newProxyInstance(
                Deformer.class.getClassLoader(), new Class<?>[] {Deformer.class}, (p, m, a) -> {
                    if ("id".equals(m.getName())) {
                        return new DeformerId(id);
                    }
                    if (m.getName().startsWith("set")) {
                        hostCalls.add(m.getName());
                        return m.getReturnType() == boolean.class ? Boolean.TRUE : null;
                    }
                    throw new UnsupportedOperationException(m.getName());
                });
    }

    private static WarpDeformer proxyWarpDeformer(final String id, final List<String> hostCalls) {
        return (WarpDeformer) Proxy.newProxyInstance(
                WarpDeformer.class.getClassLoader(), new Class<?>[] {WarpDeformer.class}, (p, m, a) -> {
                    if ("id".equals(m.getName())) {
                        return new DeformerId(id);
                    }
                    if (m.getName().startsWith("set")) {
                        hostCalls.add(m.getName());
                        return m.getReturnType() == boolean.class ? Boolean.TRUE : null;
                    }
                    throw new UnsupportedOperationException(m.getName());
                });
    }

    private static AutoMeshPresetCatalog proxyAutoMeshPresets(final List<String> hostCalls) {
        return (AutoMeshPresetCatalog) Proxy.newProxyInstance(
                AutoMeshPresetCatalog.class.getClassLoader(),
                new Class<?>[] {AutoMeshPresetCatalog.class},
                (p, m, a) -> {
                    if ("applyTo".equals(m.getName())) {
                        hostCalls.add("applyTo");
                        return null;
                    }
                    throw new UnsupportedOperationException(m.getName());
                });
    }

    private record WriteCase(
            EntityRenderingPropertyLifecycleEvent.EntityKind kind,
            EntityRenderingPropertyLifecycleEvent.Operation operation,
            String targetId,
            Runnable action) {}

    private record SettingsCase(ModelSettingsLifecycleEvent.Operation operation, String targetId, Runnable action) {}
}
