package dev.turboism.plugin.mesheditmirroraxisenhance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import dev.turboism.sdk.cubism.archive.DocumentArchiveExtensionService;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettingsChangedEvent;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import dev.turboism.sdk.cubism.mesh.MeshDeletion;
import dev.turboism.sdk.cubism.mesh.MeshEditContribution;
import dev.turboism.sdk.cubism.mesh.MeshEditContributionSurface;
import dev.turboism.sdk.cubism.mesh.MeshEditParticipant;
import dev.turboism.sdk.cubism.mesh.MeshEditTool;
import dev.turboism.sdk.cubism.mesh.MeshMirrorControl;
import dev.turboism.sdk.cubism.mesh.MeshMirrorCounterpartResolver;
import dev.turboism.sdk.i18n.PluginLocalization;
import dev.turboism.sdk.plugin.DisposableScope;
import dev.turboism.sdk.plugin.PluginServiceDirectory;
import dev.turboism.sdk.plugin.PluginServices;
import dev.turboism.sdk.plugin.Registration;
import dev.turboism.sdk.storage.PluginStorage;
import dev.turboism.sdk.ui.UiHostCapabilityService;
import dev.turboism.test.action.RecordingActionRegistry;
import dev.turboism.test.plugin.FakePluginContext;
import dev.turboism.test.plugin.NoopPluginLogger;
import dev.turboism.test.storage.InMemoryPluginStorage;
import dev.turboism.test.ui.RecordingUiHost;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

class MirrorAxisArchivePersistenceTest {

    @Test
    void storeRoundTripsAndRejectsNonFiniteAngles() {
        final String serialized = MirrorAxisStore.serialize(37.5f);
        assertEquals(Optional.of(37.5f), MirrorAxisStore.parseAngleDegrees(serialized));
        assertEquals(Optional.empty(), MirrorAxisStore.parseAngleDegrees("not-json"));
        assertEquals(Optional.empty(), MirrorAxisStore.parseAngleDegrees("{}"));
        assertThrows(IllegalArgumentException.class, () -> MirrorAxisStore.serialize(Float.NaN));
    }

