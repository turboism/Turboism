package dev.turboism.adapter.cubism.mirror;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.reflect.HostHandles;
import dev.turboism.mapping.verification.ReviewedCubismArtifactTest;
import dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorConflictEvent;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorParameterRule;
import dev.turboism.sdk.cubism.mirror.MirrorParametersAutoMappedEvent;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorRelationListener;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.plugin.Registration;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

final class MirrorRelationCoordinatorTest {

    @Test
    void loadsObfuscatedMirrorHostNamesFromDedicatedTableForEveryReviewedVersion() {
        assertEquals("com/live2d/core/a", MirrorHostNames.COPY_PARAM_CLASS);
        assertEquals("com/live2d/core/a$c", MirrorHostNames.COPY_MODE_CLASS);
        assertEquals("a", MirrorHostNames.COPY_MODE_DEFAULT_FIELD);
        assertEquals("a", MirrorHostNames.COPY_PARAM_DO_COPY_METHOD);
        assertEquals("a", MirrorHostNames.MODEL_HANDLER_ADD_CONTROLLABLE_METHOD);
        assertEquals("a", MirrorHostNames.MODEL_HANDLER_ADD_PARAMETER_METHOD);
        assertEquals("a", MirrorHostNames.KEYFORM_ON_GRID_ACCESS_KEY_METHOD);
        assertEquals("b", MirrorHostNames.KEYFORM_ON_GRID_FORM_GUID_METHOD);
        assertEquals("a", MirrorHostNames.GRID_ACCESS_KEY_LIST_METHOD);
        assertEquals("getUpdateVersion", MirrorHostNames.PARAM_SET_GET_UPDATE_VERSION_METHOD);
        assertEquals("updateVersion", MirrorHostNames.PARAM_SET_UPDATE_VERSION_FIELD);
        assertEquals("Lcom/live2d/core/a;", MirrorHostNames.COPY_PARAMETER_DESCRIPTOR);
        final var baseline = TargetClassTable.values(MirrorHostNames.TABLE, "5.0.00");
        for (final String version : TargetClassTable.load(MirrorHostNames.TABLE).keySet()) {
            assertEquals(baseline, TargetClassTable.values(MirrorHostNames.TABLE, version), version);
        }
    }

