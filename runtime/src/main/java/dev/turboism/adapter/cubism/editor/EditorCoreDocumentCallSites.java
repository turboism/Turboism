package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorDynamicCallSiteTable;
import dev.turboism.adapter.cubism.editor.host.EditorSharedModelCallSites;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Shared base call sites for document, update, and viewport editor host accessors,
 * lazily bound on demand via {@link EditorDynamicCallSiteTable}.
 */
abstract class EditorCoreDocumentCallSites implements AutoCloseable {

    final EditorDynamicCallSiteTable table;
    final EditorSharedModelCallSites shared;

    EditorCoreDocumentCallSites(final EditorDynamicCallSiteTable table) {
        this.table = table;
        this.shared = new EditorSharedModelCallSites(table);
    }

    VerifiedMethodCallSite animationFileContentAnimation() {
        return table.requireMethod("cubism.editor-model.animation-file-content.animation");
    }

    VerifiedMethodCallSite animationCurrentScene() {
        return table.requireMethod("cubism.editor-model.animation.current-scene");
    }

    VerifiedMethodCallSite animationName() {
        return table.requireMethod("cubism.editor-model.animation.name");
    }

    VerifiedMethodCallSite animationScenes() {
        return table.requireMethod("cubism.editor-model.animation.scenes");
    }

    VerifiedMethodCallSite appControllerArtPathEnableCheck() {
        return table.requireMethod("cubism.editor-model.app-controller.art-path-enable-check");
    }

    VerifiedMethodCallSite appControllerCompletePack() {
        return shared.appControllerCompletePack();
    }

    VerifiedMethodCallSite appControllerCurrentDocument() {
        return shared.appControllerCurrentDocument();
    }

    VerifiedMethodCallSite appControllerCurrentProject() {
        return table.requireMethod("cubism.editor-model.app-controller.current-project");
    }

    VerifiedMethodCallSite appControllerCurrentView() {
        return table.requireMethod("cubism.editor-model.app-controller.current-view");
    }

    VerifiedMethodCallSite appControllerEditLevel() {
        return table.requireMethod("cubism.editor-model.app-controller.edit-level");
    }

    VerifiedMethodCallSite appControllerInstance() {
        return shared.appControllerInstance();
    }

    VerifiedMethodCallSite appControllerMainFrame() {
        return shared.appControllerMainFrame();
    }

    VerifiedMethodCallSite appControllerSetEditLevel() {
        return table.requireMethod("cubism.editor-model.app-controller.set-edit-level");
    }

    VerifiedMethodCallSite appControllerUpdateManager() {
        return table.requireMethod("cubism.editor-model.app-controller.update-manager");
    }

    VerifiedMethodCallSite artMeshSourceClipGuidList() {
        return shared.artMeshSourceClipGuidList();
    }

