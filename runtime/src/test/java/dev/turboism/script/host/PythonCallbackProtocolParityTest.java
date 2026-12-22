package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.script.gateway.GeneratedSdkDispatcher;
import dev.turboism.script.gateway.SdkDispatchTable;
import dev.turboism.script.gateway.SdkValueBridge;
import dev.turboism.sdk.config.ConfigDocument;
import dev.turboism.sdk.config.ConfigMigration;
import dev.turboism.sdk.config.PluginConfigChangedEvent;
import dev.turboism.sdk.cubism.event.ParameterValueEvent;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterType;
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
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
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

    private static float publishParamBefore(
            final RuntimeEventBroker broker, final Parameter parameter, final float requestedValue) {
        return broker.publishRuntimeTransform(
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
                event -> ((ParameterValueEvent.Before) event).value());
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

    private static final class StubParameter implements Parameter {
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
}
