package dev.turboism.adapter.cubism.lifecycle;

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
    private volatile RuntimeEventBroker eventBroker;

    /** Attaches the session broker used for runtime-owned document observations. */
    public void attachEventBroker(final RuntimeEventBroker broker) {
        final RuntimeEventBroker value = Objects.requireNonNull(broker, "broker");
        synchronized (this) {
            if (eventBroker != null && eventBroker != value) {
                throw new IllegalStateException("Project-document lifecycle events already belong to another broker.");
            }
            eventBroker = value;
        }
    }

    /** Announces that the project-file operation is starting. */
    public void before(final ProjectFileOperation operation) {
        Objects.requireNonNull(operation, "operation");
        publish(new ProjectDocumentLifecycleEvent.Before(
                operationOf(operation), operation.contentId(), kindOf(operation)));
    }

    /** Announces that the project-file operation took effect. */
    public void on(final ProjectFileOperation operation) {
        on(operation, Optional.empty());
    }

    /** Announces that the project-file operation took effect with an optional resolved content id. */
    public void on(final ProjectFileOperation operation, final Optional<String> resolvedContentId) {
        Objects.requireNonNull(operation, "operation");
        final Optional<String> documentId = effectiveDocumentId(operation, resolvedContentId);
        publish(new ProjectDocumentLifecycleEvent.On(operationOf(operation), documentId, kindOf(operation)));
    }

    /**
     * Announces that the project-file operation settled, together with the semantic document
     * operation it proves.
     */
    public void after(final ProjectFileOperation operation, final boolean succeeded) {
        after(operation, Optional.empty(), succeeded);
    }

    /**
     * Announces that the project-file operation settled with an optional resolved content id,
     * together with the semantic document operation it proves.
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

    /** Announces that the active document identity changed. */
    public void switchedDocument(final Optional<String> documentId, final Optional<DocumentKind> kind) {
        final Optional<String> identity = Objects.requireNonNull(documentId, "documentId");
        final Optional<DocumentKind> documentKind = Objects.requireNonNull(kind, "kind");
        publish(new ProjectDocumentLifecycleEvent.On(
                ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE, identity, documentKind));
        publish(new ProjectDocumentLifecycleEvent.After(
                ProjectDocumentLifecycleEvent.Operation.SWITCH_ACTIVE, true, identity, documentKind));
        publishSemantic(CubismOperation.SWITCH_DOCUMENT, CubismOperationOrigin.TURBOISM_API, identity, true);
    }

    /** Announces an observed Editor selection change as a semantic operation. */
    public void selectionChanged() {
        publishSemantic(CubismOperation.CHANGE_SELECTION, CubismOperationOrigin.HOST_UI, Optional.empty(), true);
    }

    /**
     * Announces the semantic operation a document identity change proves.
     *
     * <p>The observation phase already happened, so only {@code On} and {@code After} are emitted.
     * The correlation payload carries the document identity as its subject and never a native
     * label, because a label is never an identity.</p>
     */
    private void publishSemantic(
            final CubismOperation operation, final Optional<String> documentId, final boolean succeeded) {
        publishSemantic(operation, CubismOperationOrigin.TURBOISM_API, documentId, succeeded);
    }

    private void publishSemantic(
            final CubismOperation operation,
            final CubismOperationOrigin origin,
            final Optional<String> subjectId,
            final boolean succeeded) {
        final RuntimeEventBroker broker = eventBroker;
        if (broker == null) {
            return;
        }
        final CubismOperationEvent event = new CubismOperationEvent(
                semanticSequence.incrementAndGet(),
                Objects.requireNonNull(operation, "operation"),
                Objects.requireNonNull(origin, "origin"),
                Objects.requireNonNull(subjectId, "subjectId"),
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

    /** Maps a project-file operation onto its document-level semantic operation. */
    private static Optional<CubismOperation> semanticOperationOf(final ProjectFileOperation operation) {
        return switch (operation.operation()) {
            case CREATE, OPEN -> Optional.of(CubismOperation.OPEN_DOCUMENT);
            case SAVE -> Optional.of(CubismOperation.SAVE_DOCUMENT);
            case CLOSE -> Optional.of(CubismOperation.CLOSE_DOCUMENT);
        };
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
}
