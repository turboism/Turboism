package dev.turboism.sdk.cubism.edit;

import dev.turboism.sdk.CubismEditor;

/**
 * The six object types the editor's parts palette can report, matching the official
 * {@code ModelObjectType} enumeration.
 *
 * <p>Wider than {@link dev.turboism.sdk.cubism.model.ModelObjectKind}: structure queries can
 * report {@link #ART_PATH} and {@link #GLUE} entries even though some operations do not accept
 * them as targets.
 */
@CubismEditor(from = "5.0.00", to = "5.3.99")
public enum EditObjectKind {
    /** Part option. */
    PART,
    /** Art mesh option. */
    ART_MESH,
    /** Warp deformer option. */
    WARP_DEFORMER,
    /** Rotation deformer option. */
    ROTATION_DEFORMER,
    /** Art path option. */
    ART_PATH,
    /** Glue option. */
    GLUE
}
