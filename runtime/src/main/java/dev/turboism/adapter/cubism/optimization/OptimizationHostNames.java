package dev.turboism.adapter.cubism.optimization;

/**
 * Reviewed host-name mappings for the Cubism optimization subtree.
 *
 * <p>One baseline table supplies every reviewed host generation. Static fields resolve once at
 * class initialization, so hot paths never parse resources or query tables.</p>
 */
public final class OptimizationHostNames {

    /** Resource base name of the optimization host-name table. */
    private static final String TABLE = "optimization-host-names";

    public static final String FRAME_TIME_OWNER = TargetClassTable.baselineValue(TABLE, "frameTimeOwner");
    public static final String GRAPH_HANDLE_OWNER = TargetClassTable.baselineValue(TABLE, "graphHandleOwner");
    public static final String GRAPH_SWITCH_MAP_OWNER = TargetClassTable.baselineValue(TABLE, "graphSwitchMapOwner");
    public static final String TRACK_CONTEXT_E_OWNER = TargetClassTable.baselineValue(TABLE, "trackContextEOwner");
    public static final String TRACK_CONTEXT_F_OWNER = TargetClassTable.baselineValue(TABLE, "trackContextFOwner");
    public static final String TRACK_CONTEXT_H_OWNER = TargetClassTable.baselineValue(TABLE, "trackContextHOwner");
    public static final String TIMELINE_UTILS_S_OWNER = TargetClassTable.baselineValue(TABLE, "timelineUtilsSOwner");
    public static final String TIMELINE_UTILS_V_OWNER = TargetClassTable.baselineValue(TABLE, "timelineUtilsVOwner");
    public static final String DESC_PAINT_EXE = TargetClassTable.baselineValue(TABLE, "descPaintExe");
    public static final String DESC_DRAW_CURVE = TargetClassTable.baselineValue(TABLE, "descDrawCurve");
    public static final String METHOD_TIMELINE_FRAME_B = TargetClassTable.baselineValue(TABLE, "methodTimelineFrameB");
    public static final String METHOD_TIMELINE_FRAME_C = TargetClassTable.baselineValue(TABLE, "methodTimelineFrameC");
    public static final String CORE_TIMELINE_OWNER = TargetClassTable.baselineValue(TABLE, "coreTimelineOwner");
    public static final String LOG_INVOKE_METHOD = TargetClassTable.baselineValue(TABLE, "logInvokeMethod");
    public static final String GRAPHICS_WRAPPER_OWNER = TargetClassTable.baselineValue(TABLE, "graphicsWrapperOwner");
    public static final String CORE_TIMELINE_INFO_OWNER =
            TargetClassTable.baselineValue(TABLE, "coreTimelineInfoOwner");
    public static final String FIELD_SINGLETON_A = TargetClassTable.baselineValue(TABLE, "fieldSingletonA");
    public static final String LOG_INVOKE_METHOD2 = TargetClassTable.baselineValue(TABLE, "logInvokeMethod2");
    public static final String COMPARE_STUB_A = TargetClassTable.baselineValue(TABLE, "compareStubA");
    public static final String DRAW_LINE_METHOD = TargetClassTable.baselineValue(TABLE, "drawLineMethod");
    public static final String DRAW_TEXT_METHOD = TargetClassTable.baselineValue(TABLE, "drawTextMethod");
    public static final String DRAW_COLOR_METHOD = TargetClassTable.baselineValue(TABLE, "drawColorMethod");
    public static final String DRAW_SHAPE_METHOD = TargetClassTable.baselineValue(TABLE, "drawShapeMethod");
    public static final String DRAW_STROKE_METHOD = TargetClassTable.baselineValue(TABLE, "drawStrokeMethod");
    public static final String DRAW_FILL_RECT_METHOD = TargetClassTable.baselineValue(TABLE, "drawFillRectMethod");
    public static final String DRAW_RECT_METHOD = TargetClassTable.baselineValue(TABLE, "drawRectMethod");
    public static final String FONT_QUERY_METHOD = TargetClassTable.baselineValue(TABLE, "fontQueryMethod");
    public static final String CONFIRM_LOOP = TargetClassTable.baselineValue(TABLE, "confirmLoop");
    public static final String TEXTURE_UPDATE_LOOP = TargetClassTable.baselineValue(TABLE, "textureUpdateLoop");
    public static final String TILE_HELPER_TARGETS1 = TargetClassTable.baselineValue(TABLE, "tileHelperTargets1");
    public static final String TILE_HELPER_TARGETS2 = TargetClassTable.baselineValue(TABLE, "tileHelperTargets2");
    public static final String TILE_HELPER_TARGETS3 = TargetClassTable.baselineValue(TABLE, "tileHelperTargets3");
    public static final String SETUP_CACHE_DESC = TargetClassTable.baselineValue(TABLE, "setupCacheDesc");
    public static final String SETUP_CACHE_COMMIT_DESC = TargetClassTable.baselineValue(TABLE, "setupCacheCommitDesc");
    public static final String G_TILE_METHOD = TargetClassTable.baselineValue(TABLE, "gTileMethod");
    public static final String CONFIRM_METHOD = TargetClassTable.baselineValue(TABLE, "confirmMethod");
    public static final String CONFIRM_DESC = TargetClassTable.baselineValue(TABLE, "confirmDesc");
    public static final String PROGRESS_INTERNAL = TargetClassTable.baselineValue(TABLE, "progressInternal");
    public static final String CONFIRM_TASK_CTOR_OWNER = TargetClassTable.baselineValue(TABLE, "confirmTaskCtorOwner");
    public static final String IMAGE_RESOURCE_CTOR_DESC =
            TargetClassTable.baselineValue(TABLE, "imageResourceCtorDesc");
    public static final String PAGE_LAMBDA = TargetClassTable.baselineValue(TABLE, "pageLambda");
    public static final String CLASS_PROGRESS = TargetClassTable.baselineValue(TABLE, "classProgress");
    public static final String CLASS_COLOR_TYPE = TargetClassTable.baselineValue(TABLE, "classColorType");
    public static final String FIELD_ARGB_TYPE = TargetClassTable.baselineValue(TABLE, "fieldArgbType");
    public static final String CLASS_PROGRESS2 = TargetClassTable.baselineValue(TABLE, "classProgress2");
    public static final String CLASS_EDGE_HELPER50 = TargetClassTable.baselineValue(TABLE, "classEdgeHelper50");
    public static final String CLASS_EDGE_HELPER52 = TargetClassTable.baselineValue(TABLE, "classEdgeHelper52");
    public static final String CLASS_GRAPHICS_HINTS = TargetClassTable.baselineValue(TABLE, "classGraphicsHints");
    public static final String METHOD_DESC = TargetClassTable.baselineValue(TABLE, "methodDesc");
    public static final String SETUP_DESC = TargetClassTable.baselineValue(TABLE, "setupDesc");
    public static final String METHOD_NAME = TargetClassTable.baselineValue(TABLE, "methodName");
    public static final String INSPECTOR_OWNER = TargetClassTable.baselineValue(TABLE, "inspectorOwner");
    public static final String EDIT_CONTROLLER_OWNER = TargetClassTable.baselineValue(TABLE, "editControllerOwner");
    public static final String LAYER_UPDATE_EVENT_OWNER =
            TargetClassTable.baselineValue(TABLE, "layerUpdateEventOwner");
    public static final String DATA_MODEL_COMPANION_OWNER =
            TargetClassTable.baselineValue(TABLE, "dataModelCompanionOwner");
    public static final String RENDER_MODE_OWNER = TargetClassTable.baselineValue(TABLE, "renderModeOwner");
    public static final String VIEWPORT_CANVAS_OWNER = TargetClassTable.baselineValue(TABLE, "viewportCanvasOwner");
    public static final String ROBOT_OWNER = TargetClassTable.baselineValue(TABLE, "robotOwner");
    public static final String DRAW_EXE_DESCRIPTOR = TargetClassTable.baselineValue(TABLE, "drawExeDescriptor");
    public static final String CANVAS_RENDER_METHOD = TargetClassTable.baselineValue(TABLE, "canvasRenderMethod");
    public static final String UNIT_LAYER_UPDATED_METHOD =
            TargetClassTable.baselineValue(TABLE, "unitLayerUpdatedMethod");
    public static final String UNIT_LAYER_UPDATED_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "unitLayerUpdatedDescriptor");
    public static final String LINKED_CAMERAS_METHOD = TargetClassTable.baselineValue(TABLE, "linkedCamerasMethod");
    public static final String VIEWPORT_SET_ZOOM_METHOD =
            TargetClassTable.baselineValue(TABLE, "viewportSetZoomMethod");
    public static final String LAYER_REF_OWNER = TargetClassTable.baselineValue(TABLE, "layerRefOwner");
    public static final String SET_TRANSFORM_TO_PARENT_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "setTransformToParentDescriptor");
    public static final String EVENT_DRAGGING_FIELD = TargetClassTable.baselineValue(TABLE, "eventDraggingField");
    public static final String SCROLL_PANE_GETTER_METHOD =
            TargetClassTable.baselineValue(TABLE, "scrollPaneGetterMethod");
    public static final String VIEWPORT_CANVAS_GETTER_METHOD =
            TargetClassTable.baselineValue(TABLE, "viewportCanvasGetterMethod");
    public static final String VIEWPORT_CANVAS_GETTER_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "viewportCanvasGetterDescriptor");
    public static final String UT_THREAD_OWNER = TargetClassTable.baselineValue(TABLE, "utThreadOwner");
    public static final String LAYER_CORE_A_OWNER = TargetClassTable.baselineValue(TABLE, "layerCoreAOwner");
    public static final String NOIDS_GRAPHICS_A_OWNER = TargetClassTable.baselineValue(TABLE, "noidsGraphicsAOwner");
    public static final String TEXTURE_ATLAS_EDGE_FILL_TARGET =
            TargetClassTable.baselineValue(TABLE, "textureAtlasEdgeFillTarget");
    public static final String EDGE_FILL_METHOD = TargetClassTable.baselineValue(TABLE, "edgeFillMethod");
    public static final String BUFFER_HELPER = TargetClassTable.baselineValue(TABLE, "bufferHelper");
    public static final String BUFFER_EXTRACT = TargetClassTable.baselineValue(TABLE, "bufferExtract");
    public static final String DRAWABLE_GROUPS_METHOD = TargetClassTable.baselineValue(TABLE, "drawableGroupsMethod");
    public static final String NON_DELAUNAY_SOLVER = TargetClassTable.baselineValue(TABLE, "nonDelaunaySolver");
    public static final String NON_DELAUNAY_METHOD = TargetClassTable.baselineValue(TABLE, "nonDelaunayMethod");
    public static final String COMPANION_CLASS = TargetClassTable.baselineValue(TABLE, "companionClass");
    public static final String CW_PATCH_METHOD = TargetClassTable.baselineValue(TABLE, "cwPatchMethod");
    public static final String EDGE_PRIORITY_METHOD = TargetClassTable.baselineValue(TABLE, "edgePriorityMethod");
    public static final String MESH_OPS = TargetClassTable.baselineValue(TABLE, "meshOps");
    public static final String APPLY_METHOD = TargetClassTable.baselineValue(TABLE, "applyMethod");
    public static final String OUTLINES_METHOD = TargetClassTable.baselineValue(TABLE, "outlinesMethod");
    public static final String PROGRESS_DONE_METHOD = TargetClassTable.baselineValue(TABLE, "progressDoneMethod");
    public static final String PROGRESS_DEFAULT = TargetClassTable.baselineValue(TABLE, "progressDefault");
    public static final String DEFAULT_PROGRESS_METHOD = TargetClassTable.baselineValue(TABLE, "defaultProgressMethod");
    public static final String DELAUNAY_SOLVER_SUFFIX = TargetClassTable.baselineValue(TABLE, "delaunaySolverSuffix");
    public static final String APPLY_METHOD2 = TargetClassTable.baselineValue(TABLE, "applyMethod2");
    public static final String SOLVER_CONTEXT_METHOD = TargetClassTable.baselineValue(TABLE, "solverContextMethod");
    public static final String SOLVER_SOLVE_METHOD = TargetClassTable.baselineValue(TABLE, "solverSolveMethod");
    public static final String CONTEXT_SET_POINTS_METHOD =
            TargetClassTable.baselineValue(TABLE, "contextSetPointsMethod");
    public static final String CONTEXT_ADD_EDGE_METHOD = TargetClassTable.baselineValue(TABLE, "contextAddEdgeMethod");
    public static final String CONTEXT_SET_CONTOURS_METHOD =
            TargetClassTable.baselineValue(TABLE, "contextSetContoursMethod");
    public static final String CONTEXT_TRIANGLES_METHOD =
            TargetClassTable.baselineValue(TABLE, "contextTrianglesMethod");
    public static final String COLOR_TYPE_CLASS = TargetClassTable.baselineValue(TABLE, "colorTypeClass");
    public static final String CONTAINER_LAYER_INTERNAL =
            TargetClassTable.baselineValue(TABLE, "containerLayerInternal");
    public static final String LAYER_SEL_HOLDER_INTERNAL =
            TargetClassTable.baselineValue(TABLE, "layerSelHolderInternal");
    public static final String LAYER_REF_CLASS = TargetClassTable.baselineValue(TABLE, "layerRefClass");
    public static final String LIST_MODEL_CLASS = TargetClassTable.baselineValue(TABLE, "listModelClass");
    public static final String FIELD_SWITCH_MAP = TargetClassTable.baselineValue(TABLE, "fieldSwitchMap");
    public static final String METHOD_ITEM_IMAGE = TargetClassTable.baselineValue(TABLE, "methodItemImage");
    public static final String METHOD_SELECTED_LAYERS = TargetClassTable.baselineValue(TABLE, "methodSelectedLayers");
    public static final String PATH_WRAPPER = TargetClassTable.baselineValue(TABLE, "pathWrapper");
    public static final String CONFIRM_TASK = TargetClassTable.baselineValue(TABLE, "confirmTask");
    public static final String CONFIRM_BRIDGE = TargetClassTable.baselineValue(TABLE, "confirmBridge");
    public static final String METHOD_A = TargetClassTable.baselineValue(TABLE, "methodA");
    public static final String MASK_PASS_METHOD = TargetClassTable.baselineValue(TABLE, "maskPassMethod");
    public static final String MASK_PASS_DESCRIPTOR = TargetClassTable.baselineValue(TABLE, "maskPassDescriptor");
    public static final String END_CLIPPING_METHOD = TargetClassTable.baselineValue(TABLE, "endClippingMethod");
    public static final String END_CLIPPING_DESCRIPTOR = TargetClassTable.baselineValue(TABLE, "endClippingDescriptor");
    public static final String RENDER_METHOD = TargetClassTable.baselineValue(TABLE, "renderMethod");
    public static final String POPUP_TREE_FIELD = TargetClassTable.baselineValue(TABLE, "popupTreeField");
    public static final String CTREE_SET_EXPANDED_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "ctreeSetExpandedDescriptor");
    public static final String TREE_NODE_OWNER = TargetClassTable.baselineValue(TABLE, "treeNodeOwner");
    public static final String THUMBNAIL_HELPER_OWNER = TargetClassTable.baselineValue(TABLE, "thumbnailHelperOwner");
    public static final String THUMBNAIL_HELPER_INSTANCE_FIELD =
            TargetClassTable.baselineValue(TABLE, "thumbnailHelperInstanceField");
    public static final String THUMBNAIL_HELPER_METHOD = TargetClassTable.baselineValue(TABLE, "thumbnailHelperMethod");
    public static final String GET_JFILLED_BG_ICON_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "getJfilledBgIconDescriptor");
    public static final String ERROR_OWNER = TargetClassTable.baselineValue(TABLE, "errorOwner");
    public static final String ERROR_OWNER5203 = TargetClassTable.baselineValue(TABLE, "errorOwner5203");
    public static final String ERROR_OWNER5051 = TargetClassTable.baselineValue(TABLE, "errorOwner5051");
    public static final String FRAME_OWNER = TargetClassTable.baselineValue(TABLE, "frameOwner");
    public static final String ERROR_METHOD = TargetClassTable.baselineValue(TABLE, "errorMethod");
    public static final String FRAME_DESCRIPTOR = TargetClassTable.baselineValue(TABLE, "frameDescriptor");
    public static final String ID_OWNER = TargetClassTable.baselineValue(TABLE, "idOwner");
    public static final String DEFORMER_GUID_COMPANION_OWNER =
            TargetClassTable.baselineValue(TABLE, "deformerGuidCompanionOwner");
    public static final String COMBO_MODEL_OWNER = TargetClassTable.baselineValue(TABLE, "comboModelOwner");
    public static final String SWING_COMBO_OWNER = TargetClassTable.baselineValue(TABLE, "swingComboOwner");
    public static final String INSPECTOR_LOCK_OWNER = TargetClassTable.baselineValue(TABLE, "inspectorLockOwner");
    public static final String MOUSE_LISTENER_OWNER = TargetClassTable.baselineValue(TABLE, "mouseListenerOwner");
    public static final String MOUSE_DELEGATE_OWNER = TargetClassTable.baselineValue(TABLE, "mouseDelegateOwner");
    public static final String CANVAS_DISPLAY_OWNER = TargetClassTable.baselineValue(TABLE, "canvasDisplayOwner");
    public static final String DISPLAY_CANVAS_FIELD = TargetClassTable.baselineValue(TABLE, "displayCanvasField");
    public static final String INSPECTOR_INTERNAL_OWNER =
            TargetClassTable.baselineValue(TABLE, "inspectorInternalOwner");
    public static final String LISTENER_DELEGATE_FIELD = TargetClassTable.baselineValue(TABLE, "listenerDelegateField");
    public static final String LISTENER_DELEGATE_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "listenerDelegateDescriptor");
    public static final String LISTENER_SESSION_FIELD = TargetClassTable.baselineValue(TABLE, "listenerSessionField");
    public static final String LISTENER_SESSION_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "listenerSessionDescriptor");
    public static final String DELEGATE_WIDGET_METHOD = TargetClassTable.baselineValue(TABLE, "delegateWidgetMethod");
    public static final String DELEGATE_WIDGET_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "delegateWidgetDescriptor");
    public static final String INSPECTOR_INTERNAL_METHOD =
            TargetClassTable.baselineValue(TABLE, "inspectorInternalMethod");
    public static final String HEADER_DESC = TargetClassTable.baselineValue(TABLE, "headerDesc");
    public static final String ARCHIVE_INFO_INTERNAL = TargetClassTable.baselineValue(TABLE, "archiveInfoInternal");
    public static final String ARCHIVE_HEADER_INTERNAL = TargetClassTable.baselineValue(TABLE, "archiveHeaderInternal");
    public static final String HEADER_OBFUSCATE_METHOD = TargetClassTable.baselineValue(TABLE, "headerObfuscateMethod");
    public static final String ARCHIVE_INFO_SET_BYTES_METHOD =
            TargetClassTable.baselineValue(TABLE, "archiveInfoSetBytesMethod");
    public static final String ATLAS_PARALLEL_TARGET = TargetClassTable.baselineValue(TABLE, "atlasParallelTarget");
    public static final String EDGE_EXTEND_TARGET = TargetClassTable.baselineValue(TABLE, "edgeExtendTarget");
    public static final String EDGE_CLEAN_TARGET = TargetClassTable.baselineValue(TABLE, "edgeCleanTarget");
    public static final String EDGE_CLEAN_UTIL_C = TargetClassTable.baselineValue(TABLE, "edgeCleanUtilC");
    public static final String EDGE_CLEAN_UTIL_D = TargetClassTable.baselineValue(TABLE, "edgeCleanUtilD");
    public static final String EXTEND_PUBLIC_METHOD = TargetClassTable.baselineValue(TABLE, "extendPublicMethod");
    public static final String EXTEND_IMPL_METHOD = TargetClassTable.baselineValue(TABLE, "extendImplMethod");
    public static final String CLEAN_METHOD = TargetClassTable.baselineValue(TABLE, "cleanMethod");
    public static final String DOWNSCALE_METHOD = TargetClassTable.baselineValue(TABLE, "downscaleMethod");
    public static final String CLONER_METHOD = TargetClassTable.baselineValue(TABLE, "clonerMethod");
    public static final String PROGRESS_SETTER_NAME = TargetClassTable.baselineValue(TABLE, "progressSetterName");
    public static final String ORIGIN_REPARENT_METHOD = TargetClassTable.baselineValue(TABLE, "originReparentMethod");
    public static final String DEFORMER_REPARENT_METHOD =
            TargetClassTable.baselineValue(TABLE, "deformerReparentMethod");
    public static final String CREATE_ELEMENT_HELPER_NAME =
            TargetClassTable.baselineValue(TABLE, "createElementHelperName");
    public static final String FLOAT_LIST_DECODE_NAME = TargetClassTable.baselineValue(TABLE, "floatListDecodeName");
    public static final String COPY_PARAM_CLASS = TargetClassTable.baselineValue(TABLE, "copyParamClass");
    public static final String COPY_PARAM_KIND_CLASS = TargetClassTable.baselineValue(TABLE, "copyParamKindClass");
    public static final String VERIFY_CONTEXT_CLASS = TargetClassTable.baselineValue(TABLE, "verifyContextClass");
    public static final String EXTENDED_INTERPOLATION_CLASS =
            TargetClassTable.baselineValue(TABLE, "extendedInterpolationClass");
    public static final String COPY_KIND_NEW_IDENTITIES =
            TargetClassTable.baselineValue(TABLE, "copyKindNewIdentities");
    public static final String COPY_DRIVER = TargetClassTable.baselineValue(TABLE, "copyDriver");
    public static final String PROGRESS_SETTER = TargetClassTable.baselineValue(TABLE, "progressSetter");
    public static final String EXTENDED_INTERPOLATION_ENABLED =
            TargetClassTable.baselineValue(TABLE, "extendedInterpolationEnabled");
    public static final String EXTENDED_INTERPOLATION_SINGLETON =
            TargetClassTable.baselineValue(TABLE, "extendedInterpolationSingleton");
    public static final String EXTENDED_INTERPOLATION_HANDLER_RECORD_UNDO =
            TargetClassTable.baselineValue(TABLE, "extendedInterpolationHandlerRecordUndo");
    public static final String EXPORT_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "exportMethodName");
    public static final String EXPORT_METHOD_DESC = TargetClassTable.baselineValue(TABLE, "exportMethodDesc");
    public static final String BYTE_SINK_NAME = TargetClassTable.baselineValue(TABLE, "byteSinkName");
    public static final String UTIL_BYTE_STREAM_TARGET = TargetClassTable.baselineValue(TABLE, "utilByteStreamTarget");
    public static final String UTIL_L_OWNER = TargetClassTable.baselineValue(TABLE, "utilLOwner");
    public static final String UTIL_K_OWNER = TargetClassTable.baselineValue(TABLE, "utilKOwner");
    public static final String FIELD_STREAM = TargetClassTable.baselineValue(TABLE, "fieldStream");
    public static final String FIELD_LITTLE_ENDIAN = TargetClassTable.baselineValue(TABLE, "fieldLittleEndian");
    public static final String PHYSICS_IO_PREFIX = TargetClassTable.baselineValue(TABLE, "physicsIoPrefix");
    public static final String PNG_EXPORT_TARGET = TargetClassTable.baselineValue(TABLE, "pngExportTarget");
    public static final String MODEL_EXPORTER_TARGET = TargetClassTable.baselineValue(TABLE, "modelExporterTarget");
    public static final String METHOD_NAME2 = TargetClassTable.baselineValue(TABLE, "methodName2");
    public static final String PROGRESS_INTERNAL2 = TargetClassTable.baselineValue(TABLE, "progressInternal2");
    public static final String COLOR_TYPE_CLASS2 = TargetClassTable.baselineValue(TABLE, "colorTypeClass2");
    public static final String EXTENDED_INTERPOLATION_SIBLING_OWNER =
            TargetClassTable.baselineValue(TABLE, "extendedInterpolationSiblingOwner");
    public static final String TARGET_METHOD = TargetClassTable.baselineValue(TABLE, "targetMethod");
    public static final String MESH_OWNER = TargetClassTable.baselineValue(TABLE, "meshOwner");
    public static final String MATRIX_INVERT_METHOD = TargetClassTable.baselineValue(TABLE, "matrixInvertMethod");
    public static final String COMPONENTS_LIST_METHOD = TargetClassTable.baselineValue(TABLE, "componentsListMethod");
    public static final String MATRIX_DATA_METHOD = TargetClassTable.baselineValue(TABLE, "matrixDataMethod");
    public static final String PRODUCT_OWNER = TargetClassTable.baselineValue(TABLE, "productOwner");
    public static final String PRODUCT_METHOD = TargetClassTable.baselineValue(TABLE, "productMethod");
    public static final String PRODUCT_OWNER2 = TargetClassTable.baselineValue(TABLE, "productOwner2");
    public static final String PRODUCT_METHOD2 = TargetClassTable.baselineValue(TABLE, "productMethod2");
    public static final String MATRIX_ARRAY_METHOD = TargetClassTable.baselineValue(TABLE, "matrixArrayMethod");
    public static final String MATRIX_MUL_METHOD = TargetClassTable.baselineValue(TABLE, "matrixMulMethod");
    public static final String MESH_OWNER2 = TargetClassTable.baselineValue(TABLE, "meshOwner2");
    public static final String RENDER_CONTEXT_OWNER = TargetClassTable.baselineValue(TABLE, "renderContextOwner");
    public static final String HELPER_OWNER = TargetClassTable.baselineValue(TABLE, "helperOwner");
    public static final String INTERPOLATE = TargetClassTable.baselineValue(TABLE, "interpolate");
    public static final String REF_READ = TargetClassTable.baselineValue(TABLE, "refRead");
    public static final String GL_GET_ERROR_ELISION_METHOD =
            TargetClassTable.baselineValue(TABLE, "glGetErrorElisionMethod");
    public static final String MESH_HIT_TEST_OWNER = TargetClassTable.baselineValue(TABLE, "meshHitTestOwner");
    public static final String BOUNDS_CONTAINS_DEFAULT_METHOD =
            TargetClassTable.baselineValue(TABLE, "boundsContainsDefaultMethod");
    public static final String BOUNDS_CONTAINS_METHOD = TargetClassTable.baselineValue(TABLE, "boundsContainsMethod");
    public static final String TOLERANCE_GETTER_METHOD = TargetClassTable.baselineValue(TABLE, "toleranceGetterMethod");
    public static final String TEXTURE_UPLOAD_PREPARATION_TARGET =
            TargetClassTable.baselineValue(TABLE, "textureUploadPreparationTarget");
    public static final String TARGET52 = TargetClassTable.baselineValue(TABLE, "target52");
    public static final String METHOD_DESCRIPTOR = TargetClassTable.baselineValue(TABLE, "methodDescriptor");
    public static final String ART_MESH_ALPHA_OWNER = TargetClassTable.baselineValue(TABLE, "artMeshAlphaOwner");
    public static final String PARTS_ALPHA_OWNER = TargetClassTable.baselineValue(TABLE, "partsAlphaOwner");
    public static final String ALIAS_ALPHA_OWNER = TargetClassTable.baselineValue(TABLE, "aliasAlphaOwner");
    public static final String FLOAT_BUFFER_OWNER = TargetClassTable.baselineValue(TABLE, "floatBufferOwner");
    public static final String INT_BUFFER_OWNER = TargetClassTable.baselineValue(TABLE, "intBufferOwner");
    public static final String BUFFER_BASE_OWNER = TargetClassTable.baselineValue(TABLE, "bufferBaseOwner");
    public static final String DIRTY_METHOD = TargetClassTable.baselineValue(TABLE, "dirtyMethod");
    public static final String REPAINT_TYPE_CLASS = TargetClassTable.baselineValue(TABLE, "repaintTypeClass");
    public static final String DEFORMER_HANDLER_FIELD = TargetClassTable.baselineValue(TABLE, "deformerHandlerField");
    public static final String HANDLER_FULL_SYNC_METHOD =
            TargetClassTable.baselineValue(TABLE, "handlerFullSyncMethod");
    public static final String HANDLER_TREE_SYNC_METHOD =
            TargetClassTable.baselineValue(TABLE, "handlerTreeSyncMethod");
    public static final String DEFORMER_NODE_CLASS = TargetClassTable.baselineValue(TABLE, "deformerNodeClass");
    public static final String REPAINT_FLAG_DEFAULT_FIELD =
            TargetClassTable.baselineValue(TABLE, "repaintFlagDefaultField");
    public static final String REPAINT_FLAG_ERROR = TargetClassTable.baselineValue(TABLE, "repaintFlagError");
    public static final String RENDER_TEXTURE_CLASS = TargetClassTable.baselineValue(TABLE, "renderTextureClass");
    public static final String GRAPHICS_CTX_CLASS = TargetClassTable.baselineValue(TABLE, "graphicsCtxClass");
    public static final String KEY_REGISTRY_MAP_FIELD = TargetClassTable.baselineValue(TABLE, "keyRegistryMapField");
    public static final String RENDERING_CACHE_LOCK_FIELD =
            TargetClassTable.baselineValue(TABLE, "renderingCacheLockField");
    public static final String RENDERING_CACHE_MAP_FIELD =
            TargetClassTable.baselineValue(TABLE, "renderingCacheMapField");
    public static final String PARTS_PANEL_OWNER = TargetClassTable.baselineValue(TABLE, "partsPanelOwner");
    public static final String PARTS_REBUILD_METHOD = TargetClassTable.baselineValue(TABLE, "partsRebuildMethod");
    public static final String PARTS_UPDATE_METHOD = TargetClassTable.baselineValue(TABLE, "partsUpdateMethod");
    public static final String PARTS_SET_TREE_METHOD = TargetClassTable.baselineValue(TABLE, "partsSetTreeMethod");
    public static final String TREE_TABLE_FIELD = TargetClassTable.baselineValue(TABLE, "treeTableField");
    public static final String UI_EVENT_HANDLER_OWNER = TargetClassTable.baselineValue(TABLE, "uiEventHandlerOwner");
    public static final String DEFORMER_HANDLER_OWNER = TargetClassTable.baselineValue(TABLE, "deformerHandlerOwner");
    public static final String DEFORMER_UPDATE_METHOD = TargetClassTable.baselineValue(TABLE, "deformerUpdateMethod");
    public static final String GL_BUFFER_BASE_OWNER = TargetClassTable.baselineValue(TABLE, "glBufferBaseOwner");
    public static final String GL_BUFFER_FLOAT_OWNER = TargetClassTable.baselineValue(TABLE, "glBufferFloatOwner");
    public static final String GL_BUFFER_INT_OWNER = TargetClassTable.baselineValue(TABLE, "glBufferIntOwner");
    public static final String GL_BUFFER_UPLOAD_METHOD = TargetClassTable.baselineValue(TABLE, "glBufferUploadMethod");
    public static final String TEXTURE_SETUP_EXE_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "textureSetupExeDescriptor");
    public static final String TEXTURE_RELEASE_GL_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "textureReleaseGlDescriptor");
    public static final String GL_WRAPPER_OWNER = TargetClassTable.baselineValue(TABLE, "glWrapperOwner");
    public static final String GL_WRAPPER_LISTENER_OWNER =
            TargetClassTable.baselineValue(TABLE, "glWrapperListenerOwner");
    public static final String GL_JPANEL_WRAPPER_LISTENER_OWNER =
            TargetClassTable.baselineValue(TABLE, "glJpanelWrapperListenerOwner");
    public static final String GL_WRAPPER_DESTROY_METHOD =
            TargetClassTable.baselineValue(TABLE, "glWrapperDestroyMethod");
    public static final String PARTS_TRAVERSAL_METHOD = TargetClassTable.baselineValue(TABLE, "partsTraversalMethod");
    public static final String IMAGE_RESOURCE_COMPANION_OWNER =
            TargetClassTable.baselineValue(TABLE, "imageResourceCompanionOwner");
    public static final String IMAGE_CLEANUP_METHOD = TargetClassTable.baselineValue(TABLE, "imageCleanupMethod");
    public static final String INSPECTOR_CTRL_OWNER = TargetClassTable.baselineValue(TABLE, "inspectorCtrlOwner");
    public static final String INSPECTOR_UPDATE_METHOD = TargetClassTable.baselineValue(TABLE, "inspectorUpdateMethod");
    public static final String INT_BUFFER_GETTER_METHOD =
            TargetClassTable.baselineValue(TABLE, "intBufferGetterMethod");
    public static final String C_IMAGE_COMPANION_OWNER = TargetClassTable.baselineValue(TABLE, "cImageCompanionOwner");
    public static final String SENTINEL_IMAGE_METHOD = TargetClassTable.baselineValue(TABLE, "sentinelImageMethod");
    public static final String REPAINT_TYPE_CLASS2 = TargetClassTable.baselineValue(TABLE, "repaintTypeClass2");
    public static final String PARTS_INTERACTION_CLASS = TargetClassTable.baselineValue(TABLE, "partsInteractionClass");
    public static final String INTERACTION_FULL_SYNC_METHOD =
            TargetClassTable.baselineValue(TABLE, "interactionFullSyncMethod");
    public static final String INTERACTION_LEGACY_SYNC_METHOD =
            TargetClassTable.baselineValue(TABLE, "interactionLegacySyncMethod");
    public static final String INT_POINT_CLASS = TargetClassTable.baselineValue(TABLE, "intPointClass");
    public static final String REGION_WIDTH_METHOD = TargetClassTable.baselineValue(TABLE, "regionWidthMethod");
    public static final String REGION_HEIGHT_METHOD = TargetClassTable.baselineValue(TABLE, "regionHeightMethod");
    public static final String REGION_PIXEL_METHOD = TargetClassTable.baselineValue(TABLE, "regionPixelMethod");
    public static final String REGION_MAKER_FIELD = TargetClassTable.baselineValue(TABLE, "regionMakerField");
    public static final String MAKER_LABEL_MAP_FIELD = TargetClassTable.baselineValue(TABLE, "makerLabelMapField");
    public static final String LABEL_DATA_FIELD = TargetClassTable.baselineValue(TABLE, "labelDataField");
    public static final String LABEL_WIDTH_FIELD = TargetClassTable.baselineValue(TABLE, "labelWidthField");
    public static final String CONTOUR_TARGET_INTERNAL = TargetClassTable.baselineValue(TABLE, "contourTargetInternal");
    public static final String BUILD_MASK_NAME = TargetClassTable.baselineValue(TABLE, "buildMaskName");
    public static final String BUILD_MASK_DESC = TargetClassTable.baselineValue(TABLE, "buildMaskDesc");
    public static final String FIND_WHITE_NAME = TargetClassTable.baselineValue(TABLE, "findWhiteName");
    public static final String FIND_WHITE_DESC = TargetClassTable.baselineValue(TABLE, "findWhiteDesc");
    public static final String INT_POINT_INTERNAL = TargetClassTable.baselineValue(TABLE, "intPointInternal");
    public static final String DIST_FLAG_FIELD = TargetClassTable.baselineValue(TABLE, "distFlagField");
    public static final String DIST_LABELS_FIELD = TargetClassTable.baselineValue(TABLE, "distLabelsField");
    public static final String DIST_VALUES_FIELD = TargetClassTable.baselineValue(TABLE, "distValuesField");
    public static final String DIST_WIDTH_FIELD = TargetClassTable.baselineValue(TABLE, "distWidthField");
    public static final String DIST_HEIGHT_FIELD = TargetClassTable.baselineValue(TABLE, "distHeightField");
    public static final String DIST_MAX_FIELD = TargetClassTable.baselineValue(TABLE, "distMaxField");
    public static final String MAKER_LABEL_MAP_FIELD2 = TargetClassTable.baselineValue(TABLE, "makerLabelMapField2");
    public static final String LABEL_MAP_DATA_FIELD = TargetClassTable.baselineValue(TABLE, "labelMapDataField");
    public static final String LABEL_MAP_WIDTH_FIELD = TargetClassTable.baselineValue(TABLE, "labelMapWidthField");
    public static final String LABEL_MAP_HEIGHT_FIELD = TargetClassTable.baselineValue(TABLE, "labelMapHeightField");
    public static final String LABEL_MAP_DIRTY_FIELD = TargetClassTable.baselineValue(TABLE, "labelMapDirtyField");
    public static final String POLYGON_MAKER_TARGET_INTERNAL =
            TargetClassTable.baselineValue(TABLE, "polygonMakerTargetInternal");
    public static final String MERGE_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "mergeMethodName");
    public static final String COMPACT_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "compactMethodName");
    public static final String DIST_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "distMethodName");
    public static final String DIST_METHOD_DESC = TargetClassTable.baselineValue(TABLE, "distMethodDesc");
    public static final String DILATE_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "dilateMethodName");
    public static final String THINNING_TARGET_INTERNAL =
            TargetClassTable.baselineValue(TABLE, "thinningTargetInternal");
    public static final String TARGET_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "targetMethodName");
    public static final String PITD_COMPANION_INTERNAL = TargetClassTable.baselineValue(TABLE, "pitdCompanionInternal");
    public static final String PIT_COMPANION_INTERNAL = TargetClassTable.baselineValue(TABLE, "pitCompanionInternal");
    public static final String MESH_GEN_TRANSFORMER_INTERNAL =
            TargetClassTable.baselineValue(TABLE, "meshGenTransformerInternal");
    public static final String PITD_FIND_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "pitdFindMethodName");
    public static final String PIT_FIND_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "pitFindMethodName");
    public static final String MESH_UTILS_FIND_NAME = TargetClassTable.baselineValue(TABLE, "meshUtilsFindName");
    public static final String FIELD_STRIDE = TargetClassTable.baselineValue(TABLE, "fieldStride");
    public static final String FIELD_SRC_POS = TargetClassTable.baselineValue(TABLE, "fieldSrcPos");
    public static final String FIELD_DST_POS = TargetClassTable.baselineValue(TABLE, "fieldDstPos");
    public static final String FIELD_INDICES = TargetClassTable.baselineValue(TABLE, "fieldIndices");
    public static final String EDITABLE_MESH_BASE_SETTING_DESC =
            TargetClassTable.baselineValue(TABLE, "editableMeshBaseSettingDesc");
    public static final String EDITABLE_MESH_DRAW_SETTING_DESC =
            TargetClassTable.baselineValue(TABLE, "editableMeshDrawSettingDesc");
    public static final String UPDATE_EXE_DESC1 = TargetClassTable.baselineValue(TABLE, "updateExeDesc1");
    public static final String UPDATE_EXE_DESC2 = TargetClassTable.baselineValue(TABLE, "updateExeDesc2");
    public static final String DRAW_POINTS_METHOD_DESC = TargetClassTable.baselineValue(TABLE, "drawPointsMethodDesc");
    public static final String DRAW_SELECTED_POINT_DESC =
            TargetClassTable.baselineValue(TABLE, "drawSelectedPointDesc");
    public static final String DRAW_SOFT_SELECTION_DESC =
            TargetClassTable.baselineValue(TABLE, "drawSoftSelectionDesc");
    public static final String GRAPHICS_MESH_INTERNAL = TargetClassTable.baselineValue(TABLE, "graphicsMeshInternal");
    public static final String TRIANGULATION_G_INTERNAL =
            TargetClassTable.baselineValue(TABLE, "triangulationGInternal");
    public static final String EDITABLE_MESH_HELPER_INTERNAL =
            TargetClassTable.baselineValue(TABLE, "editableMeshHelperInternal");
    public static final String TRIANGULATE_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "triangulateMethodName");
    public static final String NON_DELAUNAY_METHOD_NAME =
            TargetClassTable.baselineValue(TABLE, "nonDelaunayMethodName");
    public static final String DUP_POINTS_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "dupPointsMethodName");
    public static final String FIND_TRIANGLES_METHOD_NAME =
            TargetClassTable.baselineValue(TABLE, "findTrianglesMethodName");
    public static final String GET_POINT_REF_UID_DESC = TargetClassTable.baselineValue(TABLE, "getPointRefUidDesc");
    public static final String COORD_TYPE_MODEL_METHOD = TargetClassTable.baselineValue(TABLE, "coordTypeModelMethod");
    public static final String SUPPORTED_INTERNAL_NAMES_J =
            TargetClassTable.baselineValue(TABLE, "supportedInternalNamesJ");
    public static final String SUPPORTED_INTERNAL_NAMES_K =
            TargetClassTable.baselineValue(TABLE, "supportedInternalNamesK");
    public static final String SUPPORTED_INTERNAL_NAMES_P =
            TargetClassTable.baselineValue(TABLE, "supportedInternalNamesP");
    public static final String SUPPORTED_INTERNAL_NAMES_R =
            TargetClassTable.baselineValue(TABLE, "supportedInternalNamesR");
    public static final String TARGET_METHOD_NAME2 = TargetClassTable.baselineValue(TABLE, "targetMethodName2");
    public static final String SUBDIV_INDEX_METHOD = TargetClassTable.baselineValue(TABLE, "subdivIndexMethod");
    public static final String SUBDIV_DEFORMER_CLASS = TargetClassTable.baselineValue(TABLE, "subdivDeformerClass");
    public static final String MARK_BUFFER_UPDATED = TargetClassTable.baselineValue(TABLE, "markBufferUpdated");
    public static final String DEFORMER_APPLY_FORM = TargetClassTable.baselineValue(TABLE, "deformerApplyForm");
    public static final String BUILD_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "buildMethodName");
    public static final String BUILD_METHOD_DESC = TargetClassTable.baselineValue(TABLE, "buildMethodDesc");
    public static final String INDEX_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "indexMethodName");
    public static final String SKIPPED_FRAME_MESH_SETUP_ELISION_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "skippedFrameMeshSetupElisionDescriptor");
    public static final String BASE_OWNER = TargetClassTable.baselineValue(TABLE, "baseOwner");
    public static final String FRAME_OWNER2 = TargetClassTable.baselineValue(TABLE, "frameOwner2");
    public static final String FRAME_METHOD = TargetClassTable.baselineValue(TABLE, "frameMethod");
    public static final String NAME_METHOD = TargetClassTable.baselineValue(TABLE, "nameMethod");
    public static final String DIRTY_METHOD2 = TargetClassTable.baselineValue(TABLE, "dirtyMethod2");
    public static final String FLOAT_BUFFER_OWNER2 = TargetClassTable.baselineValue(TABLE, "floatBufferOwner2");
    public static final String INDEX_BUFFER_OWNER = TargetClassTable.baselineValue(TABLE, "indexBufferOwner");
    public static final String REFRESH_METHOD = TargetClassTable.baselineValue(TABLE, "refreshMethod");
    public static final String FIELD_RANDOM_ACCESS_FILE =
            TargetClassTable.baselineValue(TABLE, "fieldRandomAccessFile");
    public static final String RANDOM_ACCESS_FILE_IMPL = TargetClassTable.baselineValue(TABLE, "randomAccessFileImpl");
    public static final String ARCHIVE_FORMAT_ENTRY = TargetClassTable.baselineValue(TABLE, "archiveFormatEntry");
    public static final String ARCHIVE_FORMAT_HEADER = TargetClassTable.baselineValue(TABLE, "archiveFormatHeader");
    public static final String METHOD_ENTRY_OFFSET = TargetClassTable.baselineValue(TABLE, "methodEntryOffset");
    public static final String METHOD_ENTRY_SIZE = TargetClassTable.baselineValue(TABLE, "methodEntrySize");
    public static final String METHOD_ENTRY_COMPRESS_OPTION =
            TargetClassTable.baselineValue(TABLE, "methodEntryCompressOption");
    public static final String METHOD_HEADER_XOR_KEY = TargetClassTable.baselineValue(TABLE, "methodHeaderXorKey");
    public static final String GRAPHICS_READ_LAMBDA = TargetClassTable.baselineValue(TABLE, "graphicsReadLambda");
    public static final String SERIALIZE_READ_LAMBDA = TargetClassTable.baselineValue(TABLE, "serializeReadLambda");
    public static final String LAMBDA_INVOKE_NAME = TargetClassTable.baselineValue(TABLE, "lambdaInvokeName");
    public static final String BUFFERED_RANDOM_ACCESS_READ_TARGET =
            TargetClassTable.baselineValue(TABLE, "bufferedRandomAccessReadTarget");
    public static final String SUPER_NAME = TargetClassTable.baselineValue(TABLE, "superName");
    public static final String RAF_FIELD = TargetClassTable.baselineValue(TABLE, "rafField");
    public static final String METHOD_GET_RAF = TargetClassTable.baselineValue(TABLE, "methodGetRaf");
    public static final String METHOD_CLOSE = TargetClassTable.baselineValue(TABLE, "methodClose");
    public static final String METHOD_SEEK = TargetClassTable.baselineValue(TABLE, "methodSeek");
    public static final String METHOD_SKIP = TargetClassTable.baselineValue(TABLE, "methodSkip");
    public static final String METHOD_READ_BYTE = TargetClassTable.baselineValue(TABLE, "methodReadByte");
    public static final String METHOD_READ_SHORT = TargetClassTable.baselineValue(TABLE, "methodReadShort");
    public static final String METHOD_READ_INT = TargetClassTable.baselineValue(TABLE, "methodReadInt");
    public static final String METHOD_READ_LONG = TargetClassTable.baselineValue(TABLE, "methodReadLong");
    public static final String METHOD_READ_BYTES = TargetClassTable.baselineValue(TABLE, "methodReadBytes");
    public static final String MODELING_DOC_OPEN_METHOD_NAME =
            TargetClassTable.baselineValue(TABLE, "modelingDocOpenMethodName");
    public static final String MODELING_DOC_OPEN_METHOD_DESC =
            TargetClassTable.baselineValue(TABLE, "modelingDocOpenMethodDesc");
    public static final String FLAGGED_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "flaggedMethodName");
    public static final String FLAGGED_METHOD_DESC = TargetClassTable.baselineValue(TABLE, "flaggedMethodDesc");
    public static final String MIPMAP_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "mipmapMethodName");
    public static final String MIPMAP_METHOD_DESC = TargetClassTable.baselineValue(TABLE, "mipmapMethodDesc");
    public static final String GRAPHICS_ENV_OWNER = TargetClassTable.baselineValue(TABLE, "graphicsEnvOwner");
    public static final String GET_TYPE_DESC = TargetClassTable.baselineValue(TABLE, "getTypeDesc");
    public static final String COLOR_TYPE_OWNER = TargetClassTable.baselineValue(TABLE, "colorTypeOwner");
    public static final String EVENT_DROP_HELPER = TargetClassTable.baselineValue(TABLE, "eventDropHelper");
    public static final String MOTION_SETUP_NAME = TargetClassTable.baselineValue(TABLE, "motionSetupName");
    public static final String TARGET_INTERNAL_NAME = TargetClassTable.baselineValue(TABLE, "targetInternalName");
    public static final String UT_IMAGE = TargetClassTable.baselineValue(TABLE, "utImage");
    public static final String GET_BUFFERED_IMAGE_DESC = TargetClassTable.baselineValue(TABLE, "getBufferedImageDesc");
    public static final String CACHE_ENTRY_OWNER = TargetClassTable.baselineValue(TABLE, "cacheEntryOwner");
    public static final String CACHE_ENTRY_REF_METHOD = TargetClassTable.baselineValue(TABLE, "cacheEntryRefMethod");
    public static final String TARGET_INTERNAL_NAME2 = TargetClassTable.baselineValue(TABLE, "targetInternalName2");
    public static final String MODEL_SOURCE_COMPANION = TargetClassTable.baselineValue(TABLE, "modelSourceCompanion");
    public static final String DOCUMENT_LOADER = TargetClassTable.baselineValue(TABLE, "documentLoader");
    public static final String COMPANION_LOAD_NAME = TargetClassTable.baselineValue(TABLE, "companionLoadName");
    public static final String DOC_LOAD_NAME = TargetClassTable.baselineValue(TABLE, "docLoadName");
    public static final String DOC_LOAD_CONTROLLER = TargetClassTable.baselineValue(TABLE, "docLoadController");
    public static final String CONTROLLER_OWNERS1 = TargetClassTable.baselineValue(TABLE, "controllerOwners1");
    public static final String CONTROLLER_OWNERS2 = TargetClassTable.baselineValue(TABLE, "controllerOwners2");
    public static final String CONTROLLER_OWNERS3 = TargetClassTable.baselineValue(TABLE, "controllerOwners3");
    public static final String DOC_LOAD_NAME2 = TargetClassTable.baselineValue(TABLE, "docLoadName2");
    public static final String DOC_LOAD_DESC500 = TargetClassTable.baselineValue(TABLE, "docLoadDesc500");
    public static final String DOC_LOAD_DESC_MODERN = TargetClassTable.baselineValue(TABLE, "docLoadDescModern");
    public static final String CONTROLLER_UPDATE_NAME = TargetClassTable.baselineValue(TABLE, "controllerUpdateName");
    public static final String SIMPLE_SERIALIZER_IFACE = TargetClassTable.baselineValue(TABLE, "simpleSerializerIface");
    public static final String ID_CLASS = TargetClassTable.baselineValue(TABLE, "idClass");
    public static final String CANCEL_EXCEPTION_CLASS = TargetClassTable.baselineValue(TABLE, "cancelExceptionClass");
    public static final String INCREMENTAL_UPDATE_TR = TargetClassTable.baselineValue(TABLE, "incrementalUpdateTr");
    public static final String MODEL_UPDATE_SKIP_FT = TargetClassTable.baselineValue(TABLE, "modelUpdateSkipFt");
    public static final String FORM_ANIMATION_SINGLETON =
            TargetClassTable.baselineValue(TABLE, "formAnimationSingleton");
    public static final String MODEL_UPDATE_SKIP_METHOD =
            TargetClassTable.baselineValue(TABLE, "modelUpdateSkipMethod");
    public static final String MODEL_UPDATE_SKIP_FT2 = TargetClassTable.baselineValue(TABLE, "modelUpdateSkipFt2");
    public static final String CANVAS_HINTS = TargetClassTable.baselineValue(TABLE, "canvasHints");
    public static final String CONFLICT_HINTS = TargetClassTable.baselineValue(TABLE, "conflictHints");
    public static final String COLOR_CHOOSER_OWNER = TargetClassTable.baselineValue(TABLE, "colorChooserOwner");
    public static final String COLOR_CHOOSER_NOTIFY_METHOD =
            TargetClassTable.baselineValue(TABLE, "colorChooserNotifyMethod");
    public static final String COLOR_CHOOSER_NOTIFY_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "colorChooserNotifyDescriptor");
    public static final String ROW_INFO_BASE_CLASS = TargetClassTable.baselineValue(TABLE, "rowInfoBaseClass");
    public static final String GET_KEYS_LIST_METHOD = TargetClassTable.baselineValue(TABLE, "getKeysListMethod");
    public static final String ROW_INFO_BASE_OWNER = TargetClassTable.baselineValue(TABLE, "rowInfoBaseOwner");
    public static final String GET_KEYS_LIST_METHOD2 = TargetClassTable.baselineValue(TABLE, "getKeysListMethod2");
    public static final String MORPH_ROW_INFO_METHOD = TargetClassTable.baselineValue(TABLE, "morphRowInfoMethod");
    public static final String UPDATE_METHOD = TargetClassTable.baselineValue(TABLE, "updateMethod");
    public static final String VALUE_SYNC_METHOD = TargetClassTable.baselineValue(TABLE, "valueSyncMethod");
    public static final String CHILDREN_BOX_FIELD = TargetClassTable.baselineValue(TABLE, "childrenBoxField");
    public static final String ROW_LIST_FIELD = TargetClassTable.baselineValue(TABLE, "rowListField");
    public static final String SELECTED_OBJECTS_FIELD = TargetClassTable.baselineValue(TABLE, "selectedObjectsField");
    public static final String HIGHLIGHT_INNER_SUFFIX = TargetClassTable.baselineValue(TABLE, "highlightInnerSuffix");
    public static final String HIGHLIGHT_GUID_METHOD = TargetClassTable.baselineValue(TABLE, "highlightGuidMethod");
    public static final String GET_SELECTED_ROWS_METHOD =
            TargetClassTable.baselineValue(TABLE, "getSelectedRowsMethod");
    public static final String PARAM_ROW_INTERFACE = TargetClassTable.baselineValue(TABLE, "paramRowInterface");
    public static final String LOGGER_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "loggerMethodName");
    public static final String MORPH_SET_MUTATORS = TargetClassTable.baselineValue(TABLE, "morphSetMutators");
    public static final String MORPH_TARGET_LEGACY_MUTATORS =
            TargetClassTable.baselineValue(TABLE, "morphTargetLegacyMutators");
    public static final String MORPH_TARGET_MODERN_MUTATORS =
            TargetClassTable.baselineValue(TABLE, "morphTargetModernMutators");
    public static final String LEGACY_EVALUATOR_OWNER = TargetClassTable.baselineValue(TABLE, "legacyEvaluatorOwner");
    public static final String CURRENT_EVALUATOR_OWNER = TargetClassTable.baselineValue(TABLE, "currentEvaluatorOwner");
    public static final String LEGACY_MATH_OWNER = TargetClassTable.baselineValue(TABLE, "legacyMathOwner");
    public static final String CURRENT_MATH_OWNER = TargetClassTable.baselineValue(TABLE, "currentMathOwner");
    public static final String CONTROLLER_COMPANION_OWNER =
            TargetClassTable.baselineValue(TABLE, "controllerCompanionOwner");
    public static final String VIEWER_MASK_OWNER = TargetClassTable.baselineValue(TABLE, "viewerMaskOwner");
    public static final String TARGET_METHOD_NAME3 = TargetClassTable.baselineValue(TABLE, "targetMethodName3");
    public static final String EVALUATE_SOURCE_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "evaluateSourceDescriptor");
    public static final String EDGE_FILTER = TargetClassTable.baselineValue(TABLE, "edgeFilter");
    public static final String CONVOLVE_METHOD = TargetClassTable.baselineValue(TABLE, "convolveMethod");
    public static final String LAYER_CLASS = TargetClassTable.baselineValue(TABLE, "layerClass");
    public static final String RESULT_CLASS = TargetClassTable.baselineValue(TABLE, "resultClass");
    public static final String WRITER_CLASS = TargetClassTable.baselineValue(TABLE, "writerClass");
    public static final String LAYER_CHANNELS_FIELD = TargetClassTable.baselineValue(TABLE, "layerChannelsField");
    public static final String LAYER_COMPRESSION_FIELD = TargetClassTable.baselineValue(TABLE, "layerCompressionField");
    public static final String LAYER_RLE_INFO_FIELD = TargetClassTable.baselineValue(TABLE, "layerRleInfoField");
    public static final String RLE_HEADERS_FIELD = TargetClassTable.baselineValue(TABLE, "rleHeadersField");
    public static final String RLE_SCANLINE_LENGTHS_FIELD =
            TargetClassTable.baselineValue(TABLE, "rleScanlineLengthsField");
    public static final String WRITER_POS_FIELD = TargetClassTable.baselineValue(TABLE, "writerPosField");
    public static final String WRITER_BUF_FIELD = TargetClassTable.baselineValue(TABLE, "writerBufField");
    public static final String COLOR_TYPE_ENUM = TargetClassTable.baselineValue(TABLE, "colorTypeEnum");
    public static final String EDGE_CLEAN_HOST_CLASS = TargetClassTable.baselineValue(TABLE, "edgeCleanHostClass");
    public static final String FIELD_ARGB_TYPE2 = TargetClassTable.baselineValue(TABLE, "fieldArgbType2");
    public static final String FIELD_GRAY_TYPE = TargetClassTable.baselineValue(TABLE, "fieldGrayType");
    public static final String LAYER_INFO_CLASS = TargetClassTable.baselineValue(TABLE, "layerInfoClass");
    public static final String PSD_READER_CLASS = TargetClassTable.baselineValue(TABLE, "psdReaderClass");
    public static final String CHANNEL_DECODER_CLASS = TargetClassTable.baselineValue(TABLE, "channelDecoderClass");
    public static final String CHANNEL_DECODER_COMPANION =
            TargetClassTable.baselineValue(TABLE, "channelDecoderCompanion");
    public static final String LAYER_CLASS_MODERN = TargetClassTable.baselineValue(TABLE, "layerClassModern");
    public static final String LAYER_CLASS_LEGACY = TargetClassTable.baselineValue(TABLE, "layerClassLegacy");
    public static final String LAYER_ENUM_CLASS_MODERN = TargetClassTable.baselineValue(TABLE, "layerEnumClassModern");
    public static final String LAYER_ENUM_CLASS_LEGACY = TargetClassTable.baselineValue(TABLE, "layerEnumClassLegacy");
    public static final String LDIMAGE_CLASS = TargetClassTable.baselineValue(TABLE, "ldimageClass");
    public static final String COLOR_TYPE_CLASS3 = TargetClassTable.baselineValue(TABLE, "colorTypeClass3");
    public static final String LAYER_INFO_READER = TargetClassTable.baselineValue(TABLE, "layerInfoReader");
    public static final String LAYER_MODERN = TargetClassTable.baselineValue(TABLE, "layerModern");
    public static final String LAYER_LEGACY = TargetClassTable.baselineValue(TABLE, "layerLegacy");
    public static final String PSD_READER = TargetClassTable.baselineValue(TABLE, "psdReader");
    public static final String LDIMAGE = TargetClassTable.baselineValue(TABLE, "ldimage");
    public static final String EDGE_CLEAN_HOST = TargetClassTable.baselineValue(TABLE, "edgeCleanHost");
    public static final String K_A_METHOD = TargetClassTable.baselineValue(TABLE, "kAMethod");
    public static final String K_A_DESC = TargetClassTable.baselineValue(TABLE, "kADesc");
    public static final String LAYER_ASSEMBLE_METHOD = TargetClassTable.baselineValue(TABLE, "layerAssembleMethod");
    public static final String CREATE_FIT_DESC = TargetClassTable.baselineValue(TABLE, "createFitDesc");
    public static final String TARGET_INTERNAL_NAME3 = TargetClassTable.baselineValue(TABLE, "targetInternalName3");
    public static final String FIELD_F_NAME = TargetClassTable.baselineValue(TABLE, "fieldFName");
    public static final String FIELD_F_DESC = TargetClassTable.baselineValue(TABLE, "fieldFDesc");
    public static final String WRITE_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "writeMethodName");
    public static final String WRITE_METHOD_DESC = TargetClassTable.baselineValue(TABLE, "writeMethodDesc");
    public static final String SERIALIZE_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "serializeMethodName");
    public static final String PSD_PASS_THROUGH_BLEND_OWNER =
            TargetClassTable.baselineValue(TABLE, "psdPassThroughBlendOwner");
    public static final String PSD_PASS_THROUGH_BLEND_METHOD =
            TargetClassTable.baselineValue(TABLE, "psdPassThroughBlendMethod");
    public static final String READER_WRAPPER_FIELD = TargetClassTable.baselineValue(TABLE, "readerWrapperField");
    public static final String STREAM_BYTES_FIELD = TargetClassTable.baselineValue(TABLE, "streamBytesField");
    public static final String STREAM_POS_FIELD = TargetClassTable.baselineValue(TABLE, "streamPosField");
    public static final String RESULT_CLASS2 = TargetClassTable.baselineValue(TABLE, "resultClass2");
    public static final String TARGET_INTERNAL_NAME4 = TargetClassTable.baselineValue(TABLE, "targetInternalName4");
    public static final String RESULT_INTERNAL_NAME = TargetClassTable.baselineValue(TABLE, "resultInternalName");
    public static final String DECODE_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "decodeMethodName");
    public static final String ENCODE_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "encodeMethodName");
    public static final String CHANNEL_DECODE_DESC = TargetClassTable.baselineValue(TABLE, "channelDecodeDesc");
    public static final String MERGED_DECODE_DESC = TargetClassTable.baselineValue(TABLE, "mergedDecodeDesc");
    public static final String CHANNEL_ENCODE_DESC = TargetClassTable.baselineValue(TABLE, "channelEncodeDesc");
    public static final String RENDER_SYSTEM50 = TargetClassTable.baselineValue(TABLE, "renderSystem50");
    public static final String RENDER_SYSTEM53 = TargetClassTable.baselineValue(TABLE, "renderSystem53");
    public static final String RENDER_IMPL_METHOD = TargetClassTable.baselineValue(TABLE, "renderImplMethod");
    public static final String RENDER_IMPL_DESCRIPTOR50 =
            TargetClassTable.baselineValue(TABLE, "renderImplDescriptor50");
    public static final String RENDER_IMPL_DESCRIPTOR53 =
            TargetClassTable.baselineValue(TABLE, "renderImplDescriptor53");
    public static final String TRAVERSE_METHOD = TargetClassTable.baselineValue(TABLE, "traverseMethod");
    public static final String SHADER_HELPER50 = TargetClassTable.baselineValue(TABLE, "shaderHelper50");
    public static final String SHADER_HELPER52 = TargetClassTable.baselineValue(TABLE, "shaderHelper52");
    public static final String SHADER_HELPER53 = TargetClassTable.baselineValue(TABLE, "shaderHelper53");
    public static final String SORTING_INFO_OWNER = TargetClassTable.baselineValue(TABLE, "sortingInfoOwner");
    public static final String SHADER_DEFAULT_METHOD = TargetClassTable.baselineValue(TABLE, "shaderDefaultMethod");
    public static final String GET_SORTING_INFO_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "getSortingInfoDescriptor");
    public static final String FIELD_DEBUG_FLAG_D = TargetClassTable.baselineValue(TABLE, "fieldDebugFlagD");
    public static final String FIELD_RENDERERS_H = TargetClassTable.baselineValue(TABLE, "fieldRenderersH");
    public static final String ROOT_ENTITY_GETTER_METHOD =
            TargetClassTable.baselineValue(TABLE, "rootEntityGetterMethod");
    public static final String GET_SORTING_INFO_DESCRIPTOR2 =
            TargetClassTable.baselineValue(TABLE, "getSortingInfoDescriptor2");
    public static final String POOL_LEASE_OWNER = TargetClassTable.baselineValue(TABLE, "poolLeaseOwner");
    public static final String ACQUIRE_LEASE_METHOD = TargetClassTable.baselineValue(TABLE, "acquireLeaseMethod");
    public static final String ACQUIRE_LEASE_DESCRIPTOR1 =
            TargetClassTable.baselineValue(TABLE, "acquireLeaseDescriptor1");
    public static final String ACQUIRE_LEASE_DESCRIPTOR2 =
            TargetClassTable.baselineValue(TABLE, "acquireLeaseDescriptor2");
    public static final String POOL_ENTRY_OWNER = TargetClassTable.baselineValue(TABLE, "poolEntryOwner");
    public static final String LEASE_OWNER = TargetClassTable.baselineValue(TABLE, "leaseOwner");
    public static final String GET_FREE_SET_METHOD = TargetClassTable.baselineValue(TABLE, "getFreeSetMethod");
    public static final String GET_RENDER_TEXTURE_METHOD =
            TargetClassTable.baselineValue(TABLE, "getRenderTextureMethod");
    public static final String BUFFERED_RANDOM_ACCESS_TARGET =
            TargetClassTable.baselineValue(TABLE, "bufferedRandomAccessTarget");
    public static final String RAF_FIELD2 = TargetClassTable.baselineValue(TABLE, "rafField2");
    public static final String METHOD_GET_RAF2 = TargetClassTable.baselineValue(TABLE, "methodGetRaf2");
    public static final String METHOD_CLOSE2 = TargetClassTable.baselineValue(TABLE, "methodClose2");
    public static final String METHOD_SEEK2 = TargetClassTable.baselineValue(TABLE, "methodSeek2");
    public static final String METHOD_FILE_POINTER = TargetClassTable.baselineValue(TABLE, "methodFilePointer");
    public static final String METHOD_ZEROS = TargetClassTable.baselineValue(TABLE, "methodZeros");
    public static final String METHOD_WRITE = TargetClassTable.baselineValue(TABLE, "methodWrite");
    public static final String FLOAT_SERIALIZER = TargetClassTable.baselineValue(TABLE, "floatSerializer");
    public static final String INT_SERIALIZER = TargetClassTable.baselineValue(TABLE, "intSerializer");
    public static final String XML_STRING_METHOD_NAME = TargetClassTable.baselineValue(TABLE, "xmlStringMethodName");
    public static final String UT_IMAGE_PNG_TARGET = TargetClassTable.baselineValue(TABLE, "utImagePngTarget");
    public static final String SAVE_IMAGE_EXE_DESC = TargetClassTable.baselineValue(TABLE, "saveImageExeDesc");
    public static final String INPUT_EVENT_DESCRIPTOR = TargetClassTable.baselineValue(TABLE, "inputEventDescriptor");
    public static final String COMPONENTS_METHOD = TargetClassTable.baselineValue(TABLE, "componentsMethod");
    public static final String FLOAT_ARRAY_PARSE_TARGET =
            TargetClassTable.baselineValue(TABLE, "floatArrayParseTarget");
    public static final String DRAW_DESC = TargetClassTable.baselineValue(TABLE, "drawDesc");
    public static final String LIFECYCLE_DESCS = TargetClassTable.baselineValue(TABLE, "lifecycleDescs");
    public static final String MATRIX_FLOATS_METHOD = TargetClassTable.baselineValue(TABLE, "matrixFloatsMethod");
    public static final String TEXTURE_LAMBDA_INIT_DESC =
            TargetClassTable.baselineValue(TABLE, "textureLambdaInitDesc");
    public static final String BIND_TEXTURE_DESC = TargetClassTable.baselineValue(TABLE, "bindTextureDesc");
    public static final String SORTING_OWNER = TargetClassTable.baselineValue(TABLE, "sortingOwner");
    public static final String SORTING_METHOD = TargetClassTable.baselineValue(TABLE, "sortingMethod");
    public static final String COMPONENTS_LIST_METHOD2 = TargetClassTable.baselineValue(TABLE, "componentsListMethod2");
    public static final String STARTUP_METHOD = TargetClassTable.baselineValue(TABLE, "startupMethod");
    public static final String INIT = TargetClassTable.baselineValue(TABLE, "init");
    public static final String EDGE = TargetClassTable.baselineValue(TABLE, "edge");
    public static final String HOST = TargetClassTable.baselineValue(TABLE, "host");
    public static final String LAZY_TRIANGULATION_EDGE_H =
            TargetClassTable.baselineValue(TABLE, "lazyTriangulationEdgeH");
    public static final String LAZY_TRIANGULATION_EDGE_J =
            TargetClassTable.baselineValue(TABLE, "lazyTriangulationEdgeJ");
    public static final String LAZY_TRIANGULATION_EDGE_L =
            TargetClassTable.baselineValue(TABLE, "lazyTriangulationEdgeL");
    public static final String LAZY_TRIANGULATION_EDGE_R =
            TargetClassTable.baselineValue(TABLE, "lazyTriangulationEdgeR");
    public static final String LAZY_TRIANGULATION_EDGE_PREPARATION_H =
            TargetClassTable.baselineValue(TABLE, "lazyTriangulationEdgePreparationH");
    public static final String LAZY_TRIANGULATION_EDGE_PREPARATION_J =
            TargetClassTable.baselineValue(TABLE, "lazyTriangulationEdgePreparationJ");
    public static final String LAZY_TRIANGULATION_EDGE_PREPARATION_L =
            TargetClassTable.baselineValue(TABLE, "lazyTriangulationEdgePreparationL");
    public static final String LAZY_TRIANGULATION_EDGE_PREPARATION_R =
            TargetClassTable.baselineValue(TABLE, "lazyTriangulationEdgePreparationR");
    public static final String LAZY_TRIANGULATION_EDGE_PREPARATION_K =
            TargetClassTable.baselineValue(TABLE, "lazyTriangulationEdgePreparationK");
    public static final String MATH52 = TargetClassTable.baselineValue(TABLE, "math52");
    public static final String MATH5051 = TargetClassTable.baselineValue(TABLE, "math5051");
    public static final String CORNER_FIELDS_A = TargetClassTable.baselineValue(TABLE, "cornerFieldsA");
    public static final String CORNER_FIELDS_B = TargetClassTable.baselineValue(TABLE, "cornerFieldsB");
    public static final String CORNER_FIELDS_C = TargetClassTable.baselineValue(TABLE, "cornerFieldsC");
    public static final String TARGET_INTERNAL_NAME5 = TargetClassTable.baselineValue(TABLE, "targetInternalName5");
    public static final String CORNER_GETTERS_A = TargetClassTable.baselineValue(TABLE, "cornerGettersA");
    public static final String CORNER_GETTERS_B = TargetClassTable.baselineValue(TABLE, "cornerGettersB");
    public static final String CORNER_GETTERS_C = TargetClassTable.baselineValue(TABLE, "cornerGettersC");
    public static final String ANGLE_METHOD = TargetClassTable.baselineValue(TABLE, "angleMethod");
    public static final String SINGLETON_FIELD = TargetClassTable.baselineValue(TABLE, "singletonField");
    public static final String THRESHOLD_FIELD = TargetClassTable.baselineValue(TABLE, "thresholdField");
    public static final String THRESHOLD_METHOD = TargetClassTable.baselineValue(TABLE, "thresholdMethod");
    public static final String COLLECTION = TargetClassTable.baselineValue(TABLE, "collection");
    public static final String QUERY_CALL = TargetClassTable.baselineValue(TABLE, "queryCall");
    public static final String APPEND_CALL = TargetClassTable.baselineValue(TABLE, "appendCall");
    public static final String TRIANGULATION_ANGLE_GUARD_H =
            TargetClassTable.baselineValue(TABLE, "triangulationAngleGuardH");
    public static final String TRIANGULATION_ANGLE_GUARD_R =
            TargetClassTable.baselineValue(TABLE, "triangulationAngleGuardR");
    public static final String EDGE2 = TargetClassTable.baselineValue(TABLE, "edge2");
    public static final String TRIANGLE = TargetClassTable.baselineValue(TABLE, "triangle");
    public static final String SET_FIELD = TargetClassTable.baselineValue(TABLE, "setField");
    public static final String MEMBERSHIP_INTERNAL_NAME =
            TargetClassTable.baselineValue(TABLE, "membershipInternalName");
    public static final String TRIANGULATION_MEMBERSHIP_OWNER =
            TargetClassTable.baselineValue(TABLE, "triangulationMembershipOwner");
    public static final String TRIANGULATION_MEMBERSHIP_METHOD =
            TargetClassTable.baselineValue(TABLE, "triangulationMembershipMethod");
    public static final String LIST_SIZE_ACCESS = TargetClassTable.baselineValue(TABLE, "listSizeAccess");
    public static final String EDGE_LIST_ACCESS = TargetClassTable.baselineValue(TABLE, "edgeListAccess");
    public static final String TARGET_EDGE_SET_INTERNAL_NAME =
            TargetClassTable.baselineValue(TABLE, "targetEdgeSetInternalName");
    public static final String TARGET_SOLVER_INTERNAL_NAME =
            TargetClassTable.baselineValue(TABLE, "targetSolverInternalName");
    public static final String TARGET_BASE_SOLVER_INTERNAL_NAME =
            TargetClassTable.baselineValue(TABLE, "targetBaseSolverInternalName");
    public static final String TRIANGLE2 = TargetClassTable.baselineValue(TABLE, "triangle2");
    public static final String EDGE3 = TargetClassTable.baselineValue(TABLE, "edge3");
    public static final String CONTOUR_INPUT = TargetClassTable.baselineValue(TABLE, "contourInput");
    public static final String LINKED_HASH_SET_FIELD = TargetClassTable.baselineValue(TABLE, "linkedHashSetField");
    public static final String ARRAY_LIST_FIELD = TargetClassTable.baselineValue(TABLE, "arrayListField");
    public static final String EDGE_ITERATOR_METHODS_B = TargetClassTable.baselineValue(TABLE, "edgeIteratorMethodsB");
    public static final String EDGE_ITERATOR_METHODS_C = TargetClassTable.baselineValue(TABLE, "edgeIteratorMethodsC");
    public static final String TARGET_CLASS_NAME = TargetClassTable.baselineValue(TABLE, "targetClassName");
    public static final String FRAME_OWNER3 = TargetClassTable.baselineValue(TABLE, "frameOwner3");
    public static final String UNIFORM_LOCATION_CALL_SITE_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "uniformLocationCallSiteDescriptor");
    public static final String GL_OWNER = TargetClassTable.baselineValue(TABLE, "glOwner");
    public static final String GL_ACCESSOR = TargetClassTable.baselineValue(TABLE, "glAccessor");
    public static final String FLOAT_OWNER = TargetClassTable.baselineValue(TABLE, "floatOwner");
    public static final String INDEX_OWNER = TargetClassTable.baselineValue(TABLE, "indexOwner");
    public static final String BASE_OWNER2 = TargetClassTable.baselineValue(TABLE, "baseOwner2");
    public static final String SKIPPED_FRAME_UPLOAD_ELISION_METHOD =
            TargetClassTable.baselineValue(TABLE, "skippedFrameUploadElisionMethod");
    public static final String BUFFER_UPLOAD_METHOD = TargetClassTable.baselineValue(TABLE, "bufferUploadMethod");
    public static final String FIELD_SORTING_LAYER_A = TargetClassTable.baselineValue(TABLE, "fieldSortingLayerA");
    public static final String IMMEDIATE_DRAWER_OWNER = TargetClassTable.baselineValue(TABLE, "immediateDrawerOwner");
    public static final String IMMEDIATE_POOL_OWNER = TargetClassTable.baselineValue(TABLE, "immediatePoolOwner");
    public static final String IMMEDIATE_DRAWER_ITEM_OWNER =
            TargetClassTable.baselineValue(TABLE, "immediateDrawerItemOwner");
    public static final String RENDER_SYSTEM_IMMEDIATE_METHOD =
            TargetClassTable.baselineValue(TABLE, "renderSystemImmediateMethod");
    public static final String IMMEDIATE_POOLS_FIELD = TargetClassTable.baselineValue(TABLE, "immediatePoolsField");
    public static final String IMMEDIATE_POOL_ACTIVE_MAP_FIELD =
            TargetClassTable.baselineValue(TABLE, "immediatePoolActiveMapField");
    public static final String IMMEDIATE_ITEM_ENTITY_METHOD =
            TargetClassTable.baselineValue(TABLE, "immediateItemEntityMethod");
    public static final String SINGLETON_FIELD2 = TargetClassTable.baselineValue(TABLE, "singletonField2");
    public static final String EXT_C_OWNER = TargetClassTable.baselineValue(TABLE, "extCOwner");
    public static final String EXT_I_OWNER = TargetClassTable.baselineValue(TABLE, "extIOwner");
    public static final String EXT_J_OWNER = TargetClassTable.baselineValue(TABLE, "extJOwner");
    public static final String EXT_K_OWNER = TargetClassTable.baselineValue(TABLE, "extKOwner");
    public static final String ROT_HELPER_OWNER = TargetClassTable.baselineValue(TABLE, "rotHelperOwner");
    public static final String SORTING_LAYER_OWNER = TargetClassTable.baselineValue(TABLE, "sortingLayerOwner");
    public static final String SORTING_LAYER_VALUE_OWNER =
            TargetClassTable.baselineValue(TABLE, "sortingLayerValueOwner");
    public static final String MESH_BASE_OWNER = TargetClassTable.baselineValue(TABLE, "meshBaseOwner");
    public static final String FLOAT_BUFFER_OWNER3 = TargetClassTable.baselineValue(TABLE, "floatBufferOwner3");
    public static final String INT_BUFFER_OWNER2 = TargetClassTable.baselineValue(TABLE, "intBufferOwner2");
    public static final String CCOLOR_COMPANION_OWNER = TargetClassTable.baselineValue(TABLE, "ccolorCompanionOwner");
    public static final String TRANSFORM_INTERFACE_OWNER =
            TargetClassTable.baselineValue(TABLE, "transformInterfaceOwner");
    public static final String COPY_INFO_OWNER = TargetClassTable.baselineValue(TABLE, "copyInfoOwner");
    public static final String COPY_MODE_OWNER = TargetClassTable.baselineValue(TABLE, "copyModeOwner");
    public static final String LEGACY_SIMPLE_GRID_OWNER =
            TargetClassTable.baselineValue(TABLE, "legacySimpleGridOwner");
    public static final String DEBUG_FLAG_OWNER = TargetClassTable.baselineValue(TABLE, "debugFlagOwner");
    public static final String REINIT_DESCRIPTOR = TargetClassTable.baselineValue(TABLE, "reinitDescriptor");
    public static final String ACTION_DEFORM_LIST_TO_FLOATS_METHOD =
            TargetClassTable.baselineValue(TABLE, "actionDeformListToFloatsMethod");
    public static final String ACTION_LEGACY_TRANSFORM_FLOATS_METHOD =
            TargetClassTable.baselineValue(TABLE, "actionLegacyTransformFloatsMethod");
    public static final String ACTION_LEGACY_TRANSFORM_FLOATS_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "actionLegacyTransformFloatsDescriptor");
    public static final String ACTION_OFFSET_FLOATS_METHOD =
            TargetClassTable.baselineValue(TABLE, "actionOffsetFloatsMethod");
    public static final String ROT_TRANSFORM_EXE_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "rotTransformExeDescriptor");
    public static final String ROT_HELPER_METHOD = TargetClassTable.baselineValue(TABLE, "rotHelperMethod");
    public static final String ROT_HELPER_DESCRIPTOR = TargetClassTable.baselineValue(TABLE, "rotHelperDescriptor");
    public static final String LEGACY_OVERLAY_VIEW_OWNER =
            TargetClassTable.baselineValue(TABLE, "legacyOverlayViewOwner");
    public static final String OVERLAY_VIEW_OWNER = TargetClassTable.baselineValue(TABLE, "overlayViewOwner");
    public static final String OVERLAY_HELPER_OWNER = TargetClassTable.baselineValue(TABLE, "overlayHelperOwner");
    public static final String DRAW_ENTITY_ARTMESH_UPDATE_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "drawEntityArtmeshUpdateDescriptor");
    public static final String EXTENSION_BEZIER_EVAL_OWNER =
            TargetClassTable.baselineValue(TABLE, "extensionBezierEvalOwner");
    public static final String EXTENSION_BEZIER_MATH_OWNER =
            TargetClassTable.baselineValue(TABLE, "extensionBezierMathOwner");
    public static final String EXTENSION_METHOD_A = TargetClassTable.baselineValue(TABLE, "extensionMethodA");
    public static final String EXTENSION_BEZIER_DRAG_EVAL_DESCRIPTOR1 =
            TargetClassTable.baselineValue(TABLE, "extensionBezierDragEvalDescriptor1");
    public static final String EXTENSION_BEZIER_DRAG_EVAL_DESCRIPTOR2 =
            TargetClassTable.baselineValue(TABLE, "extensionBezierDragEvalDescriptor2");
    public static final String EXTENSION_COONS_EVAL_DESCRIPTOR1 =
            TargetClassTable.baselineValue(TABLE, "extensionCoonsEvalDescriptor1");
    public static final String EXTENSION_COONS_EVAL_DESCRIPTOR2 =
            TargetClassTable.baselineValue(TABLE, "extensionCoonsEvalDescriptor2");
    public static final String EXTENSION_COONS_INVERT_DESCRIPTOR1 =
            TargetClassTable.baselineValue(TABLE, "extensionCoonsInvertDescriptor1");
    public static final String EXTENSION_COONS_INVERT_DESCRIPTOR2 =
            TargetClassTable.baselineValue(TABLE, "extensionCoonsInvertDescriptor2");
    public static final String EXTENSION_COONS_INVERT_DESCRIPTOR3 =
            TargetClassTable.baselineValue(TABLE, "extensionCoonsInvertDescriptor3");
    public static final String KEYFORM_REINIT_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "keyformReinitDescriptor");
    public static final String KEYFORM_GRID_MUTATOR_DESCRIPTORS =
            TargetClassTable.baselineValue(TABLE, "keyformGridMutatorDescriptors");
    public static final String LEGACY_OVERLAY_METHOD_V500 =
            TargetClassTable.baselineValue(TABLE, "legacyOverlayMethodV500");
    public static final String OVERLAY_HELPER_METHOD = TargetClassTable.baselineValue(TABLE, "overlayHelperMethod");
    public static final String OVERLAY_HELPER_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "overlayHelperDescriptor");
    public static final String UPDATE_MODEL_METHOD = TargetClassTable.baselineValue(TABLE, "updateModelMethod");
    public static final String BUFFER_UPLOAD_METHOD2 = TargetClassTable.baselineValue(TABLE, "bufferUploadMethod2");
    public static final String ACTION_PACK_OWNER = TargetClassTable.baselineValue(TABLE, "actionPackOwner");
    public static final String EXT_RESULT_J_OWNER = TargetClassTable.baselineValue(TABLE, "extResultJOwner");
    public static final String WARP_GRID_INTERPOLATION_OWNER =
            TargetClassTable.baselineValue(TABLE, "warpGridInterpolationOwner");
    public static final String WARP_GRID_INTERPOLATION_METHOD =
            TargetClassTable.baselineValue(TABLE, "warpGridInterpolationMethod");
    public static final String SINGLETON_FIELD3 = TargetClassTable.baselineValue(TABLE, "singletonField3");
    public static final String BORDER_GRID_OWNER = TargetClassTable.baselineValue(TABLE, "borderGridOwner");
    public static final String BORDER_GRID_ITEM_OWNER = TargetClassTable.baselineValue(TABLE, "borderGridItemOwner");
    public static final String BORDER_GRID_METHOD = TargetClassTable.baselineValue(TABLE, "borderGridMethod");
    public static final String BORDER_ITEMS_FIELD = TargetClassTable.baselineValue(TABLE, "borderItemsField");
    public static final String LOG_FIELD_A = TargetClassTable.baselineValue(TABLE, "logFieldA");
    public static final String LOG_METHOD_C = TargetClassTable.baselineValue(TABLE, "logMethodC");
    public static final String GRAPHICS_WRAPPER_COLOR_METHOD_B =
            TargetClassTable.baselineValue(TABLE, "graphicsWrapperColorMethodB");
    public static final String GRAPHICS_WRAPPER_SHAPE_METHOD_B =
            TargetClassTable.baselineValue(TABLE, "graphicsWrapperShapeMethodB");
    public static final String GRAPHICS_WRAPPER_STROKE_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "graphicsWrapperStrokeMethodA");
    public static final String GRAPHICS_WRAPPER_INT4_FLOAT_VOID_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "graphicsWrapperInt4FloatVoidMethodA");
    public static final String GRAPHICS_WRAPPER_INT4_VOID_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "graphicsWrapperInt4VoidMethodA");
    public static final String GRAPHICS_WRAPPER_INT4_VOID_METHOD_F =
            TargetClassTable.baselineValue(TABLE, "graphicsWrapperInt4VoidMethodF");
    public static final String GRAPHICS_WRAPPER_INT4_VOID_METHOD_C =
            TargetClassTable.baselineValue(TABLE, "graphicsWrapperInt4VoidMethodC");
    public static final String GRAPHICS_WRAPPER_FONT_METHOD_J =
            TargetClassTable.baselineValue(TABLE, "graphicsWrapperFontMethodJ");
    public static final String GRAPH_EDITOR_CLASS_DESCRIPTOR_SUFFIX =
            TargetClassTable.baselineValue(TABLE, "graphEditorClassDescriptorSuffix");
    public static final String GRAPH_EDITOR_MOVIE_INFO_CLASS_SUFFIX =
            TargetClassTable.baselineValue(TABLE, "graphEditorMovieInfoClassSuffix");
    public static final String GRAPH_EDITOR_MOVIE_INFO_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "graphEditorMovieInfoMethodA");
    public static final String GRAPH_EDITOR_MOVIE_INFO_CLASS_DESCRIPTOR_CONTINUATION =
            TargetClassTable.baselineValue(TABLE, "graphEditorMovieInfoClassDescriptorContinuation");
    public static final String CONFIRM_METHOD_A = TargetClassTable.baselineValue(TABLE, "confirmMethodA");
    public static final String TEXTURE_UPDATE_FIELD_A = TargetClassTable.baselineValue(TABLE, "textureUpdateFieldA");
    public static final String PROGRESS_METHOD_B = TargetClassTable.baselineValue(TABLE, "progressMethodB");
    public static final String COORDINATOR_ENQUEUE_DESC_MEMBER_A =
            TargetClassTable.baselineValue(TABLE, "coordinatorEnqueueDescMemberA");
    public static final String PROGRESS_MEMBER_A = TargetClassTable.baselineValue(TABLE, "progressMemberA");
    public static final String ATLAS_DIRECT_COMPOSITING_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "atlasDirectCompositingMethodA");
    public static final String CONFIRM_METHOD_A2 = TargetClassTable.baselineValue(TABLE, "confirmMethodA2");
    public static final String G_METHOD = TargetClassTable.baselineValue(TABLE, "gMethod");
    public static final String CANCEL_M = TargetClassTable.baselineValue(TABLE, "cancelM");
    public static final String SUB_TASK_M = TargetClassTable.baselineValue(TABLE, "subTaskM");
    public static final String HINTS_METHOD_A = TargetClassTable.baselineValue(TABLE, "hintsMethodA");
    public static final String PROGRESS_COMPANION = TargetClassTable.baselineValue(TABLE, "progressCompanion");
    public static final String UNWRAP_M = TargetClassTable.baselineValue(TABLE, "unwrapM");
    public static final String EDGE_HELPER_METHOD_A = TargetClassTable.baselineValue(TABLE, "edgeHelperMethodA");
    public static final String HELPER_INSTANCE = TargetClassTable.baselineValue(TABLE, "helperInstance");
    public static final String HELPER_EDGE_M = TargetClassTable.baselineValue(TABLE, "helperEdgeM");
    public static final String RECURSIVE_ACTION_HOST_CLASS =
            TargetClassTable.baselineValue(TABLE, "recursiveActionHostClass");
    public static final String RECURSIVE_ACTION_HOST_CLASS2 =
            TargetClassTable.baselineValue(TABLE, "recursiveActionHostClass2");
    public static final String RECURSIVE_ACTION_HOST_CLASS3 =
            TargetClassTable.baselineValue(TABLE, "recursiveActionHostClass3");
    public static final String C_METHOD_A = TargetClassTable.baselineValue(TABLE, "cMethodA");
    public static final String G_INSTANCE = TargetClassTable.baselineValue(TABLE, "gInstance");
    public static final String G_DRAW_M = TargetClassTable.baselineValue(TABLE, "gDrawM");
    public static final String UI_G_METHOD_A = TargetClassTable.baselineValue(TABLE, "uiGMethodA");
    public static final String UI_G_METHOD_E = TargetClassTable.baselineValue(TABLE, "uiGMethodE");
    public static final String UI_G_METHOD_A2 = TargetClassTable.baselineValue(TABLE, "uiGMethodA2");
    public static final String UI_G_METHOD_A3 = TargetClassTable.baselineValue(TABLE, "uiGMethodA3");
    public static final String UI_G_METHOD_D = TargetClassTable.baselineValue(TABLE, "uiGMethodD");
    public static final String PROGRESS_METHOD_A = TargetClassTable.baselineValue(TABLE, "progressMethodA");
    public static final String PROGRESS_METHOD_A2 = TargetClassTable.baselineValue(TABLE, "progressMethodA2");
    public static final String PROGRESS_METHOD_B2 = TargetClassTable.baselineValue(TABLE, "progressMethodB2");
    public static final String SOLVER_BASE = TargetClassTable.baselineValue(TABLE, "solverBase");
    public static final String SWITCH_CLASS = TargetClassTable.baselineValue(TABLE, "switchClass");
    public static final String ITEM_CLASS = TargetClassTable.baselineValue(TABLE, "itemClass");
    public static final String COLOR_TYPE = TargetClassTable.baselineValue(TABLE, "colorType");
    public static final String MANAGER_MEMBER_A = TargetClassTable.baselineValue(TABLE, "managerMemberA");
    public static final String MANAGER_METHOD_A = TargetClassTable.baselineValue(TABLE, "managerMethodA");
    public static final String DATA_MODEL_FILL_COLOR_GETTER =
            TargetClassTable.baselineValue(TABLE, "dataModelFillColorGetter");
    public static final String DATA_MODEL_STROKE_COLOR_GETTER =
            TargetClassTable.baselineValue(TABLE, "dataModelStrokeColorGetter");
    public static final String COMPANION = TargetClassTable.baselineValue(TABLE, "companion");
    public static final String COMPANION_FILL = TargetClassTable.baselineValue(TABLE, "companionFill");
    public static final String COMPANION_STROKE = TargetClassTable.baselineValue(TABLE, "companionStroke");
    public static final String DATA_MODEL_MEMBER_I = TargetClassTable.baselineValue(TABLE, "dataModelMemberI");
    public static final String DATA_MODEL_MEMBER_J = TargetClassTable.baselineValue(TABLE, "dataModelMemberJ");
    public static final String DATA_MODEL_COMPANION_MEMBER_B =
            TargetClassTable.baselineValue(TABLE, "dataModelCompanionMemberB");
    public static final String DATA_MODEL_COMPANION_MEMBER_C =
            TargetClassTable.baselineValue(TABLE, "dataModelCompanionMemberC");
    public static final String DATA_MODEL_MEMBER_A = TargetClassTable.baselineValue(TABLE, "dataModelMemberA");
    public static final String LAYER_CORE_A_METHOD_K = TargetClassTable.baselineValue(TABLE, "layerCoreAMethodK");
    public static final String ATLAS_INTERACTIVE_RENDER_METHOD_B =
            TargetClassTable.baselineValue(TABLE, "atlasInteractiveRenderMethodB");
    public static final String RENDER_SYSTEM_LEASE = TargetClassTable.baselineValue(TABLE, "renderSystemLease");
    public static final String GET_RENDER_TEXTURE = TargetClassTable.baselineValue(TABLE, "getRenderTexture");
    public static final String POOL_INSTANCE = TargetClassTable.baselineValue(TABLE, "poolInstance");
    public static final String POOL_RELEASE = TargetClassTable.baselineValue(TABLE, "poolRelease");
    public static final String GETTER = TargetClassTable.baselineValue(TABLE, "getter");
    public static final String RENDER_SYSTEM_LEASE2 = TargetClassTable.baselineValue(TABLE, "renderSystemLease2");
    public static final String CONTEXT_TYPE = TargetClassTable.baselineValue(TABLE, "contextType");
    public static final String CONTEXT_CAMERA = TargetClassTable.baselineValue(TABLE, "contextCamera");
    public static final String MESH_TYPE = TargetClassTable.baselineValue(TABLE, "meshType");
    public static final String MATRIX_VALUES = TargetClassTable.baselineValue(TABLE, "matrixValues");
    public static final String LEASE_GL = TargetClassTable.baselineValue(TABLE, "leaseGl");
    public static final String LEASE_TEXTURE = TargetClassTable.baselineValue(TABLE, "leaseTexture");
    public static final String GUID_ROOT_ACCESSOR = TargetClassTable.baselineValue(TABLE, "guidRootAccessor");
    public static final String INSPECTOR_LOCK_INSTANCE_GETTER =
            TargetClassTable.baselineValue(TABLE, "inspectorLockInstanceGetter");
    public static final String INSPECTOR_LOCK_ACTIVE_ACCESSOR =
            TargetClassTable.baselineValue(TABLE, "inspectorLockActiveAccessor");
    public static final String IS_DOWNSCALE_CANDIDATE_HOST_CLASS =
            TargetClassTable.baselineValue(TABLE, "isDownscaleCandidateHostClass");
    public static final String EDGE_AND_DOWNSCALE_METHOD_B =
            TargetClassTable.baselineValue(TABLE, "edgeAndDownscaleMethodB");
    public static final String EDGE_AND_DOWNSCALE_HOST_CLASS =
            TargetClassTable.baselineValue(TABLE, "edgeAndDownscaleHostClass");
    public static final String IS_CLONER_CANDIDATE_CLASS_SUFFIX =
            TargetClassTable.baselineValue(TABLE, "isClonerCandidateClassSuffix");
    public static final String GET_TEXTURE_RESOURCES = TargetClassTable.baselineValue(TABLE, "getTextureResources");
    public static final String GET_SETTING = TargetClassTable.baselineValue(TABLE, "getSetting");
    public static final String DESC_WRITE_BYTE_METHOD_A = TargetClassTable.baselineValue(TABLE, "descWriteByteMethodA");
    public static final String MOC_BUILDER_METHOD_C = TargetClassTable.baselineValue(TABLE, "mocBuilderMethodC");
    public static final String UTIL_BYTE_STREAM_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "utilByteStreamMethodA");
    public static final String IS_WRITE_BYTES = TargetClassTable.baselineValue(TABLE, "isWriteBytes");
    public static final String IS_CLONER_WITH_LINEAR_SCANS_CLASS_SUFFIX =
            TargetClassTable.baselineValue(TABLE, "isClonerWithLinearScansClassSuffix");
    public static final String EXPORT_FORMAT_METHOD_A = TargetClassTable.baselineValue(TABLE, "exportFormatMethodA");
    public static final String IS_CANDIDATE_MOC_METHOD = TargetClassTable.baselineValue(TABLE, "isCandidateMocMethod");
    public static final String IS_ASSERT_METHOD = TargetClassTable.baselineValue(TABLE, "isAssertMethod");
    public static final String INLINE_PROBE = TargetClassTable.baselineValue(TABLE, "inlineProbe");
    public static final String VISIT_TYPE_INSN_CLASS_SUFFIX =
            TargetClassTable.baselineValue(TABLE, "visitTypeInsnClassSuffix");
    public static final String MOC_BUILDER_CLASS_SUFFIX =
            TargetClassTable.baselineValue(TABLE, "mocBuilderClassSuffix");
    public static final String IS_INTERN_CALL_METHOD_B = TargetClassTable.baselineValue(TABLE, "isInternCallMethodB");
    public static final String REVIEWED_SHAPE = TargetClassTable.baselineValue(TABLE, "reviewedShape");
    public static final String METHOD_A2 = TargetClassTable.baselineValue(TABLE, "methodA2");
    public static final String METHOD_A3 = TargetClassTable.baselineValue(TABLE, "methodA3");
    public static final String METHOD_A4 = TargetClassTable.baselineValue(TABLE, "methodA4");
    public static final String DERIVED_CACHE_SERIALIZATION_PATCH_HOST_CLASS =
            TargetClassTable.baselineValue(TABLE, "derivedCacheSerializationPatchHostClass");
    public static final String DERIVED_CACHE_SERIALIZATION_PATCH_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "derivedCacheSerializationPatchMethodA");
    public static final String KEY_CLASS = TargetClassTable.baselineValue(TABLE, "keyClass");
    public static final String CALCULATOR_CLASS = TargetClassTable.baselineValue(TABLE, "calculatorClass");
    public static final String CONSTANTS = TargetClassTable.baselineValue(TABLE, "constants");
    public static final String RADIANS = TargetClassTable.baselineValue(TABLE, "radians");
    public static final String INSERTED = TargetClassTable.baselineValue(TABLE, "inserted");
    public static final String CLEAR_REFERENCES_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "clearReferencesMethodA");
    public static final String INTERVAL = TargetClassTable.baselineValue(TABLE, "interval");
    public static final String FRACTION = TargetClassTable.baselineValue(TABLE, "fraction");
    public static final String CALCULATOR = TargetClassTable.baselineValue(TABLE, "calculator");
    public static final String INITIALIZE = TargetClassTable.baselineValue(TABLE, "initialize");
    public static final String EVALUATE = TargetClassTable.baselineValue(TABLE, "evaluate");
    public static final String BUF_GET_GL = TargetClassTable.baselineValue(TABLE, "bufGetGl");
    public static final String BUF_SET_GL = TargetClassTable.baselineValue(TABLE, "bufSetGl");
    public static final String BUF_GET_INT_BUFFER = TargetClassTable.baselineValue(TABLE, "bufGetIntBuffer");
    public static final String BUF_SET_REINIT = TargetClassTable.baselineValue(TABLE, "bufSetReinit");
    public static final String BUF_SET_DIRTY = TargetClassTable.baselineValue(TABLE, "bufSetDirty");
    public static final String COMPONENTS_GET_LIST = TargetClassTable.baselineValue(TABLE, "componentsGetList");
    public static final String WRAPPER_CALLBACKS_FIELD = TargetClassTable.baselineValue(TABLE, "wrapperCallbacksField");
    public static final String WRAPPER_IMAGE_FIELD = TargetClassTable.baselineValue(TABLE, "wrapperImageField");
    public static final String IS_INTERESTING_RESOURCE_TYPE_CLASS_SUFFIX =
            TargetClassTable.baselineValue(TABLE, "isInterestingResourceTypeClassSuffix");
    public static final String INSPECTOR_CLASS_FIELD = TargetClassTable.baselineValue(TABLE, "inspectorClassField");
    public static final String INSPECTOR_LIST_FIELD = TargetClassTable.baselineValue(TABLE, "inspectorListField");
    public static final String INSPECTOR_MAP_FIELD = TargetClassTable.baselineValue(TABLE, "inspectorMapField");
    public static final String INSPECTOR_SET_VALUES = TargetClassTable.baselineValue(TABLE, "inspectorSetValues");
    public static final String GRAPHICS_CTX_GET_GL3 = TargetClassTable.baselineValue(TABLE, "graphicsCtxGetGl3");
    public static final String REPAINT_CANVAS_PARTS_FLAG =
            TargetClassTable.baselineValue(TABLE, "repaintCanvasPartsFlag");
    public static final String COVERS_CANVAS_MEMBER_FRAGMENT =
            TargetClassTable.baselineValue(TABLE, "coversCanvasMemberFragment");
    public static final String WEIGHT_ENTRY_METHOD_A = TargetClassTable.baselineValue(TABLE, "weightEntryMethodA");
    public static final String WEIGHT_ENTRY_METHOD_B = TargetClassTable.baselineValue(TABLE, "weightEntryMethodB");
    public static final String RESOLVE_HOST_CLASS = TargetClassTable.baselineValue(TABLE, "resolveHostClass");
    public static final String EDITABLE_REF_INDEX_METHOD_B =
            TargetClassTable.baselineValue(TABLE, "editableRefIndexMethodB");
    public static final String RESOLVE_CLASS_SUFFIX = TargetClassTable.baselineValue(TABLE, "resolveClassSuffix");
    public static final String MESH_POINT_METHOD_A = TargetClassTable.baselineValue(TABLE, "meshPointMethodA");
    public static final String TRI_CLASS = TargetClassTable.baselineValue(TABLE, "triClass");
    public static final String GL_MESH_CLASS = TargetClassTable.baselineValue(TABLE, "glMeshClass");
    public static final String FLOAT_BUF_CLASS = TargetClassTable.baselineValue(TABLE, "floatBufClass");
    public static final String INT_BUF_CLASS = TargetClassTable.baselineValue(TABLE, "intBufClass");
    public static final String SHADER_METHOD_A = TargetClassTable.baselineValue(TABLE, "shaderMethodA");
    public static final String GRAPHICS_ENV_GET_GL3_DESC_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "graphicsEnvGetGl3DescMethodA");
    public static final String COLOR_COLOR_TYPE_CODE_DESC_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "colorColorTypeCodeDescMethodA");
    public static final String IS_START_METHOD_A = TargetClassTable.baselineValue(TABLE, "isStartMethodA");
    public static final String IS_START_METHOD_B = TargetClassTable.baselineValue(TABLE, "isStartMethodB");
    public static final String TARGET_METHOD_A = TargetClassTable.baselineValue(TABLE, "targetMethodA");
    public static final String IS_SAFE_CONTROLLER_DEFER_METHOD_AE =
            TargetClassTable.baselineValue(TABLE, "isSafeControllerDeferMethodAe");
    public static final String IS_SAFE_CONTROLLER_DEFER_METHOD_C =
            TargetClassTable.baselineValue(TABLE, "isSafeControllerDeferMethodC");
    public static final String DEVELOP_H = TargetClassTable.baselineValue(TABLE, "developH");
    public static final String DEVELOP_K = TargetClassTable.baselineValue(TABLE, "developK");
    public static final String APPEARANCE_D = TargetClassTable.baselineValue(TABLE, "appearanceD");
    public static final String FORM_ANIMATION_GATE = TargetClassTable.baselineValue(TABLE, "formAnimationGate");
    public static final String UC_A = TargetClassTable.baselineValue(TABLE, "ucA");
    public static final String UC_B = TargetClassTable.baselineValue(TABLE, "ucB");
    public static final String UC_C = TargetClassTable.baselineValue(TABLE, "ucC");
    public static final String UC_D = TargetClassTable.baselineValue(TABLE, "ucD");
    public static final String UC_E = TargetClassTable.baselineValue(TABLE, "ucE");
    public static final String UC_F = TargetClassTable.baselineValue(TABLE, "ucF");
    public static final String UC_G = TargetClassTable.baselineValue(TABLE, "ucG");
    public static final String UC_H = TargetClassTable.baselineValue(TABLE, "ucH");
    public static final String UC_SELECTION = TargetClassTable.baselineValue(TABLE, "ucSelection");
    public static final String UC_ALIAS_STACK = TargetClassTable.baselineValue(TABLE, "ucAliasStack");
    public static final String UC_RENDER_HASH = TargetClassTable.baselineValue(TABLE, "ucRenderHash");
    public static final String UC_RENDER_CODES = TargetClassTable.baselineValue(TABLE, "ucRenderCodes");
    public static final String UPDATER_A = TargetClassTable.baselineValue(TABLE, "updaterA");
    public static final String UPDATER_B = TargetClassTable.baselineValue(TABLE, "updaterB");
    public static final String MV_MEMBER_FRAGMENT = TargetClassTable.baselineValue(TABLE, "mvMemberFragment");
    public static final String DEVELOP_SETTING_METHOD_H =
            TargetClassTable.baselineValue(TABLE, "developSettingMethodH");
    public static final String DEVELOP_SETTING_METHOD_K =
            TargetClassTable.baselineValue(TABLE, "developSettingMethodK");
    public static final String APPEARANCE_SETTING_METHOD_D =
            TargetClassTable.baselineValue(TABLE, "appearanceSettingMethodD");
    public static final String FT_METHOD_A = TargetClassTable.baselineValue(TABLE, "ftMethodA");
    public static final String UPDATE_CONTEXT_METHOD_A = TargetClassTable.baselineValue(TABLE, "updateContextMethodA");
    public static final String UPDATE_CONTEXT_METHOD_B = TargetClassTable.baselineValue(TABLE, "updateContextMethodB");
    public static final String UPDATE_CONTEXT_METHOD_C = TargetClassTable.baselineValue(TABLE, "updateContextMethodC");
    public static final String UPDATE_CONTEXT_METHOD_D = TargetClassTable.baselineValue(TABLE, "updateContextMethodD");
    public static final String UPDATE_CONTEXT_METHOD_E = TargetClassTable.baselineValue(TABLE, "updateContextMethodE");
    public static final String UPDATE_CONTEXT_METHOD_F = TargetClassTable.baselineValue(TABLE, "updateContextMethodF");
    public static final String UPDATE_CONTEXT_METHOD_G = TargetClassTable.baselineValue(TABLE, "updateContextMethodG");
    public static final String UPDATE_CONTEXT_METHOD_H = TargetClassTable.baselineValue(TABLE, "updateContextMethodH");
    public static final String UPDATE_CONTEXT_METHOD_I = TargetClassTable.baselineValue(TABLE, "updateContextMethodI");
    public static final String UPDATE_CONTEXT_METHOD_L = TargetClassTable.baselineValue(TABLE, "updateContextMethodL");
    public static final String UPDATE_CONTEXT_METHOD_M = TargetClassTable.baselineValue(TABLE, "updateContextMethodM");
    public static final String UPDATE_CONTEXT_METHOD_N = TargetClassTable.baselineValue(TABLE, "updateContextMethodN");
    public static final String OWNER_METHOD_A = TargetClassTable.baselineValue(TABLE, "ownerMethodA");
    public static final String OWNER_METHOD_B = TargetClassTable.baselineValue(TABLE, "ownerMethodB");
    public static final String GET_SKIP_INTERPOLATION = TargetClassTable.baselineValue(TABLE, "getSkipInterpolation");
    public static final String SET_SKIP_INTERPOLATION = TargetClassTable.baselineValue(TABLE, "setSkipInterpolation");
    public static final String UPDATER_INSTANCE = TargetClassTable.baselineValue(TABLE, "updaterInstance");
    public static final String UP_METHOD_B = TargetClassTable.baselineValue(TABLE, "upMethodB");
    public static final String UP_METHOD_B2 = TargetClassTable.baselineValue(TABLE, "upMethodB2");
    public static final String ACD_HOST_DESCRIPTOR = TargetClassTable.baselineValue(TABLE, "acdHostDescriptor");
    public static final String MF_HOST_DESCRIPTOR = TargetClassTable.baselineValue(TABLE, "mfHostDescriptor");
    public static final String UP_METHOD_A = TargetClassTable.baselineValue(TABLE, "upMethodA");
    public static final String UP_METHOD_A2 = TargetClassTable.baselineValue(TABLE, "upMethodA2");
    public static final String UP_METHOD_A3 = TargetClassTable.baselineValue(TABLE, "upMethodA3");
    public static final String CLASS_VISITOR_HOST_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "classVisitorHostDescriptor");
    public static final String CLASS_VISITOR_HOST_DESCRIPTOR2 =
            TargetClassTable.baselineValue(TABLE, "classVisitorHostDescriptor2");
    public static final String DEFORMER_BINARY_HOST_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "deformerBinaryHostDescriptor");
    public static final String MESH_FORM_BINARY_HOST_DESCRIPTOR =
            TargetClassTable.baselineValue(TABLE, "meshFormBinaryHostDescriptor");
    public static final String PARAMETER_ROW_REPAINT_MEMBER_FRAGMENT =
            TargetClassTable.baselineValue(TABLE, "parameterRowRepaintMemberFragment");
    public static final String PARAMETER_ROW_REPAINT_MEMBER_FRAGMENT2 =
            TargetClassTable.baselineValue(TABLE, "parameterRowRepaintMemberFragment2");
    public static final String EDGE_FILTER_FIELD_B = TargetClassTable.baselineValue(TABLE, "edgeFilterFieldB");
    public static final String EDGE_FILTER_FIELD_C = TargetClassTable.baselineValue(TABLE, "edgeFilterFieldC");
    public static final String EDGE_FILTER_FIELD_D = TargetClassTable.baselineValue(TABLE, "edgeFilterFieldD");
    public static final String STEP003_BLUR_FIELD_C = TargetClassTable.baselineValue(TABLE, "step003BlurFieldC");
    public static final String STEP003_BLUR_FIELD_D = TargetClassTable.baselineValue(TABLE, "step003BlurFieldD");
    public static final String HOST_EDGE_CLEAN = TargetClassTable.baselineValue(TABLE, "hostEdgeClean");
    public static final String LEAF_ENUM_VALUE = TargetClassTable.baselineValue(TABLE, "leafEnumValue");
    public static final String WRAPPER_DATA_READER = TargetClassTable.baselineValue(TABLE, "wrapperDataReader");
    public static final String READER_FLAG_C = TargetClassTable.baselineValue(TABLE, "readerFlagC");
    public static final String STREAM_BYTES = TargetClassTable.baselineValue(TABLE, "streamBytes");
    public static final String STREAM_POS = TargetClassTable.baselineValue(TABLE, "streamPos");
    public static final String LAYER_INFO_LIST = TargetClassTable.baselineValue(TABLE, "layerInfoList");
    public static final String READER_PSD_DOC = TargetClassTable.baselineValue(TABLE, "readerPsdDoc");
    public static final String READER_FLAG_D = TargetClassTable.baselineValue(TABLE, "readerFlagD");
    public static final String READER_SET_FLAG_C = TargetClassTable.baselineValue(TABLE, "readerSetFlagC");
    public static final String READER_SET_FLAG_D = TargetClassTable.baselineValue(TABLE, "readerSetFlagD");
    public static final String CHANNEL_COMPANION_INSTANCE =
            TargetClassTable.baselineValue(TABLE, "channelCompanionInstance");
    public static final String DECODE_CHANNELS = TargetClassTable.baselineValue(TABLE, "decodeChannels");
    public static final String ASSEMBLE_LAYER = TargetClassTable.baselineValue(TABLE, "assembleLayer");
    public static final String LAYER_WIDTH = TargetClassTable.baselineValue(TABLE, "layerWidth");
    public static final String LAYER_HEIGHT = TargetClassTable.baselineValue(TABLE, "layerHeight");
    public static final String LAYER_CHANNEL_COUNT = TargetClassTable.baselineValue(TABLE, "layerChannelCount");
    public static final String LAYER_TYPE = TargetClassTable.baselineValue(TABLE, "layerType");
    public static final String META_CLASS = TargetClassTable.baselineValue(TABLE, "metaClass");
    public static final String LAYER_META_GETTER = TargetClassTable.baselineValue(TABLE, "layerMetaGetter");
    public static final String META_CHANNEL_LIST = TargetClassTable.baselineValue(TABLE, "metaChannelList");
    public static final String MASK_CLASS = TargetClassTable.baselineValue(TABLE, "maskClass");
    public static final String META_MASK_INFO = TargetClassTable.baselineValue(TABLE, "metaMaskInfo");
    public static final String LD_RECT_CLASS = TargetClassTable.baselineValue(TABLE, "ldRectClass");
    public static final String MASK_RECT = TargetClassTable.baselineValue(TABLE, "maskRect");
    public static final String CH_META_CLASS = TargetClassTable.baselineValue(TABLE, "chMetaClass");
    public static final String CHANNEL_IS_MASK = TargetClassTable.baselineValue(TABLE, "channelIsMask");
    public static final String CHANNEL_DATA_LENGTH = TargetClassTable.baselineValue(TABLE, "channelDataLength");
    public static final String LAYER_LD_IMAGE_FIELD = TargetClassTable.baselineValue(TABLE, "layerLdImageField");
    public static final String COMPANION2 = TargetClassTable.baselineValue(TABLE, "companion2");
    public static final String COLOR_TYPE_A = TargetClassTable.baselineValue(TABLE, "colorTypeA");
    public static final String PSD_LAYER_DECODE_METHOD_E =
            TargetClassTable.baselineValue(TABLE, "psdLayerDecodeMethodE");
    public static final String PSD_LAYER_DECODE_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "psdLayerDecodeMethodA");
    public static final String PSD_LAYER_DECODE_METHOD_H =
            TargetClassTable.baselineValue(TABLE, "psdLayerDecodeMethodH");
    public static final String CLASS_VISITOR_HOST_CLASS =
            TargetClassTable.baselineValue(TABLE, "classVisitorHostClass");
    public static final String FLOAT_ARRAY_PARSE_MEMBER_A =
            TargetClassTable.baselineValue(TABLE, "floatArrayParseMemberA");
    public static final String FLOAT_ARRAY_PARSE_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "floatArrayParseMethodA");
    public static final String ON_METHOD_INSN_METHOD_A = TargetClassTable.baselineValue(TABLE, "onMethodInsnMethodA");
    public static final String SORTING_FIELD_C = TargetClassTable.baselineValue(TABLE, "sortingFieldC");
    public static final String SORTING_FIELD_E = TargetClassTable.baselineValue(TABLE, "sortingFieldE");
    public static final String PATCH_SHAPE_CLASS = TargetClassTable.baselineValue(TABLE, "patchShapeClass");
    public static final String FRESH_TRIANGULATION_EDGE_METHOD_C =
            TargetClassTable.baselineValue(TABLE, "freshTriangulationEdgeMethodC");
    public static final String FRESH_TRIANGULATION_EDGE_METHOD_C2 =
            TargetClassTable.baselineValue(TABLE, "freshTriangulationEdgeMethodC2");
    public static final String R_FIELD_A = TargetClassTable.baselineValue(TABLE, "rFieldA");
    public static final String POINT_ENDPOINT_FLAG_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "pointEndpointFlagMethodA");
    public static final String POINT_ENDPOINT_FLAG_METHOD_B =
            TargetClassTable.baselineValue(TABLE, "pointEndpointFlagMethodB");
    public static final String ENDPOINT_ENDPOINT_FLAG_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "endpointEndpointFlagMethodA");
    public static final String LAZY_TRIANGULATION_EDGE_METHOD_C =
            TargetClassTable.baselineValue(TABLE, "lazyTriangulationEdgeMethodC");
    public static final String INTERSECTIONS = TargetClassTable.baselineValue(TABLE, "intersections");
    public static final String GETTERS_MEMBER_A = TargetClassTable.baselineValue(TABLE, "gettersMemberA");
    public static final String GETTERS_MEMBER_B = TargetClassTable.baselineValue(TABLE, "gettersMemberB");
    public static final String GETTERS_MEMBER_B2 = TargetClassTable.baselineValue(TABLE, "gettersMemberB2");
    public static final String GETTERS_MEMBER_C = TargetClassTable.baselineValue(TABLE, "gettersMemberC");
    public static final String GETTERS_MEMBER_C2 = TargetClassTable.baselineValue(TABLE, "gettersMemberC2");
    public static final String GETTERS_MEMBER_A2 = TargetClassTable.baselineValue(TABLE, "gettersMemberA2");
    public static final String LAZY_TRIANGULATION_EDGE_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "lazyTriangulationEdgeMethodA");
    public static final String CAPTURE_MEMBER_A = TargetClassTable.baselineValue(TABLE, "captureMemberA");
    public static final String CAPTURE_MEMBER_B = TargetClassTable.baselineValue(TABLE, "captureMemberB");
    public static final String CAPTURE_MEMBER_A2 = TargetClassTable.baselineValue(TABLE, "captureMemberA2");
    public static final String CAPTURE_MEMBER_B2 = TargetClassTable.baselineValue(TABLE, "captureMemberB2");
    public static final String CAPTURE_MEMBER_C = TargetClassTable.baselineValue(TABLE, "captureMemberC");
    public static final String GEOMETRY_FIELD_A = TargetClassTable.baselineValue(TABLE, "geometryFieldA");
    public static final String GEOMETRY_METHOD_A = TargetClassTable.baselineValue(TABLE, "geometryMethodA");
    public static final String GEOMETRY_METHOD_A2 = TargetClassTable.baselineValue(TABLE, "geometryMethodA2");
    public static final String ANGLE = TargetClassTable.baselineValue(TABLE, "angle");
    public static final String THRESHOLD = TargetClassTable.baselineValue(TABLE, "threshold");
    public static final String EPSILON = TargetClassTable.baselineValue(TABLE, "epsilon");
    public static final String MATH_SINGLETON = TargetClassTable.baselineValue(TABLE, "mathSingleton");
    public static final String HOST_METHOD_D = TargetClassTable.baselineValue(TABLE, "hostMethodD");
    public static final String HOST_METHOD_C = TargetClassTable.baselineValue(TABLE, "hostMethodC");
    public static final String LIST_METHOD_B = TargetClassTable.baselineValue(TABLE, "listMethodB");
    public static final String COLLECTION_METHOD_A = TargetClassTable.baselineValue(TABLE, "collectionMethodA");
    public static final String COLLECTION_METHOD_A2 = TargetClassTable.baselineValue(TABLE, "collectionMethodA2");
    public static final String HOST_METHOD_A = TargetClassTable.baselineValue(TABLE, "hostMethodA");
    public static final String TRIANGLE_LIST_EDGE_BUILDER_METHOD_B =
            TargetClassTable.baselineValue(TABLE, "triangleListEdgeBuilderMethodB");
    public static final String TRIANGLE_LIST_EDGE_BUILDER_METHOD_B2 =
            TargetClassTable.baselineValue(TABLE, "triangleListEdgeBuilderMethodB2");
    public static final String TRIANGLE_LIST_EDGE_BUILDER_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "triangleListEdgeBuilderMethodA");
    public static final String TRIANGLE_LIST_EDGE_BUILDER_METHOD_A2 =
            TargetClassTable.baselineValue(TABLE, "triangleListEdgeBuilderMethodA2");
    public static final String TRIANGLE_LIST_EDGE_BUILDER_METHOD_B3 =
            TargetClassTable.baselineValue(TABLE, "triangleListEdgeBuilderMethodB3");
    public static final String TRIANGULATION_ANGLE_GUARD_METHOD_D =
            TargetClassTable.baselineValue(TABLE, "triangulationAngleGuardMethodD");
    public static final String TRIANGULATION_ANGLE_GUARD_METHOD_D2 =
            TargetClassTable.baselineValue(TABLE, "triangulationAngleGuardMethodD2");
    public static final String OWNER_MEMBER_A = TargetClassTable.baselineValue(TABLE, "ownerMemberA");
    public static final String ANGLE_MEMBER_A = TargetClassTable.baselineValue(TABLE, "angleMemberA");
    public static final String A_L_METHOD_A = TargetClassTable.baselineValue(TABLE, "aLMethodA");
    public static final String A_L_METHOD_B = TargetClassTable.baselineValue(TABLE, "aLMethodB");
    public static final String A_L_METHOD_C = TargetClassTable.baselineValue(TABLE, "aLMethodC");
    public static final String TRIANGULATION_EDGE_INDEX_METHOD_C =
            TargetClassTable.baselineValue(TABLE, "triangulationEdgeIndexMethodC");
    public static final String A_J_METHOD_A = TargetClassTable.baselineValue(TABLE, "aJMethodA");
    public static final String OWNER_MEMBER_A2 = TargetClassTable.baselineValue(TABLE, "ownerMemberA2");
    public static final String OWNER_MEMBER_B = TargetClassTable.baselineValue(TABLE, "ownerMemberB");
    public static final String OWNER_MEMBER_C = TargetClassTable.baselineValue(TABLE, "ownerMemberC");
    public static final String OWNER_MEMBER_C2 = TargetClassTable.baselineValue(TABLE, "ownerMemberC2");
    public static final String OWNER_MEMBER_A3 = TargetClassTable.baselineValue(TABLE, "ownerMemberA3");
    public static final String CLASS_VISITOR_MEMBER_A = TargetClassTable.baselineValue(TABLE, "classVisitorMemberA");
    public static final String CLASS_VISITOR_MEMBER_B = TargetClassTable.baselineValue(TABLE, "classVisitorMemberB");
    public static final String CLASS_VISITOR_MEMBER_C = TargetClassTable.baselineValue(TABLE, "classVisitorMemberC");
    public static final String EDGE_POINT_DESC_METHOD_A = TargetClassTable.baselineValue(TABLE, "edgePointDescMethodA");
    public static final String EDGE_POINT_DESC_METHOD_B = TargetClassTable.baselineValue(TABLE, "edgePointDescMethodB");
    public static final String TRIANGULATION_MEMBERSHIP_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "triangulationMembershipMethodA");
    public static final String TRIANGULATION_MEMBERSHIP_METHOD_C =
            TargetClassTable.baselineValue(TABLE, "triangulationMembershipMethodC");
    public static final String TRIANGULATION_MEMBERSHIP_METHOD_A2 =
            TargetClassTable.baselineValue(TABLE, "triangulationMembershipMethodA2");
    public static final String P_CLASS_SUFFIX = TargetClassTable.baselineValue(TABLE, "pClassSuffix");
    public static final String P_FIELD_A = TargetClassTable.baselineValue(TABLE, "pFieldA");
    public static final String P_MEMBER_FRAGMENT = TargetClassTable.baselineValue(TABLE, "pMemberFragment");
    public static final String P_BOOL_CLASS_SUFFIX = TargetClassTable.baselineValue(TABLE, "pBoolClassSuffix");
    public static final String P_BOOL_METHOD_B = TargetClassTable.baselineValue(TABLE, "pBoolMethodB");
    public static final String LIST_ARG_METHOD_A = TargetClassTable.baselineValue(TABLE, "listArgMethodA");
    public static final String RESOLVE_MEMBER_A = TargetClassTable.baselineValue(TABLE, "resolveMemberA");
    public static final String RESOLVE_MEMBER_B = TargetClassTable.baselineValue(TABLE, "resolveMemberB");
    public static final String RESOLVE_MEMBER_C = TargetClassTable.baselineValue(TABLE, "resolveMemberC");
    public static final String RESOLVE_MEMBER_A2 = TargetClassTable.baselineValue(TABLE, "resolveMemberA2");
    public static final String RESOLVE_MEMBER_B2 = TargetClassTable.baselineValue(TABLE, "resolveMemberB2");
    public static final String BRIDGE_LINKED_HASH_SET_DESC_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "bridgeLinkedHashSetDescMethodA");
    public static final String BRIDGE_LINKED_HASH_SET_DESC_METHOD_A2 =
            TargetClassTable.baselineValue(TABLE, "bridgeLinkedHashSetDescMethodA2");
    public static final String BRIDGE_LINKED_HASH_SET_DESC_METHOD_B =
            TargetClassTable.baselineValue(TABLE, "bridgeLinkedHashSetDescMethodB");
    public static final String BRIDGE_LINKED_HASH_SET_DESC_METHOD_C =
            TargetClassTable.baselineValue(TABLE, "bridgeLinkedHashSetDescMethodC");
    public static final String BRIDGE_LINKED_HASH_SET_DESC_METHOD_B2 =
            TargetClassTable.baselineValue(TABLE, "bridgeLinkedHashSetDescMethodB2");
    public static final String BRIDGE_LINKED_HASH_SET_DESC_METHOD_C2 =
            TargetClassTable.baselineValue(TABLE, "bridgeLinkedHashSetDescMethodC2");
    public static final String TRI_METHOD_A = TargetClassTable.baselineValue(TABLE, "triMethodA");
    public static final String TRI_METHOD_B = TargetClassTable.baselineValue(TABLE, "triMethodB");
    public static final String ASM9_METHOD_C = TargetClassTable.baselineValue(TABLE, "asm9MethodC");
    public static final String EDGE_ARRAY_LIST_DESC_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "edgeArrayListDescMethodA");
    public static final String EDGE_ARRAY_LIST_DESC_METHOD_A2 =
            TargetClassTable.baselineValue(TABLE, "edgeArrayListDescMethodA2");
    public static final String EDGE_ARRAY_LIST_DESC_METHOD_B =
            TargetClassTable.baselineValue(TABLE, "edgeArrayListDescMethodB");
    public static final String BRIDGE_ARRAY_LIST_DESC_METHOD_B =
            TargetClassTable.baselineValue(TABLE, "bridgeArrayListDescMethodB");
    public static final String EDGE_ARRAY_LIST_DESC_METHOD_A3 =
            TargetClassTable.baselineValue(TABLE, "edgeArrayListDescMethodA3");
    public static final String EDGE_ARRAY_LIST_DESC_METHOD_A4 =
            TargetClassTable.baselineValue(TABLE, "edgeArrayListDescMethodA4");
    public static final String EDGE_ARRAY_LIST_DESC_METHOD_B2 =
            TargetClassTable.baselineValue(TABLE, "edgeArrayListDescMethodB2");
    public static final String EDGE_METHOD_A = TargetClassTable.baselineValue(TABLE, "edgeMethodA");
    public static final String OWNER_MEMBER_A4 = TargetClassTable.baselineValue(TABLE, "ownerMemberA4");
    public static final String SOLVER_A_RECENT_METHOD_A = TargetClassTable.baselineValue(TABLE, "solverARecentMethodA");
    public static final String TRIANGULATION_SPATIAL_INDEX_METHOD_C =
            TargetClassTable.baselineValue(TABLE, "triangulationSpatialIndexMethodC");
    public static final String TRIANGULATION_SPATIAL_INDEX_METHOD_D =
            TargetClassTable.baselineValue(TABLE, "triangulationSpatialIndexMethodD");
    public static final String SOLVER_A_RECENT_METHOD_A2 =
            TargetClassTable.baselineValue(TABLE, "solverARecentMethodA2");
    public static final String TRIANGULATION_SPATIAL_INDEX_METHOD_C2 =
            TargetClassTable.baselineValue(TABLE, "triangulationSpatialIndexMethodC2");
    public static final String TRIANGULATION_SPATIAL_INDEX_METHOD_D2 =
            TargetClassTable.baselineValue(TABLE, "triangulationSpatialIndexMethodD2");
    public static final String TRIANGLE_CONTAIN_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "triangleContainMethodA");
    public static final String BASE_SOLVER_METHOD_B = TargetClassTable.baselineValue(TABLE, "baseSolverMethodB");
    public static final String TRIANGULATION_SPATIAL_INDEX_METHOD_D3 =
            TargetClassTable.baselineValue(TABLE, "triangulationSpatialIndexMethodD3");
    public static final String TARGET_BASE_SOLVER_INTERNAL_NAME_INPUT_DESC_FIELD_A =
            TargetClassTable.baselineValue(TABLE, "targetBaseSolverInternalNameInputDescFieldA");
    public static final String CONTOUR_INPUT_METHOD_A = TargetClassTable.baselineValue(TABLE, "contourInputMethodA");
    public static final String CONTOUR_INPUT_METHOD_C = TargetClassTable.baselineValue(TABLE, "contourInputMethodC");
    public static final String CONTOUR_INPUT_LIST_DESC_METHOD_D =
            TargetClassTable.baselineValue(TABLE, "contourInputListDescMethodD");
    public static final String TRIANGULATION_SPATIAL_INDEX_METHOD_D4 =
            TargetClassTable.baselineValue(TABLE, "triangulationSpatialIndexMethodD4");
    public static final String FRAME_METHOD_A = TargetClassTable.baselineValue(TABLE, "frameMethodA");
    public static final String LOG_CLASS = TargetClassTable.baselineValue(TABLE, "logClass");
    public static final String LOG_FIELD_A2 = TargetClassTable.baselineValue(TABLE, "logFieldA2");
    public static final String LOOKUP_MEMBER_B = TargetClassTable.baselineValue(TABLE, "lookupMemberB");
    public static final String FRAME_HOST_DESCRIPTOR = TargetClassTable.baselineValue(TABLE, "frameHostDescriptor");
    public static final String ERROR_MEMBER_A = TargetClassTable.baselineValue(TABLE, "errorMemberA");
    public static final String SINGLETON = TargetClassTable.baselineValue(TABLE, "singleton");
    public static final String DEBUG_FLAG_GETTER = TargetClassTable.baselineValue(TABLE, "debugFlagGetter");
    public static final String HANDLE = TargetClassTable.baselineValue(TABLE, "handle");
    public static final String LINE_RENDERER_SET_SORTING_LAYER =
            TargetClassTable.baselineValue(TABLE, "lineRendererSetSortingLayer");
    public static final String WARP_POINT_REF_INDEX = TargetClassTable.baselineValue(TABLE, "warpPointRefIndex");
    public static final String COMPANION_WHITE_HANDLE = TargetClassTable.baselineValue(TABLE, "companionWhiteHandle");
    public static final String FLOAT_BUFFER_MEMBER_L = TargetClassTable.baselineValue(TABLE, "floatBufferMemberL");
    public static final String INT_BUFFER_MEMBER_L = TargetClassTable.baselineValue(TABLE, "intBufferMemberL");
    public static final String FLOAT_BUFFER_GENERATE_OVERLAY_BYTECODE_MEMBER_L =
            TargetClassTable.baselineValue(TABLE, "floatBufferGenerateOverlayBytecodeMemberL");
    public static final String INT_BUFFER_GENERATE_OVERLAY_BYTECODE_MEMBER_L =
            TargetClassTable.baselineValue(TABLE, "intBufferGenerateOverlayBytecodeMemberL");
    public static final String CANVAS_COORD_TYPE = TargetClassTable.baselineValue(TABLE, "canvasCoordType");
    public static final String ROT_MODE_AUTO = TargetClassTable.baselineValue(TABLE, "rotModeAuto");
    public static final String ROT_MODE_BONE = TargetClassTable.baselineValue(TABLE, "rotModeBone");
    public static final String UPDATER_UPDATE_AFFECTERS_SUBSET =
            TargetClassTable.baselineValue(TABLE, "updaterUpdateAffectersSubset");
    public static final String UPDATER_OPTIMIZE_UPDATE_PARAM =
            TargetClassTable.baselineValue(TABLE, "updaterOptimizeUpdateParam");
    public static final String UPD_CTX_GET_SUB_DIVISION = TargetClassTable.baselineValue(TABLE, "updCtxGetSubDivision");
    public static final String UPD_CTX_GET_SUB_PARAM = TargetClassTable.baselineValue(TABLE, "updCtxGetSubParam");
    public static final String UPD_CTX_GET_BOOL_A = TargetClassTable.baselineValue(TABLE, "updCtxGetBoolA");
    public static final String UPD_CTX_GET_BOOL_F = TargetClassTable.baselineValue(TABLE, "updCtxGetBoolF");
    public static final String UPD_CTX_GET_GLUE_INTENSITY =
            TargetClassTable.baselineValue(TABLE, "updCtxGetGlueIntensity");
    public static final String UPD_CTX_GET_SELECTION = TargetClassTable.baselineValue(TABLE, "updCtxGetSelection");
    public static final String UTIL_B_GET_MOUSE_POS = TargetClassTable.baselineValue(TABLE, "utilBGetMousePos");
    public static final String WARP_O_IS_CTRL_CHILD_MODE =
            TargetClassTable.baselineValue(TABLE, "warpOIsCtrlChildMode");
    public static final String FORM_ANIM_IS_ACTIVE = TargetClassTable.baselineValue(TABLE, "formAnimIsActive");
    public static final String MORPH_TARGET_USE_EXTENDED =
            TargetClassTable.baselineValue(TABLE, "morphTargetUseExtended");
    public static final String MORPH_TARGET_RESOLVE_BASE_FORM =
            TargetClassTable.baselineValue(TABLE, "morphTargetResolveBaseForm");
    public static final String ACTION_PACK_GET_EDIT_MODE =
            TargetClassTable.baselineValue(TABLE, "actionPackGetEditMode");
    public static final String ACTION_PACK_GET_SELECTED =
            TargetClassTable.baselineValue(TABLE, "actionPackGetSelected");
    public static final String ACTION_PACK_Q_IS_ABSTRACT =
            TargetClassTable.baselineValue(TABLE, "actionPackQIsAbstract");
    public static final String ACTION_PACK_GET_Q = TargetClassTable.baselineValue(TABLE, "actionPackGetQ");
    public static final String ACTION_PACK_GET_U = TargetClassTable.baselineValue(TABLE, "actionPackGetU");
    public static final String ACTION_PACK_GET_G = TargetClassTable.baselineValue(TABLE, "actionPackGetG");
    public static final String ACTION_PACK_GET_W = TargetClassTable.baselineValue(TABLE, "actionPackGetW");
    public static final String ACTION_PACK_GET_X_SET = TargetClassTable.baselineValue(TABLE, "actionPackGetXSet");
    public static final String ACTION_PACK_GET_K = TargetClassTable.baselineValue(TABLE, "actionPackGetK");
    public static final String ACTION_PACK_GET_AM = TargetClassTable.baselineValue(TABLE, "actionPackGetAm");
    public static final String ACTION_PACK_GET_L = TargetClassTable.baselineValue(TABLE, "actionPackGetL");
    public static final String ACTION_PACK_GET_M = TargetClassTable.baselineValue(TABLE, "actionPackGetM");
    public static final String ACTION_PACK_GET_P = TargetClassTable.baselineValue(TABLE, "actionPackGetP");
    public static final String ACTION_PACK_LAZY_E_FIELD = TargetClassTable.baselineValue(TABLE, "actionPackLazyEField");
    public static final String ACTION_PACK_LAZY_G_FIELD = TargetClassTable.baselineValue(TABLE, "actionPackLazyGField");
    public static final String ACTION_PACK_LAZY_Q_FIELD = TargetClassTable.baselineValue(TABLE, "actionPackLazyQField");
    public static final String ACTION_PACK_LAZY_A_FIELD = TargetClassTable.baselineValue(TABLE, "actionPackLazyAField");
    public static final String OVERLAY_VIEW_GET_MODELING_VIEW =
            TargetClassTable.baselineValue(TABLE, "overlayViewGetModelingView");
    public static final String OVERLAY_VIEW_GET_COMPLETE_PACK =
            TargetClassTable.baselineValue(TABLE, "overlayViewGetCompletePack");
    public static final String OVERLAY_VIEW_GET_MODEL = TargetClassTable.baselineValue(TABLE, "overlayViewGetModel");
    public static final String ACTION_PACK_GET_DEFORMERS =
            TargetClassTable.baselineValue(TABLE, "actionPackGetDeformers");
    public static final String UPD_METHOD_A = TargetClassTable.baselineValue(TABLE, "updMethodA");
    public static final String APPLY = TargetClassTable.baselineValue(TABLE, "apply");
    public static final String INNER = TargetClassTable.baselineValue(TABLE, "inner");
    public static final String INNER_METHOD_A = TargetClassTable.baselineValue(TABLE, "innerMethodA");
    public static final String DEV_GET_C = TargetClassTable.baselineValue(TABLE, "devGetC");
    public static final String APP_GET_A = TargetClassTable.baselineValue(TABLE, "appGetA");
    public static final String APP_GET_D = TargetClassTable.baselineValue(TABLE, "appGetD");
    public static final String EXT_C_GET_ANCHOR = TargetClassTable.baselineValue(TABLE, "extCGetAnchor");
    public static final String EXT_C_GET_CN = TargetClassTable.baselineValue(TABLE, "extCGetCn");
    public static final String EXT_C_GET_CS = TargetClassTable.baselineValue(TABLE, "extCGetCs");
    public static final String EXT_C_GET_CW = TargetClassTable.baselineValue(TABLE, "extCGetCw");
    public static final String EXT_C_GET_CE = TargetClassTable.baselineValue(TABLE, "extCGetCe");
    public static final String EXT_D_GET_COL = TargetClassTable.baselineValue(TABLE, "extDGetCol");
    public static final String EXT_D_GET_ROW = TargetClassTable.baselineValue(TABLE, "extDGetRow");
    public static final String EXT_D_GET_NODES = TargetClassTable.baselineValue(TABLE, "extDGetNodes");
    public static final String EXT_I_GET_PARAMS = TargetClassTable.baselineValue(TABLE, "extIGetParams");
    public static final String EXT_K_GET_U = TargetClassTable.baselineValue(TABLE, "extKGetU");
    public static final String EXT_K_GET_V = TargetClassTable.baselineValue(TABLE, "extKGetV");
    public static final String EXT_K_SET_U = TargetClassTable.baselineValue(TABLE, "extKSetU");
    public static final String EXT_K_SET_V = TargetClassTable.baselineValue(TABLE, "extKSetV");
    public static final String WARP_DEFORM_EDIT_MEMBER_FRAGMENT =
            TargetClassTable.baselineValue(TABLE, "warpDeformEditMemberFragment");
    public static final String BORDER_FIELD_I = TargetClassTable.baselineValue(TABLE, "borderFieldI");
    public static final String BORDER_FIELD_G = TargetClassTable.baselineValue(TABLE, "borderFieldG");
    public static final String BORDER_FIELD_C = TargetClassTable.baselineValue(TABLE, "borderFieldC");
    public static final String BORDER_FIELD_D = TargetClassTable.baselineValue(TABLE, "borderFieldD");
    public static final String BORDER_FIELD_E = TargetClassTable.baselineValue(TABLE, "borderFieldE");
    public static final String BORDER_FIELD_F = TargetClassTable.baselineValue(TABLE, "borderFieldF");
    public static final String ITEM_FIELD_B = TargetClassTable.baselineValue(TABLE, "itemFieldB");
    public static final String ITEM_FIELD_C = TargetClassTable.baselineValue(TABLE, "itemFieldC");
    public static final String ITEM_FIELD_D = TargetClassTable.baselineValue(TABLE, "itemFieldD");
    public static final String ITEM_FIELD_E = TargetClassTable.baselineValue(TABLE, "itemFieldE");
    public static final String ITEM_FIELD_F = TargetClassTable.baselineValue(TABLE, "itemFieldF");
    public static final String ITEM_FIELD_G = TargetClassTable.baselineValue(TABLE, "itemFieldG");
    public static final String ITEM_FIELD_H = TargetClassTable.baselineValue(TABLE, "itemFieldH");
    public static final String ITEM_FIELD_I = TargetClassTable.baselineValue(TABLE, "itemFieldI");
    public static final String IS_THRESHOLD_END_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "isThresholdEndMethodA");
    public static final String MOC_TOP_SERIALIZER_METHOD_A =
            TargetClassTable.baselineValue(TABLE, "mocTopSerializerMethodA");
    public static final String TRIANGLE_INDEX_METHOD_A = TargetClassTable.baselineValue(TABLE, "triangleIndexMethodA");
    public static final String BASE_SOLVER_INPUT_FIELD_A =
            TargetClassTable.baselineValue(TABLE, "baseSolverInputFieldA");
    public static final String CONTOUR_INPUT_EDGE_SET_METHOD_B =
            TargetClassTable.baselineValue(TABLE, "contourInputEdgeSetMethodB");
    public static final String TARGET_LIST_EDGE_SET_METHOD_B =
            TargetClassTable.baselineValue(TABLE, "targetListEdgeSetMethodB");
    public static final String ACTION_REF_INDEX_METHOD_B =
            TargetClassTable.baselineValue(TABLE, "actionRefIndexMethodB");

    private OptimizationHostNames() {}
}
