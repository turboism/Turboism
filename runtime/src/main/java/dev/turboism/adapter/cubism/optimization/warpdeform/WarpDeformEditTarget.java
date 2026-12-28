package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.adapter.cubism.optimization.OptimizationCommonHostNames;
import dev.turboism.adapter.cubism.optimization.OptimizationDeformHostNames;
import dev.turboism.adapter.cubism.optimization.TargetClassTable;
import dev.turboism.mapping.verification.HostArtifactDigest;
import dev.turboism.mapping.verification.ModelUpdateTargetTable;
import dev.turboism.mapping.verification.ReviewedHostArtifacts;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Defines reviewed host classes, members, and descriptors for edit-mode warp and brush acceleration.
 *
 * <p>Covers {@code CWarpDeformerForm.reinit} array reuse, zero-allocation {@code CWarpDeformer},
 * {@code CSimpleGrid}, and {@code CGridTransform} inverse transforms, Bezier grid evaluation,
 * {@code WarpDeformer_Draw} overlay caching, and deform-brush primitive float loops.</p>
 *
 * @param digest the digest
 * @param version the version
 * @param targetClasses the target classes
 */
public record WarpDeformEditTarget(HostArtifactDigest digest, String version, List<String> targetClasses) {

    /** Target-class table resource name under {@code target-classes/}. */
    public static final String TARGET_TABLE = "warp-deform-edit-acceleration";

    /** Startup toggle property gating edit-mode warp and deform-brush acceleration. */
    public static final String ENABLE_PROPERTY = "turboism.optimization.warpDeformEditAcceleration";

    /** Internal name of {@code ACParameterControllable}. */
    public static final String AC_PARAMETER_CONTROLLABLE_OWNER = "com/live2d/cubism/doc/model/ACParameterControllable";

    /** Internal name of {@code ACDeformer}. */
    public static final String AC_DEFORMER_OWNER = "com/live2d/cubism/doc/model/deformer/ACDeformer";

    /** Internal name of {@code CWarpDeformerForm}. */
    public static final String WARP_FORM_OWNER = "com/live2d/cubism/doc/model/deformer/warp/CWarpDeformerForm";

    /** Internal name of {@code CWarpDeformer}. */
    public static final String WARP_DEFORMER_OWNER = "com/live2d/cubism/doc/model/deformer/warp/CWarpDeformer";

    /** Internal name of {@code CWarpDeformerSource}. */
    public static final String WARP_SOURCE_OWNER = "com/live2d/cubism/doc/model/deformer/warp/CWarpDeformerSource";

    /** Internal name of {@code CRotationDeformerForm}. */
    public static final String ROT_FORM_OWNER = "com/live2d/cubism/doc/model/deformer/rotation/CRotationDeformerForm";

    /** Internal name of {@code CRotationDeformer}. */
    public static final String ROT_DEFORMER_OWNER = "com/live2d/cubism/doc/model/deformer/rotation/CRotationDeformer";

    /** Internal name of {@code CRotationDeformer$a} vector transform helper. */
    public static final String ROT_HELPER_OWNER = OptimizationDeformHostNames.ROT_HELPER_OWNER;

    /** Internal name of {@code CSimpleGrid}. */
    public static final String SIMPLE_GRID_OWNER = "com/live2d/cubism/doc/model/deformer/warp/bezier/CSimpleGrid";

    /** Internal name of {@code CGridTransform}. */
    public static final String GRID_TRANSFORM_OWNER = "com/live2d/cubism/doc/model/deformer/warp/grid/CGridTransform";

    /** Internal name of {@code CRectangleGrid}. */
    public static final String RECTANGLE_GRID_OWNER =
            "com/live2d/cubism/doc/model/deformer/warp/grid/boxGrid/CRectangleGrid";

    /** Internal name of {@code CBezierGrid}. */
    public static final String BEZIER_GRID_OWNER = "com/live2d/cubism/doc/model/deformer/warp/bezier/CBezierGrid";

    /** Internal name of {@code CBezierPt}. */
    public static final String BEZIER_PT_OWNER = "com/live2d/cubism/doc/model/deformer/warp/bezier/CBezierPt";

    /** Internal name of {@code WarpDeformer_Draw}. */
    public static final String WARP_DRAW_OWNER = "com/live2d/cubism/doc/model/deformer/warp/WarpDeformer_Draw";

    /** Internal name of {@code WarpDeformerSelection}. */
    public static final String WARP_SELECTION_OWNER = "com/live2d/cubism/doc/model/deformer/warp/WarpDeformerSelection";

    /** Internal name of {@code WarpPointRef}. */
    public static final String WARP_POINT_REF_OWNER = "com/live2d/cubism/doc/model/deformer/warp/WarpPointRef";

    /** Internal name of {@code PointSelector}. */
    public static final String POINT_SELECTOR_OWNER = "com/live2d/doc/selection/PointSelector";

    /** Internal name of {@code GRectF}. */
    public static final String GRECTF_OWNER = "com/live2d/graphics3d/type/GRectF";

    /** Internal name of {@code GVector2}. */
    public static final String GVECTOR2_OWNER = "com/live2d/graphics3d/type/GVector2";

    /** Internal name of {@code GVector3}. */
    public static final String GVECTOR3_OWNER = "com/live2d/graphics3d/type/GVector3";

    /** Internal name of {@code GEntity}. */
    public static final String GENTITY_OWNER = "com/live2d/graphics3d/entity/GEntity";

    /** Internal name of {@code GSimpleMeshEntity}. */
    public static final String SIMPLE_MESH_ENTITY_OWNER = "com/live2d/graphics3d/geometry/GSimpleMeshEntity";

    /** Internal name of {@code GSimpleLinesEntity}. */
    public static final String SIMPLE_LINES_ENTITY_OWNER = "com/live2d/graphics3d/geometry/GSimpleLinesEntity";

    /** Internal name of {@code GSimplePointsEntity}. */
    public static final String SIMPLE_POINTS_ENTITY_OWNER = "com/live2d/graphics3d/geometry/GSimplePointsEntity";

    /** Internal name of {@code GTransform}. */
    public static final String GTRANSFORM_OWNER = "com/live2d/graphics3d/component/GTransform";

    /** Internal name of {@code GMeshContainer}. */
    public static final String GMESH_CONTAINER_OWNER = "com/live2d/graphics3d/component/GMeshContainer";

    /** Internal name of {@code GMeshRenderer}. */
    public static final String GMESH_RENDERER_OWNER = "com/live2d/graphics3d/component/GMeshRenderer";

    /** Internal name of {@code GLineRenderer}. */
    public static final String GLINE_RENDERER_OWNER = "com/live2d/graphics3d/component/GLineRenderer";

    /** Internal name of {@code GPointRenderer}. */
    public static final String GPOINT_RENDERER_OWNER = "com/live2d/graphics3d/component/GPointRenderer";

    /** Internal name of base renderer component {@code AGRenderer}. */
    public static final String RENDERER_OWNER = "com/live2d/graphics3d/component/AGRenderer";

    /** Internal name of sorting-layer enum {@code c}. */
    public static final String SORTING_LAYER_OWNER = OptimizationDeformHostNames.SORTING_LAYER_OWNER;

    /** Internal name of sorting-layer enum subclass {@code c$c}. */
    public static final String SORTING_LAYER_VALUE_OWNER = OptimizationDeformHostNames.SORTING_LAYER_VALUE_OWNER;

    /** Internal name of base mesh class {@code com.live2d.graphics3d.mesh.a}. */
    public static final String MESH_BASE_OWNER = OptimizationDeformHostNames.MESH_BASE_OWNER;

    /** Internal name of {@code GMesh2}. */
    public static final String GMESH2_OWNER = "com/live2d/graphics3d/mesh/GMesh2";

    /** Internal name of float GPU buffer wrapper. */
    public static final String FLOAT_BUFFER_OWNER = OptimizationDeformHostNames.FLOAT_BUFFER_OWNER3;

    /** Internal name of int GPU buffer wrapper. */
    public static final String INT_BUFFER_OWNER = OptimizationDeformHostNames.INT_BUFFER_OWNER2;

