package dev.turboism.adapter.cubism.lifecycle;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.EntrypointSubscriberCatalog;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.event.DeformerLockEvent;
import dev.turboism.sdk.cubism.event.DeformerOpacityEvent;
import dev.turboism.sdk.cubism.event.DeformerVisibilityEvent;
import dev.turboism.sdk.cubism.event.DrawableLockEvent;
import dev.turboism.sdk.cubism.event.DrawableOpacityEvent;
import dev.turboism.sdk.cubism.event.DrawableVisibilityEvent;
import dev.turboism.sdk.cubism.event.PartNameEvent;
import dev.turboism.sdk.cubism.event.PartOpacityEvent;
import dev.turboism.sdk.cubism.event.RotationDeformerBaseAngleEvent;
import dev.turboism.sdk.cubism.history.HistoryAction;
import dev.turboism.sdk.cubism.history.HistoryChange;
import dev.turboism.sdk.cubism.history.HistoryEditContext;
import dev.turboism.sdk.cubism.history.HistoryEntryDetail;
import dev.turboism.sdk.cubism.history.HistoryGroup;
import dev.turboism.sdk.cubism.history.HistoryOrigin;
import dev.turboism.sdk.cubism.history.HistoryTarget;
import dev.turboism.sdk.cubism.history.HistoryVocabulary;
import dev.turboism.sdk.cubism.modeling.PartLockEvent;
import dev.turboism.sdk.cubism.modeling.PartVisibilityEvent;
import dev.turboism.sdk.event.SubscribeEvent;
import dev.turboism.testkit.RuntimeTestKit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Verifies post-commit object-state observation derived from decoded native history entries
 * publishes {@code On} and {@code After} events without invoking synchronous {@code Before} hooks.
 */
class NativeHistoryObjectStatePublisherTest {

    @Test
    void publishesDrawableDeformerRotationAndPartOnAndAfterWithoutInvokingBeforeHooks() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final DrawableLifecycleCoordinator drawables = new DrawableLifecycleCoordinator();
            final DeformerLifecycleCoordinator deformers = new DeformerLifecycleCoordinator();
            final PartLifecycleCoordinator parts = new PartLifecycleCoordinator();
            drawables.attachEventBroker(broker);
            deformers.attachEventBroker(broker);
            parts.attachEventBroker(broker);

            final List<String> events = new CopyOnWriteArrayList<>();
            final AtomicInteger beforeCount = new AtomicInteger();
            // 11 distinct property edits -> 11 On + 11 After = 22 events.
            final CountDownLatch delivered = new CountDownLatch(22);
            final RuntimeEventBroker.Owner owner = broker.admit("native-history-object-state");
            owner.registerAnnotated(
                    new EntrypointSubscriberCatalog().inspect(List.of(new Observer(events, beforeCount, delivered))));
            owner.activate();

            final NativeHistoryObjectStatePublisher publisher =
                    new NativeHistoryObjectStatePublisher(drawables, deformers, parts);

            publisher.publish(propertyDetail("ART_MESH", "mesh-1", "opacity", "1.0", "0.5"));
            publisher.publish(propertyDetail("ART_MESH", "mesh-1", "visible", "true", "false"));
            publisher.publish(propertyDetail("ART_MESH", "mesh-1", "locked", "false", "true"));
            publisher.publish(propertyDetail("WARP_DEFORMER", "warp-1", "opacity", "1.0", "0.75"));
            publisher.publish(propertyDetail("WARP_DEFORMER", "warp-1", "visible", "true", "false"));
            publisher.publish(propertyDetail("WARP_DEFORMER", "warp-1", "locked", "false", "true"));
            publisher.publish(propertyDetail("ROTATION_DEFORMER", "rot-1", "angle", "0.0", "15.0"));
            publisher.publish(groupDetail(List.of(
                    propertyDetail("PART", "part-1", "opacity", "1.0", "0.25"),
                    propertyDetail("PART", "part-1", "name", "OldPart", "NewPart"),
                    propertyDetail("PART", "part-1", "visible", "true", "false"),
                    propertyDetail("PART", "part-1", "locked", "false", "true"))));