    @Test
    void managesRelationLifecycleDebouncesConflictsAndMergesAutoRules() {
        final MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator();
        final MirrorRelationDefinition def = new MirrorRelationDefinition(
                "rel-1",
                "model-1",
                "Eye L <-> Eye R",
                MirrorObjectKind.ART_MESH,
                "guid-a",
                "guid-b",
                "ArtMesh_L",
                "ArtMesh_R",
                Optional.of(new PartId("Part_Eye")),
                MirrorAxisSpec.canvasVertical(),
                List.of(0, 1),
                List.of(),
                MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                false,
                MirrorSyncChannels.all(),
                true);

        final List<MirrorConflictEvent> conflicts = new ArrayList<>();
        final List<MirrorParameterRule> autoRules = new ArrayList<>();
        final MirrorRelationListener listener = new MirrorRelationListener() {
            @Override
            public void onSimultaneousEditBlocked(final MirrorConflictEvent event) {
                conflicts.add(event);
            }

            @Override
            public void onParametersAutoMapped(final String relationId, final List<MirrorParameterRule> updatedRules) {
                autoRules.addAll(updatedRules);
            }
        };

        final Registration relReg = coordinator.activateRelation("dev.turboism.plugin.mirror-relation", def, listener);
        assertTrue(coordinator.hasAnyRelations());
        assertTrue(coordinator.hasAnyEnabledRelations());
        assertEquals(1, coordinator.listRelations("model-1").size());
        assertEquals(1, coordinator.enabledRelations("model-1").size());

        // Second rapid conflict event for the same relation must be debounced.
        final MirrorConflictEvent conflict =
                new MirrorConflictEvent("rel-1", "model-1", "Eye L", "Eye R", "both selected");
        coordinator.notifySimultaneousEditBlocked(conflict);
        coordinator.notifySimultaneousEditBlocked(conflict);
        assertEquals(1, conflicts.size());

        // Auto-mapped rules merge into live relation definition and notify the relation listener.
        final MirrorParameterRule rule =
                MirrorParameterRule.existingCounterpart("ParamEyeLOpen", "ParamEyeROpen", false, false);
        coordinator.appendAutoMappedRules("model-1", "rel-1", List.of(rule));
        assertEquals(1, autoRules.size());
        assertEquals(
                1, coordinator.listRelations("model-1").get(0).parameterRules().size());

        // Updating enabled=false pauses live sync without unbinding.
        coordinator.updateRelation("dev.turboism.plugin.mirror-relation", def.withEnabled(false));
        assertTrue(coordinator.hasAnyRelations());
        assertEquals(false, coordinator.hasAnyEnabledRelations());
        assertEquals(1, coordinator.listRelations("model-1").size());
        assertTrue(coordinator.enabledRelations("model-1").isEmpty());

        // Unbinding via registration removes only the relation.
        relReg.close();
        assertEquals(false, coordinator.hasAnyRelations());
        assertEquals(false, coordinator.hasAnyEnabledRelations());
        assertTrue(coordinator.listRelations("model-1").isEmpty());

        // Plugin cleanup clears all remaining plugin-owned relations.
        coordinator.activateRelation("dev.turboism.plugin.mirror-relation", def, listener);
        assertTrue(coordinator.hasAnyRelations());
        assertTrue(coordinator.hasAnyEnabledRelations());
        coordinator.clearPlugin("dev.turboism.plugin.mirror-relation");
        assertEquals(false, coordinator.hasAnyRelations());
        assertEquals(false, coordinator.hasAnyEnabledRelations());
        assertTrue(coordinator.listRelations("model-1").isEmpty());

        // removeModel and close also reset fast-path flags.
        coordinator.activateRelation("dev.turboism.plugin.mirror-relation", def, listener);
        coordinator.removeModel("model-1");
        assertEquals(false, coordinator.hasAnyRelations());
        assertEquals(false, coordinator.hasAnyEnabledRelations());

        coordinator.activateRelation("dev.turboism.plugin.mirror-relation", def, listener);
        coordinator.close();
        assertEquals(false, coordinator.hasAnyRelations());
        assertEquals(false, coordinator.hasAnyEnabledRelations());
    }

    @Test
    void bindsAndDisconnectsAuthoringWriter() {
        final MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator();
        assertEquals(null, coordinator.authoringWriter());
        final dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter writer = write -> {};
        coordinator.bindAuthoringWriter(writer);
        assertEquals(writer, coordinator.authoringWriter());
        coordinator.disconnectAuthoringWriter();
        assertEquals(null, coordinator.authoringWriter());
        coordinator.close();
    }

    @Test
    void activateRelationEvictsDuplicateUnorderedEndpointPair() {
        final MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator();
        final MirrorRelationListener listener = new MirrorRelationListener() {};
        final MirrorRelationDefinition first = new MirrorRelationDefinition(
                "rel-1",
                "model-1",
                "Eye L <-> Eye R",
                MirrorObjectKind.WARP_DEFORMER,
                "guid-a",
                "guid-b",
                "Warp_L",
                "Warp_R",
                Optional.empty(),
                MirrorAxisSpec.canvasVertical(),
                List.of(0, 1),
                List.of(),
                MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                false,
                MirrorSyncChannels.all(),
                true);
        final MirrorRelationDefinition reversedDuplicate = new MirrorRelationDefinition(
                "rel-2",
                "model-1",
                "Eye R <-> Eye L",
                MirrorObjectKind.WARP_DEFORMER,
                "guid-b",
                "guid-a",
                "Warp_R",
                "Warp_L",
                Optional.empty(),
                MirrorAxisSpec.canvasVertical(),
                List.of(0, 1),
                List.of(),
                MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                false,
                MirrorSyncChannels.all(),
                true);

        coordinator.activateRelation("dev.turboism.plugin.mirror-relation", first, listener);
        coordinator.activateRelation("dev.turboism.plugin.mirror-relation", reversedDuplicate, listener);

        final List<MirrorRelationDefinition> active = coordinator.listRelations("model-1");
        assertEquals(1, active.size());
        assertEquals("rel-2", active.get(0).relationId());
        coordinator.close();
    }

