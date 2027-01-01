package dev.turboism.adapter.cubism.textureatlas;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.diagnostics.CubismFacadeAuditEvent;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.contract.StaticSelector;
import dev.turboism.permissions.CubismPermissionGate;
import dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutAlgorithm;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutApplyResult;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutBackend;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutConstraints;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutItem;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlan;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutPlanner;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSelection;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutService;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutSnapshot;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasLayoutTarget;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutPlanner;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonLayoutSnapshot;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlacement;
import dev.turboism.sdk.cubism.textureatlas.TextureAtlasPolygonPlan;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.Stubs;
import dev.turboism.test.concurrent.Await;
import dev.turboism.testkit.RuntimeTestKit;
import java.awt.geom.AffineTransform;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Production-path dispatch tests: the runtime dispatcher drives a registered
 * planner through the real native-invocation coordinator and layout service, with
 * no official plugin and no plugin system properties involved.
 */
final class TextureAtlasAutoLayoutDispatcherTest {

    @Test
    void aLifecycleVetoRefusesTheSelectedAlgorithmBeforeAnyPhaseOrApply() {
        final var scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final var owner = broker.admit("dev.test.texture-atlas.veto");
            final var events = new CopyOnWriteArrayList<TextureAtlasLifecycleEvent>();
            broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.Before.class, events::add);
            broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.On.class, events::add);
            broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.After.class, events::add);
            final var vetoes = new CopyOnWriteArrayList<TextureAtlasLifecycleEvent.BeforeVeto>();
            broker.subscribe(owner.key(), TextureAtlasLifecycleEvent.BeforeVeto.class, event -> {
                vetoes.add(event);
                event.cancel("manual UV layout locked");
            });
            owner.activate();

            final var registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
            final var selection = new TextureAtlasAutoLayoutSelection();
            registry.bindSelection(selection);
            final var coordinator = new TextureAtlasNativeInvocationCoordinator();
            coordinator.connect(resolver());
            final var lifecycleEvents = new TextureAtlasLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);
            final var dispatcher =
                    new TextureAtlasAutoLayoutDispatcher(registry, selection, service(coordinator), lifecycleEvents);
            registry.register(new TextureAtlasLayoutAlgorithm(
                    "vetoed", "Vetoed", true, new TextureAtlasLayoutPlanner() {
                        @Override
                        public TextureAtlasLayoutPlan plan(
                                final List<TextureAtlasLayoutItem> items,
                                final TextureAtlasLayoutConstraints constraints) {
                            return plan(items, constraints, false);
                        }

                        @Override
                        public TextureAtlasLayoutPlan plan(
                                final List<TextureAtlasLayoutItem> items,
                                final TextureAtlasLayoutConstraints constraints,
                                final boolean parallel) {
                            throw new AssertionError("a vetoed selection must never run the planner");
                        }
                    }));
            selection.select(new TextureAtlasLayoutSelection("vetoed", false));

            assertFalse(dispatcher.dispatch(), "a vetoed dispatch defers to the host");
            assertEquals(1, vetoes.size());
            assertEquals(
                    TextureAtlasLifecycleEvent.Operation.AUTO_LAYOUT,
                    vetoes.get(0).operation());
            assertEquals(Optional.of("vetoed"), vetoes.get(0).algorithmId());
            assertTrue(events.isEmpty(), "a vetoed dispatch publishes no Before, On or After");
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void registeredPolygonPlannerWritesThroughTheNativeInvocation() {
        final Fixture fixture = new Fixture();
        final var coordinator = new TextureAtlasNativeInvocationCoordinator();
        coordinator.connect(resolver());
        final var registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        final var selection = new TextureAtlasAutoLayoutSelection();
        registry.bindSelection(selection);
        final var layouts = service(coordinator);
        registry.register(new TextureAtlasLayoutAlgorithm(
                "polygon", "Polygon", true, true, new TextureAtlasPolygonLayoutPlanner() {
                    @Override
                    public TextureAtlasLayoutPlan plan(
                            List<TextureAtlasLayoutItem> items, TextureAtlasLayoutConstraints c) {
                        throw new AssertionError("native polygon invocation reached the rectangle adapter");
                    }

                    @Override
                    public TextureAtlasPolygonPlan planPolygon(
                            TextureAtlasPolygonLayoutSnapshot snapshot, boolean parallel) {
                        assertTrue(parallel);
                        assertEquals(2, snapshot.items().size());
                        assertEquals(1, snapshot.constraints().requestedScale());
                        return new TextureAtlasPolygonPlan(
                                32,
                                16,
                                1,
                                List.of(new TextureAtlasPolygonPlacement("native-item-0", 2, 2, 0, 1)),
                                List.of("native-item-1"),
                                TextureAtlasLayoutBackend.DALSOO_POLYGON,
                                java.util.Map.of("rotationMode", "NONE"));
                    }
                }));
        selection.select(new TextureAtlasLayoutSelection("polygon", true));
        final var dispatcher = new TextureAtlasAutoLayoutDispatcher(registry, selection, layouts);
        assertTrue(coordinator.ingress(dispatcher.callback()).test(fixture.receiver));
        assertEquals(2, fixture.first.f.getTranslateX(), 1e-9);
        assertEquals(2, fixture.first.f.getTranslateY(), 1e-9);
        assertEquals(fixture.first.f, fixture.firstRef.transform);
        assertEquals(List.of(fixture.second), fixture.receiver.i);
    }

    @Test
    void dispatchesSelectedThirdPartyPlannerThroughTheNativeInvocation() {
        final Fixture fixture = new Fixture();
        final TextureAtlasNativeInvocationCoordinator coordinator = new TextureAtlasNativeInvocationCoordinator();
        coordinator.connect(resolver());
        final RuntimeTextureAtlasLayoutAlgorithmRegistry registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        final TextureAtlasAutoLayoutSelection selection = new TextureAtlasAutoLayoutSelection();
        registry.bindSelection(selection);
        final RuntimeTextureAtlasLayoutService service = service(coordinator);
        final TextureAtlasAutoLayoutDispatcher dispatcher =
                new TextureAtlasAutoLayoutDispatcher(registry, selection, service);

        final AtomicReference<List<TextureAtlasLayoutItem>> seenItems = new AtomicReference<>();
        final AtomicReference<TextureAtlasLayoutConstraints> seenConstraints = new AtomicReference<>();
        final AtomicBoolean seenParallel = new AtomicBoolean();
        registry.register(new TextureAtlasLayoutAlgorithm(
                "third-party", "Third Party", true, new TextureAtlasLayoutPlanner() {
                    @Override
                    public TextureAtlasLayoutPlan plan(
                            final List<TextureAtlasLayoutItem> items, final TextureAtlasLayoutConstraints constraints) {
                        return plan(items, constraints, false);
                    }

                    @Override
                    public TextureAtlasLayoutPlan plan(
                            final List<TextureAtlasLayoutItem> items,
                            final TextureAtlasLayoutConstraints constraints,
                            final boolean parallel) {
                        seenItems.set(items);
                        seenConstraints.set(constraints);
                        seenParallel.set(parallel);
                        return TextureAtlasLayoutPlan.currentPage(32, 16, List.of(), 1);
                    }
                }));
        selection.select(new TextureAtlasLayoutSelection("third-party", true));

        assertTrue(coordinator.ingress(dispatcher.callback()).test(fixture.receiver));
        assertEquals(
                List.of("native-item-0", "native-item-1"),
                seenItems.get().stream().map(TextureAtlasLayoutItem::textureId).toList());
        // The snapshot is the native current-page scope, exactly what the plugin saw before.
        assertTrue(seenConstraints.get().singlePageOptions() != null);
        assertTrue(seenParallel.get());
        // The empty plan leaves every item overflowing to the native output list.
        assertEquals(List.of(fixture.first, fixture.second), fixture.receiver.i);
    }

    @Test
    void unsetSelectionAndMissingAlgorithmFallBackToNative() {
        final Fixture fixture = new Fixture();
        final AffineTransform before = new AffineTransform(fixture.first.f);
        final TextureAtlasNativeInvocationCoordinator coordinator = new TextureAtlasNativeInvocationCoordinator();
        coordinator.connect(resolver());
        final RuntimeTextureAtlasLayoutAlgorithmRegistry registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        final TextureAtlasAutoLayoutSelection selection = new TextureAtlasAutoLayoutSelection();
        registry.bindSelection(selection);
        final TextureAtlasAutoLayoutDispatcher dispatcher =
                new TextureAtlasAutoLayoutDispatcher(registry, selection, service(coordinator));

        // Nothing selected at all: pure native pass-through.
        assertFalse(coordinator.ingress(dispatcher.callback()).test(fixture.receiver));
        assertEquals(before, fixture.first.f);

        // A selected id with no registration also falls back, leaving state untouched.
        selection.select(new TextureAtlasLayoutSelection("ghost", false));
        assertFalse(coordinator.ingress(dispatcher.callback()).test(fixture.receiver));
        assertEquals(before, fixture.first.f);
        assertEquals(0.75, fixture.data.b);
    }

    @Test
    void theReservedNativeSelectionNeverDispatchesAPluginPlanner() {
        final RecordingLayouts layouts = new RecordingLayouts();
        final RuntimeTextureAtlasLayoutAlgorithmRegistry registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        final TextureAtlasAutoLayoutSelection selection = new TextureAtlasAutoLayoutSelection();
        registry.bindSelection(selection);
        final TextureAtlasAutoLayoutDispatcher dispatcher =
                new TextureAtlasAutoLayoutDispatcher(registry, selection, layouts);
        final AtomicBoolean invoked = new AtomicBoolean();
        registry.register(new TextureAtlasLayoutAlgorithm("algo", "Algo", false, (items, constraints) -> {
            invoked.set(true);
            return layouts.snapshotPlan;
        }));

        // The reserved explicit-native id must defer to the host even though a
        // plugin algorithm exists; it can never route to a registered planner.
        selection.select(new TextureAtlasLayoutSelection(TextureAtlasLayoutSelection.NATIVE_ALGORITHM_ID, false));
        assertFalse(dispatcher.dispatch());
        assertFalse(invoked.get());
        assertEquals(0, layouts.applied);

        // Selecting the native default records the same explicit native choice.
        selection.select(TextureAtlasLayoutSelection.nativeDefault());
        assertFalse(dispatcher.dispatch());
        assertFalse(invoked.get());
    }

    @Test
    void registrationDoesNotAutoSelectAndClosedRegistrationIsNotDispatched() {
        final RecordingLayouts layouts = new RecordingLayouts();
        final RuntimeTextureAtlasLayoutAlgorithmRegistry registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        final TextureAtlasAutoLayoutSelection selection = new TextureAtlasAutoLayoutSelection();
        registry.bindSelection(selection);
        final TextureAtlasAutoLayoutDispatcher dispatcher =
                new TextureAtlasAutoLayoutDispatcher(registry, selection, layouts);
        final AtomicBoolean invoked = new AtomicBoolean();
        final Registration registration =
                registry.register(new TextureAtlasLayoutAlgorithm("algo", "Algo", false, (items, constraints) -> {
                    invoked.set(true);
                    return layouts.snapshotPlan;
                }));

        // Registration alone must not select: native fallback, planner never runs.
        assertFalse(dispatcher.dispatch());
        assertFalse(invoked.get());

        selection.select(new TextureAtlasLayoutSelection("algo", false));
        assertTrue(dispatcher.dispatch());
        assertTrue(invoked.get());
        assertEquals(1, layouts.applied);

        registration.close();
        selection.select(new TextureAtlasLayoutSelection("algo", false));
        assertFalse(dispatcher.dispatch());
        assertEquals(1, layouts.applied);
    }

    @Test
    void inactiveOwnerBlocksDispatch() {
        final RecordingLayouts layouts = new RecordingLayouts();
        final RuntimeTextureAtlasLayoutAlgorithmRegistry registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        final TextureAtlasAutoLayoutSelection selection = new TextureAtlasAutoLayoutSelection();
        registry.bindSelection(selection);
        final TextureAtlasAutoLayoutDispatcher dispatcher =
                new TextureAtlasAutoLayoutDispatcher(registry, selection, layouts);
        final AtomicBoolean ownerAlive = new AtomicBoolean(true);
        final AtomicBoolean invoked = new AtomicBoolean();
        registry.register(
                new TextureAtlasLayoutAlgorithm("algo", "Algo", false, (items, constraints) -> {
                    invoked.set(true);
                    return layouts.snapshotPlan;
                }),
                ownerAlive::get);
        selection.select(new TextureAtlasLayoutSelection("algo", false));

        ownerAlive.set(false);
        assertFalse(dispatcher.dispatch());
        assertFalse(invoked.get());
        assertTrue(registry.find("algo").isEmpty());
    }

    @Test
    void plannerFailureAndNullPlanFallBackToNative() {
        final RecordingLayouts layouts = new RecordingLayouts();
        final RuntimeTextureAtlasLayoutAlgorithmRegistry registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        final TextureAtlasAutoLayoutSelection selection = new TextureAtlasAutoLayoutSelection();
        registry.bindSelection(selection);
        final TextureAtlasAutoLayoutDispatcher dispatcher =
                new TextureAtlasAutoLayoutDispatcher(registry, selection, layouts);
        registry.register(new TextureAtlasLayoutAlgorithm("boom", "Boom", false, (items, constraints) -> {
            throw new IllegalStateException("planner blew up");
        }));
        registry.register(new TextureAtlasLayoutAlgorithm("empty", "Empty", false, (items, constraints) -> null));

        selection.select(new TextureAtlasLayoutSelection("boom", false));
        assertFalse(dispatcher.dispatch());
        selection.select(new TextureAtlasLayoutSelection("empty", false));
        assertFalse(dispatcher.dispatch());
        assertEquals(0, layouts.applied);
    }

    @Test
    void appliedAutoLayoutPublishesTheCompleteBeforeOnAfterTrio() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.auto-layout-trio");
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.Before.class,
                    event -> phases.add("before:" + event.operation() + ":"
                            + event.algorithmId().orElse("none")));
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.On.class,
                    event -> phases.add("on:" + event.operation()));
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.After.class,
                    event -> phases.add("after:" + event.operation() + ":" + event.succeeded()));
            owner.activate();
            final TextureAtlasLifecycleEvents lifecycleEvents = new TextureAtlasLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);
            final RecordingLayouts layouts = new RecordingLayouts();
            final RuntimeTextureAtlasLayoutAlgorithmRegistry registry =
                    new RuntimeTextureAtlasLayoutAlgorithmRegistry();
            final TextureAtlasAutoLayoutSelection selection = new TextureAtlasAutoLayoutSelection();
            registry.bindSelection(selection);
            registry.register(new TextureAtlasLayoutAlgorithm(
                    "algo", "Algo", false, (items, constraints) -> layouts.snapshotPlan));
            selection.select(new TextureAtlasLayoutSelection("algo", false));
            final TextureAtlasAutoLayoutDispatcher dispatcher =
                    new TextureAtlasAutoLayoutDispatcher(registry, selection, layouts, lifecycleEvents);

            assertTrue(dispatcher.dispatch());
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));

            assertEquals(
                    List.of("before:AUTO_LAYOUT:algo", "on:AUTO_LAYOUT", "after:AUTO_LAYOUT:true"),
                    List.copyOf(phases));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void deferredAutoLayoutSettlesWithoutAnOnPhase() {
        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        try {
            final List<String> phases = new java.util.concurrent.CopyOnWriteArrayList<>();
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner owner = broker.admit("dev.example.auto-layout-declined");
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.Before.class,
                    event -> phases.add("before:" + event.operation()));
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.On.class,
                    event -> phases.add("on:" + event.operation()));
            broker.subscribe(
                    owner.key(),
                    dev.turboism.sdk.cubism.event.TextureAtlasLifecycleEvent.After.class,
                    event -> phases.add("after:" + event.operation() + ":" + event.succeeded()));
            owner.activate();
            final TextureAtlasLifecycleEvents lifecycleEvents = new TextureAtlasLifecycleEvents();
            lifecycleEvents.attachEventBroker(broker);
            final RecordingLayouts layouts = new RecordingLayouts();
            final RuntimeTextureAtlasLayoutAlgorithmRegistry registry =
                    new RuntimeTextureAtlasLayoutAlgorithmRegistry();
            final TextureAtlasAutoLayoutSelection selection = new TextureAtlasAutoLayoutSelection();
            registry.bindSelection(selection);
            registry.register(new TextureAtlasLayoutAlgorithm("empty", "Empty", false, (items, constraints) -> null));
            selection.select(new TextureAtlasLayoutSelection("empty", false));
            final TextureAtlasAutoLayoutDispatcher dispatcher =
                    new TextureAtlasAutoLayoutDispatcher(registry, selection, layouts, lifecycleEvents);

            // A null plan defers to native packing: the announced operation still settles, paired.
            assertFalse(dispatcher.dispatch());
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));

            assertEquals(List.of("before:AUTO_LAYOUT", "after:AUTO_LAYOUT:false"), List.copyOf(phases));
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void replacementDuringPlanningPreventsTheStaleWriteback() {
        final RecordingLayouts layouts = new RecordingLayouts();
        final RuntimeTextureAtlasLayoutAlgorithmRegistry registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        final TextureAtlasAutoLayoutSelection selection = new TextureAtlasAutoLayoutSelection();
        registry.bindSelection(selection);
        final TextureAtlasAutoLayoutDispatcher dispatcher =
                new TextureAtlasAutoLayoutDispatcher(registry, selection, layouts);
        final AtomicBoolean invoked = new AtomicBoolean();
        registry.register(new TextureAtlasLayoutAlgorithm("algo", "Old", false, (items, constraints) -> {
            invoked.set(true);
            // A replacement registration wins while the old planner still runs.
            registry.register(new TextureAtlasLayoutAlgorithm("algo", "New", false, (i, c) -> layouts.snapshotPlan));
            return layouts.snapshotPlan;
        }));
        selection.select(new TextureAtlasLayoutSelection("algo", false));

        assertFalse(dispatcher.dispatch());
        assertTrue(invoked.get());
        assertEquals(0, layouts.applied);
        assertEquals("New", registry.find("algo").orElseThrow().displayName());
    }

    @Test
    void plannerClosingItsOwnRegistrationIsRejectedWithoutDeadlockOrWriteback() {
        final RecordingLayouts layouts = new RecordingLayouts();
        final RuntimeTextureAtlasLayoutAlgorithmRegistry registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        final TextureAtlasAutoLayoutSelection selection = new TextureAtlasAutoLayoutSelection();
        registry.bindSelection(selection);
        final TextureAtlasAutoLayoutDispatcher dispatcher =
                new TextureAtlasAutoLayoutDispatcher(registry, selection, layouts);
        final AtomicReference<Registration> handle = new AtomicReference<>();
        final AtomicReference<Throwable> plannerFailure = new AtomicReference<>();
        handle.set(registry.register(new TextureAtlasLayoutAlgorithm("algo", "Algo", false, (items, constraints) -> {
            try {
                handle.get().close();
            } catch (RuntimeException failure) {
                plannerFailure.set(failure);
            }
            return layouts.snapshotPlan;
        })));
        selection.select(new TextureAtlasLayoutSelection("algo", false));

        assertFalse(dispatcher.dispatch());
        assertTrue(plannerFailure.get() instanceof IllegalStateException);
        assertEquals(0, layouts.applied);
        assertTrue(registry.find("algo").isEmpty());
        // A later dispatch still resolves cleanly against the closed registration.
        assertFalse(dispatcher.dispatch());
    }

    @Test
    void closeWaitsUninterruptiblyForAnInFlightPlanner() throws Exception {
        final RecordingLayouts layouts = new RecordingLayouts();
        final RuntimeTextureAtlasLayoutAlgorithmRegistry registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        final TextureAtlasAutoLayoutSelection selection = new TextureAtlasAutoLayoutSelection();
        registry.bindSelection(selection);
        final TextureAtlasAutoLayoutDispatcher dispatcher =
                new TextureAtlasAutoLayoutDispatcher(registry, selection, layouts);
        final CountDownLatch planning = new CountDownLatch(1);
        final CountDownLatch finish = new CountDownLatch(1);
        final Registration registration =
                registry.register(new TextureAtlasLayoutAlgorithm("algo", "Algo", false, (items, constraints) -> {
                    planning.countDown();
                    try {
                        assertTrue(finish.await(10, TimeUnit.SECONDS));
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                    return layouts.snapshotPlan;
                }));
        selection.select(new TextureAtlasLayoutSelection("algo", false));

        final AtomicBoolean dispatchDone = new AtomicBoolean();
        final Thread dispatchThread = new Thread(() -> {
            dispatcher.dispatch();
            dispatchDone.set(true);
        });
        dispatchThread.start();
        assertTrue(planning.await(10, TimeUnit.SECONDS));

        final AtomicBoolean closeDone = new AtomicBoolean();
        final AtomicBoolean closeInterrupted = new AtomicBoolean();
        final Thread closer = new Thread(() -> {
            registration.close();
            closeInterrupted.set(Thread.currentThread().isInterrupted());
            closeDone.set(true);
        });
        closer.start();
        // Interrupting the close must not report success while the planner still runs.
        closer.interrupt();
        Await.condition(
                "closer waiting for in-flight planner",
                () -> closer.getState() == Thread.State.WAITING || closer.getState() == Thread.State.TIMED_WAITING,
                Duration.ofSeconds(5));
        assertFalse(closeDone.get());
        finish.countDown();
        dispatchThread.join(10_000);
        closer.join(10_000);
        assertTrue(dispatchDone.get());
        assertTrue(closeDone.get());
        // The recorded interrupt is restored only after the in-flight planner drained.
        assertTrue(closeInterrupted.get());
    }

    private static RuntimeTextureAtlasLayoutService service(final TextureAtlasNativeInvocationCoordinator coordinator) {
        final List<CubismFacadeAuditEvent> audit = new ArrayList<>();
        final List<PluginPermission> permissions = List.of(
                permission(RuntimeTextureAtlasLayoutService.READ_PERMISSION),
                permission(RuntimeTextureAtlasLayoutService.WRITE_PERMISSION));
        return new RuntimeTextureAtlasLayoutService(
                new TextureAtlasLayoutCoordinator(),
                new CubismPermissionGate("plugin.texture-atlas", permissions, audit::add, Clock.systemUTC()),
                coordinator);
    }

    private static PluginPermission permission(final String id) {
        return Stubs.permission(id, "test", "test");
    }

    /** Recording layout service: returns a fixed native-scope snapshot and counts applies. */
    private static final class RecordingLayouts implements TextureAtlasLayoutService {
        private final TextureAtlasLayoutTarget target = new TextureAtlasLayoutTarget() {};
        private final TextureAtlasLayoutPlan snapshotPlan = TextureAtlasLayoutPlan.currentPage(32, 16, List.of(), 1);
        private final TextureAtlasLayoutSnapshot snapshot = new TextureAtlasLayoutSnapshot(
                target,
                "document",
                "model",
                "atlas",
                TextureAtlasLayoutConstraints.currentPage(32, 16, 1, false, 1),
                List.of(new TextureAtlasLayoutItem("native-item-0", 4, 3)),
                snapshotPlan);
        private int applied;
        private Error applyFailure;

        @Override
        public Optional<TextureAtlasLayoutSnapshot> current() {
            return Optional.of(snapshot);
        }

        @Override
        public TextureAtlasLayoutApplyResult apply(
                final TextureAtlasLayoutTarget target, final TextureAtlasLayoutPlan plan) {
            applied++;
            if (applyFailure != null) {
                throw applyFailure;
            }
            return TextureAtlasLayoutApplyResult.applied();
        }
    }

    private static dev.turboism.mapping.verification.resolver.VerifiedMemberResolver resolver() {
        final String receiver = internal(Receiver.class);
        final String settings = internal(Settings.class);
        final String data = internal(Data.class);
        final String item = internal(Item.class);
        final String rect = internal(Rect.class);
        final String affine = internal(Affine.class);
        final String impl = internal(Impl.class);
        final String container = internal(Container.class);
        final String layerRef = internal(LayerRef.class);
        final String editorAffine = internal(EditorAffine.class);
        final List<StaticSelector> selectors = List.of(
                StaticSelector.classSelector(VerifiedTextureAtlasNativeInvocationAdapter.RECEIVER_CLASS, receiver),
                StaticSelector.field(
                        VerifiedTextureAtlasNativeInvocationAdapter.RECEIVER_SETTINGS,
                        receiver,
                        "b",
                        "L" + settings + ";",
                        0),
                StaticSelector.field(
                        VerifiedTextureAtlasNativeInvocationAdapter.RECEIVER_DATA, receiver, "c", "L" + data + ";", 0),
                StaticSelector.field(
                        VerifiedTextureAtlasNativeInvocationAdapter.RECEIVER_OVERFLOW,
                        receiver,
                        "i",
                        "Ljava/util/ArrayList;",
                        0),
                method(VerifiedTextureAtlasNativeInvocationAdapter.SETTINGS_MARGIN, settings, "a", "()I"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.SETTINGS_ROTATE, settings, "b", "()Z"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.SETTINGS_MODEL_IMAGE, settings, "c", "()Z"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.SETTINGS_SCALE, settings, "d", "()D"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.DATA_ITEMS, data, "b", "()Ljava/util/ArrayList;"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.DATA_WIDTH, data, "c", "()I"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.DATA_HEIGHT, data, "d", "()I"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.DATA_SCALE, data, "a", "(D)V"),
                StaticSelector.field(VerifiedTextureAtlasNativeInvocationAdapter.DATA_CURRENT_SCALE, data, "b", "D", 0),
                method(VerifiedTextureAtlasNativeInvocationAdapter.DATA_IMPL, data, "a", "()L" + impl + ";"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.IMPL_CONTAINER, impl, "b", "()L" + container + ";"),
                method(
                        VerifiedTextureAtlasNativeInvocationAdapter.CONTAINER_CHILDREN,
                        container,
                        "getChildren",
                        "()[L" + layerRef + ";"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.ITEM_SCALE, item, "c", "()D"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.ITEM_RECT, item, "h", "()L" + rect + ";"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.ITEM_MODEL_RECT, item, "e", "()L" + rect + ";"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.ITEM_WIDTH, item, "f", "()I"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.ITEM_HEIGHT, item, "g", "()I"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.ITEM_TRANSFORM, item, "a", "(L" + affine + ";)V"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.ITEM_EDIT_LAYER, item, "a", "()Ljava/lang/Object;"),
                StaticSelector.field(
                        VerifiedTextureAtlasNativeInvocationAdapter.ITEM_CURRENT_TRANSFORM,
                        item,
                        "f",
                        "L" + affine + ";",
                        0),
                method(VerifiedTextureAtlasNativeInvocationAdapter.RECT_X, rect, "getX", "()F"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.RECT_Y, rect, "getY", "()F"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.RECT_WIDTH, rect, "getWidth", "()F"),
                method(VerifiedTextureAtlasNativeInvocationAdapter.RECT_HEIGHT, rect, "getHeight", "()F"),
                StaticSelector.constructor(
                        VerifiedTextureAtlasNativeInvocationAdapter.AFFINE_CREATE,
                        affine,
                        "(Ljava/awt/geom/AffineTransform;)V",
                        StaticSelector.ACCESS_PUBLIC),
                method(
                        VerifiedTextureAtlasNativeInvocationAdapter.LAYER_REF_LAYER,
                        layerRef,
                        "getLayer",
                        "()Ljava/lang/Object;"),
                method(
                        VerifiedTextureAtlasNativeInvocationAdapter.LAYER_REF_TRANSFORM,
                        layerRef,
                        "getTransformToParent",
                        "()L" + editorAffine + ";"),
                method(
                        VerifiedTextureAtlasNativeInvocationAdapter.LAYER_REF_SET_TRANSFORM,
                        layerRef,
                        "setTransformToParent",
                        "(L" + editorAffine + ";)V"),
                StaticSelector.constructor(
                        VerifiedTextureAtlasNativeInvocationAdapter.EDITOR_AFFINE_CREATE,
                        editorAffine,
                        "(Ljava/awt/geom/AffineTransform;)V",
                        StaticSelector.ACCESS_PUBLIC));
        return TestVerifiedResolvers.create(
                "5.3.02",
                VerifiedTextureAtlasSelectorContract.ADAPTER_SLICE_ID,
                Set.of(VerifiedTextureAtlasNativeInvocationAdapter.CAPABILITY_ID),
                selectors,
                Receiver.class.getClassLoader());
    }

    private static StaticSelector method(String alias, String owner, String name, String descriptor) {
        return StaticSelector.method(alias, owner, name, descriptor, StaticSelector.ACCESS_PUBLIC);
    }

    private static String internal(final Class<?> type) {
        return type.getName().replace('.', '/');
    }

    public static final class Receiver {
        private final Settings b;
        private final Data c;
        private final ArrayList<Item> i = new ArrayList<>();

        Receiver(Settings settings, Data data) {
            b = settings;
            c = data;
        }
    }

    public static final class Settings {
        double scale = 1D;
        boolean rotate;
        boolean modelImage;

        public int a() {
            return 1;
        }

        public boolean b() {
            return rotate;
        }

        public boolean c() {
            return modelImage;
        }

        public double d() {
            return scale;
        }
    }

    public static final class Data {
        private double b = 0.75D;
        private final ArrayList<Item> items;
        private final Impl impl;

        Data(ArrayList<Item> items, Impl impl) {
            this.items = items;
            this.impl = impl;
        }

        public Impl a() {
            return impl;
        }

        public void a(double value) {
            b = value;
        }

        public ArrayList<Item> b() {
            return items;
        }

        public int c() {
            return 32;
        }

        public int d() {
            return 16;
        }
    }

    public static final class Item {
        private Affine f;
        private double q = 1D;

        public double c() {
            return q;
        }

        private Rect rect;
        private int fullWidth = 12, fullHeight = 10;
        private final Object layer = new Object();

        Item(float width, float height, double x) {
            rect = new Rect(0, 0, width, height);
            f = new Affine(AffineTransform.getTranslateInstance(x, 0));
        }

        public Object a() {
            return layer;
        }

        public void a(Affine value) {
            f = value;
        }

        public Rect e() {
            return rect;
        }

        public int f() {
            return fullWidth;
        }

        public int g() {
            return fullHeight;
        }

        public Rect h() {
            return rect;
        }
    }

    public static final class Rect {
        final float x, y, width, height;

        Rect(float x, float y, float width, float height) {
            this.x = x;
            this.y = y;
            this.width = width;
            this.height = height;
        }

        public float getX() {
            return x;
        }

        public float getY() {
            return y;
        }

        public float getWidth() {
            return width;
        }

        public float getHeight() {
            return height;
        }
    }

    public static final class Affine extends AffineTransform {
        public Affine(AffineTransform value) {
            super(value);
        }
    }

    public static final class EditorAffine extends AffineTransform {
        public EditorAffine(AffineTransform value) {
            super(value);
        }
    }

    public static final class LayerRef {
        private final Object layer;
        private EditorAffine transform;

        LayerRef(Object layer, EditorAffine transform) {
            this.layer = layer;
            this.transform = transform;
        }

        public Object getLayer() {
            return layer;
        }

        public EditorAffine getTransformToParent() {
            return transform;
        }

        public void setTransformToParent(EditorAffine value) {
            try {
                transform = new EditorAffine(value.createInverse().createInverse());
            } catch (java.awt.geom.NoninvertibleTransformException failure) {
                throw new IllegalArgumentException(failure);
            }
        }
    }

    public static final class Container {
        private final LayerRef[] children;

        Container(LayerRef[] children) {
            this.children = children;
        }

        public LayerRef[] getChildren() {
            return children;
        }
    }

    public static final class Impl {
        private final Container container;

        Impl(Container container) {
            this.container = container;
        }

        public Container b() {
            return container;
        }
    }

    private static final class Fixture {
        final Item first = new Item(4, 3, 3);
        final Item second = new Item(2, 2, 9);
        final LayerRef firstRef = new LayerRef(first.layer, new EditorAffine(first.f));
        final LayerRef secondRef = new LayerRef(second.layer, new EditorAffine(second.f));
        final Data data = new Data(
                new ArrayList<>(List.of(first, second)), new Impl(new Container(new LayerRef[] {firstRef, secondRef})));
        final Receiver receiver = new Receiver(new Settings(), data);
    }

    @Test
    void plannerFatalErrorsPropagateAndReleaseLeaseAndRestoreTccl() {
        final RecordingLayouts layouts = new RecordingLayouts();
        final RuntimeTextureAtlasLayoutAlgorithmRegistry registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        final TextureAtlasAutoLayoutSelection selection = new TextureAtlasAutoLayoutSelection();
        registry.bindSelection(selection);
        final TextureAtlasAutoLayoutDispatcher dispatcher =
                new TextureAtlasAutoLayoutDispatcher(registry, selection, layouts);

        final ClassLoader originalLoader = Thread.currentThread().getContextClassLoader();
        final ClassLoader customLoader = new java.net.URLClassLoader(new java.net.URL[0], originalLoader);

        final OutOfMemoryError oom = new OutOfMemoryError("synthetic OOM in planner");
        final TextureAtlasLayoutPlanner customPlanner =
                (TextureAtlasLayoutPlanner) java.lang.reflect.Proxy.newProxyInstance(
                        customLoader, new Class<?>[] {TextureAtlasLayoutPlanner.class}, (proxy, method, arguments) -> {
                            assertSame(customLoader, Thread.currentThread().getContextClassLoader());
                            throw oom;
                        });
        final Registration oomHandle =
                registry.register(new TextureAtlasLayoutAlgorithm("oom", "OOM", false, customPlanner));

        selection.select(new TextureAtlasLayoutSelection("oom", false));
        final OutOfMemoryError thrownOom =
                org.junit.jupiter.api.Assertions.assertThrows(OutOfMemoryError.class, dispatcher::dispatch);
        assertSame(oom, thrownOom);
        assertSame(originalLoader, Thread.currentThread().getContextClassLoader(), "TCCL must be restored on fatal");
        oomHandle.close();

        final ThreadDeath death = new ThreadDeath();
        final Registration deathHandle =
                registry.register(new TextureAtlasLayoutAlgorithm("death", "Death", false, (items, constraints) -> {
                    throw death;
                }));
        selection.select(new TextureAtlasLayoutSelection("death", false));
        final ThreadDeath thrownDeath =
                org.junit.jupiter.api.Assertions.assertThrows(ThreadDeath.class, dispatcher::dispatch);
        assertSame(death, thrownDeath);
        deathHandle.close();
    }

    @Test
    void plannerLinkageErrorFallsBackToNativeSafely() {
        final RecordingLayouts layouts = new RecordingLayouts();
        final RuntimeTextureAtlasLayoutAlgorithmRegistry registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        final TextureAtlasAutoLayoutSelection selection = new TextureAtlasAutoLayoutSelection();
        registry.bindSelection(selection);
        final TextureAtlasAutoLayoutDispatcher dispatcher =
                new TextureAtlasAutoLayoutDispatcher(registry, selection, layouts);

        registry.register(new TextureAtlasLayoutAlgorithm("linkage", "Linkage", false, (items, constraints) -> {
            throw new NoClassDefFoundError("simulated missing optional dependency");
        }));

        selection.select(new TextureAtlasLayoutSelection("linkage", false));
        assertFalse(dispatcher.dispatch(), "LinkageError must fall back to native packing rather than aborting");
        assertEquals(0, layouts.applied);
    }

    @Test
    void layoutApplyFatalErrorPropagatesAndReleasesLease() {
        final RecordingLayouts layouts = new RecordingLayouts();
        final OutOfMemoryError applyOom = new OutOfMemoryError("synthetic OOM in apply");
        layouts.applyFailure = applyOom;

        final RuntimeTextureAtlasLayoutAlgorithmRegistry registry = new RuntimeTextureAtlasLayoutAlgorithmRegistry();
        final TextureAtlasAutoLayoutSelection selection = new TextureAtlasAutoLayoutSelection();
        registry.bindSelection(selection);

        final TextureAtlasAutoLayoutDispatcher dispatcher =
                new TextureAtlasAutoLayoutDispatcher(registry, selection, layouts);
        final Registration handle = registry.register(new TextureAtlasLayoutAlgorithm(
                "apply-oom", "Apply OOM", false, (items, constraints) -> layouts.snapshotPlan));
        selection.select(new TextureAtlasLayoutSelection("apply-oom", false));

        final OutOfMemoryError thrown =
                org.junit.jupiter.api.Assertions.assertThrows(OutOfMemoryError.class, dispatcher::dispatch);
        assertSame(applyOom, thrown);
        assertEquals(1, layouts.applied);
        handle.close();
    }
}
