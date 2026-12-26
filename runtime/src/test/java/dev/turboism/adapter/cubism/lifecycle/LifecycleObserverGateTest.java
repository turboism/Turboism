package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.event.DrawableGeometryEvent;
import dev.turboism.sdk.cubism.event.DrawableOpacityEvent;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.event.PartOpacityEvent;
import dev.turboism.sdk.cubism.event.WarpDeformerGridEvent;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.model.ArtMeshGeometry;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.Color;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.FloatSequence;
import dev.turboism.sdk.cubism.model.IntSequence;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.RotationDeformerForm;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.Stubs;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * Verifies the observer gate on the Drawable, Deformer and Part lifecycle coordinators: every
 * snapshot capture and pre- or post-write read-back is gated on the broker actually holding an
 * active subscriber for that lifecycle stage, so an unobserved batch write never constructs a
 * detached snapshot, never rescans the model for parent indices and never allocates an event.
 *
 * <p>The counters on the stubs are the observable broker interaction cost: {@code snapshotReads}
 * counts the O(P)/O(D) parent scans a {@code Detached*} capture performs on the host,
 * {@code *Reads} count the value read-backs that exist only to fill an event payload, and the
 * delivered-event lists count what the broker actually routed.
 */
class LifecycleObserverGateTest {

    @Test
    void zeroSubscriberDrawableWritesSkipEverySnapshotRead() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            try (DrawableLifecycleCoordinator coordinator = new DrawableLifecycleCoordinator()) {
                coordinator.attachEventBroker(broker);
                final CountingDrawable drawable = new CountingDrawable(0.4F, true, false, geometry(1.0F));

                coordinator.setOpacity(drawable, 0.8F, drawable::writeOpacity);
                coordinator.setVisible(drawable, false, drawable::writeVisible);
                coordinator.setLocked(drawable, true, drawable::writeLocked);
                coordinator.replaceGeometry(drawable, geometry(2.0F), drawable::writeGeometry);

                assertEquals(0.8F, drawable.writtenOpacity());
                assertFalse(drawable.writtenVisible());
                assertTrue(drawable.writtenLocked());
                assertEquals(geometry(2.0F), drawable.writtenGeometry());
                assertEquals(0, drawable.snapshotReads, "no detached snapshot may be captured");
                assertEquals(0, drawable.opacityReads, "no opacity read-back is observable");
                assertEquals(0, drawable.visibleReads, "no visibility read-back is observable");
                assertEquals(0, drawable.lockedReads, "no lock read-back is observable");
                assertEquals(0, drawable.geometryReads, "no geometry read-back is observable");
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void zeroSubscriberDeformerWritesSkipEverySnapshotRead() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            try (DeformerLifecycleCoordinator coordinator = new DeformerLifecycleCoordinator()) {
                coordinator.attachEventBroker(broker);
                final CountingWarpDeformer warp = new CountingWarpDeformer(0.3F, true, false, grid(0.0F));
                final CountingRotationDeformer rotation = new CountingRotationDeformer(10.0F, form(0.0F));

                coordinator.setOpacity(warp, 0.9F, warp::writeOpacity);
                coordinator.setVisible(warp, false, warp::writeVisible);
                coordinator.setLocked(warp, true, warp::writeLocked);
                coordinator.replaceGrid(warp, grid(2.0F), warp::writeGrid);
                coordinator.setBaseAngle(rotation, 45.0F, rotation::writeAngle);
                coordinator.replaceForm(rotation, form(15.0F), rotation::writeForm);

                assertEquals(0.9F, warp.writtenOpacity());
                assertFalse(warp.writtenVisible());
                assertTrue(warp.writtenLocked());
                assertEquals(grid(2.0F), warp.writtenGrid());
                assertEquals(45.0F, rotation.writtenAngle());
                assertEquals(form(15.0F), rotation.writtenForm());
                assertEquals(0, warp.snapshotReads, "no detached Warp Deformer snapshot may be captured");
                assertEquals(0, warp.opacityReads, "no opacity read-back is observable");
                assertEquals(0, warp.visibleReads, "no visibility read-back is observable");
                assertEquals(0, warp.lockedReads, "no lock read-back is observable");
                assertEquals(0, warp.gridReads, "no grid read-back is observable");
                assertEquals(0, rotation.snapshotReads, "no detached Rotation Deformer snapshot may be captured");
                assertEquals(0, rotation.angleReads, "no base-angle read-back is observable");
                assertEquals(0, rotation.formReads, "no form read-back is observable");
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void zeroSubscriberPartWritesSkipEverySnapshotRead() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            try (PartLifecycleCoordinator coordinator = new PartLifecycleCoordinator()) {
                coordinator.attachEventBroker(broker);
                final CountingPart part = new CountingPart(0.5F, "PartArmL");

                coordinator.setOpacity(part, 0.9F, part::writeOpacity);
                coordinator.setName(part, "PartArmR", part::writeName);

                assertEquals(0.9F, part.writtenOpacity());
                assertEquals("PartArmR", part.writtenName());
                assertEquals(0, part.snapshotReads, "no detached Part snapshot may be captured");
                assertEquals(0, part.opacityReads, "no opacity read-back is observable");
                assertEquals(0, part.nameReads, "no name read-back is observable");
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void zeroSubscriberWritesStillValidateInputsAndRunTheNativeOperation() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            try (DrawableLifecycleCoordinator drawables = new DrawableLifecycleCoordinator();
                    PartLifecycleCoordinator parts = new PartLifecycleCoordinator()) {
                drawables.attachEventBroker(broker);
                parts.attachEventBroker(broker);
                final CountingDrawable drawable = new CountingDrawable(0.4F, true, false, geometry(1.0F));
                final CountingPart part = new CountingPart(0.5F, "PartArmL");

                assertThrows(
                        IllegalArgumentException.class,
                        () -> drawables.setOpacity(drawable, Float.NaN, drawable::writeOpacity));
                assertThrows(
                        NullPointerException.class,
                        () -> drawables.replaceGeometry(drawable, null, drawable::writeGeometry));
                assertThrows(
                        IllegalStateException.class,
                        () -> drawables.setOpacity(
                                drawable,
                                0.5F,
                                value -> drawables.setOpacity(drawable, value, drawable::writeOpacity)));
                assertThrows(IllegalArgumentException.class, () -> parts.setName(part, "   ", part::writeName));
                assertThrows(NullPointerException.class, () -> parts.setOpacity(part, 0.5F, null));

                assertEquals(0.4F, drawable.writtenOpacity(), "rejected writes must not reach the host");
                assertEquals("PartArmL", part.writtenName(), "rejected renames must not reach the host");
                assertEquals(0, drawable.snapshotReads);
                assertEquals(0, part.snapshotReads);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeOnlySubscriptionCapturesThePreWriteSnapshotAndNothingElse() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            try (DrawableLifecycleCoordinator coordinator = new DrawableLifecycleCoordinator()) {
                coordinator.attachEventBroker(broker);
                final RuntimeEventBroker.Owner owner = broker.admit("gate.before-only");
                final List<String> delivered = new CopyOnWriteArrayList<>();
                final CountDownLatch beforeDelivered = new CountDownLatch(1);
                broker.subscribe(owner.key(), DrawableOpacityEvent.Before.class, event -> {
                    event.setOpacity(0.6F);
                    delivered.add("before:" + event.opacity());
                    beforeDelivered.countDown();
                });
                owner.activate();
                final CountingDrawable drawable = new CountingDrawable(0.4F, true, false, geometry(1.0F));

                coordinator.setOpacity(drawable, 0.8F, drawable::writeOpacity);

                assertTrue(beforeDelivered.await(1, TimeUnit.SECONDS));
                assertEquals(List.of("before:0.6"), delivered);
                assertEquals(0.6F, drawable.writtenOpacity(), "the transformed value reaches the host");
                assertEquals(2, drawable.snapshotReads, "exactly one pre-write snapshot is captured");
                assertEquals(1, drawable.opacityReads, "only the pre-write snapshot argument is read");
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void afterOnlySubscriptionSkipsThePreWriteSnapshot() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            try (DrawableLifecycleCoordinator coordinator = new DrawableLifecycleCoordinator()) {
                coordinator.attachEventBroker(broker);
                final RuntimeEventBroker.Owner owner = broker.admit("gate.after-only");
                final List<String> delivered = new CopyOnWriteArrayList<>();
                final CountDownLatch afterDelivered = new CountDownLatch(1);
                broker.subscribe(owner.key(), DrawableOpacityEvent.After.class, event -> {
                    delivered.add("after:" + event.finalOpacity());
                    afterDelivered.countDown();
                });
                owner.activate();
                final CountingDrawable drawable = new CountingDrawable(0.4F, true, false, geometry(1.0F));

                coordinator.setOpacity(drawable, 0.8F, drawable::writeOpacity);

                assertTrue(afterDelivered.await(1, TimeUnit.SECONDS));
                assertEquals(List.of("after:0.8"), delivered);
                assertEquals(0.8F, drawable.writtenOpacity());
                assertEquals(2, drawable.snapshotReads, "only the completion snapshot is captured");
                assertEquals(1, drawable.opacityReads, "only the post-write value is read");
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void onOnlySubscriptionReadsBothValuesAndSkipsTheUnsubscribedAfterPayload() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            try (PartLifecycleCoordinator coordinator = new PartLifecycleCoordinator()) {
                coordinator.attachEventBroker(broker);
                final RuntimeEventBroker.Owner owner = broker.admit("gate.on-only");
                final List<String> delivered = new CopyOnWriteArrayList<>();
                final CountDownLatch onDelivered = new CountDownLatch(1);
                broker.subscribe(owner.key(), PartOpacityEvent.On.class, event -> {
                    delivered.add("on:" + event.oldOpacity() + "->" + event.newOpacity());
                    onDelivered.countDown();
                });
                owner.activate();
                final CountingPart part = new CountingPart(0.5F, "PartArmL");

                coordinator.setOpacity(part, 0.75F, part::writeOpacity);

                assertTrue(onDelivered.await(1, TimeUnit.SECONDS));
                assertEquals(List.of("on:0.5->0.75"), delivered);
                assertEquals(0.75F, part.writtenOpacity());
                assertEquals(1, part.snapshotReads, "one completion snapshot is captured");
                assertEquals(2, part.opacityReads, "the comparison needs both the old and the new value");
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void partWriteDoesNotEmitFabricatedOldValueWhenOnSubscribesDuringNativeOperation() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            try (PartLifecycleCoordinator coordinator = new PartLifecycleCoordinator()) {
                coordinator.attachEventBroker(broker);
                final RuntimeEventBroker.Owner owner = broker.admit("gate.part-mid-write-on");
                final List<String> delivered = new CopyOnWriteArrayList<>();
                final CountDownLatch afterDelivered = new CountDownLatch(1);
                broker.subscribe(owner.key(), PartOpacityEvent.After.class, event -> {
                    delivered.add("after:" + event.finalOpacity());
                    afterDelivered.countDown();
                });
                owner.activate();
                final CountingPart part = new CountingPart(0.5F, "PartArmL");

                coordinator.setOpacity(part, 0.75F, value -> {
                    broker.subscribe(
                            owner.key(),
                            PartOpacityEvent.On.class,
                            event -> delivered.add("on:" + event.oldOpacity() + "->" + event.newOpacity()));
                    part.writeOpacity(value);
                });

                assertTrue(afterDelivered.await(1, TimeUnit.SECONDS));
                assertEquals(List.of("after:0.75"), delivered);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void onOnlyUnchangedWriteSkipsCompletionSnapshotCapture() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            try (DrawableLifecycleCoordinator coordinator = new DrawableLifecycleCoordinator()) {
                coordinator.attachEventBroker(broker);
                final RuntimeEventBroker.Owner owner = broker.admit("gate.on-only-unchanged");
                broker.subscribe(owner.key(), DrawableOpacityEvent.On.class, event -> {});
                owner.activate();
                final CountingDrawable drawable = new CountingDrawable(0.4F, true, false, geometry(1.0F));

                coordinator.setOpacity(drawable, 0.4F, drawable::writeOpacity);

                assertEquals(0, drawable.snapshotReads, "unchanged On-only write must not capture a detached snapshot");
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void subscribedWriteDeliversTheSameOrderedPayloadAsBeforeTheGate() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            try (DrawableLifecycleCoordinator coordinator = new DrawableLifecycleCoordinator()) {
                coordinator.attachEventBroker(broker);
                final RuntimeEventBroker.Owner owner = broker.admit("gate.all-stages");
                final List<String> delivered = new CopyOnWriteArrayList<>();
                final CountDownLatch completion = new CountDownLatch(2);
                broker.subscribe(owner.key(), DrawableOpacityEvent.Before.class, event -> {
                    delivered.add("before:" + event.requestedOpacity() + "->" + event.opacity());
                    event.setOpacity(0.6F);
                    delivered.add("before-applied:" + event.opacity());
                });
                broker.subscribe(owner.key(), DrawableOpacityEvent.On.class, event -> {
                    delivered.add("on:" + event.oldOpacity() + "->" + event.newOpacity());
                    completion.countDown();
                });
                broker.subscribe(owner.key(), DrawableOpacityEvent.After.class, event -> {
                    delivered.add("after:" + event.finalOpacity());
                    completion.countDown();
                });
                owner.activate();
                final CountingDrawable drawable = new CountingDrawable(0.4F, true, false, geometry(1.0F));

                coordinator.setOpacity(drawable, 0.8F, drawable::writeOpacity);

                assertTrue(completion.await(1, TimeUnit.SECONDS));
                assertEquals(List.of("before:0.8->0.8", "before-applied:0.6", "on:0.4->0.6", "after:0.6"), delivered);
                assertEquals(0.6F, drawable.writtenOpacity());
                assertEquals(4, drawable.snapshotReads, "one pre-write and one completion snapshot are captured");
                assertEquals(3, drawable.opacityReads, "snapshot argument, old value and new value are read");
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void subscriptionAndUnsubscriptionToggleSnapshotDemand() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            try (DeformerLifecycleCoordinator coordinator = new DeformerLifecycleCoordinator()) {
                coordinator.attachEventBroker(broker);
                final RuntimeEventBroker.Owner owner = broker.admit("gate.demand");
                owner.activate();
                final CountingWarpDeformer warp = new CountingWarpDeformer(0.3F, true, false, grid(0.0F));

                coordinator.replaceGrid(warp, grid(0.0F), warp::writeGrid);
                assertEquals(0, warp.snapshotReads, "an unobserved grid write captures nothing");

                final Registration afterOnly = broker.subscribe(
                        owner.key(), dev.turboism.sdk.cubism.event.WarpDeformerGridEvent.After.class, event -> {});
                coordinator.replaceGrid(warp, grid(1.0F), warp::writeGrid);
                assertEquals(2, warp.snapshotReads, "the completion snapshot is captured while an observer exists");

                afterOnly.close();
                coordinator.replaceGrid(warp, grid(2.0F), warp::writeGrid);
                assertEquals(2, warp.snapshotReads, "no new capture once the last observer unsubscribes");
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void unobservedExternalObservationsPublishNothingAndStillReachLaterObservers() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            try (DrawableLifecycleCoordinator drawables = new DrawableLifecycleCoordinator();
                    DeformerLifecycleCoordinator deformers = new DeformerLifecycleCoordinator();
                    PartLifecycleCoordinator parts = new PartLifecycleCoordinator()) {
                drawables.attachEventBroker(broker);
                deformers.attachEventBroker(broker);
                parts.attachEventBroker(broker);
                final Drawable drawable = DetachedDrawable.observed(new ArtMeshId("ArtMeshA"), 0.2F);
                final WarpDeformer warp =
                        DetachedWarpDeformer.capture(new CountingWarpDeformer(1.0F, true, true, grid(0.0F)), 1.0F);
                final RotationDeformer rotation = DetachedRotationDeformer.observed(new DeformerId("RotationA"), 10.0F);
                final Part part = DetachedPart.observed(new PartId("PartArmL"), "PartArmL", 0.5F);

                // No subscriber: the gated builders must stay silent no-ops instead of allocating.
                drawables.publishObservedOpacity(drawable, 0.1F, 0.2F);
                drawables.publishObservedVisible(drawable, true, false);
                drawables.publishObservedLocked(drawable, false, true);
                deformers.publishObservedOpacity(warp, 0.1F, 0.2F);
                deformers.publishObservedVisible(warp, true, false);
                deformers.publishObservedLocked(warp, false, true);
                deformers.publishObservedBaseAngle(rotation, 1.0F, 2.0F);
                parts.publishObservedOpacity(part, 0.1F, 0.2F);
                parts.publishObservedName(part, "PartArmL", "PartArmR");

                final RuntimeEventBroker.Owner owner = broker.admit("gate.external");
                final List<String> delivered = new CopyOnWriteArrayList<>();
                final CountDownLatch afterDelivered = new CountDownLatch(1);
                broker.subscribe(owner.key(), DrawableOpacityEvent.After.class, event -> {
                    delivered.add("after:" + event.finalOpacity());
                    afterDelivered.countDown();
                });
                owner.activate();

                drawables.publishObservedOpacity(drawable, 0.1F, 0.3F);

                assertTrue(afterDelivered.await(1, TimeUnit.SECONDS));
                assertEquals(List.of("after:0.3"), delivered);
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void standaloneZeroHookWritesSkipReadBacksAcrossAllCoordinators() {
        try (DrawableLifecycleCoordinator drawables = new DrawableLifecycleCoordinator();
                DeformerLifecycleCoordinator deformers = new DeformerLifecycleCoordinator();
                PartLifecycleCoordinator parts = new PartLifecycleCoordinator()) {
            final CountingDrawable drawable = new CountingDrawable(0.4F, true, false, geometry(1.0F));
            final CountingWarpDeformer warp = new CountingWarpDeformer(0.3F, true, false, grid(0.0F));
            final CountingRotationDeformer rotation = new CountingRotationDeformer(10.0F, form(0.0F));
            final CountingPart part = new CountingPart(0.5F, "PartArmL");

            drawables.setOpacity(drawable, 0.8F, drawable::writeOpacity);
            drawables.setVisible(drawable, false, drawable::writeVisible);
            drawables.setLocked(drawable, true, drawable::writeLocked);
            drawables.replaceGeometry(drawable, geometry(2.0F), drawable::writeGeometry);

            deformers.setOpacity(warp, 0.9F, warp::writeOpacity);
            deformers.setVisible(warp, false, warp::writeVisible);
            deformers.setLocked(warp, true, warp::writeLocked);
            deformers.replaceGrid(warp, grid(2.0F), warp::writeGrid);
            deformers.setBaseAngle(rotation, 45.0F, rotation::writeAngle);
            deformers.replaceForm(rotation, form(15.0F), rotation::writeForm);

            parts.setOpacity(part, 0.9F, part::writeOpacity);
            parts.setName(part, "PartArmR", part::writeName);

            assertEquals(0.8F, drawable.writtenOpacity());
            assertFalse(drawable.writtenVisible());
            assertTrue(drawable.writtenLocked());
            assertEquals(geometry(2.0F), drawable.writtenGeometry());
            assertEquals(0, drawable.snapshotReads);
            assertEquals(0, drawable.opacityReads);
            assertEquals(0, drawable.visibleReads);
            assertEquals(0, drawable.lockedReads);
            assertEquals(0, drawable.geometryReads);

            assertEquals(0.9F, warp.writtenOpacity());
            assertFalse(warp.writtenVisible());
            assertTrue(warp.writtenLocked());
            assertEquals(grid(2.0F), warp.writtenGrid());
            assertEquals(45.0F, rotation.writtenAngle());
            assertEquals(form(15.0F), rotation.writtenForm());
            assertEquals(0, warp.snapshotReads);
            assertEquals(0, warp.opacityReads);
            assertEquals(0, warp.visibleReads);
            assertEquals(0, warp.lockedReads);
            assertEquals(0, warp.gridReads);
            assertEquals(0, rotation.snapshotReads);
            assertEquals(0, rotation.angleReads);
            assertEquals(0, rotation.formReads);

            assertEquals(0.9F, part.writtenOpacity());
            assertEquals("PartArmR", part.writtenName());
            assertEquals(0, part.snapshotReads);
            assertEquals(0, part.opacityReads);
            assertEquals(0, part.nameReads);
        }
    }

    @Test
    void beforeCallbackDynamicallySubscribingOnAndAfterDeliversCompletionEvents() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            try (DrawableLifecycleCoordinator drawables = new DrawableLifecycleCoordinator();
                    DeformerLifecycleCoordinator deformers = new DeformerLifecycleCoordinator();
                    PartLifecycleCoordinator parts = new PartLifecycleCoordinator()) {
                drawables.attachEventBroker(broker);
                deformers.attachEventBroker(broker);
                parts.attachEventBroker(broker);

                final RuntimeEventBroker.Owner owner = broker.admit("gate.dynamic-before-sub");
                final List<String> delivered = new CopyOnWriteArrayList<>();
                final CountDownLatch completion = new CountDownLatch(6);

                broker.subscribe(owner.key(), DrawableGeometryEvent.Before.class, event -> {
                    broker.subscribe(owner.key(), DrawableGeometryEvent.On.class, on -> {
                        delivered.add("drawable-on:" + !on.oldGeometry().equals(on.newGeometry()));
                        completion.countDown();
                    });
                    broker.subscribe(owner.key(), DrawableGeometryEvent.After.class, after -> {
                        delivered.add("drawable-after:" + after.finalGeometry().equals(geometry(2.0F)));
                        completion.countDown();
                    });
                });
                broker.subscribe(owner.key(), WarpDeformerGridEvent.Before.class, event -> {
                    broker.subscribe(owner.key(), WarpDeformerGridEvent.On.class, on -> {
                        delivered.add("warp-on:" + !on.oldGrid().equals(on.newGrid()));
                        completion.countDown();
                    });
                    broker.subscribe(owner.key(), WarpDeformerGridEvent.After.class, after -> {
                        delivered.add("warp-after:" + after.finalGrid().equals(grid(2.0F)));
                        completion.countDown();
                    });
                });
                broker.subscribe(owner.key(), PartNameEvent.Before.class, event -> {
                    broker.subscribe(owner.key(), PartNameEvent.On.class, on -> {
                        delivered.add("part-on:" + on.oldName() + "->" + on.newName());
                        completion.countDown();
                    });
                    broker.subscribe(owner.key(), PartNameEvent.After.class, after -> {
                        delivered.add("part-after:" + after.finalName());
                        completion.countDown();
                    });
                });
                owner.activate();

                final CountingDrawable drawable = new CountingDrawable(0.4F, true, false, geometry(1.0F));
                final CountingWarpDeformer warp = new CountingWarpDeformer(0.3F, true, false, grid(0.0F));
                final CountingPart part = new CountingPart(0.5F, "PartArmL");

                drawables.replaceGeometry(drawable, geometry(2.0F), drawable::writeGeometry);
                deformers.replaceGrid(warp, grid(2.0F), warp::writeGrid);
                parts.setName(part, "PartArmR", part::writeName);

                assertTrue(completion.await(2, TimeUnit.SECONDS));
                assertTrue(delivered.contains("drawable-on:true"));
                assertTrue(delivered.contains("drawable-after:true"));
                assertTrue(delivered.contains("warp-on:true"));
                assertTrue(delivered.contains("warp-after:true"));
                assertTrue(delivered.contains("part-on:PartArmL->PartArmR"));
                assertTrue(delivered.contains("part-after:PartArmR"));
            }
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void beforeVetoSkipsNativeOperationAndPostWriteReads() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            try (DeformerLifecycleCoordinator deformers = new DeformerLifecycleCoordinator()) {
                deformers.attachEventBroker(broker);
                final RuntimeEventBroker.Owner owner = broker.admit("gate.veto");
                final List<String> delivered = new CopyOnWriteArrayList<>();
                broker.subscribe(owner.key(), WarpDeformerGridEvent.Before.class, event -> event.cancel("locked"));
                broker.subscribe(owner.key(), WarpDeformerGridEvent.On.class, event -> delivered.add("on"));
                broker.subscribe(owner.key(), WarpDeformerGridEvent.After.class, event -> delivered.add("after"));
                owner.activate();

                final CountingWarpDeformer warp = new CountingWarpDeformer(0.3F, true, false, grid(0.0F));
                deformers.replaceGrid(warp, grid(3.0F), warp::writeGrid);

                assertEquals(grid(0.0F), warp.writtenGrid(), "vetoed write must not invoke nativeOperation");
                assertEquals(1, warp.gridReads, "only the pre-write Before snapshot reads grid()");
                assertEquals(List.of(), delivered, "vetoed write must not emit On or After events");
            }
        } finally {
            scheduler.shutdown();
        }
    }

    private static ArtMeshGeometry geometry(final float value) {
        return new ArtMeshGeometry(
                List.of(new Point2(value, value), new Point2(value + 1.0F, value)),
                List.of(new Point2(0.0F, 0.0F), new Point2(1.0F, 0.0F)),
                List.of());
    }

    private static WarpGrid grid(final float offset) {
        return new WarpGrid(
                1,
                1,
                false,
                List.of(
                        new Point2(offset, 0), new Point2(offset + 1, 0),
                        new Point2(offset, 1), new Point2(offset + 1, 1)));
    }

    private static RotationDeformerForm form(final float angle) {
        return new RotationDeformerForm(angle, 0, 0, 1, false, false);
    }

    /**
     * Counting ArtMesh stub. {@code snapshotReads} counts the parent scans a detached capture
     * performs on the host; the remaining counters track value read-backs that only exist to fill
     * an event payload.
     */
    private static final class CountingDrawable implements Drawable {
        private float opacity;
        private boolean visible;
        private boolean locked;
        private ArtMeshGeometry geometry;
        private int snapshotReads;
        private int opacityReads;
        private int visibleReads;
        private int lockedReads;
        private int geometryReads;

        private CountingDrawable(
                final float opacity, final boolean visible, final boolean locked, final ArtMeshGeometry geometry) {
            this.opacity = opacity;
            this.visible = visible;
            this.locked = locked;
            this.geometry = geometry;
        }

        private void writeOpacity(final float value) {
            opacity = value;
        }

        private void writeVisible(final boolean value) {
            visible = value;
        }

        private void writeLocked(final boolean value) {
            locked = value;
        }

        private void writeGeometry(final ArtMeshGeometry value) {
            geometry = value;
        }

        private float writtenOpacity() {
            return opacity;
        }

        private boolean writtenVisible() {
            return visible;
        }

        private boolean writtenLocked() {
            return locked;
        }

        private ArtMeshGeometry writtenGeometry() {
            return geometry;
        }

        @Override
        public ArtMeshId id() {
            return new ArtMeshId("ArtMeshA");
        }

        @Override
        public boolean visible() {
            visibleReads++;
            return visible;
        }

        @Override
        public boolean locked() {
            lockedReads++;
            return locked;
        }

        @Override
        public ArtMeshGeometry geometry() {
            geometryReads++;
            return geometry;
        }

        @Override
        public byte constantFlag() {
            return 0;
        }

        @Override
        public byte dynamicFlag() {
            return 0;
        }

        @Override
        public BlendMode blendMode() {
            return BlendMode.NORMAL;
        }

        @Override
        public int textureIndex() {
            return 0;
        }

        @Override
        public int drawOrder() {
            return 0;
        }

        @Override
        public int renderOrder() {
            return 0;
        }

        @Override
        public float getOpacity() {
            opacityReads++;
            return opacity;
        }

        @Override
        public IntSequence masks() {
            return Stubs.emptyInts();
        }

        @Override
        public FloatSequence vertexPositions() {
            return Stubs.emptyFloats();
        }

        @Override
        public FloatSequence vertexUvs() {
            return Stubs.emptyFloats();
        }

        @Override
        public IntSequence indices() {
            return Stubs.emptyInts();
        }

        @Override
        public Color multiplyColor() {
            return new Color(1, 1, 1, 1);
        }

        @Override
        public Color screenColor() {
            return new Color(0, 0, 0, 1);
        }

        @Override
        public int parentPartIndex() {
            snapshotReads++;
            return -1;
        }

        @Override
        public int parentDeformerIndex() {
            snapshotReads++;
            return -1;
        }

        @Override
        public IntSequence parameters() {
            return Stubs.emptyInts();
        }
    }

    /** Counting Warp Deformer stub; see {@link CountingDrawable} for the counter contract. */
    private static final class CountingWarpDeformer implements WarpDeformer {
        private float opacity;
        private boolean visible;
        private boolean locked;
        private WarpGrid grid;
        private int snapshotReads;
        private int opacityReads;
        private int visibleReads;
        private int lockedReads;
        private int gridReads;

        private CountingWarpDeformer(
                final float opacity, final boolean visible, final boolean locked, final WarpGrid grid) {
            this.opacity = opacity;
            this.visible = visible;
            this.locked = locked;
            this.grid = grid;
        }

        private void writeOpacity(final float value) {
            opacity = value;
        }

        private void writeVisible(final boolean value) {
            visible = value;
        }

        private void writeLocked(final boolean value) {
            locked = value;
        }

        private void writeGrid(final WarpGrid value) {
            grid = value;
        }

        private float writtenOpacity() {
            return opacity;
        }

        private boolean writtenVisible() {
            return visible;
        }

        private boolean writtenLocked() {
            return locked;
        }

        private WarpGrid writtenGrid() {
            return grid;
        }

        @Override
        public DeformerId id() {
            return new DeformerId("WarpA");
        }

        @Override
        public float getOpacity() {
            opacityReads++;
            return opacity;
        }

        @Override
        public boolean visible() {
            visibleReads++;
            return visible;
        }

        @Override
        public boolean locked() {
            lockedReads++;
            return locked;
        }

        @Override
        public Color multiplyColor() {
            return new Color(1, 1, 1, 1);
        }

        @Override
        public Color screenColor() {
            return new Color(0, 0, 0, 1);
        }

        @Override
        public int parentPartIndex() {
            snapshotReads++;
            return -1;
        }

        @Override
        public int parentDeformerIndex() {
            snapshotReads++;
            return -1;
        }

        @Override
        public IntSequence parameters() {
            return Stubs.emptyInts();
        }

        @Override
        public WarpGrid grid() {
            gridReads++;
            return grid;
        }

        @Override
        public void replaceGrid(final WarpGrid value) {
            writeGrid(value);
        }
    }

    /** Counting Rotation Deformer stub; see {@link CountingDrawable} for the counter contract. */
    private static final class CountingRotationDeformer implements RotationDeformer {
        private float angle;
        private RotationDeformerForm form;
        private int snapshotReads;
        private int angleReads;
        private int formReads;

        private CountingRotationDeformer(final float angle, final RotationDeformerForm form) {
            this.angle = angle;
            this.form = form;
        }

        private void writeAngle(final float value) {
            angle = value;
        }

        private void writeForm(final RotationDeformerForm value) {
            form = value;
        }

        private float writtenAngle() {
            return angle;
        }

        private RotationDeformerForm writtenForm() {
            return form;
        }

        @Override
        public DeformerId id() {
            return new DeformerId("RotationA");
        }

        @Override
        public float getOpacity() {
            return 1.0F;
        }

        @Override
        public Color multiplyColor() {
            return new Color(1, 1, 1, 1);
        }

        @Override
        public Color screenColor() {
            return new Color(0, 0, 0, 1);
        }

        @Override
        public int parentPartIndex() {
            snapshotReads++;
            return -1;
        }

        @Override
        public int parentDeformerIndex() {
            snapshotReads++;
            return -1;
        }

        @Override
        public IntSequence parameters() {
            return Stubs.emptyInts();
        }

        @Override
        public float baseAngle() {
            angleReads++;
            return angle;
        }

        @Override
        public void setBaseAngle(final float value) {
            writeAngle(value);
        }

        @Override
        public RotationDeformerForm form() {
            formReads++;
            return form;
        }

        @Override
        public void replaceForm(final RotationDeformerForm value) {
            writeForm(value);
        }
    }

    /** Counting Part stub; see {@link CountingDrawable} for the counter contract. */
    private static final class CountingPart implements Part {
        private float opacity;
        private String name;
        private int snapshotReads;
        private int opacityReads;
        private int nameReads;

        private CountingPart(final float opacity, final String name) {
            this.opacity = opacity;
            this.name = name;
        }

        private void writeOpacity(final float value) {
            opacity = value;
        }

        private void writeName(final String value) {
            name = value;
        }

        private float writtenOpacity() {
            return opacity;
        }

        private String writtenName() {
            return name;
        }

        @Override
        public PartId id() {
            return new PartId("PartArmL");
        }

        @Override
        public String name() {
            nameReads++;
            return name;
        }

        @Override
        public void setName(final String value) {
            writeName(value);
        }

        @Override
        public float getOpacity() {
            opacityReads++;
            return opacity;
        }

        @Override
        public int parentIndex() {
            snapshotReads++;
            return -1;
        }

        @Override
        public void setOpacity(final float value) {
            writeOpacity(value);
        }
    }
}
