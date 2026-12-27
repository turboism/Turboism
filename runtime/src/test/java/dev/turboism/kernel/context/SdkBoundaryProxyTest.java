package dev.turboism.kernel.context;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.CubismFacadeImpl;
import dev.turboism.diagnostics.CubismFacadeAuditEvent;
import dev.turboism.permissions.BoundaryNarrowingPolicy;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.permissions.ServiceGate;
import dev.turboism.sdk.cubism.CubismEditorApiUnavailableException;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.mesh.MeshEditService;
import dev.turboism.sdk.cubism.mesh.MeshMirrorControl;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Point2;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.sdk.diagnostics.DiagnosticReport;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.GuardedServiceFixture;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.sdk.plugin.PluginPaths;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.PluginServiceUnavailableException;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.sdk.ui.viewcontext.ViewContextMenuRegistry;
import dev.turboism.test.Stubs;
import dev.turboism.test.plugin.FakePluginPaths;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import dev.turboism.testkit.RuntimeTestKit;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.AbstractList;
import java.util.AbstractMap;
import java.util.AbstractSet;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Verifies the unified {@link SdkBoundaryProxy} and {@link BoundaryPolicy}: single-layer proxy
 * wrapping, single-pass carrier traversal, lock-free concurrent caching with call-amortized weak
 * eviction, and preserved gate precedence / exception contracts.
 */
