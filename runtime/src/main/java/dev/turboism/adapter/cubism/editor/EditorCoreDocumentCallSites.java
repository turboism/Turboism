package dev.turboism.adapter.cubism.editor;

import dev.turboism.adapter.cubism.editor.host.EditorDynamicCallSiteTable;
import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Shared base call sites for document, update, and viewport editor host accessors,
 * lazily bound on demand via {@link EditorDynamicCallSiteTable}.
 */
abstract class EditorCoreDocumentCallSites implements AutoCloseable {

    final EditorDynamicCallSiteTable table;

    EditorCoreDocumentCallSites(final EditorDynamicCallSiteTable table) {
        this.table = table;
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
        return table.requireMethod("cubism.editor-model.app-controller.complete-pack");
    }

    VerifiedMethodCallSite appControllerCurrentDocument() {
        return table.requireMethod("cubism.editor-model.app-controller.current-document");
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
        return table.requireStaticMethod("cubism.editor-model.app-controller.instance");
    }

    VerifiedMethodCallSite appControllerMainFrame() {
        return table.requireMethod("cubism.editor-model.app-controller.main-frame");
    }

    VerifiedMethodCallSite appControllerSetEditLevel() {
        return table.requireMethod("cubism.editor-model.app-controller.set-edit-level");
    }

    VerifiedMethodCallSite appControllerUpdateManager() {
        return table.requireMethod("cubism.editor-model.app-controller.update-manager");
    }

    VerifiedMethodCallSite artMeshSourceClipGuidList() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.clip-guid-list");
    }

    VerifiedMethodCallSite artMeshSourceColorComposition() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.color-composition");
    }

    VerifiedMethodCallSite artMeshSourceGuid() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.guid");
    }

    VerifiedMethodCallSite artMeshSourceIndices() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.indices");
    }

    VerifiedMethodCallSite artMeshSourcePositions() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.positions");
    }

    VerifiedMethodCallSite artMeshSourceTexture() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.texture");
    }

    VerifiedMethodCallSite artMeshSourceTextureInputExtension() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.texture-input-extension");
    }

    VerifiedMethodCallSite artMeshSourceUserData() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.user-data");
    }

    VerifiedMethodCallSite artMeshSource() {
        return table.requireMethod("cubism.editor-model.art-mesh.source");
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
        return table.requireMethod("cubism.editor-model.color.alpha");
    }

    VerifiedMethodCallSite colorBlue() {
        return table.requireMethod("cubism.editor-model.color.blue");
    }

    VerifiedMethodCallSite colorGreen() {
        return table.requireMethod("cubism.editor-model.color.green");
    }

    VerifiedMethodCallSite colorRed() {
        return table.requireMethod("cubism.editor-model.color.red");
    }

    VerifiedMethodCallSite completePackRepaintCanvas() {
        return table.requireMethod("cubism.editor-model.complete-pack.repaint-canvas");
    }

    VerifiedMethodCallSite completePackUpdateDeformerPalette() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-deformer-palette");
    }

    VerifiedMethodCallSite completePackUpdateInspector() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-inspector");
    }

    VerifiedMethodCallSite completePackUpdateParameter() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-parameter");
    }

    VerifiedMethodCallSite completePackUpdatePartPalette() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-part-palette");
    }

    VerifiedMethodCallSite drawableFormDrawOrder() {
        return table.requireMethod("cubism.editor-model.drawable-form.draw-order");
    }

    VerifiedMethodCallSite drawableFormOpacity() {
        return table.requireMethod("cubism.editor-model.drawable-form.opacity");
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
        return table.requireMethod("cubism.editor-model.guid.value");
    }

    VerifiedMethodCallSite modelSourceParameterSourceSet() {
        return table.requireMethod("cubism.editor-model.model-source.parameter-source-set");
    }

    VerifiedMethodCallSite parameterControllableSourceNameOrIdString() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.name-or-id-string");
    }

    VerifiedMethodCallSite parameterSourceSetGet() {
        return table.requireMethod("cubism.editor-model.parameter-source-set.get");
    }

    VerifiedMethodCallSite parameterSourceId() {
        return table.requireMethod("cubism.editor-model.parameter-source.id");
    }

    VerifiedMethodCallSite idValue() {
        return table.requireMethod("cubism.editor-model.id.value");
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
        return table.requireMethod("cubism.editor-model.image-resource.image");
    }

    VerifiedMethodCallSite imageResourceWidth() {
        return table.requireMethod("cubism.editor-model.image-resource.width");
    }

    VerifiedMethodCallSite keyformGridContainsParameter() {
        return table.requireMethod("cubism.editor-model.keyform-grid.contains-parameter");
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
        return table.requireMethod("cubism.editor-model.main-frame.parameter-palette");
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
        return table.requireMethod("cubism.editor-model.model-source.all-art-meshes");
    }

    VerifiedMethodCallSite modelSourceAllDeformers() {
        return table.requireMethod("cubism.editor-model.model-source.all-deformers");
    }

    VerifiedMethodCallSite modelSourceAllObjects() {
        return table.requireMethod("cubism.editor-model.model-source.all-objects");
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
        return table.requireMethod("cubism.editor-model.model-source.parts");
    }

    VerifiedMethodCallSite modelSourcePhysicsSettingsSourceSet() {
        return table.requireMethod("cubism.editor-model.model-source.physics-settings-source-set");
    }

    VerifiedMethodCallSite modelSourceRootParameterGroup() {
        return table.requireMethod("cubism.editor-model.model-source.root-parameter-group");
    }

    VerifiedMethodCallSite modelSourceSetName() {
        return table.requireMethod("cubism.editor-model.model-source.set-name");
    }

    VerifiedMethodCallSite modelSourceSetTargetVersion() {
        return table.requireMethod("cubism.editor-model.model-source.set-target-version");
    }

    VerifiedMethodCallSite modelSourceTargetVersion() {
        return table.requireMethod("cubism.editor-model.model-source.target-version");
    }

    VerifiedMethodCallSite modelSourceUpdateInstances() {
        return table.requireMethod("cubism.editor-model.model-source.update-instances");
    }

    VerifiedMethodCallSite modelAllArtMeshes() {
        return table.requireMethod("cubism.editor-model.model.all-art-meshes");
    }

    VerifiedMethodCallSite modelAllDeformers() {
        return table.requireMethod("cubism.editor-model.model.all-deformers");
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
