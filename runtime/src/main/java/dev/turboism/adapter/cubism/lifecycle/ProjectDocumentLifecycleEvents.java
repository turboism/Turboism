package dev.turboism.adapter.cubism.lifecycle;

import dev.turboism.core.event.DeferredSemanticLifecycleScope;
import dev.turboism.core.event.RuntimeEventBroker;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.cubism.ProjectContentKind;
import dev.turboism.sdk.cubism.ProjectFileOperation;
import dev.turboism.sdk.cubism.event.CubismOperation;
import dev.turboism.sdk.cubism.event.CubismOperationEvent;
import dev.turboism.sdk.cubism.event.CubismOperationLifecycleEvent;
import dev.turboism.sdk.cubism.event.CubismOperationOrigin;
import dev.turboism.sdk.cubism.event.ProjectDocumentLifecycleEvent;
import java.util.EnumMap;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Maps project-file and document-identity changes onto {@link ProjectDocumentLifecycleEvent} states.
 *
 * <p>A producer that receives no broker publishes nothing, so unit-level coordinators stay usable
 * without a session event bus. Publication failures are contained: the file operation's own result
 * never depends on an observer.</p>
 */
public final class ProjectDocumentLifecycleEvents {

    private final AtomicLong semanticSequence = new AtomicLong();
    /**
     * Correlation sequence announced by {@link #before} for the semantic operation still settling on
     * this thread. The host reports a file completion on the thread that started it, mirroring the
     * per-thread invocation stack the project-file coordinator keeps.
     */
    private final ThreadLocal<EnumMap<CubismOperation, Long>> pendingSemantic = new ThreadLocal<>();

    private volatile RuntimeEventBroker eventBroker;

