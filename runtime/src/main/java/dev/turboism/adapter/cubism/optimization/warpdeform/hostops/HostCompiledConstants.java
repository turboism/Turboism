package dev.turboism.adapter.cubism.optimization.warpdeform.hostops;

import dev.turboism.adapter.cubism.optimization.warpdeform.support.WarpDeformHostDescriptors;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Shared internal class names, JVM method descriptors, and sequence counters for compiled host accessor emitters.
 */
final class HostCompiledConstants {

    static final String CMODEL_OWNER = "com/live2d/cubism/doc/model/CModel";
    static final String CPARAM_SET_OWNER = "com/live2d/cubism/doc/model/param/CParameterSet";
    static final String CPARAM_OWNER = "com/live2d/cubism/doc/model/param/CParameter";
    static final String CPARAM_SRC_OWNER = "com/live2d/cubism/doc/model/param/CParameterSource";
    static final String CPARAM_GUID_OWNER = "com/live2d/type/CParameterGuid";
    static final String AC_DEFORMER_OWNER = "com/live2d/cubism/doc/model/deformer/ACDeformer";
    static final String AC_DEFORMER_SOURCE_OWNER = "com/live2d/cubism/doc/model/deformer/ACDeformerSource";
    static final String AC_DEFORMER_FORM_OWNER = "com/live2d/cubism/doc/model/deformer/ACDeformerForm";
    static final String AC_CONTROLLABLE_OWNER = "com/live2d/cubism/doc/model/ACParameterControllable";
    static final String AC_CONTROLLABLE_SOURCE_OWNER = "com/live2d/cubism/doc/model/ACParameterControllableSource";
    static final String AC_FORM_OWNER = "com/live2d/cubism/doc/model/ACForm";
    static final String ROT_DEFORMER_OWNER = "com/live2d/cubism/doc/model/deformer/rotation/CRotationDeformer";
    static final String CPART_OWNER = "com/live2d/cubism/doc/model/parts/CPart";
    static final String CPART_SOURCE_OWNER = "com/live2d/cubism/doc/model/parts/CPartSource";
    static final String CPART_GUID_OWNER = "com/live2d/type/CPartGuid";
    static final String GLUE_OWNER = "com/live2d/cubism/doc/model/affecter/glue/CGlue";
    static final String GLUE_SOURCE_OWNER = "com/live2d/cubism/doc/model/affecter/glue/CGlueSource";
    static final String GLUE_FORM_OWNER = "com/live2d/cubism/doc/model/affecter/glue/CGlueForm";
    static final String AC_AFFECTER_OWNER = "com/live2d/cubism/doc/model/affecter/ACAffecter";
    static final String DEFORMER_GUID_OWNER = "com/live2d/type/CDeformerGuid";
    static final String DRAWABLE_GUID_OWNER = "com/live2d/type/CDrawableGuid";
    static final String COORD_TYPE_OWNER = "com/live2d/doc/CoordType";
    static final String CFLOAT_COLOR_OWNER = "com/live2d/type/CFloatColor";
    static final String KEYFORM_GRID_SOURCE_OWNER = "com/live2d/cubism/doc/model/interpolator/KeyformGridSource";
    static final String MORPH_SET_OWNER = "com/live2d/cubism/doc/model/morphTarget/KeyFormMorphTargetSet";
    static final String EXT_MORPH_SET_OWNER =
            "com/live2d/cubism/doc/model/morphTarget/extendedInterpolation/ExtendedKeyFormMorphTargetSet";
    static final String ICOPYABLE_OWNER = "com/live2d/core/ICopyable";
    static final String IBLENDABLE_OWNER = "com/live2d/core/IBlendable";

    static final String GENERATED_PACKAGE_PREFIX =
            HostCompiledConstants.class.getPackageName().replace('.', '/') + "/";
    static final String GENERATED_CLASS_PREFIX = GENERATED_PACKAGE_PREFIX + "CompiledHostOps_";
    static final String OVERLAY_CLASS_PREFIX = GENERATED_PACKAGE_PREFIX + "CompiledOverlayOps_";
    static final String OPS_INTERNAL = HostOps.class.getName().replace('.', '/');
    static final String OVERLAY_OPS_INTERNAL = OverlayOps.class.getName().replace('.', '/');
    static final String OBJECT_INTERNAL = "java/lang/Object";
    static final String OBJECT_CTORS_DESC = "()V";

