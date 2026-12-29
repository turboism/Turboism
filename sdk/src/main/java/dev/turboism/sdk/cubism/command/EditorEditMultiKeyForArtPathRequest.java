package dev.turboism.sdk.cubism.command;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.command.EditorEditMultiKeyRequest.ParameterKeySelection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Projects and bakes ArtPath control-point deformations following selected target ArtMeshes across
 * selected normal and/or blendshape parameter key combinations without opening a dialog.
 *
 * <p>Mirrors Cubism Editor's native ArtPath Multi-Key Edit workflow ({@code multiKeyEditor.H} /
 * {@code multiKeyEditor.P}): requires at least one selected ArtPath and at least one selected
 * reference ArtMesh, temporarily detaches each ArtPath's target deformer during projection, adds
 * missing parameter keys when {@link #addMissingKeys()} is enabled, projects ArtPath control points
 * onto each matched keyform using the deformed reference mesh geometry, and restores target
 * deformers and parameter values inside a single Undo step.</p>
 *
 * @param opacity deprecated legacy component retained only for binary compatibility; must be empty
 * @param drawOrder deprecated legacy component retained only for binary compatibility; must be
 *     empty
 * @param normalParameterKeys normal-parameter key-value selections defining target key combinations
 * @param blendShapeParameterKeys blendshape/morph-target parameter key-value selections defining
 *     target key combinations
 * @param addMissingKeys whether to create missing parameter keys on target ArtPaths before
 *     projecting (native default: {@code true})
 * @param projectSelectedControlPointsOnly whether to restrict projection to currently selected
 *     ArtPath control points when a point selection exists, or project all control points (native
 *     default: {@code true})
 */
@CubismEditor
public record EditorEditMultiKeyForArtPathRequest(
        Optional<Float> opacity,
        Optional<Integer> drawOrder,
        List<ParameterKeySelection> normalParameterKeys,
        List<ParameterKeySelection> blendShapeParameterKeys,
        boolean addMissingKeys,
        boolean projectSelectedControlPointsOnly)
        implements EditorParameterizedRequest {

    /**
     * Validates that legacy opacity/drawOrder components are empty and at least one normal or
     * blendshape parameter key selection is provided.
     *
     * @param opacity deprecated legacy component; must be empty
     * @param drawOrder deprecated legacy component; must be empty
     * @param normalParameterKeys normal-parameter key selections
     * @param blendShapeParameterKeys blendshape-parameter key selections
     * @param addMissingKeys whether to add missing parameter keys on target ArtPaths
     * @param projectSelectedControlPointsOnly whether to restrict projection to selected control
     *     points when present
     */
    public EditorEditMultiKeyForArtPathRequest {
        opacity = Objects.requireNonNull(opacity, "opacity");
        drawOrder = Objects.requireNonNull(drawOrder, "drawOrder");
        if (opacity.isPresent() || drawOrder.isPresent()) {
            throw new IllegalArgumentException(
                    "EDIT_MULTIKEY_FOR_ARTPATH performs ArtPath deformation projection and does not support opacity"
                            + " or drawOrder edits; use EDIT_MULTIKEY instead");
        }
        normalParameterKeys = EditorEditMultiKeyRequest.validateSelections("normalParameterKeys", normalParameterKeys);
        blendShapeParameterKeys =
                EditorEditMultiKeyRequest.validateSelections("blendShapeParameterKeys", blendShapeParameterKeys);
        if (normalParameterKeys.isEmpty() && blendShapeParameterKeys.isEmpty()) {
            throw new IllegalArgumentException(
                    "at least one of normalParameterKeys or blendShapeParameterKeys must be non-empty");
        }
    }

    /**
     * Creates an ArtPath multi-key projection request with native defaults
     * ({@code addMissingKeys = true}, {@code projectSelectedControlPointsOnly = true}).
     *
     * @param normalParameterKeys normal-parameter key selections
     * @param blendShapeParameterKeys blendshape-parameter key selections
     */
    public EditorEditMultiKeyForArtPathRequest(
            final List<ParameterKeySelection> normalParameterKeys,
            final List<ParameterKeySelection> blendShapeParameterKeys) {
        this(Optional.empty(), Optional.empty(), normalParameterKeys, blendShapeParameterKeys, true, true);
    }

    /**
     * Creates an ArtPath multi-key projection request with explicit projection options.
     *
     * @param normalParameterKeys normal-parameter key selections
     * @param blendShapeParameterKeys blendshape-parameter key selections
     * @param addMissingKeys whether to create missing parameter keys on target ArtPaths
     * @param projectSelectedControlPointsOnly whether to restrict projection to selected control
     *     points when a point selection exists
     */
    public EditorEditMultiKeyForArtPathRequest(
            final List<ParameterKeySelection> normalParameterKeys,
            final List<ParameterKeySelection> blendShapeParameterKeys,
            final boolean addMissingKeys,
            final boolean projectSelectedControlPointsOnly) {
        this(
                Optional.empty(),
                Optional.empty(),
                normalParameterKeys,
                blendShapeParameterKeys,
                addMissingKeys,
                projectSelectedControlPointsOnly);
    }

    /**
     * Legacy constructor retained only for binary compatibility; always rejects non-empty opacity
     * or draw order because {@code EDIT_MULTIKEY_FOR_ARTPATH} projects ArtPath deformations rather
     * than editing opacity or draw order.
     *
     * @param opacity deprecated opacity argument (must not be used)
     * @param drawOrder deprecated draw-order argument (must not be used)
     * @deprecated Use {@link #EditorEditMultiKeyForArtPathRequest(List, List)} for ArtPath
     *     projection or {@link EditorEditMultiKeyRequest} for opacity/draw-order edits.
     */
    @Deprecated(since = "0.70.20")
    public EditorEditMultiKeyForArtPathRequest(final Optional<Float> opacity, final Optional<Integer> drawOrder) {
        this(opacity, drawOrder, List.of(), List.of(), true, true);
    }

    /**
     * @return the parameterized command this request drives: ArtPath multi-key deformation
     *     projection
     */
    @Override
    public EditorParameterizedCommand command() {
        return EditorParameterizedCommand.EDIT_MULTIKEY_FOR_ARTPATH;
    }
}
