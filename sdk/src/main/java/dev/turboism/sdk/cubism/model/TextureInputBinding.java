package dev.turboism.sdk.cubism.model;

import dev.turboism.sdk.CubismEditor;
import dev.turboism.sdk.cubism.id.ModelImageId;
import dev.turboism.sdk.cubism.id.TextureAtlasId;
import java.util.Objects;
import java.util.Optional;

/**
 * One ordered ArtMesh texture input, retaining model-image, atlas, and unknown kinds.
 *
 * @param kind the kind
 * @param modelImageId the model image ID
 * @param textureAtlasId the texture atlas ID
 * @param resolutionState the resolution state
 */
@CubismEditor
public record TextureInputBinding(
        Kind kind,
        Optional<ModelImageId> modelImageId,
        Optional<TextureAtlasId> textureAtlasId,
        ResolutionState resolutionState) {
    /**
     * Creates a new {@code TextureInputBinding} instance.
     *
     * @param kind the kind
     * @param modelImageId the model image ID
     * @param textureAtlasId the texture atlas ID
     * @param resolutionState the resolution state
     */
    public TextureInputBinding {
        kind = Objects.requireNonNull(kind, "kind");
        modelImageId = Objects.requireNonNull(modelImageId, "modelImageId");
        textureAtlasId = Objects.requireNonNull(textureAtlasId, "textureAtlasId");
        resolutionState = Objects.requireNonNull(resolutionState, "resolutionState");
        if (kind == Kind.MODEL_IMAGE && textureAtlasId.isPresent()) {
            throw new IllegalArgumentException("model-image input cannot carry a texture-atlas id");
        }
        if (kind == Kind.ATLAS && modelImageId.isPresent()) {
            throw new IllegalArgumentException("atlas input cannot carry a model-image id");
        }
        if (kind == Kind.UNKNOWN && (modelImageId.isPresent() || textureAtlasId.isPresent())) {
            throw new IllegalArgumentException("unknown input cannot carry a typed id");
        }
        if (resolutionState == ResolutionState.RESOLVED
                && ((kind == Kind.MODEL_IMAGE && modelImageId.isEmpty())
                        || (kind == Kind.ATLAS && textureAtlasId.isEmpty())
                        || kind == Kind.UNKNOWN)) {
            throw new IllegalArgumentException("resolved input must carry a known typed id");
        }
    }

    /**
     * Creates a resolved model-image input; the ID must be non-null.
     *
     * @param id the ID
     * @return the model image
     */
    public static TextureInputBinding modelImage(final ModelImageId id) {
        return modelImage(id, ResolutionState.RESOLVED);
    }

    /**
     * Creates a model-image input; a null ID is allowed only when unresolved.
     *
     * @param id the ID
     * @param resolutionState the resolution state
     * @return the model image
     */
    public static TextureInputBinding modelImage(final ModelImageId id, final ResolutionState resolutionState) {
        return new TextureInputBinding(Kind.MODEL_IMAGE, Optional.ofNullable(id), Optional.empty(), resolutionState);
    }

    /**
     * Creates a resolved atlas input; the ID must be non-null.
     *
     * @param id the ID
     * @return the atlas
     */
    public static TextureInputBinding atlas(final TextureAtlasId id) {
        return atlas(id, ResolutionState.RESOLVED);
    }

    /**
     * Creates an atlas input; a null ID is allowed only when unresolved.
     *
     * @param id the ID
     * @param resolutionState the resolution state
     * @return the atlas
     */
    public static TextureInputBinding atlas(final TextureAtlasId id, final ResolutionState resolutionState) {
        return new TextureInputBinding(Kind.ATLAS, Optional.empty(), Optional.ofNullable(id), resolutionState);
    }

    /**
     * Represents an input whose kind and identity could not be determined.
     *
     * @return the unknown
     */
    public static TextureInputBinding unknown() {
        return new TextureInputBinding(Kind.UNKNOWN, Optional.empty(), Optional.empty(), ResolutionState.UNKNOWN);
    }

    /**
     * Represents an input whose details are unavailable from the adapter.
     *
     * @return the unavailable
     */
    public static TextureInputBinding unavailable() {
        return new TextureInputBinding(Kind.UNKNOWN, Optional.empty(), Optional.empty(), ResolutionState.UNAVAILABLE);
    }

    /**
     * Returns whether this input carries a resolved, typed resource identity.
     *
     * @return {@code true} if is resolved, otherwise {@code false}
     */
    public boolean isResolved() {
        return resolutionState == ResolutionState.RESOLVED;
    }

    /** Native texture input category; unknown values carry no typed identity. */
    public enum Kind {
        /** Model image option. */
        MODEL_IMAGE,
        /** Atlas option. */
        ATLAS,
        /** Unknown option. */
        UNKNOWN
    }

    /** Whether this input resolved to a known resource in the observation. */
    public enum ResolutionState {
        /** Resolved option. */
        RESOLVED,
        /** Unknown option. */
        UNKNOWN,
        /** Unavailable option. */
        UNAVAILABLE
    }
}
