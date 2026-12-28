package dev.turboism.adapter.cubism.optimization.warpdeform;

import java.util.List;
import java.util.Map;

/**
 * Reviewed method specifications rewritten by {@link WarpDeformEditTransformer}.
 */
final class WarpDeformEditMethodCatalog {

    record MethodSpec(String name, String descriptor) {}

    record MethodKey(String owner, String name, String descriptor) {}

    private WarpDeformEditMethodCatalog() {}

    static List<MethodSpec> buildKeyformGridMethodSpecs() {
        final List<MethodSpec> specs =
                new java.util.ArrayList<>(2 + WarpDeformEditTarget.KEYFORM_GRID_MUTATOR_DESCRIPTORS.size());
        specs.add(new MethodSpec(
                WarpDeformEditTarget.FIND_KEYFORM_METHOD, WarpDeformEditTarget.FIND_KEYFORM_DEFAULT_DESCRIPTOR));
        specs.add(new MethodSpec(
                WarpDeformEditTarget.FIND_KEYFORM_METHOD, WarpDeformEditTarget.FIND_KEYFORM_SEARCH_DESCRIPTOR));
        for (final Map.Entry<String, String> entry : WarpDeformEditTarget.KEYFORM_GRID_MUTATOR_DESCRIPTORS.entrySet()) {
            specs.add(new MethodSpec(entry.getKey(), entry.getValue()));
        }
        return List.copyOf(specs);
    }