    /**
     * Attaches the session broker used for runtime-owned document observations.
     *
     * @param broker the broker
     */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value && !eventBroker.isSynchronousOnly()) {
                throw new IllegalStateException("Project-document lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /**
     * Announces synchronously that the project-file operation is starting.
     *
     * @param operation the operation
     */
    public void before(final ProjectFileOperation operation) {
        Objects.requireNonNull(operation, "operation");
        if (eventBroker == null) {
            return;
        }
        final Optional<String> contentId = operation.contentId();
        publishSync(new ProjectDocumentLifecycleEvent.Before(operationOf(operation), contentId, kindOf(operation)));
        // A controllable document operation is bracketed by a synchronous semantic Before, so a
        // plugin can hold a transaction state across the file operation. The announced sequence is
        // remembered per thread and reused by the settle phase, because the host reports the
        // completion on the same thread that started it.
        semanticOperationOf(operation).ifPresent(semantic -> {
            final long sequence = semanticSequence.incrementAndGet();
            EnumMap<CubismOperation, Long> pending = pendingSemantic.get();
            if (pending == null) {
                pending = new EnumMap<>(CubismOperation.class);
                pendingSemantic.set(pending);
            }
            pending.put(semantic, sequence);
            publishSync(new CubismOperationLifecycleEvent.Before(new CubismOperationEvent(
                    sequence, semantic, CubismOperationOrigin.TURBOISM_API, contentId, Optional.empty())));
        });
    }

    /**
     * Announces that the project-file operation took effect.
     *
     * @param operation the operation
     */
    public void on(final ProjectFileOperation operation) {
        on(operation, Optional.empty());
    }

    /**
     * Announces that the project-file operation took effect with an optional resolved content id.
     *
     * @param operation the operation
     * @param resolvedContentId the resolved content id
     */
    public void on(final ProjectFileOperation operation, final Optional<String> resolvedContentId) {
        Objects.requireNonNull(operation, "operation");
        final Optional<String> documentId = effectiveDocumentId(operation, resolvedContentId);
        publish(new ProjectDocumentLifecycleEvent.On(operationOf(operation), documentId, kindOf(operation)));
    }

    /**
     * Announces that the project-file operation settled, together with the semantic document
     * operation it proves.
     *
     * @param operation the operation
     * @param succeeded whether succeeded is enabled
     */
    public void after(final ProjectFileOperation operation, final boolean succeeded) {
        after(operation, Optional.empty(), succeeded);
    }

    /**
     * Announces that the project-file operation settled with an optional resolved content id,
     * together with the semantic document operation it proves.
     *
     * @param operation the operation
     * @param resolvedContentId the resolved content id
     * @param succeeded whether succeeded is enabled
     */
    public void after(
            final ProjectFileOperation operation, final Optional<String> resolvedContentId, final boolean succeeded) {
        Objects.requireNonNull(operation, "operation");
        final Optional<String> documentId = effectiveDocumentId(operation, resolvedContentId);
        publish(new ProjectDocumentLifecycleEvent.After(
                operationOf(operation), succeeded, documentId, kindOf(operation)));
        semanticOperationOf(operation).ifPresent(semantic -> publishSemantic(semantic, documentId, succeeded));
    }

    private static Optional<String> effectiveDocumentId(
            final ProjectFileOperation operation, final Optional<String> resolvedContentId) {
        if (operation.contentId().isPresent()) {
            return operation.contentId();
        }
        return Objects.requireNonNull(resolvedContentId, "resolvedContentId").filter(id -> !id.isBlank());
    }

    /**
     * Announces that the active document identity changed.
     *
     * @param documentId the document id
     * @param kind the kind
     */
    public void switchedDocument(final Optional<String> documentId, final Optional<DocumentKind> kind) {
        final Optional<String> identity = Objects.requireNonNull(documentId, "documentId");
        final Optional<DocumentKind> documentKind = Objects.requireNonNull(kind, "kind");
        publish(new ProjectDocumentLifecycleEvent.On(
                ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE, identity, documentKind));
        publish(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE, true, identity, documentKind));
        publishSemantic(CubismOperation.SWITCH_DOCUMENT, identity);
    }

    /**
     * Announces the semantic operation a document identity change proves.
     *
     * <p>The observation phase already happened, so only {@code On} and {@code After} are emitted.
     * The correlation payload carries the document identity as its subject and never a native
     * label, because a label is never an identity.</p>
     */
    private void publishSemantic(final CubismOperation operation, final Optional<String> documentId) {
        publishSemantic(operation, documentId, true);
    }

    private void publishSemantic(
            final CubismOperation operation, final Optional<String> documentId, final boolean succeeded) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        final CubismOperationEvent event = new CubismOperationEvent(
                settledSequence(Objects.requireNonNull(operation, "operation")),
                operation,
                CubismOperationOrigin.TURBOISM_API,
                Objects.requireNonNull(documentId, "documentId"),
                Optional.empty());
        try {
            if (succeeded) {
                broker.publishRuntime(new CubismOperationLifecycleEvent.On(event));
            }
            broker.publishRuntime(new CubismOperationLifecycleEvent.After(event, succeeded));
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    /**
     * Returns the sequence announced for {@code operation} by {@link #before}, or a fresh one for an
     * operation this producer only observed settling.
     */
    private long settledSequence(final CubismOperation operation) {
        final EnumMap<CubismOperation, Long> pending = pendingSemantic.get();
        if (pending == null) {
            return semanticSequence.incrementAndGet();
        }
        final Long announced = pending.remove(operation);
        if (pending.isEmpty()) {
            pendingSemantic.remove();
        }
        return announced != null ? announced : semanticSequence.incrementAndGet();
    }

    /** Maps a project-file operation onto its document-level semantic operation. */
    private static Optional<CubismOperation> semanticOperationOf(final ProjectFileOperation operation) {
        return switch (operation.operation()) {
            case CREATE, OPEN ->
                isSemanticOperationActive(CubismOperation.OPEN_DOCUMENT)
                        ? Optional.empty()
                        : Optional.of(CubismOperation.OPEN_DOCUMENT);
            case SAVE ->
                isSemanticOperationActive(CubismOperation.SAVE_DOCUMENT_AS)
                                || isSemanticOperationActive(CubismOperation.SAVE_DOCUMENT)
                        ? Optional.empty()
                        : Optional.of(CubismOperation.SAVE_DOCUMENT);
            case CLOSE -> Optional.of(CubismOperation.CLOSE_DOCUMENT);
        };
    }

    private static boolean isSemanticOperationActive(final CubismOperation operation) {
        return SemanticOperationLifecycleCoordinator.isActiveOnCurrentThread(operation)
                || DeferredSemanticLifecycleScope.isActivatedOperation(operation);
    }

    private static ProjectDocumentLifecycleEvent.Operation operationOf(final ProjectFileOperation operation) {
        return switch (operation.operation()) {
            case CREATE -> ProjectDocumentLifecycleEvent.Operation.CREATE;
            case OPEN -> ProjectDocumentLifecycleEvent.Operation.OPEN;
            case SAVE -> ProjectDocumentLifecycleEvent.Operation.SAVE;
            case CLOSE -> ProjectDocumentLifecycleEvent.Operation.CLOSE;
        };
    }

    private static Optional<DocumentKind> kindOf(final ProjectFileOperation operation) {
        return operation.kind() == ProjectContentKind.MODEL
                ? Optional.of(DocumentKind.MODEL)
                : Optional.of(DocumentKind.ANIMATION_SCENE);
    }

    private void publish(final dev.turboism.sdk.event.TurboismEvent event) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntime(event);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }

    private void publishSync(final dev.turboism.sdk.event.TurboismEvent event) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        try {
            broker.publishRuntimeSync(event);
        } catch (RuntimeException | Error failure) {
            FatalErrors.rethrowIfFatal(failure);
        }
    }
}