    /** Internal name of {@code GMaterial}. */
    public static final String GMATERIAL_OWNER = "com/live2d/graphics3d/material/GMaterial";

    /** Internal name of {@code CColor}. */
    public static final String CCOLOR_OWNER = "com/live2d/type/CColor";

    /** Internal name of {@code CColor$a}. */
    public static final String CCOLOR_COMPANION_OWNER = OptimizationDeformHostNames.CCOLOR_COMPANION_OWNER;

    /** Internal name of {@code CArrayList}. */
    public static final String CARRAY_LIST_OWNER = "com/live2d/type/CArrayList";

    /** Internal name of coordinate transform interface {@code com.live2d.doc.selection.d}. */
    public static final String TRANSFORM_INTERFACE_OWNER = OptimizationDeformHostNames.TRANSFORM_INTERFACE_OWNER;

    /** Internal name of copy information holder {@code com.live2d.core.a}. */
    public static final String COPY_INFO_OWNER = OptimizationDeformHostNames.COPY_INFO_OWNER;

    /** Internal name of copy mode enum {@code com.live2d.core.a$c}. */
    public static final String COPY_MODE_OWNER = OptimizationDeformHostNames.COPY_MODE_OWNER;

    /** Internal name of {@code SimpleGrid}. */
    public static final String LEGACY_SIMPLE_GRID_OWNER = OptimizationDeformHostNames.LEGACY_SIMPLE_GRID_OWNER;

    /** Internal name of host debug gate class {@code jp.live2d.cubism.aE}. */
    public static final String DEBUG_FLAG_OWNER = OptimizationDeformHostNames.DEBUG_FLAG_OWNER;

    /** Internal name prefix of context action classes. */
    public static final String ACTION_PACKAGE_PREFIX = "com/live2d/cubism/view/context/action/";

    /** Reinit method. */
    public static final String REINIT_METHOD = "reinit";
    /** Reinit descriptor. */
    public static final String REINIT_DESCRIPTOR = OptimizationCommonHostNames.REINIT_DESCRIPTOR;
    /** Form is inside method. */
    public static final String FORM_IS_INSIDE_METHOD = "isInside";
    /** Form is inside descriptor. */
    public static final String FORM_IS_INSIDE_DESCRIPTOR = "(Lcom/live2d/graphics3d/type/GVector2;Z)Z";

    /** Transform canvas to local method. */
    public static final String TRANSFORM_CANVAS_TO_LOCAL_METHOD = "transformCanvasToLocal";
    /** Transform canvas to local descriptor. */
    public static final String TRANSFORM_CANVAS_TO_LOCAL_DESCRIPTOR = "([F[FIII)V";

    /** Get01 ex quad method. */
    public static final String GET01_EX_QUAD_METHOD = "get01_ex_quad";
    /** Get01 ex quad descriptor. */
    public static final String GET01_EX_QUAD_DESCRIPTOR = "(FFLcom/live2d/graphics3d/type/GVector2;[F)[F";

    /** Inverse transform 3 3 quad method. */
    public static final String INVERSE_TRANSFORM_3_3_QUAD_METHOD = "inverseTransform_3_3_Quad";
    /** Inverse transform 3 3 quad descriptor. */
    public static final String INVERSE_TRANSFORM_3_3_QUAD_DESCRIPTOR =
            "(Lcom/live2d/graphics3d/type/GVector2;Lcom/live2d/graphics3d/type/GVector2;)Lcom/live2d/graphics3d/type/GVector2;";
    /** Grid transform is inside method. */
    public static final String GRID_TRANSFORM_IS_INSIDE_METHOD = "isInside";
    /** Grid transform is inside descriptor. */
    public static final String GRID_TRANSFORM_IS_INSIDE_DESCRIPTOR = "(Lcom/live2d/graphics3d/type/GVector2;Z)Z";

    /** Create points on bezier method. */
    public static final String CREATE_POINTS_ON_BEZIER_METHOD = "createPointsOnBezier";
    /** Create points on bezier descriptor. */
    public static final String CREATE_POINTS_ON_BEZIER_DESCRIPTOR = "(II)[F";

    /** Draw corner triangle method. */
    public static final String DRAW_CORNER_TRIANGLE_METHOD = "drawCornerTriangle";
    /** Draw corner triangle descriptor. */
    public static final String DRAW_CORNER_TRIANGLE_DESCRIPTOR = "([FIIFFLcom/live2d/type/CColor;)V";
    /** Draw major lines method. */
    public static final String DRAW_MAJOR_LINES_METHOD = "drawMajorLines";
    /** Draw major lines descriptor. */
    public static final String DRAW_MAJOR_LINES_DESCRIPTOR = "([FIILcom/live2d/type/CColor;Z)V";
    /** Draw detail lines method. */
    public static final String DRAW_DETAIL_LINES_METHOD = "drawDetailLines";
    /** Draw detail lines descriptor. */
    public static final String DRAW_DETAIL_LINES_DESCRIPTOR = "([FIILcom/live2d/type/CColor;Z)V";
    /** Draw selected point method. */
    public static final String DRAW_SELECTED_POINT_METHOD = "drawSelectedPoint";
    /** Draw selected point descriptor. */
    public static final String DRAW_SELECTED_POINT_DESCRIPTOR = "(Z)V";
    /** Draw soft selection method. */
    public static final String DRAW_SOFT_SELECTION_METHOD = "drawSoftSelection";
    /** Draw soft selection descriptor prefix. */
    public static final String DRAW_SOFT_SELECTION_DESCRIPTOR_PREFIX =
            "([FIILcom/live2d/cubism/view/context/actionManager/";

    /** Action deform list to floats method. */
    public static final String ACTION_DEFORM_LIST_TO_FLOATS_METHOD =
            OptimizationDeformHostNames.ACTION_DEFORM_LIST_TO_FLOATS_METHOD;
    /** Action deform list to floats descriptor. */
    public static final String ACTION_DEFORM_LIST_TO_FLOATS_DESCRIPTOR = "(Ljava/util/List;)[F";
    /** Action legacy transform floats method. */
    public static final String ACTION_LEGACY_TRANSFORM_FLOATS_METHOD =
            OptimizationDeformHostNames.ACTION_LEGACY_TRANSFORM_FLOATS_METHOD;
    /** Action legacy transform floats descriptor. */
    public static final String ACTION_LEGACY_TRANSFORM_FLOATS_DESCRIPTOR =
            OptimizationDeformHostNames.ACTION_LEGACY_TRANSFORM_FLOATS_DESCRIPTOR;
    /** Action offset floats method. */
    public static final String ACTION_OFFSET_FLOATS_METHOD = OptimizationDeformHostNames.ACTION_OFFSET_FLOATS_METHOD;
    /** Action offset floats descriptor. */
    public static final String ACTION_OFFSET_FLOATS_DESCRIPTOR = "(Lcom/live2d/graphics3d/type/GVector2;)[F";

    /** Method name of {@code CWarpDeformerSource.reinitInstance}. */
    public static final String WARP_SOURCE_REINIT_METHOD = "reinitInstance";

    /** JVM descriptor of {@code CWarpDeformerSource.reinitInstance}. */
    public static final String WARP_SOURCE_REINIT_DESCRIPTOR =
            "(Lcom/live2d/cubism/doc/model/ACParameterControllable;)V";

    /** Method name of {@code CRotationDeformerForm.transform_exe}. */
    public static final String ROT_TRANSFORM_EXE_METHOD = "transform_exe";

    /** JVM descriptor of {@code CRotationDeformerForm.transform_exe}. */
    public static final String ROT_TRANSFORM_EXE_DESCRIPTOR = OptimizationDeformHostNames.ROT_TRANSFORM_EXE_DESCRIPTOR
            + "Lcom/live2d/cubism/doc/model/deformer/rotation/CRotationDeformerForm;";

    /** Method name of {@code CRotationDeformer$a.a} directional vector transform helper. */
    public static final String ROT_HELPER_METHOD = OptimizationDeformHostNames.ROT_HELPER_METHOD;

