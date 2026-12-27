package dev.turboism.adapter.cubism.editor;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.model.ModelTemplateLifecycleEvents;
import dev.turboism.adapter.cubism.editor.physics.PhysicsBakeLifecycleEvents;
import dev.turboism.adapter.cubism.editor.physics.PhysicsSettingsLifecycleEvents;
import dev.turboism.adapter.cubism.editor.texture.PsdTextureReplaceLifecycleEvents;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.event.ModelTemplateLifecycleEvent;
import dev.turboism.sdk.cubism.event.PhysicsBakeLifecycleEvent;
import dev.turboism.sdk.cubism.event.PhysicsSettingsLifecycleEvent;
import dev.turboism.sdk.cubism.event.PsdTextureReplaceLifecycleEvent;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/**
 * Verifies the Phase 2 domain lifecycle event publishers ({@link PhysicsSettingsLifecycleEvents},
 * {@link PhysicsBakeLifecycleEvents}, {@link ModelTemplateLifecycleEvents}, and
 * {@link PsdTextureReplaceLifecycleEvents}) end-to-end through {@link RuntimeEventBroker}.
 */
final class Phase2DomainLifecycleEventsTest {

    @Test
    void physicsSettingsLifecycleEventsHonorVetoAndEmitSuccessAndFailurePhases() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.physics-settings.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<PhysicsSettingsLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean veto = new AtomicBoolean(true);
            final CountDownLatch afterLatch = new CountDownLatch(2);
            bus.subscribe(PhysicsSettingsLifecycleEvent.BeforeVeto.class, e -> {
                recorded.add(e);
                if (veto.get()) {
                    e.cancel("physics-blocked");
                }
            });
            bus.subscribe(PhysicsSettingsLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.On.class, recorded::add);
            bus.subscribe(PhysicsSettingsLifecycleEvent.After.class, e -> {
                recorded.add(e);
                afterLatch.countDown();
            });

            final PhysicsSettingsLifecycleEvents publisher = new PhysicsSettingsLifecycleEvents();
            publisher.attachEventBroker(broker);
            assertEquals(
                    Optional.of("physics-blocked"),
                    publisher.veto(PhysicsSettingsLifecycleEvent.Operation.REPLACE, "model-1", 3, 60));
            assertEquals(1, recorded.size());

            veto.set(false);
            assertTrue(publisher
                    .veto(PhysicsSettingsLifecycleEvent.Operation.REPLACE, "model-1", 3, 60)
                    .isEmpty());
            publisher.before(PhysicsSettingsLifecycleEvent.Operation.REPLACE, "model-1", 3, 60);
            publisher.on(PhysicsSettingsLifecycleEvent.Operation.REPLACE, "model-1", 3, 60);
            publisher.after(PhysicsSettingsLifecycleEvent.Operation.REPLACE, "model-1", 3, 60, true);