    static final String CMODEL = CMODEL_OWNER;
    static final String CPARAM_SET = CPARAM_SET_OWNER;
    static final String CPARAM = CPARAM_OWNER;
    static final String CPARAM_SRC = CPARAM_SRC_OWNER;
    static final String AC_CONTROLLABLE = AC_CONTROLLABLE_OWNER;
    static final String AC_CONTROLLABLE_SRC = AC_CONTROLLABLE_SOURCE_OWNER;
    static final String AC_FORM = AC_FORM_OWNER;
    static final String AC_DEFORMER = AC_DEFORMER_OWNER;
    static final String AC_DEFORMER_FORM = AC_DEFORMER_FORM_OWNER;
    static final String AC_DEFORMER_SRC = AC_DEFORMER_SOURCE_OWNER;
    static final String WARP_FORM = WarpDeformHostDescriptors.WARP_FORM_OWNER;
    static final String WARP_DEFORMER = WarpDeformHostDescriptors.WARP_DEFORMER_OWNER;
    static final String ROT_FORM = WarpDeformHostDescriptors.ROT_FORM_OWNER;
    static final String ROT_DEFORMER = ROT_DEFORMER_OWNER;
    static final String ART_MESH = WarpDeformHostDescriptors.ART_MESH_OWNER;
    static final String ART_MESH_FORM = WarpDeformHostDescriptors.CART_MESH_FORM_OWNER;
    static final String ART_MESH_SRC = WarpDeformHostDescriptors.ART_MESH_SOURCE_OWNER;
    static final String CPART = CPART_OWNER;
    static final String CPART_SRC = CPART_SOURCE_OWNER;
    static final String CGLUE = GLUE_OWNER;
    static final String CGLUE_SRC = GLUE_SOURCE_OWNER;
    static final String CGLUE_FORM = GLUE_FORM_OWNER;
    static final String AC_AFFECTER = AC_AFFECTER_OWNER;
    static final String CFLOAT_COLOR = CFLOAT_COLOR_OWNER;
    static final String CFLOAT_COLOR_DESC = "L" + CFLOAT_COLOR + ";";
    static final String COORD_TYPE = COORD_TYPE_OWNER;
    static final String ICOPYABLE = ICOPYABLE_OWNER;
    static final String IBLENDABLE = IBLENDABLE_OWNER;
    static final String TRANSFORM_D = WarpDeformHostDescriptors.TRANSFORM_INTERFACE_OWNER;
    static final String KEYFORM_GRID_SRC = KEYFORM_GRID_SOURCE_OWNER;
    static final String KEYFORM_BINDING_SRC = WarpDeformHostDescriptors.KEYFORM_BINDING_SOURCE_OWNER;
    static final String CPART_GUID = CPART_GUID_OWNER;
    static final String MORPH_SET = MORPH_SET_OWNER;
    static final String EXT_MORPH_SET = EXT_MORPH_SET_OWNER;
    static final String CDEFORMER_GUID = DEFORMER_GUID_OWNER;
    static final String CDRAWABLE_GUID = DRAWABLE_GUID_OWNER;
    static final String CPARAM_GUID = CPARAM_GUID_OWNER;
    static final String GMESH_CONTAINER = WarpDeformHostDescriptors.GMESH_CONTAINER_OWNER;
    static final String GMESH_BASE = WarpDeformHostDescriptors.MESH_BASE_OWNER;
    static final String GENTITY = WarpDeformHostDescriptors.GENTITY_OWNER;
    static final String GTRANSFORM = WarpDeformHostDescriptors.GTRANSFORM_OWNER;
    static final String GVECTOR3 = WarpDeformHostDescriptors.GVECTOR3_OWNER;
    static final String GSIMPLE_MESH_ENTITY = WarpDeformHostDescriptors.SIMPLE_MESH_ENTITY_OWNER;
    static final String GSIMPLE_LINES_ENTITY = WarpDeformHostDescriptors.SIMPLE_LINES_ENTITY_OWNER;
    static final String AG_RENDERER = WarpDeformHostDescriptors.RENDERER_OWNER;
    static final String GMESH_RENDERER = WarpDeformHostDescriptors.GMESH_RENDERER_OWNER;
    static final String GLINE_RENDERER = WarpDeformHostDescriptors.GLINE_RENDERER_OWNER;
    static final String GMATERIAL = WarpDeformHostDescriptors.GMATERIAL_OWNER;
    static final String SORTING_LAYER = WarpDeformHostDescriptors.SORTING_LAYER_OWNER;
    static final String FLOAT_BUFFER = WarpDeformHostDescriptors.FLOAT_BUFFER_OWNER;
    static final String INT_BUFFER = WarpDeformHostDescriptors.INT_BUFFER_OWNER;
    static final String CCOLOR = WarpDeformHostDescriptors.CCOLOR_OWNER;
    static final String COPY_INFO = WarpDeformHostDescriptors.COPY_INFO_OWNER;
    static final String CARRAY_LIST = WarpDeformHostDescriptors.CARRAY_LIST_OWNER;