            assertTrue(delivered.await(5, TimeUnit.SECONDS), "expected all On and After events; got " + events);
            assertEquals(0, beforeCount.get(), "native history observation must never invoke Before transform hooks");
            assertEquals(
                    List.of(
                            "drawable-opacity-on:mesh-1:1.0->0.5",
                            "drawable-opacity-after:mesh-1:0.5",
                            "drawable-visible-on:mesh-1:true->false",
                            "drawable-visible-after:mesh-1:false",
                            "drawable-locked-on:mesh-1:false->true",
                            "drawable-locked-after:mesh-1:true",
                            "deformer-opacity-on:warp-1:1.0->0.75",
                            "deformer-opacity-after:warp-1:0.75",
                            "deformer-visible-on:warp-1:true->false",
                            "deformer-visible-after:warp-1:false",
                            "deformer-locked-on:warp-1:false->true",
                            "deformer-locked-after:warp-1:true",
                            "rotation-angle-on:rot-1:0.0->15.0",
                            "rotation-angle-after:rot-1:15.0",
                            "part-opacity-on:part-1:1.0->0.25",
                            "part-opacity-after:part-1:0.25",
                            "part-name-on:part-1:OldPart->NewPart",
                            "part-name-after:part-1:NewPart",
                            "part-visible-on:part-1:true->false",
                            "part-visible-after:part-1:false",
                            "part-locked-on:part-1:false->true",
                            "part-locked-after:part-1:true"),
                    events);
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void publishesDrawableAndDeformerBooleanStateEventsFromEncodedBooleanTokens() throws Exception {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final DrawableLifecycleCoordinator drawables = new DrawableLifecycleCoordinator();
            final DeformerLifecycleCoordinator deformers = new DeformerLifecycleCoordinator();
            final PartLifecycleCoordinator parts = new PartLifecycleCoordinator();
            drawables.attachEventBroker(broker);
            deformers.attachEventBroker(broker);
            parts.attachEventBroker(broker);

            final List<String> events = new CopyOnWriteArrayList<>();
            final AtomicInteger beforeCount = new AtomicInteger();
            final CountDownLatch delivered = new CountDownLatch(8);
            final RuntimeEventBroker.Owner owner = broker.admit("native-history-object-state-tokens");
            owner.registerAnnotated(
                    new EntrypointSubscriberCatalog().inspect(List.of(new Observer(events, beforeCount, delivered))));
            owner.activate();

            final NativeHistoryObjectStatePublisher publisher =
                    new NativeHistoryObjectStatePublisher(drawables, deformers, parts);
            final String boolTrue = HistoryVocabulary.encodeBoolean(true);
            final String boolFalse = HistoryVocabulary.encodeBoolean(false);

            publisher.publish(propertyDetail("ART_MESH", "mesh-1", "visible", boolTrue, boolFalse));
            publisher.publish(propertyDetail("ART_MESH", "mesh-1", "locked", boolFalse, boolTrue));
            publisher.publish(propertyDetail("WARP_DEFORMER", "warp-1", "visible", boolTrue, boolFalse));
            publisher.publish(propertyDetail("WARP_DEFORMER", "warp-1", "locked", boolFalse, boolTrue));

            assertTrue(delivered.await(5, TimeUnit.SECONDS), "expected all On and After events; got " + events);
            assertEquals(0, beforeCount.get(), "native history observation must never invoke Before transform hooks");
            assertEquals(
                    List.of(
                            "drawable-visible-on:mesh-1:true->false",
                            "drawable-visible-after:mesh-1:false",
                            "drawable-locked-on:mesh-1:false->true",
                            "drawable-locked-after:mesh-1:true",
                            "deformer-visible-on:warp-1:true->false",
                            "deformer-visible-after:warp-1:false",
                            "deformer-locked-on:warp-1:false->true",
                            "deformer-locked-after:warp-1:true"),
                    events);
        } finally {
            scheduler.shutdown();
        }
    }

    private static HistoryEntryDetail propertyDetail(
            final String targetType,
            final String targetId,
            final String property,
            final String before,
            final String after) {
        return new HistoryEntryDetail(
                "PROPERTY",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(new HistoryTarget(targetType, Optional.of(targetId), Optional.of(targetId))),
                List.of(new HistoryChange(
                        HistoryChange.Operation.SET,
                        Optional.of(0),
                        Optional.of(property),
                        Optional.of(before),
                        Optional.of(after),
                        new HistoryEditContext(HistoryEditContext.Kind.OBJECT, Optional.empty(), List.of()),
                        Optional.empty())),
                Optional.empty(),
                Optional.empty());
    }

    private static HistoryEntryDetail groupDetail(final List<HistoryEntryDetail> children) {
        return new HistoryEntryDetail(
                "GROUP",
                HistoryAction.DetailLevel.FULL,
                HistoryOrigin.hostUnattributed(),
                List.of(),
                List.of(),
                Optional.of(new HistoryGroup(Optional.empty(), children.size(), children, false)),
                Optional.empty());
    }

    public static final class Observer {
        private final List<String> events;
        private final AtomicInteger beforeCount;
        private final CountDownLatch delivered;

        private Observer(final List<String> events, final AtomicInteger beforeCount, final CountDownLatch delivered) {
            this.events = events;
            this.beforeCount = beforeCount;
            this.delivered = delivered;
        }

        @SubscribeEvent
        public void beforeDrawableOpacity(final DrawableOpacityEvent.Before event) {
            beforeCount.incrementAndGet();
        }

        @SubscribeEvent
        public void onDrawableOpacity(final DrawableOpacityEvent.On event) {
            events.add("drawable-opacity-on:" + event.drawable().id().value() + ":" + event.oldOpacity() + "->"
                    + event.newOpacity());
            delivered.countDown();
        }

        @SubscribeEvent
        public void afterDrawableOpacity(final DrawableOpacityEvent.After event) {
            assertThrows(
                    UnsupportedOperationException.class, () -> event.drawable().setOpacity(0.1F));
            events.add("drawable-opacity-after:" + event.drawable().id().value() + ":" + event.finalOpacity());
            delivered.countDown();
        }

        @SubscribeEvent
        public void beforeDrawableVisible(final DrawableVisibilityEvent.Before event) {
            beforeCount.incrementAndGet();
        }

        @SubscribeEvent
        public void onDrawableVisible(final DrawableVisibilityEvent.On event) {
            events.add("drawable-visible-on:" + event.drawable().id().value() + ":" + event.oldVisible() + "->"
                    + event.newVisible());
            delivered.countDown();
        }

        @SubscribeEvent
        public void afterDrawableVisible(final DrawableVisibilityEvent.After event) {
            assertThrows(
                    UnsupportedOperationException.class, () -> event.drawable().setVisible(true));
            events.add("drawable-visible-after:" + event.drawable().id().value() + ":" + event.finalVisible());
            delivered.countDown();
        }

        @SubscribeEvent
        public void beforeDrawableLocked(final DrawableLockEvent.Before event) {
            beforeCount.incrementAndGet();
        }

        @SubscribeEvent
        public void onDrawableLocked(final DrawableLockEvent.On event) {
            events.add("drawable-locked-on:" + event.drawable().id().value() + ":" + event.oldLocked() + "->"
                    + event.newLocked());
            delivered.countDown();
        }

        @SubscribeEvent
        public void afterDrawableLocked(final DrawableLockEvent.After event) {
            events.add("drawable-locked-after:" + event.drawable().id().value() + ":" + event.finalLocked());
            delivered.countDown();
        }

        @SubscribeEvent
        public void beforeDeformerOpacity(final DeformerOpacityEvent.Before event) {
            beforeCount.incrementAndGet();
        }

        @SubscribeEvent
        public void onDeformerOpacity(final DeformerOpacityEvent.On event) {
            events.add("deformer-opacity-on:" + event.deformer().id().value() + ":" + event.oldOpacity() + "->"
                    + event.newOpacity());
            delivered.countDown();
        }

        @SubscribeEvent
        public void afterDeformerOpacity(final DeformerOpacityEvent.After event) {
            assertThrows(
                    UnsupportedOperationException.class, () -> event.deformer().setOpacity(0.1F));
            events.add("deformer-opacity-after:" + event.deformer().id().value() + ":" + event.finalOpacity());
            delivered.countDown();
        }

        @SubscribeEvent
        public void beforeDeformerVisible(final DeformerVisibilityEvent.Before event) {
            beforeCount.incrementAndGet();
        }

        @SubscribeEvent
        public void onDeformerVisible(final DeformerVisibilityEvent.On event) {
            events.add("deformer-visible-on:" + event.deformer().id().value() + ":" + event.oldVisible() + "->"
                    + event.newVisible());
            delivered.countDown();
        }

        @SubscribeEvent
        public void afterDeformerVisible(final DeformerVisibilityEvent.After event) {
            events.add("deformer-visible-after:" + event.deformer().id().value() + ":" + event.finalVisible());
            delivered.countDown();
        }

        @SubscribeEvent
        public void beforeDeformerLocked(final DeformerLockEvent.Before event) {
            beforeCount.incrementAndGet();
        }

        @SubscribeEvent
        public void onDeformerLocked(final DeformerLockEvent.On event) {
            events.add("deformer-locked-on:" + event.deformer().id().value() + ":" + event.oldLocked() + "->"
                    + event.newLocked());
            delivered.countDown();
        }

        @SubscribeEvent
        public void afterDeformerLocked(final DeformerLockEvent.After event) {
            events.add("deformer-locked-after:" + event.deformer().id().value() + ":" + event.finalLocked());
            delivered.countDown();
        }

        @SubscribeEvent
        public void beforeRotationAngle(final RotationDeformerBaseAngleEvent.Before event) {
            beforeCount.incrementAndGet();
        }

        @SubscribeEvent
        public void onRotationAngle(final RotationDeformerBaseAngleEvent.On event) {
            events.add("rotation-angle-on:" + event.deformer().id().value() + ":" + event.oldAngle() + "->"
                    + event.newAngle());
            delivered.countDown();
        }

        @SubscribeEvent
        public void afterRotationAngle(final RotationDeformerBaseAngleEvent.After event) {
            assertThrows(
                    UnsupportedOperationException.class, () -> event.deformer().setBaseAngle(1.0F));
            events.add("rotation-angle-after:" + event.deformer().id().value() + ":" + event.finalAngle());
            delivered.countDown();
        }

        @SubscribeEvent
        public void beforePartOpacity(final PartOpacityEvent.Before event) {
            beforeCount.incrementAndGet();
        }

        @SubscribeEvent
        public void onPartOpacity(final PartOpacityEvent.On event) {
            events.add("part-opacity-on:" + event.part().id().value() + ":" + event.oldOpacity() + "->"
                    + event.newOpacity());
            delivered.countDown();
        }

        @SubscribeEvent
        public void afterPartOpacity(final PartOpacityEvent.After event) {
            assertThrows(UnsupportedOperationException.class, () -> event.part().setOpacity(0.1F));
            events.add("part-opacity-after:" + event.part().id().value() + ":" + event.finalOpacity());
            delivered.countDown();
        }

        @SubscribeEvent
        public void beforePartName(final PartNameEvent.Before event) {
            beforeCount.incrementAndGet();
        }

        @SubscribeEvent
        public void onPartName(final PartNameEvent.On event) {
            events.add("part-name-on:" + event.part().id().value() + ":" + event.oldName() + "->" + event.newName());
            delivered.countDown();
        }

        @SubscribeEvent
        public void afterPartName(final PartNameEvent.After event) {
            events.add("part-name-after:" + event.part().id().value() + ":" + event.finalName());
            delivered.countDown();
        }

        @SubscribeEvent
        public void beforePartVisible(final PartVisibilityEvent.Before event) {
            beforeCount.incrementAndGet();
        }

        @SubscribeEvent
        public void onPartVisible(final PartVisibilityEvent.On event) {
            events.add("part-visible-on:" + event.part().id().value() + ":" + event.oldVisible() + "->"
                    + event.newVisible());
            delivered.countDown();
        }

        @SubscribeEvent
        public void afterPartVisible(final PartVisibilityEvent.After event) {
            assertThrows(UnsupportedOperationException.class, () -> event.part().setVisible(true));
            events.add("part-visible-after:" + event.part().id().value() + ":" + event.finalVisible());
            delivered.countDown();
        }

        @SubscribeEvent
        public void beforePartLocked(final PartLockEvent.Before event) {
            beforeCount.incrementAndGet();
        }

        @SubscribeEvent
        public void onPartLocked(final PartLockEvent.On event) {
            events.add(
                    "part-locked-on:" + event.part().id().value() + ":" + event.oldLocked() + "->" + event.newLocked());
            delivered.countDown();
        }

        @SubscribeEvent
        public void afterPartLocked(final PartLockEvent.After event) {
            assertThrows(UnsupportedOperationException.class, () -> event.part().setLocked(false));
            events.add("part-locked-after:" + event.part().id().value() + ":" + event.finalLocked());
            delivered.countDown();
        }
    }
}
