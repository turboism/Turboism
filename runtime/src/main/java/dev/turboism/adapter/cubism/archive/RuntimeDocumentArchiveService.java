package dev.turboism.adapter.cubism.archive;

import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.runtime.log.RuntimeDiagnostics;
import dev.turboism.sdk.cubism.ProjectContentSnapshot;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.ProjectFileOperationResult;
import dev.turboism.sdk.cubism.ProjectFileOperationType;
import dev.turboism.sdk.cubism.archive.DocumentArchiveExtensionService;
import dev.turboism.sdk.cubism.archive.DocumentArchiveLifecycleEvent;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettings;
import dev.turboism.sdk.cubism.archive.DocumentArchiveSettingsChangedEvent;
import dev.turboism.sdk.plugin.Registration;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Event-driven runtime implementation of {@link DocumentArchiveExtensionService}.
 *
 * <p>Manages per-document staged/cached {@code turboism/<namespace>.json} entries, immediate
 * settings updates without polling or timers, four-phase {@link DocumentArchiveLifecycleEvent}
 * publication, native CAFF {@code ArchiveWriter} / {@code ArchiveReader} save/open archive
 * integration, and Form A {@code .tmoc3} standalone runtime packaging.</p>
 */
public final class RuntimeDocumentArchiveService implements DocumentArchiveExtensionService {

    private static final String DIAGNOSTIC_SOURCE = "document-archive";

