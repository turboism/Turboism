package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.test.event.RecordingEventBus;
import dev.turboism.test.plugin.FakePluginContext;
import java.time.Duration;
import java.util.AbstractMap;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * Verifies the gateway session hot-path optimizations:
 * <ul>
 *   <li>Single {@link ObjectHandleRegistry} lookup for handle receivers in {@code handleInvoke},
 *       {@code handleOverload}, and {@code handleTransactionBatch}.</li>
 *   <li>Lazy wire callback ID scanning: non-callback calls skip scanning nested argument graphs,
 *       tracked {@link AutoCloseable} results (direct, {@link Optional}, {@link List}, and
 *       {@link EventBus#subscribe}) lazily extract and bind callbacks once, and failing calls
 *       lazily extract and release callbacks.</li>
 *   <li>{@code withCapabilityScope} fast-path short-circuiting on double-{@code null} and
 *       same-scope nesting, plus single-scope fusion on same-thread invokes.</li>
 * </ul>
 */
final class PythonSdkGatewaySessionHotPathTest {

    private static final String OWNER_ID = "exec:gateway-hot-path";

    @Test
    void handleInvokeHandleOverloadAndRecordedBatchResolveHandleReceiverInSingleLookup() throws Exception {
        final AtomicInteger lookups = new AtomicInteger();
        final StubDispatcher dispatcher = new StubDispatcher();
        final int readId = dispatcher.registerMethod(EventBus.class.getName(), "readValue", (target, args) -> 42);
        final int batchId = dispatcher.registerMethod(EventBus.class.getName(), "batchOp", (target, args) -> "ok");

        final Harness harness = new Harness(lookups, dispatcher);
        try {
            final long busHandle = harness.handleFor(harness.bus);

            // 1. handleInvoke: single handle lookup
            lookups.set(0);
            assertEquals(42, harness.session.handleInvoke(readId, busHandle, List.of()));
            assertEquals(1, lookups.get(), "handleInvoke must resolve handle target and scope in one lookup");

            // 2. handleOverload: single handle lookup
            lookups.set(0);
            assertEquals(
                    42, harness.session.handleOverload(EventBus.class.getName(), "readValue", busHandle, List.of()));
            assertEquals(1, lookups.get(), "handleOverload must resolve handle target and scope in one lookup");

            // 3. handleTransactionBatch (executeRecordedBatch): single handle lookup per handle receiver op
            lookups.set(0);
            final List<Map<String, Object>> ops = List.of(
                    Map.of("kind", "id", "m", batchId, "h", busHandle, "a", List.of()),
                    Map.of("kind", "id", "m", batchId, "h", Map.of("$h", busHandle), "a", List.of()));
            harness.session.handleTransactionBatch("hot-path-batch", ops);
            assertEquals(
                    2,
                    lookups.get(),
                    "executeRecordedBatch must perform exactly one handle lookup per handle-based operation");
        } finally {
            harness.close();
        }
    }

    @Test
    void nonCallbackCallsSkipArgumentGraphScanningForPrimitiveAndContainerResults() throws Exception {
        final StubDispatcher dispatcher = new StubDispatcher();
        final int scalarMethod = dispatcher.registerMethod(EventBus.class.getName(), "writeVertices", (t, a) -> 7);
        final int listMethod =
                dispatcher.registerMethod(EventBus.class.getName(), "readVertices", (t, a) -> List.of(1.0, 2.0, 3.0));
        final int mapMethod =
                dispatcher.registerMethod(EventBus.class.getName(), "readParams", (t, a) -> Map.of("ParamAngleX", 0.5));

        final Harness harness = new Harness(new AtomicInteger(), dispatcher);
        try {
            final long busHandle = harness.handleFor(harness.bus);
            final AtomicInteger scans = new AtomicInteger();
            final CountingMap nestedArg =
                    new CountingMap(Map.of("vertices", List.of(1.0, 2.0), "meta", Map.of("layer", "base")), scans);

            assertEquals(7, harness.session.handleInvoke(scalarMethod, busHandle, List.of(nestedArg)));
            assertEquals(0, scans.get(), "scalar return must not scan argument graph for callback IDs");

            assertEquals(
                    List.of(1.0, 2.0, 3.0), harness.session.handleInvoke(listMethod, busHandle, List.of(nestedArg)));
            assertEquals(0, scans.get(), "container return without tracked AutoCloseable must not scan argument graph");

            assertEquals(
                    Map.of("ParamAngleX", 0.5), harness.session.handleInvoke(mapMethod, busHandle, List.of(nestedArg)));
            assertEquals(0, scans.get(), "map return without tracked AutoCloseable must not scan argument graph");

            assertEquals(
                    7,
                    harness.session.handleOverload(
                            EventBus.class.getName(), "writeVertices", busHandle, List.of(nestedArg)));
            assertEquals(0, scans.get(), "handleOverload non-callback call must not scan argument graph");
        } finally {
            harness.close();
        }
    }

    @Test
    void trackedCloseableReturnsLazilyExtractAndBindCallbacksOnceAcrossDirectOptionalListAndEventBus()
            throws Exception {
        final StubDispatcher dispatcher = new StubDispatcher();
        final int directMethod = dispatcher.registerMethod(
                EventBus.class.getName(), "registerDirect", (t, a) -> (Registration) () -> {});
        final int optionalMethod = dispatcher.registerMethod(
                EventBus.class.getName(), "registerOptional", (t, a) -> Optional.of((Registration) () -> {}));
        final int listMethod = dispatcher.registerMethod(
                EventBus.class.getName(),
                "registerPair",
                (t, a) -> List.of((Registration) () -> {}, (Registration) () -> {}));

        final Harness harness = new Harness(new AtomicInteger(), dispatcher);
        try {
            final long busHandle = harness.handleFor(harness.bus);

            // Direct Registration return
            final long directHandle = harness.handleOf(
                    harness.session.handleInvoke(directMethod, busHandle, List.of(Map.of("$cb", 601))));
            harness.session.handleOverload(Registration.class.getName(), "close", directHandle, List.of());
            assertEquals(List.of(List.of(601)), harness.releasedCallbacks);

            // Optional<Registration> return
            final long optHandle = harness.handleOf(
                    harness.session.handleInvoke(optionalMethod, busHandle, List.of(Map.of("$cb", 602))));
            harness.session.handleOverload(Registration.class.getName(), "close", optHandle, List.of());
            assertEquals(List.of(List.of(601), List.of(602)), harness.releasedCallbacks);

            // List<Registration> return must scan the argument map only once across both elements
            final AtomicInteger scans = new AtomicInteger();
            final CountingMap cbMap = new CountingMap(Map.of("$cb", 603), scans);
            final Object listWire = harness.session.handleInvoke(listMethod, busHandle, List.of(cbMap));
            assertEquals(1, scans.get(), "multiple tracked closeables in one return must scan args only once");
            assertTrue(listWire instanceof List<?>);
            final List<?> wireHandles = (List<?>) listWire;
            assertEquals(2, wireHandles.size());
            harness.session.handleOverload(
                    Registration.class.getName(), "close", harness.handleOf(wireHandles.get(0)), List.of());
            assertEquals(List.of(List.of(601), List.of(602), List.of(603)), harness.releasedCallbacks);

            // EventBus.subscribe via handleOverload binds and releases callback on close
            final long subHandle = harness.handleOf(harness.session.handleOverload(
                    EventBus.class.getName(),
                    "subscribe",
                    busHandle,
                    List.of(Map.of("$cls", TestEvent.class.getName()), Map.of("v", "NORMAL"), Map.of("$cb", 604))));
            harness.session.handleOverload(Registration.class.getName(), "close", subHandle, List.of());
            assertEquals(List.of(List.of(601), List.of(602), List.of(603), List.of(604)), harness.releasedCallbacks);
        } finally {
            harness.close();
        }
    }

    @Test
    void failedInvokeAndOverloadCallsLazilyExtractAndReleaseCallbacks() throws Exception {
        final StubDispatcher dispatcher = new StubDispatcher();
        final int failingMethod = dispatcher.registerMethod(EventBus.class.getName(), "boom", (t, a) -> {
            throw new IllegalStateException("synthetic failure");
        });

        final Harness harness = new Harness(new AtomicInteger(), dispatcher);
        try {
            final long busHandle = harness.handleFor(harness.bus);

            assertThrows(
                    IllegalStateException.class,
                    () -> harness.session.handleInvoke(
                            failingMethod,
                            busHandle,
                            List.of(Map.of("$cb", 701), Map.of("$cbm", Map.of("a", 702, "b", 703)))));
            assertEquals(1, harness.releasedCallbacks.size());
            assertEquals(Set.of(701, 702, 703), Set.copyOf(harness.releasedCallbacks.get(0)));

            // Failing handleOverload that delegates to invokeWithResolvedReceiver must release callbacks once
            assertThrows(
                    IllegalStateException.class,
                    () -> harness.session.handleOverload(
                            EventBus.class.getName(), "boom", busHandle, List.of(Map.of("$cb", 704))));
            assertEquals(2, harness.releasedCallbacks.size());
            assertEquals(List.of(704), harness.releasedCallbacks.get(1));
        } finally {
            harness.close();
        }
    }

    @Test
    void withCapabilityScopeShortCircuitsDoubleNullAndSameScopeAndRestoresNestedScopes() throws Exception {
        final Harness harness = new Harness(new AtomicInteger(), new StubDispatcher());
        try {
            final AtomicInteger mutations = new AtomicInteger();
            harness.session.setCapabilityScopeMutationObserverForTest(mutations::incrementAndGet);

            // Double-null fast path: zero ThreadLocal mutations
            assertNull(harness.session.currentCapabilityScopeForTest());
            final String nullResult = harness.session.withCapabilityScope(null, () -> {
                assertNull(harness.session.currentCapabilityScopeForTest());
                return "ok";
            });
            assertEquals("ok", nullResult);
            assertEquals(0, mutations.get(), "double-null withCapabilityScope must not mutate ThreadLocal");

            final HandleCapabilityScope scopeA =
                    HandleCapabilityScope.full(Set.of(PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE), Set.of());
            final HandleCapabilityScope scopeB =
                    HandleCapabilityScope.readOnly(Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ), Set.of());

            // Same-scope nesting: outer mutates twice (set + remove), inner mutates zero times
            harness.session.withCapabilityScope(scopeA, () -> {
                assertSame(scopeA, harness.session.currentCapabilityScopeForTest());
                assertEquals(1, mutations.get());
                harness.session.withCapabilityScope(scopeA, () -> {
                    assertSame(scopeA, harness.session.currentCapabilityScopeForTest());
                    assertEquals(1, mutations.get(), "same-scope nested call must short-circuit");
                    return null;
                });
                assertSame(scopeA, harness.session.currentCapabilityScopeForTest());
                assertEquals(1, mutations.get());
                return null;
            });
            assertNull(harness.session.currentCapabilityScopeForTest());
            assertEquals(2, mutations.get());

            // Nested non-null switching and restoration on exception
            mutations.set(0);
            harness.session.withCapabilityScope(scopeA, () -> {
                assertSame(scopeA, harness.session.currentCapabilityScopeForTest());
                assertThrows(
                        IllegalStateException.class,
                        () -> harness.session.withCapabilityScope(scopeB, () -> {
                            assertSame(scopeB, harness.session.currentCapabilityScopeForTest());
                            harness.session.withCapabilityScope(null, () -> {
                                assertNull(harness.session.currentCapabilityScopeForTest());
                                return null;
                            });
                            assertSame(scopeB, harness.session.currentCapabilityScopeForTest());
                            throw new IllegalStateException("unwind");
                        }));
                assertSame(scopeA, harness.session.currentCapabilityScopeForTest());
                return null;
            });
            assertNull(harness.session.currentCapabilityScopeForTest());
            assertEquals(6, mutations.get());
        } finally {
            harness.close();
        }
    }

    @Test
    void sameThreadInvokeFusesCapabilityScopeAcrossInvokeAndToWire() throws Exception {
        final StubDispatcher dispatcher = new StubDispatcher();
        final Harness harness = new Harness(new AtomicInteger(), dispatcher);
        try {
            final HandleCapabilityScope scope =
                    HandleCapabilityScope.full(Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ), Set.of());
            final java.util.concurrent.atomic.AtomicReference<HandleCapabilityScope> observedInInvoke =
                    new java.util.concurrent.atomic.AtomicReference<>();
            final int methodId = dispatcher.registerMethod(Part.class.getName(), "id", (target, args) -> {
                observedInInvoke.set(harness.session.currentCapabilityScopeForTest());
                return "part-1";
            });
            final Part part = (Part) java.lang.reflect.Proxy.newProxyInstance(
                    Part.class.getClassLoader(), new Class<?>[] {Part.class}, (proxy, method, args) -> null);
            final long handleId = harness.handles.register(OWNER_ID, part, Part.class.getName(), scope);

            final AtomicInteger mutations = new AtomicInteger();
            harness.session.setCapabilityScopeMutationObserverForTest(mutations::incrementAndGet);

            assertEquals("part-1", harness.session.handleInvoke(methodId, handleId, List.of()));
            assertNotNull(observedInInvoke.get(), "callScope must be active during dispatcher.invoke");
            assertEquals(
                    2,
                    mutations.get(),
                    "same-thread invoke must enter and exit withCapabilityScope once across invoke and toWire");
            assertNull(harness.session.currentCapabilityScopeForTest());
        } finally {
            harness.close();
        }
    }

    @Test
    void callbackFreeFastPathHandlesScalarsHandlesEnumsAndSmallScalarListsWhilePreservingCallbackRelease()
            throws Exception {
        final StubDispatcher dispatcher = new StubDispatcher();
        final int readPropId = dispatcher.registerMethod(EventBus.class.getName(), "readProp", (t, a) -> a.length);
        final int txOneShotId = dispatcher.registerMethod(
                AuthoringTransactionService.class.getName(), "execute", (t, a) -> "committed");
        final int failId = dispatcher.registerMethod(EventBus.class.getName(), "failCall", (t, a) -> {
            throw new IllegalArgumentException("bad arg");
        });

        final Harness harness = new Harness(new AtomicInteger(), dispatcher);
        try {
            final long busHandle = harness.handleFor(harness.bus);
            final Map<String, Object> handleArg = new LinkedHashMap<>();
            handleArg.put("$h", busHandle);
            final Map<String, Object> enumArg = new LinkedHashMap<>();
            enumArg.put("$e", "dev.turboism.sdk.event.EventPriority");
            enumArg.put("v", "NORMAL");

            // Callback-free calls with scalars, handle maps, enum maps, and small scalar lists
            final PythonSdkGatewaySession.InvokeResponse scalarResp = harness.session.handleInvokeWithMetadata(
                    readPropId,
                    busHandle,
                    List.of("ParamAngleX", 0.5d, true, handleArg, enumArg, List.of(1L, 2L, "three")));
            assertEquals(6, scalarResp.wireValue());
            assertTrue(scalarResp.releasedCallbackIds().isEmpty());

            // Failing callback-free call emits no callback releases
            assertThrows(
                    IllegalArgumentException.class,
                    () -> harness.session.handleInvokeWithMetadata(failId, busHandle, List.of("ParamAngleX", 1L)));
            assertTrue(harness.releasedCallbacks.isEmpty());

            // Call-scoped synchronous method with callback tag returns inline relCbs
            final Map<String, Object> cbArg = new LinkedHashMap<>();
            cbArg.put("$cb", 901);
            final PythonSdkGatewaySession.InvokeResponse oneShotResp =
                    harness.session.handleInvokeWithMetadata(txOneShotId, busHandle, List.of(cbArg));
            assertEquals("committed", oneShotResp.wireValue());
            assertEquals(List.of(901), oneShotResp.releasedCallbackIds());
        } finally {
            harness.close();
        }
    }

    record TestEvent(String name) implements EventBus.TurboismEvent {}

    /** Map wrapper that counts accesses performed by callback ID scanning. */
    private static final class CountingMap extends AbstractMap<Object, Object> {
        private final Map<Object, Object> delegate;
        private final AtomicInteger accessCount;

        private CountingMap(final Map<Object, Object> delegate, final AtomicInteger accessCount) {
            this.delegate = delegate;
            this.accessCount = accessCount;
        }

        @Override
        public Object get(final Object key) {
            if ("$cb".equals(key) || "$cbm".equals(key)) {
                accessCount.incrementAndGet();
            }
            return delegate.get(key);
        }

        @Override
        public Collection<Object> values() {
            accessCount.incrementAndGet();
            return delegate.values();
        }

        @Override
        public Set<Entry<Object, Object>> entrySet() {
            return delegate.entrySet();
        }
    }

    private static final class Harness {
        private final DisposableScope scope = new DisposableScope();
        private final ObjectHandleRegistry handles;
        private final RecordingEventBus bus = new RecordingEventBus();
        private final List<List<Integer>> releasedCallbacks = new CopyOnWriteArrayList<>();
        private final PythonSdkGatewaySession session;

        private Harness(final AtomicInteger handleLookups, final StubDispatcher dispatcher) {
            this.handles = new ObjectHandleRegistry(handleLookups::incrementAndGet);
            this.handles.openBucket(OWNER_ID, scope);
            final AuthoringTransactionService txService = new AuthoringTransactionService() {
                @Override
                public <T> AuthoringTransactionResult<T> execute(
                        final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                    try {
                        final T value = work.run();
                        final HistorySnapshot snap = new HistorySnapshot(
                                HistorySnapshot.Availability.AVAILABLE, 0L, 0L, 0, List.of(), false, false);
                        final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                                "tx-1", options.label(), snap, snap, Optional.of("entry-1"));
                        return AuthoringTransactionResult.committed(value, receipt);
                    } catch (Exception failure) {
                        throw new IllegalStateException(failure);
                    }
                }
            };
            final FakePluginContext context = FakePluginContext.builder()
                    .eventBus(bus)
                    .service(AuthoringTransactionService.class, txService)
                    .permissions(List.of(
                            permission(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                            permission(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            permission(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            permission(PermissionIds.TURBOISM_UI_PANEL_CONTRIBUTE)))
                    .build();
            final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

                @Override
                public void sendReleaseCallbacks(final List<Integer> callbackIds) {
                    releasedCallbacks.add(List.copyOf(callbackIds));
                }
            };
            this.session = new PythonSdkGatewaySession(
                    OWNER_ID, context, null, handles, dispatcher, null, sender, Duration.ofSeconds(5));
        }

        private long handleFor(final Object value) throws Exception {
            return handleOf(session.toWire(value));
        }

        private long handleOf(final Object wireEnvelope) {
            return ((Number) ((Map<?, ?>) wireEnvelope).get("$h")).longValue();
        }

        private void close() throws Exception {
            session.close();
            scope.close();
        }
    }

    private static PluginPermission permission(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "test";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }

    @FunctionalInterface
    private interface MethodHandler {
        Object invoke(Object target, Object[] wireArgs) throws Exception;
    }

    private static final class StubDispatcher implements SdkDispatchTable {
        private final Map<Integer, MethodSpec> methods = new LinkedHashMap<>();
        private int nextMethodId = 1;

        private int registerMethod(final String owner, final String member, final MethodHandler handler) {
            final int id = nextMethodId++;
            methods.put(id, new MethodSpec(owner, member, handler));
            return id;
        }

        @Override
        public Object invoke(
                final int methodId, final Object target, final Object[] wireArgs, final SdkValueBridge bridge)
                throws Exception {
            final MethodSpec spec = methods.get(methodId);
            if (spec == null) {
                throw new IllegalArgumentException("Unknown methodId: " + methodId);
            }
            return spec.handler.invoke(target, wireArgs);
        }

        @Override
        public int resolveMethodId(
                final String ownerBinaryName,
                final String memberName,
                final Object[] wireArgs,
                final SdkValueBridge bridge) {
            for (Map.Entry<Integer, MethodSpec> entry : methods.entrySet()) {
                if (entry.getValue().owner.equals(ownerBinaryName)
                        && entry.getValue().member.equals(memberName)) {
                    return entry.getKey();
                }
            }
            return -1;
        }

        @Override
        public Object tryEncodeRecord(final Object recordValue, final SdkValueBridge bridge) {
            return null;
        }

        @Override
        public Object decodeValueType(
                final String binaryTypeName, final Object wirePayload, final SdkValueBridge bridge) {
            return wirePayload;
        }

        @Override
        public Class<?> resolveSdkClass(final String binaryName) {
            try {
                return Class.forName(binaryName);
            } catch (ClassNotFoundException missing) {
                throw new IllegalArgumentException("Unknown SDK class: " + binaryName, missing);
            }
        }

        @Override
        public boolean requiresUiThread(final int methodId) {
            return false;
        }

        @Override
        public boolean isReadOnly(final int methodId) {
            return true;
        }

        @Override
        public String ownerBinaryName(final int methodId) {
            final MethodSpec spec = methods.get(methodId);
            return spec != null ? spec.owner : "";
        }

        @Override
        public String memberName(final int methodId) {
            final MethodSpec spec = methods.get(methodId);
            return spec != null ? spec.member : "";
        }

        private record MethodSpec(String owner, String member, MethodHandler handler) {}
    }
}
