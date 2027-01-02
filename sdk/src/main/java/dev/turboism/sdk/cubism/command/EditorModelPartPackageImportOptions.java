package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.model.PartId;
import java.util.Objects;
import java.util.Optional;

/**
 * Typed options for {@link EditorFileCommand#IMPORT_MODEL_PART_PACKAGE}.
 *
 * @param targetParentPartId optional target parent Part ID in the active model; empty inserts
 *     according to the current model root/selection context
 * @param conflictPolicy strategy applied when incoming Part, Parameter, ArtMesh, or Deformer IDs
 *     collide with existing objects in the active model
 */
@CubismEditor
public record EditorModelPartPackageImportOptions(Optional<PartId> targetParentPartId, ConflictPolicy conflictPolicy)
        implements EditorFileCommandOptions {

    /**
     * Policy for handling Part, Parameter, ArtMesh, or Deformer ID collisions during {@code .cmp3}
     * import.
     */
    @CubismEditor
    public enum ConflictPolicy {
        /**
         * Delegates to Cubism's native part-package merge behavior (combining matching parameters
         * and auto-generating unique IDs for conflicting objects).
         */
        MERGE_COMPATIBLE,
        /**
         * Preflights incoming Part, Parameter, ArtMesh, and Deformer IDs against the active model
         * and rejects the import without mutating the model if any ID already exists.
         */
        FAIL_ON_ID_CONFLICT
    }

    /**
     * Validates non-null option fields.
     *
     * @param targetParentPartId optional target parent Part ID
     * @param conflictPolicy collision handling policy
     */
    public EditorModelPartPackageImportOptions {
        targetParentPartId = Objects.requireNonNull(targetParentPartId, "targetParentPartId");
        conflictPolicy = Objects.requireNonNull(conflictPolicy, "conflictPolicy");
    }

    /**
     * Returns default import options: root/default insertion context and native compatible merge.
     *
     * @return default import options
     */
    public static EditorModelPartPackageImportOptions defaults() {
        return new EditorModelPartPackageImportOptions(Optional.empty(), ConflictPolicy.MERGE_COMPATIBLE);
    }

    @Override
    public boolean supports(final EditorFileCommand command) {
        return command == EditorFileCommand.IMPORT_MODEL_PART_PACKAGE;
    }
}