final class SdkBoundaryProxyTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-06-01T00:00:00Z"), ZoneOffset.UTC);

    @TempDir
    static Path tempDir;

    @Test
    void coreContextAndNarrowingKeepAtMostOneProxyLayer() {
        final TestGenerationGate gate = new TestGenerationGate();
        final CorePluginContext rawContext = new CorePluginContext(
                dependencies(tempDir),
                PluginContextEnvironment.safeMode().generationGate(gate).build());

        final PluginContext guardedContext = rawContext.boundaryProxy().wrap(rawContext, PluginContext.class);
        assertSingleLayerProxy(guardedContext);
        assertSame(rawContext, SdkBoundaryProxy.unwrap(guardedContext));

        final PluginServiceDirectory guardedServices = guardedContext.services();
        assertSingleLayerProxy(guardedServices);

        final MeshMirrorControl mirrorControl = guardedServices.require(MeshMirrorControl.class);
        assertSingleLayerProxy(mirrorControl);

        final MeshEditService meshEdit = guardedServices.require(MeshEditService.class);
        assertSingleLayerProxy(meshEdit);

        final CubismFacade cubism = guardedContext.cubism();
        assertSingleLayerProxy(cubism);

        final ViewContextMenuRegistry menuRegistry = guardedServices.require(ViewContextMenuRegistry.class);
        assertSingleLayerProxy(menuRegistry);

        // Derive a narrowed single-layer context using SdkBoundaryNarrowable (the path used by
        // GatewayPermissionPolicy).
        final BoundaryNarrowingPolicy narrowing = new BoundaryNarrowingPolicy(
                List.of(),
                serviceType -> serviceType != MeshEditService.class,
                (permission, op) -> {
                    throw new CubismPermissionException("denied: " + permission);
                },
                Map.of(),
                name -> null);
        final PluginContext narrowed = rawContext.narrow(narrowing);
        assertSingleLayerProxy(narrowed);
        assertSame(rawContext, SdkBoundaryProxy.unwrap(narrowed));

        final PluginServiceDirectory narrowedServices = narrowed.services();
        assertSingleLayerProxy(narrowedServices);

        // Narrowed context hides denied services while keeping permitted services single-layer.
        assertFalse(narrowedServices.find(MeshEditService.class).isPresent());
        assertThrows(PluginServiceUnavailableException.class, () -> narrowedServices.require(MeshEditService.class));
        assertSingleLayerProxy(narrowedServices.require(MeshMirrorControl.class));
        assertSingleLayerProxy(narrowed.cubism());
        assertEquals(0, gate.inFlight(), "All calls must balance generation gate enter/exit");
    }

    @Test
    void compositeBoundaryProxyTraversesCarriersInSinglePass() {
        final TestGenerationGate gate = new TestGenerationGate();
        final BoundaryPolicy.AvailabilityPolicy availability =
                new BoundaryPolicy.AvailabilityPolicy(() -> Optional.of("5.3.05"), Set::of, () -> Optional.of("gen-1"));
        final BoundaryPolicy policy = BoundaryPolicy.create(gate, availability);
        policy.registerServiceGate(
                GuardedServiceFixture.class, (permission, op) -> {}, null, () -> true, fixtureGateRows());
        final BoundaryPolicy narrowedPolicy = policy.withNarrowing(new BoundaryNarrowingPolicy(
                List.of(), serviceType -> true, (permission, op) -> {}, Map.of(), name -> null));
        final SdkBoundaryProxy proxy = new SdkBoundaryProxy(narrowedPolicy);

        final GuardedServiceFixture rawChild = new SimpleFixture("child");
        final AtomicInteger listIterations = new AtomicInteger();
        final AtomicInteger setIterations = new AtomicInteger();
        final AtomicInteger mapIterations = new AtomicInteger();
        final AtomicInteger argListIterations = new AtomicInteger();
        final AtomicInteger argSetIterations = new AtomicInteger();
        final AtomicInteger argMapIterations = new AtomicInteger();
        final AtomicBoolean receivedRawChild = new AtomicBoolean();

        final GuardedServiceFixture rawParent = new SimpleFixture("parent") {
            @Override
            public GuardedServiceFixture child() {
                return rawChild;
            }

            @Override
            public List<GuardedServiceFixture> listChildren() {
                return new CountingList<>(List.of(rawChild), listIterations);
            }

            @Override
            public Set<GuardedServiceFixture> setChildren() {
                return new CountingSet<>(Set.of(rawChild), setIterations);
            }

            @Override
            public Map<String, GuardedServiceFixture> mapChildren() {
                return new CountingMap<>(Map.of("k", rawChild), mapIterations);
            }

            @Override
            public Optional<GuardedServiceFixture> optionalChild() {
                return Optional.of(rawChild);
            }

            @Override
            public GuardedServiceFixture[] transferArray(final GuardedServiceFixture[] input) {
                receivedRawChild.set(input.length == 1 && input[0] == rawChild);
                return new GuardedServiceFixture[] {rawChild};
            }

            @Override
            public CompletionStage<GuardedServiceFixture> stageChild() {
                return CompletableFuture.completedFuture(rawChild);
            }

            @Override
            public void acceptList(final List<GuardedServiceFixture> list) {
                receivedRawChild.set(list.size() == 1 && list.get(0) == rawChild);
            }

            @Override
            public void acceptSet(final Set<GuardedServiceFixture> set) {
                receivedRawChild.set(set.size() == 1 && set.iterator().next() == rawChild);
            }

            @Override
            public void acceptMap(final Map<String, GuardedServiceFixture> map) {
                receivedRawChild.set(map.size() == 1 && map.get("k") == rawChild);
            }

            @Override
            public void acceptOptional(final Optional<GuardedServiceFixture> optional) {
                receivedRawChild.set(optional.isPresent() && optional.get() == rawChild);
            }
        };

        final GuardedServiceFixture wrapped = proxy.wrap(rawParent, GuardedServiceFixture.class);
        assertSingleLayerProxy(wrapped);

        // Return value wrapping: each collection is iterated exactly once.
        final List<GuardedServiceFixture> returnedList = wrapped.listChildren();
        assertEquals(1, listIterations.get(), "Returned List must be traversed once");
        assertSingleLayerProxy(returnedList.get(0));
        assertSame(rawChild, SdkBoundaryProxy.unwrap(returnedList.get(0)));

        final Set<GuardedServiceFixture> returnedSet = wrapped.setChildren();
        assertEquals(1, setIterations.get(), "Returned Set must be traversed once");
        assertSingleLayerProxy(returnedSet.iterator().next());

        final Map<String, GuardedServiceFixture> returnedMap = wrapped.mapChildren();
        assertEquals(1, mapIterations.get(), "Returned Map must be traversed once");
        assertSingleLayerProxy(returnedMap.get("k"));

        final Optional<GuardedServiceFixture> returnedOpt = wrapped.optionalChild();
        assertTrue(returnedOpt.isPresent());
        assertSingleLayerProxy(returnedOpt.get());

        final GuardedServiceFixture wrappedChild = wrapped.child();
        assertSingleLayerProxy(wrappedChild);
        assertSame(returnedList.get(0), wrappedChild, "Cache must return identical proxy for same delegate");

        final GuardedServiceFixture[] returnedArray = wrapped.transferArray(new GuardedServiceFixture[] {wrappedChild});
        assertTrue(receivedRawChild.get(), "Array argument must be unwrapped before delegate invocation");
        assertSingleLayerProxy(returnedArray[0]);

        final GuardedServiceFixture stageResult =
                wrapped.stageChild().toCompletableFuture().join();
        assertSingleLayerProxy(stageResult);
        assertSame(wrappedChild, stageResult);

        // Argument unwrapping: each input collection is iterated exactly once.
        receivedRawChild.set(false);
        wrapped.acceptList(new CountingList<>(List.of(wrappedChild), argListIterations));
        assertEquals(1, argListIterations.get(), "Argument List must be unwrapped in a single pass");
        assertTrue(receivedRawChild.get());

        receivedRawChild.set(false);
        wrapped.acceptSet(new CountingSet<>(Set.of(wrappedChild), argSetIterations));
        assertEquals(1, argSetIterations.get(), "Argument Set must be unwrapped in a single pass");
        assertTrue(receivedRawChild.get());

        receivedRawChild.set(false);
        wrapped.acceptMap(new CountingMap<>(Map.of("k", wrappedChild), argMapIterations));
        assertEquals(1, argMapIterations.get(), "Argument Map must be unwrapped in a single pass");
        assertTrue(receivedRawChild.get());

        receivedRawChild.set(false);
        wrapped.acceptOptional(Optional.of(wrappedChild));
        assertTrue(receivedRawChild.get());
        assertEquals(0, gate.inFlight());
    }

    @Test
    void lockFreeCacheHandlesConcurrentWrapInvokeAndAmortizedWeakEviction() throws Exception {
        final TestGenerationGate gate = new TestGenerationGate();
        final SdkBoundaryProxy proxy = new SdkBoundaryProxy(BoundaryPolicy.forGeneration(gate));

        final GuardedServiceFixture sharedDelegate = new SimpleFixture("shared");
        final int threads = 8;
        final int iterationsPerThread = 200;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        final CountDownLatch start = new CountDownLatch(1);
        final List<Future<GuardedServiceFixture>> futures = new ArrayList<>();
        try {
            for (int t = 0; t < threads; t++) {
                final int threadId = t;
                futures.add(pool.submit((Callable<GuardedServiceFixture>) () -> {
                    start.await(5, TimeUnit.SECONDS);
                    GuardedServiceFixture first = null;
                    for (int i = 0; i < iterationsPerThread; i++) {
                        final GuardedServiceFixture wrapped = proxy.wrap(sharedDelegate, GuardedServiceFixture.class);
                        if (first == null) {
                            first = wrapped;
                        } else {
                            assertSame(first, wrapped);
                        }
                        assertEquals("shared:" + threadId + ":" + i, wrapped.mutate(threadId + ":" + i));
                    }
                    return first;
                }));
            }
            start.countDown();
            GuardedServiceFixture canonical = null;
            for (final Future<GuardedServiceFixture> future : futures) {
                final GuardedServiceFixture observed = future.get(10, TimeUnit.SECONDS);
                if (canonical == null) {
                    canonical = observed;
                } else {
                    assertSame(canonical, observed);
                }
            }
        } finally {
            pool.shutdownNow();
            pool.awaitTermination(5, TimeUnit.SECONDS);
        }

        // Weak eviction via call-amortized ReferenceQueue draining (DRAIN_MASK = 0x3F).
        final GuardedServiceFixture liveDelegate = new SimpleFixture("live");
        final GuardedServiceFixture liveWrapped = proxy.wrap(liveDelegate, GuardedServiceFixture.class);
        assertNotNull(liveWrapped);

        for (int i = 0; i < 64; i++) {
            proxy.wrap(new SimpleFixture("ephemeral-" + i), GuardedServiceFixture.class);
        }
        assertTrue(proxy.cachedDelegateCountForTesting() >= 2);

        boolean evicted = false;
        for (int attempt = 0; attempt < 25; attempt++) {
            System.gc();
            // Drive >= 64 proxy wrap lookups so call-amortized draining crosses the 0x3F cadence.
            for (int i = 0; i < 65; i++) {
                proxy.wrap(liveDelegate, GuardedServiceFixture.class);
            }
            if (proxy.cachedDelegateCountForTesting() <= 2) {
                evicted = true;
                break;
            }
            Thread.yield();
        }
        assertTrue(
                evicted,
                "Expected call-amortized ReferenceQueue draining to evict collected delegates, remaining="
                        + proxy.cachedDelegateCountForTesting());
    }

    @Test
    void lookupProbeDoesNotRetainWrappedDelegateAfterReturn() throws Exception {
        final SdkBoundaryProxy proxy = new SdkBoundaryProxy(BoundaryPolicy.forGeneration(new TestGenerationGate()));
        java.lang.ref.WeakReference<GuardedServiceFixture> delegateRef;
        {
            GuardedServiceFixture ephemeral = new SimpleFixture("probe-ephemeral");
            delegateRef = new java.lang.ref.WeakReference<>(ephemeral);
            assertNotNull(proxy.wrap(ephemeral, GuardedServiceFixture.class));
            // Do not invoke proxy.wrap again on this thread; probe.clear() must have released ephemeral.
            ephemeral = null;
        }
        boolean collected = false;
        for (int attempt = 0; attempt < 30; attempt++) {
            System.gc();
            if (delegateRef.get() == null) {
                collected = true;
                break;
            }
            Thread.sleep(20);
        }
        assertTrue(collected, "ThreadLocal LookupProbe must not retain the wrapped delegate after wrap() returns");
    }

    @Test
    void preservesGatePrecedenceRegistrationAdoptionAndTerminalExemptions() throws Exception {
        final TestGenerationGate gate = new TestGenerationGate();
        final AtomicBoolean allowPermission = new AtomicBoolean(true);
        final AtomicBoolean scopeActive = new AtomicBoolean(true);
        final AtomicBoolean registrationClosed = new AtomicBoolean(false);
        final AtomicBoolean versionSupported = new AtomicBoolean(true);

        final DisposableScope scope = new DisposableScope();

        final BoundaryPolicy.AvailabilityPolicy availability = new BoundaryPolicy.AvailabilityPolicy(
                () -> versionSupported.get() ? Optional.of("5.3.05") : Optional.of("4.2.00"),
                Set::of,
                () -> Optional.of("gen-1"));
        final BoundaryPolicy policy = BoundaryPolicy.create(gate, availability);
        final PermissionChecker checker = (permissionId, operationId) -> {
            if (!allowPermission.get()) {
                throw new CubismPermissionException("denied: " + permissionId + " / " + operationId);
            }
        };
        policy.registerServiceGate(GuardedServiceFixture.class, checker, scope, scopeActive::get, fixtureGateRows());

        final SdkBoundaryProxy proxy = new SdkBoundaryProxy(policy);
        final GuardedServiceFixture raw = new SimpleFixture("main") {
            @Override
            public GuardedServiceFixture child() {
                return new SimpleFixture("reg") {
                    @Override
                    public void close() {
                        registrationClosed.set(true);
                    }
                };
            }
        };
        final GuardedServiceFixture wrapped = proxy.wrap(raw, GuardedServiceFixture.class);

        // Normal invocation succeeds.
        assertEquals("main:ok", wrapped.mutate("ok"));

        // ServiceGate permission denial throws CubismPermissionException.
        allowPermission.set(false);
        assertThrows(CubismPermissionException.class, () -> wrapped.mutate("denied"));
        allowPermission.set(true);

        // ServiceGate stale write scope throws IllegalStateException.
        scopeActive.set(false);
        assertThrows(IllegalStateException.class, () -> wrapped.mutate("stale"));
        scopeActive.set(true);

        // Registration adoption closes returned registration if scope is already closed and refuses registration.
        scope.close();
        assertThrows(IllegalStateException.class, wrapped::child);
        assertTrue(registrationClosed.get(), "Returned Registration must be closed when scope refuses adoption");

        // Cubism version mismatch throws CubismEditorApiUnavailableException on restricted API.
        final MeshMirrorControl restricted = proxy.wrap(MeshMirrorControl.unavailable(), MeshMirrorControl.class);
        versionSupported.set(false);
        assertThrows(CubismEditorApiUnavailableException.class, () -> restricted.setCurrentAngleDegrees(15f));
        versionSupported.set(true);

        // Generation revocation blocks ordinary calls but allows zero-arg terminal close() and
        // UiScheduler.runUiTeardown.
        final AtomicBoolean teardownRan = new AtomicBoolean();
        final UiScheduler uiScheduler = proxy.wrap(
                (UiScheduler) Proxy.newProxyInstance(
                        getClass().getClassLoader(), new Class<?>[] {UiScheduler.class}, (p, m, a) -> {
                            if ("runUiTeardown".equals(m.getName()) && a != null && a[0] instanceof Runnable r) {
                                teardownRan.set(true);
                                r.run();
                                return true;
                            }
                            if ("runOnUiThread".equals(m.getName()) && a != null && a[0] instanceof Runnable r) {
                                r.run();
                                return (Registration) () -> {};
                            }
                            return null;
                        }),
                UiScheduler.class);

        gate.revoke();
        assertThrows(IllegalStateException.class, () -> wrapped.mutate("after-revoke"));
        assertThrows(IllegalStateException.class, () -> wrapped.close("with-arg"));
        wrapped.close(); // zero-arg terminal verb remains allowed
        assertThrows(IllegalStateException.class, () -> uiScheduler.runOnUiThread(() -> {}));
        uiScheduler.runUiTeardown(() -> {}, Duration.ofSeconds(1));
        assertTrue(teardownRan.get(), "UiScheduler.runUiTeardown must remain allowed after revocation");

        // Diagnostic Object methods remain callable after revocation.
        assertTrue(wrapped.equals(wrapped));
        assertNotNull(wrapped.toString());
        assertEquals(wrapped.hashCode(), wrapped.hashCode());
        assertEquals(0, gate.inFlight());
    }

    @Test
    void narrowedContextNarrowsCubismFacadeWithoutMutatingParentAndAuditsDenials() {
        final List<CubismFacadeAuditEvent> auditEvents = new ArrayList<>();
        final List<PluginDescriptor.PermissionRef> parentPermissions = List.of(
                Stubs.permissionRef(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                Stubs.permissionRef(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                Stubs.permissionRef(PermissionIds.TURBOISM_CUBISM_EDIT),
                Stubs.permissionRef(PermissionIds.TURBOISM_NETWORK),
                Stubs.permissionRef(PermissionIds.TURBOISM_PROCESS));
        final PluginDescriptor descriptor = Stubs.descriptorBuilder("dev.turboism.test.CubismNarrowing")
                .name("Cubism Narrowing Test")
                .version("0.1.0")
                .entrypoints("dev.turboism.test.CubismNarrowingPlugin")
                .license("Project License")
                .website("https://turboism.dev")
                .permissions(parentPermissions)
                .i18n("META-INF/turboism/i18n/messages")
                .build();
        final TestGenerationGate gate = new TestGenerationGate();
        final CorePluginContext rawContext = new CorePluginContext(
                CorePluginContext.Dependencies.builder(
                                descriptor,
                                Stubs.noopLogger(),
                                FakePluginPaths.of(tempDir),
                                FakeDirectUiScheduler.immediateOnly(),
                                RuntimeTestKit.scheduler(CLOCK, 1, 4),
                                Stubs.diagnostics(CLOCK.instant()),
                                new DisposableScope())
                        .hostSnapshotSource(RuntimeTestKit.emptyHostSnapshotSource())
                        .cubismAuditSink(auditEvents::add)
                        .clock(CLOCK)
                        .build(),
                PluginContextEnvironment.safeMode().generationGate(gate).build());

        final PluginContext parentContext = rawContext.boundaryProxy().wrap(rawContext, PluginContext.class);
        final List<PluginPermission> narrowedPermissions =
                List.of(Stubs.permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ, "test", "read"));
        final BoundaryNarrowingPolicy narrowing = new BoundaryNarrowingPolicy(
                narrowedPermissions,
                serviceType -> true,
                (permission, op) -> {},
                Map.of(),
                name -> null,
                bus -> bus,
                facade ->
                        facade instanceof CubismFacadeImpl impl ? impl.narrowPermissions(narrowedPermissions) : facade);
        final PluginContext narrowedContext = rawContext.narrow(narrowing);

        final CubismFacade parentCubism = parentContext.cubism();
        final CubismFacade narrowedCubism = narrowedContext.cubism();
        assertSingleLayerProxy(parentCubism);
        assertSingleLayerProxy(narrowedCubism);
        assertNotSame(SdkBoundaryProxy.unwrap(parentCubism), SdkBoundaryProxy.unwrap(narrowedCubism));

        // Narrowed facade denies writes while auditing denials on the parent's audit sink.
        assertThrows(
                CubismPermissionException.class, () -> narrowedCubism.skinning().apply("mesh-1", List.of("rot-1")));
        assertThrows(
                CubismPermissionException.class,
                () -> narrowedCubism.deformPaths().remove("mesh-1", Optional.empty()));
        assertTrue(
                auditEvents.stream()
                        .anyMatch(e -> e.severity() == DiagnosticReport.Severity.WARNING
                                && "skinning.apply".equals(e.operationId())),
                "Expected denied CubismFacadeAuditEvent for skinning.apply");
        assertTrue(
                auditEvents.stream()
                        .anyMatch(e -> e.severity() == DiagnosticReport.Severity.WARNING
                                && "deformPaths.remove".equals(e.operationId())),
                "Expected denied CubismFacadeAuditEvent for deformPaths.remove");

        // Parent facade remains completely unaffected and still passes its permission checks
        // (reaching the unavailable host adapter instead of throwing CubismPermissionException).
        assertThrows(
                UnsupportedOperationException.class,
                () -> parentCubism.skinning().apply("mesh-1", List.of("rot-1")));
        assertEquals(0, gate.inFlight());
    }

    @Test
    void preservesDeformerClosedSubtypesBehindSingleLayerProxy() {
        final TestGenerationGate gate = new TestGenerationGate();
        final SdkBoundaryProxy proxy = new SdkBoundaryProxy(BoundaryPolicy.forGeneration(gate));

        final WarpDeformer warp = (WarpDeformer) Proxy.newProxyInstance(
                getClass().getClassLoader(), new Class<?>[] {WarpDeformer.class}, (p, m, a) -> switch (m.getName()) {
                    case "id" -> new DeformerId("warp-1");
                    case "grid" ->
                        new WarpGrid(
                                1,
                                1,
                                false,
                                List.of(new Point2(0, 0), new Point2(1, 0), new Point2(0, 1), new Point2(1, 1)));
                    default -> throw new UnsupportedOperationException(m.getName());
                });
        final RotationDeformer rotation = (RotationDeformer) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {RotationDeformer.class},
                (p, m, a) -> new DeformerId("rot-1"));
        final Deformers source = (Deformers) Proxy.newProxyInstance(
                getClass().getClassLoader(),
                new Class<?>[] {Deformers.class},
                (p, m, a) -> m.getName().equals("all") ? List.of(warp, rotation) : warp);

        final Deformers wrapped = proxy.wrap(source, Deformers.class);
        final List<Deformer> all = wrapped.all();
        assertTrue(all.get(0) instanceof WarpDeformer);
        assertTrue(all.get(1) instanceof RotationDeformer);
        assertTrue(Proxy.isProxyClass(all.get(0).getClass()));
        assertTrue(Proxy.isProxyClass(all.get(1).getClass()));
        assertSame(warp, SdkBoundaryProxy.unwrap(all.get(0)));
        assertSame(rotation, SdkBoundaryProxy.unwrap(all.get(1)));
    }

    private static void assertSingleLayerProxy(final Object handle) {
        assertNotNull(handle);
        assertTrue(Proxy.isProxyClass(handle.getClass()), "Expected handle to be a JDK Proxy: " + handle.getClass());
        final Object unwrapped = SdkBoundaryProxy.unwrap(handle);
        assertFalse(
                Proxy.isProxyClass(unwrapped.getClass()),
                "Expected single-layer proxy without nested Proxy inside, got: " + unwrapped.getClass());
    }

    private static List<ServiceGate> fixtureGateRows() {
        return List.of(
                new ServiceGate(
                        GuardedServiceFixture.class,
                        "mutate",
                        "cubism.model.write",
                        "fixture.mutate",
                        ServiceGate.Access.WRITE),
                readGate("child"),
                new ServiceGate(
                        GuardedServiceFixture.class, "close", null, "fixture.close", ServiceGate.Access.TERMINAL),
                readGate("transferBytes"),
                readGate("transferMatrix"),
                readGate("transferArray"),
                readGate("optionalChild"),
                readGate("listChildren"),
                readGate("setChildren"),
                readGate("mapChildren"),
                readGate("nestedCarrierChildren"),
                readGate("stageChild"),
                readGate("unchangedSet"),
                readGate("unchangedMap"),
                readGate("unchangedOptional"),
                readGate("unchangedList"),
                readGate("acceptOptional"),
                readGate("acceptList"),
                readGate("acceptSet"),
                readGate("acceptMap"),
                readGate("mixedList"),
                readGate("mixedSet"),
                readGate("mixedMap"));
    }

    private static ServiceGate readGate(final String method) {
        return new ServiceGate(GuardedServiceFixture.class, method, null, "fixture." + method, ServiceGate.Access.READ);
    }

    private static CorePluginContext.Dependencies dependencies(final Path dataDir) {
        final PluginDescriptor descriptor = Stubs.descriptorBuilder("dev.turboism.test.SdkBoundaryProxyTest")
                .name("SDK Boundary Proxy Test")
                .version("0.1.0")
                .entrypoints("dev.turboism.test.SdkBoundaryProxyTestPlugin")
                .license("Project License")
                .website("https://turboism.dev")
                .permissions(List.of())
                .i18n("META-INF/turboism/i18n/messages")
                .build();
        final PluginLogger logger = Stubs.noopLogger();
        final PluginPaths paths = FakePluginPaths.of(dataDir);
        final UiScheduler uiScheduler = FakeDirectUiScheduler.immediateOnly();
        final DiagnosticReport diagnostics = Stubs.diagnostics(CLOCK.instant());
        return CorePluginContext.Dependencies.builder(
                        descriptor,
                        logger,
                        paths,
                        uiScheduler,
                        RuntimeTestKit.scheduler(CLOCK, 1, 4),
                        diagnostics,
                        new DisposableScope())
                .hostSnapshotSource(RuntimeTestKit.emptyHostSnapshotSource())
                .cubismAuditSink(ignored -> {})
                .clock(CLOCK)
                .build();
    }

    private static final class TestGenerationGate implements BoundaryPolicy.GenerationGate {
        private final AtomicBoolean active = new AtomicBoolean(true);
        private final AtomicInteger inFlight = new AtomicInteger();

        @Override
        public void enter() {
            if (!active.get()) {
                throw new IllegalStateException("Generation revoked");
            }
            inFlight.incrementAndGet();
        }

        @Override
        public void enterTerminal() {
            inFlight.incrementAndGet();
        }

        @Override
        public void exit() {
            inFlight.decrementAndGet();
        }

        @Override
        public boolean isFenced() {
            return !active.get();
        }

        void revoke() {
            active.set(false);
        }

        int inFlight() {
            return inFlight.get();
        }
    }

    private static class SimpleFixture implements GuardedServiceFixture {
        private final String name;

        SimpleFixture(final String name) {
            this.name = name;
        }

        @Override
        public String mutate(final String value) {
            return name + ":" + value;
        }

        @Override
        public GuardedServiceFixture child() {
            return this;
        }

        @Override
        public void close() {}
    }

    private static final class CountingList<E> extends AbstractList<E> {
        private final List<E> backing;
        private final AtomicInteger iterations;

        CountingList(final List<E> backing, final AtomicInteger iterations) {
            this.backing = backing;
            this.iterations = iterations;
        }

        @Override
        public E get(final int index) {
            if (index == 0) {
                iterations.incrementAndGet();
            }
            return backing.get(index);
        }

        @Override
        public int size() {
            return backing.size();
        }
    }

    private static final class CountingSet<E> extends AbstractSet<E> {
        private final Set<E> backing;
        private final AtomicInteger iterations;

        CountingSet(final Set<E> backing, final AtomicInteger iterations) {
            this.backing = backing;
            this.iterations = iterations;
        }

        @Override
        public Iterator<E> iterator() {
            final Iterator<E> delegate = backing.iterator();
            return new Iterator<>() {
                @Override
                public boolean hasNext() {
                    return delegate.hasNext();
                }

                @Override
                public E next() {
                    iterations.incrementAndGet();
                    return delegate.next();
                }
            };
        }

        @Override
        public int size() {
            return backing.size();
        }
    }

    private static final class CountingMap<K, V> extends AbstractMap<K, V> {
        private final Map<K, V> backing;
        private final AtomicInteger iterations;

        CountingMap(final Map<K, V> backing, final AtomicInteger iterations) {
            this.backing = backing;
            this.iterations = iterations;
        }

        @Override
        public Set<Entry<K, V>> entrySet() {
            return new CountingSet<>(backing.entrySet(), iterations);
        }

        @Override
        public int size() {
            return backing.size();
        }
    }
}
