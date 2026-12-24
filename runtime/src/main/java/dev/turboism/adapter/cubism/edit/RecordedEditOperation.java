package dev.turboism.adapter.cubism.edit;

import dev.turboism.sdk.cubism.event.CubismOperation;
import java.util.Objects;
import java.util.Optional;

/**
 * One mutating operation intent buffered inside an open {@link RuntimeEditSession} until the
 * session commits.
 */
record RecordedEditOperation(CubismOperation operation, Optional<String> subjectId, Optional<String> label) {

    RecordedEditOperation {
        Objects.requireNonNull(operation, "operation");
        Objects.requireNonNull(subjectId, "subjectId");
        Objects.requireNonNull(label, "label");
    }
}
