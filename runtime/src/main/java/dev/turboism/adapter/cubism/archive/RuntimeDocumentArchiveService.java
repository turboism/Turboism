package dev.turboism.adapter.cubism.archive;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.sdk.cubism.archive.DocumentArchiveExtensionService;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettingsChangedEvent;
import dev.turboism.sdk.plugin.Registration;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Event-driven runtime implementation of {@link DocumentArchiveExtensionService}.
 *
 * <p>Manages per-document staged/cached {@code turboism/<namespace>.json} entries, immediate
 * settings updates without polling or timers, save/open archive integration, and Form A
 * {@code .tmoc3} standalone runtime packaging.</p>
 */
public final class RuntimeDocumentArchiveService implements DocumentArchiveExtensionService {

    private final AtomicReference<DocumentArchiveSettings> currentSettings =
            new AtomicReference<>(DocumentArchiveSettings.DEFAULT);
    private final CopyOnWriteArrayList<Consumer<DocumentArchiveSettings>> settingsListeners =
            new CopyOnWriteArrayList<>();
    private final ConcurrentHashMap<String, ConcurrentHashMap<String, String>> entriesByDocument =
            new ConcurrentHashMap<>();
    private final AtomicReference<RuntimeEventBroker> eventBroker = new AtomicReference<>();

    /** Creates a service initialized with {@link DocumentArchiveSettings#DEFAULT}. */
    public RuntimeDocumentArchiveService() {}

    /**
     * Creates a service initialized with the given settings.
     *
     * @param initialSettings initial document archive settings
     */
    public RuntimeDocumentArchiveService(final DocumentArchiveSettings initialSettings) {
        currentSettings.set(Objects.requireNonNull(initialSettings, "initialSettings"));
    }

    /**
     * Attaches the runtime event broker used to publish {@link DocumentArchiveSettingsChangedEvent}.
     *
     * @param broker runtime event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        eventBroker.set(broker);
    }

    /**
     * Immediately applies updated archive settings and notifies all subscribers and the event bus
     * when the settings changed.
     *
     * @param next updated document archive settings
     */
    public void applySettings(final DocumentArchiveSettings next) {
        Objects.requireNonNull(next, "next");
        final DocumentArchiveSettings previous = currentSettings.getAndSet(next);
        if (previous.equals(next)) {
            return;
        }
        for (final Consumer<DocumentArchiveSettings> listener : settingsListeners) {
            listener.accept(next);
        }
        final RuntimeEventBroker broker = eventBroker.get();
        if (broker != null) {
            broker.publishRuntime(new DocumentArchiveSettingsChangedEvent(previous, next));
        }
    }

