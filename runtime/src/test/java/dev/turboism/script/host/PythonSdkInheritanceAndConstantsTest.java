package dev.turboism.script.host;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.script.RuntimeScriptService;
import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.backup.BackupSyncTarget;
import dev.turboism.sdk.cubism.backup.EditorAutoBackupService;
import dev.turboism.sdk.cubism.edit.CancelSource;
import dev.turboism.sdk.cubism.edit.EditCancelledException;
import dev.turboism.sdk.cubism.edit.EditUnavailableException;
import dev.turboism.sdk.cubism.id.DeformerId;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.id.ModelObjectId;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.cubism.model.Deformer;
import dev.turboism.sdk.cubism.model.Deformers;
import dev.turboism.sdk.cubism.model.Drawables;
import dev.turboism.sdk.cubism.model.Glues;
import dev.turboism.sdk.cubism.model.Parameters;
import dev.turboism.sdk.cubism.model.Part;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.Parts;
import dev.turboism.sdk.cubism.model.RotationDeformer;
import dev.turboism.sdk.cubism.model.WarpDeformer;
import dev.turboism.sdk.cubism.service.query.ModelHierarchyQueryService;
import dev.turboism.sdk.cubism.temporarydeform.TemporaryDeformRenderScene;
import dev.turboism.sdk.permission.PermissionIds;
import dev.turboism.sdk.permission.PluginPermission;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.runtime.RuntimeSettings;
import dev.turboism.sdk.script.ScriptId;
import dev.turboism.sdk.script.ScriptRunHandle;
import dev.turboism.sdk.script.ScriptRunRequest;
import dev.turboism.sdk.script.ScriptRunResult;
import dev.turboism.sdk.script.ScriptRunStatus;
import dev.turboism.sdk.ui.CanvasHintHandle;
import dev.turboism.sdk.ui.ConditionalCanvasHint;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.sdk.ui.appearance.model.PartAppearance;
import dev.turboism.test.plugin.FakePluginContext;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

final class PythonSdkInheritanceAndConstantsTest {

    @TempDir
    Path home;

