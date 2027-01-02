package dev.turboism.adapter.cubism.optimization.warpdeform.weave;

import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformHostDescriptors;
import java.util.List;
import java.util.Map;

/**
 * Reviewed method specifications rewritten by {@code WarpDeformEditTransformer}.
 */
public final class WarpDeformEditMethodCatalog {

    /** Internal type {@code MethodSpec}. */
    public record MethodSpec(String name, String descriptor) {}

    /** Internal type {@code MethodKey}. */
    public record MethodKey(String owner, String name, String descriptor) {}

    private WarpDeformEditMethodCatalog() {}

    /**
     * Executes {@code buildKeyformGridMethodSpecs}.
     * @return result
     */
    public static List<MethodSpec> buildKeyformGridMethodSpecs() {
        final List<MethodSpec> specs =
                new java.util.ArrayList<>(2 + WarpDeformHostDescriptors.KEYFORM_GRID_MUTATOR_DESCRIPTORS.size());
        specs.add(new MethodSpec(
                WarpDeformHostDescriptors.FIND_KEYFORM_METHOD,
                WarpDeformHostDescriptors.FIND_KEYFORM_DEFAULT_DESCRIPTOR));
        specs.add(new MethodSpec(
                WarpDeformHostDescriptors.FIND_KEYFORM_METHOD,
                WarpDeformHostDescriptors.FIND_KEYFORM_SEARCH_DESCRIPTOR));
        for (final Map.Entry<String, String> entry :
                WarpDeformHostDescriptors.KEYFORM_GRID_MUTATOR_DESCRIPTORS.entrySet()) {
            specs.add(new MethodSpec(entry.getKey(), entry.getValue()));
        }
        return List.copyOf(specs);
    }