    @Test
    void readsArchiveFirstFallsBackToDataAndRespectsWriteConfigToProjectFileToggle() {
        final InMemoryPluginStorage storage = new InMemoryPluginStorage();
        final InMemoryArchiveService archive = new InMemoryArchiveService();
        final RecordingMirrorControl mirror = new RecordingMirrorControl();
        final TestContext context = new TestContext(storage, archive, mirror);

        // doc-archive has both archive and DATA -> archive (33.5) wins over DATA (12.0).
        archive.writeUtf8("doc-archive", MirrorAxisStore.ARCHIVE_NAMESPACE, MirrorAxisStore.serialize(33.5f));
        storage.writeUtf8Atomic(MirrorAxisStore.storagePathForDocument("doc-archive"), MirrorAxisStore.serialize(12.0f))
                .toCompletableFuture()
                .join();

        // doc-fallback has only DATA (-45.0).
        storage.writeUtf8Atomic(
                        MirrorAxisStore.storagePathForDocument("doc-fallback"), MirrorAxisStore.serialize(-45.0f))
                .toCompletableFuture()
                .join();

        final MeshEditMirrorAxisEnhancePlugin plugin = new MeshEditMirrorAxisEnhancePlugin();
        plugin.init(context);
        plugin.enable();

        // Open doc-archive -> restores 33.5 from archive.
        plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.OPEN, true, Optional.of("doc-archive"), Optional.empty()));
        assertEquals(33.5f, mirror.angle);

        // Open doc-fallback -> restores -45.0 from StorageRoot.DATA.
        plugin.onProjectDocumentLifecycle(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.OPEN, true, Optional.of("doc-fallback"), Optional.empty()));
        assertEquals(-45.0f, mirror.angle);

        // Default writeConfigToProjectFile=false -> editing writes DATA only, not archive.
        assertFalse(archive.settings().writeConfigToProjectFile());
        assertFalse(archive.settings().useStandaloneFormat());
        plugin.setMirrorAxisAngleDegrees(60.0f);
        assertFalse(
                archive.readUtf8("doc-fallback", MirrorAxisStore.ARCHIVE_NAMESPACE)
                        .isPresent(),
                "archive must stay empty while writeConfigToProjectFile defaults to false");
        assertEquals(
                Optional.of(60.0f),
                storage.readUtf8(
                                MirrorAxisStore.storagePathForDocument("doc-fallback"), MirrorAxisStore.MAX_STORE_BYTES)
                        .toCompletableFuture()
                        .join()
                        .value()
                        .flatMap(MirrorAxisStore::parseAngleDegrees));

        // Event-driven migration (false -> true): existing StorageRoot.DATA config for open doc-fallback
        // migrates immediately into turboism/mirror-axis.json.
        final DocumentArchiveSettings enabled = new DocumentArchiveSettings(true, false);
        archive.setSettings(enabled);
        plugin.onDocumentArchiveSettingsChanged(
                new DocumentArchiveSettingsChangedEvent(DocumentArchiveSettings.DEFAULT, enabled));
        assertEquals(
                Optional.of(60.0f),
                archive.readUtf8("doc-fallback", MirrorAxisStore.ARCHIVE_NAMESPACE)
                        .flatMap(MirrorAxisStore::parseAngleDegrees));

        // Event-driven migration (true -> false): embedded archive config (33.5 on doc-archive) is
        // persisted back to StorageRoot.DATA and removed from archive for all open documents.
        final DocumentArchiveSettings disabled = new DocumentArchiveSettings(false, false);
        archive.setSettings(disabled);
        plugin.onDocumentArchiveSettingsChanged(new DocumentArchiveSettingsChangedEvent(enabled, disabled));

        assertFalse(archive.readUtf8("doc-archive", MirrorAxisStore.ARCHIVE_NAMESPACE)
                .isPresent());
        assertFalse(archive.readUtf8("doc-fallback", MirrorAxisStore.ARCHIVE_NAMESPACE)
                .isPresent());
        assertEquals(
                Optional.of(33.5f),
                storage.readUtf8(MirrorAxisStore.storagePathForDocument("doc-archive"), MirrorAxisStore.MAX_STORE_BYTES)
                        .toCompletableFuture()
                        .join()
                        .value()
                        .flatMap(MirrorAxisStore::parseAngleDegrees));

        // Subsequent edits while disabled skip archive and continue writing DATA.
        plugin.setMirrorAxisAngleDegrees(-15.0f);
        assertFalse(archive.readUtf8("doc-fallback", MirrorAxisStore.ARCHIVE_NAMESPACE)
                .isPresent());
        assertEquals(
                Optional.of(-15.0f),
                storage.readUtf8(
                                MirrorAxisStore.storagePathForDocument("doc-fallback"), MirrorAxisStore.MAX_STORE_BYTES)
                        .toCompletableFuture()
                        .join()
                        .value()
                        .flatMap(MirrorAxisStore::parseAngleDegrees));
    }

    private static final class TestContext extends FakePluginContext {
        private final DisposableScope scope = new DisposableScope();
        private final RecordingActionRegistry actions = new RecordingActionRegistry();
        private final RecordingUiHost uiHost = new RecordingUiHost();
        private final InMemoryPluginStorage storage;
        private final PluginServiceDirectory services;

        TestContext(
                final InMemoryPluginStorage storage,
                final DocumentArchiveExtensionService archive,
                final MeshMirrorControl mirror) {
            super(FakePluginContext.builder().logger(NoopPluginLogger.INSTANCE));
            this.storage = storage;
            final MeshEditContributionSurface contributions = new MeshEditContributionSurface() {
                @Override
                public Registration participate(final MeshEditParticipant participant) {
                    return () -> {};
                }

                @Override
                public Registration contributeMirrorAxisAngleControl(final MirrorAxisAngleControl control) {
                    return () -> {};
                }
            };
            this.services = PluginServices.builder()
                    .install(UiHostCapabilityService.class, uiHost)
                    .install(MeshMirrorControl.class, mirror)
                    .install(MeshEditContributionSurface.class, contributions)
                    .install(DocumentArchiveExtensionService.class, archive)
                    .build();
        }

        @Override
        public PluginStorage storage() {
            return storage;
        }

        @Override
        public RecordingActionRegistry actions() {
            return actions;
        }

        @Override
        public DisposableScope disposableScope() {
            return scope;
        }

        @Override
        public PluginServiceDirectory services() {
            return services;
        }

        @Override
        public PluginLocalization localization() {
            return new PluginLocalization() {
                @Override
                public java.util.Locale locale() {
                    return java.util.Locale.ROOT;
                }

                @Override
                public String text(final String key) {
                    return key;
                }

                @Override
                public String format(final String key, final Object... args) {
                    return key;
                }

                @Override
                public boolean contains(final String key) {
                    return true;
                }
            };
        }
    }

    private static final class RecordingMirrorControl implements MeshMirrorControl {
        float angle;

        @Override
        public float currentAngleDegrees() {
            return angle;
        }

        @Override
        public void setCurrentAngleDegrees(final float angleDegrees) {
            this.angle = angleDegrees;
        }

        @Override
        public Registration participate() {
            return () -> {};
        }

        @Override
        public Registration extendEligibleTools(final Set<MeshEditTool> tools) {
            return () -> {};
        }

        @Override
        public Registration overrideResolver(final MeshMirrorCounterpartResolver resolver) {
            return () -> {};
        }

        @Override
        public MeshEditContribution mirrorOf(final MeshDeletion deletion) {
            return MeshEditContribution.none();
        }
    }

    private static final class InMemoryArchiveService implements DocumentArchiveExtensionService {
        private final Map<String, Map<String, String>> data = new ConcurrentHashMap<>();
        private final List<Consumer<DocumentArchiveSettings>> listeners = new CopyOnWriteArrayList<>();
        private volatile DocumentArchiveSettings settings = DocumentArchiveSettings.DEFAULT;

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
