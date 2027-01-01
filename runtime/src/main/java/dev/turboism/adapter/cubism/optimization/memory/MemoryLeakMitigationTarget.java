package dev.turboism.adapter.cubism.optimization.memory;

import dev.turboism.adapter.cubism.optimization.OptimizationCommonHostNames;
import dev.turboism.adapter.cubism.optimization.OptimizationPersistenceHostNames;
import dev.turboism.adapter.cubism.weaving.TargetClassTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Defines reviewed host classes, members, and per-version obfuscation mappings for Cubism memory
 * and OpenGL resource leak mitigations.
 *
 * <p>Every obfuscated owner and member name comes from the reviewed
 * {@code target-classes/memory-leak-mitigation.json} table, so this record never restates a
 * version range: adding a reviewed release means adding its table values, not editing Java.</p>
 *
 * @param digest the digest
 * @param version the version
 * @param keyRegistryOwner the key registry owner
 * @param renderingCacheOwner the rendering cache owner
 * @param partsCloseMethod the parts close method
 * @param deformerPanelOwner the deformer panel owner
 * @param deformerCloseMethod the deformer close method
 * @param deformerInitFlagField the deformer init flag field
 * @param staticHolders the static holders
 * @param targetClasses the target classes
 */
public record MemoryLeakMitigationTarget(
        HostArtifactDigest digest,
        String version,
        String keyRegistryOwner,
        String renderingCacheOwner,
        String partsCloseMethod,
        String deformerPanelOwner,
        String deformerCloseMethod,
        String deformerInitFlagField,
        List<StaticHolderSpec> staticHolders,
        List<String> targetClasses) {

    /** Explicit system-property switch overriding the derived preference. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.memoryLeakMitigation";

    /** Target class table resource base name. */
    public static final String TARGET_TABLE_NAME = "memory-leak-mitigation";

    /** Every reviewed Cubism version carries this mitigation contract. */
    public static final Set<String> SUPPORTED_VERSIONS = ReviewedHostArtifacts.reviewedCubismVersions();

    // ---- Table value ids; the reviewed obfuscated names live in the table, not here ----
    private static final String KEY_REGISTRY_OWNER = "keyRegistryOwner";
    private static final String RENDERING_CACHE_OWNER = "renderingCacheOwner";
    private static final String PARTS_CLOSE_METHOD = "partsCloseMethod";
    private static final String DEFORMER_PANEL_OWNER = "deformerPanelOwner";
    private static final String DEFORMER_CLOSE_METHOD = "deformerCloseMethod";
    private static final String DEFORMER_INIT_FLAG_FIELD = "deformerInitFlagField";
    private static final String PARTS_TRAVERSAL_OWNER = "partsTraversalOwner";
    private static final String PARTS_NODE_OWNER = "partsNodeOwner";
    private static final String PARAMETER_REFRESH_OWNER = "parameterRefreshOwner";
    private static final String ART_MESH_ALPHA_COMP_METHOD = "artMeshAlphaCompMethod";

    /** Value-id prefix of one static holder spec: {@code owner#field#expectedTypeOwner}. */
    private static final String STATIC_HOLDER_PREFIX = "staticHolder.";

    /** Separator inside one static holder spec. */
    private static final String HOLDER_SEPARATOR = "#";

    private static final Map<String, List<String>> REVIEWED_CLASSES = TargetClassTable.load(TARGET_TABLE_NAME);
    private static final Map<HostArtifactDigest, MemoryLeakMitigationTarget> BY_DIGEST = buildByDigest();
    private static final List<MemoryLeakMitigationTarget> ALL = List.copyOf(BY_DIGEST.values());

    // ---- Key listener registry members ----
    /** Key registry map field. */
    public static final String KEY_REGISTRY_MAP_FIELD = OptimizationPersistenceHostNames.KEY_REGISTRY_MAP_FIELD;
    /** Key registry map descriptor. */
    public static final String KEY_REGISTRY_MAP_DESCRIPTOR = "Ljava/util/HashMap;";

    // ---- Rendering FBO cache members ----
    /** Rendering cache lock field. */
    public static final String RENDERING_CACHE_LOCK_FIELD = OptimizationPersistenceHostNames.RENDERING_CACHE_LOCK_FIELD;
    /** Rendering cache map field. */
    public static final String RENDERING_CACHE_MAP_FIELD = OptimizationPersistenceHostNames.RENDERING_CACHE_MAP_FIELD;

    // ---- Priority 1: Parts palette & tree table ----
    /** Parts panel owner. */
    public static final String PARTS_PANEL_OWNER = OptimizationPersistenceHostNames.PARTS_PANEL_OWNER;
    /** Parts rebuild method. */
    public static final String PARTS_REBUILD_METHOD = OptimizationPersistenceHostNames.PARTS_REBUILD_METHOD;
    /** Parts update method. */
    public static final String PARTS_UPDATE_METHOD = OptimizationPersistenceHostNames.PARTS_UPDATE_METHOD;
    /** Parts set tree method. */
    public static final String PARTS_SET_TREE_METHOD = OptimizationPersistenceHostNames.PARTS_SET_TREE_METHOD;
    /** Parts set tree descriptor. */
    public static final String PARTS_SET_TREE_DESCRIPTOR = "(Lcom/live2d/ui/treeTable/CTreeTable;)V";
    /** Parts boolean pair descriptor. */
    public static final String PARTS_BOOLEAN_PAIR_DESCRIPTOR = "(ZZ)V";
    /** Tree table owner. */
    public static final String TREE_TABLE_OWNER = "com/live2d/ui/treeTable/CTreeTable";
    /** Tree table field. */
    public static final String TREE_TABLE_FIELD = OptimizationPersistenceHostNames.TREE_TABLE_FIELD;
    /** Ui event handler owner. */
    public static final String UI_EVENT_HANDLER_OWNER = OptimizationPersistenceHostNames.UI_EVENT_HANDLER_OWNER;
    /** C widget owner. */
    public static final String C_WIDGET_OWNER = "com/live2d/ui/CWidget";
    /** Cvbox owner. */
    public static final String CVBOX_OWNER = "com/live2d/ui/container/CVBox";
    /** Remove all method. */
    public static final String REMOVE_ALL_METHOD = "removeAll";

    // ---- Deformer palette & tree table ----
    /** Deformer handler owner. */
    public static final String DEFORMER_HANDLER_OWNER = OptimizationPersistenceHostNames.DEFORMER_HANDLER_OWNER;
    /** Deformer update method. */
    public static final String DEFORMER_UPDATE_METHOD = OptimizationPersistenceHostNames.DEFORMER_UPDATE_METHOD;
    /** Deformer update descriptor. */
    public static final String DEFORMER_UPDATE_DESCRIPTOR = "(Z)V";

    // ---- Priority 2: GL VBO, entity, texture & offscreen context lifecycle ----
    /** Gl buffer base owner. */
    public static final String GL_BUFFER_BASE_OWNER = OptimizationPersistenceHostNames.GL_BUFFER_BASE_OWNER;
    /** Gl buffer float owner. */
    public static final String GL_BUFFER_FLOAT_OWNER = OptimizationPersistenceHostNames.GL_BUFFER_FLOAT_OWNER;
    /** Gl buffer int owner. */
    public static final String GL_BUFFER_INT_OWNER = OptimizationPersistenceHostNames.GL_BUFFER_INT_OWNER;
    /** Gl buffer upload method. */
    public static final String GL_BUFFER_UPLOAD_METHOD = OptimizationPersistenceHostNames.GL_BUFFER_UPLOAD_METHOD;
    /** Gl buffer upload descriptor. */
    public static final String GL_BUFFER_UPLOAD_DESCRIPTOR = "(Lcom/jogamp/opengl/GL2ES2;I)V";
    /** Gl2es2 owner. */
    public static final String GL2ES2_OWNER = "com/jogamp/opengl/GL2ES2";
    /** Gl delete buffers method. */
    public static final String GL_DELETE_BUFFERS_METHOD = "glDeleteBuffers";
    /** Gl gen buffers method. */
    public static final String GL_GEN_BUFFERS_METHOD = "glGenBuffers";
    /** Gl buffers descriptor. */
    public static final String GL_BUFFERS_DESCRIPTOR = "(ILjava/nio/IntBuffer;)V";

    /** G entity owner. */
    public static final String G_ENTITY_OWNER = "com/live2d/graphics3d/entity/GEntity";
    /** Entities owner. */
    public static final String ENTITIES_OWNER = "com/live2d/graphics3d/entity/Entities";
    /** Editable mesh sel owner. */
    public static final String EDITABLE_MESH_SEL_OWNER =
            "com/live2d/cubism/view/context/drawImpl/EditableMeshSelectionEntity";
    /** Mesh editor vc owner. */
    public static final String MESH_EDITOR_VC_OWNER = "com/live2d/cubism/view/context/CEViewContext_MeshEditor";
    /** Mesh editor em owner. */
    public static final String MESH_EDITOR_EM_OWNER = "com/live2d/cubism/doc/modeling/CModelingEditMode_MeshEditor";
    /** G mesh renderer owner. */
    public static final String G_MESH_RENDERER_OWNER = "com/live2d/graphics3d/component/GMeshRenderer";
    /** G line renderer owner. */
    public static final String G_LINE_RENDERER_OWNER = "com/live2d/graphics3d/component/GLineRenderer";
    /** G point renderer owner. */
    public static final String G_POINT_RENDERER_OWNER = "com/live2d/graphics3d/component/GPointRenderer";
    /** G group renderer owner. */
    public static final String G_GROUP_RENDERER_OWNER = "com/live2d/graphics3d/component/GGroupRenderer";
    /** G simple lines entity owner. */
    public static final String G_SIMPLE_LINES_ENTITY_OWNER = "com/live2d/graphics3d/geometry/GSimpleLinesEntity";

    /** G texture owner. */
    public static final String G_TEXTURE_OWNER = "com/live2d/graphics3d/texture/GTexture";
    /** G texture 2d owner. */
    public static final String G_TEXTURE_2D_OWNER = "com/live2d/graphics3d/texture/GTexture2D";
    /** Texture setup exe method. */
    public static final String TEXTURE_SETUP_EXE_METHOD = "setup_exe";
    /** Texture setup exe descriptor. */
    public static final String TEXTURE_SETUP_EXE_DESCRIPTOR =
            OptimizationPersistenceHostNames.TEXTURE_SETUP_EXE_DESCRIPTOR;
    /** Texture release gl method. */
    public static final String TEXTURE_RELEASE_GL_METHOD = "releaseGLResource_for41";
    /** Texture release gl descriptor. */
    public static final String TEXTURE_RELEASE_GL_DESCRIPTOR =
            OptimizationPersistenceHostNames.TEXTURE_RELEASE_GL_DESCRIPTOR;

    /** Gl wrapper owner. */
    public static final String GL_WRAPPER_OWNER = OptimizationPersistenceHostNames.GL_WRAPPER_OWNER;
    /** Gl wrapper listener owner. */
    public static final String GL_WRAPPER_LISTENER_OWNER = OptimizationPersistenceHostNames.GL_WRAPPER_LISTENER_OWNER;
    /** Gl jpanel wrapper listener owner. */
    public static final String GL_JPANEL_WRAPPER_LISTENER_OWNER =
            OptimizationPersistenceHostNames.GL_JPANEL_WRAPPER_LISTENER_OWNER;
    /** Gl wrapper destroy method. */
    public static final String GL_WRAPPER_DESTROY_METHOD = OptimizationPersistenceHostNames.GL_WRAPPER_DESTROY_METHOD;

    // ---- Parts draw-order traversal members ----
    /** Parts traversal method. */
    public static final String PARTS_TRAVERSAL_METHOD = OptimizationPersistenceHostNames.PARTS_TRAVERSAL_METHOD;
    /** Gl event dispose method. */
    public static final String GL_EVENT_DISPOSE_METHOD = "dispose";
    /** Gl event dispose descriptor. */
    public static final String GL_EVENT_DISPOSE_DESCRIPTOR = "(Lcom/jogamp/opengl/GLAutoDrawable;)V";
    /** Entity dispose method. */
    public static final String ENTITY_DISPOSE_METHOD = "dispose";
    /** Selection reset method. */
    public static final String SELECTION_RESET_METHOD = "reset";
    /** Mesh editor deactivate method. */
    public static final String MESH_EDITOR_DEACTIVATE_METHOD = "deactivateView";
    /** Mesh editor end method. */
    public static final String MESH_EDITOR_END_METHOD = "endMode";

    // ---- Priority 3: Bounded undo history & document close ----
    /** Undo manager owner. */
    public static final String UNDO_MANAGER_OWNER = "com/live2d/undo/CUndoManager";
    /** Undo cleanup method. */
    public static final String UNDO_CLEANUP_METHOD = "cleanup";

    static final String UNDO_METHOD = "undo";
    static final String REDO_METHOD = "redo";
    static final String REVERT_METHOD = "revert";
    /** Modeling doc owner. */
    public static final String MODELING_DOC_OWNER = "com/live2d/cubism/doc/modeling/CModelingDocument";
    /** Close file method. */
    public static final String CLOSE_FILE_METHOD = "closeFile";
    /** Close file descriptor. */
    public static final String CLOSE_FILE_DESCRIPTOR = "(ZZ)Z";
    /** Scene doc owner. */
    public static final String SCENE_DOC_OWNER = "com/live2d/cubism/doc/animation/CSceneDocument";
    /** Close document method. */
    public static final String CLOSE_DOCUMENT_METHOD = "closeDocument";

    // ---- Priority 4: CImageResource & CWritableImage ----
    /** Image resource owner. */
    public static final String IMAGE_RESOURCE_OWNER = "com/live2d/graphics/CImageResource";
    /** Image resource companion owner. */
    public static final String IMAGE_RESOURCE_COMPANION_OWNER =
            OptimizationPersistenceHostNames.IMAGE_RESOURCE_COMPANION_OWNER;
    /** Release resource method. */
    public static final String RELEASE_RESOURCE_METHOD = "releaseResource";
    /** Release resource descriptor. */
    public static final String RELEASE_RESOURCE_DESCRIPTOR = "(Lcom/live2d/graphics/ICImageResourceUser;)V";
    /** Released debug field. */
    public static final String RELEASED_DEBUG_FIELD = "releasedRetainUserData_forDebug";
    /** Image cleanup method. */
    public static final String IMAGE_CLEANUP_METHOD = OptimizationPersistenceHostNames.IMAGE_CLEANUP_METHOD;
    /** Archive if idle method. */
    public static final String ARCHIVE_IF_IDLE_METHOD = "archiveIfIdle";
    /** Writable image owner. */
    public static final String WRITABLE_IMAGE_OWNER = "com/live2d/graphics/CWritableImage";
    /** Flush method. */
    public static final String FLUSH_METHOD = "flush";

    // ---- Priority 5: Inspector, ViewContext & ParameterGroupRowWidget ----
    /** Inspector ctrl owner. */
    public static final String INSPECTOR_CTRL_OWNER = OptimizationPersistenceHostNames.INSPECTOR_CTRL_OWNER;
    /** Inspector update method. */
    public static final String INSPECTOR_UPDATE_METHOD = OptimizationPersistenceHostNames.INSPECTOR_UPDATE_METHOD;
    /** Inspector update descriptor. */
    public static final String INSPECTOR_UPDATE_DESCRIPTOR = "(Ljava/util/List;)V";
    /** View context owner. */
    public static final String VIEW_CONTEXT_OWNER = "com/live2d/cubism/view/context/CEViewContext";
    /** Close view method. */
    public static final String CLOSE_VIEW_METHOD = "closeView";
    /** Param group row widget owner. */
    public static final String PARAM_GROUP_ROW_WIDGET_OWNER =
            "com/live2d/cubism/view/palette/parameter/ui/ParameterGroupRowWidget";
    /** Rename folder method. */
    public static final String RENAME_FOLDER_METHOD = "renameFolder";

    // ---- Common descriptors ----
    /** Void method descriptor. */
    public static final String VOID_METHOD_DESCRIPTOR = "()V";
    /** Boolean getter descriptor. */
    public static final String BOOLEAN_GETTER_DESCRIPTOR = "()Z";

    // ---- Model / scene static holder specs ----
    /** Model source owner. */
    public static final String MODEL_SOURCE_OWNER = "com/live2d/cubism/doc/model/CModelSource";
    /** Scene source owner. */
    public static final String SCENE_SOURCE_OWNER = "com/live2d/cubism/doc/animation/CSceneSource";

    // ---- Event-driven palette epoch & parameter-refresh context seams ----
    static final String PARAM_REFRESH_INVOKE_METHOD = "invoke";
    static final String PARAM_REFRESH_INVOKE_DESCRIPTOR = "()Ljava/lang/Object;";
    static final String CONTROLLABLE_SOURCE_OWNER = "com/live2d/cubism/doc/model/ACParameterControllableSource";
    static final String PART_SOURCE_OWNER = "com/live2d/cubism/doc/model/parts/CPartSource";
    static final String DRAWABLE_SOURCE_OWNER = "com/live2d/cubism/doc/model/drawable/ACDrawableSource";
    static final String ART_MESH_SOURCE_OWNER = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource";
    static final String DEFORMER_SOURCE_OWNER = "com/live2d/cubism/doc/model/deformer/ACDeformerSource";
    static final String EDIT_MODE_OWNER = "com/live2d/cubism/doc/ACEditMode";
    static final String DRAWABLE_OWNER = "com/live2d/cubism/doc/model/drawable/ACDrawable";
    static final String DRAWABLE_FORM_OWNER = "com/live2d/cubism/doc/model/drawable/ACDrawableForm";
    static final String PART_FORM_OWNER = "com/live2d/cubism/doc/model/parts/CPartForm";

    static final String SET_LOCAL_NAME_METHOD = "setLocalName";
    static final String SET_LOCAL_NAME_DESCRIPTOR = "(Ljava/lang/String;)V";
    static final String SET_VISIBLE_METHOD = "setVisible";
    static final String SET_LOCKED_METHOD = "setLocked";
    static final String BOOLEAN_SETTER_DESCRIPTOR = "(Z)V";
    static final String SET_PARENT_GUID_METHOD = "setParentGuid";
    static final String SET_PARENT_GUID_DESCRIPTOR = "(Lcom/live2d/type/CPartGuid;)V";
    static final String INTERNAL_SET_PARENT_METHOD = "internal_setParent";
    static final String INTERNAL_SET_PARENT_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/parts/CPartSource;)V";
    static final String INTERNAL_SET_VIS_LOCK_METHOD = "internal_setVisibilityAndLockInHierarchy$cubism";
    static final String REINIT_METHOD = "reinit";
    static final String REINIT_DESCRIPTOR = OptimizationCommonHostNames.REINIT_DESCRIPTOR;
    static final String SET_ID_METHOD = "setId";
    static final String SET_PART_ID_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/id/CPartId;)V";
    static final String SET_DRAWABLE_ID_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/id/CDrawableId;)V";
    static final String SET_DEFORMER_ID_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/id/CDeformerId;)V";
    static final String SET_TARGET_DEFORMER_GUID_METHOD = "setTargetDeformerGuid";
    static final String SET_TARGET_DEFORMER_GUID_DESCRIPTOR = "(Lcom/live2d/type/CDeformerGuid;)V";
    static final String ADD_CHILD_METHOD = "addChild";
    static final String ADD_CHILD_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/ACParameterControllableSource;I)V";
    static final String REMOVE_CHILD_METHOD = "removeChild";
    static final String REMOVE_CHILD_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/ACParameterControllableSource;)V";
    static final String REMOVE_CHILD_AT_METHOD = "removeChildAt";
    static final String INT_SETTER_DESCRIPTOR = "(I)V";
    static final String REMOVE_ALL_CHILDREN_METHOD = "removeAllChildren";
    static final String SET_VISIBLE_AND_LOCK_IN_HIERARCHY_METHOD = "setVisibleAndLockInHierarchy";
    static final String SET_CLIP_GUID_LIST_METHOD = "setClipGuidList";
    static final String SET_CLIP_GUID_LIST_DESCRIPTOR = "(Lcom/live2d/type/CArrayList;)V";
    static final String SET_INVERT_CLIPPING_MASK_METHOD = "setInvertClippingMask";
    static final String SET_COLOR_COMP_METHOD = "setColorComposition";
    static final String SET_COLOR_COMP_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/drawable/ColorComposition;)V";
    static final String SET_ALPHA_COMP_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/drawable/AlphaComposition;)V";
    static final String UPDATE_MODEL_INSTANCES_METHOD = "updateModelInstances";
    static final String UPDATE_VISIBLE_LOCK_HIERARCHY_METHOD = "updateVisibleAndLockHierarchy";
    static final String ADD_CONTROLLABLE_SOURCE_METHOD = "addParameterControllableSource";
    static final String REMOVE_CONTROLLABLE_SOURCE_METHOD = "removeParameterControllableSource";
    static final String CONTROLLABLE_SOURCE_CONSUMER_DESCRIPTOR =
            "(Lcom/live2d/cubism/doc/model/ACParameterControllableSource;)V";
    static final String UPDATE_LAST_MODIFIED_TIME_METHOD = "updateLastModifiedTime";
    static final String IS_CLIPPER_METHOD = "isClipper";
    static final String SET_CLIPPER_METHOD = "setClipper";
    static final String GET_DRAW_ORDER_METHOD = "getDrawOrder";
    static final String INT_GETTER_DESCRIPTOR = "()I";
    static final String SET_DRAW_ORDER_METHOD = "setDrawOrder";
    static final String SET_ZERO_METHOD = "setZero";
    static final String INTERPOLATE_METHOD = "interpolate";
    static final String PART_FORM_INTERPOLATE_DESCRIPTOR =
            "(Lcom/live2d/cubism/doc/model/interpolator/KeyformGridSource;Ljava/util/List;)V";

    /**
     * Static field cleared on document close when it holds the closing model or scene source.
     *
     * @param owner internal name of the class declaring the static field
     * @param field static field name
     * @param expectedTypeOwner expected internal name of the held source type
     * @param sceneSource true when the held value is a {@code CSceneSource}, false for {@code CModelSource}
     */
    public record StaticHolderSpec(String owner, String field, String expectedTypeOwner, boolean sceneSource) {}

    /**
     * Creates a validated target contract for one reviewed Cubism artifact version.
     *
     * @param digest the digest
     * @param version the version
     * @param keyRegistryOwner the key registry owner
     * @param renderingCacheOwner the rendering cache owner
     * @param partsCloseMethod the parts close method
     * @param deformerPanelOwner the deformer panel owner
     * @param deformerCloseMethod the deformer close method
     * @param deformerInitFlagField the deformer init flag field
     * @param staticHolders the static holders
     * @param targetClasses the target classes
     */
    public MemoryLeakMitigationTarget {
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(keyRegistryOwner, "keyRegistryOwner");
        Objects.requireNonNull(renderingCacheOwner, "renderingCacheOwner");
        Objects.requireNonNull(partsCloseMethod, "partsCloseMethod");
        Objects.requireNonNull(deformerPanelOwner, "deformerPanelOwner");
        Objects.requireNonNull(deformerCloseMethod, "deformerCloseMethod");
        Objects.requireNonNull(deformerInitFlagField, "deformerInitFlagField");
        staticHolders = List.copyOf(Objects.requireNonNull(staticHolders, "staticHolders"));
        targetClasses = List.copyOf(Objects.requireNonNull(targetClasses, "targetClasses"));
    }

    /**
     * Resolves the reviewed mitigation target contract for a host artifact digest, or empty if unsupported.
     *
     * @param digest the digest
     * @return the resulting optional
     */
    public static Optional<MemoryLeakMitigationTarget> of(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        return Optional.ofNullable(BY_DIGEST.get(digest));
    }

    /**
     * Resolves the reviewed contract for a host that declares {@code cubismVersion}.
     *
     * @param cubismVersion exact reviewed Cubism version string
     * @return the contract of that generation, or empty when this family has no reviewed target
     * @throws NullPointerException when {@code cubismVersion} is null
     */
    public static Optional<MemoryLeakMitigationTarget> forReviewedVersion(final String cubismVersion) {
        return ReviewedHostArtifacts.forReviewedVersion(cubismVersion, MemoryLeakMitigationTarget::of);
    }

    /**
     * Returns every reviewed mitigation target in catalog order.
     *
     * @return the all
     */
    public static List<MemoryLeakMitigationTarget> all() {
        return ALL;
    }

    private static Map<HostArtifactDigest, MemoryLeakMitigationTarget> buildByDigest() {
        final Map<HostArtifactDigest, MemoryLeakMitigationTarget> targets = new java.util.LinkedHashMap<>();
        for (final HostArtifactDigest artifact : ReviewedHostArtifacts.all()) {
            final Optional<String> version =
                    ReviewedHostArtifacts.cubismVersionOf(artifact).filter(SUPPORTED_VERSIONS::contains);
            if (version.isPresent()) {
                targets.put(artifact, createTarget(artifact, version.get()));
            }
        }
        return Map.copyOf(targets);
    }

    /**
     * Returns the reviewed target-class map across all reviewed Cubism versions.
     *
     * @return the reviewed classes
     */
    public static Map<String, List<String>> reviewedClasses() {
        return REVIEWED_CLASSES;
    }

    /**
     * Returns the parts draw-order traversal helper class owner for this host version.
     *
     * @return the parts traversal owner
     */
    public String partsTraversalOwner() {
        return TargetClassTable.value(TARGET_TABLE_NAME, version, PARTS_TRAVERSAL_OWNER);
    }

    /**
     * Returns the parts draw-order group node class owner for this host version.
     *
     * @return the parts node owner
     */
    public String partsNodeOwner() {
        return TargetClassTable.value(TARGET_TABLE_NAME, version, PARTS_NODE_OWNER);
    }

    /**
     * Returns the deferred parameter-refresh callback class owner for this host version.
     *
     * @return the parameter refresh owner
     */
    public String parameterRefreshOwner() {
        return TargetClassTable.value(TARGET_TABLE_NAME, version, PARAMETER_REFRESH_OWNER);
    }

    /**
     * Returns the {@code CArtMeshSource} alpha-composition setter name when present in this host version.
     *
     * @return the method name, or {@code null} on releases without {@code setAlphaComposition}
     */
    public String artMeshAlphaCompMethod() {
        return TargetClassTable.values(TARGET_TABLE_NAME, version).get(ART_MESH_ALPHA_COMP_METHOD);
    }

    /**
     * Returns the descriptor of the tail-recursive parts traversal method for this host version.
     *
     * @return the parts traversal descriptor
     */
    public String partsTraversalDescriptor() {
        return "(ZLjava/util/Set;Lcom/live2d/cubism/doc/model/CModel;ZZLjava/util/List;L" + partsNodeOwner() + ";)V";
    }

    /**
     * Returns the rewritten host class names for a reviewed target version.
     *
     * @return the rewritten owners
     */
    public List<String> rewrittenOwners() {
        return List.of(
                PARTS_PANEL_OWNER,
                deformerPanelOwner,
                partsTraversalOwner(),
                parameterRefreshOwner(),
                CONTROLLABLE_SOURCE_OWNER,
                PART_SOURCE_OWNER,
                DRAWABLE_SOURCE_OWNER,
                ART_MESH_SOURCE_OWNER,
                DEFORMER_SOURCE_OWNER,
                MODEL_SOURCE_OWNER,
                EDIT_MODE_OWNER,
                DRAWABLE_OWNER,
                DRAWABLE_FORM_OWNER,
                PART_FORM_OWNER,
                GL_BUFFER_FLOAT_OWNER,
                GL_BUFFER_INT_OWNER,
                G_ENTITY_OWNER,
                EDITABLE_MESH_SEL_OWNER,
                MESH_EDITOR_VC_OWNER,
                MESH_EDITOR_EM_OWNER,
                G_TEXTURE_OWNER,
                G_TEXTURE_2D_OWNER,
                GL_WRAPPER_OWNER,
                GL_WRAPPER_LISTENER_OWNER,
                GL_JPANEL_WRAPPER_LISTENER_OWNER,
                UNDO_MANAGER_OWNER,
                MODELING_DOC_OWNER,
                SCENE_DOC_OWNER,
                IMAGE_RESOURCE_OWNER,
                IMAGE_RESOURCE_COMPANION_OWNER,
                WRITABLE_IMAGE_OWNER,
                INSPECTOR_CTRL_OWNER,
                VIEW_CONTEXT_OWNER,
                PARAM_GROUP_ROW_WIDGET_OWNER);
    }

    private static MemoryLeakMitigationTarget createTarget(final HostArtifactDigest digest, final String version) {
        final Map<String, String> values = TargetClassTable.values(TARGET_TABLE_NAME, version);
        return new MemoryLeakMitigationTarget(
                digest,
                version,
                requireValue(values, version, KEY_REGISTRY_OWNER),
                requireValue(values, version, RENDERING_CACHE_OWNER),
                requireValue(values, version, PARTS_CLOSE_METHOD),
                requireValue(values, version, DEFORMER_PANEL_OWNER),
                requireValue(values, version, DEFORMER_CLOSE_METHOD),
                requireValue(values, version, DEFORMER_INIT_FLAG_FIELD),
                staticHolders(values, version),
                TargetClassTable.classes(TARGET_TABLE_NAME, version));
    }

    private static String requireValue(final Map<String, String> values, final String version, final String id) {
        final String value = values.get(id);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(
                    "memory-leak-mitigation table declares no '" + id + "' for version " + version);
        }
        return value;
    }

    /**
     * Reads the static holders the table installs for one version. Each spec is
     * {@code owner#field#expectedTypeOwner}; the held type decides whether the field
     * carries a model or a scene source.
     */
    private static List<StaticHolderSpec> staticHolders(final Map<String, String> values, final String version) {
        final List<StaticHolderSpec> holders = new java.util.ArrayList<>();
        for (final Map.Entry<String, String> entry : values.entrySet()) {
            if (!entry.getKey().startsWith(STATIC_HOLDER_PREFIX)) {
                continue;
            }
            final String[] parts = entry.getValue().split(HOLDER_SEPARATOR, -1);
            if (parts.length != 3 || parts[0].isBlank() || parts[1].isBlank() || parts[2].isBlank()) {
                throw new IllegalStateException("memory-leak-mitigation table declares a malformed static holder '"
                        + entry.getKey() + "' for version " + version);
            }
            holders.add(new StaticHolderSpec(parts[0], parts[1], parts[2], SCENE_SOURCE_OWNER.equals(parts[2])));
        }
        return holders;
    }
}