    static List<MethodSpec> fixedMethodsFor(final String owner) {
        if (WarpDeformEditTarget.ROT_HELPER_OWNER.equals(owner)) {
            return List.of(
                    new MethodSpec(WarpDeformEditTarget.ROT_HELPER_METHOD, WarpDeformEditTarget.ROT_HELPER_DESCRIPTOR));
        }
        if (WarpDeformEditTarget.EXTENSION_BEZIER_EVAL_OWNER.equals(owner)) {
            return List.of(new MethodSpec(
                    WarpDeformEditTarget.EXTENSION_METHOD_A,
                    WarpDeformEditTarget.EXTENSION_BEZIER_DRAG_EVAL_DESCRIPTOR));
        }
        if (WarpDeformEditTarget.EXTENSION_BEZIER_MATH_OWNER.equals(owner)) {
            return List.of(
                    new MethodSpec(
                            WarpDeformEditTarget.EXTENSION_METHOD_A,
                            WarpDeformEditTarget.EXTENSION_COONS_EVAL_DESCRIPTOR),
                    new MethodSpec(
                            WarpDeformEditTarget.EXTENSION_METHOD_A,
                            WarpDeformEditTarget.EXTENSION_COONS_INVERT_DESCRIPTOR),
                    new MethodSpec(
                            WarpDeformEditTarget.EXTENSION_METHOD_A,
                            WarpDeformEditTarget.EXTENSION_BICUBIC_EVAL_DESCRIPTOR));
        }
        return switch (owner) {
            case WarpDeformEditTarget.ACFORM_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_UPDATED_METHOD, WarpDeformEditTarget.SET_UPDATED_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformEditTarget.KEYFORM_BINDING_SOURCE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.GET_KEY_INDICES_IN_RANGE_METHOD,
                                WarpDeformEditTarget.GET_KEY_INDICES_IN_RANGE_DESCRIPTOR),
                        new MethodSpec(WarpDeformEditTarget.SET_KEYS_METHOD, WarpDeformEditTarget.SET_KEYS_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformEditTarget.KEYFORM_GRID_SOURCE_OWNER -> buildKeyformGridMethodSpecs();
            case WarpDeformEditTarget.WARP_FORM_OWNER ->
                // Preserve native Arrays.copyOf allocation in reinit so Bezier drag baselines stay unaliased.
                List.of(new MethodSpec(
                        WarpDeformEditTarget.FORM_IS_INSIDE_METHOD, WarpDeformEditTarget.FORM_IS_INSIDE_DESCRIPTOR));
            case WarpDeformEditTarget.WARP_SOURCE_OWNER ->
                // Preserve native Arrays.copyOf allocation in reinitInstance so CSimpleGrid baselines stay unaliased.
                List.of(new MethodSpec(
                        WarpDeformEditTarget.SET_KEYFORMS_METHOD, WarpDeformEditTarget.SET_KEYFORMS_DESCRIPTOR));
            case WarpDeformEditTarget.AC_DEFORMER_SOURCE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_UPDATED_FLAG_METHOD,
                                WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_TARGET_DEFORMER_GUID_METHOD,
                                WarpDeformEditTarget.SET_TARGET_DEFORMER_GUID_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformEditTarget.AC_DRAWABLE_SOURCE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_TARGET_DEFORMER_GUID_METHOD,
                                WarpDeformEditTarget.SET_TARGET_DEFORMER_GUID_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformEditTarget.MODEL_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_MODEL_INSTANCE_METHOD,
                                WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.UPDATE_DICTIONARIES_METHOD,
                                WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_MODEL_SOURCE_METHOD,
                                WarpDeformEditTarget.SET_MODEL_SOURCE_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.DISPOSE_METHOD, WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR));
            case WarpDeformEditTarget.MODEL_SOURCE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.ADD_CONTROLLABLE_SOURCE_METHOD,
                                WarpDeformEditTarget.CONTROLLABLE_SOURCE_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REMOVE_CONTROLLABLE_SOURCE_METHOD,
                                WarpDeformEditTarget.CONTROLLABLE_SOURCE_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.UPDATE_MODEL_INSTANCES_METHOD,
                                WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.UPDATE_VISIBLE_LOCK_HIERARCHY_METHOD,
                                WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.DESERIALIZE_METHOD, WarpDeformEditTarget.DESERIALIZE_DESCRIPTOR));
            case WarpDeformEditTarget.PART_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_VISIBLE_METHOD, WarpDeformEditTarget.SET_BOOLEAN_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_INTERPOLATED_FORM_METHOD,
                                WarpDeformEditTarget.PART_FORM_PARAM_DESCRIPTOR));
            case WarpDeformEditTarget.PART_SOURCE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.ADD_CHILD_METHOD, WarpDeformEditTarget.ADD_CHILD_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REMOVE_CHILD_METHOD,
                                WarpDeformEditTarget.CONTROLLABLE_SOURCE_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REMOVE_CHILD_AT_METHOD, WarpDeformEditTarget.SET_INT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REMOVE_ALL_CHILDREN_METHOD,
                                WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_VISIBLE_AND_LOCK_IN_HIERARCHY_METHOD,
                                WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformEditTarget.PART_FORM_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_DRAW_ORDER_METHOD, WarpDeformEditTarget.SET_INT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_RAW_DRAW_ORDER_METHOD,
                                WarpDeformEditTarget.SET_FLOAT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformEditTarget.GLUE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_INTERPOLATED_FORM_METHOD,
                                WarpDeformEditTarget.GLUE_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_ANIMATED_FORM_METHOD,
                                WarpDeformEditTarget.ACFORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_ANIMATED_FORM_METHOD,
                                WarpDeformEditTarget.GLUE_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_LOCAL_ANIMATED_FORM_METHOD,
                                WarpDeformEditTarget.ACFORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_LOCAL_ANIMATED_FORM_METHOD,
                                WarpDeformEditTarget.GLUE_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_TARGET_ARTMESH_A_METHOD,
                                WarpDeformEditTarget.ART_MESH_SOURCE_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_TARGET_ARTMESH_B_METHOD,
                                WarpDeformEditTarget.ART_MESH_SOURCE_PARAM_DESCRIPTOR));
            case WarpDeformEditTarget.GLUE_FORM_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_INTENSITY_METHOD, WarpDeformEditTarget.SET_FLOAT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.GLUE_FORM_BLEND_METHOD,
                                WarpDeformEditTarget.GLUE_FORM_BLEND_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.GLUE_FORM_INTERPOLATE_METHOD,
                                WarpDeformEditTarget.GLUE_FORM_INTERPOLATE_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformEditTarget.GLUE_SOURCE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_TARGET_ARTMESH_A_GUID_METHOD,
                                WarpDeformEditTarget.SET_DRAWABLE_GUID_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_TARGET_ARTMESH_B_GUID_METHOD,
                                WarpDeformEditTarget.SET_DRAWABLE_GUID_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_WEIGHTS_METHOD,
                                WarpDeformEditTarget.SET_FLOAT_ARRAY_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_BIND_VERTEX_UIDS_METHOD,
                                WarpDeformEditTarget.SET_LONG_ARRAY_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_KEYFORMS_METHOD, WarpDeformEditTarget.SET_KEYFORMS_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_UPDATED_METHOD, WarpDeformEditTarget.SET_UPDATED_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.ADD_BIND_VERTEX_METHOD,
                                WarpDeformEditTarget.ADD_BIND_VERTEX_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REMOVE_BIND_VERTEX_METHOD,
                                WarpDeformEditTarget.REMOVE_BIND_VERTEX_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.RESET_AFFECTS_METHOD, WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_INSTANCE_METHOD,
                                WarpDeformEditTarget.CONTROLLABLE_PARAM_DESCRIPTOR));
            case WarpDeformEditTarget.DRAWABLE_SOURCE_SET_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_ADD_METHOD, WarpDeformEditTarget.DRAWABLE_SET_ADD_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_REMOVE_METHOD,
                                WarpDeformEditTarget.DRAWABLE_SET_REMOVE_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_REMOVE_AT_METHOD, WarpDeformEditTarget.SET_INT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_CLEAR_METHOD, WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.DESERIALIZE_METHOD, WarpDeformEditTarget.DESERIALIZE_DESCRIPTOR));
            case WarpDeformEditTarget.DEFORMER_SOURCE_SET_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_ADD_METHOD, WarpDeformEditTarget.DEFORMER_SET_ADD_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_REMOVE_METHOD,
                                WarpDeformEditTarget.DEFORMER_SET_REMOVE_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_REMOVE_AT_METHOD, WarpDeformEditTarget.SET_INT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_CLEAR_METHOD, WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.DESERIALIZE_METHOD, WarpDeformEditTarget.DESERIALIZE_DESCRIPTOR));
            case WarpDeformEditTarget.AFFECTER_SOURCE_SET_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_ADD_METHOD, WarpDeformEditTarget.AFFECTER_SET_ADD_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_REMOVE_METHOD,
                                WarpDeformEditTarget.AFFECTER_SET_REMOVE_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_REMOVE_AT_METHOD, WarpDeformEditTarget.SET_INT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_CLEAR_METHOD, WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.DESERIALIZE_METHOD, WarpDeformEditTarget.DESERIALIZE_DESCRIPTOR));
            case WarpDeformEditTarget.PART_SOURCE_SET_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_ADD_METHOD, WarpDeformEditTarget.PART_SET_ADD_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_REMOVE_METHOD,
                                WarpDeformEditTarget.PART_SET_REMOVE_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_REMOVE_AT_METHOD, WarpDeformEditTarget.SET_INT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_CLEAR_METHOD, WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.DESERIALIZE_METHOD, WarpDeformEditTarget.DESERIALIZE_DESCRIPTOR));
            case WarpDeformEditTarget.ART_MESH_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_ANIMATED_FORM_METHOD,
                                WarpDeformEditTarget.ACFORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_ANIMATED_FORM_METHOD,
                                WarpDeformEditTarget.ART_MESH_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_LOCAL_ANIMATED_FORM_METHOD,
                                WarpDeformEditTarget.ACFORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_LOCAL_ANIMATED_FORM_METHOD,
                                WarpDeformEditTarget.ART_MESH_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_INTERPOLATED_FORM_METHOD,
                                WarpDeformEditTarget.ART_MESH_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_DEFORMED_FORM_METHOD,
                                WarpDeformEditTarget.ART_MESH_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_COPIED_MESH_VERSION_METHOD,
                                WarpDeformEditTarget.SET_INT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.RECOVER_METHOD, WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR));
            case WarpDeformEditTarget.ART_MESH_SOURCE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_KEYFORMS_METHOD, WarpDeformEditTarget.SET_KEYFORMS_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_MESH_UPDATED_TEST_METHOD,
                                WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_POSITIONS_METHOD,
                                WarpDeformEditTarget.SET_POSITIONS_DESCRIPTOR));
            case WarpDeformEditTarget.CART_MESH_FORM_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_POSITIONS_METHOD,
                                WarpDeformEditTarget.SET_POSITIONS_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformEditTarget.AC_DRAWABLE_FORM_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_DRAW_ORDER_METHOD, WarpDeformEditTarget.SET_INT_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR));
            case WarpDeformEditTarget.AC_CONTROLLABLE_SOURCE_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_VISIBLE_METHOD, WarpDeformEditTarget.SET_BOOLEAN_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.INTERNAL_SET_VIS_LOCK_METHOD,
                                WarpDeformEditTarget.INTERNAL_SET_VIS_LOCK_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_PARENT_GUID_METHOD,
                                WarpDeformEditTarget.SET_PARENT_GUID_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.INTERNAL_SET_PARENT_METHOD,
                                WarpDeformEditTarget.INTERNAL_SET_PARENT_DESCRIPTOR));
            case WarpDeformEditTarget.GMESH_CONTAINER_OWNER ->
                List.of(new MethodSpec(WarpDeformEditTarget.SET_MESH_METHOD, WarpDeformEditTarget.SET_MESH_DESCRIPTOR));
            case WarpDeformEditTarget.GMESH2_OWNER ->
                List.of(new MethodSpec(
                        WarpDeformEditTarget.SET_POSITIONS_METHOD, WarpDeformEditTarget.SET_POSITIONS_DESCRIPTOR));
            case WarpDeformEditTarget.AC_PARAMETER_CONTROLLABLE_OWNER ->
                List.of(new MethodSpec(
                        WarpDeformEditTarget.RECOVER_METHOD, WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR));
            case WarpDeformEditTarget.AC_DEFORMER_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_DIRTY_DEFORMED_FORM_METHOD,
                                WarpDeformEditTarget.SET_BOOLEAN_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_COPIED_UPDATE_VERSION_METHOD,
                                WarpDeformEditTarget.SET_INT_DESCRIPTOR));
            case WarpDeformEditTarget.WARP_DEFORMER_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.TRANSFORM_CANVAS_TO_LOCAL_METHOD,
                                WarpDeformEditTarget.TRANSFORM_CANVAS_TO_LOCAL_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_ANIMATED_FORM_METHOD,
                                WarpDeformEditTarget.ACFORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_ANIMATED_FORM_METHOD,
                                WarpDeformEditTarget.WARP_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_LOCAL_ANIMATED_FORM_METHOD,
                                WarpDeformEditTarget.ACFORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_LOCAL_ANIMATED_FORM_METHOD,
                                WarpDeformEditTarget.WARP_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_INTERPOLATED_FORM_METHOD,
                                WarpDeformEditTarget.WARP_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_DEFORMED_FORM_METHOD,
                                WarpDeformEditTarget.WARP_FORM_PARAM_DESCRIPTOR));
            case WarpDeformEditTarget.ROT_DEFORMER_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.SET_ANIMATED_FORM_METHOD,
                                WarpDeformEditTarget.ACFORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_ANIMATED_FORM_METHOD,
                                WarpDeformEditTarget.ROT_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_LOCAL_ANIMATED_FORM_METHOD,
                                WarpDeformEditTarget.ACFORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_LOCAL_ANIMATED_FORM_METHOD,
                                WarpDeformEditTarget.ROT_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_INTERPOLATED_FORM_METHOD,
                                WarpDeformEditTarget.ROT_FORM_PARAM_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.SET_DEFORMED_FORM_METHOD,
                                WarpDeformEditTarget.ROT_FORM_PARAM_DESCRIPTOR));
            case WarpDeformEditTarget.ROT_FORM_OWNER ->
                List.of(new MethodSpec(
                        WarpDeformEditTarget.ROT_TRANSFORM_EXE_METHOD,
                        WarpDeformEditTarget.ROT_TRANSFORM_EXE_DESCRIPTOR));
            case WarpDeformEditTarget.SIMPLE_GRID_OWNER ->
                List.of(new MethodSpec(
                        WarpDeformEditTarget.GET01_EX_QUAD_METHOD, WarpDeformEditTarget.GET01_EX_QUAD_DESCRIPTOR));
            case WarpDeformEditTarget.GRID_TRANSFORM_OWNER ->
                List.of(
                        new MethodSpec(
                                WarpDeformEditTarget.INVERSE_TRANSFORM_3_3_QUAD_METHOD,
                                WarpDeformEditTarget.INVERSE_TRANSFORM_3_3_QUAD_DESCRIPTOR),
                        new MethodSpec(
                                WarpDeformEditTarget.GRID_TRANSFORM_IS_INSIDE_METHOD,
                                WarpDeformEditTarget.GRID_TRANSFORM_IS_INSIDE_DESCRIPTOR));
            case WarpDeformEditTarget.BEZIER_GRID_OWNER ->
                List.of(new MethodSpec(
                        WarpDeformEditTarget.CREATE_POINTS_ON_BEZIER_METHOD,
                        WarpDeformEditTarget.CREATE_POINTS_ON_BEZIER_DESCRIPTOR));
            default -> {
                if (WarpDeformEditTarget.ALIAS_SOURCE_SET_OWNER.equals(owner)) {
                    yield List.of(
                            new MethodSpec(
                                    WarpDeformEditTarget.SET_ADD_METHOD, WarpDeformEditTarget.ALIAS_SET_ADD_DESCRIPTOR),
                            new MethodSpec(
                                    WarpDeformEditTarget.SET_REMOVE_METHOD,
                                    WarpDeformEditTarget.ALIAS_SET_REMOVE_DESCRIPTOR),
                            new MethodSpec(
                                    WarpDeformEditTarget.SET_REMOVE_AT_METHOD, WarpDeformEditTarget.SET_INT_DESCRIPTOR),
                            new MethodSpec(
                                    WarpDeformEditTarget.SET_CLEAR_METHOD, WarpDeformEditTarget.VOID_NO_ARG_DESCRIPTOR),
                            new MethodSpec(
                                    WarpDeformEditTarget.REINIT_METHOD, WarpDeformEditTarget.KEYFORM_REINIT_DESCRIPTOR),
                            new MethodSpec(
                                    WarpDeformEditTarget.DESERIALIZE_METHOD,
                                    WarpDeformEditTarget.DESERIALIZE_DESCRIPTOR));
                }
                throw new IllegalArgumentException("unsupported fixed owner: " + owner);
            }
        };
    }
}
