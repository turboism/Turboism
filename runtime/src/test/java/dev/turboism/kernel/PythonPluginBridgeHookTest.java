package dev.turboism.kernel;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.lifecycle.DynamicHookEntrypoint;
import dev.turboism.adapter.cubism.lifecycle.EditorLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectHookRegistry;
import dev.turboism.adapter.cubism.lifecycle.EditorObjectLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ParameterHookRegistry;
import dev.turboism.adapter.cubism.lifecycle.ParameterLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.PartHookRegistry;
import dev.turboism.adapter.cubism.lifecycle.PartLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ProjectFileLifecycleCoordinator;
import dev.turboism.adapter.cubism.lifecycle.ProjectLifecycleHookRegistry;
import dev.turboism.core.event.PluginEventBus;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.RuntimeScheduler;
import dev.turboism.permissions.PermissionChecker;
import dev.turboism.script.host.PythonHostConfiguration;
import dev.turboism.script.host.PythonHostManager;
import dev.turboism.script.host.PythonPluginSpec;
import dev.turboism.sdk.cubism.CubismPlugin;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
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
import dev.turboism.testkit.RuntimeTestKit;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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

    @Test
    void syncVoidHooksCompleteBeforeHostReturnsAndPropagateExceptionsToHostLogger() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final Path pluginDir = home.resolve("plugins/cubism-sync-void-hooks");
        Files.createDirectories(pluginDir);
        final Path dataDir = home.resolve("data/cubism-sync-void-hooks");
        Files.createDirectories(dataDir);
        final Path logFile = dataDir.resolve("sync-void-log.txt");
        final Path failFlag = dataDir.resolve("fail.flag");
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                import time
                from pathlib import Path

                LOG = Path("__LOG_FILE__")
                FAIL = Path("__FAIL_FLAG__")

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

                def before_editor_exit(editor):
                    if FAIL.exists():
                        raise RuntimeError("boom-before-exit")
                    time.sleep(0.05)
                    _record(f"before_editor_exit:{editor.host_version}")

                def on_editor_exiting(editor):
                    time.sleep(0.03)
                    _record(f"on_editor_exiting:{editor.host_version}")

                def after_editor_exit(result):
                    time.sleep(0.03)
                    _record(f"after_editor_exit:{result.accepted}")

                def before_save_model(operation):
                    if FAIL.exists():
                        raise RuntimeError("boom-before-save")
                    time.sleep(0.05)
                    _record(f"before_save_model:{operation.display_name}")

                def before_cubism_operation(event):
                    if FAIL.exists():
                        raise RuntimeError("boom-before-op")
                    time.sleep(0.05)
                    _record(f"before_cubism_operation:{event.operation.id()}")
                """.replace("__LOG_FILE__", logFile.toString().replace("\\", "\\\\"))
                .replace("__FAIL_FLAG__", failFlag.toString().replace("\\", "\\\\")));

        final List<String> permIds =
                List.of(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE, PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT);
        final PluginDescriptor descriptor = Stubs.descriptorBuilder("test.python.sync.void")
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

        final EditorLifecycleCoordinator editorCoordinator = new EditorLifecycleCoordinator();
        final ProjectFileLifecycleCoordinator projectFileCoordinator = new ProjectFileLifecycleCoordinator();
        final EditorObjectLifecycleCoordinator editorObjectCoordinator = new EditorObjectLifecycleCoordinator();
        final ProjectLifecycleHookRegistry projectRegistry =
                new ProjectLifecycleHookRegistry(projectFileCoordinator, editorCoordinator);
        final EditorObjectHookRegistry editorObjectRegistry = new EditorObjectHookRegistry(editorObjectCoordinator);
        final List<String> loggedErrors = new CopyOnWriteArrayList<>();
        final PluginLogger recordingLogger = recordingErrorLogger(loggedErrors);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final CubismPlugin plugin =
                    PythonPluginBridge.create(host, descriptor, new PythonPluginSpec(pluginDir, entry, ""), scope);
            plugin.init(context);
            plugin.enable();

            projectRegistry.register(descriptor, List.of(plugin), recordingLogger, scope);
            editorObjectRegistry.register(descriptor, List.of(plugin), recordingLogger, scope);

            // 1. Sync completion order: each Python hook finishes before the host coordinator call returns.
            final EditorLifecycleCoordinator.ExitInvocation exitInv = editorCoordinator.beginExit("5.3.02");
            assertEquals(
                    List.of("before_editor_exit:5.3.02"),
                    Files.readAllLines(logFile),
                    "beforeEditorExit must complete synchronously before beginExit returns");

            editorCoordinator.completeExit(exitInv, true, null);
            assertEquals(
                    List.of("before_editor_exit:5.3.02", "on_editor_exiting:5.3.02", "after_editor_exit:True"),
                    Files.readAllLines(logFile),
                    "onEditorExiting and afterEditorExit must complete synchronously before completeExit returns");

            final ProjectFileOperation saveOp = new ProjectFileOperation(
                    ProjectContentKind.MODEL,
                    ProjectFileOperationType.SAVE,
                    Optional.of("model-1"),
                    "Hero.cmo3",
                    Optional.of("Hero.cmo3"));
            projectFileCoordinator.begin(saveOp);
            assertTrue(
                    Files.readAllLines(logFile).contains("before_save_model:Hero.cmo3"),
                    "beforeSaveModel must complete synchronously before ProjectFileLifecycleCoordinator.begin returns");

            final AtomicReference<List<String>> linesAtHostOpBody = new AtomicReference<>(List.of());
            editorObjectCoordinator
                    .semantic()
                    .runConfirmed(CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), () -> {
                        try {
                            linesAtHostOpBody.set(Files.readAllLines(logFile));
                        } catch (Exception e) {
                            throw new RuntimeException(e);
                        }
                    });
            assertTrue(
                    linesAtHostOpBody.get().stream().anyMatch(line -> line.startsWith("before_cubism_operation:")),
                    "beforeCubismOperation must complete synchronously before host operation executes");
            assertTrue(loggedErrors.isEmpty(), () -> "Expected no errors in happy path, got: " + loggedErrors);

            // 2. Exception propagation: Python exceptions reach host PluginLogger without breaking host isolation.
            Files.writeString(failFlag, "1");
            editorCoordinator.beginExit("5.3.02");
            projectFileCoordinator.begin(saveOp);
            editorObjectCoordinator
                    .semantic()
                    .runConfirmed(CubismOperation.UNDO, CubismOperationOrigin.UNDO, Optional.empty(), () -> {});

            assertTrue(
                    loggedErrors.stream()
                            .anyMatch(e -> e.contains("beforeEditorExit") && e.contains("boom-before-exit")),
                    () -> "Expected beforeEditorExit failure in PluginLogger, got: " + loggedErrors);
            assertTrue(
                    loggedErrors.stream()
                            .anyMatch(e -> e.contains("beforeSaveModel") && e.contains("boom-before-save")),
                    () -> "Expected beforeSaveModel failure in PluginLogger, got: " + loggedErrors);
            assertTrue(
                    loggedErrors.stream()
                            .anyMatch(e -> e.contains("beforeCubismOperation") && e.contains("boom-before-op")),
                    () -> "Expected beforeCubismOperation failure in PluginLogger, got: " + loggedErrors);

            plugin.disable();
            plugin.shutdown();
        } finally {
            scope.close();
            editorCoordinator.close();
            projectFileCoordinator.close();
            editorObjectCoordinator.close();
        }
    }

    @Test
    void syncVoidHookOnSwingEdtSupportsInlineReadOnlyRpcAndEnforcesBoundedEdtTimeout() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final Path pluginDir = home.resolve("plugins/cubism-sync-void-edt");
        Files.createDirectories(pluginDir);
        final Path dataDir = home.resolve("data/cubism-sync-void-edt");
        Files.createDirectories(dataDir);
        final Path logFile = dataDir.resolve("edt-sync-void.txt");
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                import time
                from pathlib import Path

                LOG = Path("__LOG_FILE__")
                _CTX = None

                def _record(msg):
                    with LOG.open("a", encoding="utf-8") as f:
                        f.write(msg + "\\n")

                def init(ctx):
                    global _CTX
                    _CTX = ctx

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass

                def before_save_model(operation):
                    plugin_id = _CTX.descriptor().id()
                    _record(f"edt_save:{plugin_id}:{operation.display_name}")

                def before_editor_exit(editor):
                    time.sleep(0.6)
                """.replace("__LOG_FILE__", logFile.toString().replace("\\", "\\\\")));

        final List<String> permIds =
                List.of(PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE, PermissionIds.TURBOISM_CUBISM_MODEL_INTERCEPT);
        final PluginDescriptor descriptor = Stubs.descriptorBuilder("test.python.sync.void.edt")
                .license("Test")
                .permissions(permIds.stream().map(Stubs::permissionRef).toList())
                .build();

        final DisposableScope scope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .descriptor(descriptor)
                .disposableScope(scope)
                .paths(dev.turboism.test.plugin.FakePluginPaths.of(dataDir))
                .permissions(
                        permIds.stream().map(PythonPluginBridgeHookTest::perm).toList())
                .build();

        final EditorLifecycleCoordinator editorCoordinator = new EditorLifecycleCoordinator();
        final ProjectFileLifecycleCoordinator projectFileCoordinator = new ProjectFileLifecycleCoordinator();
        final ProjectLifecycleHookRegistry projectRegistry =
                new ProjectLifecycleHookRegistry(projectFileCoordinator, editorCoordinator);
        final List<String> loggedErrors = new CopyOnWriteArrayList<>();
        final PluginLogger recordingLogger = recordingErrorLogger(loggedErrors);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final CubismPlugin plugin =
                    PythonPluginBridge.create(host, descriptor, new PythonPluginSpec(pluginDir, entry, ""), scope);
            plugin.init(context);
            plugin.enable();

            projectRegistry.register(descriptor, List.of(plugin), recordingLogger, scope);

            final ProjectFileOperation saveOp = new ProjectFileOperation(
                    ProjectContentKind.MODEL,
                    ProjectFileOperationType.SAVE,
                    Optional.of("model-edt"),
                    "EdtHero.cmo3",
                    Optional.of("EdtHero.cmo3"));

            final AtomicReference<Throwable> edtErr = new AtomicReference<>();
            final AtomicReference<Long> exitElapsedMs = new AtomicReference<>(0L);
            SwingUtilities.invokeAndWait(() -> {
                try {
                    projectFileCoordinator.begin(saveOp);
                    final long startNanos = System.nanoTime();
                    editorCoordinator.beginExit("5.3.02");
                    exitElapsedMs.set(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos));
                } catch (Throwable failure) {
                    edtErr.set(failure);
                }
            });

            assertEquals(null, edtErr.get(), "Swing EDT sync void hooks must not throw uncaught exceptions");
            assertEquals(
                    List.of("edt_save:test.python.sync.void.edt:EdtHero.cmo3"),
                    Files.readAllLines(logFile),
                    "beforeSaveModel on Swing EDT must complete inline read-only host RPC without deadlock");
            assertTrue(
                    loggedErrors.stream().anyMatch(e -> e.contains("beforeEditorExit")),
                    () -> "Slow beforeEditorExit on Swing EDT must time out and report to PluginLogger: "
                            + loggedErrors);
            assertTrue(
                    exitElapsedMs.get() < 550L,
                    () -> "EDT sync void hook should be bounded by 250ms EDT timeout, elapsedMs="
                            + exitElapsedMs.get());

            plugin.disable();
            plugin.shutdown();
        } finally {
            scope.close();
            editorCoordinator.close();
            projectFileCoordinator.close();
        }
    }

    @Test
    void asyncObserveVoidHooksReportSlowAndFailureDiagnosticsToPluginEventBus() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final Path pluginDir = home.resolve("plugins/cubism-async-void-telemetry");
        Files.createDirectories(pluginDir);
        final Path dataDir = home.resolve("data/cubism-async-void-telemetry");
        Files.createDirectories(dataDir);
        final Path entry = pluginDir.resolve("main.py");
        Files.writeString(entry, """
                import time

                def init(ctx):
                    pass

                def enable():
                    pass

                def disable():
                    pass

                def shutdown():
                    pass

                def after_set_parameter_value(param, value):
                    time.sleep(0.08)

                def on_part_opacity_changed(part, old_opacity, new_opacity):
                    raise RuntimeError("observe-boom")
                """);

        final List<String> permIds = List.of(
                PermissionIds.TURBOISM_CUBISM_MODEL_OBSERVE,
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_PARAMETER_READ);
        final PluginDescriptor descriptor = Stubs.descriptorBuilder("test.python.async.telemetry")
                .license("Test")
                .permissions(permIds.stream().map(Stubs::permissionRef).toList())
                .build();

        final RuntimeScheduler scheduler = RuntimeTestKit.scheduler();
        final DisposableScope scope = new DisposableScope();
        final List<RuntimeEventBroker.DeliveryDiagnostic> diagnostics = new CopyOnWriteArrayList<>();
        final CountDownLatch slowLatch = new CountDownLatch(1);
        final CountDownLatch failedLatch = new CountDownLatch(1);
        final RuntimeEventBroker broker = new RuntimeEventBroker(
                scheduler,
                64,
                diag -> {
                    diagnostics.add(diag);
                    if (diag.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_SLOW
                            && "ParameterHooks#afterSetParameterValue".equals(diag.eventType())) {
                        slowLatch.countDown();
                    }
                    if (diag.code() == RuntimeEventBroker.DeliveryDiagnostic.Code.SUBSCRIBER_FAILED
                            && "PartHooks#onPartOpacityChanged".equals(diag.eventType())) {
                        failedLatch.countDown();
                    }
                },
                ignored -> {},
                Duration.ofMillis(30));
        final var owner = broker.admit(descriptor.id());
        owner.activate();
        final PluginEventBus eventBus = new PluginEventBus(broker, owner.key(), PermissionChecker.allowAll());

        final PluginContext context = FakePluginContext.builder()
                .descriptor(descriptor)
                .disposableScope(scope)
                .paths(dev.turboism.test.plugin.FakePluginPaths.of(dataDir))
                .eventBus(eventBus)
                .permissions(
                        permIds.stream().map(PythonPluginBridgeHookTest::perm).toList())
                .build();

        final ParameterLifecycleCoordinator paramCoordinator = new ParameterLifecycleCoordinator();
        final PartLifecycleCoordinator partCoordinator = new PartLifecycleCoordinator();
        final ParameterHookRegistry paramRegistry = new ParameterHookRegistry(paramCoordinator);
        final PartHookRegistry partRegistry = new PartHookRegistry(partCoordinator);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final CubismPlugin plugin =
                    PythonPluginBridge.create(host, descriptor, new PythonPluginSpec(pluginDir, entry, ""), scope);
            plugin.init(context);
            plugin.enable();

            paramRegistry.register(descriptor, List.of(plugin), Stubs.noopLogger(), scope);
            partRegistry.register(descriptor, List.of(plugin), Stubs.noopLogger(), scope);

            final MutableParameter param = new MutableParameter("ParamAngleX", 0.0f);
            paramCoordinator.setValue(param, 1.5f, value -> param.value = value);
            paramCoordinator.awaitIdle();

            final MutablePart part = new MutablePart("PartHead", 0.5f);
            partCoordinator.setOpacity(part, 0.9f, value -> part.opacity = value);
            partCoordinator.awaitIdle();

            assertTrue(
                    slowLatch.await(10, TimeUnit.SECONDS),
                    () -> "Expected SLOW_DELIVERY diagnostic for ParameterHooks#afterSetParameterValue, got: "
                            + diagnostics);
            assertTrue(
                    failedLatch.await(10, TimeUnit.SECONDS),
                    () -> "Expected SUBSCRIBER_FAILED diagnostic for PartHooks#onPartOpacityChanged, got: "
                            + diagnostics);

            plugin.disable();
            plugin.shutdown();
        } finally {
            scope.close();
            paramCoordinator.close();
            partCoordinator.close();
            scheduler.shutdown();
        }
    }

    private static PluginLogger recordingErrorLogger(final List<String> errors) {
        return new PluginLogger() {
            @Override
            public void debug(final String message) {}

            @Override
            public void info(final String message) {}

            @Override
            public void warn(final String message) {}

            @Override
            public void error(final String message) {
                errors.add(message);
            }

            @Override
            public void error(final String message, final Throwable throwable) {
                errors.add(message + " | " + (throwable == null ? "" : throwable.getMessage()));
            }
        };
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
