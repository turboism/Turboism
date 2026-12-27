package dev.turboism.adapter.cubism.editor.bridge;

/**
 * Shared {@code cubism.editor-model.*} selector aliases used across the native extension bridges
 * ({@link NativeAutoYureBridge}, {@link NativeRotate3DBridge}, and {@link NativeAutoFaceBridge}).
 */
final class NativeExtensionBridgeSelectors {

    static final String ALIAS_APP_INSTANCE = "cubism.editor-model.app-controller.instance";
    static final String ALIAS_CURRENT_DOCUMENT = "cubism.editor-model.app-controller.current-document";
    static final String ALIAS_MODELING_DOCUMENT_CLASS = "cubism.editor-model.modeling-document.class";
    static final String ALIAS_MODELING_EDIT_MODE = "cubism.editor-model.modeling-document.edit-mode";
    static final String ALIAS_MODELING_LAST_ACTIVE_VIEW = "cubism.editor-model.modeling-document.last-active-view";
    static final String ALIAS_VIEW_COMPLETE_PACK = "cubism.editor-model.view.complete-pack";

    static final String ALIAS_ALL_DEFORMERS = "cubism.editor-model.model.all-deformers";
    static final String ALIAS_DEFORMER_SOURCE = "cubism.editor-model.deformer.source";
    static final String ALIAS_WARP_SOURCE_CLASS = "cubism.editor-model.warp-source.class";
    static final String ALIAS_UPDATE_INSTANCES = "cubism.editor-model.model-source.update-instances";

    static final String ALIAS_PARAMETER_SET = "cubism.editor-model.model.parameter-set";
    static final String ALIAS_PARAMETERS = "cubism.editor-model.parameter-set.parameters";
    static final String ALIAS_PARAMETER_CLASS = "cubism.editor-model.parameter.class";
    static final String ALIAS_PARAMETER_SOURCE = "cubism.editor-model.parameter.source";
    static final String ALIAS_PARAMETER_ID = "cubism.editor-model.parameter.id";
    static final String ALIAS_PARAM_GUID = "cubism.editor-model.parameter-source.guid";
    static final String ALIAS_SOURCE_ID = "cubism.editor-model.parameter-controllable-source.id";
    static final String ALIAS_ID_VALUE = "cubism.editor-model.id.value";
    static final String ALIAS_GUID_VALUE = "cubism.editor-model.guid.value";

    static final String ALIAS_EXTENSIONS = "cubism.editor-model.parameter-controllable-source.extensions";
    static final String ALIAS_ADD_EXTENSION = "cubism.editor-model.parameter-controllable-source.add-extension";
    static final String ALIAS_REMOVE_EXTENSION = "cubism.editor-model.parameter-controllable-source.remove-extension";
    static final String ALIAS_HANDLER = "cubism.editor-model.parameter-controllable-source.handler";
    static final String ALIAS_KEYFORM_UNDO =
            "cubism.editor-model.parameter-controllable-handler.create-undo-for-keyform-edit";
    static final String ALIAS_UNDO_ADD_REMOVE_EXTENSION = "cubism.editor-model.undo-add-remove-extension.create";
    static final String ALIAS_UNDO_ADD = "cubism.editor-model.undo.add";
    static final String ALIAS_UNDO_ADD_LISTENER = "cubism.editor-model.undo.add-listener";
    static final String ALIAS_UNDO_LISTENER_CLASS = "cubism.editor-model.undo-listener.class";

    private NativeExtensionBridgeSelectors() {}
}
