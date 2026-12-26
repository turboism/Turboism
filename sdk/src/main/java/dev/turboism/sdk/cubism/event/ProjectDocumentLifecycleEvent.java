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

    /**
     * Returns the document operation this state describes.
     *
     * @return the operation
     */
    Operation operation();

    /** The document operation identity. */
    enum Operation {
        /** Create option. */
        CREATE,
        /** Open option. */
        OPEN,
        /** Save option. */
        SAVE,
        /** Close option. */
        CLOSE,
        /** Switch active option. */
        SWITCH_ACTIVE
    }

    /**
     * State published when the operation starts.
     *
     * @param operation the operation that is starting
     * @param documentId the document identity, empty when only the file name is known
     * @param kind the document kind, empty when the host has not classified it yet
     */
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.SYNCHRONOUS_OBSERVATION)
    record Before(Operation operation, Optional<String> documentId, Optional<DocumentKind> kind)
            implements ProjectDocumentLifecycleEvent {
        /**
         * Creates a new {@code Before} instance.
         *
         * @param operation the operation
         * @param documentId the document ID
         * @param kind the kind
         */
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
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record On(Operation operation, Optional<String> documentId, Optional<DocumentKind> kind)
            implements ProjectDocumentLifecycleEvent {
        /**
         * Creates a new {@code On} instance.
         *
         * @param operation the operation
         * @param documentId the document ID
         * @param kind the kind
         */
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
    @TurboismEvent.Delivery(TurboismEvent.DeliveryMode.ASYNC)
    record After(Operation operation, boolean succeeded, Optional<String> documentId, Optional<DocumentKind> kind)
            implements ProjectDocumentLifecycleEvent {
        /**
         * Creates a new {@code After} instance.
         *
         * @param operation the operation
         * @param succeeded the succeeded
         * @param documentId the document ID
         * @param kind the kind
         */
        public After {
            operation = Objects.requireNonNull(operation, "operation");
            documentId = Objects.requireNonNull(documentId, "documentId");
            kind = Objects.requireNonNull(kind, "kind");
        }
    }
}
