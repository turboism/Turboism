package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

/**
 * Invokes the verified Cubism Editor {@code CubismIdConverter} model ID conversion pipeline on the
 * active modeling view context across all reviewed 5.0–5.3 releases.
 *
 * @param direction target Cubism ID naming convention ({@link Direction#TO_21} or {@link Direction#TO_30})
 * @param scopes non-empty set of model object types whose IDs should be converted
 */
@CubismEditor
public record EditorConvertIdModelRequest(Direction direction, Set<TargetScope> scopes)
        implements EditorParameterizedRequest {

    /** Target Cubism ID naming convention for model ID conversion. */
    @CubismEditor
    public enum Direction {
        /** Convert Cubism 3.0+ IDs to Cubism 2.1 naming format ({@code IdConverter/d.a}). */
        TO_21,
        /** Convert Cubism 2.1 IDs to Cubism 3.0+ naming format ({@code IdConverter/d.b}). */
        TO_30
    }

    /** Model object categories eligible for ID conversion. */
    @CubismEditor
    public enum TargetScope {
        /** Model parameters ({@code CParameterSource}). */
        PARAMETER,
        /** Model parts ({@code CPartSource}, excluding the root part sentinel). */
        PART,
        /** Warp and rotation deformers ({@code ACDeformerSource}). */
        DEFORMER,
        /** ArtMesh drawables ({@code CArtMeshSource}). */
        ART_MESH,
        /** ArtPath drawables ({@code CArtPathSource}). */
        ART_PATH,
        /** Parameter groups ({@code CParameterGroup}). */
        PARAMETER_GROUP
    }

    private static final Set<TargetScope> ALL_SCOPES = Set.copyOf(EnumSet.allOf(TargetScope.class));

    /**
     * Creates a validated model ID conversion request.
     *
     * @param direction target Cubism ID naming convention ({@link Direction#TO_21} or {@link Direction#TO_30})
     * @param scopes non-empty set of model object types whose IDs should be converted
     */
    public EditorConvertIdModelRequest {
        Objects.requireNonNull(direction, "direction");
        Objects.requireNonNull(scopes, "scopes");
        scopes = Set.copyOf(scopes);
        if (scopes.isEmpty()) {
            throw new IllegalArgumentException("scopes must not be empty");
        }
    }

    /**
     * Creates a default request converting all model object scopes to Cubism 3.0 naming format.
     */
    public EditorConvertIdModelRequest() {
        this(Direction.TO_30, ALL_SCOPES);
    }

    /**
     * Creates a request converting all model object scopes along the given direction.
     *
     * @param direction target Cubism ID naming convention
     */
    public EditorConvertIdModelRequest(final Direction direction) {
        this(direction, ALL_SCOPES);
    }

    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.CONVERT_ID_MODEL;
    }
}