    @Test
    void appendAutoMappedRulesPublishesMirrorParametersAutoMappedEventToEventBroker() throws Exception {
        final var scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try {
            final var broker = new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            final var owner = broker.admit("dev.example.mirror-automap-observer");
            final var received = new java.util.concurrent.atomic.AtomicReference<
                    dev.turboism.sdk.cubism.mirror.MirrorParametersAutoMappedEvent>();
            final var latch = new java.util.concurrent.CountDownLatch(1);
            broker.subscribe(
                    owner.key(), dev.turboism.sdk.cubism.mirror.MirrorParametersAutoMappedEvent.class, event -> {
                        received.set(event);
                        latch.countDown();
                    });
            owner.activate();

            final MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator();
            coordinator.attachEventBroker(broker);
            final MirrorRelationDefinition def = new MirrorRelationDefinition(
                    "rel-auto",
                    "model-auto",
                    "Eye L <-> Eye R",
                    MirrorObjectKind.ART_MESH,
                    "guid-a",
                    "guid-b",
                    "ArtMesh_L",
                    "ArtMesh_R",
                    Optional.empty(),
                    MirrorAxisSpec.canvasVertical(),
                    List.of(0, 1),
                    List.of(),
                    MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                    false,
                    MirrorSyncChannels.all(),
                    true);
            coordinator.activateRelation("dev.turboism.plugin.mirror-relation", def);

            final MirrorParameterRule rule =
                    MirrorParameterRule.existingCounterpart("ParamEyeLOpen", "ParamEyeROpen", false, false);
            coordinator.appendAutoMappedRules("model-auto", "rel-auto", List.of(rule));

            assertTrue(latch.await(2, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals("rel-auto", received.get().relationId());
            assertEquals("model-auto", received.get().modelGuid());
            assertEquals(List.of(rule), received.get().updatedRules());
            coordinator.close();
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void restoreParameterValuesAndRefreshRestoresUpdateVersionAfterModelReinit() throws Throwable {
        final String paramGuid = "param-angle-z";
        final float initialValue = -30.0f;
        final float overrideValue = 0.0f;
        final int initialUpdateVersion = 17;
        final int reinitParamCount = 5;
        final StubParameterSet paramSet = new StubParameterSet(initialUpdateVersion);
        final StubParameter param = new StubParameter(paramSet, initialValue);
        final MethodHandles.Lookup lookup = MethodHandles.lookup();
        final MethodHandle setValue = lookup.findVirtual(
                        StubParameter.class, "setValue", MethodType.methodType(void.class, float.class))
                .asType(MethodType.methodType(void.class, Object.class, float.class));
        final MethodHandle setVersion = lookup.findVirtual(
                        StubParameterSet.class, "setUpdateVersion", MethodType.methodType(void.class, int.class))
                .asType(MethodType.methodType(void.class, Object.class, int.class));

        // Simulate PoseEvaluator.applyOverrides bumping updateVersion on temporary pose change.
        setValue.invokeExact((Object) param, overrideValue);
        assertEquals(overrideValue, param.value);
        assertEquals(initialUpdateVersion + 1, paramSet.updateVersion);

        NativeMirrorOperations.restoreParameterValuesAndRefresh(
                paramSet,
                initialUpdateVersion,
                Map.of(paramGuid, param),
                Map.of(paramGuid, initialValue),
                setValue,
                setVersion,
                () -> {
                    // Simulate CModel.reinitModelInstance rebuilding CParameterSet via add().
                    assertEquals(initialValue, param.value);
                    paramSet.updateVersion += reinitParamCount;
                });

        assertEquals(initialValue, param.value);
        assertEquals(initialUpdateVersion, paramSet.updateVersion);
    }

    @Test
    @ReviewedCubismArtifactTest
    void hostHandlesResolveAndRestoreCParameterSetUpdateVersionAcrossReviewedCubismJars() throws Throwable {
        final String refRootEnv = System.getenv("TURBOISM_CUBISM_REF_ROOT");
        Assumptions.assumeTrue(
                refRootEnv != null && !refRootEnv.isBlank() && Files.isDirectory(Path.of(refRootEnv)),
                "TURBOISM_CUBISM_REF_ROOT not configured");
        final List<Path> jars = new ArrayList<>();
        try (var dirs = Files.list(Path.of(refRootEnv))) {
            dirs.filter(Files::isDirectory).sorted().forEach(dir -> {
                final Path jar = dir.resolve("Live2D_Cubism.jar");
                if (Files.isRegularFile(jar)) {
                    jars.add(jar);
                }
            });
        }
        Assumptions.assumeFalse(jars.isEmpty(), "No Live2D_Cubism.jar archives found under TURBOISM_CUBISM_REF_ROOT");
        final int expectedVersion = 42;
        for (final Path jarPath : jars) {
            try (URLClassLoader loader = new URLClassLoader(
                    new URL[] {jarPath.toUri().toURL()}, getClass().getClassLoader())) {
                final Class<?> paramSetClass =
                        Class.forName("com.live2d.cubism.doc.model.param.CParameterSet", false, loader);
                final MethodHandle getUpdateVersion = HostHandles.virtual(
                        paramSetClass,
                        MirrorHostNames.PARAM_SET_GET_UPDATE_VERSION_METHOD,
                        "()I",
                        MethodType.methodType(int.class, Object.class));
                final MethodHandle setUpdateVersion = HostHandles.setter(
                        paramSetClass,
                        MirrorHostNames.PARAM_SET_UPDATE_VERSION_FIELD,
                        "I",
                        MethodType.methodType(void.class, Object.class, int.class));
                final Object paramSet = paramSetClass.getConstructor().newInstance();
                final int before = (int) getUpdateVersion.invokeExact(paramSet);
                paramSetClass.getMethod("setUpdated").invoke(paramSet);
                assertEquals(before + 1, (int) getUpdateVersion.invokeExact(paramSet), jarPath.toString());
                setUpdateVersion.invokeExact(paramSet, expectedVersion);
                assertEquals(expectedVersion, (int) getUpdateVersion.invokeExact(paramSet), jarPath.toString());
            }
        }
    }

    @Test
    void bridgesConflictAndHealthEventsToEventBusWithoutDuplicatingListenerCallbacks() throws Exception {
        final dev.turboism.core.runtime.RuntimeScheduler scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        try (MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator()) {
            final dev.turboism.core.event.RuntimeEventBroker broker =
                    new dev.turboism.core.event.RuntimeEventBroker(scheduler);
            coordinator.attachEventBroker(broker);

            final MirrorRelationDefinition def = new MirrorRelationDefinition(
                    "rel-bridge",
                    "model-1",
                    "Eye L <-> Eye R",
                    MirrorObjectKind.ART_MESH,
                    "guid-a",
                    "guid-b",
                    "ArtMesh_L",
                    "ArtMesh_R",
                    Optional.of(new PartId("Part_Eye")),
                    MirrorAxisSpec.canvasVertical(),
                    List.of(0, 1),
                    List.of(),
                    MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                    false,
                    MirrorSyncChannels.all(),
                    true);

            final List<MirrorConflictEvent> listenerConflicts = new java.util.concurrent.CopyOnWriteArrayList<>();
            final List<dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent> listenerHealth =
                    new java.util.concurrent.CopyOnWriteArrayList<>();
            final MirrorRelationListener listener = new MirrorRelationListener() {
                @Override
                public void onSimultaneousEditBlocked(final MirrorConflictEvent event) {
                    listenerConflicts.add(event);
                }

                @Override
                public void onHealthChanged(final dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent event) {
                    listenerHealth.add(event);
                }
            };
            coordinator.activateRelation("dev.example.mirror", def, listener);

            final dev.turboism.core.event.RuntimeEventBroker.Owner observer = broker.admit("dev.example.mirror-bus");
            final List<MirrorConflictEvent> busConflicts = new java.util.concurrent.CopyOnWriteArrayList<>();
            final List<dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent> busHealth =
                    new java.util.concurrent.CopyOnWriteArrayList<>();
            final java.util.concurrent.CountDownLatch conflictLatch = new java.util.concurrent.CountDownLatch(1);
            final java.util.concurrent.CountDownLatch healthLatch = new java.util.concurrent.CountDownLatch(1);
            broker.subscribe(observer.key(), MirrorConflictEvent.class, event -> {
                busConflicts.add(event);
                conflictLatch.countDown();
            });
            broker.subscribe(observer.key(), dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent.class, event -> {
                busHealth.add(event);
                healthLatch.countDown();
            });
            observer.activate();

            final MirrorConflictEvent conflict =
                    new MirrorConflictEvent("rel-bridge", "model-1", "ArtMesh_L", "ArtMesh_R", "both edited");
            final dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent health =
                    new dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent(
                            "rel-bridge",
                            "model-1",
                            dev.turboism.sdk.cubism.mirror.MirrorRelationHealthStatus.MISSING_RIGHT,
                            "missing counterpart");
            coordinator.notifySimultaneousEditBlocked(conflict);
            coordinator.notifyHealthChanged(health);

            assertTrue(conflictLatch.await(1, java.util.concurrent.TimeUnit.SECONDS));
            assertTrue(healthLatch.await(1, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(List.of(conflict), listenerConflicts);
            assertEquals(List.of(conflict), busConflicts);
            assertEquals(List.of(health), listenerHealth);
            assertEquals(List.of(health), busHealth);

            observer.beginClosing();
            coordinator.notifyHealthChanged(new dev.turboism.sdk.cubism.mirror.MirrorRelationHealthEvent(
                    "rel-bridge",
                    "model-1",
                    dev.turboism.sdk.cubism.mirror.MirrorRelationHealthStatus.HEALTHY,
                    "recovered"));
            assertEquals(2, listenerHealth.size());
            assertEquals(1, busHealth.size());
        } finally {
            scheduler.shutdown();
        }
    }

    @Test
    void attachEventBrokerAndCloseConcurrentlyLeavesNoActiveProjectFileSubscription() throws Exception {
        // Deterministic re-entrant close triggered during subscribeInternal must close the new subscription.
        final RuntimeEventBroker reentrantBroker = RuntimeEventBroker.synchronousOnly();
        final MirrorRelationCoordinator reentrantCoordinator = new MirrorRelationCoordinator();
        reentrantBroker.addSubscriptionDemandListener(eventType -> {
            if (eventType == ProjectFileLifecycleEvent.After.class) {
                reentrantCoordinator.close();
            }
        });
        reentrantCoordinator.attachEventBroker(reentrantBroker);
        assertFalse(reentrantBroker.hasObserversFor(ProjectFileLifecycleEvent.After.class));

        // Concurrent interleaving of attachEventBroker and close must never leave an active subscription.
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int iteration = 0; iteration < 64; iteration++) {
                final RuntimeEventBroker broker = RuntimeEventBroker.synchronousOnly();
                final MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator();
                final CyclicBarrier barrier = new CyclicBarrier(2);
                final Future<?> attachTask = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    coordinator.attachEventBroker(broker);
                    return null;
                });
                final Future<?> closeTask = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    coordinator.close();
                    return null;
                });
                attachTask.get(5, TimeUnit.SECONDS);
                closeTask.get(5, TimeUnit.SECONDS);
                assertFalse(
                        broker.hasObserversFor(ProjectFileLifecycleEvent.After.class),
                        "Leaked ProjectFileLifecycleEvent.After subscription on iteration " + iteration);
            }
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }

    @Test
    void appendAutoMappedRulesSkipsNotificationsWhenClosedRemovedOrConcurrentlyReplaced() throws Exception {
        final var scheduler = dev.turboism.testkit.RuntimeTestKit.scheduler();
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
            final RuntimeEventBroker.Owner observer = broker.admit("dev.example.mirror-automap-race");
            final List<MirrorParametersAutoMappedEvent> busEvents = new CopyOnWriteArrayList<>();
            broker.subscribe(observer.key(), MirrorParametersAutoMappedEvent.class, busEvents::add);
            observer.activate();

            final MirrorRelationDefinition def = new MirrorRelationDefinition(
                    "rel-race",
                    "model-race",
                    "Eye L <-> Eye R",
                    MirrorObjectKind.ART_MESH,
                    "guid-a",
                    "guid-b",
                    "ArtMesh_L",
                    "ArtMesh_R",
                    Optional.empty(),
                    MirrorAxisSpec.canvasVertical(),
                    List.of(0, 1),
                    List.of(),
                    MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                    false,
                    MirrorSyncChannels.all(),
                    true);
            final MirrorParameterRule rule =
                    MirrorParameterRule.existingCounterpart("ParamEyeLOpen", "ParamEyeROpen", false, false);

            // 1. Removed relation must neither notify listener nor publish event.
            final MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator();
            coordinator.attachEventBroker(broker);
            final AtomicInteger removedListenerCalls = new AtomicInteger();
            final MirrorRelationListener removedListener = new MirrorRelationListener() {
                @Override
                public void onParametersAutoMapped(
                        final String relationId, final List<MirrorParameterRule> updatedRules) {
                    removedListenerCalls.incrementAndGet();
                }
            };
            final Registration reg = coordinator.activateRelation("dev.example.plugin-a", def, removedListener);
            reg.close();
            coordinator.appendAutoMappedRules("model-race", "rel-race", List.of(rule));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(0, removedListenerCalls.get());
            assertTrue(busEvents.isEmpty());

            // 2. Concurrent removal/replacement during appendAutoMappedRules must never emit phantom events.
            for (int iteration = 0; iteration < 32; iteration++) {
                busEvents.clear();
                final AtomicInteger firstCalls = new AtomicInteger();
                final AtomicInteger secondCalls = new AtomicInteger();
                final MirrorRelationListener firstListener = new MirrorRelationListener() {
                    @Override
                    public void onParametersAutoMapped(
                            final String relationId, final List<MirrorParameterRule> updatedRules) {
                        firstCalls.incrementAndGet();
                    }
                };
                final MirrorRelationListener secondListener = new MirrorRelationListener() {
                    @Override
                    public void onParametersAutoMapped(
                            final String relationId, final List<MirrorParameterRule> updatedRules) {
                        secondCalls.incrementAndGet();
                    }
                };
                coordinator.activateRelation("dev.example.plugin-a", def, firstListener);
                final boolean replaceMode = (iteration & 1) == 1;
                final CyclicBarrier barrier = new CyclicBarrier(2);
                final Future<?> mutator = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    if (replaceMode) {
                        coordinator.activateRelation("dev.example.plugin-a", def, secondListener);
                    } else {
                        coordinator.clearPlugin("dev.example.plugin-a");
                    }
                    return null;
                });
                final Future<?> appender = pool.submit(() -> {
                    barrier.await(5, TimeUnit.SECONDS);
                    coordinator.appendAutoMappedRules("model-race", "rel-race", List.of(rule));
                    return null;
                });
                mutator.get(5, TimeUnit.SECONDS);
                appender.get(5, TimeUnit.SECONDS);
                broker.awaitPendingDeliveries(Duration.ofSeconds(2));

                final int totalListenerCalls = firstCalls.get() + secondCalls.get();
                assertEquals(totalListenerCalls, busEvents.size(), "iteration " + iteration);
                if (replaceMode) {
                    assertEquals(1, totalListenerCalls, "iteration " + iteration);
                    if (secondCalls.get() == 1) {
                        assertEquals(
                                List.of(rule),
                                coordinator.listRelations("model-race").get(0).parameterRules());
                    }
                } else {
                    assertTrue(totalListenerCalls <= 1, "iteration " + iteration);
                    assertTrue(coordinator.listRelations("model-race").isEmpty());
                }
                coordinator.clearPlugin("dev.example.plugin-a");
            }

