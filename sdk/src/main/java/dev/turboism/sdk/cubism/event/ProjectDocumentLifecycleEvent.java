package dev.turboism.sdk.cubism.event;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.DocumentKind;
import dev.turboism.sdk.event.TurboismEvent;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed lifecycle states of one Cubism editor document operation.
 *
 * <p>{@link ProjectFileLifecycleEvent} reports content-level model and animation file operations.
 * This family reports the editor document surface instead: create, open, save, close, and the
 * active-document switch. Together they let a subscriber follow the focused document without
 * polling the host selection snapshot.</p>
 *
 * <p>Every producer emits the same ordered trio: {@link Before} when the operation starts,
 * {@link On} when the document identity is known, and {@link After} when the operation settled.
 * {@link Operation#SWITCH_ACTIVE} has no runtime-requested start, so it only emits {@code On} and
 * {@code After}.</p>
 */
@CubismEditor(from = "5.0.00")
public sealed interface ProjectDocumentLifecycleEvent extends TurboismEvent
        permits ProjectDocumentLifecycleEvent.Before,
                ProjectDocumentLifecycleEvent.On,
                ProjectDocumentLifecycleEvent.After {

    /** Returns the document operation this state describes. */
    Operation operation();

    /** The document operation identity. */
    enum Operation {
        CREATE,
        OPEN,
        SAVE,
        CLOSE,
        SWITCH_ACTIVE
    }

    /**
     * State published when the operation starts.
     *
     * @param operation the operation that is starting
     * @param documentId the document identity, empty when only the file name is known
     * @param kind the document kind, empty when the host has not classified it yet
     */
    record Before(Operation operation, Optional<String> documentId, Optional<DocumentKind> kind)
            implements ProjectDocumentLifecycleEvent {
        public Before {
            operation = Objects.requireNonNull(operation, "operation");
            documentId = Objects.requireNonNull(documentId, "documentId");
            kind = Objects.requireNonNull(kind, "kind");
        }
    }

    /**
     * State published when the document operation took effect.
     *
     * @param operation the operation that ran
     * @param documentId the document identity, empty when only the file name is known
     * @param kind the document kind, empty when the host has not classified it
     */
    record On(Operation operation, Optional<String> documentId, Optional<DocumentKind> kind)
            implements ProjectDocumentLifecycleEvent {
        public On {
            operation = Objects.requireNonNull(operation, "operation");
            documentId = Objects.requireNonNull(documentId, "documentId");
            kind = Objects.requireNonNull(kind, "kind");
        }
    }

    /**
     * State published after the document operation settled.
     *
     * @param operation the operation that ran
     * @param succeeded whether the operation reached its requested result
     * @param documentId the document identity, empty when only the file name is known
     * @param kind the document kind, empty when the host has not classified it
     */
    record After(Operation operation, boolean succeeded, Optional<String> documentId, Optional<DocumentKind> kind)
            implements ProjectDocumentLifecycleEvent {
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            documentId = Objects.requireNonNull(documentId, "documentId");
            kind = Objects.requireNonNull(kind, "kind");
        }
    }
}
