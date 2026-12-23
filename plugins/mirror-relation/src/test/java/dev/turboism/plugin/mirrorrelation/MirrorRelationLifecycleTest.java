package dev.turboism.plugin.mirrorrelation;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectRegistry;
import dev.turboism.test.plugin.NoopPluginLogger;
import dev.turboism.test.storage.InMemoryPluginStorage;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class MirrorRelationLifecycleTest {

    @Test
    void documentOpenCreateAndSwitchActiveRestoreDirectlyWithoutRetryTimers() throws Exception {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final List<String> readPaths = new CopyOnWriteArrayList<>();
        final AtomicReference<String> activeGuid = new AtomicReference<>("model-a");

        final CubismModel modelA = stubModel("model-a");
        final CubismModel modelB = stubModel("model-b");
        final CubismModel modelC = stubModel("model-c");
        final CubismModelAccess modelAccess = new CubismModelAccess() {
            @Override
            public CubismModel active() {
                final String guid = activeGuid.get();
                if ("model-a".equals(guid)) {
                    return modelA;
                }
                if ("model-b".equals(guid)) {
                    return modelB;
                }
                if ("model-c".equals(guid)) {
                    return modelC;
                }
                throw new IllegalStateException("no active model");
            }
        };

        final var trackingStorage = (dev.turboism.sdk.storage.PluginStorage) Proxy.newProxyInstance(
                dev.turboism.sdk.storage.PluginStorage.class.getClassLoader(),
                new Class<?>[] {dev.turboism.sdk.storage.PluginStorage.class},
                (proxy, method, args) -> {
                    if (method.getName().startsWith("read") && args != null) {
                        for (final Object arg : args) {
                            if (arg instanceof dev.turboism.sdk.storage.StoragePath path) {
                                readPaths.add(path.toString());
                            }
                        }
                    }
                    return method.invoke(storage, args);
                });

        final PluginContext context = testContext(modelAccess, trackingStorage);
        final MirrorRelationPlugin plugin = new MirrorRelationPlugin();
        plugin.init(context);
        plugin.enable();

        try {
            // OPEN for model-b triggers direct restore without any Swing retry timer.
            activeGuid.set("model-b");
            plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.OPEN, true, Optional.of("doc-b"), Optional.empty()));

            // CREATE for model-c triggers direct restore.
            activeGuid.set("model-c");
            plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.CREATE, true, Optional.of("doc-c"), Optional.empty()));

            // SWITCH_ACTIVE back to model-a does not throw or schedule timers.
            activeGuid.set("model-a");
            plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE,
                    true,
                    Optional.of("doc-a"),
                    Optional.empty()));

            // Wait for the background storageIo executor to complete all 3 async loads before shutdown.
            final long deadlineNanos = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(2);
            while (System.nanoTime() < deadlineNanos
                    && readPaths.stream()
                                    .filter(p -> p.contains("model-"))
                                    .distinct()
                                    .count()
                            < 3) {
                Thread.sleep(10);
            }

            assertTrue(
                    readPaths.stream().anyMatch(path -> path.contains("model-a")),
                    "expected model-a restore read: " + readPaths);
            assertTrue(
                    readPaths.stream().anyMatch(path -> path.contains("model-b")),
                    "expected model-b restore read on OPEN: " + readPaths);
            assertTrue(
                    readPaths.stream().anyMatch(path -> path.contains("model-c")),
                    "expected model-c restore read on CREATE: " + readPaths);
        } finally {
            plugin.shutdown();
        }
        assertEquals(
                3,
                readPaths.stream().filter(p -> p.contains("model-")).distinct().count());
    }

    private static CubismModel stubModel(final String guid) {
        return (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> "id".equals(method.getName()) ? new ModelId(guid) : null);
    }

    private static PluginContext testContext(
            final CubismModelAccess modelAccess, final dev.turboism.sdk.storage.PluginStorage storage) {
        final DisposableScope scope = new DisposableScope();
        final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, args) -> "model".equals(method.getName()) ? modelAccess : Optional.empty());
        final ObjectMirrorRelationService mirrorService = (ObjectMirrorRelationService) Proxy.newProxyInstance(
                ObjectMirrorRelationService.class.getClassLoader(),
                new Class<?>[] {ObjectMirrorRelationService.class},
                (proxy, method, args) -> {
                    if ("isAvailable".equals(method.getName())) {
                        return false;
                    }
                    return (dev.turboism.sdk.plugin.Registration) () -> {};
                });
        final PartsTreeCustomObjectRegistry partsTree = (PartsTreeCustomObjectRegistry) Proxy.newProxyInstance(
                PartsTreeCustomObjectRegistry.class.getClassLoader(),
                new Class<?>[] {PartsTreeCustomObjectRegistry.class},
                (proxy, method, args) -> "isAvailable".equals(method.getName()) ? false : null);
        final ContextMenuRegistry contextMenus = contribution -> () -> {};
        final dev.turboism.sdk.action.ActionRegistry actions = (id, action) -> () -> {};

        return (PluginContext) Proxy.newProxyInstance(
                PluginContext.class.getClassLoader(),
                new Class<?>[] {PluginContext.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "logger" -> NoopPluginLogger.INSTANCE;
                    case "localization" ->
                        (dev.turboism.sdk.i18n.PluginLocalization) Proxy.newProxyInstance(
                                dev.turboism.sdk.i18n.PluginLocalization.class.getClassLoader(),
                                new Class<?>[] {dev.turboism.sdk.i18n.PluginLocalization.class},
                                (p, m, a) -> switch (m.getName()) {
                                    case "locale" -> java.util.Locale.ROOT;
                                    case "contains" -> true;
                                    default -> a != null && a.length > 0 ? String.valueOf(a[0]) : "";
                                });
                    case "storage" -> storage;
                    case "uiScheduler" -> FakeDirectUiScheduler.direct();
                    case "disposableScope" -> scope;
                    case "actions" -> actions;
                    case "cubism" -> cubism;
                    case "services" ->
                        PluginServices.builder()
                                .install(ObjectMirrorRelationService.class, mirrorService)
                                .install(PartsTreeCustomObjectRegistry.class, partsTree)
                                .install(ContextMenuRegistry.class, contextMenus)
                                .build();
                    default -> null;
                });
    }
}