    private final AtomicReference<DocumentArchiveSettings> currentSettings =
            new AtomicReference<>(DocumentArchiveSettings.DEFAULT);
    private final CopyOnWriteArrayList<Consumer<DocumentArchiveSettings>> settingsListeners =
            new CopyOnWriteArrayList<>();
    private final ConcurrentHashMap<String, ConcurrentHashMap<String, String>> entriesByDocument =
            new ConcurrentHashMap<>();
    private final Set<String> embeddedExtensionDocuments = ConcurrentHashMap.newKeySet();
    private final Set<String> pendingArchivePersistence = ConcurrentHashMap.newKeySet();
    private final ConcurrentHashMap<String, Path> documentPathById = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Path, String> documentIdByPath = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, Boolean> lastNativeWriteEmbedded = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, LifecycleInvocation> standalonePersistInvocations =
            new ConcurrentHashMap<>();
    private final ThreadLocal<Deque<SaveContext>> activeSaves = ThreadLocal.withInitial(ArrayDeque::new);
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
     * Attaches the runtime event broker used to publish {@link DocumentArchiveLifecycleEvent}
     * and {@link DocumentArchiveSettingsChangedEvent}.
     *
     * @param broker runtime event broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        eventBroker.set(broker);
    }

    /**
     * Detaches the runtime event broker only if {@code expectedBroker} is still attached, so a
     * stale session close cannot clear a newer session's broker.
     *
     * @param expectedBroker broker instance expected to be currently attached
     * @return {@code true} if the broker matched and was detached
     */
    public boolean detachEventBroker(final RuntimeEventBroker expectedBroker) {
        return eventBroker.compareAndSet(Objects.requireNonNull(expectedBroker, "expectedBroker"), null);
    }

    /**
     * Returns the currently attached runtime event broker, or {@code null} when detached.
     *
     * @return attached event broker, or {@code null}
     */
    public RuntimeEventBroker attachedEventBroker() {
        return eventBroker.get();
    }

    /**
     * Immediately applies updated archive settings and notifies all subscribers and the event bus
     * when the settings changed.
     *
     * <p>Non-fatal failures in legacy {@link #onSettingsChanged(Consumer)} listeners or event
     * publication are isolated and logged so settings commit callbacks never fail.</p>
     *
     * @param next updated document archive settings
     */
    public void applySettings(final DocumentArchiveSettings next) {
        Objects.requireNonNull(next, "next");
        final DocumentArchiveSettings observedPrevious = currentSettings.get();
        if (observedPrevious.equals(next)) {
            return;
        }
        final DocumentArchiveLifecycleEvent.Descriptor descriptor = new DocumentArchiveLifecycleEvent.Descriptor(
                DocumentArchiveLifecycleEvent.Operation.APPLY_SETTINGS,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                Optional.of(observedPrevious),
                Optional.of(next));
        final LifecycleInvocation invocation = beginLifecycle(descriptor);
        if (invocation.cancelled()) {
            return;
        }
        boolean succeeded = false;
        Throwable failure = null;
        try {
            final DocumentArchiveSettings previous = currentSettings.getAndSet(next);
            if (!previous.equals(next)) {
                if (previous.writeConfigToProjectFile() != next.writeConfigToProjectFile()) {
                    if (next.writeConfigToProjectFile()) {
                        for (final Map.Entry<String, ConcurrentHashMap<String, String>> entry :
                                entriesByDocument.entrySet()) {
                            if (!entry.getValue().isEmpty()) {
                                pendingArchivePersistence.add(entry.getKey());
                            }
                        }
                    } else {
                        pendingArchivePersistence.addAll(embeddedExtensionDocuments);
                        for (final Map.Entry<String, ConcurrentHashMap<String, String>> entry :
                                entriesByDocument.entrySet()) {
                            if (!entry.getValue().isEmpty()) {
                                pendingArchivePersistence.add(entry.getKey());
                            }
                        }
                    }
                }
                for (final Consumer<DocumentArchiveSettings> listener : settingsListeners) {
                    try {
                        listener.accept(next);
                    } catch (Throwable listenerFailure) {
                        FatalErrors.rethrowIfFatal(listenerFailure);
                        RuntimeDiagnostics.warn(
                                DIAGNOSTIC_SOURCE,
                                "Document archive settings listener failed safely: "
                                        + listenerFailure.getClass().getName()
                                        + (listenerFailure.getMessage() == null
                                                ? ""
                                                : ": " + listenerFailure.getMessage()));
                    }
                }
                final RuntimeEventBroker broker = eventBroker.get();
                if (broker != null) {
                    try {
                        broker.publishRuntime(new DocumentArchiveSettingsChangedEvent(previous, next));
                    } catch (Throwable publishFailure) {
                        FatalErrors.rethrowIfFatal(publishFailure);
                        RuntimeDiagnostics.warn(
                                DIAGNOSTIC_SOURCE,
                                "DocumentArchiveSettingsChangedEvent publication failed safely: "
                                        + publishFailure.getClass().getName());
                    }
                }
            }
            succeeded = true;
        } catch (Throwable unexpected) {
            FatalErrors.rethrowIfFatal(unexpected);
            failure = unexpected;
            RuntimeDiagnostics.warn(
                    DIAGNOSTIC_SOURCE,
                    "Document archive applySettings failed safely: "
                            + unexpected.getClass().getName());
        } finally {
            completeLifecycle(invocation, succeeded, failure);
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
        final DocumentArchiveSettings active = currentSettings.get();
        final LifecycleInvocation invocation = beginLifecycle(new DocumentArchiveLifecycleEvent.Descriptor(
                DocumentArchiveLifecycleEvent.Operation.WRITE,
                Optional.of(doc),
                Optional.of(ns),
                Optional.empty(),
                Optional.empty(),
                Optional.of(active)));
        if (invocation.cancelled()) {
            return;
        }
        boolean succeeded = false;
        Throwable failure = null;
        try {
            entriesByDocument
                    .computeIfAbsent(doc, ignored -> new ConcurrentHashMap<>())
                    .put(ns, jsonUtf8);
            pendingArchivePersistence.add(doc);
            succeeded = true;
        } catch (Throwable error) {
            FatalErrors.rethrowIfFatal(error);
            failure = error;
            throw error;
        } finally {
            completeLifecycle(invocation, succeeded, failure);
        }
    }

    @Override
    public void remove(final String documentId, final String namespace) {
        final String doc = requireDocumentId(documentId);
        final String ns = DocumentArchiveExtensionService.validateNamespace(namespace);
        final DocumentArchiveSettings active = currentSettings.get();
        final LifecycleInvocation invocation = beginLifecycle(new DocumentArchiveLifecycleEvent.Descriptor(
                DocumentArchiveLifecycleEvent.Operation.REMOVE,
                Optional.of(doc),
                Optional.of(ns),
                Optional.empty(),
                Optional.empty(),
                Optional.of(active)));
        if (invocation.cancelled()) {
            return;
        }
        boolean succeeded = false;
        Throwable failure = null;
        try {
            final ConcurrentHashMap<String, String> entries = entriesByDocument.get(doc);
            if (entries != null) {
                entries.remove(ns);
            }
            if (embeddedExtensionDocuments.contains(doc)) {
                pendingArchivePersistence.add(doc);
            }
            succeeded = true;
        } catch (Throwable error) {
            FatalErrors.rethrowIfFatal(error);
            failure = error;
            throw error;
        } finally {
            completeLifecycle(invocation, succeeded, failure);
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
     * Reports whether {@code documentId} has staged extension writes or removals queued for the
     * next project archive save.
     *
     * @param documentId document identifier
     * @return {@code true} when archive persistence is pending for {@code documentId}
     */
    public boolean hasPendingArchivePersistence(final String documentId) {
        return pendingArchivePersistence.contains(requireDocumentId(documentId));
    }

    /**
     * Returns an immutable snapshot of document identifiers currently queued for archive persistence.
     *
     * @return immutable set of document identifiers with pending archive persistence
     */
    public Set<String> pendingArchivePersistenceDocuments() {
        return Set.copyOf(pendingArchivePersistence);
    }

    /**
     * Associates a document identifier with its backing project archive path for event-driven
     * open/save correlation.
     *
     * @param documentId active document identifier
     * @param archivePath backing project archive path
     */
    public void associateDocumentPath(final String documentId, final Path archivePath) {
        final String doc = requireDocumentId(documentId);
        if (archivePath == null) {
            return;
        }
        final Path normalized = normalizePath(archivePath);
        final Path previousPath = documentPathById.put(doc, normalized);
        if (previousPath != null && !previousPath.equals(normalized)) {
            documentIdByPath.remove(previousPath, doc);
        }
        documentIdByPath.put(normalized, doc);
    }

    /**
     * Handles an event-driven before-operation lifecycle callback from the project file lifecycle
     * coordinator, opening a thread-local save context before Cubism runs
     * {@code UUSerialize.serializeToFile}.
     *
     * @param operation incoming project file operation
     */
    public void onBeforeProjectFileOperation(final ProjectFileOperation operation) {
        Objects.requireNonNull(operation, "operation");
        if (operation.operation() == ProjectFileOperationType.SAVE) {
            operation.contentId().ifPresent(id -> beginProjectSave(id, documentPathById.get(id)));
        }
    }

    /**
     * Handles an event-driven completion callback from the project file lifecycle coordinator,
     * reconciling save state or releasing caches on document close without polling.
     *
     * @param result completed project file operation result
     */
    public void onProjectFileOperationCompleted(final ProjectFileOperationResult result) {
        Objects.requireNonNull(result, "result");
        final ProjectFileOperationType type = result.request().operation();
        final List<String> ids = extractDocumentIds(result);
        if (type == ProjectFileOperationType.SAVE) {
            if (!ids.isEmpty()) {
                final String primaryId = ids.get(0);
                completeProjectSave(primaryId, documentPathById.get(primaryId), result.succeeded());
            } else {
                final SaveContext context = popSaveContext();
                if (context != null
                        && !context.persistSettled
                        && context.persistInvocation != null
                        && !context.persistVetoed) {
                    context.persistSettled = true;
                    completeLifecycle(context.persistInvocation, false, null);
                }
            }
        } else if (type == ProjectFileOperationType.CLOSE && result.succeeded()) {
            for (final String id : ids) {
                onDocumentClosed(id);
            }
        }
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
        final DocumentArchiveSettings active = currentSettings.get();
        final LifecycleInvocation invocation = beginLifecycle(new DocumentArchiveLifecycleEvent.Descriptor(
                DocumentArchiveLifecycleEvent.Operation.LOAD,
                Optional.of(doc),
                Optional.empty(),
                sanitizeTargetName(archivePath),
                Optional.empty(),
                Optional.of(active)));
        if (invocation.cancelled()) {
            return Map.of();
        }
        boolean succeeded = false;
        Throwable failure = null;
        try {
            associateDocumentPath(doc, archivePath);
            final Map<String, String> loaded = HostArchiveExtensionCodec.readExtensions(archivePath, hostLoader);
            final ConcurrentHashMap<String, String> docEntries =
                    entriesByDocument.computeIfAbsent(doc, ignored -> new ConcurrentHashMap<>());
            docEntries.clear();
            docEntries.putAll(loaded);
            if (loaded.isEmpty()) {
                embeddedExtensionDocuments.remove(doc);
            } else {
                embeddedExtensionDocuments.add(doc);
            }
            pendingArchivePersistence.remove(doc);
            lastNativeWriteEmbedded.remove(doc);
            succeeded = true;
            return loaded;
        } catch (IOException | RuntimeException error) {
            failure = error;
            throw error;
        } catch (Throwable error) {
            FatalErrors.rethrowIfFatal(error);
            failure = error;
            throw error;
        } finally {
            completeLifecycle(invocation, succeeded, failure);
        }
    }

    /**
     * Opens an event-driven save context on the current thread before Cubism runs
     * {@code UUSerialize.serializeToFile}, linking the saving document to its target path.
     *
     * @param documentId active document identifier
     * @param targetPath known backing archive path, or {@code null} when not yet saved
     */
    public void beginProjectSave(final String documentId, final Path targetPath) {
        beginProjectSave(List.of(requireDocumentId(documentId)), targetPath);
    }

    /**
     * Opens an event-driven save context on the current thread with ordered candidate document
     * identifiers (for example, document UID followed by lifecycle content ID).
     *
     * @param candidateDocumentIds ordered non-empty list of candidate document identifiers
     * @param targetPath known backing archive path, or {@code null} when not yet saved
     */
    public void beginProjectSave(final List<String> candidateDocumentIds, final Path targetPath) {
        Objects.requireNonNull(candidateDocumentIds, "candidateDocumentIds");
        final List<String> cleaned = new ArrayList<>(candidateDocumentIds.size());
        for (final String id : candidateDocumentIds) {
            if (id != null && !id.isBlank() && !cleaned.contains(id)) {
                cleaned.add(id);
            }
        }
        if (cleaned.isEmpty()) {
            throw new IllegalArgumentException("candidateDocumentIds must contain at least one non-blank id.");
        }
        final Path normalized = targetPath == null ? null : normalizePath(targetPath);
        if (normalized != null) {
            associateDocumentPath(cleaned.get(0), normalized);
        }
        activeSaves.get().push(new SaveContext(List.copyOf(cleaned), normalized));
    }

    /**
     * Enriches the current thread's active save context with additional candidate document
     * identifiers (such as host document UIDs) and a known target path without pushing a duplicate
     * frame.
     *
     * @param candidateDocumentIds ordered candidate document identifiers
     * @param targetPath known backing archive path, or {@code null} when unknown
     */
    public void enrichActiveSaveContext(final List<String> candidateDocumentIds, final Path targetPath) {
        if (candidateDocumentIds == null || candidateDocumentIds.isEmpty()) {
            return;
        }
        final Path normalized = targetPath == null ? null : normalizePath(targetPath);
        final List<String> merged = new ArrayList<>();
        for (final String id : candidateDocumentIds) {
            if (id != null && !id.isBlank() && !merged.contains(id)) {
                merged.add(id);
                if (normalized != null) {
                    associateDocumentPath(id, normalized);
                }
            }
        }
        if (merged.isEmpty()) {
            return;
        }
        final Deque<SaveContext> stack = activeSaves.get();
        final SaveContext current = stack.peek();
        if (current == null) {
            activeSaves.remove();
            return;
        }
        for (final String existing : current.candidateDocumentIds) {
            if (!merged.contains(existing)) {
                merged.add(existing);
            }
        }
        current.candidateDocumentIds = List.copyOf(merged);
        if (normalized != null && current.targetPath == null) {
            current.targetPath = normalized;
        }
    }

    /**
     * Appends staged {@code turboism/<namespace>.json} entries directly to Cubism's live
     * {@code ArchiveWriter} immediately before {@code ArchiveWriter.write(File)}.
     *
     * <p>When {@link DocumentArchiveSettings#writeConfigToProjectFile()} is disabled or no entries
     * are staged for the document, nothing is appended and Cubism writes a clean vanilla CAFF
     * archive.</p>
     *
     * @param archiveWriter live host {@code ArchiveWriter} instance
     * @param targetPath destination archive path passed to {@code ArchiveWriter.write(File)}
     * @return number of extension entries appended to {@code archiveWriter}
     */
    public int beforeHostArchiveWrite(final Object archiveWriter, final Path targetPath) {
        Objects.requireNonNull(archiveWriter, "archiveWriter");
        final Path normalizedTarget = targetPath == null ? null : normalizePath(targetPath);
        final Deque<SaveContext> stack = activeSaves.get();
        final SaveContext current = stack.peek();
        final String resolvedDocId = resolveSavingDocumentId(current, normalizedTarget);
        if (resolvedDocId == null) {
            return 0;
        }
        if (normalizedTarget != null) {
            associateDocumentPath(resolvedDocId, normalizedTarget);
            if (current != null) {
                current.writtenPath = normalizedTarget;
            }
        }
        final Path lifecyclePath = normalizedTarget != null
                ? normalizedTarget
                : current != null && current.targetPath != null
                        ? current.targetPath
                        : documentPathById.get(resolvedDocId);
        final DocumentArchiveSettings active = currentSettings.get();
        final LifecycleInvocation invocation = beginLifecycle(new DocumentArchiveLifecycleEvent.Descriptor(
                DocumentArchiveLifecycleEvent.Operation.PERSIST,
                Optional.of(resolvedDocId),
                Optional.empty(),
                sanitizeTargetName(lifecyclePath),
                Optional.empty(),
                Optional.of(active)));
        if (current != null) {
            current.resolvedDocumentId = resolvedDocId;
            current.persistInvocation = invocation;
            current.persistVetoed = invocation.cancelled();
        } else {
            standalonePersistInvocations.put(resolvedDocId, invocation);
        }
        if (invocation.cancelled()) {
            lastNativeWriteEmbedded.put(resolvedDocId, Boolean.FALSE);
            if (current != null) {
                current.embeddedEntriesWritten = false;
            }
            return 0;
        }
        final Map<String, String> toEmbed = entriesForProjectSave(resolvedDocId);
        if (toEmbed.isEmpty()) {
            lastNativeWriteEmbedded.put(resolvedDocId, Boolean.FALSE);
            if (current != null) {
                current.embeddedEntriesWritten = false;
            }
            return 0;
        }
        final int written = HostArchiveExtensionCodec.appendEntriesToHostArchiveWriter(archiveWriter, toEmbed);
        lastNativeWriteEmbedded.put(resolvedDocId, written > 0);
        if (current != null) {
            current.embeddedEntriesWritten = written > 0;
        }
        return written;
    }

    /**
     * Completes an in-flight project save lifecycle event, popping the thread-local save context
     * and reconciling {@code embeddedExtensionDocuments} and {@code pendingArchivePersistence}
     * without performing any secondary ZIP rewrite.
     *
     * @param documentId active document identifier
     * @param savedArchivePath saved archive path, or {@code null} to reuse the path observed during save
     * @param succeeded whether the host save completed successfully
     * @return {@code true} when the saved archive embedded extensions or cleaned previously embedded ones
     */
    public boolean completeProjectSave(final String documentId, final Path savedArchivePath, final boolean succeeded) {
        final String doc = requireDocumentId(documentId);
        final SaveContext context = popSaveContext();
        if (context != null) {
            if (context.persistSettled) {
                return context.persistResult;
            }
            context.persistSettled = true;
            context.persistResult = settleProjectSave(doc, savedArchivePath, succeeded, context);
            return context.persistResult;
        }
        return settleProjectSave(doc, savedArchivePath, succeeded, null);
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
     * Reconciles document extension state after a native CAFF project archive save completes.
     *
     * <p>Project files ({@code .cmo3}, {@code .can3}, {@code .tcmo3}, {@code .tcan3}) are written
     * once through Cubism's native {@code ArchiveWriter} via {@link #beforeHostArchiveWrite}; this
     * method performs no secondary ZIP rewrite.</p>
     *
     * @param documentId active document identifier
     * @param savedArchivePath path to the saved archive
     * @return {@code true} when extension entries were embedded or previously embedded entries were
     *     cleaned by the native save
     */
    public boolean onDocumentSaved(final String documentId, final Path savedArchivePath) {
        final String doc = requireDocumentId(documentId);
        Objects.requireNonNull(savedArchivePath, "savedArchivePath");
        final Deque<SaveContext> stack = activeSaves.get();
        final SaveContext current = stack.peek();
        if (current != null) {
            if (current.persistSettled) {
                return current.persistResult;
            }
            current.persistSettled = true;
            current.persistResult = settleProjectSave(doc, savedArchivePath, true, current);
            return current.persistResult;
        }
        activeSaves.remove();
        return settleProjectSave(doc, savedArchivePath, true, null);
    }

    private boolean settleProjectSave(
            final String doc, final Path savedArchivePath, final boolean succeeded, final SaveContext context) {
        final String effectiveDoc =
                context != null && context.resolvedDocumentId != null ? context.resolvedDocumentId : doc;
        final LifecycleInvocation persistInvocation =
                context != null ? context.persistInvocation : standalonePersistInvocations.remove(effectiveDoc);
        final boolean persistVetoed = (context != null && context.persistVetoed)
                || (persistInvocation != null && persistInvocation.cancelled());
        if (!succeeded) {
            lastNativeWriteEmbedded.remove(doc);
            if (context != null && context.resolvedDocumentId != null) {
                lastNativeWriteEmbedded.remove(context.resolvedDocumentId);
            }
            if (persistInvocation != null && !persistVetoed) {
                completeLifecycle(persistInvocation, false, null);
            }
            return false;
        }
        final Path effectivePath = savedArchivePath != null
                ? savedArchivePath
                : context != null && context.writtenPath != null
                        ? context.writtenPath
                        : context != null ? context.targetPath : documentPathById.get(effectiveDoc);
        if (persistVetoed) {
            lastNativeWriteEmbedded.remove(effectiveDoc);
            return false;
        }
        if (persistInvocation != null) {
            boolean settledOk = false;
            Throwable failure = null;
            try {
                final boolean result = reconcileAfterNativeSave(effectiveDoc, effectivePath, context);
                settledOk = true;
                return result;
            } catch (RuntimeException error) {
                failure = error;
                throw error;
            } catch (Throwable error) {
                FatalErrors.rethrowIfFatal(error);
                failure = error;
                throw error;
            } finally {
                completeLifecycle(persistInvocation, settledOk, failure);
            }
        }
        final DocumentArchiveSettings active = currentSettings.get();
        final LifecycleInvocation invocation = beginLifecycle(new DocumentArchiveLifecycleEvent.Descriptor(
                DocumentArchiveLifecycleEvent.Operation.PERSIST,
                Optional.of(effectiveDoc),
                Optional.empty(),
                sanitizeTargetName(effectivePath),
                Optional.empty(),
                Optional.of(active)));
        if (invocation.cancelled()) {
            lastNativeWriteEmbedded.remove(effectiveDoc);
            return false;
        }
        boolean settledOk = false;
        Throwable failure = null;
        try {
            final boolean result = reconcileAfterNativeSave(effectiveDoc, effectivePath, context);
            settledOk = true;
            return result;
        } catch (RuntimeException error) {
            failure = error;
            throw error;
        } catch (Throwable error) {
            FatalErrors.rethrowIfFatal(error);
            failure = error;
            throw error;
        } finally {
            completeLifecycle(invocation, settledOk, failure);
        }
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
     * @throws DocumentArchiveExportVetoedException when a {@code BeforeVeto} subscriber cancels {@code Operation.EXPORT}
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
        final LifecycleInvocation invocation = beginLifecycle(new DocumentArchiveLifecycleEvent.Descriptor(
                DocumentArchiveLifecycleEvent.Operation.EXPORT,
                Optional.of(doc),
                Optional.empty(),
                sanitizeTargetName(effectivePath),
                Optional.empty(),
                Optional.of(active)));
        if (invocation.cancelled()) {
            throw new DocumentArchiveExportVetoedException(
                    invocation.cancellationReason().orElse("Export vetoed"));
        }
        boolean succeeded = false;
        Throwable failure = null;
        try {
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
            succeeded = true;
            return effectivePath;
        } catch (IOException | RuntimeException error) {
            failure = error;
            throw error;
        } catch (Throwable error) {
            FatalErrors.rethrowIfFatal(error);
            failure = error;
            throw error;
        } finally {
            completeLifecycle(invocation, succeeded, failure);
        }
    }

    /**
     * Releases staged/cached extension entries for a closed document.
     *
     * @param documentId closed document identifier
     */
    public void onDocumentClosed(final String documentId) {
        if (documentId != null && !documentId.isBlank()) {
            entriesByDocument.remove(documentId);
            embeddedExtensionDocuments.remove(documentId);
            pendingArchivePersistence.remove(documentId);
            lastNativeWriteEmbedded.remove(documentId);
            standalonePersistInvocations.remove(documentId);
            final Path previous = documentPathById.remove(documentId);
            if (previous != null) {
                documentIdByPath.remove(previous, documentId);
            }
        }
    }

    private LifecycleInvocation beginLifecycle(final DocumentArchiveLifecycleEvent.Descriptor descriptor) {
        final RuntimeEventBroker broker = eventBroker.get();
        if (broker == null) {
            return new LifecycleInvocation(descriptor, null, false, Optional.empty());
        }
        try {
            final Optional<String> veto =
                    broker.publishRuntimeCancellableScoped(DocumentArchiveLifecycleEvent.BeforeVeto.class, () -> {
                        final DocumentArchiveLifecycleEvent.BeforeVeto.Callback callback =
                                DocumentArchiveLifecycleEvent.BeforeVeto.openCallback(descriptor);
                        return new RuntimeEventBroker.CancellableCallback() {
                            @Override
                            public DocumentArchiveLifecycleEvent.BeforeVeto event() {
                                return callback.event();
                            }

                            @Override
                            public void close() {
                                callback.close();
                            }
                        };
                    });
            if (veto.isPresent()) {
                return new LifecycleInvocation(descriptor, broker, true, veto);
            }
        } catch (Throwable error) {
            FatalErrors.rethrowIfFatal(error);
            RuntimeDiagnostics.warn(
                    DIAGNOSTIC_SOURCE,
                    "DocumentArchiveLifecycleEvent.BeforeVeto failed safely: "
                            + error.getClass().getName());
        }
        try {
            broker.publishRuntimeSync(new DocumentArchiveLifecycleEvent.Before(descriptor));
        } catch (Throwable error) {
            FatalErrors.rethrowIfFatal(error);
            RuntimeDiagnostics.warn(
                    DIAGNOSTIC_SOURCE,
                    "DocumentArchiveLifecycleEvent.Before failed safely: "
                            + error.getClass().getName());
        }
        return new LifecycleInvocation(descriptor, broker, false, Optional.empty());
    }

    private void completeLifecycle(
            final LifecycleInvocation invocation, final boolean succeeded, final Throwable failure) {
        if (invocation.cancelled() || invocation.broker() == null) {
            return;
        }
        final Optional<String> failureSummary = succeeded
                ? Optional.empty()
                : Optional.of(
                        failure == null
                                ? "Operation failed"
                                : failure.getClass().getSimpleName());
        try {
            if (succeeded) {
                invocation.broker().publishRuntime(new DocumentArchiveLifecycleEvent.On(invocation.descriptor()));
            }
            invocation
                    .broker()
                    .publishRuntime(new DocumentArchiveLifecycleEvent.After(
                            invocation.descriptor(), succeeded, failureSummary));
        } catch (Throwable error) {
            FatalErrors.rethrowIfFatal(error);
            RuntimeDiagnostics.warn(
                    DIAGNOSTIC_SOURCE,
                    "DocumentArchiveLifecycleEvent settlement failed safely: "
                            + error.getClass().getName());
        }
    }

    private static Optional<String> sanitizeTargetName(final Path path) {
        if (path == null) {
            return Optional.empty();
        }
        final Path fileName = path.getFileName();
        if (fileName == null) {
            return Optional.empty();
        }
        final String name = fileName.toString().trim();
        return name.isEmpty() ? Optional.empty() : Optional.of(name);
    }

    private boolean reconcileAfterNativeSave(final String doc, final Path savedArchivePath, final SaveContext context) {
        if (savedArchivePath != null) {
            associateDocumentPath(doc, savedArchivePath);
        }
        final Boolean recordedNative = lastNativeWriteEmbedded.remove(doc);
        final boolean embeddedNow = context != null && context.embeddedEntriesWritten
                || Boolean.TRUE.equals(recordedNative)
                || (recordedNative == null && !entriesForProjectSave(doc).isEmpty());
        if (embeddedNow) {
            embeddedExtensionDocuments.add(doc);
            pendingArchivePersistence.remove(doc);
            return true;
        }
        final boolean wasEmbedded = embeddedExtensionDocuments.remove(doc);
        pendingArchivePersistence.remove(doc);
        if (!currentSettings.get().writeConfigToProjectFile()) {
            entriesByDocument.remove(doc);
        }
        return wasEmbedded;
    }

    private String resolveSavingDocumentId(final SaveContext current, final Path normalizedTarget) {
        if (current != null) {
            for (final String candidate : current.candidateDocumentIds) {
                final ConcurrentHashMap<String, String> entries = entriesByDocument.get(candidate);
                if (entries != null && !entries.isEmpty()) {
                    return candidate;
                }
            }
            for (final String candidate : current.candidateDocumentIds) {
                if (embeddedExtensionDocuments.contains(candidate) || pendingArchivePersistence.contains(candidate)) {
                    return candidate;
                }
            }
            return current.candidateDocumentIds.get(0);
        }
        if (normalizedTarget != null) {
            final String mapped = documentIdByPath.get(normalizedTarget);
            if (mapped != null) {
                return mapped;
            }
        }
        return null;
    }

    private SaveContext popSaveContext() {
        final Deque<SaveContext> stack = activeSaves.get();
        final SaveContext context = stack.poll();
        if (stack.isEmpty()) {
            activeSaves.remove();
        }
        return context;
    }

    private static List<String> extractDocumentIds(final ProjectFileOperationResult result) {
        final Map<String, Boolean> unique = new LinkedHashMap<>();
        final Optional<ProjectContentSnapshot> content = result.content();
        if (content.isPresent()) {
            for (final String docId : content.get().documentIds()) {
                if (docId != null && !docId.isBlank()) {
                    unique.put(docId, Boolean.TRUE);
                }
            }
            final String contentId = content.get().contentId();
            if (contentId != null && !contentId.isBlank()) {
                unique.put(contentId, Boolean.TRUE);
            }
        }
        result.request().contentId().filter(id -> !id.isBlank()).ifPresent(id -> unique.put(id, Boolean.TRUE));
        return List.copyOf(unique.keySet());
    }

    private static Path normalizePath(final Path path) {
        return path.toAbsolutePath().normalize();
    }

    private static String requireDocumentId(final String documentId) {
        if (documentId == null || documentId.isBlank()) {
            throw new IllegalArgumentException("documentId must not be null or blank.");
        }
        return documentId;
    }

    private record LifecycleInvocation(
            DocumentArchiveLifecycleEvent.Descriptor descriptor,
            RuntimeEventBroker broker,
            boolean cancelled,
            Optional<String> cancellationReason) {}

    private static final class SaveContext {
        private List<String> candidateDocumentIds;
        private Path targetPath;
        private String resolvedDocumentId;
        private Path writtenPath;
        private boolean embeddedEntriesWritten;
        private LifecycleInvocation persistInvocation;
        private boolean persistVetoed;
        private boolean persistSettled;
        private boolean persistResult;

        private SaveContext(final List<String> candidateDocumentIds, final Path targetPath) {
            this.candidateDocumentIds = candidateDocumentIds;
            this.targetPath = targetPath;
        }
    }
}