    /**
     * Executes {@code fixedMethodsFor}.
     * @param owner owner
     * @return result
     */
    public static List<MethodSpec> fixedMethodsFor(final String owner) {
        if (WarpDeformHostDescriptors.ROT_HELPER_OWNER.equals(owner)) {
            return List.of(new MethodSpec(
                    WarpDeformHostDescriptors.ROT_HELPER_METHOD, WarpDeformHostDescriptors.ROT_HELPER_DESCRIPTOR));
        }
        if (WarpDeformHostDescriptors.EXTENSION_BEZIER_EVAL_OWNER.equals(owner)) {
            return List.of(new MethodSpec(
                    WarpDeformHostDescriptors.EXTENSION_METHOD_A,
                    WarpDeformHostDescriptors.EXTENSION_BEZIER_DRAG_EVAL_DESCRIPTOR));
        }
        if (WarpDeformHostDescriptors.EXTENSION_BEZIER_MATH_OWNER.equals(owner)) {
            return List.of(
                    new MethodSpec(
                            WarpDeformHostDescriptors.EXTENSION_METHOD_A,
                            WarpDeformHostDescriptors.EXTENSION_COONS_EVAL_DESCRIPTOR),
                    new MethodSpec(
                            WarpDeformHostDescriptors.EXTENSION_METHOD_A,
                            WarpDeformHostDescriptors.EXTENSION_COONS_INVERT_DESCRIPTOR),
                    new MethodSpec(
                            WarpDeformHostDescriptors.EXTENSION_METHOD_A,
                            WarpDeformHostDescriptors.EXTENSION_BICUBIC_EVAL_DESCRIPTOR));
        }
        return switch (owner) {
            case WarpDeformHostDescriptors.ACFORM_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_UPDATED_METHOD,
                                WarpDeformHostDescriptors.SET_UPDATED_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_METHOD,
                                WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformHostDescriptors.KEYFORM_BINDING_SOURCE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.GET_KEY_INDICES_IN_RANGE_METHOD,
                                WarpDeformHostDescriptors.GET_KEY_INDICES_IN_RANGE_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_KEYS_METHOD,
                                WarpDeformHostDescriptors.SET_KEYS_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_METHOD,
                                WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformHostDescriptors.KEYFORM_GRID_SOURCE_OWNER -> buildKeyformGridMethodSpecs();
            case WarpDeformHostDescriptors.WARP_FORM_OWNER ->
                // Preserve native Arrays.copyOf allocation in reinit so Bezier drag baselines stay unaliased.
                List.of(new MethodSpec(
                        WarpDeformHostDescriptors.FORM_IS_INSIDE_METHOD,
                        WarpDeformHostDescriptors.FORM_IS_INSIDE_DESCRIPTOR));
            case WarpDeformHostDescriptors.WARP_SOURCE_OWNER ->
                // Preserve native Arrays.copyOf allocation in reinitInstance so CSimpleGrid baselines stay unaliased.
                List.of(new MethodSpec(
                        WarpDeformHostDescriptors.SET_KEYFORMS_METHOD,
                        WarpDeformHostDescriptors.SET_KEYFORMS_DESCRIPTOR));
            case WarpDeformHostDescriptors.AC_DEFORMER_SOURCE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_UPDATED_FLAG_METHOD,
                                WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_TARGET_DEFORMER_GUID_METHOD,
                                WarpDeformHostDescriptors.SET_TARGET_DEFORMER_GUID_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_METHOD,
                                WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformHostDescriptors.AC_DRAWABLE_SOURCE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_TARGET_DEFORMER_GUID_METHOD,
                                WarpDeformHostDescriptors.SET_TARGET_DEFORMER_GUID_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_METHOD,
                                WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformHostDescriptors.MODEL_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_MODEL_INSTANCE_METHOD,
                                WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.UPDATE_DICTIONARIES_METHOD,
                                WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_MODEL_SOURCE_METHOD,
                                WarpDeformHostDescriptors.SET_MODEL_SOURCE_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.DISPOSE_METHOD,
                                WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR));
            case WarpDeformHostDescriptors.MODEL_SOURCE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.ADD_CONTROLLABLE_SOURCE_METHOD,
                                WarpDeformHostDescriptors.CONTROLLABLE_SOURCE_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REMOVE_CONTROLLABLE_SOURCE_METHOD,
                                WarpDeformHostDescriptors.CONTROLLABLE_SOURCE_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.UPDATE_MODEL_INSTANCES_METHOD,
                                WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.UPDATE_VISIBLE_LOCK_HIERARCHY_METHOD,
                                WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_METHOD,
                                WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.DESERIALIZE_METHOD,
                                WarpDeformHostDescriptors.DESERIALIZE_DESCRIPTOR));
            case WarpDeformHostDescriptors.PART_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_VISIBLE_METHOD,
                                WarpDeformHostDescriptors.SET_BOOLEAN_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_INTERPOLATED_FORM_METHOD,
                                WarpDeformHostDescriptors.PART_FORM_PARAM_DESCRIPTOR));
            case WarpDeformHostDescriptors.PART_SOURCE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.ADD_CHILD_METHOD,
                                WarpDeformHostDescriptors.ADD_CHILD_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REMOVE_CHILD_METHOD,
                                WarpDeformHostDescriptors.CONTROLLABLE_SOURCE_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REMOVE_CHILD_AT_METHOD,
                                WarpDeformHostDescriptors.SET_INT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REMOVE_ALL_CHILDREN_METHOD,
                                WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_VISIBLE_AND_LOCK_IN_HIERARCHY_METHOD,
                                WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_METHOD,
                                WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformHostDescriptors.PART_FORM_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_DRAW_ORDER_METHOD,
                                WarpDeformHostDescriptors.SET_INT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_RAW_DRAW_ORDER_METHOD,
                                WarpDeformHostDescriptors.SET_FLOAT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_METHOD,
                                WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformHostDescriptors.GLUE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_INTERPOLATED_FORM_METHOD,
                                WarpDeformHostDescriptors.GLUE_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_ANIMATED_FORM_METHOD,
                                WarpDeformHostDescriptors.ACFORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_ANIMATED_FORM_METHOD,
                                WarpDeformHostDescriptors.GLUE_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_LOCAL_ANIMATED_FORM_METHOD,
                                WarpDeformHostDescriptors.ACFORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_LOCAL_ANIMATED_FORM_METHOD,
                                WarpDeformHostDescriptors.GLUE_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_TARGET_ARTMESH_A_METHOD,
                                WarpDeformHostDescriptors.ART_MESH_SOURCE_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_TARGET_ARTMESH_B_METHOD,
                                WarpDeformHostDescriptors.ART_MESH_SOURCE_PARAM_DESCRIPTOR));
            case WarpDeformHostDescriptors.GLUE_FORM_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_INTENSITY_METHOD,
                                WarpDeformHostDescriptors.SET_FLOAT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.GLUE_FORM_BLEND_METHOD,
                                WarpDeformHostDescriptors.GLUE_FORM_BLEND_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.GLUE_FORM_INTERPOLATE_METHOD,
                                WarpDeformHostDescriptors.GLUE_FORM_INTERPOLATE_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_METHOD,
                                WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformHostDescriptors.GLUE_SOURCE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_TARGET_ARTMESH_A_GUID_METHOD,
                                WarpDeformHostDescriptors.SET_DRAWABLE_GUID_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_TARGET_ARTMESH_B_GUID_METHOD,
                                WarpDeformHostDescriptors.SET_DRAWABLE_GUID_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_METHOD,
                                WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_WEIGHTS_METHOD,
                                WarpDeformHostDescriptors.SET_FLOAT_ARRAY_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_BIND_VERTEX_UIDS_METHOD,
                                WarpDeformHostDescriptors.SET_LONG_ARRAY_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_KEYFORMS_METHOD,
                                WarpDeformHostDescriptors.SET_KEYFORMS_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_UPDATED_METHOD,
                                WarpDeformHostDescriptors.SET_UPDATED_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.ADD_BIND_VERTEX_METHOD,
                                WarpDeformHostDescriptors.ADD_BIND_VERTEX_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REMOVE_BIND_VERTEX_METHOD,
                                WarpDeformHostDescriptors.REMOVE_BIND_VERTEX_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.RESET_AFFECTS_METHOD,
                                WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_INSTANCE_METHOD,
                                WarpDeformHostDescriptors.CONTROLLABLE_PARAM_DESCRIPTOR));
            case WarpDeformHostDescriptors.DRAWABLE_SOURCE_SET_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_ADD_METHOD,
                                WarpDeformHostDescriptors.DRAWABLE_SET_ADD_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_REMOVE_METHOD,
                                WarpDeformHostDescriptors.DRAWABLE_SET_REMOVE_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_REMOVE_AT_METHOD,
                                WarpDeformHostDescriptors.SET_INT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_CLEAR_METHOD,
                                WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_METHOD,
                                WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.DESERIALIZE_METHOD,
                                WarpDeformHostDescriptors.DESERIALIZE_DESCRIPTOR));
            case WarpDeformHostDescriptors.DEFORMER_SOURCE_SET_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_ADD_METHOD,
                                WarpDeformHostDescriptors.DEFORMER_SET_ADD_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_REMOVE_METHOD,
                                WarpDeformHostDescriptors.DEFORMER_SET_REMOVE_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_REMOVE_AT_METHOD,
                                WarpDeformHostDescriptors.SET_INT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_CLEAR_METHOD,
                                WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_METHOD,
                                WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.DESERIALIZE_METHOD,
                                WarpDeformHostDescriptors.DESERIALIZE_DESCRIPTOR));
            case WarpDeformHostDescriptors.AFFECTER_SOURCE_SET_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_ADD_METHOD,
                                WarpDeformHostDescriptors.AFFECTER_SET_ADD_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_REMOVE_METHOD,
                                WarpDeformHostDescriptors.AFFECTER_SET_REMOVE_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_REMOVE_AT_METHOD,
                                WarpDeformHostDescriptors.SET_INT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_CLEAR_METHOD,
                                WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_METHOD,
                                WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.DESERIALIZE_METHOD,
                                WarpDeformHostDescriptors.DESERIALIZE_DESCRIPTOR));
            case WarpDeformHostDescriptors.PART_SOURCE_SET_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_ADD_METHOD,
                                WarpDeformHostDescriptors.PART_SET_ADD_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_REMOVE_METHOD,
                                WarpDeformHostDescriptors.PART_SET_REMOVE_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_REMOVE_AT_METHOD,
                                WarpDeformHostDescriptors.SET_INT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_CLEAR_METHOD,
                                WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_METHOD,
                                WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.DESERIALIZE_METHOD,
                                WarpDeformHostDescriptors.DESERIALIZE_DESCRIPTOR));
            case WarpDeformHostDescriptors.ART_MESH_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_ANIMATED_FORM_METHOD,
                                WarpDeformHostDescriptors.ACFORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_ANIMATED_FORM_METHOD,
                                WarpDeformHostDescriptors.ART_MESH_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_LOCAL_ANIMATED_FORM_METHOD,
                                WarpDeformHostDescriptors.ACFORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_LOCAL_ANIMATED_FORM_METHOD,
                                WarpDeformHostDescriptors.ART_MESH_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_INTERPOLATED_FORM_METHOD,
                                WarpDeformHostDescriptors.ART_MESH_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_DEFORMED_FORM_METHOD,
                                WarpDeformHostDescriptors.ART_MESH_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_COPIED_MESH_VERSION_METHOD,
                                WarpDeformHostDescriptors.SET_INT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.RECOVER_METHOD,
                                WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR));
            case WarpDeformHostDescriptors.ART_MESH_SOURCE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_KEYFORMS_METHOD,
                                WarpDeformHostDescriptors.SET_KEYFORMS_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_MESH_UPDATED_TEST_METHOD,
                                WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_METHOD,
                                WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_POSITIONS_METHOD,
                                WarpDeformHostDescriptors.SET_POSITIONS_DESCRIPTOR));
            case WarpDeformHostDescriptors.CART_MESH_FORM_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_POSITIONS_METHOD,
                                WarpDeformHostDescriptors.SET_POSITIONS_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_METHOD,
                                WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformHostDescriptors.AC_DRAWABLE_FORM_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_DRAW_ORDER_METHOD,
                                WarpDeformHostDescriptors.SET_INT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.REINIT_METHOD,
                                WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformHostDescriptors.AC_CONTROLLABLE_SOURCE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_VISIBLE_METHOD,
                                WarpDeformHostDescriptors.SET_BOOLEAN_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.INTERNAL_SET_VIS_LOCK_METHOD,
                                WarpDeformHostDescriptors.INTERNAL_SET_VIS_LOCK_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_PARENT_GUID_METHOD,
                                WarpDeformHostDescriptors.SET_PARENT_GUID_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.INTERNAL_SET_PARENT_METHOD,
                                WarpDeformHostDescriptors.INTERNAL_SET_PARENT_DESCRIPTOR));
            case WarpDeformHostDescriptors.GMESH_CONTAINER_OWNER ->
                List.of(new MethodSpec(
                        WarpDeformHostDescriptors.SET_MESH_METHOD, WarpDeformHostDescriptors.SET_MESH_DESCRIPTOR));
            case WarpDeformHostDescriptors.GMESH2_OWNER ->
                List.of(new MethodSpec(
                        WarpDeformHostDescriptors.SET_POSITIONS_METHOD,
                        WarpDeformHostDescriptors.SET_POSITIONS_DESCRIPTOR));
            case WarpDeformHostDescriptors.AC_PARAMETER_CONTROLLABLE_OWNER ->
                List.of(new MethodSpec(
                        WarpDeformHostDescriptors.RECOVER_METHOD, WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR));
            case WarpDeformHostDescriptors.AC_DEFORMER_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_DIRTY_DEFORMED_FORM_METHOD,
                                WarpDeformHostDescriptors.SET_BOOLEAN_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_COPIED_UPDATE_VERSION_METHOD,
                                WarpDeformHostDescriptors.SET_INT_DESCRIPTOR));
            case WarpDeformHostDescriptors.WARP_DEFORMER_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.TRANSFORM_CANVAS_TO_LOCAL_METHOD,
                                WarpDeformHostDescriptors.TRANSFORM_CANVAS_TO_LOCAL_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_ANIMATED_FORM_METHOD,
                                WarpDeformHostDescriptors.ACFORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_ANIMATED_FORM_METHOD,
                                WarpDeformHostDescriptors.WARP_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_LOCAL_ANIMATED_FORM_METHOD,
                                WarpDeformHostDescriptors.ACFORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_LOCAL_ANIMATED_FORM_METHOD,
                                WarpDeformHostDescriptors.WARP_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_INTERPOLATED_FORM_METHOD,
                                WarpDeformHostDescriptors.WARP_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_DEFORMED_FORM_METHOD,
                                WarpDeformHostDescriptors.WARP_FORM_PARAM_DESCRIPTOR));
            case WarpDeformHostDescriptors.ROT_DEFORMER_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_ANIMATED_FORM_METHOD,
                                WarpDeformHostDescriptors.ACFORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_ANIMATED_FORM_METHOD,
                                WarpDeformHostDescriptors.ROT_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_LOCAL_ANIMATED_FORM_METHOD,
                                WarpDeformHostDescriptors.ACFORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_LOCAL_ANIMATED_FORM_METHOD,
                                WarpDeformHostDescriptors.ROT_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_INTERPOLATED_FORM_METHOD,
                                WarpDeformHostDescriptors.ROT_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.SET_DEFORMED_FORM_METHOD,
                                WarpDeformHostDescriptors.ROT_FORM_PARAM_DESCRIPTOR));
            case WarpDeformHostDescriptors.ROT_FORM_OWNER ->
                List.of(new MethodSpec(
                        WarpDeformHostDescriptors.ROT_TRANSFORM_EXE_METHOD,
                        WarpDeformHostDescriptors.ROT_TRANSFORM_EXE_DESCRIPTOR));
            case WarpDeformHostDescriptors.SIMPLE_GRID_OWNER ->
                List.of(new MethodSpec(
                        WarpDeformHostDescriptors.GET01_EX_QUAD_METHOD,
                        WarpDeformHostDescriptors.GET01_EX_QUAD_DESCRIPTOR));
            case WarpDeformHostDescriptors.GRID_TRANSFORM_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformHostDescriptors.INVERSE_TRANSFORM_3_3_QUAD_METHOD,
                                WarpDeformHostDescriptors.INVERSE_TRANSFORM_3_3_QUAD_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformHostDescriptors.GRID_TRANSFORM_IS_INSIDE_METHOD,
                                WarpDeformHostDescriptors.GRID_TRANSFORM_IS_INSIDE_DESCRIPTOR));
            case WarpDeformHostDescriptors.BEZIER_GRID_OWNER ->
                List.of(new MethodSpec(
                        WarpDeformHostDescriptors.CREATE_POINTS_ON_BEZIER_METHOD,
                        WarpDeformHostDescriptors.CREATE_POINTS_ON_BEZIER_DESCRIPTOR));
            default -> {
                if (WarpDeformHostDescriptors.ALIAS_SOURCE_SET_OWNER.equals(owner)) {
                    yield List.of(
                            new MethodSpec(
                                    WarpDeformHostDescriptors.SET_ADD_METHOD,
                                    WarpDeformHostDescriptors.ALIAS_SET_ADD_DESCRIPTOR),
                            new MethodSpec(
                                    WarpDeformHostDescriptors.SET_REMOVE_METHOD,
                                    WarpDeformHostDescriptors.ALIAS_SET_REMOVE_DESCRIPTOR),
                            new MethodSpec(
                                    WarpDeformHostDescriptors.SET_REMOVE_AT_METHOD,
                                    WarpDeformHostDescriptors.SET_INT_DESCRIPTOR),
                            new MethodSpec(
                                    WarpDeformHostDescriptors.SET_CLEAR_METHOD,
                                    WarpDeformHostDescriptors.VOID_NO_ARG_DESCRIPTOR),
                            new MethodSpec(
                                    WarpDeformHostDescriptors.REINIT_METHOD,
                                    WarpDeformHostDescriptors.KEYFORM_REINIT_DESCRIPTOR),
                            new MethodSpec(
                                    WarpDeformHostDescriptors.DESERIALIZE_METHOD,
                                    WarpDeformHostDescriptors.DESERIALIZE_DESCRIPTOR));
                }
                throw new IllegalArgumentException("unsupported fixed owner: " + owner);
            }
        };
    }
}
