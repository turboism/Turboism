package dev.turboism.sdk.cubism.model.relations;

import dev.turboism.sdk.CubismEditor;

/**
 * Compare-and-swap state token binding a read-only preview to the active Cubism document, model,
 * and native Undo history revision.
 *
 * @param documentId the active Cubism document identifier
 * @param modelId the active Cubism model identifier
 * @param historyGeneration the native Undo history generation counter
 * @param historyRevision the native Undo history revision counter
 */
@CubismEditor(from = "5.0.00")
public record ModelObjectStateToken(String documentId, String modelId, long historyGeneration, long historyRevision) {

    /**
     * Validates non-blank identifiers and non-negative history counters.
     *
     * @param documentId the active Cubism document identifier
     * @param modelId the active Cubism model identifier
     * @param historyGeneration the native Undo history generation counter
     * @param historyRevision the native Undo history revision counter
     */
    public ModelObjectStateToken {
        documentId = RelationContracts.requireStrippedText(
                documentId, "documentId", RelationContracts.MAX_IDENTIFIER_LENGTH);
        modelId = RelationContracts.requireStrippedText(modelId, "modelId", RelationContracts.MAX_IDENTIFIER_LENGTH);
        if (historyGeneration < 0) {
            throw new IllegalArgumentException("historyGeneration must be non-negative: " + historyGeneration);
        }
        if (historyRevision < 0) {
            throw new IllegalArgumentException("historyRevision must be non-negative: " + historyRevision);
        }
    }
}
