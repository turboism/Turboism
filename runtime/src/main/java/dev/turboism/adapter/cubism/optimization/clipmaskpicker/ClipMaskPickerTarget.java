package dev.turboism.adapter.cubism.optimization.clipmaskpicker;

import dev.turboism.adapter.cubism.optimization.OptimizationRenderHostNames;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Defines reviewed host classes, fields, and method descriptors for Clipping Mask object-picker
 * tree popup acceleration.
 *
 * @param digest the digest
 * @param version the version
 * @param popupOwner the popup owner
 * @param rendererOwner the renderer owner
 * @param openedOwner the opened owner
 * @param treeNodeChildrenMethod the tree node children method
 */
public record ClipMaskPickerTarget(
        HostArtifactDigest digest,
        String version,
        String popupOwner,
        String rendererOwner,
        String openedOwner,
        String treeNodeChildrenMethod) {

    private static final String TABLE = "clip-mask-picker";
    private static final String POPUP_OWNER_VALUE = "popupOwner";
    private static final String RENDERER_OWNER_VALUE = "rendererOwner";
    private static final String OPENED_OWNER_VALUE = "openedOwner";
    private static final String TREE_NODE_CHILDREN_METHOD_VALUE = "treeNodeChildrenMethod";

    /** Explicit system-property switch overriding the derived preference. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.clipMaskPicker";

    /** Reviewed versions scoped by the target-class table. */
    public static final Set<String> SUPPORTED_VERSIONS =
            TargetClassTable.load(TABLE).keySet();

    /** Popup constructor descriptor prefix (owner window parameter type varies across releases). */
    public static final String POPUP_CTOR_DESCRIPTOR_PREFIX = "(Lcom/live2d/cubism/doc/model/CModelSource;";

    /** Popup field holding the tree widget. */
    public static final String POPUP_TREE_FIELD = OptimizationRenderHostNames.POPUP_TREE_FIELD;

    /** Field descriptor for {@link #POPUP_TREE_FIELD}. */
    public static final String CTREE_DESCRIPTOR = "Lcom/live2d/ui/tree/CTree;";

    /** Cubism tree widget owner. */
    public static final String CTREE_OWNER = "com/live2d/ui/tree/CTree";

    /** Swing tree accessor on {@code CTree}. */
    public static final String CTREE_GET_JTREE_METHOD = "getJTree";

    /** Descriptor of {@code CTree.getJTree()}. */
    public static final String CTREE_GET_JTREE_DESCRIPTOR = "()Ljavax/swing/JTree;";

    /** Expansion mutator on {@code CTree}. */
    public static final String CTREE_SET_EXPANDED_METHOD = "setExpanded";

    /** Descriptor of {@code CTree.setExpanded(a, boolean)}. */
    public static final String CTREE_SET_EXPANDED_DESCRIPTOR =
            OptimizationRenderHostNames.CTREE_SET_EXPANDED_DESCRIPTOR;

    /** Cubism tree node wrapper owner. */
    public static final String TREE_NODE_OWNER = OptimizationRenderHostNames.TREE_NODE_OWNER;

    /** List getter descriptor. */
    public static final String LIST_GETTER_DESCRIPTOR = "()Ljava/util/List;";

    /** Cell renderer method name. */
    public static final String RENDERER_METHOD = "getTreeCellRendererComponent";

    /** Cell renderer method descriptor. */
    public static final String RENDERER_DESCRIPTOR = "(Ljavax/swing/JTree;Ljava/lang/Object;ZZZIZ)Ljava/awt/Component;";

    /** Parameter-controllable source owner. */
    public static final String CONTROLLABLE_SOURCE_OWNER = "com/live2d/cubism/doc/model/ACParameterControllableSource";

    /** ArtMesh source owner. */
    public static final String ART_MESH_SOURCE_OWNER = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource";

    /** Cached 16px icon field on {@code CArtMeshSource}. */
    public static final String ART_MESH_ICON16_FIELD = "icon16";

    /** Field descriptor for {@link #ART_MESH_ICON16_FIELD}. */
    public static final String CIMAGE_ICON_DESCRIPTOR = "Lcom/live2d/type/CImageIcon;";

    /** Icon getter method name on {@code ACParameterControllableSource}. */
    public static final String GET_ICON16_METHOD = "getIcon16";

    /** Descriptor of {@code ACParameterControllableSource.getIcon16()}. */
    public static final String GET_ICON16_DESCRIPTOR = "()Lcom/live2d/type/CIcon;";

    /** Icon setter method name on {@code CArtMeshSource}. */
    public static final String SET_ICON16_METHOD = "setIcon16";

    /** Descriptor of {@code CArtMeshSource.setIcon16(CImageIcon)}. */
    public static final String SET_ICON16_DESCRIPTOR = "(Lcom/live2d/type/CImageIcon;)V";

    /** Texture accessor on {@code CArtMeshSource}. */
    public static final String GET_TEXTURE_METHOD = "getTexture";

    /** Descriptor of {@code CArtMeshSource.getTexture()}. */
    public static final String GET_TEXTURE_DESCRIPTOR = "()Lcom/live2d/graphics3d/texture/GTexture;";

    /** 2D texture owner. */
    public static final String GTEXTURE2D_OWNER = "com/live2d/graphics3d/texture/GTexture2D";

    /** Source image resource accessor on {@code GTexture2D}. */
    public static final String GET_SRC_IMAGE_RESOURCE_METHOD = "getSrcImageResource";

    /** Descriptor of {@code GTexture2D.getSrcImageResource()}. */
    public static final String GET_SRC_IMAGE_RESOURCE_DESCRIPTOR = "()Lcom/live2d/graphics/CImageResource;";

    /** Image resource owner. */
    public static final String IMAGE_RESOURCE_OWNER = "com/live2d/graphics/CImageResource";

    /** Image getter on {@code CImageResource}. */
    public static final String GET_IMAGE_METHOD = "getImage";

    /** Descriptor of {@code CImageResource.getImage()}. */
    public static final String GET_IMAGE_DESCRIPTOR = "()Lcom/live2d/graphics/CWritableImage;";

    /** Writable image owner. */
    public static final String WRITABLE_IMAGE_OWNER = "com/live2d/graphics/CWritableImage";

    /** Swing image getter on {@code CWritableImage}. */
    public static final String GET_JIMAGE_METHOD = "getJImage";

    /** Descriptor of {@code CWritableImage.getJImage()}. */
    public static final String GET_JIMAGE_DESCRIPTOR = "()Ljava/awt/Image;";

    /** Native ArtMesh thumbnail helper owner. */
    public static final String THUMBNAIL_HELPER_OWNER = OptimizationRenderHostNames.THUMBNAIL_HELPER_OWNER;

    /** Singleton field name on the thumbnail helper. */
    public static final String THUMBNAIL_HELPER_INSTANCE_FIELD =
            OptimizationRenderHostNames.THUMBNAIL_HELPER_INSTANCE_FIELD;

    /** Thumbnail generation method name on the thumbnail helper. */
    public static final String THUMBNAIL_HELPER_METHOD = OptimizationRenderHostNames.THUMBNAIL_HELPER_METHOD;

    /** Descriptor of the native thumbnail generation method. */
    public static final String THUMBNAIL_HELPER_DESCRIPTOR =
            "(Lcom/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource;I)Lcom/live2d/graphics/CWritableImage;";

    /** Base icon wrapper owner. */
    public static final String CICON_OWNER = "com/live2d/type/CIcon";

    /** Base icon constructor descriptor. */
    public static final String CICON_CTOR_DESCRIPTOR = "(Ljavax/swing/Icon;)V";

    /** Image icon wrapper owner. */
    public static final String CIMAGE_ICON_OWNER = "com/live2d/type/CImageIcon";

    /** Image icon constructor descriptor. */
    public static final String CIMAGE_ICON_CTOR_DESCRIPTOR = "(Lcom/live2d/graphics/CWritableImage;)V";

    /** Filled background icon getter on {@code CImageIcon}. */
    public static final String GET_JFILLED_BG_ICON_METHOD = "getJFilledBGIcon";

    /** Descriptor of {@code CImageIcon.getJFilledBGIcon()}. */
    public static final String GET_JFILLED_BG_ICON_DESCRIPTOR =
            OptimizationRenderHostNames.GET_JFILLED_BG_ICON_DESCRIPTOR;

    /** Total expected weave sites across all three rewritten classes. */
    public static final int EXPECTED_SITES = 4;

    /**
     * Creates a new {@code ClipMaskPickerTarget} instance.
     *
     * @param digest the digest
     * @param version the version
     * @param popupOwner the popup owner
     * @param rendererOwner the renderer owner
     * @param openedOwner the opened owner
     * @param treeNodeChildrenMethod the tree node children method
     */
    public ClipMaskPickerTarget {
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(popupOwner, "popupOwner");
        Objects.requireNonNull(rendererOwner, "rendererOwner");
        Objects.requireNonNull(openedOwner, "openedOwner");
        Objects.requireNonNull(treeNodeChildrenMethod, "treeNodeChildrenMethod");
    }

    /**
     * Resolves the reviewed target for an admitted host artifact digest.
     *
     * @param digest the digest
     * @return the resulting optional
     */
    public static Optional<ClipMaskPickerTarget> of(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        return ReviewedHostArtifacts.cubismVersionOf(digest)
                .filter(SUPPORTED_VERSIONS::contains)
                .map(version -> targetForVersion(digest, version));
    }

    /**
     * Resolves the reviewed contract for an exact Cubism version string.
     *
     * @param cubismVersion the cubism version
     * @return the for reviewed version
     */
    public static Optional<ClipMaskPickerTarget> forReviewedVersion(final String cubismVersion) {
        return ReviewedHostArtifacts.forReviewedVersion(cubismVersion, ClipMaskPickerTarget::of);
    }

    /**
     * Returns every reviewed target in oldest-first version order.
     *
     * @return the all
     */
    public static List<ClipMaskPickerTarget> all() {
        return ReviewedHostArtifacts.allReviewed(ClipMaskPickerTarget::of);
    }

    private static ClipMaskPickerTarget targetForVersion(final HostArtifactDigest digest, final String version) {
        return new ClipMaskPickerTarget(
                digest,
                version,
                TargetClassTable.value(TABLE, version, POPUP_OWNER_VALUE),
                TargetClassTable.value(TABLE, version, RENDERER_OWNER_VALUE),
                TargetClassTable.value(TABLE, version, OPENED_OWNER_VALUE),
                TargetClassTable.value(TABLE, version, TREE_NODE_CHILDREN_METHOD_VALUE));
    }

    /**
     * Returns all class owners rewritten by {@link ClipMaskPickerTransformer} in stable order.
     *
     * @return the rewritten owners
     */
    public List<String> rewrittenOwners() {
        return TargetClassTable.classes(TABLE, version);
    }

    /**
     * Returns all host methods verified before arming the weave.
     *
     * @return the method dependencies
     */
    public List<MethodDep> methodDependencies() {
        return List.of(
                new MethodDep(CTREE_OWNER, CTREE_GET_JTREE_METHOD, CTREE_GET_JTREE_DESCRIPTOR),
                new MethodDep(CTREE_OWNER, CTREE_SET_EXPANDED_METHOD, CTREE_SET_EXPANDED_DESCRIPTOR),
                new MethodDep(TREE_NODE_OWNER, treeNodeChildrenMethod, LIST_GETTER_DESCRIPTOR),
                new MethodDep(rendererOwner, RENDERER_METHOD, RENDERER_DESCRIPTOR),
                new MethodDep(CONTROLLABLE_SOURCE_OWNER, GET_ICON16_METHOD, GET_ICON16_DESCRIPTOR),
                new MethodDep(ART_MESH_SOURCE_OWNER, SET_ICON16_METHOD, SET_ICON16_DESCRIPTOR),
                new MethodDep(ART_MESH_SOURCE_OWNER, GET_TEXTURE_METHOD, GET_TEXTURE_DESCRIPTOR),
                new MethodDep(GTEXTURE2D_OWNER, GET_SRC_IMAGE_RESOURCE_METHOD, GET_SRC_IMAGE_RESOURCE_DESCRIPTOR),
                new MethodDep(IMAGE_RESOURCE_OWNER, GET_IMAGE_METHOD, GET_IMAGE_DESCRIPTOR),
                new MethodDep(WRITABLE_IMAGE_OWNER, GET_JIMAGE_METHOD, GET_JIMAGE_DESCRIPTOR),
                new MethodDep(THUMBNAIL_HELPER_OWNER, THUMBNAIL_HELPER_METHOD, THUMBNAIL_HELPER_DESCRIPTOR),
                new MethodDep(CIMAGE_ICON_OWNER, GET_JFILLED_BG_ICON_METHOD, GET_JFILLED_BG_ICON_DESCRIPTOR));
    }

    /**
     * Returns all host fields verified before arming the weave.
     *
     * @return the field dependencies
     */
    public List<FieldDep> fieldDependencies() {
        return List.of(
                new FieldDep(popupOwner, POPUP_TREE_FIELD, CTREE_DESCRIPTOR),
                new FieldDep(ART_MESH_SOURCE_OWNER, ART_MESH_ICON16_FIELD, CIMAGE_ICON_DESCRIPTOR),
                new FieldDep(
                        THUMBNAIL_HELPER_OWNER, THUMBNAIL_HELPER_INSTANCE_FIELD, "L" + THUMBNAIL_HELPER_OWNER + ";"));
    }

    /**
     * Identifies one reviewed host method verified before arming the weave.
     *
     * @param owner the owner
     * @param name the name
     * @param descriptor the descriptor
     */
    public record MethodDep(String owner, String name, String descriptor) {
        /**
         * Creates a new {@code MethodDep} instance.
         *
         * @param owner the owner
         * @param name the name
         * @param descriptor the descriptor
         */
        public MethodDep {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(descriptor, "descriptor");
        }
    }

    /**
     * Identifies one reviewed host field verified before arming the weave.
     *
     * @param owner the owner
     * @param name the name
     * @param descriptor the descriptor
     */
    public record FieldDep(String owner, String name, String descriptor) {
        /**
         * Creates a new {@code FieldDep} instance.
         *
         * @param owner the owner
         * @param name the name
         * @param descriptor the descriptor
         */
        public FieldDep {
            Objects.requireNonNull(owner, "owner");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(descriptor, "descriptor");
        }
    }
}
