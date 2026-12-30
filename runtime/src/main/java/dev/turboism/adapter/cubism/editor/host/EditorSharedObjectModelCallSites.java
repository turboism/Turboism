package dev.turboism.adapter.cubism.editor.host;

import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;
import java.util.Objects;

/**
 * First half of shared lazily bound Cubism Editor model call sites backed by
 * {@link EditorDynamicCallSiteTable}.
 */
abstract class EditorSharedObjectModelCallSites {

    final EditorDynamicCallSiteTable table;

    EditorSharedObjectModelCallSites(final EditorDynamicCallSiteTable table) {
        this.table = Objects.requireNonNull(table, "table");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.app-controller.complete-pack}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite appControllerCompletePack() {
        return table.requireMethod("cubism.editor-model.app-controller.complete-pack");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.app-controller.current-document}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite appControllerCurrentDocument() {
        return table.requireMethod("cubism.editor-model.app-controller.current-document");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.app-controller.instance}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite appControllerInstance() {
        return table.requireStaticMethod("cubism.editor-model.app-controller.instance");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.app-controller.instance}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite appControllerInstanceStatic() {
        return table.requireStaticMethod("cubism.editor-model.app-controller.instance");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.app-controller.main-frame}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite appControllerMainFrame() {
        return table.requireMethod("cubism.editor-model.app-controller.main-frame");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-mesh-form.positions}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artMeshFormPositions() {
        return table.requireMethod("cubism.editor-model.art-mesh-form.positions");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-mesh.source}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artMeshSource() {
        return table.requireMethod("cubism.editor-model.art-mesh.source");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-mesh-source.class}.
     *
     * @return bound handle
     */
    public VerifiedClassCheck artMeshSourceClass() {
        return table.requireClassCheck("cubism.editor-model.art-mesh-source.class");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-mesh-source.clip-guid-list}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artMeshSourceClipGuidList() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.clip-guid-list");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-mesh-source.guid}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artMeshSourceGuid() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.guid");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-mesh-source.indices}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artMeshSourceIndices() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.indices");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-mesh-source.texture-input-extension}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artMeshSourceTextureInputExtension() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.texture-input-extension");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-mesh-source.uvs}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artMeshSourceUvs() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.uvs");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-path-form.positions}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artPathFormPositions() {
        return table.requireMethod("cubism.editor-model.art-path-form.positions");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-path-point.color}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artPathPointColor() {
        return table.requireMethod("cubism.editor-model.art-path-point.color");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-path-point.corner}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artPathPointCorner() {
        return table.requireMethod("cubism.editor-model.art-path-point.corner");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-path-point.curve-position}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artPathPointCurvePosition() {
        return table.requireMethod("cubism.editor-model.art-path-point.curve-position");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-path-point.id}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artPathPointId() {
        return table.requireMethod("cubism.editor-model.art-path-point.id");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-path-point.opacity}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artPathPointOpacity() {
        return table.requireMethod("cubism.editor-model.art-path-point.opacity");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-path-point.set-corner}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artPathPointSetCorner() {
        return table.requireMethod("cubism.editor-model.art-path-point.set-corner");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-path-point.set-opacity}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artPathPointSetOpacity() {
        return table.requireMethod("cubism.editor-model.art-path-point.set-opacity");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-path-point.set-width}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artPathPointSetWidth() {
        return table.requireMethod("cubism.editor-model.art-path-point.set-width");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-path-point.width}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artPathPointWidth() {
        return table.requireMethod("cubism.editor-model.art-path-point.width");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.art-path-source.closed}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite artPathSourceClosed() {
        return table.requireMethod("cubism.editor-model.art-path-source.closed");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.color.alpha}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite colorAlpha() {
        return table.requireMethod("cubism.editor-model.color.alpha");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.color.blue}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite colorBlue() {
        return table.requireMethod("cubism.editor-model.color.blue");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.color.green}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite colorGreen() {
        return table.requireMethod("cubism.editor-model.color.green");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.color.red}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite colorRed() {
        return table.requireMethod("cubism.editor-model.color.red");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.complete-pack.repaint-canvas}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite completePackRepaintCanvas() {
        return table.requireMethod("cubism.editor-model.complete-pack.repaint-canvas");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.complete-pack.update-deformer-palette}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite completePackUpdateDeformerPalette() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-deformer-palette");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.complete-pack.update-inspector}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite completePackUpdateInspector() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-inspector");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.complete-pack.update-parameter}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite completePackUpdateParameter() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-parameter");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.complete-pack.update-part-palette}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite completePackUpdatePartPalette() {
        return table.requireMethod("cubism.editor-model.complete-pack.update-part-palette");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.deformer-form.multiply-color}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite deformerFormMultiplyColor() {
        return table.requireMethod("cubism.editor-model.deformer-form.multiply-color");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.deformer-form.opacity}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite deformerFormOpacity() {
        return table.requireMethod("cubism.editor-model.deformer-form.opacity");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.deformer-form.screen-color}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite deformerFormScreenColor() {
        return table.requireMethod("cubism.editor-model.deformer-form.screen-color");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.deformer-form.set-opacity}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite deformerFormSetOpacity() {
        return table.requireMethod("cubism.editor-model.deformer-form.set-opacity");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.drawable-form.draw-order}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite drawableFormDrawOrder() {
        return table.requireMethod("cubism.editor-model.drawable-form.draw-order");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.drawable-form.multiply-color}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite drawableFormMultiplyColor() {
        return table.requireMethod("cubism.editor-model.drawable-form.multiply-color");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.drawable-form.opacity}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite drawableFormOpacity() {
        return table.requireMethod("cubism.editor-model.drawable-form.opacity");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.drawable-form.screen-color}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite drawableFormScreenColor() {
        return table.requireMethod("cubism.editor-model.drawable-form.screen-color");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.drawable-form.set-draw-order}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite drawableFormSetDrawOrder() {
        return table.requireMethod("cubism.editor-model.drawable-form.set-draw-order");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.drawable-form.set-opacity}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite drawableFormSetOpacity() {
        return table.requireMethod("cubism.editor-model.drawable-form.set-opacity");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.extended-interpolation.morph-forms}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite extendedInterpolationMorphForms() {
        return table.requireMethod("cubism.editor-model.extended-interpolation.morph-forms");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.extended-interpolation.setup-forms}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite extendedInterpolationSetupForms() {
        return table.requireMethod("cubism.editor-model.extended-interpolation.setup-forms");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.extended-interpolation.update-forms}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite extendedInterpolationUpdateForms() {
        return table.requireMethod("cubism.editor-model.extended-interpolation.update-forms");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.extended-morph-set.contains-illegal}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite extendedMorphSetContainsIllegal() {
        return table.requireMethod("cubism.editor-model.extended-morph-set.contains-illegal");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.extended-morph-set.enabled}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite extendedMorphSetEnabled() {
        return table.requireMethod("cubism.editor-model.extended-morph-set.enabled");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.extended-morph-set.setting}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite extendedMorphSetSetting() {
        return table.requireMethod("cubism.editor-model.extended-morph-set.setting");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.extended-morph-setting.illegal}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite extendedMorphSettingIllegal() {
        return table.requireMethod("cubism.editor-model.extended-morph-setting.illegal");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.extended-morph-setting.insert-count}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite extendedMorphSettingInsertCount() {
        return table.requireMethod("cubism.editor-model.extended-morph-setting.insert-count");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.extended-morph-setting.scale}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite extendedMorphSettingScale() {
        return table.requireMethod("cubism.editor-model.extended-morph-setting.scale");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.extended-morph-setting.type}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite extendedMorphSettingType() {
        return table.requireMethod("cubism.editor-model.extended-morph-setting.type");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.float-color.alpha}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite floatColorAlpha() {
        return table.requireMethod("cubism.editor-model.float-color.alpha");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.float-color.blue}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite floatColorBlue() {
        return table.requireMethod("cubism.editor-model.float-color.blue");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.float-color.green}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite floatColorGreen() {
        return table.requireMethod("cubism.editor-model.float-color.green");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.float-color.red}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite floatColorRed() {
        return table.requireMethod("cubism.editor-model.float-color.red");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.float-color.set-alpha}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite floatColorSetAlpha() {
        return table.requireMethod("cubism.editor-model.float-color.set-alpha");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.float-color.set-blue}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite floatColorSetBlue() {
        return table.requireMethod("cubism.editor-model.float-color.set-blue");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.float-color.set-green}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite floatColorSetGreen() {
        return table.requireMethod("cubism.editor-model.float-color.set-green");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.float-color.set-red}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite floatColorSetRed() {
        return table.requireMethod("cubism.editor-model.float-color.set-red");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.form-guid.value}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite formGuidValue() {
        return table.requireMethod("cubism.editor-model.form-guid.value");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.glue-form.intensity}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite glueFormIntensity() {
        return table.requireMethod("cubism.editor-model.glue-form.intensity");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.glue-form.set-intensity}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite glueFormSetIntensity() {
        return table.requireMethod("cubism.editor-model.glue-form.set-intensity");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.glue-source.target-art-mesh-a}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite glueSourceTargetArtMeshA() {
        return table.requireMethod("cubism.editor-model.glue-source.target-art-mesh-a");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.glue-source.target-art-mesh-b}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite glueSourceTargetArtMeshB() {
        return table.requireMethod("cubism.editor-model.glue-source.target-art-mesh-b");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.guid.value}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite guidValue() {
        return table.requireMethod("cubism.editor-model.guid.value");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.id.value}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite idValue() {
        return table.requireMethod("cubism.editor-model.id.value");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.image-resource.image}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite imageResourceImage() {
        return table.requireMethod("cubism.editor-model.image-resource.image");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.keyform-binding.keys}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite keyformBindingKeys() {
        return table.requireMethod("cubism.editor-model.keyform-binding.keys");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.keyform-binding.parameter-guid}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite keyformBindingParameterGuid() {
        return table.requireMethod("cubism.editor-model.keyform-binding.parameter-guid");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.keyform-binding.parameter-id}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite keyformBindingParameterId() {
        return table.requireMethod("cubism.editor-model.keyform-binding.parameter-id");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.keyform-grid.bindings}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite keyformGridBindings() {
        return table.requireMethod("cubism.editor-model.keyform-grid.bindings");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.keyform-grid.contains-parameter}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite keyformGridContainsParameter() {
        return table.requireMethod("cubism.editor-model.keyform-grid.contains-parameter");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.main-frame.parameter-palette}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite mainFrameParameterPalette() {
        return table.requireMethod("cubism.editor-model.main-frame.parameter-palette");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.model.all-art-meshes}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite modelAllArtMeshes() {
        return table.requireMethod("cubism.editor-model.model.all-art-meshes");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.model.all-deformers}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite modelAllDeformers() {
        return table.requireMethod("cubism.editor-model.model.all-deformers");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.model.get-object}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite modelGetObject() {
        return table.requireMethod("cubism.editor-model.model.get-object");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.model.parameter-set}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite modelParameterSet() {
        return table.requireMethod("cubism.editor-model.model.parameter-set");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.model-source.all-art-meshes}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite modelSourceAllArtMeshes() {
        return table.requireMethod("cubism.editor-model.model-source.all-art-meshes");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.model-source.all-art-paths}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite modelSourceAllArtPaths() {
        return table.requireMethod("cubism.editor-model.model-source.all-art-paths");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.model-source.all-deformers}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite modelSourceAllDeformers() {
        return table.requireMethod("cubism.editor-model.model-source.all-deformers");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.model-source.all-glues}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite modelSourceAllGlues() {
        return table.requireMethod("cubism.editor-model.model-source.all-glues");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.model-source.all-objects}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite modelSourceAllObjects() {
        return table.requireMethod("cubism.editor-model.model-source.all-objects");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.model-source.art-path-brushes-setting}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite modelSourceArtPathBrushesSetting() {
        return table.requireMethod("cubism.editor-model.model-source.art-path-brushes-setting");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.model-source.parameter-source-set}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite modelSourceParameterSourceSet() {
        return table.requireMethod("cubism.editor-model.model-source.parameter-source-set");
    }
}