    @Override
    public Optional<String> readUtf8(final String documentId, final String namespace) {
        final String doc = requireDocumentId(documentId);
        final String ns = DocumentArchiveExtensionService.validateNamespace(namespace);
        final ConcurrentHashMap<String, String> entries = entriesByDocument.get(doc);
        if (entries == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(entries.get(ns));
    }

    @Override
    public void writeUtf8(final String documentId, final String namespace, final String jsonUtf8) {
        final String doc = requireDocumentId(documentId);
        final String ns = DocumentArchiveExtensionService.validateNamespace(namespace);
        DocumentArchiveExtensionService.validatePayloadUtf8(jsonUtf8);
        entriesByDocument
                .computeIfAbsent(doc, ignored -> new ConcurrentHashMap<>())
                .put(ns, jsonUtf8);
    }

    @Override
    public void remove(final String documentId, final String namespace) {
        final String doc = requireDocumentId(documentId);
        final String ns = DocumentArchiveExtensionService.validateNamespace(namespace);
        final ConcurrentHashMap<String, String> entries = entriesByDocument.get(doc);
        if (entries != null) {
            entries.remove(ns);
        }
    }

    @Override
    public DocumentArchiveSettings settings() {
        return currentSettings.get();
    }

    @Override
    public Registration onSettingsChanged(final Consumer<DocumentArchiveSettings> listener) {
        Objects.requireNonNull(listener, "listener");
        settingsListeners.add(listener);
        final AtomicBoolean closed = new AtomicBoolean(false);
        return () -> {
            if (closed.compareAndSet(false, true)) {
                settingsListeners.remove(listener);
            }
        };
    }

    /**
     * Loads all {@code turboism/<namespace>.json} entries from an opened document archive
     * ({@code .cmo3}, {@code .can3}, {@code .tcmo3}, {@code .tcan3}, or {@code .tmoc3}) into the
     * document's active cache.
     *
     * @param documentId active document identifier
     * @param archivePath path to the opened archive
     * @param hostLoader optional Cubism host class loader
     * @return immutable map of loaded {@code namespace -> utf8Json} entries
     * @throws IOException when reading the archive fails
     */
    public Map<String, String> onDocumentOpened(
            final String documentId, final Path archivePath, final ClassLoader hostLoader) throws IOException {
        final String doc = requireDocumentId(documentId);
        Objects.requireNonNull(archivePath, "archivePath");
        final Map<String, String> loaded = HostArchiveExtensionCodec.readExtensions(archivePath, hostLoader);
        final ConcurrentHashMap<String, String> docEntries =
                entriesByDocument.computeIfAbsent(doc, ignored -> new ConcurrentHashMap<>());
        docEntries.clear();
        docEntries.putAll(loaded);
        return loaded;
    }

    /**
     * Returns the snapshot of extension entries that should be embedded when saving
     * {@code documentId}. Returns an empty map when
     * {@link DocumentArchiveSettings#writeConfigToProjectFile()} is disabled.
     *
     * @param documentId active document identifier
     * @return immutable map of {@code namespace -> utf8Json} entries to embed
     */
    public Map<String, String> entriesForProjectSave(final String documentId) {
        final String doc = requireDocumentId(documentId);
        if (!currentSettings.get().writeConfigToProjectFile()) {
            return Map.of();
        }
        final ConcurrentHashMap<String, String> entries = entriesByDocument.get(doc);
        if (entries == null || entries.isEmpty()) {
            return Map.of();
        }
        return Map.copyOf(entries);
    }

    /**
     * Resolves the effective save/export target path for {@code requestedPath} according to the
     * current {@link DocumentArchiveSettings#useStandaloneFormat()} setting.
     *
     * @param requestedPath requested save or export path
     * @return effective output path
     */
    public Path resolveTargetSavePath(final Path requestedPath) {
        return DocumentArchiveFormat.resolveSavePath(
                requestedPath, currentSettings.get().useStandaloneFormat());
    }

    /**
     * Embeds staged extension entries into a saved ZIP-structured project archive when
     * {@link DocumentArchiveSettings#writeConfigToProjectFile()} is enabled, preserving native
     * {@code main_xml} and all other entries untouched.
     *
     * @param documentId active document identifier
     * @param savedArchivePath path to the saved archive
     * @return {@code true} when extension entries were written to {@code savedArchivePath}
     * @throws IOException when updating the archive fails
     */
    public boolean onDocumentSaved(final String documentId, final Path savedArchivePath) throws IOException {
        final String doc = requireDocumentId(documentId);
        Objects.requireNonNull(savedArchivePath, "savedArchivePath");
        final Map<String, String> toEmbed = entriesForProjectSave(doc);
        if (toEmbed.isEmpty()) {
            return false;
        }
        HostArchiveExtensionCodec.writeExtensionsToZipArchive(savedArchivePath, toEmbed);
        return true;
    }

    /**
     * Exports a runtime model payload: writes a Form A self-contained {@code .tmoc3} archive when
     * {@link DocumentArchiveSettings#useStandaloneFormat()} is enabled, or writes the raw
     * {@code .moc3} bytes when disabled.
     *
     * @param documentId active document identifier
     * @param requestedMoc3Path requested {@code .moc3} output path
     * @param moc3Payload raw {@code .moc3} binary bytes
     * @return the actual output path written
     * @throws IOException when writing the output file fails
     */
    public Path exportRuntimeModel(final String documentId, final Path requestedMoc3Path, final byte[] moc3Payload)
            throws IOException {
        final String doc = requireDocumentId(documentId);
        Objects.requireNonNull(requestedMoc3Path, "requestedMoc3Path");
        Objects.requireNonNull(moc3Payload, "moc3Payload");
        final DocumentArchiveSettings active = currentSettings.get();
        final Path effectivePath =
                DocumentArchiveFormat.resolveSavePath(requestedMoc3Path, active.useStandaloneFormat());
        final boolean writeStandalone = active.useStandaloneFormat()
                || DocumentArchiveFormat.fromPath(effectivePath)
                        .filter(f -> f == DocumentArchiveFormat.TMOC3)
                        .isPresent();
        if (writeStandalone) {
            HostArchiveExtensionCodec.writeStandaloneTmoc3(effectivePath, moc3Payload, entriesForProjectSave(doc));
        } else {
            final Path parent = effectivePath.toAbsolutePath().normalize().getParent();
            if (parent != null) {
                Files.createDirectories(parent);
            }
            Files.write(effectivePath, moc3Payload);
        }
        return effectivePath;
    }

    /**
     * Releases staged/cached extension entries for a closed document.
     *
     * @param documentId closed document identifier
     */
    public void onDocumentClosed(final String documentId) {
        if (documentId != null && !documentId.isBlank()) {
            entriesByDocument.remove(documentId);
        }
    }

    private static String requireDocumentId(final String documentId) {
        if (documentId == null || documentId.isBlank()) {
            throw new IllegalArgumentException("documentId must not be null or blank.");
        }
        return documentId;
    }
}
