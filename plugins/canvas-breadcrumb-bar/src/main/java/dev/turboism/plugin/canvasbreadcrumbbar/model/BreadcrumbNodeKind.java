package dev.turboism.plugin.canvasbreadcrumbbar.model;

import dev.turboism.sdk.cubism.model.ModelObjectKind;
import dev.turboism.sdk.cubism.model.ModelObjectReference;
import dev.turboism.sdk.ui.resource.CubismIcon;
import dev.turboism.sdk.ui.resource.UiIconRef;
import java.util.Objects;
import java.util.Optional;

/** Classification of nodes rendered in the canvas deformer hierarchy breadcrumb bar. */
public enum BreadcrumbNodeKind {
    /** Rotation deformer node. */
    ROTATION_DEFORMER(ModelObjectKind.ROTATION_DEFORMER, CubismIcon.ROTATION_DEFORMER, 0),
    /** Warp deformer node. */
    WARP_DEFORMER(ModelObjectKind.WARP_DEFORMER, CubismIcon.WARP_DEFORMER, 0),
    /** ArtMesh drawable node. */
    ART_MESH(ModelObjectKind.ART_MESH, CubismIcon.ART_MESH, 1);

    private static final char TOKEN_SEPARATOR = ':';

    private final ModelObjectKind modelObjectKind;
    private final UiIconRef iconRef;
    private final int sortGroup;

    BreadcrumbNodeKind(final ModelObjectKind modelObjectKind, final CubismIcon icon, final int sortGroup) {
        this.modelObjectKind = Objects.requireNonNull(modelObjectKind, "modelObjectKind");
        this.iconRef = new UiIconRef(Objects.requireNonNull(icon, "icon"));
        this.sortGroup = sortGroup;
    }

    /**
     * Returns the corresponding SDK {@link ModelObjectKind}.
     *
     * @return the model object kind
     */
    public ModelObjectKind modelObjectKind() {
        return modelObjectKind;
    }

    /**
     * Returns the declarative native Cubism icon reference for this node kind.
     *
     * @return the native icon reference
     */
    public UiIconRef iconRef() {
        return iconRef;
    }

    /**
     * Returns the sort group ensuring deformers appear before ArtMeshes in child menus.
     *
     * @return {@code 0} for deformers, {@code 1} for ArtMeshes
     */
    public int sortGroup() {
        return sortGroup;
    }

    /**
     * Encodes this kind and an object identifier into an action payload token.
     *
     * @param objectId the model object identifier
     * @return encoded token
     */
    public String encodeToken(final String objectId) {
        Objects.requireNonNull(objectId, "objectId");
        return name() + TOKEN_SEPARATOR + objectId;
    }

    /**
     * Decodes an action payload token back into a {@link ModelObjectReference}.
     *
     * @param token encoded token string
     * @return decoded reference, or empty when malformed
     */
    public static Optional<ModelObjectReference> decodeToken(final String token) {
        if (token == null || token.isBlank()) {
            return Optional.empty();
        }
        final int sep = token.indexOf(TOKEN_SEPARATOR);
        if (sep <= 0 || sep >= token.length() - 1) {
            return Optional.empty();
        }
        final String kindName = token.substring(0, sep);
        final String id = token.substring(sep + 1).strip();
        if (id.isEmpty()) {
            return Optional.empty();
        }
        for (final BreadcrumbNodeKind candidate : values()) {
            if (candidate.name().equals(kindName)) {
                return Optional.of(new ModelObjectReference(candidate.modelObjectKind, id));
            }
        }
        return Optional.empty();
    }
}
