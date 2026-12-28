package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.script.RuntimeScriptService;
import dev.turboism.script.gateway.ObjectHandleRegistry;
import dev.turboism.script.gateway.PythonSdkGatewaySession;
import dev.turboism.script.gateway.SdkDispatchTable;
import dev.turboism.script.gateway.SdkValueBridge;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.CubismServiceException;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ArtMeshId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.BlendMode;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawable;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectOperationException;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.TexturePixels;
import dev.turboism.sdk.cubism.service.query.HierarchyNode;
import dev.turboism.sdk.cubism.service.query.SelectionQueryService;
import dev.turboism.sdk.cubism.service.query.SelectionSummary;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.event.EventPriority;
import dev.turboism.sdk.event.PluginCustomEvent;
import dev.turboism.sdk.permission.CubismPermissionException;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.PluginLifecycleEvent;
import dev.turboism.sdk.script.ScriptId;
import dev.turboism.sdk.script.ScriptLanguage;
import dev.turboism.sdk.script.ScriptRunHandle;
import dev.turboism.sdk.script.ScriptRunRequest;
import dev.turboism.sdk.script.ScriptRunResult;
import dev.turboism.sdk.script.ScriptRunStatus;
import dev.turboism.test.action.RecordingActionRegistry;
import dev.turboism.test.plugin.FakePluginContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PythonSdkEndToEndIntegrationTest {

    @TempDir
    Path home;

    @Test
    void executesPythonSdkCallsSharedMemoryTransactionsAndAsyncCallbacksEndToEnd() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final FakeParameter paramAngleX = new FakeParameter("ParamAngleX", "Angle X", 0.0f, -30.0f, 30.0f, 0.0f);
        final FakeParameter paramEyeL = new FakeParameter("ParamEyeLOpen", "Eye L Open", 1.0f, 0.0f, 1.0f, 1.0f);
        final int width = 64;
        final int height = 64;
        final int[] argb = new int[width * height];
        for (int i = 0; i < argb.length; i++) {
            argb[i] = 0xFF000000 | (i & 0x00FFFFFF);
        }
        final TexturePixels pixels =
                new TexturePixels(width, height, argb, new double[] {64.0, 0.0, 0.0, 0.0, 64.0, 0.0});
        final Drawable drawable = fakeDrawable("ArtMeshHairFront", pixels);
        final FakeCubismModel fakeModel = new FakeCubismModel(List.of(paramAngleX, paramEyeL), List.of(drawable));
        final AtomicInteger txCount = new AtomicInteger();
        final List<String> txLabels = new CopyOnWriteArrayList<>();

        final AuthoringTransactionService txService = new AuthoringTransactionService() {
            @Override
            public <T> AuthoringTransactionResult<T> execute(
                    final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
                txCount.incrementAndGet();
                txLabels.add(options.label());
                try {
                    final T val = work.run();
                    final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                            "tx-1",
                            options.label(),
                            HistorySnapshot.unavailable(),
                            HistorySnapshot.unavailable(),
                            Optional.of("hist-entry-1"));
                    return AuthoringTransactionResult.committed(val, receipt);
                } catch (Exception failure) {
                    final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                            "tx-err",
                            options.label(),
                            HistorySnapshot.unavailable(),
                            HistorySnapshot.unavailable(),
                            Optional.empty());
                    return AuthoringTransactionResult.rolledBack(receipt, "tx.failed");
                }
            }
        };

        final CubismFacade facade = new FakeCubismFacade(fakeModel, txService);
        final ObservableEventBus eventBus = new ObservableEventBus();
        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final List<String> permissions = List.of(
                PermissionIds.TURBOISM_CUBISM_PROJECT_READ,
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                PermissionIds.TURBOISM_CUBISM_PARAMETER_READ,
                PermissionIds.TURBOISM_CUBISM_MESH_READ,
                PermissionIds.TURBOISM_ACTION_REGISTER,
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE);

        final DisposableScope pluginScope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .cubism(facade)
                .eventBus(eventBus)
                .actions(actions)
                .disposableScope(pluginScope)
                .service(AuthoringTransactionService.class, txService)
                .permissions(permissions.stream()
                        .map(PythonSdkEndToEndIntegrationTest::perm)
                        .toList())
                .build();

        writeScript("e2e-suite", "e2e.suite", permissions, """
                from turboism import active_context, authoring_transaction, script_args, SharedArrayView
                from turboism.action import Action
                from turboism.cubism.id import ArtMeshId, ParameterId
                from turboism.runtime import PluginLifecycleEvent

                ctx = active_context()
                args = script_args()
                assert args["target_angle"] == "15.5", f"unexpected args: {args}"

                # 1. Pythonic SDK navigation + Optional (T | None) + Record dataclass snapshots
                cubism = ctx.cubism()
                assert cubism.is_host_present() is True
                snap = cubism.runtime()
                assert snap.project is None

                model = cubism.model().active()
                assert model.id().value == "model-hero"

                params = model.parameters()
                p_angle = params.find_by_id("ParamAngleX")
                assert p_angle is not None
                assert p_angle.name() == "Angle X"
                assert params.find_by_id("DoesNotExist") is None

                # 2. Zero-copy shared memory (>4 KiB int[] raster)
                mesh = model.drawables().find(ArtMeshId("ArtMeshHairFront"))
                tex = mesh.texture_pixels()
                assert tex is not None
                assert tex.width == 64 and tex.height == 64
                if isinstance(tex.argb, SharedArrayView):
                    argb_list = tex.argb.to_list()
                else:
                    assert type(tex.argb).__name__ == "ndarray", f"expected SharedArrayView or ndarray, got {type(tex.argb)}"
                    argb_list = tex.argb.tolist()
                assert len(argb_list) == 4096
                assert (argb_list[42] & 0x00FFFFFF) == 42

                # 3. Deferred-commit authoring_transaction batching into 1 atomic Undo turn
                p_eye = params.find(ParameterId("ParamEyeLOpen"))
                with authoring_transaction("Batch Facial Pose") as tx:
                    p_angle.set_value(float(args["target_angle"]))
                    p_eye.set_value(0.25)
                assert tx.result is not None
                assert tx.result.outcome == "COMMITTED"
                assert abs(p_angle.get_value() - 15.5) < 1e-4
                assert abs(p_eye.get_value() - 0.25) < 1e-4

                # 4. Reverse Java -> Python callbacks (ActionRegistry & EventBus)
                ctx.actions().register(
                    "py.test.action",
                    Action.of("py.test.action", "Python Action", lambda act_ctx: None),
                )
                ctx.event_bus().subscribe(
                    PluginLifecycleEvent.On,
                    lambda ev: None,
                )

                print(f"READY:{p_angle.get_value():.2f}:{p_eye.get_value():.2f}:{len(argb_list)}")
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service =
                    new RuntimeScriptService(home, context, pluginScope, host, ignored -> {});
            assertTrue(service.isAvailable());
            assertEquals(1, service.list().size());
            assertEquals(ScriptLanguage.PYTHON, service.list().get(0).language());

            final ScriptRunHandle handle =
                    service.run(new ScriptRunRequest(new ScriptId("e2e.suite"), Map.of("target_angle", "15.5")));
            final ScriptRunResult result =
                    handle.completion().toCompletableFuture().get(20, TimeUnit.SECONDS);

            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    result.status(),
                    () -> "Script failed: " + result.failure() + " / output=" + result.output());
            assertTrue(result.output().contains("READY:15.50:0.25:4096"), result.output());

            assertEquals(15.5f, paramAngleX.getValue(), 1e-4f);
            assertEquals(0.25f, paramEyeL.getValue(), 1e-4f);
            assertEquals(1, txCount.get(), "Deferred transaction must execute in one atomic transaction turn");
            assertEquals(List.of("Batch Facial Pose"), txLabels);

            assertEquals(
                    0, host.handleRegistry().liveHandleCount(), "All execution handles must be released on completion");
        } finally {
            pluginScope.close();
        }
    }

    @Test
    void bindsKeywordAndMixedArgumentsOnOverloadedSdkMethodsEndToEnd() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final FakeParameter paramAngleX = new FakeParameter("ParamAngleX", "Angle X", 0.0f, -30.0f, 30.0f, 0.0f);
        final FakeParameter paramEyeL = new FakeParameter("ParamEyeLOpen", "Eye L Open", 1.0f, 0.0f, 1.0f, 1.0f);
        final FakeCubismModel fakeModel = new FakeCubismModel(List.of(paramAngleX, paramEyeL), List.of());
        final CubismFacade facade = new FakeCubismFacade(fakeModel, null);
        final List<String> customSubscriptions = new CopyOnWriteArrayList<>();
        final EventBus eventBus = new dev.turboism.test.event.RecordingEventBus() {
            @Override
            public Registration subscribeCustom(
                    final String providerId,
                    final String eventId,
                    final EventPriority priority,
                    final Consumer<PluginCustomEvent> listener) {
                customSubscriptions.add(providerId + ":" + eventId + ":" + priority.name());
                return () -> {};
            }
        };
        final List<String> registeredActions = new CopyOnWriteArrayList<>();
        final RecordingActionRegistry actions = new RecordingActionRegistry() {
            @Override
            public Registration register(final String id, final Action action) {
                registeredActions.add(id + ":" + action.label() + ":"
                        + action.defaultShortcut().orElse(""));
                return super.register(id, action);
            }
        };
        final List<String> permissions = List.of(
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_PARAMETER_READ,
                PermissionIds.TURBOISM_ACTION_REGISTER,
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE);

        final DisposableScope pluginScope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .cubism(facade)
                .eventBus(eventBus)
                .actions(actions)
                .disposableScope(pluginScope)
                .permissions(permissions.stream()
                        .map(PythonSdkEndToEndIntegrationTest::perm)
                        .toList())
                .build();

        writeScript("overload-kwargs-suite", "overload.kwargs", permissions, """
                from turboism import active_context
                from turboism.action import Action
                from turboism.cubism.id import ParameterId
                from turboism.event import EventPriority, EventThreadAffinity
                from turboism.runtime import PluginLifecycleEvent

                ctx = active_context()
                params = ctx.cubism().model().active().parameters()

                # 1. Same-arity same-name overloads disambiguated by runtime argument type on Java gateway
                p_str = params.find_by_id(id="ParamAngleX")
                assert p_str is not None and p_str.name() == "Angle X"
                p_id = params.find_by_id(id=ParameterId("ParamEyeLOpen"))
                assert p_id is not None and p_id.name() == "Eye L Open"

                # 2. Overloaded static method (Action.of): pure keyword and mixed positional + keyword
                a_kw = Action.of(handler=lambda act_ctx: None, label="Kw Action", id="py.kw.action")
                ctx.actions().register("py.kw.action", a_kw)
                a_mix = Action.of(
                    "py.mix.action",
                    "Mix Action",
                    handler=lambda act_ctx: None,
                    default_shortcut="Ctrl+Shift+K",
                )
                ctx.actions().register("py.mix.action", a_mix)

                # 3. Overloaded instance methods (EventBus.subscribe & subscribe_custom)
                bus = ctx.event_bus()
                r1 = bus.subscribe(listener=lambda ev: None, type=PluginLifecycleEvent.On)
                r2 = bus.subscribe(
                    PluginLifecycleEvent.On,
                    priority=EventPriority.HIGH,
                    listener=lambda ev: None,
                )
                r3 = bus.subscribe(
                    PluginLifecycleEvent.On,
                    EventPriority.LOW,
                    listener=lambda ev: None,
                )
                r4 = bus.subscribe(
                    type=PluginLifecycleEvent.On,
                    thread_affinity=EventThreadAffinity.ASYNC,
                    listener=lambda ev: None,
                )
                r5 = bus.subscribe_custom(
                    listener=lambda ev: None,
                    event_id="ping",
                    provider_id="py.test",
                )
                r6 = bus.subscribe_custom(
                    "py.test",
                    "ping",
                    priority=EventPriority.LOW,
                    listener=lambda ev: None,
                )
                for reg in (r1, r2, r3, r4, r5, r6):
                    reg.close()

                # 4. Diagnostic TypeError checks on invalid / duplicate / unmatched keyword arguments
                for bad_call, expected_fragment in [
                    (lambda: bus.subscribe(type=PluginLifecycleEvent.On, bogus=1), "unexpected keyword argument"),
                    (
                        lambda: bus.subscribe(PluginLifecycleEvent.On, type=PluginLifecycleEvent.On, listener=lambda ev: None),
                        "multiple values for argument",
                    ),
                    (lambda: bus.subscribe(type=PluginLifecycleEvent.On), "no matching overload"),
                ]:
                    try:
                        bad_call()
                        raise AssertionError(f"Expected TypeError containing {expected_fragment!r}")
                    except TypeError as exc:
                        assert expected_fragment in str(exc), f"Unexpected TypeError: {exc}"

                print("OVERLOAD_KWARGS_OK")
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service =
                    new RuntimeScriptService(home, context, pluginScope, host, ignored -> {});
            final ScriptRunHandle handle = service.run(new ScriptRunRequest(new ScriptId("overload.kwargs"), Map.of()));
            final ScriptRunResult result =
                    handle.completion().toCompletableFuture().get(20, TimeUnit.SECONDS);

            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    result.status(),
                    () -> "Script failed: " + result.failure() + " / output=" + result.output());
            assertTrue(result.output().contains("OVERLOAD_KWARGS_OK"), result.output());
            assertEquals(
                    List.of("py.kw.action:Kw Action:", "py.mix.action:Mix Action:Ctrl+Shift+K"), registeredActions);
            assertEquals(List.of("py.test:ping:NORMAL", "py.test:ping:LOW"), customSubscriptions);
            assertEquals(
                    0, host.handleRegistry().liveHandleCount(), "All execution handles must be released on completion");
        } finally {
            pluginScope.close();
        }
    }

    @Test
    void bridgesValueTypeReceiversTypedEnumsAndHydratedExceptionsEndToEnd() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final SelectionQueryService throwingSelectionService = new SelectionQueryService() {
            @Override
            public SelectionSummary currentSelection() throws CubismServiceException {
                throw new CubismServiceException("cubism.selection.unavailable", "No active selection");
            }

            @Override
            public List<ModelObjectId> selectedIds(final HierarchyNode.Kind kind) {
                throw new ModelObjectOperationException(
                        ModelObjectOperationException.Code.COMMITTED,
                        "Readback failed after commit",
                        null,
                        Optional.of(new ModelObjectReference(ModelObjectKind.ART_MESH, "ArtMeshHero")));
            }
        };

        final FakeCubismModel fakeModel = new FakeCubismModel(List.of(), List.of());
        final CubismFacade facade = new FakeCubismFacade(fakeModel, AuthoringTransactionService.unavailable());
        final List<String> permissions =
                List.of(PermissionIds.TURBOISM_CUBISM_PROJECT_READ, PermissionIds.TURBOISM_CUBISM_MODEL_READ);

        final DisposableScope pluginScope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .cubism(facade)
                .disposableScope(pluginScope)
                .service(SelectionQueryService.class, throwingSelectionService)
                .permissions(permissions.stream()
                        .map(PythonSdkEndToEndIntegrationTest::perm)
                        .toList())
                .build();

        writeScript("value-type-suite", "value.type.suite", permissions, """
                from turboism import active_context
                from turboism.cubism import CubismServiceException, DocumentKind, DocumentSnapshot
                from turboism.cubism.command import EditorCommand
                from turboism.cubism.guide import GuideOrientation
                from turboism.cubism.model import ModelObjectKind, ModelObjectOperationException
                from turboism.cubism.service.query import HierarchyNode, SelectionQueryService
                from turboism.ui import ProgressDialogRequest, UiHostColorMode, UiThemeTokens

                ctx = active_context()

                # 1. SdkRecord instance methods + Java validation errors
                req = ProgressDialogRequest("dlg-1", "Working", "Please wait")
                assert req.cancellable() is False
                req_cancel = req.with_cancel("Cancel", lambda: None)
                assert req_cancel.cancellable() is True
                assert req_cancel.cancel_label == "Cancel"

                validation_failed = False
                try:
                    ProgressDialogRequest("   ", "Working", "Please wait").cancellable()
                except Exception as exc:
                    validation_failed = True
                    assert "id" in str(exc).lower()
                assert validation_failed is True

                dark_tokens = UiThemeTokens.for_mode(UiHostColorMode.DARK)
                light_tokens = UiThemeTokens.for_mode(UiHostColorMode.LIGHT)
                assert dark_tokens.is_dark() is True
                assert light_tokens.is_dark() is False

                doc = DocumentSnapshot(
                    document_id="doc-1",
                    name="Hero",
                    relative_path="hero.cmo3",
                    file_path=None,
                    model=None,
                    kind=DocumentKind.MODEL,
                    content_id=None,
                    animation=None,
                )
                assert doc.is_model_document() is True

                # 2. SdkEnum isinstance + instance methods
                assert isinstance(EditorCommand.COPY, EditorCommand)
                assert EditorCommand.COPY.id() == "copy"
                assert EditorCommand.COPY.supports("5.0.00") is True
                assert abs(GuideOrientation.HORIZONTAL.base_angle_degrees() - 0.0) < 1e-6
                assert abs(GuideOrientation.VERTICAL.base_angle_degrees() - 90.0) < 1e-6

                # 3. Direct call on Unavailable sentinel enum constant resolves safely
                sentinel_raised = False
                try:
                    SelectionQueryService.Unavailable.INSTANCE.current_selection()
                except CubismServiceException as exc:
                    sentinel_raised = True
                    assert exc.code()
                assert sentinel_raised is True

                # 4. Hydrated typed SDK exceptions with .code(), .message(), .committed_reference()
                sel_svc = ctx.services().require(SelectionQueryService)
                caught_svc = False
                try:
                    sel_svc.current_selection()
                except CubismServiceException as exc:
                    caught_svc = True
                    assert exc.code() == "cubism.selection.unavailable"
                    assert exc.message() == "No active selection"
                assert caught_svc is True

                caught_op = False
                try:
                    sel_svc.selected_ids(HierarchyNode.Kind.ART_MESH)
                except ModelObjectOperationException as exc:
                    caught_op = True
                    assert isinstance(exc.code(), ModelObjectOperationException.Code)
                    assert exc.code() == ModelObjectOperationException.Code.COMMITTED
                    ref = exc.committed_reference()
                    assert ref is not None
                    assert ref.kind == ModelObjectKind.ART_MESH
                    assert ref.id == "ArtMeshHero"
                assert caught_op is True

                print("VALUE_TYPES_OK")
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service =
                    new RuntimeScriptService(home, context, pluginScope, host, ignored -> {});
            final ScriptRunHandle handle =
                    service.run(new ScriptRunRequest(new ScriptId("value.type.suite"), Map.of()));
            final ScriptRunResult result =
                    handle.completion().toCompletableFuture().get(20, TimeUnit.SECONDS);

            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    result.status(),
                    () -> "Script failed: " + result.failure() + " / output=" + result.output());
            assertTrue(result.output().contains("VALUE_TYPES_OK"), result.output());
            assertEquals(
                    0, host.handleRegistry().liveHandleCount(), "All execution handles must be released on completion");
        } finally {
            pluginScope.close();
        }
    }

    @Test
    void marshalsBigDecimalNumbersAndOutputStreamWritePngEndToEnd() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final FakeCubismModel fakeModel = new FakeCubismModel(List.of(), List.of());
        final CubismFacade facade = new FakeCubismFacade(fakeModel, AuthoringTransactionService.unavailable());
        final DisposableScope pluginScope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .cubism(facade)
                .disposableScope(pluginScope)
                .permissions(List.of())
                .build();

        writeScript("bigdecimal-outputstream-e2e", "bigdecimal.outputstream.e2e", List.of(), """
                import io
                from turboism.cubism.model import CubismExportTexture
                from turboism.json import Json

                # 1. Json.parse_object / parse_array return native Python int/float for BigDecimal numbers
                parsed = Json.parse_object(
                    '{"i": 42, "f1": 1.0, "pi": 3.14159, "neg0": -0.0, "sci": 1.5e-4, "huge": 1e25}'
                )
                assert type(parsed["i"]) is int and parsed["i"] == 42
                assert type(parsed["f1"]) is float and parsed["f1"] == 1.0
                assert type(parsed["pi"]) is float and abs(parsed["pi"] - 3.14159) < 1e-12
                assert type(parsed["neg0"]) is float and parsed["neg0"] == 0.0
                assert type(parsed["sci"]) is float and abs(parsed["sci"] - 1.5e-4) < 1e-15
                assert type(parsed["huge"]) is float and abs(parsed["huge"] - 1e25) < 1e13

                arr = Json.parse_array("[1, 2.5, -0.0, 99999999999999999999999999]")
                assert type(arr[0]) is int and arr[0] == 1
                assert type(arr[1]) is float and arr[1] == 2.5
                assert type(arr[2]) is float and arr[2] == 0.0
                assert type(arr[3]) is float and abs(arr[3] - 1e26) < 1e14

                # 2. CubismExportTexture.write_png(io.BytesIO()) streams valid PNG and leaves buffer open
                width, height = 4, 4
                pixels = [0xFFFF0000 if (i % 2 == 0) else 0xFF00FF00 for i in range(width * height)]
                tex = CubismExportTexture(width, height, pixels)
                expected_png = tex.encode_png(False)

                buf1 = io.BytesIO()
                tex.write_png(buf1)
                assert not buf1.closed, "write_png(output) must not close caller BytesIO"
                png1 = buf1.getvalue()
                assert png1.startswith(b"\\x89PNG\\r\\n\\x1a\\n")
                assert len(png1) > 24

                buf2 = io.BytesIO()
                tex.write_png(buf2, False)
                assert not buf2.closed, "write_png(output, allow_parallel_strips) must not close caller BytesIO"
                assert buf2.getvalue() == expected_png

                print("BIGDECIMAL_OUTPUTSTREAM_E2E_OK")
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service =
                    new RuntimeScriptService(home, context, pluginScope, host, ignored -> {});
            final ScriptRunHandle handle =
                    service.run(new ScriptRunRequest(new ScriptId("bigdecimal.outputstream.e2e"), Map.of()));
            final ScriptRunResult result =
                    handle.completion().toCompletableFuture().get(20, TimeUnit.SECONDS);

            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    result.status(),
                    () -> "Script failed: " + result.failure() + " / output=" + result.output());
            assertTrue(result.output().contains("BIGDECIMAL_OUTPUTSTREAM_E2E_OK"), result.output());
            assertEquals(
                    0, host.handleRegistry().liveHandleCount(), "All execution handles must be released on completion");
        } finally {
            pluginScope.close();
        }
    }

    @Test
    void enforcesDualPermissionIntersectionAndAsynchronousReverseCallbacks() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final FakeParameter paramAngleX = new FakeParameter("ParamAngleX", "Angle X", 0.0f, -30.0f, 30.0f, 0.0f);
        final FakeCubismModel fakeModel = new FakeCubismModel(List.of(paramAngleX), List.of());
        final CubismFacade facade = new FakeCubismFacade(fakeModel, AuthoringTransactionService.unavailable());
        final ObservableEventBus eventBus = new ObservableEventBus();
        final DisposableScope pluginScope = new DisposableScope();

        final PluginContext readOnlyCaller = FakePluginContext.builder()
                .cubism(facade)
                .eventBus(eventBus)
                .disposableScope(pluginScope)
                .permissions(List.of(
                        perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                        perm(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                        perm(PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE)))
                .build();

        writeScript(
                "escalate-write",
                "escalate.write",
                List.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ, PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                "print('should never run')");

        writeScript("unauthorized-write", "unauthorized.write", List.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ), """
                from turboism import active_context
                from turboism.permission import CubismPermissionException
                ctx = active_context()
                p = ctx.cubism().model().active().parameters().find_by_id("ParamAngleX")
                try:
                    p.set_value(12.0)
                    print("UNEXPECTED_SUCCESS")
                except CubismPermissionException as err:
                    print("DENIED_OK:" + err.code + ":" + str(err))
                """);

        writeScript(
                "async-event",
                "async.event",
                List.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE, PermissionIds.TURBOISM_PLUGIN_LIFECYCLE_OBSERVE),
                """
                import threading
                from turboism import active_context
                from turboism.runtime import PluginLifecycleEvent

                done = threading.Event()
                received = []

                def on_lifecycle(ev):
                    received.append(f"{ev.plugin_id}:{ev.admitted_generation}:{ev.phase.name}")
                    done.set()

                active_context().event_bus().subscribe(PluginLifecycleEvent.On, on_lifecycle)
                if done.wait(timeout=5.0):
                    print("EVENT_OK:" + received[0])
                else:
                    print("EVENT_TIMEOUT")
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service =
                    new RuntimeScriptService(home, readOnlyCaller, pluginScope, host, ignored -> {});

            final ScriptRunResult escalated = service.run(
                            new ScriptRunRequest(new ScriptId("escalate.write"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(10, TimeUnit.SECONDS);
            assertEquals(ScriptRunStatus.REJECTED, escalated.status());
            assertEquals(
                    "SCRIPT_CALLER_PERMISSION_DENIED",
                    escalated.failure().orElseThrow().code());

            final ScriptRunResult deniedWrite = service.run(
                            new ScriptRunRequest(new ScriptId("unauthorized.write"), Map.of()))
                    .completion()
                    .toCompletableFuture()
                    .get(15, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    deniedWrite.status(),
                    () -> "Unexpected failure: " + deniedWrite.failure() + " / " + deniedWrite.output());
            assertTrue(
                    deniedWrite.output().contains("DENIED_OK:SCRIPT_PERMISSION_DENIED:")
                            && deniedWrite.output().contains("turboism.cubism.model.write"),
                    deniedWrite.output());
            assertEquals(0.0f, paramAngleX.getValue(), 1e-4f);

            final ScriptRunHandle eventHandle =
                    service.run(new ScriptRunRequest(new ScriptId("async.event"), Map.of()));
            assertTrue(
                    eventBus.subscribedLatch.await(5, TimeUnit.SECONDS), "Python EventBus subscription must register");
            eventBus.publish(new PluginLifecycleEvent.On("demo.plugin", 7L, PluginLifecycleEvent.Phase.LOAD));

            final ScriptRunResult eventResult =
                    eventHandle.completion().toCompletableFuture().get(10, TimeUnit.SECONDS);
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    eventResult.status(),
                    () -> "Event script failed: " + eventResult.failure() + " / " + eventResult.output());
            assertTrue(eventResult.output().contains("EVENT_OK:demo.plugin:7:LOAD"), eventResult.output());
        } finally {
            pluginScope.close();
        }
    }

    @Test
    void runsFullLifecyclePythonPluginWithPersistentRepeatedCallbacksAndDeterministicTeardown() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final FakeParameter paramAngleX = new FakeParameter("ParamAngleX", "Angle X", 0.0f, -30.0f, 30.0f, 0.0f);
        final FakeCubismModel fakeModel = new FakeCubismModel(List.of(paramAngleX), List.of());
        final CubismFacade facade = new FakeCubismFacade(fakeModel, AuthoringTransactionService.unavailable());
        final RecordingActionRegistry actions = new RecordingActionRegistry();
        final List<String> perms = List.of(
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                PermissionIds.TURBOISM_CUBISM_PARAMETER_READ,
                PermissionIds.TURBOISM_ACTION_REGISTER);

        final Path classPluginDir = home.resolve("plugins/class-lifecycle");
        Files.createDirectories(classPluginDir);
        final Path classEntry = classPluginDir.resolve("main.py");
        Files.writeString(classEntry, """
                import gc
                from turboism.action import Action
                from turboism.cubism.id import ParameterId

                class DemoPyPlugin:
                    def init(self, ctx):
                        self.ctx = ctx
                        self.reg = None

                    def enable(self):
                        def on_bump(_act_ctx):
                            p = self.ctx.cubism().model().active().parameters().find(ParameterId("ParamAngleX"))
                            p.set_value(p.get_value() + 2.5)
                            gc.collect()
                        self.reg = self.ctx.actions().register(
                            "py.lifecycle.bump",
                            Action.of("py.lifecycle.bump", "Bump Angle X", on_bump),
                        )

                    def disable(self):
                        if self.reg is not None:
                            self.reg.close()
                            self.reg = None

                    def shutdown(self):
                        self.ctx = None
                """);

        final Path modPluginDir = home.resolve("plugins/func-lifecycle");
        Files.createDirectories(modPluginDir);
        final Path modEntry = modPluginDir.resolve("main.py");
        Files.writeString(modEntry, """
                from turboism.cubism.id import ParameterId
                _ctx = None

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    p = _ctx.cubism().model().active().parameters().find(ParameterId("ParamAngleX"))
                    p.set_value(1.0)

                def disable():
                    pass

                def shutdown():
                    global _ctx
                    _ctx = None
                """);

        final DisposableScope classScope = new DisposableScope();
        final DisposableScope modScope = new DisposableScope();
        final PluginContext classCtx = FakePluginContext.builder()
                .cubism(facade)
                .actions(actions)
                .disposableScope(classScope)
                .permissions(perms.stream()
                        .map(PythonSdkEndToEndIntegrationTest::perm)
                        .toList())
                .build();
        final PluginContext modCtx = FakePluginContext.builder()
                .cubism(facade)
                .actions(actions)
                .disposableScope(modScope)
                .permissions(perms.stream()
                        .map(PythonSdkEndToEndIntegrationTest::perm)
                        .toList())
                .build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            // 1. Module-level function entrypoint
            final PythonHostManager.PluginSession modSession =
                    host.initPlugin("test.py.mod", modEntry, "", java.util.Set.copyOf(perms), modCtx, modScope);
            host.enablePlugin(modSession);
            assertEquals(1.0f, paramAngleX.getValue(), 1e-4f);
            host.disablePlugin(modSession);
            host.shutdownPlugin(modSession);
            modScope.close();

            // 2. Class entrypoint with repeated reverse callbacks + forced GC between callbacks
            final PythonHostManager.PluginSession classSession = host.initPlugin(
                    "test.py.cls", classEntry, "DemoPyPlugin", java.util.Set.copyOf(perms), classCtx, classScope);
            host.enablePlugin(classSession);
            for (int i = 0; i < 3; i++) {
                actions.execute("py.lifecycle.bump");
                final float expected = 1.0f + (i + 1) * 2.5f;
                final long deadline = System.currentTimeMillis() + 5_000L;
                while (Math.abs(paramAngleX.getValue() - expected) > 1e-3f && System.currentTimeMillis() < deadline) {
                    Thread.sleep(25L);
                }
                assertEquals(expected, paramAngleX.getValue(), 1e-3f, "Callback #" + (i + 1) + " must succeed");
            }
            host.disablePlugin(classSession);
            host.shutdownPlugin(classSession);
            classScope.close();
            assertEquals(0, host.handleRegistry().liveHandleCount(), "All plugin handles must be released on teardown");
        } finally {
            modScope.close();
            classScope.close();
        }
    }

    @Test
    void verifiesStandalonePypiDistributionArtifactsAreGenerated() throws Exception {
        Path repoRoot = Path.of("").toAbsolutePath().normalize();
        if (repoRoot.getFileName() != null
                && "runtime".equals(repoRoot.getFileName().toString())) {
            repoRoot = repoRoot.getParent();
        }
        Path pypiRoot = repoRoot.resolve("build/python-sdk-dist");
        if (!Files.isDirectory(pypiRoot)) {
            try (var walk = Files.walk(repoRoot.resolve("build"), 4)) {
                pypiRoot = walk.filter(p -> "python-sdk-dist".equals(String.valueOf(p.getFileName())))
                        .findFirst()
                        .orElse(pypiRoot);
            }
        }
        assertTrue(Files.isDirectory(pypiRoot), "Standalone PyPI distribution must exist at " + pypiRoot);
        assertTrue(Files.isRegularFile(pypiRoot.resolve("pyproject.toml")));
        assertTrue(Files.isRegularFile(pypiRoot.resolve("README.md")));
        assertTrue(Files.isRegularFile(pypiRoot.resolve("src/turboism/py.typed")));
        assertTrue(Files.isRegularFile(pypiRoot.resolve("src/turboism/__init__.py")));
        assertTrue(Files.isRegularFile(pypiRoot.resolve("src/turboism/__init__.pyi")));
        final Path wheelDir = pypiRoot.resolve("dist");
        assertTrue(Files.isDirectory(wheelDir), "Standalone wheel dist dir must exist at " + wheelDir);
        final java.util.List<Path> wheels;
        try (var stream = Files.list(wheelDir)) {
            wheels = stream.filter(p -> p.getFileName().toString().startsWith("turboism_sdk-")
                            && p.getFileName().toString().endsWith("-py3-none-any.whl"))
                    .toList();
        }
        assertEquals(1, wheels.size(), "Expected exactly one turboism_sdk wheel under " + wheelDir);
        try (var zf = new java.util.zip.ZipFile(wheels.get(0).toFile())) {
            assertTrue(zf.getEntry("turboism/__init__.py") != null);
            assertTrue(zf.getEntry("turboism/__init__.pyi") != null);
            assertTrue(zf.getEntry("turboism/py.typed") != null);
            assertTrue(zf.stream().anyMatch(e -> e.getName().endsWith(".dist-info/METADATA")));
            assertTrue(zf.stream().anyMatch(e -> e.getName().endsWith(".dist-info/WHEEL")));
            assertTrue(zf.stream().anyMatch(e -> e.getName().endsWith(".dist-info/RECORD")));
        }
    }

    @Test
    void isolatesConflictingVendoredPackagesInPerPluginDedicatedWorkers() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final Path pluginADir = home.resolve("plugin-a");
        final Path vendorA = pluginADir.resolve("vendor");
        Files.createDirectories(vendorA.resolve("demo_dep"));
        Files.writeString(vendorA.resolve("demo_dep/__init__.py"), "VERSION = 1.0\n");
        final Path entryA = pluginADir.resolve("main.py");
        Files.writeString(entryA, """
                import demo_dep
                from turboism.cubism.id import ParameterId

                class PluginA:
                    def init(self, ctx):
                        self.ctx = ctx

                    def enable(self):
                        model = self.ctx.cubism().model().active()
                        model.parameters().find_by_id(ParameterId("ParamAngleX")).set_value(demo_dep.VERSION)

                    def disable(self):
                        pass

                    def shutdown(self):
                        self.ctx = None
                """);

        final Path pluginBDir = home.resolve("plugin-b");
        final Path vendorB = pluginBDir.resolve("vendor");
        Files.createDirectories(vendorB.resolve("demo_dep"));
        Files.writeString(vendorB.resolve("demo_dep/__init__.py"), "VERSION = 2.0\n");
        final Path entryB = pluginBDir.resolve("main.py");
        Files.writeString(entryB, """
                import demo_dep
                from turboism.cubism.id import ParameterId

                class PluginB:
                    def init(self, ctx):
                        self.ctx = ctx

                    def enable(self):
                        model = self.ctx.cubism().model().active()
                        model.parameters().find_by_id(ParameterId("ParamAngleY")).set_value(demo_dep.VERSION)

                    def disable(self):
                        pass

                    def shutdown(self):
                        self.ctx = None
                """);

        final Path shared1Dir = home.resolve("shared-1");
        Files.createDirectories(shared1Dir);
        final Path shared1Entry = shared1Dir.resolve("main.py");
        Files.writeString(shared1Entry, "def init(ctx): pass\ndef enable(): pass\n");

        final Path shared2Dir = home.resolve("shared-2");
        Files.createDirectories(shared2Dir);
        final Path shared2Entry = shared2Dir.resolve("main.py");
        Files.writeString(shared2Entry, "def init(ctx): pass\ndef enable(): pass\n");

        final FakeParameter paramX = new FakeParameter("ParamAngleX", "Angle X", 0.0f, -30.0f, 30.0f, 0.0f);
        final FakeParameter paramY = new FakeParameter("ParamAngleY", "Angle Y", 0.0f, -30.0f, 30.0f, 0.0f);
        final FakeCubismModel model = new FakeCubismModel(List.of(paramX, paramY), List.of());
        final FakeCubismFacade facade = new FakeCubismFacade(model, null);
        final List<String> perms = List.of(
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                PermissionIds.TURBOISM_CUBISM_PARAMETER_READ);

        final DisposableScope scopeA = new DisposableScope();
        final DisposableScope scopeB = new DisposableScope();
        final DisposableScope scopeS1 = new DisposableScope();
        final DisposableScope scopeS2 = new DisposableScope();
        final var permList =
                perms.stream().map(PythonSdkEndToEndIntegrationTest::perm).toList();
        final PluginContext ctxA = FakePluginContext.builder()
                .cubism(facade)
                .disposableScope(scopeA)
                .permissions(permList)
                .build();
        final PluginContext ctxB = FakePluginContext.builder()
                .cubism(facade)
                .disposableScope(scopeB)
                .permissions(permList)
                .build();
        final PluginContext ctxS1 = FakePluginContext.builder()
                .cubism(facade)
                .disposableScope(scopeS1)
                .permissions(permList)
                .build();
        final PluginContext ctxS2 = FakePluginContext.builder()
                .cubism(facade)
                .disposableScope(scopeS2)
                .permissions(permList)
                .build();

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final var s1 =
                    host.initPlugin("test.shared.1", shared1Entry, "", java.util.Set.copyOf(perms), ctxS1, scopeS1);
            final var s2 =
                    host.initPlugin("test.shared.2", shared2Entry, "", java.util.Set.copyOf(perms), ctxS2, scopeS2);
            assertTrue(
                    s1.workerGenerationId() != s2.workerGenerationId(),
                    "Each full-lifecycle plugin must run in its own dedicated worker");

            final var sessionA = host.initPlugin(
                    "test.vendor.a", entryA, "PluginA", java.util.Set.copyOf(perms), ctxA, scopeA, vendorA);
            final var sessionB = host.initPlugin(
                    "test.vendor.b", entryB, "PluginB", java.util.Set.copyOf(perms), ctxB, scopeB, vendorB);

            assertTrue(
                    sessionA.workerGenerationId() != s1.workerGenerationId(),
                    "Vendored plugin A must use its own dedicated worker");
            assertTrue(
                    sessionB.workerGenerationId() != s1.workerGenerationId(),
                    "Vendored plugin B must use its own dedicated worker");
            assertTrue(
                    sessionA.workerGenerationId() != sessionB.workerGenerationId(),
                    "Vendored plugins A and B must run in separate workers");

            host.enablePlugin(sessionA);
            host.enablePlugin(sessionB);
            assertEquals(1.0f, paramX.getValue(), 1e-4f, "Plugin A must import demo_dep 1.0");
            assertEquals(2.0f, paramY.getValue(), 1e-4f, "Plugin B must import demo_dep 2.0");

            host.disablePlugin(sessionA);
            host.shutdownPlugin(sessionA);
            scopeA.close();

            host.disablePlugin(sessionB);
            host.shutdownPlugin(sessionB);
            scopeB.close();

            host.shutdownPlugin(s1);
            host.shutdownPlugin(s2);
            scopeS1.close();
            scopeS2.close();
            assertEquals(0, host.handleRegistry().liveHandleCount());
        } finally {
            scopeA.close();
            scopeB.close();
            scopeS1.close();
            scopeS2.close();
        }
    }

    @Test
    void rejectsUnresolvedOrMismatchedGatewaySessionAndUnwrapsAsyncOutsideUiThread() throws Exception {
        final ExecutorService fakeEdt = Executors.newSingleThreadExecutor();
        final DisposableScope scope = new DisposableScope();
        try {
            final dev.turboism.sdk.ui.UiScheduler singleThreadUi = new dev.turboism.sdk.ui.UiScheduler() {
                @Override
                public Registration runOnUiThread(final Runnable work) {
                    final var future = fakeEdt.submit(work);
                    return () -> future.cancel(false);
                }

                @Override
                public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                    return runOnUiThread(work);
                }
            };
            final PluginContext context = FakePluginContext.builder()
                    .uiScheduler(singleThreadUi)
                    .disposableScope(scope)
                    .permissions(List.of(perm(PermissionIds.TURBOISM_EVENT_SUBSCRIBE)))
                    .build();

            final ObjectHandleRegistry registry = new ObjectHandleRegistry();
            registry.openBucket("owner-async", scope);
            final SdkDispatchTable asyncDispatcher = new SdkDispatchTable() {
                @Override
                public Object invoke(
                        final int methodId,
                        final Object receiver,
                        final Object[] wireArgs,
                        final SdkValueBridge bridge) {
                    final CompletableFuture<String> deferred = new CompletableFuture<>();
                    // Complete on the same UI thread; unwrapping inside runOnUiThread would self-deadlock.
                    singleThreadUi.runOnUiThread(() -> deferred.complete("edt-async-ok"));
                    return deferred;
                }

                @Override
                public int resolveMethodId(
                        final String ownerBinaryName,
                        final String memberName,
                        final Object[] wireArgs,
                        final SdkValueBridge bridge) {
                    return -1;
                }

                @Override
                public String memberName(final int methodId) {
                    return "asyncUiOp";
                }

                @Override
                public boolean requiresUiThread(final int methodId) {
                    return true;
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

            final CompletableFuture<Object> pushedResult = new CompletableFuture<>();
            final PythonSdkGatewaySession.CallbackSender futureSender = new PythonSdkGatewaySession.CallbackSender() {
                @Override
                public void sendAsyncCallback(
                        final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

                @Override
                public void sendFutureCompleted(
                        final long futureHandleId,
                        final boolean ok,
                        final Object wireValue,
                        final Map<String, Object> wireError) {
                    if (ok) {
                        pushedResult.complete(wireValue);
                    } else {
                        pushedResult.completeExceptionally(new RuntimeException(String.valueOf(wireError)));
                    }
                }
            };
            final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                    "owner-async",
                    context,
                    java.util.Set.of(PermissionIds.TURBOISM_EVENT_SUBSCRIBE),
                    registry,
                    asyncDispatcher,
                    null,
                    futureSender,
                    Duration.ofSeconds(3));
            final Object result = session.handleInvoke(1, null, List.of());
            assertTrue(result instanceof Map<?, ?>, "CompletionStage must return a non-blocking $fut envelope");
            final Map<?, ?> futMap = (Map<?, ?>) result;
            assertTrue(futMap.containsKey("$fut"), "Expected $fut handle in envelope: " + futMap);
            final Object resolvedValue =
                    Boolean.TRUE.equals(futMap.get("done")) ? futMap.get("v") : pushedResult.get(3, TimeUnit.SECONDS);
            assertEquals("edt-async-ok", resolvedValue);

            final AutoCloseable unauthorizedCubism = (AutoCloseable) java.lang.reflect.Proxy.newProxyInstance(
                    CubismFacade.class.getClassLoader(),
                    new Class<?>[] {CubismFacade.class, AutoCloseable.class},
                    (proxy, method, args) -> null);
            final long cubismHandle =
                    registry.register("owner-async", unauthorizedCubism, CubismFacade.class.getName());
            assertThrows(
                    CubismPermissionException.class,
                    () -> session.handleOverload(CubismFacade.class.getName(), "close", cubismHandle, List.of()));

            final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
            try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
                assertNull(host.resolveGatewaySession(null, Map.of("t", "TXB")));
                assertNull(host.resolveGatewaySession(null, Map.of("t", "INV", "owner", "exec:unknown")));
            }
        } finally {
            scope.close();
            fakeEdt.shutdownNow();
        }
    }

    @Test
    void cancelsOneConcurrentScriptCooperativelyWithoutDisruptingPeerScript() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final DisposableScope pluginScope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(pluginScope)
                .permissions(List.of())
                .build();

        writeScript("long-sleep", "cancel.slow", List.of(), """
                import time
                for _ in range(200):
                    time.sleep(0.05)
                print("UNEXPECTED_FINISH")
                """);
        writeScript("quick-peer", "cancel.fast", List.of(), """
                import time
                time.sleep(0.3)
                print("PEER_OK")
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service =
                    new RuntimeScriptService(home, context, pluginScope, host, ignored -> {});

            final ScriptRunHandle slow = service.run(new ScriptRunRequest(new ScriptId("cancel.slow"), Map.of()));
            final ScriptRunHandle fast = service.run(new ScriptRunRequest(new ScriptId("cancel.fast"), Map.of()));

            Thread.sleep(150L);
            assertTrue(slow.cancel());

            final ScriptRunResult slowResult =
                    slow.completion().toCompletableFuture().get(10, TimeUnit.SECONDS);
            final ScriptRunResult fastResult =
                    fast.completion().toCompletableFuture().get(10, TimeUnit.SECONDS);

            assertEquals(ScriptRunStatus.CANCELLED, slowResult.status());
            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    fastResult.status(),
                    () -> "Peer script failed: " + fastResult.failure() + " / " + fastResult.output());
            assertTrue(fastResult.output().contains("PEER_OK"), fastResult.output());
        } finally {
            pluginScope.close();
        }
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

    private static final class ObservableEventBus extends dev.turboism.test.event.RecordingEventBus {
        final CountDownLatch subscribedLatch = new CountDownLatch(1);

        @Override
        public <T extends EventBus.TurboismEvent> Registration subscribe(
                final Class<T> type, final Consumer<T> listener) {
            final Registration reg = super.subscribe(type, listener);
            subscribedLatch.countDown();
            return reg;
        }
    }

    private static final class FakeCubismFacade implements CubismFacade {
        private final FakeCubismModel model;
        private final AuthoringTransactionService transactions;

        private FakeCubismFacade(final FakeCubismModel model, final AuthoringTransactionService transactions) {
            this.model = model;
            this.transactions = transactions;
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
        public boolean isHostPresent() {
            return true;
        }

        @Override
        public CubismModelAccess model() {
            return () -> model;
        }

        @Override
        public AuthoringTransactionService authoringTransactions() {
            return transactions;
        }
    }

    private static final class FakeCubismModel implements CubismModel {
        private final Map<ParameterId, Parameter> params = new LinkedHashMap<>();
        private final Map<ArtMeshId, Drawable> drawables = new LinkedHashMap<>();

        private FakeCubismModel(final List<FakeParameter> parameters, final List<Drawable> meshList) {
            for (FakeParameter p : parameters) {
                params.put(p.id(), p);
            }
            for (Drawable d : meshList) {
                drawables.put(d.id(), d);
            }
        }

        @Override
        public ModelId id() {
            return new ModelId("model-hero");
        }

        @Override
        public Parameters parameters() {
            return new Parameters() {
                @Override
                public List<Parameter> all() {
                    return new ArrayList<>(params.values());
                }

                @Override
                public Parameter find(final ParameterId id) {
                    final Parameter found = params.get(id);
                    if (found == null) {
                        throw new NoSuchElementException("Missing parameter: " + id);
                    }
                    return found;
                }
            };
        }

        @Override
        public Parts parts() {
            throw new UnsupportedOperationException();
        }

        @Override
        public Drawables drawables() {
            return new Drawables() {
                @Override
                public List<Drawable> all() {
                    return new ArrayList<>(drawables.values());
                }

                @Override
                public Drawable find(final ArtMeshId id) {
                    final Drawable found = drawables.get(id);
                    if (found == null) {
                        throw new NoSuchElementException("Missing drawable: " + id);
                    }
                    return found;
                }
            };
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

    private static final class FakeParameter implements Parameter {
        private final ParameterId id;
        private final String displayName;
        private volatile float value;
        private final float min;
        private final float max;
        private final float def;

        private FakeParameter(
                final String id,
                final String displayName,
                final float value,
                final float min,
                final float max,
                final float def) {
            this.id = new ParameterId(id);
            this.displayName = displayName;
            this.value = value;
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
        public float getValue() {
            return value;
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
        public void setValue(final float next) {
            this.value = next;
        }
    }

    private static Drawable fakeDrawable(final String id, final TexturePixels pixels) {
        final ArtMeshId meshId = new ArtMeshId(id);
        return (Drawable) java.lang.reflect.Proxy.newProxyInstance(
                Drawable.class.getClassLoader(),
                new Class<?>[] {Drawable.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> meshId;
                    case "texturePixels" -> Optional.of(pixels);
                    case "blendMode" -> BlendMode.NORMAL;
                    case "getOpacity" -> 1.0f;
                    case "drawOrder" -> 500;
                    case "renderOrder" -> 10;
                    case "textureIndex", "parentPartIndex", "parentDeformerIndex" -> 0;
                    case "constantFlag", "dynamicFlag" -> (byte) 0;
                    case "toString" -> "FakeDrawable[" + id + "]";
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "equals" -> proxy == (args != null && args.length > 0 ? args[0] : null);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