    /** JVM descriptor of {@code CRotationDeformer$a.a}. */
    public static final String ROT_HELPER_DESCRIPTOR = OptimizationDeformHostNames.ROT_HELPER_DESCRIPTOR;

    /** Internal name of overlay loop host in Cubism 5.0.x builds. */
    public static final String LEGACY_OVERLAY_VIEW_OWNER = OptimizationDeformHostNames.LEGACY_OVERLAY_VIEW_OWNER;

    /** Internal name of selection-draw holder in Cubism 5.1+ builds. */
    public static final String OVERLAY_VIEW_OWNER = OptimizationDeformHostNames.OVERLAY_VIEW_OWNER;

    /** Internal name of overlay loop helper in Cubism 5.1+ builds. */
    public static final String OVERLAY_HELPER_OWNER = OptimizationDeformHostNames.overlayHelperOwnerDefault();

    /** Constant-pool key identifying {@code updateSelectionDraw} across Cubism 5.0–5.3. */
    public static final String SELECTION_DRAW_KEY = "selectionDraw@updateSelectionDraw";

    /** Method descriptor of {@code updateSelectionDraw} ({@code D}/{@code E}). */
    public static final String SELECTION_DRAW_DESCRIPTOR = "()V";

    /** Internal name of {@code DrawEntity_ArtMesh_Selection}. */
    public static final String DRAW_ENTITY_ARTMESH_SELECTION_OWNER =
            "com/live2d/cubism/doc/model/drawable/artMesh/DrawEntity_ArtMesh_Selection";

    /** Internal name of {@code CArtMesh}. */
    public static final String ART_MESH_OWNER = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMesh";

    /** Method name of object constructors. */
    public static final String INIT_METHOD = "<init>";

    /** JVM descriptor of {@code DrawEntity_ArtMesh_Selection.<init>(CArtMesh)}. */
    public static final String DRAW_ENTITY_ARTMESH_CTOR_DESCRIPTOR = "(L" + ART_MESH_OWNER + ";)V";

    /** Method name of {@code DrawEntity_ArtMesh_Selection.update}. */
    public static final String DRAW_ENTITY_ARTMESH_UPDATE_METHOD = "update";

    /** JVM descriptor of {@code DrawEntity_ArtMesh_Selection.update}. */
    public static final String DRAW_ENTITY_ARTMESH_UPDATE_DESCRIPTOR =
            OptimizationDeformHostNames.DRAW_ENTITY_ARTMESH_UPDATE_DESCRIPTOR;

    /** Method name of {@code GSceneGraph.setVolatile}. */
    public static final String SCENE_GRAPH_SET_VOLATILE_METHOD = "setVolatile";

    /** JVM descriptor of {@code GSceneGraph.setVolatile(GEntity)}. */
    public static final String SCENE_GRAPH_SET_VOLATILE_DESCRIPTOR = "(L" + GENTITY_OWNER + ";)V";

    /** Host internal name for {@code ACForm}. */
    public static final String ACFORM_OWNER = "com/live2d/cubism/doc/model/ACForm";

    /** Host internal name for {@code CArtMeshForm}. */
    public static final String CART_MESH_FORM_OWNER = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshForm";

    /** Backing entity field name on {@code ACForm}. */
    public static final String ACFORM_INSTANCE_FIELD = "_instance";

    /** Backing entity field descriptor on {@code ACForm}. */
    public static final String ACFORM_INSTANCE_DESCRIPTOR = "Lcom/live2d/graphics3d/entity/GEntity;";

    /** Internal source-getter method name on {@code ACForm}. */
    public static final String ACFORM_GET_SOURCE_INTERNAL_METHOD = "get_source$cubism";

    /** Host internal name for {@code ACParameterControllableSource}. */
    public static final String AC_CONTROLLABLE_SOURCE_OWNER =
            "com/live2d/cubism/doc/model/ACParameterControllableSource";

    /** Internal source-getter descriptor on {@code ACForm}. */
    public static final String ACFORM_GET_SOURCE_INTERNAL_DESCRIPTOR = "()L" + AC_CONTROLLABLE_SOURCE_OWNER + ";";

    /** Host internal name for {@code ACDeformerSource}. */
    public static final String AC_DEFORMER_SOURCE_OWNER = "com/live2d/cubism/doc/model/deformer/ACDeformerSource";

    /** Host internal name for {@code CArtMeshSource}. */
    public static final String ART_MESH_SOURCE_OWNER = "com/live2d/cubism/doc/model/drawable/artMesh/CArtMeshSource";

    /** Host internal name for {@code ACDrawableForm}. */
    public static final String AC_DRAWABLE_FORM_OWNER = "com/live2d/cubism/doc/model/drawable/ACDrawableForm";

    /** Host internal name for {@code CWarpDeformerSource.setKeyforms}. */
    public static final String SET_KEYFORMS_METHOD = "setKeyforms";

    /** JVM descriptor for {@code setKeyforms(CArrayList)}. */
    public static final String SET_KEYFORMS_DESCRIPTOR = "(Lcom/live2d/type/CArrayList;)V";

    /** Method name of {@code ACDeformerSource.setUpdatedFlag}. */
    public static final String SET_UPDATED_FLAG_METHOD = "setUpdatedFlag";

    /** Void no-arg JVM descriptor. */
    public static final String VOID_NO_ARG_DESCRIPTOR = "()V";

    /** Method name of {@code CArtMesh.setAnimatedForm}. */
    public static final String SET_ANIMATED_FORM_METHOD = "setAnimatedForm";

    /** Method name of {@code CArtMesh.setLocalAnimatedForm}. */
    public static final String SET_LOCAL_ANIMATED_FORM_METHOD = "setLocalAnimatedForm";

    /** Method name of {@code CArtMesh.setInterpolatedForm}. */
    public static final String SET_INTERPOLATED_FORM_METHOD = "setInterpolatedForm";

    /** Method name of {@code CArtMesh.setDeformedForm}. */
    public static final String SET_DEFORMED_FORM_METHOD = "setDeformedForm";

    /** JVM descriptor accepting {@code ACForm}. */
    public static final String ACFORM_PARAM_DESCRIPTOR = "(L" + ACFORM_OWNER + ";)V";

    /** JVM descriptor accepting {@code CArtMeshForm}. */
    public static final String ART_MESH_FORM_PARAM_DESCRIPTOR = "(L" + CART_MESH_FORM_OWNER + ";)V";

    /** JVM descriptor accepting {@code CWarpDeformerForm}. */
    public static final String WARP_FORM_PARAM_DESCRIPTOR = "(L" + WARP_FORM_OWNER + ";)V";

    /** JVM descriptor accepting {@code CRotationDeformerForm}. */
    public static final String ROT_FORM_PARAM_DESCRIPTOR = "(L" + ROT_FORM_OWNER + ";)V";

    /** Method name of {@code ACDeformer.setDirtyDeformedForm}. */
    public static final String SET_DIRTY_DEFORMED_FORM_METHOD = "setDirtyDeformedForm";

    /** Method name of {@code ACDeformer.setCopiedUpdateVersion}. */
    public static final String SET_COPIED_UPDATE_VERSION_METHOD = "setCopiedUpdateVersion";

    /** Method name of {@code CArtMesh.setCopiedMeshVersion}. */
    public static final String SET_COPIED_MESH_VERSION_METHOD = "setCopiedMeshVersion";

    /** Single-int setter JVM descriptor. */
    public static final String SET_INT_DESCRIPTOR = "(I)V";

    /** Method name of {@code CArtMesh.recover}. */
    public static final String RECOVER_METHOD = "recover";

    /** Method name of {@code CArtMeshSource.setMeshUpdatedFlag__testImpl}. */
    public static final String SET_MESH_UPDATED_TEST_METHOD = "setMeshUpdatedFlag__testImpl";

    /** Method name of {@code CArtMeshSource/CArtMeshForm.setPositions}. */
    public static final String SET_POSITIONS_METHOD = "setPositions";

    /** Single float-array setter JVM descriptor. */
    public static final String SET_POSITIONS_DESCRIPTOR = "([F)V";