    VerifiedMethodCallSite artMeshSourceColorComposition() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.color-composition");
    }

    VerifiedMethodCallSite artMeshSourceGuid() {
        return shared.artMeshSourceGuid();
    }

    VerifiedMethodCallSite artMeshSourceIndices() {
        return shared.artMeshSourceIndices();
    }

    VerifiedMethodCallSite artMeshSourcePositions() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.positions");
    }

    VerifiedMethodCallSite artMeshSourceTexture() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.texture");
    }

    VerifiedMethodCallSite artMeshSourceTextureInputExtension() {
        return shared.artMeshSourceTextureInputExtension();
    }

    VerifiedMethodCallSite artMeshSourceUserData() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.user-data");
    }

    VerifiedMethodCallSite artMeshSource() {
        return shared.artMeshSource();
    }

    VerifiedMethodCallSite autoYureConfigExtensionParamToConfigMap() {
        return table.requireMethod("cubism.editor-model.auto-yure-config-extension.param-to-config-map");
    }

    VerifiedMethodCallSite autoYureConfigRootDirectionBottom() {
        return table.requireMethod("cubism.editor-model.auto-yure-config-root-direction.bottom");
    }

    VerifiedMethodCallSite autoYureConfigRootDirectionLeft() {
        return table.requireMethod("cubism.editor-model.auto-yure-config-root-direction.left");
    }

    VerifiedMethodCallSite autoYureConfigRootDirectionRight() {
        return table.requireMethod("cubism.editor-model.auto-yure-config-root-direction.right");
    }

    VerifiedMethodCallSite autoYureConfigRootDirectionTop() {
        return table.requireMethod("cubism.editor-model.auto-yure-config-root-direction.top");
    }

    VerifiedMethodCallSite autoYureConfigFlip() {
        return table.requireMethod("cubism.editor-model.auto-yure-config.flip");
    }

    VerifiedMethodCallSite autoYureConfigLeft() {
        return table.requireMethod("cubism.editor-model.auto-yure-config.left");
    }

    VerifiedMethodCallSite autoYureConfigRight() {
        return table.requireMethod("cubism.editor-model.auto-yure-config.right");
    }

    VerifiedMethodCallSite autoYureConfigRootDirection() {
        return table.requireMethod("cubism.editor-model.auto-yure-config.root-direction");
    }

    VerifiedMethodCallSite autoYureConfigSyncLeftRight() {
        return table.requireMethod("cubism.editor-model.auto-yure-config.sync-left-right");
    }

    VerifiedMethodCallSite colorAlpha() {
        return shared.colorAlpha();
    }

    VerifiedMethodCallSite colorBlue() {
        return shared.colorBlue();
    }

    VerifiedMethodCallSite colorGreen() {
        return shared.colorGreen();
    }

    VerifiedMethodCallSite colorRed() {
        return shared.colorRed();
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return shared.completePackRepaintCanvas();
    }

    VerifiedMethodCallSite completePackUpdateDeformerPalette() {
        return shared.completePackUpdateDeformerPalette();
    }

    VerifiedMethodCallSite completePackUpdateInspector() {
        return shared.completePackUpdateInspector();
    }

    VerifiedMethodCallSite completePackUpdateParameter() {
        return shared.completePackUpdateParameter();
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return shared.completePackUpdatePartPalette();
    }

    VerifiedMethodCallSite drawableFormDrawOrder() {
        return shared.drawableFormDrawOrder();
    }

    VerifiedMethodCallSite drawableFormOpacity() {
        return shared.drawableFormOpacity();
    }

    VerifiedMethodCallSite editModeBegin() {
        return table.requireMethod("cubism.editor-model.edit-mode.begin");
    }

    VerifiedMethodCallSite editModeEnd() {
        return table.requireMethod("cubism.editor-model.edit-mode.end");
    }

    VerifiedMethodCallSite fileContentFile() {
        return table.requireMethod("cubism.editor-model.file-content.file");
    }

    VerifiedMethodCallSite guidValue() {
        return shared.guidValue();
    }

    VerifiedMethodCallSite modelSourceParameterSourceSet() {
        return shared.modelSourceParameterSourceSet();
    }

    VerifiedMethodCallSite parameterControllableSourceNameOrIdString() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.name-or-id-string");
    }

    VerifiedMethodCallSite parameterSourceSetGet() {
        return shared.parameterSourceSetGet();
    }

    VerifiedMethodCallSite parameterSourceId() {
        return shared.parameterSourceId();
    }

    VerifiedMethodCallSite idValue() {
        return shared.idValue();
    }

    VerifiedMethodCallSite imageCanvasHeight() {
        return table.requireMethod("cubism.editor-model.image-canvas.height");
    }

    VerifiedMethodCallSite imageCanvasWidth() {
        return table.requireMethod("cubism.editor-model.image-canvas.width");
    }

    VerifiedMethodCallSite imageResourceHeight() {
        return table.requireMethod("cubism.editor-model.image-resource.height");
    }

    VerifiedMethodCallSite imageResourceImage() {
        return shared.imageResourceImage();
    }

    VerifiedMethodCallSite imageResourceWidth() {
        return table.requireMethod("cubism.editor-model.image-resource.width");
    }

    VerifiedMethodCallSite keyformGridContainsParameter() {
        return shared.keyformGridContainsParameter();
    }

    VerifiedMethodCallSite labelColorColor() {
        return table.requireMethod("cubism.editor-model.label-color.color");
    }

    VerifiedMethodCallSite labelColorCustomizedColor() {
        return table.requireMethod("cubism.editor-model.label-color.customized-color");
    }

    VerifiedMethodCallSite labelColorLabelType() {
        return table.requireMethod("cubism.editor-model.label-color.label-type");
    }

    VerifiedMethodCallSite labelColorSetColor() {
        return table.requireMethod("cubism.editor-model.label-color.set-color");
    }

    VerifiedMethodCallSite labelColorSetLabelType() {
        return table.requireMethod("cubism.editor-model.label-color.set-label-type");
    }

    VerifiedMethodCallSite mainFrameParameterPalette() {
        return shared.mainFrameParameterPalette();
    }

    VerifiedMethodCallSite mainFrameViewContextChanged() {
        return table.requireMethod("cubism.editor-model.main-frame.view-context-changed");
    }

    VerifiedMethodCallSite modelImageGuidEmpty() {
        return table.requireStaticMethod("cubism.editor-model.model-image-guid.empty");
    }

    VerifiedMethodCallSite modelInfoEffectParameterGroups() {
        return table.requireMethod("cubism.editor-model.model-info.effect-parameter-groups");
    }

    VerifiedMethodCallSite modelInfoOrigin() {
        return table.requireMethod("cubism.editor-model.model-info.origin");
    }

    VerifiedMethodCallSite modelInfoPixelsPerUnit() {
        return table.requireMethod("cubism.editor-model.model-info.pixels-per-unit");
    }

    VerifiedMethodCallSite modelInstanceRenderType() {
        return table.requireMethod("cubism.editor-model.model-instance.render-type");
    }

    VerifiedMethodCallSite modelSourceAllArtMeshes() {
        return shared.modelSourceAllArtMeshes();
    }

    VerifiedMethodCallSite modelSourceAllDeformers() {
        return shared.modelSourceAllDeformers();
    }

    VerifiedMethodCallSite modelSourceAllObjects() {
        return shared.modelSourceAllObjects();
    }

    VerifiedMethodCallSite modelSourceCanvas() {
        return table.requireMethod("cubism.editor-model.model-source.canvas");
    }

    VerifiedMethodCallSite modelSourceCurrentInstance() {
        return table.requireMethod("cubism.editor-model.model-source.current-instance");
    }

    VerifiedMethodCallSite modelSourceGetRenderedImage() {
        return table.requireMethod("cubism.editor-model.model-source.get-rendered-image");
    }

    VerifiedMethodCallSite modelSourceGuid() {
        return table.requireMethod("cubism.editor-model.model-source.guid");
    }

    VerifiedMethodCallSite modelSourceModelEditing() {
        return table.requireMethod("cubism.editor-model.model-source.model-editing");
    }

    VerifiedMethodCallSite modelSourceModelInfo() {
        return table.requireMethod("cubism.editor-model.model-source.model-info");
    }

    VerifiedMethodCallSite modelSourceModelInstances() {
        return table.requireMethod("cubism.editor-model.model-source.model-instances");
    }

    VerifiedMethodCallSite modelSourceMotionSyncSettingSourceSet() {
        return table.requireMethod("cubism.editor-model.model-source.motion-sync-setting-source-set");
    }

    VerifiedMethodCallSite modelSourceName() {
        return table.requireMethod("cubism.editor-model.model-source.name");
    }

    VerifiedMethodCallSite modelSourceParts() {
        return shared.modelSourceParts();
    }

    VerifiedMethodCallSite modelSourcePhysicsSettingsSourceSet() {
        return table.requireMethod("cubism.editor-model.model-source.physics-settings-source-set");
    }

    VerifiedMethodCallSite modelSourceRootParameterGroup() {
        return shared.modelSourceRootParameterGroup();
    }

    VerifiedMethodCallSite modelSourceSetName() {
        return table.requireMethod("cubism.editor-model.model-source.set-name");
    }

    VerifiedMethodCallSite modelSourceSetTargetVersion() {
        return table.requireMethod("cubism.editor-model.model-source.set-target-version");
    }

    VerifiedMethodCallSite modelSourceTargetVersion() {
        return shared.modelSourceTargetVersion();
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return shared.modelSourceUpdateInstances();
    }

    VerifiedMethodCallSite modelAllArtMeshes() {
        return shared.modelAllArtMeshes();
    }

    VerifiedMethodCallSite modelAllDeformers() {
        return shared.modelAllDeformers();
    }

    boolean isClosed() {
        return table.isClosed();
    }

    int boundHandleCount() {
        return table.boundHandleCount();
    }

    @Override
    public void close() {
        table.close();
    }

    VerifiedMethodCallSite methodByAlias(final String alias) {
        return table.requireMethodOrStaticMethod(alias);
    }

    VerifiedFieldHandle fieldByAlias(final String alias) {
        return table.requireFieldOrStaticField(alias);
    }

    VerifiedClassCheck classByAlias(final String alias) {
        return table.requireClassCheck(alias);
    }
}
