package dev.turboism.script.gateway;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.edit.EditSession;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.mesh.MeshEditService;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.test.plugin.FakePluginContext;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

/**
 * Lightweight hot-path microbenchmark for {@link GatewayPermissionPolicy} and
 * {@link PythonSdkGatewaySession} overload / transaction-batch permission checks.
 */
final class GatewayPermissionPolicyBenchmarkTest {

    private static final String OWNER_ID = "exec:perm-bench";
    private static final int WARMUP_ITERATIONS = 5_000;
    private static final int MEASURE_ITERATIONS = 50_000;
    private static final int BATCH_SIZE = 100;
    private static final int BATCH_WARMUP = 50;
    private static final int BATCH_MEASURE = 500;

    @Test
    void measureHotPathPermissionCheckOverloadAndBatchThroughput() throws Exception {
        final Set<String> granted = Set.of(
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                PermissionIds.TURBOISM_CUBISM_EDIT);
        final CubismModel model = stubProxy(CubismModel.class);
        final MeshEditService meshEdit = stubProxy(MeshEditService.class);
        final EditSession editSession = stubProxy(EditSession.class);

        // 1. Direct GatewayPermissionPolicy.checkReceiverPermissions across Cubism, ServiceGate, and zero-arg terminal
        long sink = 0L;
        for (int i = 0; i < WARMUP_ITERATIONS; i++) {
            sink += runPolicyMix(model, meshEdit, editSession, granted);
        }
        final long policyStart = System.nanoTime();
        for (int i = 0; i < MEASURE_ITERATIONS; i++) {
            sink += runPolicyMix(model, meshEdit, editSession, granted);
        }
        final long policyElapsedNs = System.nanoTime() - policyStart;
        final long policyOps = (long) MEASURE_ITERATIONS * 3L;
        final double policyNsPerOp = (double) policyElapsedNs / policyOps;
        final double policyOpsPerSec = (policyOps * 1_000_000_000.0) / Math.max(1L, policyElapsedNs);

        // 2. PythonSdkGatewaySession.handleOverload hot path
        final DisposableScope scope = new DisposableScope();
        try {
            final AuthoringTransactionService txService = new ImmediateTransactionService();
            final PluginContext context = FakePluginContext.builder()
                    .disposableScope(scope)
                    .permissions(List.of(
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                            perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                            perm(PermissionIds.TURBOISM_CUBISM_EDIT)))
                    .service(MeshEditService.class, meshEdit)
                    .service(AuthoringTransactionService.class, txService)
                    .build();
            final BenchDispatchTable dispatcher = new BenchDispatchTable();
            final int modelReadId = dispatcher.register(CubismModel.class.getName(), "id", true);
            final int meshReadId = dispatcher.register(MeshEditService.class.getName(), "snapshot", true);
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket(OWNER_ID, scope);
            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    OWNER_ID,
                    context,
                    granted,
                    handles,
                    dispatcher,
                    null,
                    (cb, ctx, args) -> {},
                    Duration.ofSeconds(3));
            final long modelHandle = handles.register(OWNER_ID, model, CubismModel.class.getName());
            final long meshHandle = handles.register(OWNER_ID, meshEdit, MeshEditService.class.getName());

            for (int i = 0; i < WARMUP_ITERATIONS; i++) {
                final Object r1 = session.handleOverload(CubismModel.class.getName(), "id", modelHandle, List.of());
                final Object r2 =
                        session.handleOverload(MeshEditService.class.getName(), "snapshot", meshHandle, List.of());
                sink += r1.hashCode() + r2.hashCode();
            }
            final long overloadStart = System.nanoTime();
            for (int i = 0; i < MEASURE_ITERATIONS; i++) {
                final Object r1 = session.handleOverload(CubismModel.class.getName(), "id", modelHandle, List.of());
                final Object r2 =
                        session.handleOverload(MeshEditService.class.getName(), "snapshot", meshHandle, List.of());
                sink += r1.hashCode() + r2.hashCode();
            }
            final long overloadElapsedNs = System.nanoTime() - overloadStart;
            final long overloadOps = (long) MEASURE_ITERATIONS * 2L;
            final double overloadNsPerOp = (double) overloadElapsedNs / overloadOps;
            final double overloadOpsPerSec = (overloadOps * 1_000_000_000.0) / Math.max(1L, overloadElapsedNs);

            // 3. PythonSdkGatewaySession.handleTransactionBatch / executeRecordedBatch hot path
            final List<Map<String, Object>> batchOps = new ArrayList<>(BATCH_SIZE);
            for (int i = 0; i < BATCH_SIZE; i++) {
                if ((i & 1) == 0) {
                    batchOps.add(Map.of("kind", "id", "h", modelHandle, "m", modelReadId, "a", List.of()));
                } else {
                    batchOps.add(Map.of(
                            "kind",
                            "ov",
                            "h",
                            meshHandle,
                            "o",
                            MeshEditService.class.getName(),
                            "n",
                            "snapshot",
                            "a",
                            List.of()));
                }
            }
            assertEquals(
                    modelReadId, dispatcher.resolveMethodId(CubismModel.class.getName(), "id", new Object[0], null));
            assertEquals(
                    meshReadId,
                    dispatcher.resolveMethodId(MeshEditService.class.getName(), "snapshot", new Object[0], null));

            for (int i = 0; i < BATCH_WARMUP; i++) {
                final Object res = session.handleTransactionBatch("bench-warmup", batchOps);
                sink += res.hashCode();
            }
            final long batchStart = System.nanoTime();
            for (int i = 0; i < BATCH_MEASURE; i++) {
                final Object res = session.handleTransactionBatch("bench-measure", batchOps);
                sink += res.hashCode();
            }
            final long batchElapsedNs = System.nanoTime() - batchStart;
            final long totalBatchItemOps = (long) BATCH_MEASURE * BATCH_SIZE;
            final double batchNsPerOp = (double) batchElapsedNs / totalBatchItemOps;
            final double batchOpsPerSec = (totalBatchItemOps * 1_000_000_000.0) / Math.max(1L, batchElapsedNs);

            System.out.printf(
                    Locale.ROOT,
                    "[GATEWAY_BENCH] checkReceiverPermissions: %.1f ns/op (%,.0f ops/s) | handleOverload: %.1f ns/op (%,.0f ops/s) | executeRecordedBatch: %.1f ns/op (%,.0f ops/s) | sink=%d%n",
                    policyNsPerOp,
                    policyOpsPerSec,
                    overloadNsPerOp,
                    overloadOpsPerSec,
                    batchNsPerOp,
                    batchOpsPerSec,
                    sink);

            assertTrue(policyElapsedNs > 0L);
            assertTrue(overloadElapsedNs > 0L);
            assertTrue(batchElapsedNs > 0L);
        } finally {
            scope.close();
        }
    }

    private static int runPolicyMix(
            final CubismModel model,
            final MeshEditService meshEdit,
            final EditSession editSession,
            final Set<String> granted) {
        final HandleCapabilityScope s1 =
                GatewayPermissionPolicy.checkReceiverPermissions(model, "id", 0, true, granted, true);
        final HandleCapabilityScope s2 =
                GatewayPermissionPolicy.checkReceiverPermissions(meshEdit, "snapshot", 0, true, granted, true);
        final HandleCapabilityScope s3 =
                GatewayPermissionPolicy.checkReceiverPermissions(editSession, "close", 0, false, granted, true);
        return (s1 != null ? 1 : 0) + (s2 != null ? 1 : 0) + (s3 != null ? 1 : 0);
    }

    private static PluginPermission perm(final String id) {
        return new PluginPermission() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String scope() {
                return "bench";
            }

            @Override
            public String reason() {
                return "bench";
            }
        };
    }

    @SuppressWarnings("unchecked")
    private static <T> T stubProxy(final Class<T> iface) {
        return (T)
                Proxy.newProxyInstance(iface.getClassLoader(), new Class<?>[] {iface}, (proxy, method, args) -> null);
    }

    private static final class BenchDispatchTable implements SdkDispatchTable {
        private final Map<String, Integer> idsByKey = new LinkedHashMap<>();
        private final Map<Integer, String> memberById = new LinkedHashMap<>();
        private final Map<Integer, Boolean> readOnlyById = new LinkedHashMap<>();
        private int nextId = 1;

        int register(final String owner, final String member, final boolean readOnly) {
            final int id = nextId++;
            idsByKey.put(owner + "#" + member, id);
            memberById.put(id, member);
            readOnlyById.put(id, readOnly);
            return id;
        }

        @Override
        public Object invoke(
                final int methodId, final Object receiver, final Object[] args, final SdkValueBridge bridge) {
            return "ok";
        }

        @Override
        public boolean requiresUiThread(final int methodId) {
            return false;
        }

        @Override
        public boolean isReadOnly(final int methodId) {
            return readOnlyById.getOrDefault(methodId, false);
        }

        @Override
        public String memberName(final int methodId) {
            return memberById.getOrDefault(methodId, "");
        }

        @Override
        public int resolveMethodId(
                final String ownerBinaryName,
                final String memberName,
                final Object[] wireArgs,
                final SdkValueBridge bridge) {
            return idsByKey.getOrDefault(ownerBinaryName + "#" + memberName, -1);
        }

        @Override
        public Object tryEncodeRecord(final Object value, final SdkValueBridge bridge) {
            return null;
        }

        @Override
        public Object decodeValueType(
                final String binaryTypeName, final Object wirePayload, final SdkValueBridge bridge) {
            return wirePayload;
        }

        @Override
        public Class<?> resolveSdkClass(final String binaryName) {
            return Object.class;
        }
    }

    private static final class ImmediateTransactionService implements AuthoringTransactionService {
        @Override
        public <T> AuthoringTransactionResult<T> execute(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            try {
                final T value = work.run();
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "tx-bench",
                        options.label(),
                        HistorySnapshot.unavailable(),
                        HistorySnapshot.unavailable(),
                        Optional.of("hist-bench"));
                return AuthoringTransactionResult.committed(value, receipt);
            } catch (RuntimeException runtime) {
                throw runtime;
            } catch (Exception checked) {
                throw new IllegalStateException(checked);
            }
        }
    }
}