    /** Method name of {@code ACDrawableForm.setDrawOrder}. */
    public static final String SET_DRAW_ORDER_METHOD = "setDrawOrder";

    /** Method name of {@code ACParameterControllableSource.setVisible}. */
    public static final String SET_VISIBLE_METHOD = "setVisible";

    /** Single-boolean setter JVM descriptor. */
    public static final String SET_BOOLEAN_DESCRIPTOR = "(Z)V";

    /** Method name of {@code ACParameterControllableSource.internal_setVisibilityAndLockInHierarchy$cubism}. */
    public static final String INTERNAL_SET_VIS_LOCK_METHOD = "internal_setVisibilityAndLockInHierarchy$cubism";

    /** Two-boolean visibility/lock JVM descriptor. */
    public static final String INTERNAL_SET_VIS_LOCK_DESCRIPTOR = "(ZZ)V";

    /** Method name of {@code ACParameterControllableSource.setParentGuid}. */
    public static final String SET_PARENT_GUID_METHOD = "setParentGuid";

    /** Single {@code CPartGuid} setter JVM descriptor. */
    public static final String SET_PARENT_GUID_DESCRIPTOR = "(Lcom/live2d/type/CPartGuid;)V";

    /** Method name of {@code ACParameterControllableSource.internal_setParent}. */
    public static final String INTERNAL_SET_PARENT_METHOD = "internal_setParent";

