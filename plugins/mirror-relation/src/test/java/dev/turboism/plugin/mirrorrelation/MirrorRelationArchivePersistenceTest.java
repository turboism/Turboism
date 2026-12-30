package dev.turboism.plugin.mirrorrelation;

import dev.turboism.plugin.mirrorrelation.domain.MirrorRelationStore;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.sdk.cubism.CubismFacade;
import dev.turboism.sdk.cubism.archive.DocumentArchiveExtensionService;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettingsChangedEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.id.ModelId;
import dev.turboism.sdk.cubism.mirror.MirrorAxisSpec;
import dev.turboism.sdk.cubism.mirror.MirrorDefaultParamPolicy;
import dev.turboism.sdk.cubism.mirror.MirrorObjectKind;
import dev.turboism.sdk.cubism.mirror.MirrorRelationDefinition;
import dev.turboism.sdk.cubism.mirror.MirrorSyncChannels;
import dev.turboism.sdk.cubism.mirror.ObjectMirrorRelationService;
import dev.turboism.sdk.cubism.model.CubismModel;
import dev.turboism.sdk.cubism.model.CubismModelAccess;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginContext;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.ui.context.ContextMenuRegistry;
import dev.turboism.sdk.ui.partstree.PartsTreeCustomObjectRegistry;
import dev.turboism.test.plugin.NoopPluginLogger;
import dev.turboism.test.storage.InMemoryPluginStorage;
import dev.turboism.test.ui.FakeDirectUiScheduler;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class MirrorRelationArchivePersistenceTest {

    @Test
    void readsArchiveFirstFallsBackToDataAndRespectsWriteConfigToProjectFileToggle() throws Exception {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final InMemoryArchiveService archive = new InMemoryArchiveService();
        final List<MirrorRelationDefinition> registered = new CopyOnWriteArrayList<>();

        final MirrorRelationDefinition archiveDef = sampleDefinition("rel-archive", "model-1");
        final MirrorRelationDefinition fallbackDef = sampleDefinition("rel-fallback", "model-2");

        // Pre-populate model-1 in both archive and StorageRoot.DATA -> archive must win.
        archive.writeUtf8(
                "model-1", MirrorRelationStore.ARCHIVE_NAMESPACE, MirrorRelationStore.serialize(List.of(archiveDef)));
        storage.writeUtf8Atomic(
                        MirrorRelationStore.storagePathForModel("model-1"),
                        MirrorRelationStore.serialize(List.of(fallbackDef)))
                .toCompletableFuture()
                .join();

        // Pre-populate model-2 ONLY in StorageRoot.DATA -> fallback must load.
        storage.writeUtf8Atomic(
                        MirrorRelationStore.storagePathForModel("model-2"),
                        MirrorRelationStore.serialize(List.of(fallbackDef)))
                .toCompletableFuture()
                .join();

        final AtomicReference<String> activeGuid = new AtomicReference<>("model-1");
        final CountDownLatch firstRegistered = new CountDownLatch(1);
        final CountDownLatch secondRegistered = new CountDownLatch(2);

        final PluginContext context = testContext(activeGuid, storage, archive, def -> {
            registered.add(def);
            firstRegistered.countDown();
            secondRegistered.countDown();
        });
        final MirrorRelationPlugin plugin = new MirrorRelationPlugin();
        plugin.init(context);
        plugin.enable();

        try {
            assertTrue(firstRegistered.await(3, TimeUnit.SECONDS), "expected model-1 relation to load from archive");
            assertEquals("rel-archive", registered.get(0).relationId());

            // Open model-2 -> archive is empty, falls back to StorageRoot.DATA.
            activeGuid.set("model-2");
            plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.OPEN, true, Optional.of("doc-2"), Optional.empty()));
            assertTrue(
                    secondRegistered.await(3, TimeUnit.SECONDS),
                    "expected model-2 relation to load from DATA fallback");
            assertEquals("rel-fallback", registered.get(1).relationId());

            // Default writeConfigToProjectFile=false -> saving model-2 writes DATA only, not archive.
            assertFalse(archive.settings().writeConfigToProjectFile());
            assertFalse(archive.settings().useStandaloneFormat());
            plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.SAVE, true, Optional.of("doc-2"), Optional.empty()));
            plugin.awaitStorageIdleForTest();
            assertFalse(
                    archive.readUtf8("model-2", MirrorRelationStore.ARCHIVE_NAMESPACE)
                            .isPresent(),
                    "archive must stay empty when default writeConfigToProjectFile is false");

            // Event-driven migration (false -> true): existing StorageRoot.DATA config for open model-2
            // migrates immediately into turboism/mirror-relation.json without needing another edit/save.
            final CountDownLatch migratedToArchive = archive.expectWrite("model-2");
            final DocumentArchiveSettings enabled = new DocumentArchiveSettings(true, false);
            archive.setSettings(enabled);
            plugin.onDocumentArchiveSettingsChanged(
                    new DocumentArchiveSettingsChangedEvent(DocumentArchiveSettings.DEFAULT, enabled));
            assertTrue(
                    migratedToArchive.await(3, TimeUnit.SECONDS),
                    "expected false -> true toggle to migrate open model-2 config into archive");
            plugin.awaitStorageIdleForTest();
            assertTrue(archive.readUtf8("model-2", MirrorRelationStore.ARCHIVE_NAMESPACE)
                    .isPresent());
            assertTrue(archive.readUtf8("model-2", MirrorRelationStore.ARCHIVE_NAMESPACE)
                    .get()
                    .contains("rel-fallback"));

            // Event-driven migration (true -> false): embedded archive config for model-1 (archive-only relation
            // rel-archive) is persisted back to StorageRoot.DATA and removed from archive entries.
            final DocumentArchiveSettings disabled = new DocumentArchiveSettings(false, false);
            archive.setSettings(disabled);
            plugin.onDocumentArchiveSettingsChanged(new DocumentArchiveSettingsChangedEvent(enabled, disabled));
            plugin.awaitStorageIdleForTest();

            assertFalse(
                    archive.readUtf8("model-1", MirrorRelationStore.ARCHIVE_NAMESPACE)
                            .isPresent(),
                    "expected true -> false toggle to remove model-1 archive entry");
            assertFalse(
                    archive.readUtf8("model-2", MirrorRelationStore.ARCHIVE_NAMESPACE)
                            .isPresent(),
                    "expected true -> false toggle to remove model-2 archive entry");
            final Optional<String> migratedModel1Data = storage.readUtf8(
                            MirrorRelationStore.storagePathForModel("model-1"), MirrorRelationStore.MAX_STORE_BYTES)
                    .toCompletableFuture()
                    .join()
                    .value();
            assertTrue(migratedModel1Data.isPresent(), "expected model-1 config persisted back to StorageRoot.DATA");
            assertTrue(
                    migratedModel1Data.get().contains("rel-archive"),
                    "expected embedded archive relation rel-archive to be persisted back to StorageRoot.DATA");

            // Saving again while disabled keeps archive clean and persists StorageRoot.DATA.
            plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                    ProjectDocumentLifecycleEvent.Operation.SAVE, true, Optional.of("doc-2"), Optional.empty()));
            plugin.awaitStorageIdleForTest();
        } finally {
            plugin.shutdown();
        }

        assertFalse(
                archive.readUtf8("model-2", MirrorRelationStore.ARCHIVE_NAMESPACE)
                        .isPresent(),
                "archive must not be written when writeConfigToProjectFile is false");
        assertTrue(
                storage.readUtf8(
                                MirrorRelationStore.storagePathForModel("model-2"), MirrorRelationStore.MAX_STORE_BYTES)
                        .toCompletableFuture()
                        .join()
                        .value()
                        .isPresent(),
                "fallback StorageRoot.DATA must still be persisted");
    }

    private static MirrorRelationDefinition sampleDefinition(final String id, final String modelGuid) {
        return new MirrorRelationDefinition(
                id,
                modelGuid,
                "Test Relation",
                MirrorObjectKind.ART_MESH,
                "mesh-l",
                "mesh-r",
                "Left",
                "Right",
                Optional.empty(),
                MirrorAxisSpec.midpointVertical(),
                List.of(),
                List.of(),
                MirrorDefaultParamPolicy.AUTO_PAIR_OR_SAME,
                true,
                new MirrorSyncChannels(true, true, false, true),
                true);
    }

    private static PluginContext testContext(
            final AtomicReference<String> activeGuid,
            final InMemoryPluginStorage storage,
            final DocumentArchiveExtensionService archive,
            final Consumer<MirrorRelationDefinition> onRegister) {
        final DisposableScope scope = new DisposableScope();
        final CubismModelAccess modelAccess = () -> (CubismModel) Proxy.newProxyInstance(
                CubismModel.class.getClassLoader(),
                new Class<?>[] {CubismModel.class},
                (proxy, method, args) -> "id".equals(method.getName()) ? new ModelId(activeGuid.get()) : null);
        final CubismFacade cubism = (CubismFacade) Proxy.newProxyInstance(
                CubismFacade.class.getClassLoader(),
                new Class<?>[] {CubismFacade.class},
                (proxy, method, args) -> "model".equals(method.getName()) ? modelAccess : Optional.empty());
        final ObjectMirrorRelationService mirrorService = (ObjectMirrorRelationService) Proxy.newProxyInstance(
                ObjectMirrorRelationService.class.getClassLoader(),
                new Class<?>[] {ObjectMirrorRelationService.class},
                (proxy, method, args) -> {
                    if ("isAvailable".equals(method.getName())) {
                        return true;
                    }
                    if ("activateRelation".equals(method.getName())
                            && args != null
                            && args.length > 0
                            && args[0] instanceof MirrorRelationDefinition def) {
                        onRegister.accept(def);
                        return (Registration) () -> {};
                    }
                    return (Registration) () -> {};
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
                                .install(DocumentArchiveExtensionService.class, archive)
                                .build();
                    default -> null;
                });
    }

    private static final class InMemoryArchiveService implements DocumentArchiveExtensionService {
        private final Map<String, Map<String, String>> data = new ConcurrentHashMap<>();
        private final Map<String, CountDownLatch> writeLatches = new ConcurrentHashMap<>();
        private final List<Consumer<DocumentArchiveSettings>> listeners = new CopyOnWriteArrayList<>();
        private volatile DocumentArchiveSettings settings = DocumentArchiveSettings.DEFAULT;

        CountDownLatch expectWrite(final String documentId) {
            final CountDownLatch latch = new CountDownLatch(1);
            writeLatches.put(documentId, latch);
            return latch;
        }

        void setSettings(final DocumentArchiveSettings next) {
            this.settings = next;
            for (final Consumer<DocumentArchiveSettings> listener : listeners) {
                listener.accept(next);
            }
        }

        @Override
        public Optional<String> readUtf8(final String documentId, final String namespace) {
            final Map<String, String> entries = data.get(documentId);
            return entries == null ? Optional.empty() : Optional.ofNullable(entries.get(namespace));
        }

        @Override
        public void writeUtf8(final String documentId, final String namespace, final String jsonUtf8) {
            DocumentArchiveExtensionService.validateNamespace(namespace);
            DocumentArchiveExtensionService.validatePayloadUtf8(jsonUtf8);
            data.computeIfAbsent(documentId, ignored -> new ConcurrentHashMap<>())
                    .put(namespace, jsonUtf8);
            final CountDownLatch latch = writeLatches.remove(documentId);
            if (latch != null) {
                latch.countDown();
            }
        }

        @Override
        public void remove(final String documentId, final String namespace) {
            final Map<String, String> entries = data.get(documentId);
            if (entries != null) {
                entries.remove(namespace);
            }
        }

        @Override
        public DocumentArchiveSettings settings() {
            return settings;
        }

        @Override
        public Registration onSettingsChanged(final Consumer<DocumentArchiveSettings> listener) {
            listeners.add(listener);
            return () -> listeners.remove(listener);
        }
    }
}
