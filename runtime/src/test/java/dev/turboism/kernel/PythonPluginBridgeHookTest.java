package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.DynamicHookEntrypoint;
import dev.turboism.adapter.cubism.lifecycle.EditorLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterHookRegistry;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartHookRegistry;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ProjectLifecycleHookRegistry;
import dev.turboism.script.host.PythonHostConfiguration;
import dev.turboism.script.host.PythonHostManager;
import dev.turboism.script.host.PythonPluginSpec;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.id.ParameterId;
import dev.turboism.sdk.cubism.model.Parameter;
import dev.turboism.sdk.cubism.model.ParameterType;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginDescriptor;
import dev.turboism.sdk.plugin.PluginLogger;
import dev.turboism.test.Stubs;
import dev.turboism.test.plugin.FakePluginContext;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.SwingUtilities;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PythonPluginBridgeHookTest {

    @TempDir
    Path home;

    @Test
    void pythonPluginDeclaresOnlyOverriddenCubismHooksAndWiresIntoHostRegistries() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final Path pluginDir = home.resolve("plugins/cubism-hooks-py");
        Files.createDirectories(pluginDir);
        final Path dataDir = home.resolve("data/cubism-hooks-py");
        final Path entry = pluginDir.resolve("main.py");
        final Path logFile = dataDir.resolve("hook-log.txt");
        Files.writeString(entry, """
                from pathlib import Path

                LOG = Path("__LOG_FILE__")

                def _record(msg):
                    with LOG.open("a", encoding="utf-8") as f:
                        f.write(msg + "\\n")

                def init(ctx):
                    pass

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass

                def before_set_parameter_value(param, value):
                    _record(f"before_param:{param.id().value}:{value}")
                    return value * 2.0

                def after_set_parameter_value(param, value):
                    _record(f"after_param:{param.id().value}:{value}")

                def on_part_opacity_changed(part, old_opacity, new_opacity):
                    _record(f"part_opacity:{part.id().value}:{old_opacity}:{new_opacity}")

                def on_editor_started(snapshot):
                    _record(f"editor_started:{snapshot.host_version}")
                """.replace("__LOG_FILE__", logFile.toString().replace("\\", "\\\\")));

        final List<String> permIds = List.of(
                PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE,
                PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT,
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_PARAMETER_READ);
        final PluginDescriptor descriptor = Stubs.descriptorBuilder("test.python.hooks")
                .license("Test")
                .permissions(permIds.stream().map(Stubs::permissionRef).toList())
                .build();

        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .paths(dev.turboism.test.plugin.FakePluginPaths.of(dataDir))
                .permissions(
                        permIds.stream().map(PythonPluginBridgeHookTest::perm).toList())
                .build();

        final ParameterLifecycleCoordinator paramCoordinator = new ParameterLifecycleCoordinator();
        final PartLifecycleCoordinator partCoordinator = new PartLifecycleCoordinator();
        final EditorLifecycleCoordinator editorCoordinator = new EditorLifecycleCoordinator();
        final ProjectFileLifecycleCoordinator projectFileCoordinator = new ProjectFileLifecycleCoordinator();

        final ParameterHookRegistry paramRegistry = new ParameterHookRegistry(paramCoordinator);
        final PartHookRegistry partRegistry = new PartHookRegistry(partCoordinator);
        final ProjectLifecycleHookRegistry projectRegistry =
                new ProjectLifecycleHookRegistry(projectFileCoordinator, editorCoordinator);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final CubismPlugin plugin =
                    PythonPluginBridge.create(host, descriptor, new PythonPluginSpec(pluginDir, entry, ""), scope);
            assertTrue(plugin instanceof DynamicHookEntrypoint);
            final DynamicHookEntrypoint dynamic = (DynamicHookEntrypoint) plugin;

            plugin.init(context);
            plugin.enable();

            // Declared hooks are reported accurately; undeclared hooks are false
            assertTrue(dynamic.declaresHook("beforeSetParameterValue"));
            assertTrue(dynamic.declaresHook("afterSetParameterValue"));
            assertFalse(dynamic.declaresHook("onParameterValueChanged"));
            assertTrue(dynamic.declaresHook("onPartOpacityChanged"));
            assertFalse(dynamic.declaresHook("beforeSetPartOpacity"));
            assertTrue(dynamic.declaresHook("onEditorStarted"));

            // Wire into host hook registries
            final PluginLogger logger = Stubs.noopLogger();
            paramRegistry.register(descriptor, List.of(plugin), logger, scope);
            partRegistry.register(descriptor, List.of(plugin), logger, scope);
            projectRegistry.register(descriptor, List.of(plugin), logger, scope);

            // 1. Parameter hook: beforeSetParameterValue doubles 3.0 -> 6.0 synchronously
            final MutableParameter param = new MutableParameter("ParamAngleX", 0.0f);
            paramCoordinator.setValue(param, 3.0f, value -> param.value = value);
            paramCoordinator.awaitIdle();
            assertEquals(6.0f, param.value, 1e-4f);

            // 2. Part hook: onPartOpacityChanged
            final MutablePart part = new MutablePart("PartHead", 0.5f);
            partCoordinator.setOpacity(part, 0.8f, value -> part.opacity = value);
            partCoordinator.awaitIdle();
            assertEquals(0.8f, part.opacity, 1e-4f);

            // 3. Editor lifecycle hook: onEditorStarted
            editorCoordinator.publishStartup("5.3.02");
            editorCoordinator.awaitIdle();

            // Wait briefly for async observe hooks to flush to log file
            final long deadline = System.currentTimeMillis() + 5_000;
            List<String> lines = List.of();
            while (System.currentTimeMillis() < deadline) {
                if (Files.exists(logFile)) {
                    lines = Files.readAllLines(logFile);
                    if (lines.size() >= 4) {
                        break;
                    }
                }
                Thread.sleep(50);
            }
            final List<String> recorded = lines;
            assertTrue(
                    recorded.stream().anyMatch(l -> l.startsWith("before_param:ParamAngleX:3.0")),
                    () -> "Got: " + recorded);
            assertTrue(
                    recorded.stream().anyMatch(l -> l.startsWith("after_param:ParamAngleX:6.0")),
                    () -> "Got: " + recorded);
            assertTrue(
                    recorded.stream().anyMatch(l -> l.startsWith("part_opacity:PartHead:")), () -> "Got: " + recorded);
            assertTrue(recorded.stream().anyMatch(l -> l.equals("editor_started:5.3.02")), () -> "Got: " + recorded);

            plugin.disable();
            plugin.shutdown();
        } finally {
            scope.close();
            paramCoordinator.close();
            partCoordinator.close();
            editorCoordinator.close();
            projectFileCoordinator.close();
        }
    }

    @Test
    void pythonPluginWithoutInterceptPermissionCannotMutateBeforeHook() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final Path pluginDir = home.resolve("plugins/cubism-hooks-observe-only");
        Files.createDirectories(pluginDir);
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                def init(ctx):
                    pass

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass

                def before_set_parameter_value(param, value):
                    return value * 10.0
                """);

        // Only OBSERVE permission, NOT INTERCEPT
        final List<String> permIds = List.of(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE);
        final PluginDescriptor descriptor = Stubs.descriptorBuilder("test.python.observe.only")
                .license("Test")
                .permissions(permIds.stream().map(Stubs::permissionRef).toList())
                .build();

        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .permissions(
                        permIds.stream().map(PythonPluginBridgeHookTest::perm).toList())
                .build();

        final ParameterLifecycleCoordinator paramCoordinator = new ParameterLifecycleCoordinator();
        final ParameterHookRegistry paramRegistry = new ParameterHookRegistry(paramCoordinator);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final CubismPlugin plugin =
                    PythonPluginBridge.create(host, descriptor, new PythonPluginSpec(pluginDir, entry, ""), scope);
            plugin.init(context);
            plugin.enable();

            paramRegistry.register(descriptor, List.of(plugin), Stubs.noopLogger(), scope);

            final MutableParameter param = new MutableParameter("ParamAngleX", 0.0f);
            paramCoordinator.setValue(param, 4.0f, value -> param.value = value);
            paramCoordinator.awaitIdle();
            assertEquals(
                    4.0f, param.value, 1e-4f, "Without INTERCEPT permission, beforeSetParameterValue must not run");

            plugin.disable();
            plugin.shutdown();
        } finally {
            scope.close();
            paramCoordinator.close();
        }
    }

    @Test
    void beforeSetParameterValueReadsTargetHandleAndRejectsMutationsOnSwingEdt() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final Path pluginDir = home.resolve("plugins/cubism-hooks-edt-readonly");
        Files.createDirectories(pluginDir);
        final Path dataDir = home.resolve("data/cubism-hooks-edt-readonly");
        final Path logFile = dataDir.resolve("edt-hook-log.txt");
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                from pathlib import Path

                LOG = Path("__LOG_FILE__")

                def _record(msg):
                    with LOG.open("a", encoding="utf-8") as f:
                        f.write(msg + "\\n")

                def init(ctx):
                    pass

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass

                def before_set_parameter_value(param, value):
                    param_id = param.id().value
                    param_name = param.name()
                    current = param.get_value()
                    _record(f"read:{param_id}:{param_name}:{current:.1f}")

                    mut_blocked = False
                    try:
                        param.set_value(99.0)
                    except Exception as err:
                        mut_blocked = "Nested EDT-bound host RPC" in str(err) or "IllegalStateException" in str(err)
                    _record(f"mut_blocked:{mut_blocked}")

                    if param_id == "ParamAngleX":
                        return value * 2.0 + current
                    return value
                """.replace("__LOG_FILE__", logFile.toString().replace("\\", "\\\\")));

        final List<String> permIds = List.of(
                PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE,
                PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT,
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                PermissionIds.TURBOISM_CUBISM_PARAMETER_READ);
        final PluginDescriptor descriptor = Stubs.descriptorBuilder("test.python.hooks.edt")
                .license("Test")
                .permissions(permIds.stream().map(Stubs::permissionRef).toList())
                .build();

        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .disposableScope(scope)
                .paths(dev.turboism.test.plugin.FakePluginPaths.of(dataDir))
                .permissions(
                        permIds.stream().map(PythonPluginBridgeHookTest::perm).toList())
                .build();

        final ParameterLifecycleCoordinator paramCoordinator = new ParameterLifecycleCoordinator();
        final ParameterHookRegistry paramRegistry = new ParameterHookRegistry(paramCoordinator);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final CubismPlugin plugin =
                    PythonPluginBridge.create(host, descriptor, new PythonPluginSpec(pluginDir, entry, ""), scope);
            plugin.init(context);
            plugin.enable();

            paramRegistry.register(descriptor, List.of(plugin), Stubs.noopLogger(), scope);

            final MutableParameter angleParam = new MutableParameter("ParamAngleX", 2.0f);
            final MutableParameter otherParam = new MutableParameter("ParamBodyAngleX", 1.0f);
            final AtomicReference<Throwable> edtErr = new AtomicReference<>();

            SwingUtilities.invokeAndWait(() -> {
                try {
                    paramCoordinator.setValue(angleParam, 3.0f, value -> angleParam.value = value);
                    paramCoordinator.setValue(otherParam, 4.0f, value -> otherParam.value = value);
                } catch (Throwable t) {
                    edtErr.set(t);
                }
            });
            paramCoordinator.awaitIdle();

            assertEquals(null, edtErr.get());
            assertEquals(8.0f, angleParam.value, 1e-4f);
            assertEquals(4.0f, otherParam.value, 1e-4f);

            final List<String> lines = Files.readAllLines(logFile);
            assertTrue(lines.contains("read:ParamAngleX:ParamAngleX:2.0"), () -> "Got: " + lines);
            assertTrue(lines.contains("read:ParamBodyAngleX:ParamBodyAngleX:1.0"), () -> "Got: " + lines);
            assertTrue(lines.contains("mut_blocked:True"), () -> "Got: " + lines);

            plugin.disable();
            plugin.shutdown();
        } finally {
            scope.close();
            paramCoordinator.close();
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

    private static final class MutableParameter implements Parameter {
        private final ParameterId id;
        private float value;

        private MutableParameter(final String id, final float value) {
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

    private static final class MutablePart implements Part {
        private final PartId id;
        private float opacity;

        private MutablePart(final String id, final float opacity) {
            this.id = new PartId(id);
            this.opacity = opacity;
        }

        @Override
        public PartId id() {
            return id;
        }

        @Override
        public void setName(final String name) {}

        @Override
        public float getOpacity() {
            return opacity;
        }

        @Override
        public int parentIndex() {
            return -1;
        }

        @Override
        public void setOpacity(final float opacity) {
            this.opacity = opacity;
        }
    }
}