    static final String DESC_OBJ_TO_OBJ = "(Ljava/lang/Object;)Ljava/lang/Object;";
    static final String DESC_OBJ_TO_LIST = "(Ljava/lang/Object;)Ljava/util/List;";
    static final String DESC_OBJ_TO_INT = "(Ljava/lang/Object;)I";
    static final String DESC_OBJ_TO_LONG = "(Ljava/lang/Object;)J";
    static final String DESC_OBJ_TO_FLOAT = "(Ljava/lang/Object;)F";
    static final String DESC_OBJ_TO_BOOL = "(Ljava/lang/Object;)Z";
    static final String DESC_OBJ_TO_FLOATS = "(Ljava/lang/Object;)[F";
    static final String DESC_OBJ_TO_INTS = "(Ljava/lang/Object;)[I";
    static final String DESC_OBJ_TO_LONGS = "(Ljava/lang/Object;)[J";
    static final String DESC_OBJ_VOID = "(Ljava/lang/Object;)V";
    static final String DESC_OBJ_OBJ_VOID = "(Ljava/lang/Object;Ljava/lang/Object;)V";
    static final String DESC_OBJ_INT_VOID = "(Ljava/lang/Object;I)V";
    static final String DESC_OBJ_FLOATS_VOID = "(Ljava/lang/Object;[F)V";
    static final String DESC_OBJ_INTS_VOID = "(Ljava/lang/Object;[I)V";
    static final String DESC_OBJ_BOOL_VOID = "(Ljava/lang/Object;Z)V";
    static final String DESC_OBJ_FLOAT_VOID = "(Ljava/lang/Object;F)V";
    static final String DESC_OBJ_LONG_VOID = "(Ljava/lang/Object;J)V";
    static final String DESC_OBJ_OBJ_OBJ = "(Ljava/lang/Object;Ljava/lang/Object;)Ljava/lang/Object;";
    static final String DESC_OBJ_OBJ_BOOL = "(Ljava/lang/Object;Ljava/lang/Object;)Z";
    static final String DESC_OBJ_OBJ_BOOL_VOID = "(Ljava/lang/Object;Ljava/lang/Object;Z)V";
    static final String DESC_OBJ_OBJ_OBJ_VOID = "(Ljava/lang/Object;Ljava/lang/Object;Ljava/lang/Object;)V";
    static final String DESC_OBJ_OBJ_FLOAT_VOID = "(Ljava/lang/Object;Ljava/lang/Object;F)V";

    static final AtomicLong CLASS_SEQ = new AtomicLong(0L);
    static final float UNIT_SCALE = 1.0f;

    private HostCompiledConstants() {}
}