            publisher.before(PhysicsSettingsLifecycleEvent.Operation.REPLACE, "model-1", 3, 60);
            publisher.after(PhysicsSettingsLifecycleEvent.Operation.REPLACE, "model-1", 3, 60, false);

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(
                    2,
                    recorded.stream()
                            .filter(PhysicsSettingsLifecycleEvent.Before.class::isInstance)
                            .count());
            assertEquals(
                    1,
                    recorded.stream()
                            .filter(PhysicsSettingsLifecycleEvent.On.class::isInstance)
                            .count());
            final List<PhysicsSettingsLifecycleEvent.After> afters = recorded.stream()
                    .filter(PhysicsSettingsLifecycleEvent.After.class::isInstance)
                    .map(PhysicsSettingsLifecycleEvent.After.class::cast)
                    .toList();
            assertTrue(afters.get(0).succeeded());
            assertFalse(afters.get(1).succeeded());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void physicsBakeLifecycleEventsHonorVetoAndEmitSuccessAndFailurePhases() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.physics-bake.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<PhysicsBakeLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean veto = new AtomicBoolean(true);
            final CountDownLatch afterLatch = new CountDownLatch(2);
            bus.subscribe(PhysicsBakeLifecycleEvent.BeforeVeto.class, e -> {
                recorded.add(e);
                if (veto.get()) {
                    e.cancel("bake-blocked");
                }
            });
            bus.subscribe(PhysicsBakeLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(PhysicsBakeLifecycleEvent.On.class, recorded::add);
            bus.subscribe(PhysicsBakeLifecycleEvent.After.class, e -> {
                recorded.add(e);
                afterLatch.countDown();
            });

            final PhysicsBakeLifecycleEvents publisher = new PhysicsBakeLifecycleEvents();
            publisher.attachEventBroker(broker);
            assertEquals(
                    Optional.of("bake-blocked"),
                    publisher.veto(PhysicsBakeLifecycleEvent.Mode.ASYNC, "model-1", Optional.of("Scene1")));
            assertEquals(1, recorded.size());

            veto.set(false);
            assertTrue(publisher
                    .veto(PhysicsBakeLifecycleEvent.Mode.SYNC, "model-1", Optional.of("Scene1"))
                    .isEmpty());
            publisher.before(PhysicsBakeLifecycleEvent.Mode.SYNC, "model-1", Optional.of("Scene1"));
            publisher.on(PhysicsBakeLifecycleEvent.Mode.SYNC, "model-1", Optional.of("Scene1"), 4, 120);
            publisher.after(PhysicsBakeLifecycleEvent.Mode.SYNC, "model-1", Optional.of("Scene1"), true, 4, 120);

            // Failure/cleanup path emits After(succeeded=false) without any BeforeVeto.
            publisher.before(PhysicsBakeLifecycleEvent.Mode.ASYNC, "model-1", Optional.empty());
            publisher.after(PhysicsBakeLifecycleEvent.Mode.ASYNC, "model-1", Optional.empty(), false, 0, 0);

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(
                    2,
                    recorded.stream()
                            .filter(PhysicsBakeLifecycleEvent.BeforeVeto.class::isInstance)
                            .count());
            assertEquals(
                    1,
                    recorded.stream()
                            .filter(PhysicsBakeLifecycleEvent.On.class::isInstance)
                            .count());
            final List<PhysicsBakeLifecycleEvent.After> afters = recorded.stream()
                    .filter(PhysicsBakeLifecycleEvent.After.class::isInstance)
                    .map(PhysicsBakeLifecycleEvent.After.class::cast)
                    .toList();
            assertTrue(afters.get(0).succeeded());
            assertEquals(4, afters.get(0).bakedParameterCount());
            assertEquals(120, afters.get(0).totalKeyframesWritten());
            assertFalse(afters.get(1).succeeded());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void modelTemplateLifecycleEventsHonorVetoAndEmitSuccessAndFailurePhases() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.model-template.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<ModelTemplateLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean veto = new AtomicBoolean(true);
            final CountDownLatch afterLatch = new CountDownLatch(2);
            bus.subscribe(ModelTemplateLifecycleEvent.BeforeVeto.class, e -> {
                recorded.add(e);
                if (veto.get()) {
                    e.cancel("template-blocked");
                }
            });
            bus.subscribe(ModelTemplateLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(ModelTemplateLifecycleEvent.On.class, recorded::add);
            bus.subscribe(ModelTemplateLifecycleEvent.After.class, e -> {
                recorded.add(e);
                afterLatch.countDown();
            });

            final ModelTemplateLifecycleEvents publisher = new ModelTemplateLifecycleEvents();
            publisher.attachEventBroker(broker);
            assertEquals(
                    Optional.of("template-blocked"),
                    publisher.veto(ModelTemplateLifecycleEvent.Operation.APPLY, "tpl-1"));
            assertEquals(1, recorded.size());

            veto.set(false);
            assertTrue(publisher
                    .veto(ModelTemplateLifecycleEvent.Operation.CREATE, "tpl-2")
                    .isEmpty());
            publisher.before(ModelTemplateLifecycleEvent.Operation.CREATE, "tpl-2");
            publisher.on(ModelTemplateLifecycleEvent.Operation.CREATE, "tpl-2");
            publisher.after(ModelTemplateLifecycleEvent.Operation.CREATE, "tpl-2", true);

            publisher.before(ModelTemplateLifecycleEvent.Operation.DELETE, "tpl-2");
            publisher.after(ModelTemplateLifecycleEvent.Operation.DELETE, "tpl-2", false);

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(
                    1,
                    recorded.stream()
                            .filter(ModelTemplateLifecycleEvent.On.class::isInstance)
                            .count());
            final List<ModelTemplateLifecycleEvent.After> afters = recorded.stream()
                    .filter(ModelTemplateLifecycleEvent.After.class::isInstance)
                    .map(ModelTemplateLifecycleEvent.After.class::cast)
                    .toList();
            assertTrue(afters.get(0).succeeded());
            assertFalse(afters.get(1).succeeded());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void psdTextureReplaceLifecycleEventsHonorVetoAndEmitSuccessAndFailurePhases() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("test.psd-replace.lifecycle");
            owner.activate();
            final PluginEventBus bus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());
            final List<PsdTextureReplaceLifecycleEvent> recorded = new CopyOnWriteArrayList<>();
            final AtomicBoolean veto = new AtomicBoolean(true);
            final CountDownLatch afterLatch = new CountDownLatch(2);
            bus.subscribe(PsdTextureReplaceLifecycleEvent.BeforeVeto.class, e -> {
                recorded.add(e);
                if (veto.get()) {
                    e.cancel("psd-blocked");
                }
            });
            bus.subscribe(PsdTextureReplaceLifecycleEvent.Before.class, recorded::add);
            bus.subscribe(PsdTextureReplaceLifecycleEvent.On.class, recorded::add);
            bus.subscribe(PsdTextureReplaceLifecycleEvent.After.class, e -> {
                recorded.add(e);
                afterLatch.countDown();
            });

            final PsdTextureReplaceLifecycleEvents publisher = new PsdTextureReplaceLifecycleEvents();
            publisher.attachEventBroker(broker);
            final RawImageId rawId = new RawImageId("raw-1");
            assertEquals(
                    Optional.of("psd-blocked"),
                    publisher.veto(
                            PsdTextureReplaceLifecycleEvent.Operation.REPLACE_WITH_STAGED_PSD,
                            "model-1",
                            rawId,
                            "hero.psd"));
            assertEquals(1, recorded.size());

            veto.set(false);
            assertTrue(publisher
                    .veto(
                            PsdTextureReplaceLifecycleEvent.Operation.REPLACE_WITH_STAGED_PSD,
                            "model-1",
                            rawId,
                            "hero.psd")
                    .isEmpty());
            publisher.before(
                    PsdTextureReplaceLifecycleEvent.Operation.REPLACE_WITH_STAGED_PSD, "model-1", rawId, "hero.psd");
            publisher.on(
                    PsdTextureReplaceLifecycleEvent.Operation.REPLACE_WITH_STAGED_PSD,
                    "model-1",
                    rawId,
                    "hero.psd",
                    Optional.of(new RawImageId("raw-2")));
            publisher.after(
                    PsdTextureReplaceLifecycleEvent.Operation.REPLACE_WITH_STAGED_PSD,
                    "model-1",
                    rawId,
                    "hero.psd",
                    true,
                    "OK");

            publisher.before(
                    PsdTextureReplaceLifecycleEvent.Operation.REPLACE_WITH_STAGED_PSD, "model-1", rawId, "hero.psd");
            publisher.after(
                    PsdTextureReplaceLifecycleEvent.Operation.REPLACE_WITH_STAGED_PSD,
                    "model-1",
                    rawId,
                    "hero.psd",
                    false,
                    "FAILED");

            assertTrue(afterLatch.await(5, TimeUnit.SECONDS));
            assertEquals(
                    1,
                    recorded.stream()
                            .filter(PsdTextureReplaceLifecycleEvent.On.class::isInstance)
                            .count());
            final List<PsdTextureReplaceLifecycleEvent.After> afters = recorded.stream()
                    .filter(PsdTextureReplaceLifecycleEvent.After.class::isInstance)
                    .map(PsdTextureReplaceLifecycleEvent.After.class::cast)
                    .toList();
            assertTrue(afters.get(0).succeeded());
            assertEquals("OK", afters.get(0).statusCode());
            assertFalse(afters.get(1).succeeded());
            assertEquals("FAILED", afters.get(1).statusCode());
        } finally {
            scheduler.shutdown();
        }
    }
}
