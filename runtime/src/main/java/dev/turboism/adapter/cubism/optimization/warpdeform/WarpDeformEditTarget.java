package dev.turboism.adapter.cubism.optimization.warpdeform;

import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformHostDescriptors;
import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformTargetTable;
import dev.turboism.mapping.verification.ModelUpdateTargetTable;
import dev.turboism.mapping.verification.contract.HostArtifactDigest;
import dev.turboism.mapping.verification.contract.ReviewedHostArtifacts;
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

    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#TARGET_TABLE}. */
    public static final String TARGET_TABLE = WarpDeformHostDescriptors.TARGET_TABLE;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ENABLE_PROPERTY}. */
    public static final String ENABLE_PROPERTY = WarpDeformHostDescriptors.ENABLE_PROPERTY;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#AC_PARAMETER_CONTROLLABLE_OWNER}. */
    public static final String AC_PARAMETER_CONTROLLABLE_OWNER =
            WarpDeformHostDescriptors.AC_PARAMETER_CONTROLLABLE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#AC_DEFORMER_OWNER}. */
    public static final String AC_DEFORMER_OWNER = WarpDeformHostDescriptors.AC_DEFORMER_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#WARP_FORM_OWNER}. */
    public static final String WARP_FORM_OWNER = WarpDeformHostDescriptors.WARP_FORM_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#WARP_DEFORMER_OWNER}. */
    public static final String WARP_DEFORMER_OWNER = WarpDeformHostDescriptors.WARP_DEFORMER_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#WARP_SOURCE_OWNER}. */
    public static final String WARP_SOURCE_OWNER = WarpDeformHostDescriptors.WARP_SOURCE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ROT_FORM_OWNER}. */
    public static final String ROT_FORM_OWNER = WarpDeformHostDescriptors.ROT_FORM_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ROT_DEFORMER_OWNER}. */
    public static final String ROT_DEFORMER_OWNER = WarpDeformHostDescriptors.ROT_DEFORMER_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ROT_HELPER_OWNER}. */
    public static final String ROT_HELPER_OWNER = WarpDeformHostDescriptors.ROT_HELPER_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SIMPLE_GRID_OWNER}. */
    public static final String SIMPLE_GRID_OWNER = WarpDeformHostDescriptors.SIMPLE_GRID_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GRID_TRANSFORM_OWNER}. */
    public static final String GRID_TRANSFORM_OWNER = WarpDeformHostDescriptors.GRID_TRANSFORM_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#RECTANGLE_GRID_OWNER}. */
    public static final String RECTANGLE_GRID_OWNER = WarpDeformHostDescriptors.RECTANGLE_GRID_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#BEZIER_GRID_OWNER}. */
    public static final String BEZIER_GRID_OWNER = WarpDeformHostDescriptors.BEZIER_GRID_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#BEZIER_PT_OWNER}. */
    public static final String BEZIER_PT_OWNER = WarpDeformHostDescriptors.BEZIER_PT_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#WARP_DRAW_OWNER}. */
    public static final String WARP_DRAW_OWNER = WarpDeformHostDescriptors.WARP_DRAW_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#WARP_SELECTION_OWNER}. */
    public static final String WARP_SELECTION_OWNER = WarpDeformHostDescriptors.WARP_SELECTION_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#WARP_POINT_REF_OWNER}. */
    public static final String WARP_POINT_REF_OWNER = WarpDeformHostDescriptors.WARP_POINT_REF_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#POINT_SELECTOR_OWNER}. */
    public static final String POINT_SELECTOR_OWNER = WarpDeformHostDescriptors.POINT_SELECTOR_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GRECTF_OWNER}. */
    public static final String GRECTF_OWNER = WarpDeformHostDescriptors.GRECTF_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GVECTOR2_OWNER}. */
    public static final String GVECTOR2_OWNER = WarpDeformHostDescriptors.GVECTOR2_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GVECTOR3_OWNER}. */
    public static final String GVECTOR3_OWNER = WarpDeformHostDescriptors.GVECTOR3_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GENTITY_OWNER}. */
    public static final String GENTITY_OWNER = WarpDeformHostDescriptors.GENTITY_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SIMPLE_MESH_ENTITY_OWNER}. */
    public static final String SIMPLE_MESH_ENTITY_OWNER = WarpDeformHostDescriptors.SIMPLE_MESH_ENTITY_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SIMPLE_LINES_ENTITY_OWNER}. */
    public static final String SIMPLE_LINES_ENTITY_OWNER = WarpDeformHostDescriptors.SIMPLE_LINES_ENTITY_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SIMPLE_POINTS_ENTITY_OWNER}. */
    public static final String SIMPLE_POINTS_ENTITY_OWNER = WarpDeformHostDescriptors.SIMPLE_POINTS_ENTITY_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GTRANSFORM_OWNER}. */
    public static final String GTRANSFORM_OWNER = WarpDeformHostDescriptors.GTRANSFORM_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GMESH_CONTAINER_OWNER}. */
    public static final String GMESH_CONTAINER_OWNER = WarpDeformHostDescriptors.GMESH_CONTAINER_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GMESH_RENDERER_OWNER}. */
    public static final String GMESH_RENDERER_OWNER = WarpDeformHostDescriptors.GMESH_RENDERER_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GLINE_RENDERER_OWNER}. */
    public static final String GLINE_RENDERER_OWNER = WarpDeformHostDescriptors.GLINE_RENDERER_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GPOINT_RENDERER_OWNER}. */
    public static final String GPOINT_RENDERER_OWNER = WarpDeformHostDescriptors.GPOINT_RENDERER_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#RENDERER_OWNER}. */
    public static final String RENDERER_OWNER = WarpDeformHostDescriptors.RENDERER_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SORTING_LAYER_OWNER}. */
    public static final String SORTING_LAYER_OWNER = WarpDeformHostDescriptors.SORTING_LAYER_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SORTING_LAYER_VALUE_OWNER}. */
    public static final String SORTING_LAYER_VALUE_OWNER = WarpDeformHostDescriptors.SORTING_LAYER_VALUE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#MESH_BASE_OWNER}. */
    public static final String MESH_BASE_OWNER = WarpDeformHostDescriptors.MESH_BASE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GMESH2_OWNER}. */
    public static final String GMESH2_OWNER = WarpDeformHostDescriptors.GMESH2_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#FLOAT_BUFFER_OWNER}. */
    public static final String FLOAT_BUFFER_OWNER = WarpDeformHostDescriptors.FLOAT_BUFFER_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#INT_BUFFER_OWNER}. */
    public static final String INT_BUFFER_OWNER = WarpDeformHostDescriptors.INT_BUFFER_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GMATERIAL_OWNER}. */
    public static final String GMATERIAL_OWNER = WarpDeformHostDescriptors.GMATERIAL_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#CCOLOR_OWNER}. */
    public static final String CCOLOR_OWNER = WarpDeformHostDescriptors.CCOLOR_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#CCOLOR_COMPANION_OWNER}. */
    public static final String CCOLOR_COMPANION_OWNER = WarpDeformHostDescriptors.CCOLOR_COMPANION_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#CARRAY_LIST_OWNER}. */
    public static final String CARRAY_LIST_OWNER = WarpDeformHostDescriptors.CARRAY_LIST_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#TRANSFORM_INTERFACE_OWNER}. */
    public static final String TRANSFORM_INTERFACE_OWNER = WarpDeformHostDescriptors.TRANSFORM_INTERFACE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#COPY_INFO_OWNER}. */
    public static final String COPY_INFO_OWNER = WarpDeformHostDescriptors.COPY_INFO_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#COPY_MODE_OWNER}. */
    public static final String COPY_MODE_OWNER = WarpDeformHostDescriptors.COPY_MODE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#LEGACY_SIMPLE_GRID_OWNER}. */
    public static final String LEGACY_SIMPLE_GRID_OWNER = WarpDeformHostDescriptors.LEGACY_SIMPLE_GRID_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DEBUG_FLAG_OWNER}. */
    public static final String DEBUG_FLAG_OWNER = WarpDeformHostDescriptors.DEBUG_FLAG_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ACTION_PACKAGE_PREFIX}. */
    public static final String ACTION_PACKAGE_PREFIX = WarpDeformHostDescriptors.ACTION_PACKAGE_PREFIX;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#REINIT_METHOD}. */
    public static final String REINIT_METHOD = WarpDeformHostDescriptors.REINIT_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#REINIT_DESCRIPTOR}. */
    public static final String REINIT_DESCRIPTOR = WarpDeformHostDescriptors.REINIT_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#FORM_IS_INSIDE_METHOD}. */
    public static final String FORM_IS_INSIDE_METHOD = WarpDeformHostDescriptors.FORM_IS_INSIDE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#FORM_IS_INSIDE_DESCRIPTOR}. */
    public static final String FORM_IS_INSIDE_DESCRIPTOR = WarpDeformHostDescriptors.FORM_IS_INSIDE_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#TRANSFORM_CANVAS_TO_LOCAL_METHOD}. */
    public static final String TRANSFORM_CANVAS_TO_LOCAL_METHOD =
            WarpDeformHostDescriptors.TRANSFORM_CANVAS_TO_LOCAL_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#TRANSFORM_CANVAS_TO_LOCAL_DESCRIPTOR}. */
    public static final String TRANSFORM_CANVAS_TO_LOCAL_DESCRIPTOR =
            WarpDeformHostDescriptors.TRANSFORM_CANVAS_TO_LOCAL_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GET01_EX_QUAD_METHOD}. */
    public static final String GET01_EX_QUAD_METHOD = WarpDeformHostDescriptors.GET01_EX_QUAD_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GET01_EX_QUAD_DESCRIPTOR}. */
    public static final String GET01_EX_QUAD_DESCRIPTOR = WarpDeformHostDescriptors.GET01_EX_QUAD_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#INVERSE_TRANSFORM_3_3_QUAD_METHOD}. */
    public static final String INVERSE_TRANSFORM_3_3_QUAD_METHOD =
            WarpDeformHostDescriptors.INVERSE_TRANSFORM_3_3_QUAD_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#INVERSE_TRANSFORM_3_3_QUAD_DESCRIPTOR}. */
    public static final String INVERSE_TRANSFORM_3_3_QUAD_DESCRIPTOR =
            WarpDeformHostDescriptors.INVERSE_TRANSFORM_3_3_QUAD_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GRID_TRANSFORM_IS_INSIDE_METHOD}. */
    public static final String GRID_TRANSFORM_IS_INSIDE_METHOD =
            WarpDeformHostDescriptors.GRID_TRANSFORM_IS_INSIDE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GRID_TRANSFORM_IS_INSIDE_DESCRIPTOR}. */
    public static final String GRID_TRANSFORM_IS_INSIDE_DESCRIPTOR =
            WarpDeformHostDescriptors.GRID_TRANSFORM_IS_INSIDE_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#CREATE_POINTS_ON_BEZIER_METHOD}. */
    public static final String CREATE_POINTS_ON_BEZIER_METHOD =
            WarpDeformHostDescriptors.CREATE_POINTS_ON_BEZIER_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#CREATE_POINTS_ON_BEZIER_DESCRIPTOR}. */
    public static final String CREATE_POINTS_ON_BEZIER_DESCRIPTOR =
            WarpDeformHostDescriptors.CREATE_POINTS_ON_BEZIER_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAW_CORNER_TRIANGLE_METHOD}. */
    public static final String DRAW_CORNER_TRIANGLE_METHOD = WarpDeformHostDescriptors.DRAW_CORNER_TRIANGLE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAW_CORNER_TRIANGLE_DESCRIPTOR}. */
    public static final String DRAW_CORNER_TRIANGLE_DESCRIPTOR =
            WarpDeformHostDescriptors.DRAW_CORNER_TRIANGLE_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAW_MAJOR_LINES_METHOD}. */
    public static final String DRAW_MAJOR_LINES_METHOD = WarpDeformHostDescriptors.DRAW_MAJOR_LINES_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAW_MAJOR_LINES_DESCRIPTOR}. */
    public static final String DRAW_MAJOR_LINES_DESCRIPTOR = WarpDeformHostDescriptors.DRAW_MAJOR_LINES_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAW_DETAIL_LINES_METHOD}. */
    public static final String DRAW_DETAIL_LINES_METHOD = WarpDeformHostDescriptors.DRAW_DETAIL_LINES_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAW_DETAIL_LINES_DESCRIPTOR}. */
    public static final String DRAW_DETAIL_LINES_DESCRIPTOR = WarpDeformHostDescriptors.DRAW_DETAIL_LINES_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAW_SELECTED_POINT_METHOD}. */
    public static final String DRAW_SELECTED_POINT_METHOD = WarpDeformHostDescriptors.DRAW_SELECTED_POINT_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAW_SELECTED_POINT_DESCRIPTOR}. */
    public static final String DRAW_SELECTED_POINT_DESCRIPTOR =
            WarpDeformHostDescriptors.DRAW_SELECTED_POINT_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAW_SOFT_SELECTION_METHOD}. */
    public static final String DRAW_SOFT_SELECTION_METHOD = WarpDeformHostDescriptors.DRAW_SOFT_SELECTION_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAW_SOFT_SELECTION_DESCRIPTOR_PREFIX}. */
    public static final String DRAW_SOFT_SELECTION_DESCRIPTOR_PREFIX =
            WarpDeformHostDescriptors.DRAW_SOFT_SELECTION_DESCRIPTOR_PREFIX;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ACTION_DEFORM_LIST_TO_FLOATS_METHOD}. */
    public static final String ACTION_DEFORM_LIST_TO_FLOATS_METHOD =
            WarpDeformHostDescriptors.ACTION_DEFORM_LIST_TO_FLOATS_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ACTION_DEFORM_LIST_TO_FLOATS_DESCRIPTOR}. */
    public static final String ACTION_DEFORM_LIST_TO_FLOATS_DESCRIPTOR =
            WarpDeformHostDescriptors.ACTION_DEFORM_LIST_TO_FLOATS_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ACTION_LEGACY_TRANSFORM_FLOATS_METHOD}. */
    public static final String ACTION_LEGACY_TRANSFORM_FLOATS_METHOD =
            WarpDeformHostDescriptors.ACTION_LEGACY_TRANSFORM_FLOATS_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ACTION_LEGACY_TRANSFORM_FLOATS_DESCRIPTOR}. */
    public static final String ACTION_LEGACY_TRANSFORM_FLOATS_DESCRIPTOR =
            WarpDeformHostDescriptors.ACTION_LEGACY_TRANSFORM_FLOATS_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ACTION_OFFSET_FLOATS_METHOD}. */
    public static final String ACTION_OFFSET_FLOATS_METHOD = WarpDeformHostDescriptors.ACTION_OFFSET_FLOATS_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ACTION_OFFSET_FLOATS_DESCRIPTOR}. */
    public static final String ACTION_OFFSET_FLOATS_DESCRIPTOR =
            WarpDeformHostDescriptors.ACTION_OFFSET_FLOATS_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#WARP_SOURCE_REINIT_METHOD}. */
    public static final String WARP_SOURCE_REINIT_METHOD = WarpDeformHostDescriptors.WARP_SOURCE_REINIT_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#WARP_SOURCE_REINIT_DESCRIPTOR}. */
    public static final String WARP_SOURCE_REINIT_DESCRIPTOR = WarpDeformHostDescriptors.WARP_SOURCE_REINIT_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ROT_TRANSFORM_EXE_METHOD}. */
    public static final String ROT_TRANSFORM_EXE_METHOD = WarpDeformHostDescriptors.ROT_TRANSFORM_EXE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ROT_TRANSFORM_EXE_DESCRIPTOR}. */
    public static final String ROT_TRANSFORM_EXE_DESCRIPTOR = WarpDeformHostDescriptors.ROT_TRANSFORM_EXE_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ROT_HELPER_METHOD}. */
    public static final String ROT_HELPER_METHOD = WarpDeformHostDescriptors.ROT_HELPER_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ROT_HELPER_DESCRIPTOR}. */
    public static final String ROT_HELPER_DESCRIPTOR = WarpDeformHostDescriptors.ROT_HELPER_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#LEGACY_OVERLAY_VIEW_OWNER}. */
    public static final String LEGACY_OVERLAY_VIEW_OWNER = WarpDeformHostDescriptors.LEGACY_OVERLAY_VIEW_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#OVERLAY_VIEW_OWNER}. */
    public static final String OVERLAY_VIEW_OWNER = WarpDeformHostDescriptors.OVERLAY_VIEW_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#OVERLAY_HELPER_OWNER}. */
    public static final String OVERLAY_HELPER_OWNER = WarpDeformHostDescriptors.OVERLAY_HELPER_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SELECTION_DRAW_KEY}. */
    public static final String SELECTION_DRAW_KEY = WarpDeformHostDescriptors.SELECTION_DRAW_KEY;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SELECTION_DRAW_DESCRIPTOR}. */
    public static final String SELECTION_DRAW_DESCRIPTOR = WarpDeformHostDescriptors.SELECTION_DRAW_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAW_ENTITY_ARTMESH_SELECTION_OWNER}. */
    public static final String DRAW_ENTITY_ARTMESH_SELECTION_OWNER =
            WarpDeformHostDescriptors.DRAW_ENTITY_ARTMESH_SELECTION_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ART_MESH_OWNER}. */
    public static final String ART_MESH_OWNER = WarpDeformHostDescriptors.ART_MESH_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#INIT_METHOD}. */
    public static final String INIT_METHOD = WarpDeformHostDescriptors.INIT_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAW_ENTITY_ARTMESH_CTOR_DESCRIPTOR}. */
    public static final String DRAW_ENTITY_ARTMESH_CTOR_DESCRIPTOR =
            WarpDeformHostDescriptors.DRAW_ENTITY_ARTMESH_CTOR_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAW_ENTITY_ARTMESH_UPDATE_METHOD}. */
    public static final String DRAW_ENTITY_ARTMESH_UPDATE_METHOD =
            WarpDeformHostDescriptors.DRAW_ENTITY_ARTMESH_UPDATE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAW_ENTITY_ARTMESH_UPDATE_DESCRIPTOR}. */
    public static final String DRAW_ENTITY_ARTMESH_UPDATE_DESCRIPTOR =
            WarpDeformHostDescriptors.DRAW_ENTITY_ARTMESH_UPDATE_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SCENE_GRAPH_SET_VOLATILE_METHOD}. */
    public static final String SCENE_GRAPH_SET_VOLATILE_METHOD =
            WarpDeformHostDescriptors.SCENE_GRAPH_SET_VOLATILE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SCENE_GRAPH_SET_VOLATILE_DESCRIPTOR}. */
    public static final String SCENE_GRAPH_SET_VOLATILE_DESCRIPTOR =
            WarpDeformHostDescriptors.SCENE_GRAPH_SET_VOLATILE_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ACFORM_OWNER}. */
    public static final String ACFORM_OWNER = WarpDeformHostDescriptors.ACFORM_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#CART_MESH_FORM_OWNER}. */
    public static final String CART_MESH_FORM_OWNER = WarpDeformHostDescriptors.CART_MESH_FORM_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ACFORM_INSTANCE_FIELD}. */
    public static final String ACFORM_INSTANCE_FIELD = WarpDeformHostDescriptors.ACFORM_INSTANCE_FIELD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ACFORM_INSTANCE_DESCRIPTOR}. */
    public static final String ACFORM_INSTANCE_DESCRIPTOR = WarpDeformHostDescriptors.ACFORM_INSTANCE_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ACFORM_GET_SOURCE_INTERNAL_METHOD}. */
    public static final String ACFORM_GET_SOURCE_INTERNAL_METHOD =
            WarpDeformHostDescriptors.ACFORM_GET_SOURCE_INTERNAL_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#AC_CONTROLLABLE_SOURCE_OWNER}. */
    public static final String AC_CONTROLLABLE_SOURCE_OWNER = WarpDeformHostDescriptors.AC_CONTROLLABLE_SOURCE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ACFORM_GET_SOURCE_INTERNAL_DESCRIPTOR}. */
    public static final String ACFORM_GET_SOURCE_INTERNAL_DESCRIPTOR =
            WarpDeformHostDescriptors.ACFORM_GET_SOURCE_INTERNAL_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#AC_DEFORMER_SOURCE_OWNER}. */
    public static final String AC_DEFORMER_SOURCE_OWNER = WarpDeformHostDescriptors.AC_DEFORMER_SOURCE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ART_MESH_SOURCE_OWNER}. */
    public static final String ART_MESH_SOURCE_OWNER = WarpDeformHostDescriptors.ART_MESH_SOURCE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#AC_DRAWABLE_FORM_OWNER}. */
    public static final String AC_DRAWABLE_FORM_OWNER = WarpDeformHostDescriptors.AC_DRAWABLE_FORM_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_KEYFORMS_METHOD}. */
    public static final String SET_KEYFORMS_METHOD = WarpDeformHostDescriptors.SET_KEYFORMS_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_KEYFORMS_DESCRIPTOR}. */
    public static final String SET_KEYFORMS_DESCRIPTOR = WarpDeformHostDescriptors.SET_KEYFORMS_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_UPDATED_FLAG_METHOD}. */
    public static final String SET_UPDATED_FLAG_METHOD = WarpDeformHostDescriptors.SET_UPDATED_FLAG_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#VOID_NO_ARG_DESCRIPTOR}. */
    public static final String VOID_NO_ARG_DESCRIPTOR = WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_ANIMATED_FORM_METHOD}. */
    public static final String SET_ANIMATED_FORM_METHOD = WarpDeformHostDescriptors.SET_ANIMATED_FORM_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_LOCAL_ANIMATED_FORM_METHOD}. */
    public static final String SET_LOCAL_ANIMATED_FORM_METHOD =
            WarpDeformHostDescriptors.SET_LOCAL_ANIMATED_FORM_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_INTERPOLATED_FORM_METHOD}. */
    public static final String SET_INTERPOLATED_FORM_METHOD = WarpDeformHostDescriptors.SET_INTERPOLATED_FORM_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_DEFORMED_FORM_METHOD}. */
    public static final String SET_DEFORMED_FORM_METHOD = WarpDeformHostDescriptors.SET_DEFORMED_FORM_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ACFORM_PARAM_DESCRIPTOR}. */
    public static final String ACFORM_PARAM_DESCRIPTOR = WarpDeformHostDescriptors.ACFORM_PARAM_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ART_MESH_FORM_PARAM_DESCRIPTOR}. */
    public static final String ART_MESH_FORM_PARAM_DESCRIPTOR =
            WarpDeformHostDescriptors.ART_MESH_FORM_PARAM_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#WARP_FORM_PARAM_DESCRIPTOR}. */
    public static final String WARP_FORM_PARAM_DESCRIPTOR = WarpDeformHostDescriptors.WARP_FORM_PARAM_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ROT_FORM_PARAM_DESCRIPTOR}. */
    public static final String ROT_FORM_PARAM_DESCRIPTOR = WarpDeformHostDescriptors.ROT_FORM_PARAM_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_DIRTY_DEFORMED_FORM_METHOD}. */
    public static final String SET_DIRTY_DEFORMED_FORM_METHOD =
            WarpDeformHostDescriptors.SET_DIRTY_DEFORMED_FORM_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_COPIED_UPDATE_VERSION_METHOD}. */
    public static final String SET_COPIED_UPDATE_VERSION_METHOD =
            WarpDeformHostDescriptors.SET_COPIED_UPDATE_VERSION_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_COPIED_MESH_VERSION_METHOD}. */
    public static final String SET_COPIED_MESH_VERSION_METHOD =
            WarpDeformHostDescriptors.SET_COPIED_MESH_VERSION_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_INT_DESCRIPTOR}. */
    public static final String SET_INT_DESCRIPTOR = WarpDeformHostDescriptors.SET_INT_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#RECOVER_METHOD}. */
    public static final String RECOVER_METHOD = WarpDeformHostDescriptors.RECOVER_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_MESH_UPDATED_TEST_METHOD}. */
    public static final String SET_MESH_UPDATED_TEST_METHOD = WarpDeformHostDescriptors.SET_MESH_UPDATED_TEST_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_POSITIONS_METHOD}. */
    public static final String SET_POSITIONS_METHOD = WarpDeformHostDescriptors.SET_POSITIONS_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_POSITIONS_DESCRIPTOR}. */
    public static final String SET_POSITIONS_DESCRIPTOR = WarpDeformHostDescriptors.SET_POSITIONS_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_DRAW_ORDER_METHOD}. */
    public static final String SET_DRAW_ORDER_METHOD = WarpDeformHostDescriptors.SET_DRAW_ORDER_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_VISIBLE_METHOD}. */
    public static final String SET_VISIBLE_METHOD = WarpDeformHostDescriptors.SET_VISIBLE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_BOOLEAN_DESCRIPTOR}. */
    public static final String SET_BOOLEAN_DESCRIPTOR = WarpDeformHostDescriptors.SET_BOOLEAN_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#INTERNAL_SET_VIS_LOCK_METHOD}. */
    public static final String INTERNAL_SET_VIS_LOCK_METHOD = WarpDeformHostDescriptors.INTERNAL_SET_VIS_LOCK_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#INTERNAL_SET_VIS_LOCK_DESCRIPTOR}. */
    public static final String INTERNAL_SET_VIS_LOCK_DESCRIPTOR =
            WarpDeformHostDescriptors.INTERNAL_SET_VIS_LOCK_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_PARENT_GUID_METHOD}. */
    public static final String SET_PARENT_GUID_METHOD = WarpDeformHostDescriptors.SET_PARENT_GUID_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_PARENT_GUID_DESCRIPTOR}. */
    public static final String SET_PARENT_GUID_DESCRIPTOR = WarpDeformHostDescriptors.SET_PARENT_GUID_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#INTERNAL_SET_PARENT_METHOD}. */
    public static final String INTERNAL_SET_PARENT_METHOD = WarpDeformHostDescriptors.INTERNAL_SET_PARENT_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#INTERNAL_SET_PARENT_DESCRIPTOR}. */
    public static final String INTERNAL_SET_PARENT_DESCRIPTOR =
            WarpDeformHostDescriptors.INTERNAL_SET_PARENT_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_MESH_METHOD}. */
    public static final String SET_MESH_METHOD = WarpDeformHostDescriptors.SET_MESH_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_MESH_DESCRIPTOR}. */
    public static final String SET_MESH_DESCRIPTOR = WarpDeformHostDescriptors.SET_MESH_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#MODEL_OWNER}. */
    public static final String MODEL_OWNER = WarpDeformHostDescriptors.MODEL_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#MODEL_SOURCE_OWNER}. */
    public static final String MODEL_SOURCE_OWNER = WarpDeformHostDescriptors.MODEL_SOURCE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#PART_OWNER}. */
    public static final String PART_OWNER = WarpDeformHostDescriptors.PART_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#PART_SOURCE_OWNER}. */
    public static final String PART_SOURCE_OWNER = WarpDeformHostDescriptors.PART_SOURCE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#PART_FORM_OWNER}. */
    public static final String PART_FORM_OWNER = WarpDeformHostDescriptors.PART_FORM_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#AC_DRAWABLE_SOURCE_OWNER}. */
    public static final String AC_DRAWABLE_SOURCE_OWNER = WarpDeformHostDescriptors.AC_DRAWABLE_SOURCE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GLUE_SOURCE_OWNER}. */
    public static final String GLUE_SOURCE_OWNER = WarpDeformHostDescriptors.GLUE_SOURCE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAWABLE_SOURCE_SET_OWNER}. */
    public static final String DRAWABLE_SOURCE_SET_OWNER = WarpDeformHostDescriptors.DRAWABLE_SOURCE_SET_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DEFORMER_SOURCE_SET_OWNER}. */
    public static final String DEFORMER_SOURCE_SET_OWNER = WarpDeformHostDescriptors.DEFORMER_SOURCE_SET_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#AFFECTER_SOURCE_SET_OWNER}. */
    public static final String AFFECTER_SOURCE_SET_OWNER = WarpDeformHostDescriptors.AFFECTER_SOURCE_SET_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#PART_SOURCE_SET_OWNER}. */
    public static final String PART_SOURCE_SET_OWNER = WarpDeformHostDescriptors.PART_SOURCE_SET_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ALIAS_SOURCE_SET_OWNER}. */
    public static final String ALIAS_SOURCE_SET_OWNER = WarpDeformHostDescriptors.ALIAS_SOURCE_SET_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#REINIT_MODEL_INSTANCE_METHOD}. */
    public static final String REINIT_MODEL_INSTANCE_METHOD = WarpDeformHostDescriptors.REINIT_MODEL_INSTANCE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#UPDATE_DICTIONARIES_METHOD}. */
    public static final String UPDATE_DICTIONARIES_METHOD = WarpDeformHostDescriptors.UPDATE_DICTIONARIES_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_MODEL_SOURCE_METHOD}. */
    public static final String SET_MODEL_SOURCE_METHOD = WarpDeformHostDescriptors.SET_MODEL_SOURCE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_MODEL_SOURCE_DESCRIPTOR}. */
    public static final String SET_MODEL_SOURCE_DESCRIPTOR = WarpDeformHostDescriptors.SET_MODEL_SOURCE_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DISPOSE_METHOD}. */
    public static final String DISPOSE_METHOD = WarpDeformHostDescriptors.DISPOSE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ADD_CONTROLLABLE_SOURCE_METHOD}. */
    public static final String ADD_CONTROLLABLE_SOURCE_METHOD =
            WarpDeformHostDescriptors.ADD_CONTROLLABLE_SOURCE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#REMOVE_CONTROLLABLE_SOURCE_METHOD}. */
    public static final String REMOVE_CONTROLLABLE_SOURCE_METHOD =
            WarpDeformHostDescriptors.REMOVE_CONTROLLABLE_SOURCE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#CONTROLLABLE_SOURCE_PARAM_DESCRIPTOR}. */
    public static final String CONTROLLABLE_SOURCE_PARAM_DESCRIPTOR =
            WarpDeformHostDescriptors.CONTROLLABLE_SOURCE_PARAM_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#UPDATE_MODEL_INSTANCES_METHOD}. */
    public static final String UPDATE_MODEL_INSTANCES_METHOD = WarpDeformHostDescriptors.UPDATE_MODEL_INSTANCES_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#UPDATE_VISIBLE_LOCK_HIERARCHY_METHOD}. */
    public static final String UPDATE_VISIBLE_LOCK_HIERARCHY_METHOD =
            WarpDeformHostDescriptors.UPDATE_VISIBLE_LOCK_HIERARCHY_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DESERIALIZE_METHOD}. */
    public static final String DESERIALIZE_METHOD = WarpDeformHostDescriptors.DESERIALIZE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DESERIALIZE_DESCRIPTOR}. */
    public static final String DESERIALIZE_DESCRIPTOR = WarpDeformHostDescriptors.DESERIALIZE_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_TARGET_DEFORMER_GUID_METHOD}. */
    public static final String SET_TARGET_DEFORMER_GUID_METHOD =
            WarpDeformHostDescriptors.SET_TARGET_DEFORMER_GUID_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_TARGET_DEFORMER_GUID_DESCRIPTOR}. */
    public static final String SET_TARGET_DEFORMER_GUID_DESCRIPTOR =
            WarpDeformHostDescriptors.SET_TARGET_DEFORMER_GUID_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_TARGET_ARTMESH_A_GUID_METHOD}. */
    public static final String SET_TARGET_ARTMESH_A_GUID_METHOD =
            WarpDeformHostDescriptors.SET_TARGET_ARTMESH_A_GUID_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_TARGET_ARTMESH_B_GUID_METHOD}. */
    public static final String SET_TARGET_ARTMESH_B_GUID_METHOD =
            WarpDeformHostDescriptors.SET_TARGET_ARTMESH_B_GUID_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_DRAWABLE_GUID_DESCRIPTOR}. */
    public static final String SET_DRAWABLE_GUID_DESCRIPTOR = WarpDeformHostDescriptors.SET_DRAWABLE_GUID_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#PART_FORM_PARAM_DESCRIPTOR}. */
    public static final String PART_FORM_PARAM_DESCRIPTOR = WarpDeformHostDescriptors.PART_FORM_PARAM_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ADD_CHILD_METHOD}. */
    public static final String ADD_CHILD_METHOD = WarpDeformHostDescriptors.ADD_CHILD_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ADD_CHILD_DESCRIPTOR}. */
    public static final String ADD_CHILD_DESCRIPTOR = WarpDeformHostDescriptors.ADD_CHILD_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#REMOVE_CHILD_METHOD}. */
    public static final String REMOVE_CHILD_METHOD = WarpDeformHostDescriptors.REMOVE_CHILD_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#REMOVE_CHILD_AT_METHOD}. */
    public static final String REMOVE_CHILD_AT_METHOD = WarpDeformHostDescriptors.REMOVE_CHILD_AT_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#REMOVE_ALL_CHILDREN_METHOD}. */
    public static final String REMOVE_ALL_CHILDREN_METHOD = WarpDeformHostDescriptors.REMOVE_ALL_CHILDREN_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_VISIBLE_AND_LOCK_IN_HIERARCHY_METHOD}. */
    public static final String SET_VISIBLE_AND_LOCK_IN_HIERARCHY_METHOD =
            WarpDeformHostDescriptors.SET_VISIBLE_AND_LOCK_IN_HIERARCHY_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_RAW_DRAW_ORDER_METHOD}. */
    public static final String SET_RAW_DRAW_ORDER_METHOD = WarpDeformHostDescriptors.SET_RAW_DRAW_ORDER_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_FLOAT_DESCRIPTOR}. */
    public static final String SET_FLOAT_DESCRIPTOR = WarpDeformHostDescriptors.SET_FLOAT_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_ADD_METHOD}. */
    public static final String SET_ADD_METHOD = WarpDeformHostDescriptors.SET_ADD_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_REMOVE_METHOD}. */
    public static final String SET_REMOVE_METHOD = WarpDeformHostDescriptors.SET_REMOVE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_REMOVE_AT_METHOD}. */
    public static final String SET_REMOVE_AT_METHOD = WarpDeformHostDescriptors.SET_REMOVE_AT_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_CLEAR_METHOD}. */
    public static final String SET_CLEAR_METHOD = WarpDeformHostDescriptors.SET_CLEAR_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAWABLE_SET_ADD_DESCRIPTOR}. */
    public static final String DRAWABLE_SET_ADD_DESCRIPTOR = WarpDeformHostDescriptors.DRAWABLE_SET_ADD_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DRAWABLE_SET_REMOVE_DESCRIPTOR}. */
    public static final String DRAWABLE_SET_REMOVE_DESCRIPTOR =
            WarpDeformHostDescriptors.DRAWABLE_SET_REMOVE_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DEFORMER_SET_ADD_DESCRIPTOR}. */
    public static final String DEFORMER_SET_ADD_DESCRIPTOR = WarpDeformHostDescriptors.DEFORMER_SET_ADD_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#DEFORMER_SET_REMOVE_DESCRIPTOR}. */
    public static final String DEFORMER_SET_REMOVE_DESCRIPTOR =
            WarpDeformHostDescriptors.DEFORMER_SET_REMOVE_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#AFFECTER_SET_ADD_DESCRIPTOR}. */
    public static final String AFFECTER_SET_ADD_DESCRIPTOR = WarpDeformHostDescriptors.AFFECTER_SET_ADD_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#AFFECTER_SET_REMOVE_DESCRIPTOR}. */
    public static final String AFFECTER_SET_REMOVE_DESCRIPTOR =
            WarpDeformHostDescriptors.AFFECTER_SET_REMOVE_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#PART_SET_ADD_DESCRIPTOR}. */
    public static final String PART_SET_ADD_DESCRIPTOR = WarpDeformHostDescriptors.PART_SET_ADD_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#PART_SET_REMOVE_DESCRIPTOR}. */
    public static final String PART_SET_REMOVE_DESCRIPTOR = WarpDeformHostDescriptors.PART_SET_REMOVE_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ALIAS_SET_ADD_DESCRIPTOR}. */
    public static final String ALIAS_SET_ADD_DESCRIPTOR = WarpDeformHostDescriptors.ALIAS_SET_ADD_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ALIAS_SET_REMOVE_DESCRIPTOR}. */
    public static final String ALIAS_SET_REMOVE_DESCRIPTOR = WarpDeformHostDescriptors.ALIAS_SET_REMOVE_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GLUE_OWNER}. */
    public static final String GLUE_OWNER = WarpDeformHostDescriptors.GLUE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GLUE_FORM_OWNER}. */
    public static final String GLUE_FORM_OWNER = WarpDeformHostDescriptors.GLUE_FORM_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GLUE_FORM_PARAM_DESCRIPTOR}. */
    public static final String GLUE_FORM_PARAM_DESCRIPTOR = WarpDeformHostDescriptors.GLUE_FORM_PARAM_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_TARGET_ARTMESH_A_METHOD}. */
    public static final String SET_TARGET_ARTMESH_A_METHOD = WarpDeformHostDescriptors.SET_TARGET_ARTMESH_A_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_TARGET_ARTMESH_B_METHOD}. */
    public static final String SET_TARGET_ARTMESH_B_METHOD = WarpDeformHostDescriptors.SET_TARGET_ARTMESH_B_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ART_MESH_SOURCE_PARAM_DESCRIPTOR}. */
    public static final String ART_MESH_SOURCE_PARAM_DESCRIPTOR =
            WarpDeformHostDescriptors.ART_MESH_SOURCE_PARAM_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_WEIGHTS_METHOD}. */
    public static final String SET_WEIGHTS_METHOD = WarpDeformHostDescriptors.SET_WEIGHTS_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_FLOAT_ARRAY_DESCRIPTOR}. */
    public static final String SET_FLOAT_ARRAY_DESCRIPTOR = WarpDeformHostDescriptors.SET_FLOAT_ARRAY_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_BIND_VERTEX_UIDS_METHOD}. */
    public static final String SET_BIND_VERTEX_UIDS_METHOD = WarpDeformHostDescriptors.SET_BIND_VERTEX_UIDS_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_LONG_ARRAY_DESCRIPTOR}. */
    public static final String SET_LONG_ARRAY_DESCRIPTOR = WarpDeformHostDescriptors.SET_LONG_ARRAY_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ADD_BIND_VERTEX_METHOD}. */
    public static final String ADD_BIND_VERTEX_METHOD = WarpDeformHostDescriptors.ADD_BIND_VERTEX_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#ADD_BIND_VERTEX_DESCRIPTOR}. */
    public static final String ADD_BIND_VERTEX_DESCRIPTOR = WarpDeformHostDescriptors.ADD_BIND_VERTEX_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#REMOVE_BIND_VERTEX_METHOD}. */
    public static final String REMOVE_BIND_VERTEX_METHOD = WarpDeformHostDescriptors.REMOVE_BIND_VERTEX_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#REMOVE_BIND_VERTEX_DESCRIPTOR}. */
    public static final String REMOVE_BIND_VERTEX_DESCRIPTOR = WarpDeformHostDescriptors.REMOVE_BIND_VERTEX_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#RESET_AFFECTS_METHOD}. */
    public static final String RESET_AFFECTS_METHOD = WarpDeformHostDescriptors.RESET_AFFECTS_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#REINIT_INSTANCE_METHOD}. */
    public static final String REINIT_INSTANCE_METHOD = WarpDeformHostDescriptors.REINIT_INSTANCE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#CONTROLLABLE_PARAM_DESCRIPTOR}. */
    public static final String CONTROLLABLE_PARAM_DESCRIPTOR = WarpDeformHostDescriptors.CONTROLLABLE_PARAM_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_INTENSITY_METHOD}. */
    public static final String SET_INTENSITY_METHOD = WarpDeformHostDescriptors.SET_INTENSITY_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GLUE_FORM_BLEND_METHOD}. */
    public static final String GLUE_FORM_BLEND_METHOD = WarpDeformHostDescriptors.GLUE_FORM_BLEND_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GLUE_FORM_BLEND_DESCRIPTOR}. */
    public static final String GLUE_FORM_BLEND_DESCRIPTOR = WarpDeformHostDescriptors.GLUE_FORM_BLEND_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GLUE_FORM_INTERPOLATE_METHOD}. */
    public static final String GLUE_FORM_INTERPOLATE_METHOD = WarpDeformHostDescriptors.GLUE_FORM_INTERPOLATE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GLUE_FORM_INTERPOLATE_DESCRIPTOR}. */
    public static final String GLUE_FORM_INTERPOLATE_DESCRIPTOR =
            WarpDeformHostDescriptors.GLUE_FORM_INTERPOLATE_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#EXTENSION_BEZIER_EVAL_OWNER}. */
    public static final String EXTENSION_BEZIER_EVAL_OWNER = WarpDeformHostDescriptors.EXTENSION_BEZIER_EVAL_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#EXTENSION_BEZIER_MATH_OWNER}. */
    public static final String EXTENSION_BEZIER_MATH_OWNER = WarpDeformHostDescriptors.EXTENSION_BEZIER_MATH_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#EXTENSION_METHOD_A}. */
    public static final String EXTENSION_METHOD_A = WarpDeformHostDescriptors.EXTENSION_METHOD_A;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#EXTENSION_BEZIER_DRAG_EVAL_DESCRIPTOR}. */
    public static final String EXTENSION_BEZIER_DRAG_EVAL_DESCRIPTOR =
            WarpDeformHostDescriptors.EXTENSION_BEZIER_DRAG_EVAL_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#EXTENSION_COONS_EVAL_DESCRIPTOR}. */
    public static final String EXTENSION_COONS_EVAL_DESCRIPTOR =
            WarpDeformHostDescriptors.EXTENSION_COONS_EVAL_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#EXTENSION_COONS_INVERT_DESCRIPTOR}. */
    public static final String EXTENSION_COONS_INVERT_DESCRIPTOR =
            WarpDeformHostDescriptors.EXTENSION_COONS_INVERT_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#EXTENSION_BICUBIC_EVAL_DESCRIPTOR}. */
    public static final String EXTENSION_BICUBIC_EVAL_DESCRIPTOR =
            WarpDeformHostDescriptors.EXTENSION_BICUBIC_EVAL_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#EXTENSION_SPLINE_LINES_DESCRIPTOR}. */
    public static final String EXTENSION_SPLINE_LINES_DESCRIPTOR =
            WarpDeformHostDescriptors.EXTENSION_SPLINE_LINES_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_UPDATED_METHOD}. */
    public static final String SET_UPDATED_METHOD = WarpDeformHostDescriptors.SET_UPDATED_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_UPDATED_DESCRIPTOR}. */
    public static final String SET_UPDATED_DESCRIPTOR = WarpDeformHostDescriptors.SET_UPDATED_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#KEYFORM_REINIT_DESCRIPTOR}. */
    public static final String KEYFORM_REINIT_DESCRIPTOR = WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#KEYFORM_BINDING_SOURCE_OWNER}. */
    public static final String KEYFORM_BINDING_SOURCE_OWNER = WarpDeformHostDescriptors.KEYFORM_BINDING_SOURCE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#KEYFORM_GRID_SOURCE_OWNER}. */
    public static final String KEYFORM_GRID_SOURCE_OWNER = WarpDeformHostDescriptors.KEYFORM_GRID_SOURCE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#PARAMETER_KEY_SEARCH_TYPE_OWNER}. */
    public static final String PARAMETER_KEY_SEARCH_TYPE_OWNER =
            WarpDeformHostDescriptors.PARAMETER_KEY_SEARCH_TYPE_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#KEYFORM_ON_GRID_OWNER}. */
    public static final String KEYFORM_ON_GRID_OWNER = WarpDeformHostDescriptors.KEYFORM_ON_GRID_OWNER;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GET_KEY_INDICES_IN_RANGE_METHOD}. */
    public static final String GET_KEY_INDICES_IN_RANGE_METHOD =
            WarpDeformHostDescriptors.GET_KEY_INDICES_IN_RANGE_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#GET_KEY_INDICES_IN_RANGE_DESCRIPTOR}. */
    public static final String GET_KEY_INDICES_IN_RANGE_DESCRIPTOR =
            WarpDeformHostDescriptors.GET_KEY_INDICES_IN_RANGE_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_KEYS_METHOD}. */
    public static final String SET_KEYS_METHOD = WarpDeformHostDescriptors.SET_KEYS_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#SET_KEYS_DESCRIPTOR}. */
    public static final String SET_KEYS_DESCRIPTOR = WarpDeformHostDescriptors.SET_KEYS_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#FIND_KEYFORM_METHOD}. */
    public static final String FIND_KEYFORM_METHOD = WarpDeformHostDescriptors.FIND_KEYFORM_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#FIND_KEYFORM_DEFAULT_DESCRIPTOR}. */
    public static final String FIND_KEYFORM_DEFAULT_DESCRIPTOR =
            WarpDeformHostDescriptors.FIND_KEYFORM_DEFAULT_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#FIND_KEYFORM_SEARCH_DESCRIPTOR}. */
    public static final String FIND_KEYFORM_SEARCH_DESCRIPTOR =
            WarpDeformHostDescriptors.FIND_KEYFORM_SEARCH_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#KEYFORM_GRID_MUTATOR_DESCRIPTORS}. */
    public static final Map<String, String> KEYFORM_GRID_MUTATOR_DESCRIPTORS =
            WarpDeformHostDescriptors.KEYFORM_GRID_MUTATOR_DESCRIPTORS;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#LEGACY_OVERLAY_METHODS}. */
    public static final Set<String> LEGACY_OVERLAY_METHODS = WarpDeformHostDescriptors.LEGACY_OVERLAY_METHODS;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#LEGACY_OVERLAY_DESCRIPTOR}. */
    public static final String LEGACY_OVERLAY_DESCRIPTOR = WarpDeformHostDescriptors.LEGACY_OVERLAY_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#OVERLAY_HELPER_METHOD}. */
    public static final String OVERLAY_HELPER_METHOD = WarpDeformHostDescriptors.OVERLAY_HELPER_METHOD;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#OVERLAY_HELPER_DESCRIPTOR}. */
    public static final String OVERLAY_HELPER_DESCRIPTOR = WarpDeformHostDescriptors.OVERLAY_HELPER_DESCRIPTOR;
    /** Re-exported host descriptor constant {@link WarpDeformHostDescriptors#UPDATE_MODEL_METHOD}. */
    public static final String UPDATE_MODEL_METHOD = WarpDeformHostDescriptors.UPDATE_MODEL_METHOD;

    /** Returns whether {@code owner} contributes to topology/visibility epoch gating. */
    static boolean isTopologyHookOwner(final String owner) {
        return WarpDeformHostDescriptors.isTopologyHookOwner(owner);
    }

    /** Returns whether {@code owner} contributes to deformer local epoch gating. */
    static boolean isDeformerEpochHookOwner(final String owner) {
        return WarpDeformHostDescriptors.isDeformerEpochHookOwner(owner);
    }

    /** Returns whether {@code owner} contributes to glue local epoch gating. */
    static boolean isGlueEpochHookOwner(final String owner) {
        return WarpDeformHostDescriptors.isGlueEpochHookOwner(owner);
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
        return WarpDeformTargetTable.hostValue(version, WarpDeformTargetTable.OVERLAY_OWNER_VALUE);
    }

    /**
     * Returns the reviewed overlay loop method descriptor for this artifact version.
     *
     * @return the overlay method descriptor
     */
    public String overlayMethodDescriptor() {
        return WarpDeformTargetTable.hostValue(version, WarpDeformTargetTable.OVERLAY_METHOD_DESCRIPTOR_VALUE);
    }

    private ModelUpdateTargetTable.Row modelUpdateRow() {
        return WarpDeformTargetTable.modelUpdateRow(digest, version);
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
                .filter(WarpDeformTargetTable::containsVersion)
                .map(version ->
                        new WarpDeformEditTarget(digest, version, WarpDeformTargetTable.targetClassesFor(version)));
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