    /** Single {@code CPartSource} setter JVM descriptor. */
    public static final String INTERNAL_SET_PARENT_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/parts/CPartSource;)V";

    /** Method name of {@code GMeshContainer.setMesh}. */
    public static final String SET_MESH_METHOD = "setMesh";

    /** Single base-mesh setter JVM descriptor. */
    public static final String SET_MESH_DESCRIPTOR = "(L" + MESH_BASE_OWNER + ";)V";

    /** Host internal name for {@code CModel}. */
    public static final String MODEL_OWNER = "com/live2d/cubism/doc/model/CModel";

    /** Host internal name for {@code CModelSource}. */
    public static final String MODEL_SOURCE_OWNER = "com/live2d/cubism/doc/model/CModelSource";

    /** Host internal name for {@code CPart}. */
    public static final String PART_OWNER = "com/live2d/cubism/doc/model/parts/CPart";

    /** Host internal name for {@code CPartSource}. */
    public static final String PART_SOURCE_OWNER = "com/live2d/cubism/doc/model/parts/CPartSource";

    /** Host internal name for {@code CPartForm}. */
    public static final String PART_FORM_OWNER = "com/live2d/cubism/doc/model/parts/CPartForm";

    /** Host internal name for {@code ACDrawableSource}. */
    public static final String AC_DRAWABLE_SOURCE_OWNER = "com/live2d/cubism/doc/model/drawable/ACDrawableSource";

    /** Host internal name for {@code CGlueSource}. */
    public static final String GLUE_SOURCE_OWNER = "com/live2d/cubism/doc/model/affecter/glue/CGlueSource";

    /** Host internal name for {@code CDrawableSourceSet}. */
    public static final String DRAWABLE_SOURCE_SET_OWNER = "com/live2d/cubism/doc/model/drawable/CDrawableSourceSet";

    /** Host internal name for {@code CDeformerSourceSet}. */
    public static final String DEFORMER_SOURCE_SET_OWNER = "com/live2d/cubism/doc/model/deformer/CDeformerSourceSet";

    /** Host internal name for {@code CAffecterSourceSet}. */
    public static final String AFFECTER_SOURCE_SET_OWNER = "com/live2d/cubism/doc/model/affecter/CAffecterSourceSet";

    /** Host internal name for {@code CPartSourceSet}. */
    public static final String PART_SOURCE_SET_OWNER = "com/live2d/cubism/doc/model/parts/CPartSourceSet";

    /** Host internal name for {@code CAliasSourceSet} (Cubism 5.3+). */
    public static final String ALIAS_SOURCE_SET_OWNER = OptimizationDeformHostNames.aliasSourceSetOwnerDefault();

    /** Method name of {@code CModel.reinitModelInstance}. */
    public static final String REINIT_MODEL_INSTANCE_METHOD = "reinitModelInstance";

    /** Method name of {@code CModel.updateDictionaries}. */
    public static final String UPDATE_DICTIONARIES_METHOD = "updateDictionaries";

    /** Method name of {@code CModel.set_source}. */
    public static final String SET_MODEL_SOURCE_METHOD = "set_source";

    /** JVM descriptor of {@code CModel.set_source(CModelSource)}. */
    public static final String SET_MODEL_SOURCE_DESCRIPTOR = "(L" + MODEL_SOURCE_OWNER + ";)V";

    /** Method name of {@code CModel.dispose}. */
    public static final String DISPOSE_METHOD = "dispose";

    /** Method name of {@code CModelSource.addParameterControllableSource}. */
    public static final String ADD_CONTROLLABLE_SOURCE_METHOD = "addParameterControllableSource";

    /** Method name of {@code CModelSource.removeParameterControllableSource}. */
    public static final String REMOVE_CONTROLLABLE_SOURCE_METHOD = "removeParameterControllableSource";

    /** JVM descriptor accepting {@code ACParameterControllableSource}. */
    public static final String CONTROLLABLE_SOURCE_PARAM_DESCRIPTOR = "(L" + AC_CONTROLLABLE_SOURCE_OWNER + ";)V";

    /** Method name of {@code CModelSource.updateModelInstances}. */
    public static final String UPDATE_MODEL_INSTANCES_METHOD = "updateModelInstances";

    /** Method name of {@code CModelSource.updateVisibleAndLockHierarchy}. */
    public static final String UPDATE_VISIBLE_LOCK_HIERARCHY_METHOD = "updateVisibleAndLockHierarchy";

    /** Method name of XML deserializers across model source sets. */
    public static final String DESERIALIZE_METHOD = "deserialize";

    /** JVM descriptor of {@code deserialize(Element, XmlReader)}. */
    public static final String DESERIALIZE_DESCRIPTOR = "(Lorg/jdom/Element;Lcom/live2d/serialize/XmlReader;)V";

    /** Method name of {@code ACDeformerSource/ACDrawableSource.setTargetDeformerGuid}. */
    public static final String SET_TARGET_DEFORMER_GUID_METHOD = "setTargetDeformerGuid";

    /** JVM descriptor accepting {@code CDeformerGuid}. */
    public static final String SET_TARGET_DEFORMER_GUID_DESCRIPTOR = "(Lcom/live2d/type/CDeformerGuid;)V";

    /** Method name of {@code CGlueSource.setTargetArtMeshA_guid}. */
    public static final String SET_TARGET_ARTMESH_A_GUID_METHOD = "setTargetArtMeshA_guid";

    /** Method name of {@code CGlueSource.setTargetArtMeshB_guid}. */
    public static final String SET_TARGET_ARTMESH_B_GUID_METHOD = "setTargetArtMeshB_guid";

    /** JVM descriptor accepting {@code CDrawableGuid}. */
    public static final String SET_DRAWABLE_GUID_DESCRIPTOR = "(Lcom/live2d/type/CDrawableGuid;)V";

    /** JVM descriptor of {@code CPart.setInterpolatedForm(CPartForm)}. */
    public static final String PART_FORM_PARAM_DESCRIPTOR = "(L" + PART_FORM_OWNER + ";)V";

    /** Method name of {@code CPartSource.addChild}. */
    public static final String ADD_CHILD_METHOD = "addChild";

    /** JVM descriptor of {@code CPartSource.addChild(ACParameterControllableSource, int)}. */
    public static final String ADD_CHILD_DESCRIPTOR = "(L" + AC_CONTROLLABLE_SOURCE_OWNER + ";I)V";

    /** Method name of {@code CPartSource.removeChild}. */
    public static final String REMOVE_CHILD_METHOD = "removeChild";

    /** Method name of {@code CPartSource.removeChildAt}. */
    public static final String REMOVE_CHILD_AT_METHOD = "removeChildAt";

    /** Method name of {@code CPartSource.removeAllChildren}. */
    public static final String REMOVE_ALL_CHILDREN_METHOD = "removeAllChildren";

    /** Method name of {@code CPartSource.setVisibleAndLockInHierarchy}. */
    public static final String SET_VISIBLE_AND_LOCK_IN_HIERARCHY_METHOD = "setVisibleAndLockInHierarchy";

    /** Method name of {@code CPartForm.set_drawOrder(float)}. */
    public static final String SET_RAW_DRAW_ORDER_METHOD = "set_drawOrder";

    /** Single-float setter JVM descriptor. */
    public static final String SET_FLOAT_DESCRIPTOR = "(F)V";

    /** Method name of {@code *SourceSet.add(entry, int)}. */
    public static final String SET_ADD_METHOD = "add";

    /** Method name of {@code *SourceSet.remove(entry)}. */
    public static final String SET_REMOVE_METHOD = "remove";

    /** Method name of {@code *SourceSet.removeAt(int)}. */
    public static final String SET_REMOVE_AT_METHOD = "removeAt";

    /** Method name of {@code *SourceSet.clear()}. */
    public static final String SET_CLEAR_METHOD = "clear";

    /** JVM descriptor of {@code CDrawableSourceSet.add(ACDrawableSource, int)}. */
    public static final String DRAWABLE_SET_ADD_DESCRIPTOR = "(L" + AC_DRAWABLE_SOURCE_OWNER + ";I)V";

    /** JVM descriptor of {@code CDrawableSourceSet.remove(ACDrawableSource)}. */
    public static final String DRAWABLE_SET_REMOVE_DESCRIPTOR = "(L" + AC_DRAWABLE_SOURCE_OWNER + ";)V";

    /** JVM descriptor of {@code CDeformerSourceSet.add(ACDeformerSource, int)}. */
    public static final String DEFORMER_SET_ADD_DESCRIPTOR = "(L" + AC_DEFORMER_SOURCE_OWNER + ";I)V";

    /** JVM descriptor of {@code CDeformerSourceSet.remove(ACDeformerSource)}. */
    public static final String DEFORMER_SET_REMOVE_DESCRIPTOR = "(L" + AC_DEFORMER_SOURCE_OWNER + ";)V";

    /** JVM descriptor of {@code CAffecterSourceSet.add(ACAffecterSource, int)}. */
    public static final String AFFECTER_SET_ADD_DESCRIPTOR =
            "(Lcom/live2d/cubism/doc/model/affecter/ACAffecterSource;I)V";

    /** JVM descriptor of {@code CAffecterSourceSet.remove(ACAffecterSource)}. */
    public static final String AFFECTER_SET_REMOVE_DESCRIPTOR =
            "(Lcom/live2d/cubism/doc/model/affecter/ACAffecterSource;)V";

    /** JVM descriptor of {@code CPartSourceSet.add(CPartSource, int)}. */
    public static final String PART_SET_ADD_DESCRIPTOR = "(L" + PART_SOURCE_OWNER + ";I)V";

    /** JVM descriptor of {@code CPartSourceSet.remove(CPartSource)}. */
    public static final String PART_SET_REMOVE_DESCRIPTOR = "(L" + PART_SOURCE_OWNER + ";)V";

    /** JVM descriptor of {@code CAliasSourceSet.add(CAliasSource, int)}. */
    public static final String ALIAS_SET_ADD_DESCRIPTOR = OptimizationDeformHostNames.aliasSetAddDescriptorDefault();

    /** JVM descriptor of {@code CAliasSourceSet.remove(CAliasSource)}. */
    public static final String ALIAS_SET_REMOVE_DESCRIPTOR =
            OptimizationDeformHostNames.aliasSetRemoveDescriptorDefault();

    /** Set of host owners whose woven hooks maintain {@code topologyMutationEpoch}. */
    static final Set<String> TOPOLOGY_HOOK_OWNERS = Set.of(
            ACFORM_OWNER,
            AC_CONTROLLABLE_SOURCE_OWNER,
            AC_DEFORMER_SOURCE_OWNER,
            AC_DRAWABLE_SOURCE_OWNER,
            MODEL_OWNER,
            MODEL_SOURCE_OWNER,
            PART_OWNER,
            PART_SOURCE_OWNER,
            PART_FORM_OWNER,
            GLUE_SOURCE_OWNER,
            DRAWABLE_SOURCE_SET_OWNER,
            DEFORMER_SOURCE_SET_OWNER,
            AFFECTER_SOURCE_SET_OWNER,
            PART_SOURCE_SET_OWNER,
            ALIAS_SOURCE_SET_OWNER);

    /** Returns whether {@code owner} contributes to topology/visibility epoch gating. */
    static boolean isTopologyHookOwner(final String owner) {
        return TOPOLOGY_HOOK_OWNERS.contains(owner);
    }

    /** Set of host owners whose woven hooks maintain {@code localDeformerEpoch}. */
    static final Set<String> DEFORMER_EPOCH_HOOK_OWNERS = Set.of(
            ACFORM_OWNER, AC_PARAMETER_CONTROLLABLE_OWNER, AC_DEFORMER_OWNER, WARP_DEFORMER_OWNER, ROT_DEFORMER_OWNER);

    /** Returns whether {@code owner} contributes to deformer local epoch gating. */
    static boolean isDeformerEpochHookOwner(final String owner) {
        return DEFORMER_EPOCH_HOOK_OWNERS.contains(owner);
    }

    /** Host internal name for {@code CGlue}. */
    public static final String GLUE_OWNER = "com/live2d/cubism/doc/model/affecter/glue/CGlue";

    /** Host internal name for {@code CGlueForm}. */
    public static final String GLUE_FORM_OWNER = "com/live2d/cubism/doc/model/affecter/glue/CGlueForm";

    /** JVM descriptor accepting {@code CGlueForm}. */
    public static final String GLUE_FORM_PARAM_DESCRIPTOR = "(L" + GLUE_FORM_OWNER + ";)V";

    /** Method name of {@code CGlue.setTargetArtMeshA}. */
    public static final String SET_TARGET_ARTMESH_A_METHOD = "setTargetArtMeshA";

    /** Method name of {@code CGlue.setTargetArtMeshB}. */
    public static final String SET_TARGET_ARTMESH_B_METHOD = "setTargetArtMeshB";

    /** JVM descriptor accepting {@code CArtMeshSource}. */
    public static final String ART_MESH_SOURCE_PARAM_DESCRIPTOR = "(L" + ART_MESH_SOURCE_OWNER + ";)V";

    /** Method name of {@code CGlueSource.setWeights}. */
    public static final String SET_WEIGHTS_METHOD = "setWeights";

    /** JVM descriptor accepting {@code float[]}. */
    public static final String SET_FLOAT_ARRAY_DESCRIPTOR = "([F)V";

    /** Method name of {@code CGlueSource.setBindVertexUids}. */
    public static final String SET_BIND_VERTEX_UIDS_METHOD = "setBindVertexUids";

    /** JVM descriptor accepting {@code long[]}. */
    public static final String SET_LONG_ARRAY_DESCRIPTOR = "([J)V";

    /** Method name of {@code CGlueSource.addBindVertex_forMeshEditor}. */
    public static final String ADD_BIND_VERTEX_METHOD = "addBindVertex_forMeshEditor";

    /** JVM descriptor of {@code CGlueSource.addBindVertex_forMeshEditor}. */
    public static final String ADD_BIND_VERTEX_DESCRIPTOR =
            "(L" + ART_MESH_SOURCE_OWNER + ";JFL" + ART_MESH_SOURCE_OWNER + ";JF)V";

    /** Method name of {@code CGlueSource.removeBindVertex_forMeshEditor}. */
    public static final String REMOVE_BIND_VERTEX_METHOD = "removeBindVertex_forMeshEditor";

    /** JVM descriptor of {@code CGlueSource.removeBindVertex_forMeshEditor}. */
    public static final String REMOVE_BIND_VERTEX_DESCRIPTOR =
            "(L" + ART_MESH_SOURCE_OWNER + ";JL" + ART_MESH_SOURCE_OWNER + ";J)V";

    /** Method name of {@code CGlueSource.resetAffects}. */
    public static final String RESET_AFFECTS_METHOD = "resetAffects";

    /** Method name of {@code CGlueSource.reinitInstance}. */
    public static final String REINIT_INSTANCE_METHOD = "reinitInstance";

    /** JVM descriptor accepting {@code ACParameterControllable}. */
    public static final String CONTROLLABLE_PARAM_DESCRIPTOR = "(L" + AC_PARAMETER_CONTROLLABLE_OWNER + ";)V";

    /** Method name of {@code CGlueForm.setIntensity}. */
    public static final String SET_INTENSITY_METHOD = "setIntensity";

    /** Method name of {@code CGlueForm.blend}. */
    public static final String GLUE_FORM_BLEND_METHOD = "blend";

    /** JVM descriptor of {@code CGlueForm.blend(IBlendable, float)}. */
    public static final String GLUE_FORM_BLEND_DESCRIPTOR = "(Lcom/live2d/core/IBlendable;F)V";

    /** Method name of {@code CGlueForm.interpolate}. */
    public static final String GLUE_FORM_INTERPOLATE_METHOD = "interpolate";

    /** JVM descriptor of {@code CGlueForm.interpolate(KeyformGridSource, List)}. */
    public static final String GLUE_FORM_INTERPOLATE_DESCRIPTOR =
            "(Lcom/live2d/cubism/doc/model/interpolator/KeyformGridSource;Ljava/util/List;)V";

    /** Set of host owners whose woven hooks maintain {@code localGlueEpoch}. */
    static final Set<String> GLUE_EPOCH_HOOK_OWNERS =
            Set.of(ACFORM_OWNER, GLUE_OWNER, GLUE_SOURCE_OWNER, GLUE_FORM_OWNER);

    /** Returns whether {@code owner} contributes to glue local epoch gating. */
    static boolean isGlueEpochHookOwner(final String owner) {
        return GLUE_EPOCH_HOOK_OWNERS.contains(owner);
    }

    /** Host internal name for Cubism 5.3+ Bezier drag helper {@code extension/a/d}. */
    public static final String EXTENSION_BEZIER_EVAL_OWNER =
            OptimizationDeformHostNames.extensionBezierEvalOwnerDefault();

    /** Host internal name for Cubism 5.3+ Bezier surface math {@code extension/a/f}. */
    public static final String EXTENSION_BEZIER_MATH_OWNER =
            OptimizationDeformHostNames.extensionBezierMathOwnerDefault();

    /** Method name of {@code extension.a.d} control-point drag batch evaluator and {@code extension.a.f} solvers. */
    public static final String EXTENSION_METHOD_A = OptimizationDeformHostNames.EXTENSION_METHOD_A;

    /** Method descriptor of {@code extension.a.d.a(d, i, i, int, int, float[])}. */
    public static final String EXTENSION_BEZIER_DRAG_EVAL_DESCRIPTOR =
            OptimizationDeformHostNames.extensionBezierDragEvalDescriptor1Default()
                    + OptimizationDeformHostNames.extensionBezierDragEvalDescriptor2Default()
                    + OptimizationDeformHostNames.extensionBezierDragEvalDescriptor2Default()
                    + "II[F)Ljava/util/List;";

    /** Method descriptor of {@code extension.a.f.a(c, c, c, c, float, float)}. */
    public static final String EXTENSION_COONS_EVAL_DESCRIPTOR =
            OptimizationDeformHostNames.extensionCoonsEvalDescriptor1Default()
                    + OptimizationDeformHostNames.extensionCoonsEvalDescriptor2Default()
                    + OptimizationDeformHostNames.extensionCoonsEvalDescriptor2Default()
                    + OptimizationDeformHostNames.extensionCoonsEvalDescriptor2Default()
                    + "FF)Lcom/live2d/graphics3d/type/GVector2;";

    /** Method descriptor of {@code extension.a.f.a(c, c, c, c, GVector2, float, float)}. */
    public static final String EXTENSION_COONS_INVERT_DESCRIPTOR =
            OptimizationDeformHostNames.extensionCoonsInvertDescriptor1Default()
                    + OptimizationDeformHostNames.extensionCoonsInvertDescriptor2Default()
                    + OptimizationDeformHostNames.extensionCoonsInvertDescriptor2Default()
                    + OptimizationDeformHostNames.extensionCoonsInvertDescriptor2Default()
                    + "Lcom/live2d/graphics3d/type/GVector2;"
                    + OptimizationDeformHostNames.extensionCoonsInvertDescriptor3Default();

    /** Method descriptor of {@code extension.a.f.a(float[], int, int, float, float)}. */
    public static final String EXTENSION_BICUBIC_EVAL_DESCRIPTOR = "([FIIFF)Lcom/live2d/graphics3d/type/GVector2;";

    /** Method descriptor of {@code extension.a.f.a(float[], int, int)}. */
    public static final String EXTENSION_SPLINE_LINES_DESCRIPTOR = "([FII)Ljava/util/List;";

    /** Method name of {@code ACForm.setUpdated}. */
    public static final String SET_UPDATED_METHOD = "setUpdated";

    /** JVM descriptor of {@code ACForm.setUpdated}. */
    public static final String SET_UPDATED_DESCRIPTOR = "()V";

    /** JVM descriptor of {@code ACForm/Keyform reinit(ICopyable, a)}. */
    public static final String KEYFORM_REINIT_DESCRIPTOR = OptimizationCommonHostNames.KEYFORM_REINIT_DESCRIPTOR;

    /** Host internal name for {@code KeyformBindingSource}. */
    public static final String KEYFORM_BINDING_SOURCE_OWNER =
            "com/live2d/cubism/doc/model/interpolator/KeyformBindingSource";

    /** Host internal name for {@code KeyformGridSource}. */
    public static final String KEYFORM_GRID_SOURCE_OWNER = "com/live2d/cubism/doc/model/interpolator/KeyformGridSource";

    /** Host internal name for {@code ParameterKeySearchType}. */
    public static final String PARAMETER_KEY_SEARCH_TYPE_OWNER =
            "com/live2d/cubism/doc/model/interpolator/ParameterKeySearchType";

    /** Host internal name for {@code KeyformOnGrid}. */
    public static final String KEYFORM_ON_GRID_OWNER = "com/live2d/cubism/doc/model/interpolator/KeyformOnGrid";

    /** Method name of {@code KeyformBindingSource.getKeyIndicesInRange}. */
    public static final String GET_KEY_INDICES_IN_RANGE_METHOD = "getKeyIndicesInRange";

    /** JVM descriptor of {@code KeyformBindingSource.getKeyIndicesInRange}. */
    public static final String GET_KEY_INDICES_IN_RANGE_DESCRIPTOR = "()Ljava/util/List;";

    /** Method name of {@code KeyformBindingSource.setKeys}. */
    public static final String SET_KEYS_METHOD = "setKeys";

    /** JVM descriptor of {@code KeyformBindingSource.setKeys}. */
    public static final String SET_KEYS_DESCRIPTOR = "(Ljava/util/List;)V";

    /** Method name of {@code KeyformGridSource.findKeyform}. */
    public static final String FIND_KEYFORM_METHOD = "findKeyform";

    /** JVM descriptor of {@code KeyformGridSource.findKeyform(CParameterSet)}. */
    public static final String FIND_KEYFORM_DEFAULT_DESCRIPTOR =
            "(Lcom/live2d/cubism/doc/model/param/CParameterSet;)L" + KEYFORM_ON_GRID_OWNER + ";";

    /** JVM descriptor of {@code KeyformGridSource.findKeyform(CParameterSet, ParameterKeySearchType)}. */
    public static final String FIND_KEYFORM_SEARCH_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/param/CParameterSet;L"
            + PARAMETER_KEY_SEARCH_TYPE_OWNER
            + ";)L"
            + KEYFORM_ON_GRID_OWNER
            + ";";

    /** Exact mutator method names and descriptors on {@code KeyformGridSource}. */
    public static final Map<String, String> KEYFORM_GRID_MUTATOR_DESCRIPTORS = Map.ofEntries(
            Map.entry(REINIT_METHOD, KEYFORM_REINIT_DESCRIPTOR),
            Map.entry("reverseKeyformsOnParameter", "(Lcom/live2d/type/CParameterGuid;)V"),
            Map.entry(
                    "rearrangeKeyformsOnParameter",
                    "(Lcom/live2d/type/CParameterGuid;Ljava/util/List;Ljava/util/List;)V"),
            Map.entry(
                    "changeKeyformsOnParameter", "(Lcom/live2d/type/CParameterGuid;Lcom/live2d/type/CParameterGuid;)V"),
            Map.entry(
                    "addKey_internal",
                    "(FLcom/live2d/type/CParameterGuid;Lcom/live2d/cubism/doc/model/interpolator/extendedInterpolation/CExtendedInterpolationExtension;)V"),
            Map.entry("removeKey", "(FLcom/live2d/type/CParameterGuid;)V"),
            Map.entry("importCubism21", OptimizationCommonHostNames.KEYFORM_GRID_MUTATOR_DESCRIPTORS),
            Map.entry("import", "(Lcom/live2d/cubism/doc/model/CModelSource;Ljava/util/List;Ljava/util/List;)V"),
            Map.entry("addKeyformBinding", "(L" + KEYFORM_BINDING_SOURCE_OWNER + ";)V"),
            Map.entry("deserialize", "(Lorg/jdom/Element;Lcom/live2d/serialize/XmlReader;)V"));

    /** Reviewed overlay method names on {@code J} across 5.0.x builds. */
    public static final Set<String> LEGACY_OVERLAY_METHODS = OptimizationDeformHostNames.legacyOverlayMethodValues();

    /** Reviewed overlay descriptor on {@code J} in 5.0.x builds. */
    public static final String LEGACY_OVERLAY_DESCRIPTOR = "()V";

    /** Reviewed overlay method name on {@code K$b} in 5.1+ builds. */
    public static final String OVERLAY_HELPER_METHOD = OptimizationDeformHostNames.OVERLAY_HELPER_METHOD;

    /** Reviewed overlay descriptor on {@code K$b} in 5.1+ builds. */
    public static final String OVERLAY_HELPER_DESCRIPTOR = "(Lcom/live2d/cubism/doc/model/deformer/ACDeformer;"
            + "Lcom/live2d/graphics3d/sceneGraph/GSceneGraph;"
            + "ZZ"
            + "Lcom/live2d/cubism/setting/AppSetting$RotationDeformer$Mode;"
            + OptimizationDeformHostNames.OVERLAY_HELPER_DESCRIPTOR
            + "Lkotlin/jvm/functions/Function1;)V";

    /** Reviewed {@code updateModel} method name on {@code aj..ay} updater classes. */
    public static final String UPDATE_MODEL_METHOD = OptimizationDeformHostNames.UPDATE_MODEL_METHOD;

    /** Table value id naming the overlay loop owner. */
    static final String OVERLAY_OWNER_VALUE = "overlayOwner";

    /** Table value id naming the selection-draw view owner. */
    static final String OVERLAY_VIEW_OWNER_VALUE = "overlayViewOwner";

    /** Table value id naming the overlay loop descriptor. */
    static final String OVERLAY_METHOD_DESCRIPTOR_VALUE = "overlayMethodDescriptor";

    /** Table flag id stating whether the generation hosts the legacy overlay model. */
    static final String LEGACY_OVERLAY_MODEL_FLAG = "legacyOverlayModel";

    /** Table flag id stating whether the generation exposes the subset affecter update. */
    static final String SUPPORTS_SUBSET_AFFECTERS_FLAG = "supportsSubsetAffecters";

    /** Table value id naming the action pack owner. */
    static final String ACTION_PACK_OWNER_VALUE = "actionPackOwner";

    /** Table value id naming the action pack base owner. */
    static final String ACTION_PACK_BASE_OWNER_VALUE = "actionPackBaseOwner";

    /** Table value id naming the {@code CDeformerGuid} companion. */
    static final String DEFORMER_GUID_COMPANION_OWNER_VALUE = "deformerGuidCompanionOwner";

    /** Table value id naming the {@code CoordType} companion. */
    static final String COORD_TYPE_COMPANION_OWNER_VALUE = "coordTypeCompanionOwner";

    /** Table value id naming the {@code KeyFormMorphTarget} companion. */
    static final String KEYFORM_MORPH_COMPANION_OWNER_VALUE = "keyformMorphCompanionOwner";

    /** Table value id naming the copy information holder owner. */
    static final String COPY_INFO_OWNER_VALUE = "copyInfoOwner";

    /** Table value id naming the copy mode enum owner. */
    static final String COPY_MODE_OWNER_VALUE = "copyModeOwner";

    /** Table value id naming the host utility {@code util.B}. */
    static final String UTIL_B_OWNER_VALUE = "utilBOwner";

    /** Table value id naming the canvas-to-local transform interface. */
    static final String TRANSFORM_INTERFACE_OWNER_VALUE = "transformInterfaceOwner";

    /** Table value id naming the warp deformer helper {@code warp.o}. */
    static final String WARP_O_OWNER_VALUE = "warpOOwner";

    /** Table value id naming the form animation holder {@code formAnimation.t}. */
    static final String FORM_ANIM_T_OWNER_VALUE = "formAnimTOwner";

    /** Table value id naming the morph target helper {@code morphTarget.C}. */
    static final String MORPH_C_OWNER_VALUE = "morphCOwner";

    /** Table value id naming the morph target helper {@code morphTarget.y}. */
    static final String MORPH_Y_OWNER_VALUE = "morphYOwner";

    /** Table value id naming the morph target helper {@code morphTarget.x}. */
    static final String MORPH_X_OWNER_VALUE = "morphXOwner";

    /** Table value id naming the conflict polygon owner. */
    static final String CONFLICT_POLY_OWNER_VALUE = "conflictPolyOwner";

    /** Table value id naming the rotation helper {@code CRotationDeformer$a}. */
    static final String ROT_HELPER_OWNER_VALUE = "rotHelperOwner";

    /** Table value id naming the sorting-layer enum owner. */
    static final String SORTING_LAYER_OWNER_VALUE = "sortingLayerOwner";

    /** Table value id naming the sorting-layer enum value owner. */
    static final String SORTING_LAYER_VALUE_OWNER_VALUE = "sortingLayerValueOwner";

    /** Table value id naming the base mesh owner. */
    static final String MESH_BASE_OWNER_VALUE = "meshBaseOwner";

    /** Table value id naming the float GPU buffer owner. */
    static final String FLOAT_BUFFER_OWNER_VALUE = "floatBufferOwner";

    /** Table value id naming the int GPU buffer owner. */
    static final String INT_BUFFER_OWNER_VALUE = "intBufferOwner";

    /** Table value id naming the {@code CColor} companion. */
    static final String CCOLOR_COMPANION_OWNER_VALUE = "ccolorCompanionOwner";

    /** Table value id naming the host debug gate owner. */
    static final String DEBUG_FLAG_OWNER_VALUE = "debugFlagOwner";

    private static final Map<String, List<String>> REVIEWED_TABLES = TargetClassTable.load(TARGET_TABLE);

    /**
     * Reviewed value ids backed by a compile-time owner constant of this family.
     *
     * <p>Other hooks quote these owners inside constant descriptors, so the table cannot drive
     * those descriptors directly. Every remaining value id lives only in the table and reaches
     * the hook through {@link #hostValue(String, String)}.</p>
     */
    private static final Map<String, String> PINNED_HOST_VALUES = Map.ofEntries(
            Map.entry(COPY_INFO_OWNER_VALUE, COPY_INFO_OWNER),
            Map.entry(COPY_MODE_OWNER_VALUE, COPY_MODE_OWNER),
            Map.entry(TRANSFORM_INTERFACE_OWNER_VALUE, TRANSFORM_INTERFACE_OWNER),
            Map.entry(ROT_HELPER_OWNER_VALUE, ROT_HELPER_OWNER),
            Map.entry(SORTING_LAYER_OWNER_VALUE, SORTING_LAYER_OWNER),
            Map.entry(SORTING_LAYER_VALUE_OWNER_VALUE, SORTING_LAYER_VALUE_OWNER),
            Map.entry(MESH_BASE_OWNER_VALUE, MESH_BASE_OWNER),
            Map.entry(FLOAT_BUFFER_OWNER_VALUE, FLOAT_BUFFER_OWNER),
            Map.entry(INT_BUFFER_OWNER_VALUE, INT_BUFFER_OWNER),
            Map.entry(CCOLOR_COMPANION_OWNER_VALUE, CCOLOR_COMPANION_OWNER),
            Map.entry(DEBUG_FLAG_OWNER_VALUE, DEBUG_FLAG_OWNER));

    static {
        verifyReviewedTable();
    }

    /**
     * Returns one reviewed table value for an admitted generation.
     *
     * @param cubismVersion reviewed Cubism version
     * @param id table value id this record declares
     * @return the reviewed value
     */
    static String hostValue(final String cubismVersion, final String id) {
        return TargetClassTable.value(TARGET_TABLE, cubismVersion, id);
    }

    /**
     * Returns one reviewed behavioural flag for an admitted generation.
     *
     * @param cubismVersion reviewed Cubism version
     * @param id table flag id this record declares
     * @return the reviewed flag
     */
    static boolean hostFlag(final String cubismVersion, final String id) {
        return TargetClassTable.flag(TARGET_TABLE, cubismVersion, id);
    }

    /**
     * Proves that every reviewed table block agrees with this family's owner constants.
     *
     * <p>Other hooks in this family quote some owners inside compile-time descriptors, so the
     * table cannot drive those descriptors directly. This check keeps one reviewed statement: a
     * table block that disagrees with a constant refuses the family instead of weaving a stale
     * descriptor. The overlay shape must also stay consistent, because the loop owner, its
     * descriptor, and the subset affecter support follow the same host generation.</p>
     */
    private static void verifyReviewedTable() {
        for (final String cubismVersion : REVIEWED_TABLES.keySet()) {
            final Map<String, String> values = TargetClassTable.values(TARGET_TABLE, cubismVersion);
            for (final Map.Entry<String, String> pinned : PINNED_HOST_VALUES.entrySet()) {
                final String declared = values.get(pinned.getKey());
                if (!pinned.getValue().equals(declared)) {
                    throw new IllegalStateException("target class table '" + TARGET_TABLE + "' declares '"
                            + pinned.getKey() + "' as " + declared + " but the owner constant is "
                            + pinned.getValue() + " for version " + cubismVersion);
                }
            }
            final boolean legacyOverlayModel = hostFlag(cubismVersion, LEGACY_OVERLAY_MODEL_FLAG);
            final boolean subsetAffecters = hostFlag(cubismVersion, SUPPORTS_SUBSET_AFFECTERS_FLAG);
            final boolean overlayOwnerReviewed = (legacyOverlayModel ? LEGACY_OVERLAY_VIEW_OWNER : OVERLAY_HELPER_OWNER)
                    .equals(values.get(OVERLAY_OWNER_VALUE));
            final boolean viewOwnerReviewed = (legacyOverlayModel ? LEGACY_OVERLAY_VIEW_OWNER : OVERLAY_VIEW_OWNER)
                    .equals(values.get(OVERLAY_VIEW_OWNER_VALUE));
            final boolean descriptorReviewed = (legacyOverlayModel
                            ? LEGACY_OVERLAY_DESCRIPTOR
                            : OVERLAY_HELPER_DESCRIPTOR)
                    .equals(values.get(OVERLAY_METHOD_DESCRIPTOR_VALUE));
            if (!overlayOwnerReviewed
                    || !viewOwnerReviewed
                    || !descriptorReviewed
                    || (legacyOverlayModel && subsetAffecters)) {
                throw new IllegalStateException("target class table '" + TARGET_TABLE
                        + "' declares an inconsistent overlay shape for version " + cubismVersion);
            }
        }
    }

    /**
     * Creates a new {@code WarpDeformEditTarget} instance.
     *
     * @param digest the digest
     * @param version the version
     * @param targetClasses the target classes
     */
    public WarpDeformEditTarget {
        Objects.requireNonNull(digest, "digest");
        Objects.requireNonNull(version, "version");
        targetClasses = List.copyOf(Objects.requireNonNull(targetClasses, "targetClasses"));
    }

    /**
     * Returns the reviewed {@code updater} internal class name for this artifact version.
     *
     * @return the updater owner
     */
    public String updaterOwner() {
        return modelUpdateRow().updater();
    }

    /**
     * Returns the reviewed {@code updateCore} JVM descriptor on {@code updater} (disjoint from {@code ModelUpdateSkip}).
     *
     * @return the core update descriptor
     */
    public String coreUpdateDescriptor() {
        final ModelUpdateTargetTable.Row row = modelUpdateRow();
        return "(Lcom/live2d/cubism/doc/model/CModel;Ljava/util/List;L"
                + row.updateContext()
                + ";Lcom/live2d/cubism/view/context/CEViewContext;L"
                + row.contextParam()
                + ";)V";
    }

    /**
     * Returns the reviewed {@code updateArtMeshAppearance} JVM descriptor on {@code updater}.
     *
     * @return the art mesh appearance descriptor
     */
    public String artMeshAppearanceDescriptor() {
        final ModelUpdateTargetTable.Row row = modelUpdateRow();
        return "(Lcom/live2d/cubism/doc/model/drawable/artMesh/CArtMesh;Lcom/live2d/cubism/doc/model/CModel;L"
                + row.updateContext()
                + ";Lcom/live2d/cubism/doc/modeling/CModelingDocument;)V";
    }

    /**
     * Returns the reviewed overlay loop owner internal name for this artifact version.
     *
     * @return the overlay owner
     */
    public String overlayOwner() {
        return hostValue(version, OVERLAY_OWNER_VALUE);
    }

    /**
     * Returns the reviewed overlay loop method descriptor for this artifact version.
     *
     * @return the overlay method descriptor
     */
    public String overlayMethodDescriptor() {
        return hostValue(version, OVERLAY_METHOD_DESCRIPTOR_VALUE);
    }

    private ModelUpdateTargetTable.Row modelUpdateRow() {
        ModelUpdateTargetTable.Row versionMatch = null;
        for (final ModelUpdateTargetTable.Row row : ModelUpdateTargetTable.all()) {
            if (row.digest().equals(digest)) {
                return row;
            }
            if (row.version().equals(version)) {
                versionMatch = row;
            }
        }
        if (versionMatch != null) {
            return versionMatch;
        }
        throw new IllegalStateException("no model-update row for version " + version);
    }

    /**
     * Resolves a reviewed target descriptor from an official Cubism artifact digest.
     *
     * @param digest host JAR artifact digest
     * @return resolved target metadata, or empty when the artifact is unreviewed
     */
    public static Optional<WarpDeformEditTarget> of(final HostArtifactDigest digest) {
        Objects.requireNonNull(digest, "digest");
        return ReviewedHostArtifacts.cubismVersionOf(digest)
                .filter(REVIEWED_TABLES::containsKey)
                .map(version -> new WarpDeformEditTarget(digest, version, REVIEWED_TABLES.get(version)));
    }

    /**
     * Resolves the reviewed contract for a host that declares {@code cubismVersion}.
     *
     * @param cubismVersion exact reviewed Cubism version string
     * @return the contract of that generation, or empty when this family has no reviewed target
     * @throws NullPointerException when {@code cubismVersion} is null
     */
    public static Optional<WarpDeformEditTarget> forReviewedVersion(final String cubismVersion) {
        return ReviewedHostArtifacts.forReviewedVersion(cubismVersion, WarpDeformEditTarget::of);
    }

    /**
     * Returns every reviewed artifact target descriptor in canonical order.
     *
     * @return immutable list of reviewed targets
     */
    public static List<WarpDeformEditTarget> all() {
        return ReviewedHostArtifacts.allReviewed(WarpDeformEditTarget::of);
    }
}
