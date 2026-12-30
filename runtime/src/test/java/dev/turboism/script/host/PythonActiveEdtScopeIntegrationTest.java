package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.DefaultWorkBudgetPolicy;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.core.runtime.work.PluginWorkExecutorRegistry;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.CubismRuntimeSnapshot;
import dev.turboism.sdk.cubism.DocumentSnapshot;
import dev.turboism.sdk.cubism.ModelSnapshot;
import dev.turboism.sdk.cubism.ProjectSnapshot;
import dev.turboism.sdk.cubism.SelectionSnapshot;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.history.HistorySnapshot;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.id.RawImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import dev.turboism.sdk.cubism.model.AtlasTexture;
import dev.turboism.sdk.cubism.model.AuthorizedImageContent;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.ModelImageGroup;
import dev.turboism.sdk.cubism.model.ModelTextures;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.RawTexture;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionOptions;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionReceipt;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionResult;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionService;
import dev.turboism.sdk.cubism.transaction.AuthoringTransactionWork;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.UiScheduler;
import dev.turboism.test.fake.FakeModel;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.FakePluginPaths;
import dev.turboism.test.ui.RecordingUiHost;
import dev.turboism.ui.RuntimeUiScheduler;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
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
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * End-to-end integration tests verifying that Python plugins can issue mutating EDT-bound host RPCs
 * inside all 6 active EDT mutation scope methods ({@link AuthoringTransactionService#execute},
 * {@link AuthoringTransactionService#executeDryRun},
 * {@link AuthoringTransactionService#batchStoredSourceWrites}, {@link ModelTextures#withImageGroup},
 * {@link UiScheduler#callOnUiThread}, and {@link UiScheduler#runUiTeardown}), while passive host
 * EDT callbacks nested inside an active scope and {@code forbidsUiThread} methods remain strictly
 * protected.
 */
final class PythonActiveEdtScopeIntegrationTest {

    @TempDir
    Path home;

    @Test
    void activeEdtScopeMethodsAllowInterleavedMutationsAndNestedScopes() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final RuntimeScheduler scheduler = testScheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final var owner = broker.admit("test.active.edt.scopes");
        final DisposableScope scope = new DisposableScope();
        final List<String> permIds = List.of(
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                PermissionIds.TURBOISM_CUBISM_PARAMETER_READ,
                PermissionIds.TURBOISM_UI_STATUS_NOTIFY,
                PermissionIds.TURBOISM_FILE_WRITE);
        final List<PluginPermission> granted =
                permIds.stream().map(PythonActiveEdtScopeIntegrationTest::perm).toList();
        final PluginEventBus eventBus = new PluginEventBus(broker, owner.key(), PermissionChecker.from(granted));

        final RecordingParameter angleParam = new RecordingParameter("ParamAngleX", 2.0f, null);
        final RecordingParameter eyeParam = new RecordingParameter("ParamEyeLOpen", 0.5f, null);
        final RecordingModelTextures textures = new RecordingModelTextures();
        final FakeModel model = FakeModel.create().withTextures(textures);
        model.parameters.add(angleParam);
        model.parameters.add(eyeParam);

        final RecordingAuthoringTransactionService txService =
                new RecordingAuthoringTransactionService(List.of(angleParam, eyeParam));
        final CubismFacade facade = new SimpleCubismFacade(model, txService);
        final RecordingUiHost uiHost = new RecordingUiHost();
        final RuntimeUiScheduler uiScheduler = new RuntimeUiScheduler(scheduler, "test.active.edt.scopes");

        final Path dataDir = home.resolve("data/active-edt-scopes");
        final Path reportFile = dataDir.resolve("report.txt");
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(eventBus)
                .cubism(facade)
                .uiHost(uiHost)
                .uiScheduler(uiScheduler)
                .service(AuthoringTransactionService.class, txService)
                .paths(FakePluginPaths.of(dataDir))
                .permissions(granted)
                .build();

        final Path pluginDir = home.resolve("plugins/active-edt-scopes");
        Files.createDirectories(pluginDir);
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                from pathlib import Path
                from turboism import authoring_transaction
                from turboism.cubism.id import ParameterId
                from turboism.cubism.model import PhysicsSettings
                from turboism.cubism.transaction import AuthoringTransactionOptions, AuthoringTransactionService
                from turboism.ui import StatusNotification, UiHostCapabilityService

                REPORT = Path("__REPORT__")
                _ctx = None

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    tx = _ctx.services().require(AuthoringTransactionService)
                    model = _ctx.cubism().model().active()
                    angle = model.parameters().find(ParameterId("ParamAngleX"))
                    eye = model.parameters().find(ParameterId("ParamEyeLOpen"))
                    textures = model.textures()
                    ui_scheduler = _ctx.ui_scheduler()
                    ui_host = _ctx.services().require(UiHostCapabilityService)

                    # 1. execute() with interleaved read + write + nested batchStoredSourceWrites()
                    def _execute_work():
                        initial = angle.get_value()
                        angle.set_value(initial + 3.0)
                        mid = angle.get_value()

                        def _source_batch():
                            eye.set_value(eye.get_value() + 0.25)

                        tx.batch_stored_source_writes(_source_batch)
                        angle.set_value(mid + 5.0)
                        return f"{initial:.1f}->{mid:.1f}->{angle.get_value():.1f}:{eye.get_value():.2f}"

                    exec_res = tx.execute(AuthoringTransactionOptions.of("Execute Interleaved"), _execute_work)

                    # 2. executeDryRun() with interleaved read + write (rolled back by host)
                    def _dry_run_work():
                        before = angle.get_value()
                        angle.set_value(before + 15.0)
                        return f"dry:{before:.1f}->{angle.get_value():.1f}"

                    dry_res = tx.execute_dry_run(AuthoringTransactionOptions.of("Dry Run"), _dry_run_work)
                    after_dry = angle.get_value()

                    # 3. ModelTextures.withImageGroup() with mutating texture RPC
                    def _group_work():
                        textures.add_model_image_group("PyGroupA")

                    textures.with_image_group("PyGroupFolder", [], _group_work)

                    # 4. UiScheduler.callOnUiThread() with mutating UI + Cubism RPCs + TXB authoring_transaction
                    def _ui_call():
                        reg = ui_host.notify_status(
                            StatusNotification("py.ui.call", "INFO", "hello", StatusNotification.Presentation.NOTIFICATION)
                        )
                        with authoring_transaction("Nested TXB in UI Call"):
                            angle.set_value(angle.get_value() + 1.0)
                        reg.close()
                        ui_host.notify_status(
                            StatusNotification(
                                "py.ui.call.kept", "INFO", "kept", StatusNotification.Presentation.NOTIFICATION
                            )
                        )
                        return f"ui:{angle.get_value():.1f}"

                    ui_call_val = ui_scheduler.call_on_ui_thread(_ui_call, 2.0)

                    # 5. UiScheduler.runUiTeardown() synchronous path with mutating RPC + handle close
                    teardown_reg = ui_host.notify_status(
                        StatusNotification(
                            "py.ui.teardown", "INFO", "teardown", StatusNotification.Presentation.NOTIFICATION
                        )
                    )
                    def _ui_teardown():
                        angle.set_value(angle.get_value() + 2.0)
                        teardown_reg.close()

                    teardown_done = ui_scheduler.run_ui_teardown(_ui_teardown, 2.0)

                    # 6. forbidsUiThread (bakePhysics) must still be rejected inside an active EDT scope
                    bake_err_msg = ""
                    def _bake_check():
                        nonlocal bake_err_msg
                        try:
                            target = PhysicsSettings.PhysicsBakeTarget("doc", "scene", "track")
                            req = PhysicsSettings.PhysicsBakeRequest(
                                target,
                                None,
                                None,
                                set(),
                                set(),
                                None,
                                False,
                                PhysicsSettings.CurveMode.OPTIMAL_CURVE,
                                False,
                            )
                            model.bake_physics(req)
                        except Exception as err:
                            bake_err_msg = str(err)
                        return "checked"

                    tx.execute(AuthoringTransactionOptions.of("Bake Guard"), _bake_check)

                    lines = [
                        f"exec_outcome={exec_res.outcome.name}",
                        f"exec_val={exec_res.value}",
                        f"dry_outcome={dry_res.outcome.name}",
                        f"dry_val={dry_res.value}",
                        f"after_dry={after_dry:.1f}",
                        f"ui_call_val={ui_call_val}",
                        f"teardown_done={teardown_done}",
                        f"bake_blocked={'bake_physics_async' in bake_err_msg}",
                    ]
                    REPORT.write_text("\\n".join(lines), encoding="utf-8")

                def disable():
                    pass

                def shutdown():
                    pass
                """.replace("__REPORT__", reportFile.toString().replace("\\", "\\\\")));

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.active.edt.scopes", entry, "", Set.copyOf(permIds), context, scope);
            host.enablePlugin(session);
            owner.activate();

            final List<String> lines = Files.readAllLines(reportFile, StandardCharsets.UTF_8);
            assertTrue(lines.contains("exec_outcome=COMMITTED"), () -> "Unexpected report: " + lines);
            assertTrue(lines.contains("exec_val=2.0->5.0->10.0:0.75"), () -> "Unexpected report: " + lines);
            assertTrue(lines.contains("dry_outcome=NO_CHANGE"), () -> "Unexpected report: " + lines);
            assertTrue(lines.contains("dry_val=dry:10.0->25.0"), () -> "Unexpected report: " + lines);
            assertTrue(lines.contains("after_dry=10.0"), () -> "Dry run must roll back parameter value: " + lines);
            assertTrue(lines.contains("ui_call_val=ui:11.0"), () -> "Unexpected report: " + lines);
            assertTrue(lines.contains("teardown_done=True"), () -> "Unexpected report: " + lines);
            assertTrue(
                    lines.contains("bake_blocked=True"),
                    () -> "forbidsUiThread must still reject bakePhysics: " + lines);

            assertEquals(13.0f, angleParam.getValue(), 1e-4f);
            assertEquals(0.75f, eyeParam.getValue(), 1e-4f);
            assertEquals(1, txService.batchCount.get(), "batchStoredSourceWrites must execute inside execute()");
            assertTrue(txService.allCallbacksRanOnEdt.get(), "All transaction callbacks must execute on EDT");
            assertEquals(List.of("PyGroupA"), textures.addedGroups);
            assertEquals(List.of("PyGroupFolder"), textures.openedGroups);
            assertEquals(
                    1,
                    uiHost.notifications.size(),
                    "Teardown registration must be closed leaving only kept notification");
            assertEquals("py.ui.call.kept", uiHost.notifications.get(0).id());
        } finally {
            uiScheduler.close();
            scope.close();
        }
    }

    @Test
    void passiveEventNestedInsideActiveEdtScopeStillRejectsMutations() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final RuntimeScheduler scheduler = testScheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final var owner = broker.admit("test.active.then.passive.edt");
        final DisposableScope scope = new DisposableScope();
        final List<String> permIds = List.of(
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE,
                PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT,
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                PermissionIds.TURBOISM_CUBISM_PARAMETER_READ,
                PermissionIds.TURBOISM_FILE_WRITE);
        final List<PluginPermission> granted =
                permIds.stream().map(PythonActiveEdtScopeIntegrationTest::perm).toList();
        final PluginEventBus eventBus = new PluginEventBus(broker, owner.key(), PermissionChecker.from(granted));

        final RecordingParameter angleParam = new RecordingParameter("ParamAngleX", 4.0f, broker);
        final FakeModel model = FakeModel.create();
        model.parameters.add(angleParam);

        final RecordingAuthoringTransactionService txService =
                new RecordingAuthoringTransactionService(List.of(angleParam));
        final CubismFacade facade = new SimpleCubismFacade(model, txService);
        final Path dataDir = home.resolve("data/active-then-passive");
        final Path reportFile = dataDir.resolve("report.txt");
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(eventBus)
                .cubism(facade)
                .service(AuthoringTransactionService.class, txService)
                .paths(FakePluginPaths.of(dataDir))
                .permissions(granted)
                .build();

        final Path pluginDir = home.resolve("plugins/active-then-passive");
        Files.createDirectories(pluginDir);
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                from pathlib import Path
                from turboism import authoring_transaction, subscribe_event
                from turboism.cubism.event import ParameterValueEvent
                from turboism.cubism.id import ParameterId
                from turboism.cubism.transaction import AuthoringTransactionOptions, AuthoringTransactionService

                REPORT = Path("__REPORT__")
                _ctx = None
                _events = []

                @subscribe_event(ParameterValueEvent.Before)
                def on_param_before(event):
                    param = event.parameter
                    observed = param.get_value()
                    mut_err = ""
                    try:
                        param.set_value(999.0)
                    except Exception as err:
                        mut_err = str(err)
                    tx_err = ""
                    try:
                        with authoring_transaction("Blocked Nested Tx"):
                            param.set_value(888.0)
                    except Exception as err:
                        tx_err = str(err)
                    _events.append((observed, mut_err, tx_err))
                    event.set_value(event.value() + 1.0)

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    tx = _ctx.services().require(AuthoringTransactionService)
                    model = _ctx.cubism().model().active()
                    angle = model.parameters().find(ParameterId("ParamAngleX"))

                    def _work():
                        # Triggers synchronous ParameterValueEvent.Before on EDT while execute() is active
                        angle.set_value(10.0)
                        mid = angle.get_value()
                        # Subsequent write after passive listener returns must still succeed
                        angle.set_value(mid + 5.0)
                        return angle.get_value()

                    res = tx.execute(AuthoringTransactionOptions.of("Trigger Passive"), _work)
                    first_obs, first_mut_err, first_tx_err = _events[0]
                    lines = [
                        f"outcome={res.outcome.name}",
                        f"final={res.value:.1f}",
                        f"event_count={len(_events)}",
                        f"first_obs={first_obs:.1f}",
                        f"mut_blocked={'Nested EDT-bound host RPC' in first_mut_err}",
                        f"tx_blocked={'Nested EDT-bound host RPC' in first_tx_err}",
                    ]
                    REPORT.write_text("\\n".join(lines), encoding="utf-8")

                def disable():
                    pass

                def shutdown():
                    pass
                """.replace("__REPORT__", reportFile.toString().replace("\\", "\\\\")));

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.active.then.passive.edt", entry, "", Set.copyOf(permIds), context, scope);
            owner.activate();
            host.enablePlugin(session);

            final List<String> lines = Files.readAllLines(reportFile, StandardCharsets.UTF_8);
            assertTrue(lines.contains("outcome=COMMITTED"), () -> "Unexpected report: " + lines);
            // First set_value(10.0) -> +1.0 from Before listener = 11.0; second set_value(16.0) -> +1.0 = 17.0
            assertTrue(lines.contains("final=17.0"), () -> "Unexpected report: " + lines);
            assertTrue(lines.contains("event_count=2"), () -> "Unexpected report: " + lines);
            assertTrue(lines.contains("first_obs=4.0"), () -> "Unexpected report: " + lines);
            assertTrue(lines.contains("mut_blocked=True"), () -> "Passive listener must block set_value: " + lines);
            assertTrue(lines.contains("tx_blocked=True"), () -> "Passive listener must block TXB: " + lines);
            assertEquals(17.0f, angleParam.getValue(), 1e-4f);
        } finally {
            scope.close();
        }
    }

    @Test
    void deferredRunUiTeardownPreservesCallbackProxyAndAllowsMutationsOnEdtDrain() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final RuntimeScheduler scheduler = testScheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final var owner = broker.admit("test.deferred.teardown");
        final DisposableScope scope = new DisposableScope();
        final List<String> permIds = List.of(
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                PermissionIds.TURBOISM_CUBISM_PARAMETER_READ,
                PermissionIds.TURBOISM_FILE_WRITE);
        final List<PluginPermission> granted =
                permIds.stream().map(PythonActiveEdtScopeIntegrationTest::perm).toList();
        final PluginEventBus eventBus = new PluginEventBus(broker, owner.key(), PermissionChecker.from(granted));

        final RecordingParameter angleParam = new RecordingParameter("ParamAngleX", 1.0f, null);
        final FakeModel model = FakeModel.create();
        model.parameters.add(angleParam);
        final CubismFacade facade =
                new SimpleCubismFacade(model, new RecordingAuthoringTransactionService(List.of(angleParam)));

        final AtomicReference<Runnable> deferredCleanup = new AtomicReference<>();
        final CountDownLatch deferredQueued = new CountDownLatch(1);
        final UiScheduler deferringUiScheduler = new UiScheduler() {
            @Override
            public Registration runOnUiThread(final Runnable work) {
                SwingUtilities.invokeLater(work);
                return () -> {};
            }

            @Override
            public Registration runOnUiThreadLater(final Runnable work, final Duration delay) {
                SwingUtilities.invokeLater(work);
                return () -> {};
            }

            @Override
            public boolean runUiTeardown(final Runnable cleanup, final Duration timeout) {
                deferredCleanup.set(cleanup);
                deferredQueued.countDown();
                return false;
            }
        };

        final Path dataDir = home.resolve("data/deferred-teardown");
        final Path reportFile = dataDir.resolve("report.txt");
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(eventBus)
                .cubism(facade)
                .uiScheduler(deferringUiScheduler)
                .paths(FakePluginPaths.of(dataDir))
                .permissions(granted)
                .build();

        final Path pluginDir = home.resolve("plugins/deferred-teardown");
        Files.createDirectories(pluginDir);
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                from pathlib import Path
                from turboism.cubism.id import ParameterId

                REPORT = Path("__REPORT__")
                _ctx = None

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    model = _ctx.cubism().model().active()
                    angle = model.parameters().find(ParameterId("ParamAngleX"))

                    def _deferred_cleanup():
                        angle.set_value(42.0)
                        REPORT.write_text(f"ran:{angle.get_value():.1f}", encoding="utf-8")

                    immediate = _ctx.ui_scheduler().run_ui_teardown(_deferred_cleanup, 0.05)
                    assert immediate is False

                def disable():
                    pass

                def shutdown():
                    pass
                """.replace("__REPORT__", reportFile.toString().replace("\\", "\\\\")));

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.deferred.teardown", entry, "", Set.copyOf(permIds), context, scope);
            host.enablePlugin(session);
            owner.activate();

            assertTrue(deferredQueued.await(5, TimeUnit.SECONDS), "Deferred cleanup must be captured");
            final Runnable queued = deferredCleanup.get();
            assertNotNull(queued);
            assertFalse(Files.exists(reportFile), "Deferred cleanup must not have run yet");

            // Drain deferred cleanup later on Swing EDT; callback proxy must still be live in Python
            final AtomicReference<Throwable> drainErr = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    queued.run();
                } catch (Throwable err) {
                    drainErr.set(err);
                }
            });
            assertEquals(null, drainErr.get(), () -> "Deferred teardown failed: " + drainErr.get());
            assertEquals("ran:42.0", Files.readString(reportFile, StandardCharsets.UTF_8));
            assertEquals(42.0f, angleParam.getValue(), 1e-4f);
        } finally {
            scope.close();
        }
    }

    private static float publishParamBefore(
            final RuntimeEventBroker broker, final Parameter parameter, final float requestedValue) {
        return broker.publishRuntimeCancellableTransform(
                        ParameterValueEvent.Before.class,
                        requestedValue,
                        candidate -> {
                            final ParameterValueEvent.Before.Callback callback =
                                    ParameterValueEvent.Before.openCallback(parameter, requestedValue, candidate);
                            return new RuntimeEventBroker.TransformCallback() {
                                @Override
                                public EventBus.TurboismEvent event() {
                                    return callback.event();
                                }

                                @Override
                                public void close() {
                                    callback.close();
                                }
                            };
                        },
                        event -> ((ParameterValueEvent.Before) event).value())
                .value();
    }

    private static RuntimeScheduler testScheduler() {
        return new RuntimeScheduler(
                new DefaultWorkBudgetPolicy(),
                new PluginWorkExecutorRegistry(1, 8, ignored -> {}, Clock.systemUTC()),
                ignored -> {});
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

    private static final class RecordingParameter implements Parameter {
        private final ParameterId id;
        private final RuntimeEventBroker broker;
        private float value;

        private RecordingParameter(final String id, final float initialValue, final RuntimeEventBroker broker) {
            this.id = new ParameterId(id);
            this.value = initialValue;
            this.broker = broker;
        }

        @Override
        public ParameterId id() {
            return id;
        }

        @Override
        public Optional<String> name() {
            return Optional.of(id.value());
        }

        @Override
        public ParameterType type() {
            return ParameterType.NORMAL;
        }

        @Override
        public float getMinimumValue() {
            return -100.0f;
        }

        @Override
        public float getMaximumValue() {
            return 100.0f;
        }

        @Override
        public float getDefaultValue() {
            return 0.0f;
        }

        @Override
        public float getValue() {
            return value;
        }

        @Override
        public void setValue(final float newValue) {
            if (broker != null) {
                this.value = publishParamBefore(broker, this, newValue);
            } else {
                this.value = newValue;
            }
        }

        void restoreDirect(final float restoredValue) {
            this.value = restoredValue;
        }
    }

    private static final class RecordingAuthoringTransactionService implements AuthoringTransactionService {
        private final List<RecordingParameter> parameters;
        private final AtomicInteger seq = new AtomicInteger();
        final AtomicInteger batchCount = new AtomicInteger();
        final AtomicBoolean allCallbacksRanOnEdt = new AtomicBoolean(true);

        private RecordingAuthoringTransactionService(final List<RecordingParameter> parameters) {
            this.parameters = parameters;
        }

        @Override
        public <T> AuthoringTransactionResult<T> execute(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            if (!SwingUtilities.isEventDispatchThread()) {
                allCallbacksRanOnEdt.set(false);
            }
            final int id = seq.incrementAndGet();
            try {
                final T value = work.run();
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "tx-" + id,
                        options.label(),
                        HistorySnapshot.unavailable(),
                        HistorySnapshot.unavailable(),
                        Optional.of("hist-" + id));
                return AuthoringTransactionResult.committed(value, receipt);
            } catch (RuntimeException failure) {
                throw failure;
            } catch (Exception failure) {
                throw new IllegalStateException(failure);
            }
        }

        @Override
        public <T> AuthoringTransactionResult<T> executeDryRun(
                final AuthoringTransactionOptions options, final AuthoringTransactionWork<T> work) {
            if (!SwingUtilities.isEventDispatchThread()) {
                allCallbacksRanOnEdt.set(false);
            }
            final int id = seq.incrementAndGet();
            final List<Float> snapshot = new ArrayList<>(parameters.size());
            for (RecordingParameter param : parameters) {
                snapshot.add(param.getValue());
            }
            try {
                final T value = work.run();
                for (int i = 0; i < parameters.size(); i++) {
                    parameters.get(i).restoreDirect(snapshot.get(i));
                }
                final AuthoringTransactionReceipt receipt = new AuthoringTransactionReceipt(
                        "dry-" + id,
                        options.label(),
                        HistorySnapshot.unavailable(),
                        HistorySnapshot.unavailable(),
                        Optional.empty());
                return AuthoringTransactionResult.noChange(value, receipt);
            } catch (RuntimeException failure) {
                for (int i = 0; i < parameters.size(); i++) {
                    parameters.get(i).restoreDirect(snapshot.get(i));
                }
                throw failure;
            } catch (Exception failure) {
                for (int i = 0; i < parameters.size(); i++) {
                    parameters.get(i).restoreDirect(snapshot.get(i));
                }
                throw new IllegalStateException(failure);
            }
        }

        @Override
        public void batchStoredSourceWrites(final Runnable work) {
            if (!SwingUtilities.isEventDispatchThread()) {
                allCallbacksRanOnEdt.set(false);
            }
            batchCount.incrementAndGet();
            work.run();
        }
    }

    private static final class RecordingModelTextures implements ModelTextures {
        final List<String> openedGroups = new CopyOnWriteArrayList<>();
        final List<String> addedGroups = new CopyOnWriteArrayList<>();

        @Override
        public List<RawTexture> rawImages() {
            return List.of();
        }

        @Override
        public List<ModelImageGroup> modelImageGroups() {
            return List.of();
        }

        @Override
        public List<AtlasTexture> textureAtlases() {
            return List.of();
        }

        @Override
        public void addModelImageGroup(final String name) {
            assertTrue(SwingUtilities.isEventDispatchThread(), "addModelImageGroup must run on Swing EDT");
            addedGroups.add(name);
        }

        @Override
        public void removeModelImage(final ModelImageId id) {}

        @Override
        public TextureAtlasId addTextureAtlas(final String name, final int widthPixels, final int heightPixels) {
            return new TextureAtlasId("atlas-1");
        }

        @Override
        public void removeTextureAtlas(final TextureAtlasId id) {}

        @Override
        public void removeRawImage(final RawImageId id) {}

        @Override
        public void withImageGroup(
                final String groupName, final List<AuthorizedImageContent> images, final Runnable work) {
            assertTrue(SwingUtilities.isEventDispatchThread(), "withImageGroup must run on Swing EDT");
            openedGroups.add(groupName);
            work.run();
        }
    }

    private static final class SimpleCubismFacade implements CubismFacade {
        private final CubismModel model;
        private final AuthoringTransactionService txService;

        private SimpleCubismFacade(final CubismModel model, final AuthoringTransactionService txService) {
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
}
