package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.script.RuntimeScriptService;
import dev.turboism.script.gateway.GeneratedSdkDispatcher;
import dev.turboism.script.gateway.ObjectHandleRegistry;
import dev.turboism.script.gateway.PythonSdkGatewaySession;
import dev.turboism.script.gateway.SdkDispatchTable;
import dev.turboism.script.gateway.SdkValueBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.script.ScriptId;
import dev.turboism.sdk.script.ScriptRunRequest;
import dev.turboism.sdk.script.ScriptRunResult;
import dev.turboism.sdk.script.ScriptRunStatus;
import dev.turboism.test.plugin.FakePluginContext;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PythonProtocolNegotiationAndRemapTest {

    @TempDir
    Path home;

    @Test
    void negotiateProtocolVersionSupportsOverlappingRangesAndRejectsDisjointRanges() throws Exception {
        // Overlapping ranges pick highest mutually supported version
        assertEquals(2, PythonHostManager.negotiateProtocolVersion(Map.of("v", 2)));
        assertEquals(2, PythonHostManager.negotiateProtocolVersion(Map.of("v", 2, "minV", 1, "maxV", 2)));
        assertEquals(3, PythonHostManager.negotiateProtocolVersion(Map.of("v", 2, "minV", 2, "maxV", 3)));
        assertEquals(3, PythonHostManager.negotiateProtocolVersion(Map.of("v", 3, "minV", 3, "maxV", 5)));
        assertEquals(3, PythonHostManager.negotiateProtocolVersion(Map.of("minV", 1, "maxV", 10)));

        // Disjoint and malformed ranges fail with a descriptive error
        for (Map<String, Object> bad : List.<Map<String, Object>>of(
                Map.of("v", 1),
                Map.of("v", 4),
                Map.of("minV", 1, "maxV", 1),
                Map.of("minV", 4, "maxV", 5),
                Map.of("minV", 3, "maxV", 2),
                Map.of("minV", 2),
                Map.of("maxV", 3),
                Map.of())) {
            final IOException err =
                    assertThrows(IOException.class, () -> PythonHostManager.negotiateProtocolVersion(bad));
            assertTrue(
                    err.getMessage().contains("Incompatible Python bridge protocol version"),
                    "Unexpected message for " + bad + ": " + err.getMessage());
        }
    }

    @Test
    void validateHelloHandshakeDetectsTableHashMatchMismatchAndLegacyV2() throws Exception {
        final PythonWorkerSandbox.PreparedLaunch launch =
                new PythonWorkerSandbox.PreparedLaunch(List.of("python3"), Map.of(), "audit-hook-only", false);
        final String hostHash = GeneratedSdkDispatcher.TABLE_HASH;
        assertFalse(hostHash.isEmpty());

        // Matched v3 worker skips SYNC_TABLE
        final PythonHostManager.HelloHandshakeResult matched = PythonHostManager.validateHelloHandshake(
                Map.of("t", "HELLO", "tok", "tok", "v", 2, "minV", 2, "maxV", 3, "tableHash", hostHash),
                "tok",
                launch,
                false,
                ignored -> {},
                null,
                hostHash);
        assertEquals(3, matched.negotiatedProtocolVersion());
        assertFalse(matched.tableSyncRequired());

        // Mismatched v3 worker requires SYNC_TABLE
        final PythonHostManager.HelloHandshakeResult skewed = PythonHostManager.validateHelloHandshake(
                Map.of("t", "HELLO", "tok", "tok", "v", 2, "minV", 2, "maxV", 3, "tableHash", "0".repeat(64)),
                "tok",
                launch,
                false,
                ignored -> {},
                null,
                hostHash);
        assertEquals(3, skewed.negotiatedProtocolVersion());
        assertTrue(skewed.tableSyncRequired());

        // Legacy v2 worker (no minV/maxV) negotiates v2 and does not trigger HELLO_ACK/SYNC_TABLE
        final PythonHostManager.HelloHandshakeResult legacy = PythonHostManager.validateHelloHandshake(
                Map.of("t", "HELLO", "tok", "tok", "v", 2), "tok", launch, false, ignored -> {}, null, hostHash);
        assertEquals(2, legacy.negotiatedProtocolVersion());
        assertFalse(legacy.tableSyncRequired());
    }

    @Test
    void buildHelloAckFrameAdvertisesSubscribeDescriptorCapability() {
        final PythonHostManager.HelloHandshakeResult handshake =
                new PythonHostManager.HelloHandshakeResult(true, "audit-hook-only", 3, false);
        final Map<String, Object> helloAck = PythonHostManager.buildHelloAckFrame(handshake);
        assertEquals("HELLO_ACK", helloAck.get("t"));
        assertEquals(3, helloAck.get("v"));
        assertEquals(Boolean.FALSE, helloAck.get("syncRequired"));
        assertTrue(helloAck.get("capabilities") instanceof List<?>);
        final List<?> caps = (List<?>) helloAck.get("capabilities");
        assertTrue(caps.contains(PythonHostManager.CAPABILITY_EVENT_BUS_SUBSCRIBE_DESCRIPTOR));
    }

    @Test
    void buildMethodIdRemapResolvesPresentKeysAndMarksAbsentKeysUnmapped() throws Exception {
        final int knownHostId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(
                "dev.turboism.sdk.cubism.id.ParameterId#<init>:(Ljava/lang/String;)V:M");
        assertTrue(knownHostId >= 0, "Expected ParameterId constructor to resolve in GeneratedSdkDispatcher");

        final PythonHostManager.MethodIdRemap remap = PythonHostManager.buildMethodIdRemap(
                Map.of(
                        "t",
                        "SYNC_TABLE",
                        "keys",
                        List.of(
                                "dev.turboism.sdk.cubism.id.ParameterId#<init>:(Ljava/lang/String;)V:M",
                                "dev.turboism.sdk.RemovedType#goneMethod:()V:M")),
                GeneratedSdkDispatcher.INSTANCE);
        assertArrayEquals(new int[] {knownHostId, -1}, remap.hostMethodIds());
        assertArrayEquals(
                new String[] {
                    "dev.turboism.sdk.cubism.id.ParameterId#<init>:(Ljava/lang/String;)V:M",
                    "dev.turboism.sdk.RemovedType#goneMethod:()V:M"
                },
                remap.workerMemberKeys());

        assertThrows(
                IOException.class,
                () -> PythonHostManager.buildMethodIdRemap(
                        Map.of("t", "WRONG", "keys", List.of()), GeneratedSdkDispatcher.INSTANCE));
        assertThrows(
                IOException.class,
                () -> PythonHostManager.buildMethodIdRemap(Map.of("t", "SYNC_TABLE"), GeneratedSdkDispatcher.INSTANCE));
    }

    @Test
    void gatewaySessionTranslatesRemappedIdsAndRejectsUnmappedSlotsWithMemberSignature() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        handles.openBucket("owner-remap", scope);
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .permissions(List.of())
                .build();

        final String paramCtorKey = "dev.turboism.sdk.cubism.id.ParameterId#<init>:(Ljava/lang/String;)V:M";
        final int realHostId = GeneratedSdkDispatcher.INSTANCE.resolveMethodIdByKey(paramCtorKey);
        assertTrue(realHostId >= 0);

        // Matched session: null remap table
        final PythonSdkGatewaySession matchedSession = new PythonSdkGatewaySession(
                "owner-remap",
                context,
                Set.of(),
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                null,
                (cb, ctx, args) -> {},
                Duration.ofSeconds(3));
        assertFalse(matchedSession.hasMethodIdRemap());

        // Remapped session: worker ID 0 -> realHostId, worker ID 1 -> -1 (removed)
        final String removedKey = "dev.turboism.sdk.RemovedType#deletedOp:()V:M";
        final PythonSdkGatewaySession remappedSession = new PythonSdkGatewaySession(
                "owner-remap",
                context,
                Set.of(),
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                null,
                (cb, ctx, args) -> {},
                Duration.ofSeconds(3),
                PythonSdkGatewaySession.DEFAULT_CALLBACK_TIMEOUT,
                new int[] {realHostId, -1},
                new String[] {paramCtorKey, removedKey});
        assertTrue(remappedSession.hasMethodIdRemap());

        try {
            // Worker slot 0 remaps to ParameterId constructor
            final Object result = remappedSession.handleInvoke(0, null, List.of("ParamAngleX"));
            assertTrue(result instanceof Map<?, ?> m && "dev.turboism.sdk.cubism.id.ParameterId".equals(m.get("$r")));

            // Worker slot 1 is unmapped (-1) -> explicit error naming the missing signature
            final IllegalArgumentException missingErr = assertThrows(
                    IllegalArgumentException.class, () -> remappedSession.handleInvoke(1, null, List.of()));
            assertTrue(missingErr.getMessage().contains(removedKey), missingErr.getMessage());

            // Out-of-bounds slot also fails clearly
            assertThrows(IllegalArgumentException.class, () -> remappedSession.handleInvoke(99, null, List.of()));

            // OVL overload dispatch must NOT double-translate host method IDs
            final Object ovlResult = remappedSession.handleOverload(
                    "dev.turboism.sdk.cubism.id.ParameterId", "<init>", null, List.of("ParamAngleY"));
            assertTrue(
                    ovlResult instanceof Map<?, ?> m && "dev.turboism.sdk.cubism.id.ParameterId".equals(m.get("$r")));
        } finally {
            scope.close();
        }
    }

    @Test
    void matchedWorkerSkipsSyncTableAndRunsWithNullRemapTable() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .permissions(List.of())
                .build();
        writeScript("matched-worker", "proto.matched", List.of(), """
                from turboism.permission import PermissionIds

                known = PermissionIds.KNOWN_IDS
                assert "turboism.cubism.model.read" in known
                print(f"MATCHED_OK:{len(known)}")
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service = new RuntimeScriptService(home, context, scope, host, ignored -> {});
            final ScriptRunResult result = service.run(new ScriptRunRequest(new ScriptId("proto.matched"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(20, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    result.status(),
                    () -> "Matched script failed: " + result.failure() + " / " + result.output());
            assertTrue(result.output().contains("MATCHED_OK:"), result.output());
            assertFalse(host.activeWorkerHasMethodIdRemap(), "Matched worker must run with null remap table");
        } finally {
            scope.close();
        }
    }

    @Test
    void matchedWorkerReceivesHostCapabilitiesFromHelloAck() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .permissions(List.of())
                .build();
        writeScript("cap-worker", "proto.capabilities", List.of(), """
                from turboism._runtime import _current_connection

                conn = _current_connection()
                assert conn.has_capability("event_bus.subscribe_descriptor")
                assert not conn.has_capability("nonexistent.capability")
                print("CAPS_OK")
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service = new RuntimeScriptService(home, context, scope, host, ignored -> {});
            final ScriptRunResult result = service.run(
                            new ScriptRunRequest(new ScriptId("proto.capabilities"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(20, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    result.status(),
                    () -> "Capability script failed: " + result.failure() + " / " + result.output());
            assertTrue(result.output().contains("CAPS_OK"), result.output());
        } finally {
            scope.close();
        }
    }

    @Test
    void simulatedAdditiveSdkBuildRemapsMethodsStaticFieldsAndTransactionsEndToEnd() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final MutableParameter paramAngleX = new MutableParameter("ParamAngleX", "Angle X", 4.0f, -30.0f, 30.0f, 0.0f);
        final FakeModel fakeModel = new FakeModel(List.of(paramAngleX));
        final CountingTransactionService txService = new CountingTransactionService();
        final List<String> permissions = List.of(
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                PermissionIds.TURBOISM_CUBISM_PARAMETER_READ);

        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .cubism(new FakeFacade(fakeModel, txService))
                .disposableScope(scope)
                .service(AuthoringTransactionService.class, txService)
                .permissions(permissions.stream()
                        .map(PythonProtocolNegotiationAndRemapTest::perm)
                        .toList())
                .build();

        writeScript("skewed-wheel", "proto.skewed_additive", permissions, """
                from turboism import active_context, authoring_transaction
                from turboism.cubism.id import ParameterId
                from turboism.permission import PermissionIds

                # Static field getter (non-constant static final field)
                known = PermissionIds.KNOWN_IDS
                assert "turboism.cubism.model.read" in known

                # Regular instance methods + constructor + authoring_transaction TXB batch
                with authoring_transaction("Remapped Batch Update") as tx:
                    model = active_context().cubism().model().active()
                    param = model.parameters().find(ParameterId("ParamAngleX"))
                    assert param is not None
                    param.set_value(21.5)
                assert tx.result is not None and tx.result.outcome == "COMMITTED"
                print(f"SKEWED_OK:{param.get_value():.1f}:{len(known)}")
                """);

        // Shift every method ID by +1 to simulate an alphabetically earlier Java SDK method being added at slot 0
        final SdkDispatchTable shiftedDispatcher =
                new ShiftedSdkDispatchTable(GeneratedSdkDispatcher.INSTANCE, 1, null);
        try (PythonHostManager host = new PythonHostManager(config, shiftedDispatcher, ignored -> {})) {
            final RuntimeScriptService service = new RuntimeScriptService(home, context, scope, host, ignored -> {});
            final ScriptRunResult result = service.run(
                            new ScriptRunRequest(new ScriptId("proto.skewed_additive"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(20, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    result.status(),
                    () -> "Skewed additive script failed: " + result.failure() + " / " + result.output());
            assertTrue(result.output().contains("SKEWED_OK:21.5:"), result.output());
            assertEquals(21.5f, paramAngleX.getValue(), 1e-4f);
            assertEquals(1, txService.commitCount.get());
            assertTrue(host.activeWorkerHasMethodIdRemap(), "Skewed worker must activate remap table");
        } finally {
            scope.close();
        }
    }

    @Test
    void removedMemberOnStaleWheelFailsWithExplicitMissingMemberDiagnostic() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .permissions(List.of())
                .build();
        final String removedKey = "dev.turboism.sdk.permission.PermissionIds#KNOWN_IDS:Ljava/util/Set;:F";

        writeScript("removed-member", "proto.removed_member", List.of(), """
                from turboism._runtime import SdkException
                from turboism.permission import PermissionIds

                try:
                    _ = PermissionIds.KNOWN_IDS
                    raise AssertionError("Expected missing member error")
                except SdkException as err:
                    print(f"MISSING_ERR:{err}")
                """);

        final SdkDispatchTable removedDispatcher =
                new ShiftedSdkDispatchTable(GeneratedSdkDispatcher.INSTANCE, 1, removedKey);
        try (PythonHostManager host = new PythonHostManager(config, removedDispatcher, ignored -> {})) {
            final RuntimeScriptService service = new RuntimeScriptService(home, context, scope, host, ignored -> {});
            final ScriptRunResult result = service.run(
                            new ScriptRunRequest(new ScriptId("proto.removed_member"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(20, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    result.status(),
                    () -> "Removed member script failed: " + result.failure() + " / " + result.output());
            assertTrue(result.output().contains("MISSING_ERR:"), result.output());
            assertTrue(
                    result.output().contains(removedKey),
                    "Expected error to name removed member signature '" + removedKey + "', got: " + result.output());
        } finally {
            scope.close();
        }
    }

    private void writeScript(
            final String dirName, final String scriptId, final List<String> permissions, final String pythonCode)
            throws Exception {
        final Path dir = home.resolve("scripts").resolve(dirName);
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("main.py"), pythonCode.stripIndent());
        final String permsJson = permissions.isEmpty() ? "" : "\"" + String.join("\", \"", permissions) + "\"";
        Files.writeString(dir.resolve("script.json"), """
                {
                  "schemaVersion": 2,
                  "id": "%s",
                  "name": "%s",
                  "version": "1.0.0",
                  "language": "py",
                  "entry": "main.py",
                  "permissions": [%s]
                }
                """.formatted(scriptId, scriptId, permsJson));
    }

    private static PluginPermission perm(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "global";
            }

            @Override
            public String reason() {
                return "test";
            }
        };
    }

    /**
     * Simulates an additive Java SDK build where {@code shift} new alphabetically earlier members
     * occupy slots {@code [0, shift)}, shifting all pre-existing host method IDs by {@code +shift}.
     */
    private static final class ShiftedSdkDispatchTable implements SdkDispatchTable {
        private final SdkDispatchTable delegate;
        private final int shift;
        private final String removedKey;

        private ShiftedSdkDispatchTable(final SdkDispatchTable delegate, final int shift, final String removedKey) {
            this.delegate = delegate;
            this.shift = shift;
            this.removedKey = removedKey;
        }

        @Override
        public Object invoke(
                final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge)
                throws Exception {
            if (methodId < shift) {
                throw new IllegalStateException("Synthetic additive slot " + methodId + " must not be misdispatched");
            }
            return delegate.invoke(methodId - shift, receiver, args, bridge);
        }

        @Override
        public boolean requiresUiThread(final int methodId) {
            return methodId >= shift && delegate.requiresUiThread(methodId - shift);
        }

        @Override
        public boolean isReadOnly(final int methodId) {
            return methodId >= shift && delegate.isReadOnly(methodId - shift);
        }

        @Override
        public String memberName(final int methodId) {
            return methodId < shift ? "syntheticAlpha" : delegate.memberName(methodId - shift);
        }

        @Override
        public int resolveMethodId(
                final String ownerBinaryName,
                final String memberName,
                final Object[] args,
                final SdkValueBridge bridge) {
            final int id = delegate.resolveMethodId(ownerBinaryName, memberName, args, bridge);
            return id < 0 ? -1 : id + shift;
        }

        @Override
        public Object tryEncodeRecord(final Object value, final SdkValueBridge bridge) throws Exception {
            return delegate.tryEncodeRecord(value, bridge);
        }

        @Override
        public Object decodeValueType(
                final String binaryTypeName, final Object wirePayload, final SdkValueBridge bridge) throws Exception {
            return delegate.decodeValueType(binaryTypeName, wirePayload, bridge);
        }

        @Override
        public Class<?> resolveSdkClass(final String binaryTypeName) {
            return delegate.resolveSdkClass(binaryTypeName);
        }

        @Override
        public String tableHash() {
            return "f".repeat(64);
        }

        @Override
        public int resolveMethodIdByKey(final String memberKey) {
            if (removedKey != null && removedKey.equals(memberKey)) {
                return -1;
            }
            final int id = delegate.resolveMethodIdByKey(memberKey);
            return id < 0 ? -1 : id + shift;
        }
    }

    private static final class CountingTransactionService implements AuthoringTransactionService {
        private final AtomicInteger commitCount = new AtomicInteger(0);

        @Override
        public <T> AuthoringTransactionResult<T> execute(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            try {
                final T value = work.run();
                commitCount.incrementAndGet();
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "tx-" + commitCount.get(),
                        options.label(),
                        HistorySnapshot.unavailable(),
                        HistorySnapshot.unavailable(),
                        Optional.of("hist-" + commitCount.get()));
                return AuthoringTransactionResult.committed(value, receipt);
            } catch (Exception failure) {
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "tx-failed",
                        options.label(),
                        HistorySnapshot.unavailable(),
                        HistorySnapshot.unavailable(),
                        Optional.empty());
                return AuthoringTransactionResult.rolledBack(receipt, "tx.rolled_back");
            }
        }
    }

    private static final class FakeFacade implements CubismFacade {
        private final CubismModel model;
        private final AuthoringTransactionService txService;

        private FakeFacade(final CubismModel model, final AuthoringTransactionService txService) {
            this.model = model;
            this.txService = txService;
        }

        @Override
        public boolean isHostPresent() {
            return true;
        }

        @Override
        public CubismRuntimeSnapshot runtime() {
            return new CubismRuntimeSnapshot(
                    Optional.empty(),
                    Optional.empty(),
                    Optional.empty(),
                    new SelectionSnapshot(List.of(), Optional.empty(), Optional.empty(), Optional.empty()),
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of());
        }

        @Override
        public Optional<ProjectSnapshot> activeProject() {
            return Optional.empty();
        }

        @Override
        public Optional<DocumentSnapshot> activeDocument() {
            return Optional.empty();
        }

        @Override
        public Optional<ModelSnapshot> activeModel() {
            return Optional.empty();
        }

        @Override
        public CubismModelAccess model() {
            return () -> model;
        }

        @Override
        public AuthoringTransactionService authoringTransactions() {
            return txService;
        }
    }

    private static final class FakeModel implements CubismModel {
        private final List<Parameter> parameters;

        private FakeModel(final List<Parameter> parameters) {
            this.parameters = parameters;
        }

        @Override
        public ModelId id() {
            return new ModelId("model-1");
        }

        @Override
        public Parameters parameters() {
            return new Parameters() {
                @Override
                public List<Parameter> all() {
                    return parameters;
                }

                @Override
                public Parameter find(final ParameterId id) {
                    return parameters.stream()
                            .filter(p -> p.id().equals(id))
                            .findFirst()
                            .orElseThrow(() -> new NoSuchElementException(id.value()));
                }
            };
        }

        @Override
        public Parts parts() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Drawables drawables() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Deformers deformers() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Glues glues() {
            throw new UnsupportedOperationException();
        }

        @Override
        public void update() {}
    }

    private static final class MutableParameter implements Parameter {
        private final ParameterId id;
        private final String displayName;
        private volatile float value;
        private final float min;
        private final float max;
        private final float defaultValue;

        private MutableParameter(
                final String id,
                final String name,
                final float value,
                final float min,
                final float max,
                final float defaultValue) {
            this.id = new ParameterId(id);
            this.displayName = name;
            this.value = value;
            this.min = min;
            this.max = max;
            this.defaultValue = defaultValue;
        }

        @Override
        public ParameterId id() {
            return id;
        }

        @Override
        public Optional<String> name() {
            return Optional.of(displayName);
        }

        @Override
        public ParameterType type() {
            return ParameterType.NORMAL;
        }

        @Override
        public float getMinimumValue() {
            return min;
        }

        @Override
        public float getMaximumValue() {
            return max;
        }

        @Override
        public float getDefaultValue() {
            return defaultValue;
        }

        @Override
        public float getValue() {
            return value;
        }

        @Override
        public void setValue(final float newValue) {
            this.value = newValue;
        }
    }
}
