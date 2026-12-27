package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.script.RuntimeScriptService;
import dev.turboism.script.gateway.GeneratedSdkDispatcher;
import dev.turboism.script.gateway.ObjectHandleRegistry;
import dev.turboism.script.gateway.PythonSdkGatewaySession;
import dev.turboism.script.gateway.SdkDispatchTable;
import dev.turboism.script.gateway.SdkValueBridge;
import dev.turboism.sdk.config.PluginConfigStore;
import dev.turboism.sdk.cubism.AnimationSnapshot;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.backup.BackupArtifact;
import dev.turboism.sdk.cubism.backup.BackupArtifactHandle;
import dev.turboism.sdk.cubism.backup.BackupRunResult;
import dev.turboism.sdk.cubism.backup.BackupSyncTarget;
import dev.turboism.sdk.cubism.backup.EditorAutoBackupService;
import dev.turboism.sdk.cubism.backup.EditorAutoBackupSettings;
import dev.turboism.sdk.cubism.backup.EditorAutoBackupStatus;
import dev.turboism.sdk.cubism.command.EditorCommand;
import dev.turboism.sdk.cubism.command.EditorCommandService;
import dev.turboism.sdk.cubism.command.EditorFileCommandRequest;
import dev.turboism.sdk.cubism.command.EditorParameterizedRequest;
import dev.turboism.sdk.cubism.edit.EditSession;
import dev.turboism.sdk.cubism.edit.EditSessionService;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.DocumentId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.AnimationAttribute;
import dev.turboism.sdk.cubism.model.AnimationCurveType;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glue;
import dev.turboism.sdk.cubism.model.GlueId;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.WarpGrid;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.io.BoundedInput;
import dev.turboism.sdk.io.BoundedLineReader;
import dev.turboism.sdk.json.Json;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.plugin.TaskCanceledException;
import dev.turboism.sdk.script.ScriptId;
import dev.turboism.sdk.script.ScriptRunRequest;
import dev.turboism.sdk.script.ScriptRunResult;
import dev.turboism.sdk.script.ScriptRunStatus;
import dev.turboism.sdk.ui.PanelView;
import dev.turboism.sdk.ui.UiInlineLabel;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.settings.SettingsChangeDecision;
import dev.turboism.sdk.ui.settings.SettingsDecisionAction;
import dev.turboism.sdk.ui.settings.SettingsLink;
import dev.turboism.test.plugin.FakePluginContext;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PythonBridgeProtocolV2ParityTest {

    @TempDir
    Path home;

    @Test
    void readmeQuickExampleReadThroughChainedTxRefAndUncommittedReadGuardWorkEndToEnd() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final MutableParameter paramAngleX = new MutableParameter("ParamAngleX", "Angle X", 4.0f, -30.0f, 30.0f, 0.0f);
        final FakeParts fakeParts = new FakeParts();
        final FakeModel fakeModel = new FakeModel(List.of(paramAngleX), fakeParts);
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
                        .map(PythonBridgeProtocolV2ParityTest::perm)
                        .toList())
                .build();

        // 1. Exact README Quick Example: read-through find() inside authoring_transaction + 1 undo step
        writeScript("readme-quick-example", "v2.readme_quick_example", permissions, """
                from turboism import active_context, authoring_transaction
                from turboism.cubism.id import ParameterId

                with authoring_transaction("Batch Update Parameters") as tx:
                    model = active_context().cubism().model().active()
                    param = model.parameters().find(ParameterId("ParamAngleX"))
                    if param is not None:
                        param.set_value(15.0)
                assert tx.result is not None
                assert tx.result.outcome == "COMMITTED"
                print(f"README_OK:{param.get_value():.1f}")
                """);

        // 2. Chained $tx_ref mutations (receiver + arg) + uncommitted read guard + post-commit handle binding
        writeScript("chained-tx-ref", "v2.chained_tx_ref", permissions, """
                from turboism import active_context, authoring_transaction
                from turboism._runtime import SdkException
                from turboism.cubism.model import PartId

                model = active_context().cubism().model().active()
                parts = model.parts()
                uncommitted_error_code = None
                with authoring_transaction("Create And Configure Part") as tx:
                    created = parts.add(PartId("PartCreated"))
                    # Reading a property on an uncommitted $tx_ref handle must raise SdkException
                    try:
                        created.get_opacity()
                    except SdkException as err:
                        uncommitted_error_code = err.code
                    # Chained mutation on the pending $tx_ref handle as receiver
                    created.set_opacity(0.42)
                    # Second created part passed as an argument to another mutation (remove)
                    temp = parts.add(PartId("PartTemp"))
                    temp.set_opacity(0.1)
                    parts.remove(temp)

                assert uncommitted_error_code == "UNCOMMITTED_TX_HANDLE", f"Unexpected code: {uncommitted_error_code}"
                assert tx.result is not None and tx.result.outcome == "COMMITTED"
                # After commit, `created` is bound to its real committed handle and supports reads
                print(f"CHAINED_OK:{created.get_opacity():.2f}")
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service = new RuntimeScriptService(home, context, scope, host, ignored -> {});

            final ScriptRunResult readmeResult = service.run(
                            new ScriptRunRequest(new ScriptId("v2.readme_quick_example"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(20, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    readmeResult.status(),
                    () -> "README script failed: " + readmeResult.failure() + " / " + readmeResult.output());
            assertTrue(readmeResult.output().contains("README_OK:15.0"), readmeResult.output());
            assertEquals(15.0f, paramAngleX.getValue(), 1e-4f);
            assertEquals(1, txService.commitCount.get());

            final ScriptRunResult chainedResult = service.run(
                            new ScriptRunRequest(new ScriptId("v2.chained_tx_ref"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(20, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    chainedResult.status(),
                    () -> "Chained tx_ref script failed: " + chainedResult.failure() + " / " + chainedResult.output());
            assertTrue(chainedResult.output().contains("CHAINED_OK:0.42"), chainedResult.output());
            assertEquals(2, txService.commitCount.get());
            assertEquals(1, fakeParts.parts.size(), "Temp part should have been removed inside transaction");
            assertEquals("PartCreated", fakeParts.parts.get(0).id().value());
            assertEquals(0.42f, fakeParts.parts.get(0).getOpacity(), 1e-4f);
        } finally {
            scope.close();
        }
    }

    @Test
    void all25SameArityOverloadGroupsResolveCleanlyAndJsonOverloadsWorkEndToEnd() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        handles.openBucket("owner-ov", scope);
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .permissions(List.of())
                .build();
        final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                "owner-ov",
                context,
                Set.of(),
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                null,
                (cb, ctx, args) -> {},
                Duration.ofSeconds(3));

        try {
            final GeneratedSdkDispatcher d = GeneratedSdkDispatcher.INSTANCE;

            // Dummy handles for interface-typed overloads
            final long deformerHandle = handles.register(
                    "owner-ov",
                    Proxy.newProxyInstance(
                            Deformer.class.getClassLoader(), new Class<?>[] {Deformer.class}, (p, m, a) -> null),
                    Deformer.class.getName());
            final long partHandle = handles.register(
                    "owner-ov",
                    Proxy.newProxyInstance(Part.class.getClassLoader(), new Class<?>[] {Part.class}, (p, m, a) -> null),
                    Part.class.getName());
            final long glueHandle = handles.register(
                    "owner-ov",
                    Proxy.newProxyInstance(Glue.class.getClassLoader(), new Class<?>[] {Glue.class}, (p, m, a) -> null),
                    Glue.class.getName());

            final Map<String, Object> hDeformer = Map.of("$h", deformerHandle);
            final Map<String, Object> hPart = Map.of("$h", partHandle);
            final Map<String, Object> hGlue = Map.of("$h", glueHandle);

            // 1 & 2. EditorCommandService#execute/1 and Unavailable#execute/1
            final Map<String, Object> cmdEnum =
                    Map.of("$e", EditorCommand.class.getName(), "v", EditorCommand.values()[0].name());
            final Map<String, Object> fileReq = Map.of("$r", EditorFileCommandRequest.class.getName(), "f", Map.of());
            final Map<String, Object> paramReq =
                    Map.of("$r", EditorParameterizedRequest.class.getName(), "f", Map.of());
            for (String owner : List.of(
                    EditorCommandService.class.getName(), EditorCommandService.class.getName() + "$Unavailable")) {
                final int id1 = d.resolveMethodId(owner, "execute", new Object[] {cmdEnum}, session);
                final int id2 = d.resolveMethodId(owner, "execute", new Object[] {fileReq}, session);
                final int id3 = d.resolveMethodId(owner, "execute", new Object[] {paramReq}, session);
                assertTrue(id1 >= 0 && id2 >= 0 && id3 >= 0, owner);
                assertEquals(3, Set.of(id1, id2, id3).size(), owner + " must resolve to 3 distinct overloads");
            }

            // 3. AnimationAttribute#setKeyframe/3
            final int kfCurve = d.resolveMethodId(
                    AnimationAttribute.class.getName(),
                    "setKeyframe",
                    new Object[] {
                        1,
                        2.0,
                        Map.of("$e", AnimationCurveType.class.getName(), "v", AnimationCurveType.values()[0].name())
                    },
                    session);
            final int kfFloat = d.resolveMethodId(
                    AnimationAttribute.class.getName(), "setKeyframe", new Object[] {1, 2.0, 3.0}, session);
            assertDistinctValid(kfCurve, kfFloat, "AnimationAttribute#setKeyframe/3");

            // 4. Deformer#setParent/2
            assertDistinctValid(
                    d.resolveMethodId(Deformer.class.getName(), "setParent", new Object[] {hDeformer, 0}, session),
                    d.resolveMethodId(Deformer.class.getName(), "setParent", new Object[] {hPart, 0}, session),
                    "Deformer#setParent/2");

            // 5. Deformers#createWarp/5
            assertDistinctValid(
                    d.resolveMethodId(
                            Deformers.class.getName(), "createWarp", new Object[] {"w", hPart, 0, 2, 2}, session),
                    d.resolveMethodId(
                            Deformers.class.getName(),
                            "createWarp",
                            new Object[] {"w", hPart, 0, null, Map.of("$r", WarpGrid.class.getName(), "f", Map.of())},
                            session),
                    "Deformers#createWarp/5");

            // 6. Drawable#setParent/2
            assertDistinctValid(
                    d.resolveMethodId(Drawable.class.getName(), "setParent", new Object[] {hDeformer, 0}, session),
                    d.resolveMethodId(Drawable.class.getName(), "setParent", new Object[] {hPart, 0}, session),
                    "Drawable#setParent/2");

            // 7. Glues#remove/1
            assertDistinctValid(
                    d.resolveMethodId(Glues.class.getName(), "remove", new Object[] {hGlue}, session),
                    d.resolveMethodId(
                            Glues.class.getName(),
                            "remove",
                            new Object[] {Map.of("$r", GlueId.class.getName(), "f", Map.of("value", "g1"))},
                            session),
                    "Glues#remove/1");

            // 8. Parameters#findById/1
            assertDistinctValid(
                    d.resolveMethodId(
                            Parameters.class.getName(),
                            "findById",
                            new Object[] {Map.of("$r", ParameterId.class.getName(), "f", Map.of("value", "P1"))},
                            session),
                    d.resolveMethodId(Parameters.class.getName(), "findById", new Object[] {"P1"}, session),
                    "Parameters#findById/1");

            // 9. Parts#add/1
            final Map<String, Object> partIdRec = Map.of("$r", PartId.class.getName(), "f", Map.of("value", "Part1"));
            assertDistinctValid(
                    d.resolveMethodId(Parts.class.getName(), "add", new Object[] {partIdRec}, session),
                    d.resolveMethodId(Parts.class.getName(), "add", new Object[] {"Part1"}, session),
                    "Parts#add/1");

            // 10. Parts#add/2
            assertDistinctValid(
                    d.resolveMethodId(Parts.class.getName(), "add", new Object[] {partIdRec, partIdRec}, session),
                    d.resolveMethodId(Parts.class.getName(), "add", new Object[] {"Part1", partIdRec}, session),
                    "Parts#add/2");

            // 11. Parts#remove/1
            assertDistinctValid(
                    d.resolveMethodId(Parts.class.getName(), "remove", new Object[] {hPart}, session),
                    d.resolveMethodId(Parts.class.getName(), "remove", new Object[] {partIdRec}, session),
                    "Parts#remove/1");

            // 12. Json#bytes/1
            final Map<String, Object> wireMap = Map.of("$map", List.of(List.of("a", 1)));
            assertDistinctValid(
                    d.resolveMethodId(Json.class.getName(), "bytes", new Object[] {List.of(1, 2)}, session),
                    d.resolveMethodId(Json.class.getName(), "bytes", new Object[] {wireMap}, session),
                    "Json#bytes/1");

            // 13. Json#parseArray/1
            assertDistinctValid(
                    d.resolveMethodId(Json.class.getName(), "parseArray", new Object[] {"[1,2]"}, session),
                    d.resolveMethodId(
                            Json.class.getName(),
                            "parseArray",
                            new Object[] {"[1,2]".getBytes(StandardCharsets.UTF_8)},
                            session),
                    "Json#parseArray/1");

            // 14. Json#parseObject/1
            assertDistinctValid(
                    d.resolveMethodId(Json.class.getName(), "parseObject", new Object[] {"{\"a\":1}"}, session),
                    d.resolveMethodId(
                            Json.class.getName(),
                            "parseObject",
                            new Object[] {"{\"a\":1}".getBytes(StandardCharsets.UTF_8)},
                            session),
                    "Json#parseObject/1");

            // 15. Json#stringify/1
            assertDistinctValid(
                    d.resolveMethodId(Json.class.getName(), "stringify", new Object[] {List.of(1, 2)}, session),
                    d.resolveMethodId(Json.class.getName(), "stringify", new Object[] {wireMap}, session),
                    "Json#stringify/1");

            // 16. TaskCanceledException#<init>/1
            assertDistinctValid(
                    d.resolveMethodId(
                            TaskCanceledException.class.getName(), "<init>", new Object[] {"canceled"}, session),
                    d.resolveMethodId(
                            TaskCanceledException.class.getName(),
                            "<init>",
                            new Object[] {Map.of("$err", "RuntimeError", "m", "boom")},
                            session),
                    "TaskCanceledException#<init>/1");

            // 17-20. PanelView#toggle/4,5 and PanelView$Toggle#<init>/4,5
            final Map<String, Object> inlineLabel =
                    Map.of("$r", UiInlineLabel.class.getName(), "f", Map.of("runs", List.of()));
            assertDistinctValid(
                    d.resolveMethodId(
                            PanelView.class.getName(), "toggle", new Object[] {"k", inlineLabel, true, "t"}, session),
                    d.resolveMethodId(
                            PanelView.class.getName(), "toggle", new Object[] {"k", "label", true, "t"}, session),
                    "PanelView#toggle/4");
            assertDistinctValid(
                    d.resolveMethodId(
                            PanelView.class.getName(),
                            "toggle",
                            new Object[] {"k", inlineLabel, true, false, "t"},
                            session),
                    d.resolveMethodId(
                            PanelView.class.getName(),
                            "toggle",
                            new Object[] {"k", "label", true, false, "t"},
                            session),
                    "PanelView#toggle/5");
            assertDistinctValid(
                    d.resolveMethodId(
                            PanelView.Toggle.class.getName(),
                            "<init>",
                            new Object[] {"k", inlineLabel, true, "t"},
                            session),
                    d.resolveMethodId(
                            PanelView.Toggle.class.getName(),
                            "<init>",
                            new Object[] {"k", "label", true, "t"},
                            session),
                    "PanelView$Toggle#<init>/4");
            assertDistinctValid(
                    d.resolveMethodId(
                            PanelView.Toggle.class.getName(),
                            "<init>",
                            new Object[] {"k", inlineLabel, true, false, "t"},
                            session),
                    d.resolveMethodId(
                            PanelView.Toggle.class.getName(),
                            "<init>",
                            new Object[] {"k", "label", true, false, "t"},
                            session),
                    "PanelView$Toggle#<init>/5");

            // 21 & 22. UiInlineLabel#<init>/1 and #of/1 (List vs Run[])
            assertTrue(
                    d.resolveMethodId(UiInlineLabel.class.getName(), "<init>", new Object[] {List.of()}, session) >= 0);
            assertTrue(d.resolveMethodId(UiInlineLabel.class.getName(), "of", new Object[] {List.of()}, session) >= 0);

            // 23 & 24. ContextMenuContribution#<init>/5 and /7
            final Map<String, Object> locEnum = Map.of(
                    "$e",
                    ContextMenuRegistry.Location.class.getName(),
                    "v",
                    ContextMenuRegistry.Location.values()[0].name());
            final Map<String, Object> targetEnum = Map.of(
                    "$e",
                    ContextMenuRegistry.Target.class.getName(),
                    "v",
                    ContextMenuRegistry.Target.values()[0].name());
            final Map<String, Object> opEnum = Map.of(
                    "$e",
                    ContextMenuRegistry.Operation.class.getName(),
                    "v",
                    ContextMenuRegistry.Operation.values()[0].name());
            final Map<String, Object> entryRec =
                    Map.of("$r", ContextMenuRegistry.ContextMenuEntry.class.getName(), "f", Map.of());
            assertDistinctValid(
                    d.resolveMethodId(
                            ContextMenuRegistry.ContextMenuContribution.class.getName(),
                            "<init>",
                            new Object[] {"id", locEnum, List.of(), 1, entryRec},
                            session),
                    d.resolveMethodId(
                            ContextMenuRegistry.ContextMenuContribution.class.getName(),
                            "<init>",
                            new Object[] {"id", "lbl", "grp", "act", 1},
                            session),
                    "ContextMenuContribution#<init>/5");
            assertDistinctValid(
                    d.resolveMethodId(
                            ContextMenuRegistry.ContextMenuContribution.class.getName(),
                            "<init>",
                            new Object[] {"id", "lbl", "grp", "act", 1, targetEnum, opEnum},
                            session),
                    d.resolveMethodId(
                            ContextMenuRegistry.ContextMenuContribution.class.getName(),
                            "<init>",
                            new Object[] {"id", "lbl", "grp", "act", locEnum, List.of(), 1},
                            session),
                    "ContextMenuContribution#<init>/7");

            // 25. SettingsChangeDecision#rejected/3
            final Map<String, Object> actionRec = Map.of("$r", SettingsDecisionAction.class.getName(), "f", Map.of());
            final Map<String, Object> linkRec = Map.of("$r", SettingsLink.class.getName(), "f", Map.of());
            assertDistinctValid(
                    d.resolveMethodId(
                            SettingsChangeDecision.class.getName(),
                            "rejected",
                            new Object[] {"code", "msg", actionRec},
                            session),
                    d.resolveMethodId(
                            SettingsChangeDecision.class.getName(),
                            "rejected",
                            new Object[] {"code", "msg", linkRec},
                            session),
                    "SettingsChangeDecision#rejected/3");
        } finally {
            scope.close();
        }

        // End-to-end Python test for Json overloads
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final DisposableScope e2eScope = new DisposableScope();
        final PluginContext e2eCtx = FakePluginContext.builder()
                .disposableScope(e2eScope)
                .permissions(List.of())
                .build();
        writeScript("json-overloads", "v2.json_overloads", List.of(), """
                from turboism.json import Json

                s_map = Json.stringify({"a": 1})
                s_list = Json.stringify([1, 2, 3])
                b_map = Json.bytes({"x": "ok"})
                b_list = Json.bytes([4, 5])
                p_obj_str = Json.parse_object('{"k": 7}')
                p_obj_bytes = Json.parse_object(b'{"k": 8}')
                p_arr_str = Json.parse_array('[1, 2]')
                p_arr_bytes = Json.parse_array(b'[3, 4]')

                assert '"a":1' in s_map.replace(" ", ""), s_map
                assert s_list.replace(" ", "") == "[1,2,3]", s_list
                assert isinstance(b_map, (bytes, bytearray)) and b'"x"' in bytes(b_map)
                assert isinstance(b_list, (bytes, bytearray)) and bytes(b_list).replace(b" ", b"") == b"[4,5]"
                assert p_obj_str["k"] == 7 and p_obj_bytes["k"] == 8
                assert list(p_arr_str) == [1, 2] and list(p_arr_bytes) == [3, 4]
                print("JSON_OVERLOADS_OK")
                """);
        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service = new RuntimeScriptService(home, e2eCtx, e2eScope, host, ignored -> {});
            final ScriptRunResult result = service.run(
                            new ScriptRunRequest(new ScriptId("v2.json_overloads"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(20, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    result.status(),
                    () -> "Json overloads script failed: " + result.failure() + " / " + result.output());
            assertTrue(result.output().contains("JSON_OVERLOADS_OK"), result.output());
        } finally {
            e2eScope.close();
        }
    }

    @Test
    void specialParameterTypesDecodeCleanlyAndPathRemainsBlocked() throws Exception {
        final DisposableScope scope = new DisposableScope();
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        handles.openBucket("owner-special", scope);
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .permissions(List.of())
                .build();
        final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                "owner-special",
                context,
                Set.of(),
                handles,
                GeneratedSdkDispatcher.INSTANCE,
                null,
                (cb, ctx, args) -> {},
                Duration.ofSeconds(3));

        try {
            // 1. Throwable from $err envelope (with nested cause)
            final Map<String, Object> errWire = Map.of(
                    "$err",
                    "ValueError",
                    "msg",
                    "outer failure",
                    "cause",
                    Map.of("$err", "RuntimeError", "msg", "inner root"));
            final Throwable decodedErr = session.fromWire(errWire, Throwable.class);
            assertNotNull(decodedErr);
            assertTrue(decodedErr.getMessage().contains("outer failure"));
            if (decodedErr.getCause() != null) {
                assertTrue(decodedErr.getCause().getMessage().contains("inner root"));
            }

            // Invoke TaskCanceledException(Throwable) via dispatcher
            final int tceId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    TaskCanceledException.class.getName(), "<init>", new Object[] {errWire}, session);
            assertTrue(tceId >= 0);
            final Object tce = GeneratedSdkDispatcher.INSTANCE.invoke(tceId, null, new Object[] {errWire}, session);
            assertInstanceOf(TaskCanceledException.class, tce);
            assertTrue(((TaskCanceledException) tce).getCause().getMessage().contains("outer failure"));

            // 2. Raw Enum from $e/v envelope (covers PluginConfigStore#get,put)
            final Map<String, Object> enumWire =
                    Map.of("$e", ParameterType.class.getName(), "v", ParameterType.NORMAL.name());
            final Enum<?> decodedEnum = session.fromWire(enumWire, Enum.class);
            assertEquals(ParameterType.NORMAL, decodedEnum);
            final int cfgGetId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    PluginConfigStore.class.getName(), "get", new Object[] {enumWire}, session);
            final int cfgPutId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    PluginConfigStore.class.getName(), "put", new Object[] {enumWire, "val"}, session);
            assertTrue(cfgGetId >= 0 && cfgPutId >= 0);

            // 3. InputStream from byte[] (covers BoundedInput#readNBytes)
            final byte[] payload = "hello world".getBytes(StandardCharsets.UTF_8);
            try (InputStream stream = session.fromWire(payload, InputStream.class)) {
                assertArrayEquals(payload, stream.readAllBytes());
            }
            final int readNBytesId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    BoundedInput.class.getName(), "readNBytes", new Object[] {payload, 64L}, session);
            assertTrue(readNBytesId >= 0);
            final Object readResult =
                    GeneratedSdkDispatcher.INSTANCE.invoke(readNBytesId, null, new Object[] {payload, 64L}, session);
            assertArrayEquals(payload, (byte[]) readResult);

            // 4. Reader from String and byte[] (covers BoundedLineReader#<init>)
            try (Reader r1 = session.fromWire("alpha\nbeta\n", Reader.class)) {
                final char[] buf = new char[5];
                assertEquals(5, r1.read(buf));
                assertEquals("alpha", new String(buf));
            }
            final int readerInitId = GeneratedSdkDispatcher.INSTANCE.resolveMethodId(
                    BoundedLineReader.class.getName(), "<init>", new Object[] {"line1\nline2\n", 1024}, session);
            assertTrue(readerInitId >= 0);
            try (BoundedLineReader blr = (BoundedLineReader) GeneratedSdkDispatcher.INSTANCE.invoke(
                    readerInitId, null, new Object[] {"line1\nline2\n", 1024}, session)) {
                assertEquals("line1", blr.readLine());
                assertEquals("line2", blr.readLine());
            }

            // 5. Path.class SecurityException must remain enforced
            assertThrows(SecurityException.class, () -> session.fromWire("/etc/passwd", Path.class));
        } finally {
            scope.close();
        }

        // End-to-end Python calls for BoundedInput and BoundedLineReader (via plugin session)
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final DisposableScope e2eScope = new DisposableScope();
        final Path dataDir = home.resolve("data/special-params-plugin");
        final PluginContext e2eCtx = FakePluginContext.builder()
                .disposableScope(e2eScope)
                .paths(dev.turboism.test.plugin.FakePluginPaths.of(dataDir))
                .permissions(List.of())
                .build();
        final Path pluginDir = home.resolve("plugins/special-params-plugin");
        Files.createDirectories(pluginDir);
        final Path entry = pluginDir.resolve("main.py");
        final Path marker = dataDir.resolve("special-params-ok.txt");
        Files.writeString(entry, """
                from pathlib import Path
                from turboism.io import BoundedInput, BoundedLineReader

                def init(ctx):
                    pass

                def enable():
                    raw = BoundedInput.read_n_bytes(b"hello world", 64)
                    assert bytes(raw) == b"hello world", f"Unexpected bytes: {raw!r}"

                    reader = BoundedLineReader("first\\nsecond\\n", 1024)
                    assert reader.read_line() == "first"
                    assert reader.read_line() == "second"
                    reader.close()
                    Path("%s").write_text("SPECIAL_PARAMS_OK", encoding="utf-8")

                def disable():
                    pass

                def shutdown():
                    pass
                """.formatted(marker.toString()));
        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession pluginSession =
                    host.initPlugin("test.special.params", entry, "", Set.of(), e2eCtx, e2eScope);
            host.enablePlugin(pluginSession);
            assertTrue(
                    Files.exists(marker),
                    "Plugin enable() should have completed BoundedInput/BoundedLineReader checks");
            assertEquals("SPECIAL_PARAMS_OK", Files.readString(marker));
            host.disablePlugin(pluginSession);
            host.shutdownPlugin(pluginSession);
        } finally {
            e2eScope.close();
        }
    }

    @Test
    void typedMapKeysRoundTripAcrossPythonAndJava() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final AtomicReference<Map<?, ?>> receivedMap = new AtomicReference<>();
        final SdkDispatchTable echoDispatcher = new SdkDispatchTable() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] wireArgs, final SdkValueBridge bridge)
                    throws Exception {
                if (methodId == 1) {
                    final Map<?, ?> decoded = bridge.fromWire(wireArgs[0], Map.class);
                    receivedMap.set(decoded);
                    return decoded;
                }
                throw new IllegalArgumentException("Unknown methodId: " + methodId);
            }

            @Override
            public int resolveMethodId(
                    final String ownerBinaryName,
                    final String memberName,
                    final Object[] wireArgs,
                    final SdkValueBridge bridge) {
                return "echoMap".equals(memberName) && wireArgs.length == 1 ? 1 : -1;
            }

            @Override
            public String memberName(final int methodId) {
                return methodId == 1 ? "echoMap" : "";
            }

            @Override
            public boolean requiresUiThread(final int methodId) {
                return false;
            }

            @Override
            public Object decodeValueType(
                    final String typeBinaryName, final Object wireValue, final SdkValueBridge bridge) throws Exception {
                return GeneratedSdkDispatcher.INSTANCE.decodeValueType(typeBinaryName, wireValue, bridge);
            }

            @Override
            public Object tryEncodeRecord(final Object recordValue, final SdkValueBridge bridge) throws Exception {
                return GeneratedSdkDispatcher.INSTANCE.tryEncodeRecord(recordValue, bridge);
            }

            @Override
            public Class<?> resolveSdkClass(final String binaryName) {
                return GeneratedSdkDispatcher.INSTANCE.resolveSdkClass(binaryName);
            }
        };

        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .permissions(List.of())
                .build();

        writeScript("typed-map-keys", "v2.typed_map_keys", List.of(), """
                from turboism._runtime import _invoke_overload
                from turboism.cubism.id import ParameterId
                from turboism.cubism.model import ParameterType

                payload = {
                    42: "int-val",
                    True: "bool-val",
                    ParameterType.NORMAL: "enum-val",
                    ParameterId("ParamAngleX"): "record-val",
                }
                echoed = _invoke_overload("dev.turboism.sdk.plugin.PluginContext", "echoMap", None, (payload,))
                assert echoed[42] == "int-val", f"Missing int key: {echoed!r}"
                assert echoed[True] == "bool-val", f"Missing bool key: {echoed!r}"
                assert echoed[ParameterType.NORMAL] == "enum-val", f"Missing enum key: {echoed!r}"
                assert echoed[ParameterId("ParamAngleX")] == "record-val", f"Missing record key: {echoed!r}"
                # Verify exact Python key types (note: bool is a subclass of int in Python)
                key_types = {type(k) for k in echoed.keys()}
                assert int in key_types and bool in key_types
                assert ParameterId in key_types
                print("TYPED_MAP_OK")
                """);

        try (PythonHostManager host = new PythonHostManager(config, echoDispatcher, ignored -> {})) {
            final RuntimeScriptService service = new RuntimeScriptService(home, context, scope, host, ignored -> {});
            final ScriptRunResult result = service.run(
                            new ScriptRunRequest(new ScriptId("v2.typed_map_keys"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(20, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    result.status(),
                    () -> "Typed map script failed: " + result.failure() + " / " + result.output());
            assertTrue(result.output().contains("TYPED_MAP_OK"), result.output());

            final Map<?, ?> javaMap = receivedMap.get();
            assertNotNull(javaMap);
            assertEquals("int-val", javaMap.get(42L) != null ? javaMap.get(42L) : javaMap.get(42));
            assertEquals("bool-val", javaMap.get(Boolean.TRUE));
            assertEquals("enum-val", javaMap.get(ParameterType.NORMAL));
            assertEquals("record-val", javaMap.get(new ParameterId("ParamAngleX")));
        } finally {
            scope.close();
        }
    }

    @Test
    void sdkFutureIsNonBlockingAndSupportsResultTimeoutCancelCallbacksAndAsyncio() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);
        final AtomicBoolean javaCancelled = new AtomicBoolean();
        final CountDownLatch cancelObserved = new CountDownLatch(1);

        final SdkDispatchTable asyncDispatcher = new SdkDispatchTable() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] wireArgs, final SdkValueBridge bridge) {
                if (methodId == 1) {
                    final long delayMs = ((Number) wireArgs[0]).longValue();
                    final String value = String.valueOf(wireArgs[1]);
                    final CompletableFuture<String> future = new CompletableFuture<>();
                    scheduler.schedule(() -> future.complete(value), delayMs, TimeUnit.MILLISECONDS);
                    return future;
                }
                if (methodId == 2) {
                    final long delayMs = ((Number) wireArgs[0]).longValue();
                    final String msg = String.valueOf(wireArgs[1]);
                    final CompletableFuture<String> future = new CompletableFuture<>();
                    scheduler.schedule(
                            () -> future.completeExceptionally(new IllegalStateException(msg)),
                            delayMs,
                            TimeUnit.MILLISECONDS);
                    return future;
                }
                if (methodId == 3) {
                    final CompletableFuture<String> future = new CompletableFuture<>();
                    future.whenComplete((v, err) -> {
                        if (future.isCancelled()) {
                            javaCancelled.set(true);
                            cancelObserved.countDown();
                        }
                    });
                    return future;
                }
                throw new IllegalArgumentException("Unknown methodId: " + methodId);
            }

            @Override
            public int resolveMethodId(
                    final String ownerBinaryName,
                    final String memberName,
                    final Object[] wireArgs,
                    final SdkValueBridge bridge) {
                if ("slowEcho".equals(memberName)) {
                    return 1;
                }
                if ("slowFail".equals(memberName)) {
                    return 2;
                }
                if ("cancellableOp".equals(memberName)) {
                    return 3;
                }
                return -1;
            }

            @Override
            public String memberName(final int methodId) {
                return switch (methodId) {
                    case 1 -> "slowEcho";
                    case 2 -> "slowFail";
                    case 3 -> "cancellableOp";
                    default -> "";
                };
            }

            @Override
            public boolean requiresUiThread(final int methodId) {
                return false;
            }

            @Override
            public Object decodeValueType(
                    final String typeBinaryName, final Object wireValue, final SdkValueBridge bridge) {
                return wireValue;
            }

            @Override
            public Object tryEncodeRecord(final Object recordValue, final SdkValueBridge bridge) {
                return null;
            }

            @Override
            public Class<?> resolveSdkClass(final String binaryName) {
                return Object.class;
            }
        };

        // 1. Gateway unit check: handleInvoke returns immediately (<100ms) even when CompletionStage exceeds uiTimeout
        final DisposableScope unitScope = new DisposableScope();
        try {
            final ObjectHandleRegistry handles = new ObjectHandleRegistry();
            handles.openBucket("owner-fut-unit", unitScope);
            final CompletableFuture<Object> pushed = new CompletableFuture<>();
            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    "owner-fut-unit",
                    FakePluginContext.builder()
                            .disposableScope(unitScope)
                            .permissions(List.of())
                            .build(),
                    Set.of(),
                    handles,
                    asyncDispatcher,
                    null,
                    new PythonSdkGatewaySession.CallbackSender() {
                        @Override
                        public void sendAsyncCallback(
                                final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

                        @Override
                        public void sendFutureCompleted(
                                final long futureHandleId,
                                final boolean ok,
                                final Object wireValue,
                                final Map<String, Object> wireError) {
                            pushed.complete(wireValue);
                        }
                    },
                    Duration.ofMillis(150));

            final long startNs = System.nanoTime();
            final Object wire = session.handleInvoke(1, null, List.of(450, "beyond-ui-timeout"));
            final long elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNs);
            assertTrue(elapsedMs < 150, "handleInvoke must not block on CompletionStage; took " + elapsedMs + "ms");
            assertInstanceOf(Map.class, wire);
            assertEquals(Boolean.FALSE, ((Map<?, ?>) wire).get("done"));
            assertEquals("beyond-ui-timeout", pushed.get(3, TimeUnit.SECONDS));
        } finally {
            unitScope.close();
        }

        // 2. Full Python E2E: concurrent futures, timeout, done, callback, cancel, failure, asyncio await
        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .permissions(List.of())
                .build();

        writeScript("sdk-future-e2e", "v2.sdk_future", List.of(), """
                import asyncio
                import threading
                import time
                from turboism import SdkFuture
                from turboism._runtime import SdkException, _invoke_overload

                # Concurrent non-blocking futures
                t0 = time.monotonic()
                f1 = _invoke_overload("dev.turboism.sdk.plugin.PluginContext", "slowEcho", None, (300, "first"))
                f2 = _invoke_overload("dev.turboism.sdk.plugin.PluginContext", "slowEcho", None, (300, "second"))
                assert isinstance(f1, SdkFuture) and isinstance(f2, SdkFuture)
                assert not f1.done()

                # result(timeout) raises TimeoutError while still pending
                timed_out = False
                try:
                    f1.result(timeout=0.05)
                except TimeoutError:
                    timed_out = True
                assert timed_out, "Expected TimeoutError on short timeout"

                # add_done_callback fires on completion
                cb_values = []
                cb_event = threading.Event()
                def on_done(fut):
                    cb_values.append(fut.result())
                    cb_event.set()
                f1.add_done_callback(on_done)

                r1 = f1.result(timeout=5.0)
                r2 = f2.result(timeout=5.0)
                elapsed = time.monotonic() - t0
                assert r1 == "first" and r2 == "second"
                assert f1.done() and f2.done()
                assert cb_event.wait(2.0) and cb_values == ["first"]
                assert elapsed < 0.58, f"Two 300ms futures should run concurrently, took {elapsed:.3f}s"

                # Callback registered after completion fires immediately
                late_cb = []
                f2.add_done_callback(lambda fut: late_cb.append(fut.result()))
                assert late_cb == ["second"]

                # Cancel propagates FUT_CANCEL to Java
                fc = _invoke_overload("dev.turboism.sdk.plugin.PluginContext", "cancellableOp", None, ())
                assert fc.cancel() is True
                assert fc.cancelled() is True and fc.done() is True

                # Failed future propagates SdkException
                ff = _invoke_overload("dev.turboism.sdk.plugin.PluginContext", "slowFail", None, (50, "boom-async"))
                err_seen = None
                try:
                    ff.result(timeout=5.0)
                except SdkException as err:
                    err_seen = str(err)
                assert err_seen is not None and "boom-async" in err_seen

                # asyncio await support
                async def main():
                    fa = _invoke_overload("dev.turboism.sdk.plugin.PluginContext", "slowEcho", None, (100, "awaited-ok"))
                    return await fa

                awaited = asyncio.run(main())
                assert awaited == "awaited-ok", awaited
                print("SDK_FUTURE_OK")
                """);

        try (PythonHostManager host = new PythonHostManager(config, asyncDispatcher, ignored -> {})) {
            final RuntimeScriptService service = new RuntimeScriptService(home, context, scope, host, ignored -> {});
            final ScriptRunResult result = service.run(new ScriptRunRequest(new ScriptId("v2.sdk_future"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(20, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    result.status(),
                    () -> "SdkFuture script failed: " + result.failure() + " / " + result.output());
            assertTrue(result.output().contains("SDK_FUTURE_OK"), result.output());
            assertTrue(cancelObserved.await(5, TimeUnit.SECONDS), "FUT_CANCEL should cancel Java CompletableFuture");
            assertTrue(javaCancelled.get());
        } finally {
            scope.close();
            scheduler.shutdownNow();
        }
    }

    @Test
    void protocolVersion2HandshakeValidatesVersion() throws Exception {
        // Valid v2 HELLO passes
        PythonHostManager.validateHelloHandshake(
                Map.of("t", "HELLO", "tok", "secret-token", "v", PythonHostManager.PROTOCOL_VERSION), "secret-token");

        // v1 HELLO is rejected
        final IOException v1Err = assertThrows(
                IOException.class,
                () -> PythonHostManager.validateHelloHandshake(
                        Map.of("t", "HELLO", "tok", "secret-token", "v", 1), "secret-token"));
        assertTrue(v1Err.getMessage().contains("Incompatible Python bridge protocol version"), v1Err.getMessage());

        // Missing version is rejected
        final IOException missingErr = assertThrows(
                IOException.class,
                () -> PythonHostManager.validateHelloHandshake(
                        Map.of("t", "HELLO", "tok", "secret-token"), "secret-token"));
        assertTrue(
                missingErr.getMessage().contains("Incompatible Python bridge protocol version"),
                missingErr.getMessage());
    }

    private static void assertDistinctValid(final int id1, final int id2, final String label) {
        assertTrue(id1 >= 0, label + " overload 1 failed to resolve");
        assertTrue(id2 >= 0, label + " overload 2 failed to resolve");
        assertNotEquals(id1, id2, label + " resolved both overloads to the same method ID " + id1);
    }

    @Test
    void hostIssuedPathTokensEnableSnapshotMethodsBackupAfterSaveAndRejectTamperingEndToEnd() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final Path modelFilePath = Path.of("models/hero.cmo3");
        final Path animFilePath = Path.of("anims/idle.can3");
        final Path imageFilePath = Path.of("images/layer.psd");
        final Path projectDirPath = Path.of("projects/demo");

        final AnimationSnapshot animSnapshot = new AnimationSnapshot(
                "anim-1", "Idle", Optional.of(animFilePath), List.of("doc-anim-1"), Optional.of("doc-anim-1"));
        final DocumentSnapshot animDoc = new DocumentSnapshot(
                "doc-anim-1",
                "Idle Scene",
                "anims/idle.can3",
                Optional.of(animFilePath),
                Optional.empty(),
                DocumentKind.ANIMATION_SCENE,
                Optional.of("content-anim-1"),
                Optional.of(animSnapshot));
        final DocumentSnapshot modelDoc = new DocumentSnapshot(
                "doc-model-1",
                "Hero Model",
                "models/hero.cmo3",
                Optional.of(modelFilePath),
                Optional.empty(),
                DocumentKind.MODEL,
                Optional.of("content-model-1"),
                Optional.empty());
        final DocumentSnapshot imageDoc = new DocumentSnapshot(
                "doc-image-1",
                "Layered PSD",
                "images/layer.psd",
                Optional.of(imageFilePath),
                Optional.empty(),
                DocumentKind.IMAGE,
                Optional.empty(),
                Optional.empty());
        final ProjectContentSnapshot modelContent = new ProjectContentSnapshot(
                "content-model-1",
                "Hero.cmo3",
                ProjectContentKind.MODEL,
                Optional.of(modelFilePath),
                List.of("doc-model-1"));
        final ProjectSnapshot projectSnapshot = new ProjectSnapshot(
                "proj-1",
                "Demo Project",
                Optional.of(projectDirPath),
                List.of(animDoc, modelDoc, imageDoc),
                List.of(modelContent));

        final AtomicReference<ProjectContentSnapshot> backedUpSnapshot = new AtomicReference<>();
        final EditorAutoBackupService fakeBackupService = new EditorAutoBackupService() {
            @Override
            public EditorAutoBackupSettings settings() {
                throw new UnsupportedOperationException();
            }

            @Override
            public EditorAutoBackupSettings updateSettings(final EditorAutoBackupSettings settings) {
                throw new UnsupportedOperationException();
            }

            @Override
            public List<EditorAutoBackupStatus> statuses() {
                return List.of();
            }

            @Override
            public List<BackupArtifactHandle> artifacts() {
                return List.of();
            }

            @Override
            public java.util.concurrent.CompletionStage<BackupRunResult> backupNow() {
                return CompletableFuture.completedFuture(new BackupRunResult(1234L, List.of(), List.of()));
            }

            @Override
            public java.util.concurrent.CompletionStage<BackupRunResult> backupAfterSave(
                    final ProjectContentSnapshot saved) {
                backedUpSnapshot.set(saved);
                return CompletableFuture.completedFuture(new BackupRunResult(5678L, List.of(), List.of()));
            }

            @Override
            public Registration registerSyncTarget(final BackupSyncTarget target) {
                return () -> {};
            }
        };

        final MutableParameter paramAngleX = new MutableParameter("ParamAngleX", "Angle X", 0.0f, -30.0f, 30.0f, 0.0f);
        final FakeModel fakeModel = new FakeModel(List.of(paramAngleX), new FakeParts());
        final CountingTransactionService txService = new CountingTransactionService();
        final FakeFacade facade = new FakeFacade(fakeModel, txService) {
            @Override
            public Optional<ProjectSnapshot> activeProject() {
                return Optional.of(projectSnapshot);
            }

            @Override
            public Optional<DocumentSnapshot> activeDocument() {
                return Optional.of(animDoc);
            }
        };

        final List<String> permissions = List.of(
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_PROJECT_READ,
                PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE);

        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .cubism(facade)
                .disposableScope(scope)
                .service(EditorAutoBackupService.class, fakeBackupService)
                .permissions(permissions.stream()
                        .map(PythonBridgeProtocolV2ParityTest::perm)
                        .toList())
                .build();

        writeScript("host-path-token-roundtrip", "v2.host_path_token_roundtrip", permissions, """
                from turboism import active_context
                from turboism._runtime import SdkException
                from turboism.cubism import DocumentKind, DocumentSnapshot, ProjectContentKind, ProjectContentSnapshot
                from turboism.cubism.backup import EditorAutoBackupService

                ctx = active_context()
                doc = ctx.cubism().active_document()
                assert doc is not None
                assert isinstance(doc.file_path, str)
                assert doc.file_path == "anims/idle.can3"
                assert doc.is_animation_document() is True
                assert doc.is_model_document() is False
                assert doc.is_image_document() is False
                assert doc.animation is not None
                assert isinstance(doc.animation.file_path, str)
                assert doc.animation.file_path == "anims/idle.can3"

                project = ctx.cubism().active_project()
                assert project is not None
                assert isinstance(project.project_directory, str)
                assert project.project_directory == "projects/demo"
                assert len(project.documents) == 3
                assert project.documents[1].is_model_document() is True
                assert project.documents[2].is_image_document() is True
                saved = project.content("content-model-1")
                assert saved is not None
                assert isinstance(saved.file_path, str)
                assert saved.file_path == "models/hero.cmo3"

                backup_svc = ctx.services().require(EditorAutoBackupService)
                result = backup_svc.backup_after_save(saved).result(timeout=5.0)
                assert result.completed_at_millis == 5678

                # Tampered path (plain string via concatenation) must fail closed with SecurityException
                tampered_doc = DocumentSnapshot(
                    document_id="doc-tampered",
                    name="Tampered",
                    relative_path="anims/idle.can3",
                    file_path=doc.file_path + ".evil",
                    model=None,
                    kind=DocumentKind.ANIMATION_SCENE,
                    content_id=None,
                    animation=None,
                )
                tampered_doc_rejected = False
                try:
                    tampered_doc.is_animation_document()
                except SdkException:
                    tampered_doc_rejected = True
                assert tampered_doc_rejected

                forged_saved = ProjectContentSnapshot(
                    content_id="content-forged",
                    name="Forged",
                    kind=ProjectContentKind.MODEL,
                    file_path="models/forged.cmo3",
                    document_ids=[],
                    resources=[],
                )
                forged_backup_rejected = False
                try:
                    backup_svc.backup_after_save(forged_saved).result(timeout=5.0)
                except SdkException:
                    forged_backup_rejected = True
                assert forged_backup_rejected

                print("HOST_PATH_ROUNDTRIP_OK")
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service = new RuntimeScriptService(home, context, scope, host, ignored -> {});
            final ScriptRunResult result = service.run(
                            new ScriptRunRequest(new ScriptId("v2.host_path_token_roundtrip"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(30, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    result.status(),
                    () -> "Host path token script failed: " + result.failure() + " / " + result.output());
            assertTrue(result.output().contains("HOST_PATH_ROUNDTRIP_OK"), "output: " + result.output());
            final ProjectContentSnapshot received = backedUpSnapshot.get();
            assertNotNull(received);
            assertEquals(Optional.of(modelFilePath), received.filePath());
            assertEquals("content-model-1", received.contentId());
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

    private static final class CountingTransactionService implements AuthoringTransactionService {
        private final AtomicInteger commitCount = new AtomicInteger();

        @Override
        public <T> AuthoringTransactionResult<T> execute(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            try {
                final T val = work.run();
                commitCount.incrementAndGet();
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "tx-" + commitCount.get(),
                        options.label(),
                        HistorySnapshot.unavailable(),
                        HistorySnapshot.unavailable(),
                        Optional.of("hist-" + commitCount.get()));
                return AuthoringTransactionResult.committed(val, receipt);
            } catch (Exception failure) {
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "tx-rb",
                        options.label(),
                        HistorySnapshot.unavailable(),
                        HistorySnapshot.unavailable(),
                        Optional.empty());
                return AuthoringTransactionResult.rolledBack(receipt, "tx.rolled_back");
            }
        }
    }

    private static class FakeFacade implements CubismFacade {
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
        private final List<Parameter> params;
        private final FakeParts parts;

        private FakeModel(final List<Parameter> params, final FakeParts parts) {
            this.params = params;
            this.parts = parts;
        }

        @Override
        public ModelId id() {
            return new ModelId("model-v2");
        }

        @Override
        public Parameters parameters() {
            return new Parameters() {
                @Override
                public List<Parameter> all() {
                    return params;
                }

                @Override
                public Parameter find(final ParameterId id) {
                    return params.stream()
                            .filter(p -> p.id().equals(id))
                            .findFirst()
                            .orElseThrow(() -> new NoSuchElementException(id.value()));
                }
            };
        }

        @Override
        public Drawables drawables() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Parts parts() {
            return parts;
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

    private static final class FakeParts implements Parts {
        private final List<MutablePart> parts = new CopyOnWriteArrayList<>();

        @Override
        public List<Part> all() {
            return List.copyOf(parts);
        }

        @Override
        public Part find(final PartId id) {
            return parts.stream()
                    .filter(p -> p.id().equals(id))
                    .map(Part.class::cast)
                    .findFirst()
                    .orElseThrow(() -> new NoSuchElementException(id.value()));
        }

        @Override
        public Part add(final PartId id) {
            final MutablePart created = new MutablePart(id);
            parts.add(created);
            return created;
        }

        @Override
        public Part add(final String name) {
            return add(new PartId(name));
        }

        @Override
        public Part add(final PartId id, final PartId parentId) {
            return add(id);
        }

        @Override
        public Part add(final String name, final PartId parentId) {
            return add(new PartId(name));
        }

        @Override
        public void remove(final Part part) {
            parts.removeIf(p -> p.id().equals(part.id()));
        }

        @Override
        public void remove(final PartId id) {
            parts.removeIf(p -> p.id().equals(id));
        }
    }

    private static final class MutablePart implements Part {
        private final PartId id;
        private volatile String name;
        private volatile float opacity = 1.0f;

        private MutablePart(final PartId id) {
            this.id = id;
            this.name = id.value();
        }

        @Override
        public PartId id() {
            return id;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public void setName(final String newName) {
            this.name = newName;
        }

        @Override
        public float getOpacity() {
            return opacity;
        }

        @Override
        public int parentIndex() {
            return -1;
        }

        @Override
        public void setOpacity(final float value) {
            this.opacity = value;
        }
    }

    private static final class MutableParameter implements Parameter {
        private final ParameterId id;
        private final String displayName;
        private final float min;
        private final float max;
        private final float def;
        private volatile float value;

        private MutableParameter(
                final String id,
                final String name,
                final float initial,
                final float min,
                final float max,
                final float def) {
            this.id = new ParameterId(id);
            this.displayName = name;
            this.value = initial;
            this.min = min;
            this.max = max;
            this.def = def;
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
            return def;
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

    @Test
    void backupObserveStreamProtocolAndEditOnlySessionWorkEndToEnd() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final byte[] smallBytes = "small-backup-payload-0123456789".getBytes(StandardCharsets.UTF_8);
        final byte[] largeBytes = new byte[20_000];
        for (int i = 0; i < largeBytes.length; i++) {
            largeBytes[i] = (byte) ((i * 31 + 7) & 0xFF);
        }
        final AtomicInteger smallCloseCount = new AtomicInteger();
        final AtomicInteger largeCloseCount = new AtomicInteger();
        final AtomicInteger leakedCloseCount = new AtomicInteger();
        final AtomicInteger discardCount = new AtomicInteger();

        final BackupArtifactHandle smallHandle = new BackupArtifactHandle() {
            @Override
            public BackupArtifact artifact() {
                return new BackupArtifact("small.cmo3", smallBytes.length, true);
            }

            @Override
            public long lastModifiedMillis() {
                return 1_700_000_000_000L;
            }

            @Override
            public InputStream openStream() {
                return new ByteArrayInputStream(smallBytes) {
                    @Override
                    public void close() {
                        smallCloseCount.incrementAndGet();
                    }
                };
            }

            @Override
            public void discard() {
                discardCount.incrementAndGet();
            }
        };

        final BackupArtifactHandle largeHandle = new BackupArtifactHandle() {
            private final AtomicInteger opens = new AtomicInteger();

            @Override
            public BackupArtifact artifact() {
                return new BackupArtifact("large.cmo3", largeBytes.length, false);
            }

            @Override
            public long lastModifiedMillis() {
                return 1_700_000_001_000L;
            }

            @Override
            public InputStream openStream() {
                final int call = opens.incrementAndGet();
                final AtomicInteger counter = call == 3 ? leakedCloseCount : largeCloseCount;
                return new ByteArrayInputStream(largeBytes) {
                    @Override
                    public void close() {
                        counter.incrementAndGet();
                    }
                };
            }

            @Override
            public void discard() {
                throw new IllegalStateException("Host-owned artifact cannot be discarded");
            }
        };

        final EditorAutoBackupService backupService = (EditorAutoBackupService) Proxy.newProxyInstance(
                EditorAutoBackupService.class.getClassLoader(),
                new Class<?>[] {EditorAutoBackupService.class},
                (proxy, method, args) -> {
                    if ("artifacts".equals(method.getName())) {
                        return List.of(smallHandle, largeHandle);
                    }
                    return null;
                });

        final EditSession fakeEditSession = (EditSession) Proxy.newProxyInstance(
                EditSession.class.getClassLoader(), new Class<?>[] {EditSession.class}, (proxy, method, args) -> {
                    if ("isOpen".equals(method.getName())) {
                        return Boolean.TRUE;
                    }
                    if ("document".equals(method.getName())) {
                        return new DocumentId("doc-edit-1");
                    }
                    return null;
                });

        final EditSessionService fakeEditService = (EditSessionService) Proxy.newProxyInstance(
                EditSessionService.class.getClassLoader(),
                new Class<?>[] {EditSessionService.class},
                (proxy, method, args) -> {
                    if ("isEditApproved".equals(method.getName())) {
                        return Boolean.TRUE;
                    }
                    if ("open".equals(method.getName())) {
                        return fakeEditSession;
                    }
                    return null;
                });

        final CubismFacade editCapableFacade = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(), new Class<?>[] {CubismFacade.class}, (proxy, method, args) -> {
                    if ("edit".equals(method.getName())) {
                        return fakeEditService;
                    }
                    if ("activeModel".equals(method.getName())) {
                        return Optional.empty();
                    }
                    if ("isHostPresent".equals(method.getName())) {
                        return Boolean.TRUE;
                    }
                    return null;
                });

        final List<String> callerPermissions = List.of(
                PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE,
                PermissionIds.TURBOISM_CUBISM_EDIT,
                PermissionIds.TURBOISM_CUBISM_MODEL_READ);

        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .cubism(editCapableFacade)
                .disposableScope(scope)
                .service(EditorAutoBackupService.class, backupService)
                .permissions(callerPermissions.stream()
                        .map(PythonBridgeProtocolV2ParityTest::perm)
                        .toList())
                .build();

        writeScript(
                "backup-stream-e2e",
                "v2.backup_stream_e2e",
                List.of(PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE),
                """
                from turboism import active_context, SdkInputStream
                from turboism.cubism.backup import EditorAutoBackupService

                ctx = active_context()
                svc = ctx.services().find(EditorAutoBackupService)
                assert svc is not None
                handles = svc.artifacts()
                assert len(handles) == 2
                small_h, large_h = handles[0], handles[1]
                assert small_h.file_name() == "small.cmo3"
                assert small_h.temporary() is True
                assert large_h.file_name() == "large.cmo3"
                assert large_h.size_bytes() == 20000

                # 1. Small inline chunked read + context-manager auto-close
                small_chunks = []
                with small_h.open_stream() as s:
                    assert isinstance(s, SdkInputStream)
                    while True:
                        part = s.read(10)
                        if not part:
                            break
                        small_chunks.append(part)
                assert s.closed is True
                assert b"".join(small_chunks) == b"small-backup-payload-0123456789"

                # 2. Large shared-memory multi-chunk read to EOF (> 4096 bytes per chunk)
                large_chunks = []
                with large_h.open_stream() as s_large:
                    while True:
                        part = s_large.read(6000)
                        if not part:
                            break
                        large_chunks.append(part)
                large_data = b"".join(large_chunks)
                assert len(large_data) == 20000
                expected = bytes(((i * 31 + 7) & 0xFF) for i in range(20000))
                assert large_data == expected

                # 3. read_all_bytes() over shared memory
                with large_h.open_stream() as s_all:
                    assert s_all.read_all_bytes() == expected

                # 4. discard() with only backup.observe permission
                small_h.discard()

                # 5. Intentionally leave a stream unclosed to verify deterministic cleanup on script exit
                _leaked = large_h.open_stream()
                assert _leaked.read(16) == expected[:16]
                print("BACKUP_STREAM_OK")
                """);

        writeScript("edit-only-e2e", "v2.edit_only_e2e", List.of(PermissionIds.TURBOISM_CUBISM_EDIT), """
                from turboism import active_context
                from turboism._runtime import SdkException
                from turboism.cubism.id import DocumentId

                ctx = active_context()
                edit_svc = ctx.cubism().edit()
                assert edit_svc.is_edit_approved(ctx) is True
                sess = edit_svc.open(ctx, DocumentId("doc-edit-1"))
                assert sess.is_open() is True
                assert sess.document().value == "doc-edit-1"

                denied = False
                try:
                    ctx.cubism().active_model()
                except SdkException as err:
                    denied = "PERMISSION" in err.code or "permission" in str(err).lower()
                assert denied is True
                print("EDIT_ONLY_OK")
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service = new RuntimeScriptService(home, context, scope, host, ignored -> {});

            final ScriptRunResult backupResult = service.run(
                            new ScriptRunRequest(new ScriptId("v2.backup_stream_e2e"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(20, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    backupResult.status(),
                    () -> "Backup stream script failed: " + backupResult.failure() + " / " + backupResult.output());
            assertTrue(backupResult.output().contains("BACKUP_STREAM_OK"), backupResult.output());
            assertEquals(1, smallCloseCount.get(), "Small stream must be closed once");
            assertEquals(2, largeCloseCount.get(), "Both large streams must be closed");
            assertEquals(1, discardCount.get(), "discard() must succeed with backup.observe");
            assertEquals(1, leakedCloseCount.get(), "Unclosed stream must be deterministically closed on script exit");

            final ScriptRunResult editResult = service.run(
                            new ScriptRunRequest(new ScriptId("v2.edit_only_e2e"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(20, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    editResult.status(),
                    () -> "Edit-only script failed: " + editResult.failure() + " / " + editResult.output());
            assertTrue(editResult.output().contains("EDIT_ONLY_OK"), editResult.output());
        } finally {
            scope.close();
        }
    }
}
