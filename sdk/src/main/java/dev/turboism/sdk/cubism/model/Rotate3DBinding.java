package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ParameterId;
import java.util.Optional;

/**
 * One evaluated {@code CRotate3DExtension} binding attached to a model object.
 */
@CubismEditor(from = "5.1.00")
public interface Rotate3DBinding {

    /**
     * Returns the target object ID (deformer, ArtMesh, or ArtPath).
     *
     * @return the targetId value
     */
    String targetId();

    /**
     * Returns the kind of target object carrying this binding.
     *
     * @return the targetKind value
     */
    Rotate3DTargetKind targetKind();

    /**
     * Returns the parameter linked to the X axis, when bound.
     *
     * @return the xParameterId value
     */
    Optional<ParameterId> xParameterId();

    /**
     * Returns the parameter linked to the Y axis, when bound.
     *
     * @return the yParameterId value
     */
    Optional<ParameterId> yParameterId();

    /**
     * Returns the 3D rotation configuration stored on this binding.
     *
     * @return the config value
     */
    Rotate3DConfig config();
}