            // 3. Closed coordinator must neither notify listener nor publish event.
            busEvents.clear();
            final AtomicInteger closedListenerCalls = new AtomicInteger();
            coordinator.activateRelation("dev.example.plugin-a", def, new MirrorRelationListener() {
                @Override
                public void onParametersAutoMapped(
                        final String relationId, final List<MirrorParameterRule> updatedRules) {
                    closedListenerCalls.incrementAndGet();
                }
            });
            coordinator.close();
            coordinator.appendAutoMappedRules("model-race", "rel-race", List.of(rule));
            broker.awaitPendingDeliveries(Duration.ofSeconds(2));
            assertEquals(0, closedListenerCalls.get());
            assertTrue(busEvents.isEmpty());
        } finally {
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
            scheduler.shutdown();
        }
    }

    @Test
    void clearPluginClearsConflictDebounceWithoutAffectingOtherPlugins() {
        final MirrorRelationCoordinator coordinator = new MirrorRelationCoordinator();
        final MirrorRelationDefinition pluginADef = new MirrorRelationDefinition(
                "rel-1",
                "model-1",
                "Eye L <-> Eye R",
                MirrorObjectKind.ART_MESH,
                "guid-a",
                "guid-b",
                "ArtMesh_L",
                "ArtMesh_R",
                Optional.empty(),
                MirrorAxisSpec.canvasVertical(),
                List.of(0, 1),
                List.of(),
                MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                false,
                MirrorSyncChannels.all(),
                true);
        final MirrorRelationDefinition pluginBDef = new MirrorRelationDefinition(
                "rel-2",
                "model-1",
                "Brow L <-> Brow R",
                MirrorObjectKind.ART_MESH,
                "guid-c",
                "guid-d",
                "Brow_L",
                "Brow_R",
                Optional.empty(),
                MirrorAxisSpec.canvasVertical(),
                List.of(0, 1),
                List.of(),
                MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                false,
                MirrorSyncChannels.all(),
                true);

        final List<MirrorConflictEvent> pluginAConflicts = new ArrayList<>();
        final List<MirrorConflictEvent> pluginBConflicts = new ArrayList<>();
        final MirrorRelationListener pluginAListener = new MirrorRelationListener() {
            @Override
            public void onSimultaneousEditBlocked(final MirrorConflictEvent event) {
                pluginAConflicts.add(event);
            }
        };
        final MirrorRelationListener pluginBListener = new MirrorRelationListener() {
            @Override
            public void onSimultaneousEditBlocked(final MirrorConflictEvent event) {
                pluginBConflicts.add(event);
            }
        };

        coordinator.activateRelation("dev.example.plugin-a", pluginADef, pluginAListener);
        coordinator.activateRelation("dev.example.plugin-b", pluginBDef, pluginBListener);

        final MirrorConflictEvent conflictA =
                new MirrorConflictEvent("rel-1", "model-1", "ArtMesh_L", "ArtMesh_R", "both selected");
        final MirrorConflictEvent conflictB =
                new MirrorConflictEvent("rel-2", "model-1", "Brow_L", "Brow_R", "both selected");

        coordinator.notifySimultaneousEditBlocked(conflictA);
        coordinator.notifySimultaneousEditBlocked(conflictA);
        assertEquals(1, pluginAConflicts.size());

        coordinator.notifySimultaneousEditBlocked(conflictB);
        assertEquals(1, pluginBConflicts.size());

        coordinator.clearPlugin("dev.example.plugin-a");

        // Re-registering the same relationId immediately (within 800ms) must receive conflict notifications again.
        coordinator.activateRelation("dev.example.plugin-a", pluginADef, pluginAListener);
        coordinator.notifySimultaneousEditBlocked(conflictA);
        assertEquals(2, pluginAConflicts.size());

        // Unrelated plugin's conflict debounce entry must remain intact.
        coordinator.notifySimultaneousEditBlocked(conflictB);
        assertEquals(1, pluginBConflicts.size());

        coordinator.close();
    }

    private static final class StubParameterSet {
        int updateVersion;

        StubParameterSet(final int updateVersion) {
            this.updateVersion = updateVersion;
        }

        void setUpdateVersion(final int version) {
            this.updateVersion = version;
        }
    }

    private static final class StubParameter {
        final StubParameterSet owner;
        float value;

        StubParameter(final StubParameterSet owner, final float value) {
            this.owner = owner;
            this.value = value;
        }

        void setValue(final float next) {
            this.value = next;
            owner.updateVersion++;
        }
    }
}
