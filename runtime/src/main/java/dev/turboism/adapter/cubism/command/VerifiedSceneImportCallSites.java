package dev.turboism.adapter.cubism.command;

import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;

import dev.turboism.mapping.verification.VerifiedCallSiteBundle;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/** Prebound host call sites, field handles, constructors, and class checks for scene import. */
final class VerifiedSceneImportCallSites implements AutoCloseable {

    private final VerifiedCallSiteBundle bundle;
    final VerifiedFieldHandle serializeInstance;
    final VerifiedMethodCallSite serializeGetXmlFromFile;
    final VerifiedMethodCallSite serializeReadXml;
    final VerifiedClassCheck animationClass;
    final VerifiedMethodCallSite animationScenes;
    final VerifiedFieldHandle importSceneInstance;
    final VerifiedMethodCallSite importSceneRebindResources;
    final VerifiedFieldHandle copyParamModeNewGuid;
    final VerifiedConstructorCallSite copyParamCreate;
    final VerifiedMethodCallSite copyParamDrive;
    final VerifiedMethodCallSite sceneSourceDeepCopy;
    final VerifiedMethodCallSite sceneSourceSceneName;
    final VerifiedMethodCallSite sceneSourceGuid;
    final VerifiedMethodCallSite sceneSourceTag;
    final VerifiedMethodCallSite sceneSourceSetTag;
    final VerifiedMethodCallSite guidValue;
    final VerifiedMethodCallSite animationContentAddScene;
    final VerifiedMethodCallSite animationContentSceneDocs;
    final VerifiedMethodCallSite animationContentDeleteScene;
    final VerifiedMethodCallSite animationContentCompletePack;
    final VerifiedMethodCallSite completePackUpdateManager;
    final VerifiedMethodCallSite updateManagerUpdateScene;
    final VerifiedMethodCallSite animationContentUpdateLastModified;
    final VerifiedMethodCallSite sceneDocEditMode;
    final VerifiedMethodCallSite sceneEditModeIsEditing;
    final VerifiedMethodCallSite sceneEditModeBeginEdit;
    final VerifiedMethodCallSite sceneEditModeEndEdit;
    final VerifiedMethodCallSite groupUndoAddEdit;
    final VerifiedFieldHandle undoFactoryInstance;
    final VerifiedMethodCallSite undoFactoryCreate;

    private VerifiedSceneImportCallSites(final VerifiedCallSiteBundle bundle) {
        this.bundle = bundle;
        this.serializeInstance = bundle.bindStaticField(SERIALIZE_INSTANCE);
        this.serializeGetXmlFromFile = bundle.bind(SERIALIZE_GET_XML_FROM_FILE);
        this.serializeReadXml = bundle.bind(SERIALIZE_READ_XML);
        this.animationClass = bundle.bindClass(ANIMATION_CLASS);
        this.animationScenes = bundle.bind(ANIMATION_SCENES);
        this.importSceneInstance = bundle.bindStaticField(IMPORT_SCENE_INSTANCE);
        this.importSceneRebindResources = bundle.bind(IMPORT_SCENE_REBIND_RESOURCES);
        this.copyParamModeNewGuid = bundle.bindStaticField(COPY_PARAM_MODE_NEW_GUID);
        this.copyParamCreate = bundle.bindConstructor(COPY_PARAM_CREATE);
        this.copyParamDrive = bundle.bind(COPY_PARAM_DRIVE);
        this.sceneSourceDeepCopy = bundle.bind(SCENE_SOURCE_DEEP_COPY);
        this.sceneSourceSceneName = bundle.bind(SCENE_SOURCE_SCENE_NAME);
        this.sceneSourceGuid = bundle.bind(SCENE_SOURCE_GUID);
        this.sceneSourceTag = bundle.bind(SCENE_SOURCE_TAG);
        this.sceneSourceSetTag = bundle.bind(SCENE_SOURCE_SET_TAG);
        this.guidValue = bundle.bind(FILE_GUID_VALUE);
        this.animationContentAddScene = bundle.bind(ANIMATION_CONTENT_ADD_SCENE);
        this.animationContentSceneDocs = bundle.bind(ANIMATION_CONTENT_SCENE_DOCS);
        this.animationContentDeleteScene = bundle.bind(ANIMATION_CONTENT_DELETE_SCENE);
        this.animationContentCompletePack = bundle.bind(ANIMATION_CONTENT_COMPLETE_PACK);
        this.completePackUpdateManager = bundle.bind(COMPLETE_PACK_UPDATE_MANAGER);
        this.updateManagerUpdateScene = bundle.bind(UPDATE_MANAGER_UPDATE_SCENE);
        this.animationContentUpdateLastModified = bundle.bind(ANIMATION_CONTENT_UPDATE_LAST_MODIFIED);
        this.sceneDocEditMode = bundle.bind(FILE_SCENE_DOC_EDIT_MODE);
        this.sceneEditModeIsEditing = bundle.bind(FILE_SCENE_EDIT_MODE_IS_EDITING);
        this.sceneEditModeBeginEdit = bundle.bind(FILE_SCENE_EDIT_MODE_BEGIN_EDIT);
        this.sceneEditModeEndEdit = bundle.bind(FILE_SCENE_EDIT_MODE_END_EDIT);
        this.groupUndoAddEdit = bundle.bind(FILE_GROUP_UNDO_ADD_EDIT);
        this.undoFactoryInstance = bundle.bindStaticField(FILE_UNDO_FACTORY_INSTANCE);
        this.undoFactoryCreate = bundle.bind(FILE_UNDO_FACTORY_CREATE);
    }

    static VerifiedSceneImportCallSites bind(final VerifiedMemberResolver resolver) {
        return VerifiedCallSiteBundle.build(resolver, VerifiedSceneImportCallSites::new);
    }

    @Override
    public void close() {
        bundle.close();
    }
}
