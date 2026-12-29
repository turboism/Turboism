package dev.turboism.adapter.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.textureatlas.TextureAtlasNativeInvocationCoordinatorTest;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithm;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutBackend;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutConstraints;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSelection;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPlacement;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutPlanner;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutSnapshot;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan;
import dev.turboism.testkit.RuntimeTestKit;
import java.awt.geom.AffineTransform;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

/**
 * Verifies that {@link HostSessionCoordinators}' production-assembled
 * {@code runtimeTextureAtlasLayouts()} automatically shares the session broker attached to
 * {@code textureAtlasLayouts} for both rectangular and polygon native auto-layout dispatch.
 */
final class HostSessionTextureAtlasLifecycleTest {

    @Test
    void hostSessionCoordinatorsNativeAutoLayoutPublishesApplyLifecycleForRectangleAndPolygon() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final HostSessionCoordinators coordinators =
                new HostSessionCoordinators(null, Locale::getDefault, ignored -> {});
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.test.host-session.atlas.lifecycle");
            final List<String> phases = new CopyOnWriteArrayList<>();
            final AtomicBoolean vetoApplyLayout = new AtomicBoolean(false);
            broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.BeforeVeto.class, event -> {
                phases.add("veto:" + event.operation());
                if (vetoApplyLayout.get() && event.operation() == TextureAtlasLifecycleEvent.Operation.APPLY_LAYOUT) {
                    event.cancel("apply locked");
                }
            });
            broker.subscribe(
                    owner.key(),
                    TextureAtlasLifecycleEvent.Before.class,
                    event -> phases.add("before:" + event.operation()));
            broker.subscribe(
                    owner.key(), TextureAtlasLifecycleEvent.On.class, event -> phases.add("on:" + event.operation()));
            broker.subscribe(
                    owner.key(),
                    TextureAtlasLifecycleEvent.After.class,
                    event -> phases.add("after:" + event.operation() + ":" + event.succeeded()));
            owner.activate();

            // Production wiring: upgrade HostSessionCoordinators from synchronousOnly() to session broker.
            coordinators.attachEventBroker(broker);
            coordinators
                    .textureAtlasNativeInvocations()
                    .connect(TextureAtlasNativeInvocationCoordinatorTest.nativeResolver());

            coordinators
                    .textureAtlasAlgorithms()
                    .register(new TextureAtlasLayoutAlgorithm(
                            "rect-algo",
                            "Rect",
                            false,
                            (items, constraints) -> new TextureAtlasLayoutPlan(
                                    32,
                                    16,
                                    1,
                                    List.of(
                                            new TextureAtlasPlacement("native-item-0", 0, 1, 1, 4, 3, false),
                                            new TextureAtlasPlacement("native-item-1", 0, 7, 1, 2, 2, false)))));
            coordinators
                    .textureAtlasAlgorithms()
                    .register(new TextureAtlasLayoutAlgorithm(
                            "poly-algo", "Poly", false, true, new TextureAtlasPolygonLayoutPlanner() {
                                @Override
                                public TextureAtlasLayoutPlan plan(
                                        final List<TextureAtlasLayoutItem> items,
                                        final TextureAtlasLayoutConstraints constraints) {
                                    throw new AssertionError("polygon planner should run planPolygon");
                                }

                                @Override
                                public TextureAtlasPolygonPlan planPolygon(
                                        final TextureAtlasPolygonLayoutSnapshot snapshot, final boolean parallel) {
                                    return new TextureAtlasPolygonPlan(
                                            32,
                                            16,
                                            1.0,
                                            List.of(new TextureAtlasPolygonPlacement("native-item-0", 2, 2, 0, 1.0)),
                                            List.of("native-item-1"),
                                            TextureAtlasLayoutBackend.DALSOO_POLYGON,
                                            Map.of("rotationMode", "NONE"));
                                }
                            }));

            for (final String algorithmId : List.of("rect-algo", "poly-algo")) {
                coordinators.textureAtlasSelection().select(new TextureAtlasLayoutSelection(algorithmId, false));

                // 1. Veto APPLY_LAYOUT while allowing AUTO_LAYOUT.
                vetoApplyLayout.set(true);
                phases.clear();
                final var vetoFixture = TextureAtlasNativeInvocationCoordinatorTest.createFixture();
                final AffineTransform beforeVeto = vetoFixture.firstTransform();
                assertFalse(coordinators
                        .textureAtlasNativeInvocations()
                        .ingress(coordinators.textureAtlasAutoLayoutDispatch())
                        .test(vetoFixture.receiver()));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(beforeVeto, vetoFixture.firstTransform());
                assertEquals(
                        List.of(
                                "veto:AUTO_LAYOUT",
                                "before:AUTO_LAYOUT",
                                "veto:APPLY_LAYOUT",
                                "after:AUTO_LAYOUT:false"),
                        List.copyOf(phases),
                        "vetoed APPLY_LAYOUT sequence for " + algorithmId);

                // 2. Unvetoed apply publishes full APPLY_LAYOUT and AUTO_LAYOUT trios.
                vetoApplyLayout.set(false);
                phases.clear();
                final var okFixture = TextureAtlasNativeInvocationCoordinatorTest.createFixture();
                assertTrue(coordinators
                        .textureAtlasNativeInvocations()
                        .ingress(coordinators.textureAtlasAutoLayoutDispatch())
                        .test(okFixture.receiver()));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        List.of(
                                "veto:AUTO_LAYOUT",
                                "before:AUTO_LAYOUT",
                                "veto:APPLY_LAYOUT",
                                "before:APPLY_LAYOUT",
                                "on:APPLY_LAYOUT",
                                "after:APPLY_LAYOUT:true",
                                "on:AUTO_LAYOUT",
                                "after:AUTO_LAYOUT:true"),
                        List.copyOf(phases),
                        "applied sequence for " + algorithmId);

                // 3. Native rejection skips On(APPLY_LAYOUT) and settles both operations as failed.
                phases.clear();
                final var rejectedFixture = TextureAtlasNativeInvocationCoordinatorTest.createFixture();
                rejectedFixture.setIgnoreWrites(true);
                assertFalse(coordinators
                        .textureAtlasNativeInvocations()
                        .ingress(coordinators.textureAtlasAutoLayoutDispatch())
                        .test(rejectedFixture.receiver()));
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));
                assertEquals(
                        List.of(
                                "veto:AUTO_LAYOUT",
                                "before:AUTO_LAYOUT",
                                "veto:APPLY_LAYOUT",
                                "before:APPLY_LAYOUT",
                                "after:APPLY_LAYOUT:false",
                                "after:AUTO_LAYOUT:false"),
                        List.copyOf(phases),
                        "rejected sequence for " + algorithmId);
            }
        } finally {
            coordinators.closeAll(List.of());
            scheduler.shutdown();
        }
    }
}