    @Test
    void executesInheritedMethodsExceptionHierarchyAndStaticConstantsEndToEnd() throws Exception {
        final PythonHostConfiguration config = PythonHostConfiguration.resolve(home);
        assertTrue(config.enabled(), "Python 3.10+ interpreter is required for E2E verification");

        final WarpDeformer fakeWarp = fakeWarpDeformer("D_WARP_HEAD", "Warp Head", 3);
        final RotationDeformer fakeRotation = fakeRotationDeformer("D_ROT_NECK", "Rotation Neck", 5);
        final Part fakePart = fakePart("PART_HAIR", "Hair Part");
        final AtomicBoolean hintClosed = new AtomicBoolean(false);
        final AtomicInteger hintRenewed = new AtomicInteger(0);
        final CanvasHintHandle fakeHintHandle = new CanvasHintHandle() {
            @Override
            public void renew() {
                hintRenewed.incrementAndGet();
            }

            @Override
            public void close() {
                hintClosed.set(true);
            }
        };

        final CubismModel fakeModel = fakeModel(fakeWarp, fakeRotation, fakePart);
        final CubismFacade facade = fakeFacade(fakeModel);
        final UiHostCapabilityService uiHost = fakeUiHost(fakeHintHandle);
        final ModelHierarchyQueryService hierarchyQuery = fakeHierarchyQuery();
        final AtomicReference<BackupSyncTarget> registeredSyncTarget = new AtomicReference<>();
        final EditorAutoBackupService autoBackupService = fakeAutoBackupService(registeredSyncTarget);

        final List<String> permissions = List.of(
                PermissionIds.TURBOISM_CUBISM_PROJECT_READ,
                PermissionIds.TURBOISM_CUBISM_MODEL_READ,
                PermissionIds.TURBOISM_CUBISM_MODEL_WRITE,
                PermissionIds.TURBOISM_CUBISM_BACKUP_OBSERVE,
                PermissionIds.TURBOISM_UI_CANVAS_HINT);

        final DisposableScope pluginScope = new DisposableScope();
        final PluginContext context = FakePluginContext.builder()
                .cubism(facade)
                .disposableScope(pluginScope)
                .service(UiHostCapabilityService.class, uiHost)
                .service(ModelHierarchyQueryService.class, hierarchyQuery)
                .service(EditorAutoBackupService.class, autoBackupService)
                .permissions(permissions.stream()
                        .map(PythonSdkInheritanceAndConstantsTest::perm)
                        .toList())
                .build();

        writeScript("inheritance-and-constants", "inheritance.constants", permissions, """
                from turboism import active_context
                from turboism._runtime import SdkEnum, _current_connection
                from turboism.cubism import CubismServiceException
                from turboism.cubism.backup import BackupSyncTarget, EditorAutoBackupService
                from turboism.cubism.edit import (
                    EditCancelledException,
                    EditSessionException,
                    EditUnavailableException,
                )
                from turboism.cubism.id import ModelObjectId
                from turboism.cubism.mesh.automesh import AutoMeshResult
                from turboism.cubism.model import (
                    Deformer,
                    Part,
                    PartAppearanceAccess,
                    PartId,
                    RotationDeformer,
                    WarpDeformer,
                )
                from turboism.cubism.service.query import ModelHierarchyQueryService
                from turboism.cubism.temporarydeform import TemporaryDeformRenderScene
                from turboism.permission import PermissionIds
                from turboism.plugin import Registration
                from turboism.runtime import RuntimeSettings
                from turboism.ui import (
                    CanvasHintHandle,
                    CanvasHintNotification,
                    ConditionalCanvasHint,
                    UiHostCapabilityService,
                )

                ctx = active_context()

                # 1. PermissionIds string constants stay 1:1 with runtime KNOWN_IDS
                perm_consts = {
                    k: v for k, v in PermissionIds.__dict__.items()
                    if k.isupper() and k != "KNOWN_IDS"
                }
                assert len(perm_consts) > 0, "PermissionIds must expose string constants"
                known_ids = PermissionIds.KNOWN_IDS
                assert isinstance(known_ids, list), f"expected list for KNOWN_IDS, got {type(known_ids)}"
                assert len(known_ids) == len(perm_consts), "KNOWN_IDS must have one entry per permission constant"
                assert set(known_ids) == set(perm_consts.values()), "KNOWN_IDS must match all permission constants"
                assert PermissionIds.TURBOISM_CUBISM_MODEL_READ == "turboism.cubism.model.read"
                print("PYTHON_PERMISSION_IDS=" + ",".join(sorted(known_ids)))

                # 2. All 4 runtime-initialized static final constants
                locales = RuntimeSettings.LOCALE_OPTIONS
                assert locales == ["system", "en", "ja", "ko", "zh-Hans", "zh-Hant"], f"unexpected locales: {locales}"
                assert RuntimeSettings.DEFAULT_MAX_LOG_STORAGE_MIB == 100
                empty_scene = TemporaryDeformRenderScene.EMPTY
                assert isinstance(empty_scene, TemporaryDeformRenderScene)
                assert empty_scene.line_layers == [] and empty_scene.point_layers == []
                cadence = ConditionalCanvasHint.DEFAULT_CADENCE
                assert abs(cadence - 1.0) < 1e-6, f"unexpected cadence: {cadence}"

                # 3. Inherited methods on WarpDeformer, RotationDeformer, and Part
                model = ctx.cubism().model().active()
                warp = model.deformers().create_warp("Warp Head", None, -1, 2, 2)
                assert isinstance(warp, WarpDeformer)
                assert isinstance(warp, Deformer)
                assert warp.id().value == "D_WARP_HEAD"
                assert warp.name() == "Warp Head"
                assert warp.index() == 3

                rot = model.deformers().create_rotation("Rotation Neck", None, -1)
                assert isinstance(rot, RotationDeformer)
                assert isinstance(rot, Deformer)
                assert rot.id().value == "D_ROT_NECK"
                assert rot.name() == "Rotation Neck"
                assert rot.index() == 5

                part = model.parts().find(PartId("PART_HAIR"))
                assert isinstance(part, Part)
                assert isinstance(part, PartAppearanceAccess)
                assert part.name() == "Hair Part"
                assert part.ui() is not None

                # 4. CanvasHintHandle inherits Registration and resolves close() through Registration.close()
                import math
                assert CanvasHintNotification.DEFAULT_DURATION_SECONDS == 5.0
                assert math.isinf(CanvasHintNotification.UNTIL_DISMISSED) and CanvasHintNotification.UNTIL_DISMISSED > 0
                ui_host = ctx.services().require(UiHostCapabilityService)
                hint = ui_host.notify_canvas_hint(
                    CanvasHintNotification("hint-1", "hello", CanvasHintNotification.DEFAULT_DURATION_SECONDS)
                )
                assert isinstance(hint, CanvasHintHandle)
                assert isinstance(hint, Registration)
                hint.renew()
                hint.close()

                # 5. Exception hierarchy: catch EditCancelledException & EditUnavailableException via CubismServiceException
                hierarchy = ctx.services().require(ModelHierarchyQueryService)
                caught_cancel = False
                try:
                    hierarchy.find_node(ModelObjectId("THROW_CANCEL"))
                except CubismServiceException as err:
                    assert isinstance(err, EditCancelledException)
                    assert isinstance(err, EditSessionException)
                    caught_cancel = True
                assert caught_cancel, "EditCancelledException must be caught by except CubismServiceException"

                caught_unavail = False
                try:
                    hierarchy.find_node(ModelObjectId("THROW_UNAVAILABLE"))
                except CubismServiceException as err:
                    assert isinstance(err, EditUnavailableException)
                    assert isinstance(err, EditSessionException)
                    caught_unavail = True
                assert caught_unavail, "EditUnavailableException must be caught by except CubismServiceException"
                assert EditCancelledException.CODE == "cubism.edit.cancelled"
                assert EditUnavailableException.CODE == "cubism.edit.unavailable"

                # 6. Interface-implementing enums: isinstance, $e wire encoding, and gateway round-trip
                assert isinstance(AutoMeshResult.Cancelled.INSTANCE, SdkEnum)
                assert isinstance(AutoMeshResult.Cancelled.INSTANCE, AutoMeshResult)
                assert isinstance(BackupSyncTarget.Noop.INSTANCE, SdkEnum)
                assert isinstance(BackupSyncTarget.Noop.INSTANCE, BackupSyncTarget)
                conn = _current_connection()
                assert conn.to_wire(AutoMeshResult.Cancelled.INSTANCE) == {
                    "$e": "dev.turboism.sdk.cubism.mesh.automesh.AutoMeshResult$Cancelled",
                    "v": "INSTANCE",
                }
                assert conn.to_wire(BackupSyncTarget.Noop.INSTANCE) == {
                    "$e": "dev.turboism.sdk.cubism.backup.BackupSyncTarget$Noop",
                    "v": "INSTANCE",
                }
                noop_from_java = BackupSyncTarget.noop()
                assert noop_from_java is BackupSyncTarget.Noop.INSTANCE
                assert isinstance(noop_from_java, BackupSyncTarget)
                backup_svc = ctx.services().require(EditorAutoBackupService)
                sync_reg = backup_svc.register_sync_target(BackupSyncTarget.Noop.INSTANCE)
                assert isinstance(sync_reg, Registration)
                sync_reg.close()

                print("INHERITANCE_AND_CONSTANTS_OK")
                """);

        try (PythonHostManager host = new PythonHostManager(config, ignored -> {})) {
            final RuntimeScriptService service =
                    new RuntimeScriptService(home, context, pluginScope, host, ignored -> {});
            final ScriptRunHandle handle =
                    service.run(new ScriptRunRequest(new ScriptId("inheritance.constants"), Map.of()));
            final ScriptRunResult result =
                    handle.completion().toCompletableFuture().get(20, TimeUnit.SECONDS);

            assertEquals(
                    ScriptRunStatus.SUCCEEDED,
                    result.status(),
                    () -> "Script failed: " + result.failure() + " / output=" + result.output());
            assertTrue(result.output().contains("INHERITANCE_AND_CONSTANTS_OK"), result.output());
            assertEquals(1, hintRenewed.get(), "CanvasHintHandle.renew() must dispatch to host");
            assertTrue(hintClosed.get(), "CanvasHintHandle.close() must dispatch through Registration.close()");
            assertSame(
                    BackupSyncTarget.Noop.INSTANCE,
                    registeredSyncTarget.get(),
                    "BackupSyncTarget.Noop.INSTANCE must round-trip through gateway as BackupSyncTarget");
            final String pythonPermissionIdsLine = result.output()
                    .lines()
                    .filter(line -> line.startsWith("PYTHON_PERMISSION_IDS="))
                    .findFirst()
                    .orElseThrow(
                            () -> new AssertionError("Missing PYTHON_PERMISSION_IDS marker in: " + result.output()));
            final java.util.Set<String> pythonKnownIds = java.util.Set.of(pythonPermissionIdsLine
                    .substring("PYTHON_PERMISSION_IDS=".length())
                    .split(","));
            assertTrue(!PermissionIds.KNOWN_IDS.isEmpty(), "Java PermissionIds.KNOWN_IDS must not be empty");
            assertEquals(
                    PermissionIds.KNOWN_IDS,
                    pythonKnownIds,
                    "Python SDK PermissionIds.KNOWN_IDS must match Java PermissionIds.KNOWN_IDS");
            assertEquals(List.of("system", "en", "ja", "ko", "zh-Hans", "zh-Hant"), RuntimeSettings.LOCALE_OPTIONS);
            assertEquals(0, TemporaryDeformRenderScene.EMPTY.lineLayers().size());
            assertEquals(1.0, ConditionalCanvasHint.DEFAULT_CADENCE.toMillis() / 1000.0, 1e-6);
        } finally {
            pluginScope.close();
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

    private static WarpDeformer fakeWarpDeformer(final String id, final String name, final int index) {
        return (WarpDeformer) Proxy.newProxyInstance(
                WarpDeformer.class.getClassLoader(),
                new Class<?>[] {WarpDeformer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new DeformerId(id);
                    case "name" -> name;
                    case "index" -> index;
                    case "toString" -> "FakeWarpDeformer(" + id + ")";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static RotationDeformer fakeRotationDeformer(final String id, final String name, final int index) {
        return (RotationDeformer) Proxy.newProxyInstance(
                RotationDeformer.class.getClassLoader(),
                new Class<?>[] {RotationDeformer.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new DeformerId(id);
                    case "name" -> name;
                    case "index" -> index;
                    case "toString" -> "FakeRotationDeformer(" + id + ")";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static Part fakePart(final String id, final String name) {
        return (Part) Proxy.newProxyInstance(
                Part.class.getClassLoader(),
                new Class<?>[] {Part.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new PartId(id);
                    case "name" -> name;
                    case "ui" -> PartAppearance.unavailable();
                    case "toString" -> "FakePart(" + id + ")";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static CubismModel fakeModel(final WarpDeformer warp, final RotationDeformer rotation, final Part part) {
        final Deformers deformers = (Deformers) Proxy.newProxyInstance(
                Deformers.class.getClassLoader(),
                new Class<?>[] {Deformers.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "createWarp" -> warp;
                    case "createRotation" -> rotation;
                    case "find" -> {
                        final DeformerId id = (DeformerId) args[0];
                        if ("THROW_CANCEL".equals(id.value())) {
                            throw new EditCancelledException(CancelSource.USER);
                        }
                        if ("THROW_UNAVAILABLE".equals(id.value())) {
                            throw new EditUnavailableException("edit session unavailable");
                        }
                        yield warp;
                    }
                    case "all" -> List.<Deformer>of(warp, rotation);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final Parts parts = (Parts) Proxy.newProxyInstance(
                Parts.class.getClassLoader(),
                new Class<?>[] {Parts.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "find" -> part;
                    case "all" -> List.of(part);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        final Parameters emptyParams = (Parameters) Proxy.newProxyInstance(
                Parameters.class.getClassLoader(),
                new Class<?>[] {Parameters.class},
                (proxy, method, args) -> List.of());
        final Drawables emptyDrawables = (Drawables) Proxy.newProxyInstance(
                Drawables.class.getClassLoader(), new Class<?>[] {Drawables.class}, (proxy, method, args) -> List.of());
        final Glues emptyGlues = (Glues) Proxy.newProxyInstance(
                Glues.class.getClassLoader(), new Class<?>[] {Glues.class}, (proxy, method, args) -> List.of());
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "id" -> new ModelId("model-inheritance-test");
                    case "parameters" -> emptyParams;
                    case "drawables" -> emptyDrawables;
                    case "deformers" -> deformers;
                    case "parts" -> parts;
                    case "glues" -> emptyGlues;
                    case "toString" -> "FakeCubismModel";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static CubismFacade fakeFacade(final CubismModel model) {
        final CubismModelAccess access = (CubismModelAccess) Proxy.newProxyInstance(
                CubismModelAccess.class.getClassLoader(),
                new Class<?>[] {CubismModelAccess.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "active" -> model;
                    case "findActive" -> Optional.of(model);
                    case "isAvailable" -> true;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        return (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "isHostPresent" -> true;
                    case "model" -> access;
                    case "activeModel" -> Optional.of(model);
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static ModelHierarchyQueryService fakeHierarchyQuery() {
        return (ModelHierarchyQueryService) Proxy.newProxyInstance(
                ModelHierarchyQueryService.class.getClassLoader(),
                new Class<?>[] {ModelHierarchyQueryService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "findNode" -> {
                        final ModelObjectId id = (ModelObjectId) args[0];
                        if ("THROW_CANCEL".equals(id.value())) {
                            throw new EditCancelledException(CancelSource.USER);
                        }
                        if ("THROW_UNAVAILABLE".equals(id.value())) {
                            throw new EditUnavailableException("edit session unavailable");
                        }
                        yield Optional.empty();
                    }
                    case "isAvailable" -> true;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static UiHostCapabilityService fakeUiHost(final CanvasHintHandle handle) {
        return (UiHostCapabilityService) Proxy.newProxyInstance(
                UiHostCapabilityService.class.getClassLoader(),
                new Class<?>[] {UiHostCapabilityService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "notifyCanvasHint" -> handle;
                    case "isAvailable" -> true;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }

    private static EditorAutoBackupService fakeAutoBackupService(final AtomicReference<BackupSyncTarget> captured) {
        return (EditorAutoBackupService) Proxy.newProxyInstance(
                EditorAutoBackupService.class.getClassLoader(),
                new Class<?>[] {EditorAutoBackupService.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "registerSyncTarget" -> {
                        captured.set((BackupSyncTarget) args[0]);
                        yield (Registration) () -> {};
                    }
                    case "isAvailable" -> true;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
    }
}
