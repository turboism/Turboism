package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.script.gateway.GeneratedSdkDispatcher;
import dev.turboism.script.gateway.ObjectHandleRegistry;
import dev.turboism.script.gateway.PythonSdkGatewaySession;
import dev.turboism.script.gateway.SdkDispatchTable;
import dev.turboism.script.gateway.SdkValueBridge;
import dev.turboism.sdk.config.ConfigDocument;
import dev.turboism.sdk.config.ConfigMigration;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.event.EventBus;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.ui.ChoiceDialogOption;
import dev.turboism.sdk.ui.ChoiceDialogRefresher;
import dev.turboism.sdk.ui.settings.SettingsChangeDecision;
import dev.turboism.sdk.ui.settings.SettingsChangeValidator;
import dev.turboism.test.plugin.FakePluginContext;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PythonCallbackProtocolParityTest {

    @TempDir
    Path home;

    @Test
    void synchronousBeforeAndCancellableEventsExecuteWithPriorityAndAutoLifecycle() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final RuntimeScheduler scheduler = testScheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final var owner = broker.admit("test.event.parity");
        final DisposableScope scope = new DisposableScope();
        final List<String> permIds = List.of(
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_CONFIG_PLUGIN_WRITE,
                PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE,
                PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT,
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_PARAMETER_READ);
        final List<PluginPermission> granted =
                permIds.stream().map(PythonCallbackProtocolParityTest::perm).toList();
        final PluginEventBus eventBus =
                new PluginEventBus(broker, owner.key(), dev.turboism.permissions.PermissionChecker.from(granted));
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(eventBus)
                .permissions(granted)
                .build();

        final Path pluginDir = home.resolve("plugins/event-parity");
        Files.createDirectories(pluginDir);
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                from turboism import EventPriority, register_event_subscribers, subscribe_event
                from turboism.config import PluginConfigChangedEvent
                from turboism.cubism.event import ParameterValueEvent

                assert callable(register_event_subscribers)

                order = []

                @subscribe_event(ParameterValueEvent.Before, priority=EventPriority.HIGHEST)
                def on_param_before_high(event):
                    order.append("high")
                    event.set_value(event.value() + 10.0)

                @subscribe_event(ParameterValueEvent.Before, priority=EventPriority.LOWEST)
                def on_param_before_low(event):
                    order.append("low")
                    event.set_value(event.value() * 2.0)

                @subscribe_event(PluginConfigChangedEvent.Before)
                def on_config_before(event):
                    if event.document_path() == "blocked.json":
                        event.cancel("Blocked by Python plugin")

                def init(ctx):
                    pass

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.event.parity", entry, "", Set.copyOf(permIds), context, scope);
            assertTrue(
                    session.subscribedEventTypes().contains(ParameterValueEvent.Before.class.getName()),
                    () -> "Expected ParameterValueEvent.Before in " + session.subscribedEventTypes());
            assertTrue(
                    session.subscribedEventTypes().contains(PluginConfigChangedEvent.Before.class.getName()),
                    () -> "Expected PluginConfigChangedEvent.Before in " + session.subscribedEventTypes());

            host.enablePlugin(session);
            owner.activate();

            // 1. Synchronous ParameterValueEvent.Before with CallbackScope thread-confinement + priority ordering:
            // Initial 5.0 -> HIGHEST (+10 => 15.0) -> LOWEST (*2 => 30.0)
            final Parameter stubParam = new StubParameter("ParamAngleX", 5.0f);
            final float transformed = publishParamBefore(broker, stubParam, 5.0f);
            assertEquals(30.0f, transformed, 1e-4f);

            // 2. Also verify ParameterValueEvent.Before works when published on Swing EDT
            final AtomicReference<Float> edtValue = new AtomicReference<>();
            final AtomicReference<Throwable> edtErr = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    edtValue.set(publishParamBefore(broker, stubParam, 2.0f));
                } catch (Throwable t) {
                    edtErr.set(t);
                }
            });
            assertEquals(null, edtErr.get());
            assertEquals(24.0f, edtValue.get(), 1e-4f);

            // 3. Synchronous CancellableEvent (PluginConfigChangedEvent.Before)
            final Optional<String> blockedReason = broker.publishRuntimeCancellable(
                    PluginConfigChangedEvent.Before.class,
                    () -> new PluginConfigChangedEvent.Before("test.event.parity", "blocked.json", Optional.of("k")));
            assertEquals(Optional.of("Blocked by Python plugin"), blockedReason);

            final Optional<String> allowedReason = broker.publishRuntimeCancellable(
                    PluginConfigChangedEvent.Before.class,
                    () -> new PluginConfigChangedEvent.Before("test.event.parity", "ok.json", Optional.of("k")));
            assertTrue(allowedReason.isEmpty());

            // 4. Disable must automatically unsubscribe all @subscribe_event handlers
            host.disablePlugin(session);
            final float afterDisable = publishParamBefore(broker, stubParam, 5.0f);
            assertEquals(5.0f, afterDisable, 1e-4f, "Disabled plugin must no longer intercept events");

            host.shutdownPlugin(session);
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void allFourBeforeVetoEventsPropagateCancelReasonAndRejectPostCloseInPython() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final RuntimeScheduler scheduler = testScheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final var owner = broker.admit("test.event.before-veto.parity");
        final DisposableScope scope = new DisposableScope();
        final List<String> permIds = List.of(
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_CUBISM_PROJECT_INTERCEPT,
                PermissionIds.TURBOISM_CUBISM_EDITOR_INTERCEPT,
                PermissionIds.TURBOISM_CUBISM_BACKUP_INTERCEPT,
                PermissionIds.TURBOISM_ACTION_INVOCATION_INTERCEPT,
                PermissionIds.TURBOISM_ACTION_INVOCATION_OBSERVE);
        final List<PluginPermission> granted =
                permIds.stream().map(PythonCallbackProtocolParityTest::perm).toList();
        final PluginEventBus eventBus =
                new PluginEventBus(broker, owner.key(), dev.turboism.permissions.PermissionChecker.from(granted));
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(eventBus)
                .permissions(granted)
                .build();

        final Path pluginDir = home.resolve("plugins/before-veto-parity");
        Files.createDirectories(pluginDir);
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                from turboism import subscribe_event
                from turboism.action import ActionInvocationEvent
                from turboism.cubism.backup import BackupLifecycleEvent
                from turboism.cubism.event import EditorExitEvent, ProjectFileLifecycleEvent

                leaked = {}
                post_close_errors = {}

                @subscribe_event(ProjectFileLifecycleEvent.BeforeVeto)
                def on_project_veto(event):
                    leaked["project"] = event
                    if event.operation().display_name == "BlockedModel":
                        event.cancel("project veto from python")

                @subscribe_event(EditorExitEvent.BeforeVeto)
                def on_editor_exit_veto(event):
                    leaked["editor"] = event
                    if event.editor().host_version == "blocked-host":
                        event.cancel("editor exit veto from python")

                @subscribe_event(BackupLifecycleEvent.BeforeVeto)
                def on_backup_veto(event):
                    leaked["backup"] = event
                    if event.trigger() == "backupBlocked":
                        event.cancel("backup veto from python")

                @subscribe_event(ActionInvocationEvent.BeforeVeto)
                def on_action_veto(event):
                    leaked["action"] = event
                    if event.invocation().action_id == "act.blocked":
                        event.cancel("action veto from python")

                def init(ctx):
                    pass

                def enable():
                    pass

                def disable():
                    for key, evt in leaked.items():
                        try:
                            evt.cancel("late cancel after close")
                            post_close_errors[key] = "NO_ERROR"
                        except Exception as exc:
                            post_close_errors[key] = str(exc)
                    for key in ("project", "editor", "backup", "action"):
                        err = post_close_errors.get(key, "")
                        if "IllegalStateException" not in err and "callback scope" not in err:
                            raise RuntimeError(f"Expected IllegalStateException for {key}, got: {err}")

                def shutdown():
                    pass
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.event.before-veto.parity", entry, "", Set.copyOf(permIds), context, scope);
            host.enablePlugin(session);
            owner.activate();

            // 1. ProjectFileLifecycleEvent.BeforeVeto (vetoed + allowed)
            final var blockedProjectOp = new dev.turboism.sdk.cubism.ProjectFileOperation(
                    dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                    dev.turboism.sdk.cubism.ProjectFileOperationType.SAVE,
                    Optional.empty(),
                    "BlockedModel",
                    Optional.empty());
            final var allowedProjectOp = new dev.turboism.sdk.cubism.ProjectFileOperation(
                    dev.turboism.sdk.cubism.ProjectContentKind.MODEL,
                    dev.turboism.sdk.cubism.ProjectFileOperationType.SAVE,
                    Optional.empty(),
                    "AllowedModel",
                    Optional.empty());
            assertEquals(
                    Optional.of("project veto from python"),
                    broker.publishRuntimeCancellableScoped(
                            dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.BeforeVeto.class, () -> {
                                final var cb =
                                        dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.BeforeVeto.openCallback(
                                                blockedProjectOp);
                                return new RuntimeEventBroker.CancellableCallback() {
                                    @Override
                                    public dev.turboism.sdk.event.CancellableEvent event() {
                                        return cb.event();
                                    }

                                    @Override
                                    public void close() {
                                        cb.close();
                                    }
                                };
                            }));
            assertTrue(broker.publishRuntimeCancellableScoped(
                            dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.BeforeVeto.class, () -> {
                                final var cb =
                                        dev.turboism.sdk.cubism.event.ProjectFileLifecycleEvent.BeforeVeto.openCallback(
                                                allowedProjectOp);
                                return new RuntimeEventBroker.CancellableCallback() {
                                    @Override
                                    public dev.turboism.sdk.event.CancellableEvent event() {
                                        return cb.event();
                                    }

                                    @Override
                                    public void close() {
                                        cb.close();
                                    }
                                };
                            })
                    .isEmpty());

            // 2. EditorExitEvent.BeforeVeto (vetoed + allowed)
            final var blockedEditor =
                    new dev.turboism.sdk.cubism.EditorLifecycleSnapshot("blocked-host", java.time.Instant.EPOCH);
            final var allowedEditor =
                    new dev.turboism.sdk.cubism.EditorLifecycleSnapshot("allowed-host", java.time.Instant.EPOCH);
            assertEquals(
                    Optional.of("editor exit veto from python"),
                    broker.publishRuntimeCancellableScoped(
                            dev.turboism.sdk.cubism.event.EditorExitEvent.BeforeVeto.class, () -> {
                                final var cb = dev.turboism.sdk.cubism.event.EditorExitEvent.BeforeVeto.openCallback(
                                        blockedEditor);
                                return new RuntimeEventBroker.CancellableCallback() {
                                    @Override
                                    public dev.turboism.sdk.event.CancellableEvent event() {
                                        return cb.event();
                                    }

                                    @Override
                                    public void close() {
                                        cb.close();
                                    }
                                };
                            }));
            assertTrue(broker.publishRuntimeCancellableScoped(
                            dev.turboism.sdk.cubism.event.EditorExitEvent.BeforeVeto.class, () -> {
                                final var cb = dev.turboism.sdk.cubism.event.EditorExitEvent.BeforeVeto.openCallback(
                                        allowedEditor);
                                return new RuntimeEventBroker.CancellableCallback() {
                                    @Override
                                    public dev.turboism.sdk.event.CancellableEvent event() {
                                        return cb.event();
                                    }

                                    @Override
                                    public void close() {
                                        cb.close();
                                    }
                                };
                            })
                    .isEmpty());

            // 3. BackupLifecycleEvent.BeforeVeto (vetoed + allowed)
            assertEquals(
                    Optional.of("backup veto from python"),
                    broker.publishRuntimeCancellableScoped(
                            dev.turboism.sdk.cubism.backup.BackupLifecycleEvent.BeforeVeto.class, () -> {
                                final var cb =
                                        dev.turboism.sdk.cubism.backup.BackupLifecycleEvent.BeforeVeto.openCallback(
                                                "backupBlocked");
                                return new RuntimeEventBroker.CancellableCallback() {
                                    @Override
                                    public dev.turboism.sdk.event.CancellableEvent event() {
                                        return cb.event();
                                    }

                                    @Override
                                    public void close() {
                                        cb.close();
                                    }
                                };
                            }));
            assertTrue(broker.publishRuntimeCancellableScoped(
                            dev.turboism.sdk.cubism.backup.BackupLifecycleEvent.BeforeVeto.class, () -> {
                                final var cb =
                                        dev.turboism.sdk.cubism.backup.BackupLifecycleEvent.BeforeVeto.openCallback(
                                                "backupAllowed");
                                return new RuntimeEventBroker.CancellableCallback() {
                                    @Override
                                    public dev.turboism.sdk.event.CancellableEvent event() {
                                        return cb.event();
                                    }

                                    @Override
                                    public void close() {
                                        cb.close();
                                    }
                                };
                            })
                    .isEmpty());

            // 4. ActionInvocationEvent.BeforeVeto (vetoed + allowed)
            final var blockedAction = new dev.turboism.sdk.action.ActionInvocationEvent(
                    "dev.example.p", "act.blocked", Optional.empty(), false, false);
            final var allowedAction = new dev.turboism.sdk.action.ActionInvocationEvent(
                    "dev.example.p", "act.allowed", Optional.empty(), false, false);
            assertEquals(
                    Optional.of("action veto from python"),
                    broker.publishRuntimeCancellableScoped(
                            dev.turboism.sdk.action.ActionInvocationEvent.BeforeVeto.class, () -> {
                                final var cb = dev.turboism.sdk.action.ActionInvocationEvent.BeforeVeto.openCallback(
                                        blockedAction);
                                return new RuntimeEventBroker.CancellableCallback() {
                                    @Override
                                    public dev.turboism.sdk.event.CancellableEvent event() {
                                        return cb.event();
                                    }

                                    @Override
                                    public void close() {
                                        cb.close();
                                    }
                                };
                            }));
            assertTrue(broker.publishRuntimeCancellableScoped(
                            dev.turboism.sdk.action.ActionInvocationEvent.BeforeVeto.class, () -> {
                                final var cb = dev.turboism.sdk.action.ActionInvocationEvent.BeforeVeto.openCallback(
                                        allowedAction);
                                return new RuntimeEventBroker.CancellableCallback() {
                                    @Override
                                    public dev.turboism.sdk.event.CancellableEvent event() {
                                        return cb.event();
                                    }

                                    @Override
                                    public void close() {
                                        cb.close();
                                    }
                                };
                            })
                    .isEmpty());

            // 5. disable() verifies delayed cancel() on all 4 leaked event handles fails with IllegalStateException
            host.disablePlugin(session);
            host.shutdownPlugin(session);
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void multiMethodConfigMigrationAndSwingEdtUiCallbacksWorkEndToEnd() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final AtomicReference<ConfigMigration> capturedMigration = new AtomicReference<>();
        final AtomicReference<ChoiceDialogRefresher> capturedRefresher = new AtomicReference<>();
        final AtomicReference<SettingsChangeValidator<String>> capturedValidator = new AtomicReference<>();
        final CountDownLatch allRegistered = new CountDownLatch(3);

        final SdkDispatchTable customDispatcher = new SdkDispatchTable() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] wireArgs, final SdkValueBridge bridge)
                    throws Exception {
                switch (methodId) {
                    case 1 -> {
                        capturedMigration.set(bridge.fromWire(wireArgs[0], ConfigMigration.class));
                        allRegistered.countDown();
                        return null;
                    }
                    case 2 -> {
                        capturedRefresher.set(bridge.fromWire(wireArgs[0], ChoiceDialogRefresher.class));
                        allRegistered.countDown();
                        return null;
                    }
                    case 3 -> {
                        @SuppressWarnings("unchecked")
                        final SettingsChangeValidator<String> validator =
                                bridge.fromWire(wireArgs[0], SettingsChangeValidator.class);
                        capturedValidator.set(validator);
                        allRegistered.countDown();
                        return null;
                    }
                    default -> {
                        return GeneratedSdkDispatcher.INSTANCE.invoke(methodId, receiver, wireArgs, bridge);
                    }
                }
            }

            @Override
            public int resolveMethodId(
                    final String ownerBinaryName,
                    final String memberName,
                    final Object[] wireArgs,
                    final SdkValueBridge bridge) {
                if ("registerMigration".equals(memberName)) {
                    return 1;
                }
                if ("registerRefresher".equals(memberName)) {
                    return 2;
                }
                if ("registerValidator".equals(memberName)) {
                    return 3;
                }
                return GeneratedSdkDispatcher.INSTANCE.resolveMethodId(ownerBinaryName, memberName, wireArgs, bridge);
            }

            @Override
            public String memberName(final int methodId) {
                return switch (methodId) {
                    case 1 -> "registerMigration";
                    case 2 -> "registerRefresher";
                    case 3 -> "registerValidator";
                    default -> GeneratedSdkDispatcher.INSTANCE.memberName(methodId);
                };
            }

            @Override
            public boolean requiresUiThread(final int methodId) {
                return methodId > 3 && GeneratedSdkDispatcher.INSTANCE.requiresUiThread(methodId);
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

        final Path pluginDir = home.resolve("plugins/multimethod-and-edt");
        Files.createDirectories(pluginDir);
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                from turboism._runtime import _invoke_overload
                from turboism.config import ConfigDocument
                from turboism.ui import ChoiceDialogOption
                from turboism.ui.settings import SettingsChangeDecision

                _ctx = None

                class V1ToV2Migration:
                    def from_version(self):
                        return 1

                    def to_version(self):
                        return 2

                    def migrate(self, doc):
                        # Return a migrated ConfigDocument with schema_version=2
                        return ConfigDocument(2, {"migrated": "yes"})

                def init(ctx):
                    global _ctx
                    _ctx = ctx

                def enable():
                    _invoke_overload(
                        "dev.turboism.sdk.plugin.PluginContext",
                        "registerMigration",
                        _ctx._handle_id,
                        (V1ToV2Migration(),),
                    )
                    _invoke_overload(
                        "dev.turboism.sdk.plugin.PluginContext",
                        "registerRefresher",
                        _ctx._handle_id,
                        (lambda: [ChoiceDialogOption("opt-a", "Option A", "desc-a", True, [])],),
                    )
                    _invoke_overload(
                        "dev.turboism.sdk.plugin.PluginContext",
                        "registerValidator",
                        _ctx._handle_id,
                        (lambda cur, prop: SettingsChangeDecision.allow() if prop != "bad" else SettingsChangeDecision.rejected("Invalid", "Value is invalid"),),
                    )

                def disable():
                    pass

                def shutdown():
                    global _ctx
                    _ctx = None
                """);

        try (PythonHostManager host = new PythonHostManager(config, customDispatcher, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.multimethod.edt", entry, "", Set.of(), context, scope);
            host.enablePlugin(session);
            assertTrue(allRegistered.await(5, TimeUnit.SECONDS));

            // Multi-method ConfigMigration proxy ($cbm)
            final ConfigMigration migration = capturedMigration.get();
            assertNotNull(migration);
            assertEquals(1, migration.fromVersion());
            assertEquals(2, migration.toVersion());
            final ConfigDocument migrated = migration.migrate(new ConfigDocument(1, Map.of("old", "val")));
            assertNotNull(migrated);
            assertEquals(2, migrated.schemaVersion());

            // Non-void Swing EDT callbacks: ChoiceDialogRefresher & SettingsChangeValidator
            final AtomicReference<List<ChoiceDialogOption>> refreshed = new AtomicReference<>();
            final AtomicReference<SettingsChangeDecision> allowed = new AtomicReference<>();
            final AtomicReference<SettingsChangeDecision> rejected = new AtomicReference<>();
            final AtomicReference<Throwable> edtErr = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    refreshed.set(capturedRefresher.get().refresh());
                    allowed.set(capturedValidator.get().validate("old", "good"));
                    rejected.set(capturedValidator.get().validate("old", "bad"));
                } catch (Throwable t) {
                    edtErr.set(t);
                }
            });
            assertEquals(null, edtErr.get());
            assertEquals(1, refreshed.get().size());
            assertEquals("opt-a", refreshed.get().get(0).id());
            assertTrue(allowed.get().accepted());
            assertFalse(rejected.get().accepted());

            host.disablePlugin(session);
            host.shutdownPlugin(session);
        } finally {
            scope.close();
        }
    }

    @Test
    void swingEdtBeforeEventReadsTargetHandleAndRejectsMutatingRpcs() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final RuntimeScheduler scheduler = testScheduler();
        final RuntimeEventBroker broker = new RuntimeEventBroker(scheduler);
        final var owner = broker.admit("test.event.edt.readonly");
        final DisposableScope scope = new DisposableScope();
        final List<String> permIds = List.of(
                PermissionIds.TURBOISM_EVENT_SUBSCRIBE,
                PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE,
                PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT,
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                PermissionIds.TURBOISM_CUBISM_PARAMETER_READ);
        final List<PluginPermission> granted =
                permIds.stream().map(PythonCallbackProtocolParityTest::perm).toList();
        final PluginEventBus eventBus =
                new PluginEventBus(broker, owner.key(), dev.turboism.permissions.PermissionChecker.from(granted));
        final Path dataDir = home.resolve("data/event-edt-readonly");
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .eventBus(eventBus)
                .paths(dev.turboism.test.plugin.FakePluginPaths.of(dataDir))
                .permissions(granted)
                .build();

        final Path pluginDir = home.resolve("plugins/event-edt-readonly");
        Files.createDirectories(pluginDir);
        final Path logFile = dataDir.resolve("edt-event-log.txt");
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                from pathlib import Path
                from turboism import authoring_transaction, subscribe_event
                from turboism.cubism.event import ParameterValueEvent

                LOG = Path("__LOG_FILE__")

                def _record(msg):
                    with LOG.open("a", encoding="utf-8") as f:
                        f.write(msg + "\\n")

                @subscribe_event(ParameterValueEvent.Before)
                def on_param_before(event):
                    param = event.parameter()
                    param_id = param.id().value
                    current_val = param.get_value()
                    _record(f"read:{param_id}:{current_val:.1f}")

                    mut_blocked = False
                    try:
                        param.set_value(99.0)
                    except Exception as err:
                        mut_blocked = "Nested EDT-bound host RPC" in str(err) or "IllegalStateException" in str(err)
                    _record(f"mut_blocked:{mut_blocked}")

                    tx_blocked = False
                    try:
                        with authoring_transaction("Blocked EDT Tx"):
                            param.set_value(88.0)
                    except Exception as err:
                        tx_blocked = "Nested EDT-bound host RPC" in str(err) or "IllegalStateException" in str(err)
                    _record(f"tx_blocked:{tx_blocked}")

                    if param_id == "ParamAngleX":
                        event.set_value(event.value() + current_val)

                def init(ctx):
                    pass

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass
                """.replace("__LOG_FILE__", logFile.toString().replace("\\", "\\\\")));

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final PythonHostManager.PluginSession session =
                    host.initPlugin("test.event.edt.readonly", entry, "", Set.copyOf(permIds), context, scope);
            host.enablePlugin(session);
            owner.activate();

            final StubParameter angleParam = new StubParameter("ParamAngleX", 5.0f);
            final StubParameter eyeParam = new StubParameter("ParamEyeLOpen", 1.0f);

            final AtomicReference<Float> angleResult = new AtomicReference<>();
            final AtomicReference<Float> eyeResult = new AtomicReference<>();
            final AtomicReference<Throwable> edtErr = new AtomicReference<>();
            SwingUtilities.invokeAndWait(() -> {
                try {
                    angleResult.set(publishParamBefore(broker, angleParam, 4.0f));
                    eyeResult.set(publishParamBefore(broker, eyeParam, 2.5f));
                } catch (Throwable t) {
                    edtErr.set(t);
                }
            });

            assertEquals(null, edtErr.get());
            assertEquals(9.0f, angleResult.get(), 1e-4f);
            assertEquals(2.5f, eyeResult.get(), 1e-4f);
            assertEquals(5.0f, angleParam.getValue(), 1e-4f, "Mutating RPC during EDT callback must not apply");
            assertEquals(1.0f, eyeParam.getValue(), 1e-4f, "Mutating RPC during EDT callback must not apply");

            final List<String> lines = Files.readAllLines(logFile);
            assertTrue(lines.contains("read:ParamAngleX:5.0"), () -> "Got: " + lines);
            assertTrue(lines.contains("read:ParamEyeLOpen:1.0"), () -> "Got: " + lines);
            assertTrue(lines.contains("mut_blocked:True"), () -> "Got: " + lines);
            assertTrue(lines.contains("tx_blocked:True"), () -> "Got: " + lines);

            host.disablePlugin(session);
            host.shutdownPlugin(session);
        } finally {
            scope.close();
            scheduler.shutdown();
        }
    }

    @Test
    void readOnlyEdtRpcRunsOnEdtTurnAndFailsCleanlyWhenTurnCloses() throws Exception {
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        final DisposableScope scope = new DisposableScope();
        handles.openBucket("owner-edt-ro", scope);

        final AtomicBoolean readExecutedOnEdt = new AtomicBoolean(false);
        final AtomicBoolean closeCalled = new AtomicBoolean(false);
        final CountDownLatch enteredBlockingRead = new CountDownLatch(1);
        final CountDownLatch releaseBlockingRead = new CountDownLatch(1);
        final AutoCloseable cubismCloseable = new StubCubismCloseable(closeCalled);
        final long closeHandleId = handles.register("owner-edt-ro", cubismCloseable, Parameter.class.getName());

        final SdkDispatchTable testDispatcher = new SdkDispatchTable() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] wireArgs, final SdkValueBridge bridge)
                    throws Exception {
                if (methodId == 1) {
                    readExecutedOnEdt.set(SwingUtilities.isEventDispatchThread());
                    return "edt-read-ok";
                }
                if (methodId == 2) {
                    return "mutated";
                }
                if (methodId == 3) {
                    enteredBlockingRead.countDown();
                    assertTrue(releaseBlockingRead.await(5, TimeUnit.SECONDS));
                    return "unblocked";
                }
                throw new IllegalArgumentException("Unexpected methodId: " + methodId);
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
                return switch (methodId) {
                    case 1 -> "id";
                    case 2 -> "setValue";
                    case 3 -> "name";
                    default -> "";
                };
            }

            @Override
            public boolean requiresUiThread(final int methodId) {
                return methodId == 1 || methodId == 2 || methodId == 3;
            }

            @Override
            public boolean isReadOnly(final int methodId) {
                return methodId == 1 || methodId == 3;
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

        final AtomicReference<CompletableFuture<Object>> callbackFutureRef = new AtomicReference<>();
        final CountDownLatch callbackStarted = new CountDownLatch(1);
        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout) {
                final CompletableFuture<Object> future = new CompletableFuture<>();
                callbackFutureRef.set(future);
                callbackStarted.countDown();
                return future;
            }
        };

        final List<PluginPermission> perms = List.of(
                perm(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                perm(PermissionIds.TURBOISM_CUBISM_MODEL_WRITE),
                perm(PermissionIds.TURBOISM_CUBISM_PARAMETER_READ));
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .permissions(perms)
                .build();
        final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                "owner-edt-ro",
                context,
                Set.of(
                        PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                        PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                        PermissionIds.TURBOISM_CUBISM_PARAMETER_READ),
                handles,
                testDispatcher,
                null,
                sender,
                Duration.ofSeconds(3),
                Duration.ofSeconds(3));

        try {
            @SuppressWarnings("unchecked")
            final Predicate<String> syncCallback = session.fromWire(Map.of("$cb", 77), Predicate.class);
            final AtomicReference<Boolean> callbackResult = new AtomicReference<>();
            final AtomicReference<Throwable> edtFailure = new AtomicReference<>();
            final CountDownLatch edtDone = new CountDownLatch(1);

            SwingUtilities.invokeLater(() -> {
                try {
                    callbackResult.set(syncCallback.test("tick"));
                } catch (Throwable failure) {
                    edtFailure.set(failure);
                } finally {
                    edtDone.countDown();
                }
            });

            assertTrue(callbackStarted.await(5, TimeUnit.SECONDS), "EDT callback did not start");

            // Read-only UI RPC routes through the active EDT SyncCallbackTurn
            assertEquals("edt-read-ok", session.handleInvoke(1, null, List.of()));
            assertTrue(readExecutedOnEdt.get(), "Read-only RPC must execute on the Swing EDT");

            // Mutating UI RPC, authoring transaction, and UI-thread close() fail closed
            assertThrows(IllegalStateException.class, () -> session.handleInvoke(2, null, List.of()));
            assertThrows(IllegalStateException.class, () -> session.handleTransactionBatch("Blocked", List.of()));
            assertThrows(
                    IllegalStateException.class,
                    () -> session.handleOverload(Parameter.class.getName(), "close", closeHandleId, List.of()));
            assertFalse(closeCalled.get(), "UI-thread close() must not run during EDT callback");

            // Queue a second read-only RPC while the EDT turn is closing -> must fail cleanly with
            // IllegalStateException
            final CompletableFuture<Object> blockingReadFuture = CompletableFuture.supplyAsync(() -> {
                try {
                    return session.handleInvoke(3, null, List.of());
                } catch (Exception ex) {
                    throw new RuntimeException(ex);
                }
            });
            assertTrue(enteredBlockingRead.await(5, TimeUnit.SECONDS), "Blocking read did not enter EDT");

            // Complete the callback future so the pump loop exits as soon as method 3 returns
            callbackFutureRef.get().complete(Boolean.TRUE);

            final AtomicReference<Throwable> closedTurnRpcError = new AtomicReference<>();
            final CountDownLatch lateRpcFinished = new CountDownLatch(1);
            final Thread lateRpcThread = new Thread(
                    () -> {
                        try {
                            session.handleInvoke(1, null, List.of());
                        } catch (Throwable err) {
                            closedTurnRpcError.set(err);
                        } finally {
                            lateRpcFinished.countDown();
                        }
                    },
                    "late-readonly-rpc");
            lateRpcThread.start();
            // Wait until lateRpcThread is blocked in result.get inside executeOnOwnerThread
            final long waitDeadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(2);
            while (lateRpcThread.getState() != Thread.State.TIMED_WAITING && System.nanoTime() < waitDeadline) {
                Thread.onSpinWait();
            }

            releaseBlockingRead.countDown();
            assertEquals("unblocked", blockingReadFuture.get(5, TimeUnit.SECONDS));
            assertTrue(edtDone.await(5, TimeUnit.SECONDS), "EDT callback must exit cleanly");
            assertEquals(null, edtFailure.get());
            assertEquals(Boolean.TRUE, callbackResult.get());

            assertTrue(lateRpcFinished.await(5, TimeUnit.SECONDS), "Late read-only RPC must not hang");
            assertNotNull(closedTurnRpcError.get(), "Late read-only RPC after turn close must fail");
            assertTrue(
                    closedTurnRpcError.get() instanceof IllegalStateException,
                    () -> "Expected IllegalStateException, got: " + closedTurnRpcError.get());

            // Timeout/closed turn: a read-only RPC attempted when the turn times out fails cleanly and never hangs EDT
            final CountDownLatch secondStarted = new CountDownLatch(1);
            final CountDownLatch secondDone = new CountDownLatch(1);
            final AtomicReference<Throwable> secondEdtErr = new AtomicReference<>();
            final PythonSdkGatewaySession shortSession = new PythonSdkGatewaySession(
                    "owner-edt-ro",
                    context,
                    Set.of(PermissionIds.TURBOISM_CUBISM_MODEL_READ),
                    handles,
                    testDispatcher,
                    null,
                    new PythonSdkGatewaySession.CallbackSender() {
                        @Override
                        public void sendAsyncCallback(
                                final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

                        @Override
                        public CompletableFuture<Object> startSyncCallback(
                                final int callbackId,
                                final String methodName,
                                final long rootContextHandleId,
                                final List<Object> wireArgs,
                                final Duration timeout) {
                            secondStarted.countDown();
                            // Never completes -> forces turn timeout & close
                            return new CompletableFuture<>();
                        }
                    },
                    Duration.ofSeconds(3),
                    Duration.ofMillis(40));

            @SuppressWarnings("unchecked")
            final Predicate<String> expiringCallback = shortSession.fromWire(Map.of("$cb", 78), Predicate.class);
            SwingUtilities.invokeLater(() -> {
                try {
                    expiringCallback.test("expire");
                } catch (Throwable failure) {
                    secondEdtErr.set(failure);
                } finally {
                    secondDone.countDown();
                }
            });

            assertTrue(secondStarted.await(5, TimeUnit.SECONDS));
            assertTrue(secondDone.await(5, TimeUnit.SECONDS), "Timed-out EDT turn must close promptly");
            assertNotNull(secondEdtErr.get());
            assertTrue(secondEdtErr.get() instanceof IllegalStateException);
        } finally {
            scope.close();
        }
    }

    @Test
    void edtTurnReadOnlyCallScopedSyncCallbackReleasesInlineWithoutDuplicateCleanerRelease() throws Exception {
        final ObjectHandleRegistry handles = new ObjectHandleRegistry();
        final DisposableScope scope = new DisposableScope();
        handles.openBucket("owner-edt-cb-ctx", scope);

        final AtomicReference<WeakReference<Object>> weakProxyRef = new AtomicReference<>();
        final AtomicBoolean executedOnEdt = new AtomicBoolean(false);
        final List<List<Integer>> releasedBatches = new CopyOnWriteArrayList<>();

        final SdkDispatchTable testDispatcher = new SdkDispatchTable() {
            @Override
            public Object invoke(
                    final int methodId, final Object receiver, final Object[] wireArgs, final SdkValueBridge bridge)
                    throws Exception {
                if (methodId == 1) {
                    executedOnEdt.set(SwingUtilities.isEventDispatchThread());
                    final Object proxy = bridge.fromWire(wireArgs[0], Predicate.class);
                    weakProxyRef.set(new WeakReference<>(proxy));
                    return List.of();
                }
                throw new IllegalArgumentException("Unknown methodId: " + methodId);
            }

            @Override
            public int resolveMethodId(
                    final String ownerBinaryName,
                    final String memberName,
                    final Object[] wireArgs,
                    final SdkValueBridge bridge) {
                return "filter".equals(memberName) ? 1 : -1;
            }

            @Override
            public String ownerBinaryName(final int methodId) {
                return methodId == 1 ? Parameters.class.getName() : "";
            }

            @Override
            public String memberName(final int methodId) {
                return methodId == 1 ? "filter" : "";
            }

            @Override
            public boolean requiresUiThread(final int methodId) {
                return methodId == 1;
            }

            @Override
            public boolean isReadOnly(final int methodId) {
                return methodId == 1;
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

        final CountDownLatch callbackStarted = new CountDownLatch(1);
        final AtomicReference<CompletableFuture<Object>> callbackFutureRef = new AtomicReference<>();
        final PythonSdkGatewaySession.CallbackSender sender = new PythonSdkGatewaySession.CallbackSender() {
            @Override
            public void sendAsyncCallback(
                    final int callbackId, final long rootContextHandleId, final List<Object> wireArgs) {}

            @Override
            public CompletableFuture<Object> startSyncCallback(
                    final int callbackId,
                    final String methodName,
                    final long rootContextHandleId,
                    final List<Object> wireArgs,
                    final Duration timeout) {
                final CompletableFuture<Object> future = new CompletableFuture<>();
                callbackFutureRef.set(future);
                callbackStarted.countDown();
                return future;
            }

            @Override
            public void sendReleaseCallbacks(final List<Integer> callbackIds) {
                releasedBatches.add(List.copyOf(callbackIds));
            }
        };

        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .permissions(List.of(perm(PermissionIds.TURBOISM_CUBISM_PARAMETER_READ)))
                .build();
        final PythonSdkGatewaySession session = new PythonSdkGatewaySession(
                "owner-edt-cb-ctx",
                context,
                Set.of(PermissionIds.TURBOISM_CUBISM_PARAMETER_READ),
                handles,
                testDispatcher,
                null,
                sender,
                Duration.ofSeconds(3),
                Duration.ofSeconds(5));
        try {
            @SuppressWarnings("unchecked")
            final Predicate<String> edtCallback = session.fromWire(Map.of("$cb", 701), Predicate.class);
            final CountDownLatch edtDone = new CountDownLatch(1);
            final AtomicReference<Throwable> edtErr = new AtomicReference<>();
            SwingUtilities.invokeLater(() -> {
                try {
                    edtCallback.test("trigger-edt-turn");
                } catch (Throwable failure) {
                    edtErr.set(failure);
                } finally {
                    edtDone.countDown();
                }
            });
            assertTrue(callbackStarted.await(5, TimeUnit.SECONDS), "EDT callback turn must start");

            // Read-only Parameters#filter routed through edtTurn.executeOnOwnerThread must propagate
            // CallCallbackContext, defer Cleaner registration, and release callback 702 inline.
            final PythonSdkGatewaySession.InvokeResponse response =
                    session.handleInvokeWithMetadata(1, null, List.of(Map.of("$cb", 702)));
            callbackFutureRef.get().complete(Boolean.TRUE);
            assertTrue(edtDone.await(5, TimeUnit.SECONDS), "EDT callback must complete cleanly");
            assertEquals(null, edtErr.get());
            assertTrue(executedOnEdt.get(), "Parameters#filter must execute on EDT via edtTurn");
            assertEquals(List.of(702), response.releasedCallbackIds());

            final WeakReference<Object> weakProxy = weakProxyRef.get();
            assertNotNull(weakProxy);
            final CountDownLatch gcWait = new CountDownLatch(1);
            final long deadlineNanos = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
            while (weakProxy.get() != null && System.nanoTime() < deadlineNanos) {
                System.gc();
                gcWait.await(25, TimeUnit.MILLISECONDS);
            }
            System.gc();
            gcWait.await(50, TimeUnit.MILLISECONDS);
            assertTrue(
                    releasedBatches.stream().noneMatch(batch -> batch.contains(702)),
                    () -> "edtTurn one-shot callback 702 must not emit duplicate CB_RELEASE after GC: "
                            + releasedBatches);
        } finally {
            session.close();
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
                new dev.turboism.core.runtime.DefaultWorkBudgetPolicy(),
                new dev.turboism.core.runtime.work.PluginWorkExecutorRegistry(
                        1, 8, ignored -> {}, java.time.Clock.systemUTC()),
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

    private static class StubParameter implements Parameter {
        private final ParameterId id;
        private float value;

        private StubParameter(final String id, final float value) {
            this.id = new ParameterId(id);
            this.value = value;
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
            return -30.0f;
        }

        @Override
        public float getMaximumValue() {
            return 30.0f;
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
            this.value = newValue;
        }
    }

    private static final class StubCubismCloseable extends StubParameter implements AutoCloseable {
        private final AtomicBoolean closed;

        private StubCubismCloseable(final AtomicBoolean closed) {
            super("ParamCloseable", 0.0f);
            this.closed = closed;
        }

        @Override
        public void close() {
            closed.set(true);
        }
    }
}
