package dev.turboism.adapter.cubism.editor.object.callsites;

import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedFieldHandle;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Shared base call sites for Cubism Editor object read, write, and hierarchy operations,
 * lazily bound on demand via {@link LazyTable}.
 */
public abstract class EditorObjectBaseCallSites implements AutoCloseable {

    /**
     * Lazy call-site lookup contract backed by the subclass's dynamic call-site table.
     */
    protected interface LazyTable extends AutoCloseable {
        /**
         * Returns the lazily bound instance method call site for {@code alias}.
         *
         * @param alias selector alias
         * @return bound method call site
         */
        VerifiedMethodCallSite requireMethod(String alias);

        /**
         * Returns the lazily bound static method call site for {@code alias}.
         *
         * @param alias selector alias
         * @return bound static method call site
         */
        VerifiedMethodCallSite requireStaticMethod(String alias);

        /**
         * Returns the lazily bound constructor call site for {@code alias}.
         *
         * @param alias selector alias
         * @return bound constructor call site
         */
        VerifiedConstructorCallSite requireConstructor(String alias);

        /**
         * Returns the lazily bound instance field handle for {@code alias}.
         *
         * @param alias selector alias
         * @return bound field handle
         */
        VerifiedFieldHandle requireField(String alias);

        /**
         * Returns the lazily bound static field handle for {@code alias}.
         *
         * @param alias selector alias
         * @return bound static field handle
         */
        VerifiedFieldHandle requireStaticField(String alias);

        /**
         * Returns the lazily bound class check for {@code alias}.
         *
         * @param alias selector alias
         * @return bound class check
         */
        VerifiedClassCheck requireClassCheck(String alias);

        /**
         * Returns whether this table has been closed.
         *
         * @return {@code true} when closed
         */
        boolean isClosed();

        /**
         * Returns the number of lazily bound handles currently cached by this table.
         *
         * @return cached bound handle count
         */
        int boundHandleCount();

        @Override
        void close();
    }

    /** Backing lazy call-site lookup table. */
    protected final LazyTable table;

    /**
     * Creates a base call-site view backed by the supplied lazy lookup table.
     *
     * @param table backing lazy call-site lookup table
     */
    protected EditorObjectBaseCallSites(final LazyTable table) {
        this.table = table;
    }

    /**
     * Returns whether the backing call-site bundle has been closed.
     *
     * @return {@code true} when closed
     */
    protected boolean isBundleClosed() {
        return table.isClosed();
    }

    /**
     * Returns the number of lazily bound handles currently cached by this table.
     *
     * @return cached bound handle count
     */
    public int boundHandleCount() {
        return table.boundHandleCount();
    }

    @Override
    public void close() {
        table.close();
    }

    /**
     * Returns the lazily bound instance method call site for {@code alias}.
     *
     * @param alias selector alias
     * @return bound method call site
     */
    public VerifiedMethodCallSite methodByAlias(final String alias) {
        return table.requireMethod(alias);
    }

    /**
     * Returns the lazily bound static method call site for {@code alias}.
     *
     * @param alias selector alias
     * @return bound static method call site
     */
    public VerifiedMethodCallSite staticMethodByAlias(final String alias) {
        return table.requireStaticMethod(alias);
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck aliasFormClass() {
        return table.requireClassCheck("cubism.editor-model.alias-form.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck aliasSourceClass() {
        return table.requireClassCheck("cubism.editor-model.alias-source.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck aliasClass() {
        return table.requireClassCheck("cubism.editor-model.alias.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck artPathBrushSettingClass() {
        return table.requireClassCheck("cubism.editor-model.art-path-brush-setting.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck artPathFixWidthDataClass() {
        return table.requireClassCheck("cubism.editor-model.art-path-fix-width-data.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck artPathPointClass() {
        return table.requireClassCheck("cubism.editor-model.art-path-point.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck artPathSpriteDataClass() {
        return table.requireClassCheck("cubism.editor-model.art-path-sprite-data.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck artPathTextureUvDataClass() {
        return table.requireClassCheck("cubism.editor-model.art-path-texture-uv-data.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck cArrayListClass() {
        return table.requireClassCheck("cubism.editor-model.c-array-list.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck editableMeshExtensionClass() {
        return table.requireClassCheck("cubism.editor-model.editable-mesh-extension.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck editableMeshClass() {
        return table.requireClassCheck("cubism.editor-model.editable-mesh.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck extendedInterpolationClass() {
        return table.requireClassCheck("cubism.editor-model.extended-interpolation.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck keyformBindingClass() {
        return table.requireClassCheck("cubism.editor-model.keyform-binding.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck keyformGridClass() {
        return table.requireClassCheck("cubism.editor-model.keyform-grid.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck modelingDocumentClass() {
        return table.requireClassCheck("cubism.editor-model.modeling-document.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck parameterControllableHandlerClass() {
        return table.requireClassCheck("cubism.editor-model.parameter-controllable-handler.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck parameterClass() {
        return table.requireClassCheck("cubism.editor-model.parameter.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck partSourceClass() {
        return table.requireClassCheck("cubism.editor-model.part-source.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck undoListenerClass() {
        return table.requireClassCheck("cubism.editor-model.undo-listener.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedClassCheck warpSourceClass() {
        return table.requireClassCheck("cubism.editor-model.warp-source.class");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newAliasIdCreate() {
        return table.requireConstructor("cubism.editor-model.alias-id.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newAliasSourceCreate() {
        return table.requireConstructor("cubism.editor-model.alias-source.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtPathBrushGuidCreate() {
        return table.requireConstructor("cubism.editor-model.art-path-brush-guid.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtPathBrushIdCreate() {
        return table.requireConstructor("cubism.editor-model.art-path-brush-id.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtPathBrushCreate() {
        return table.requireConstructor("cubism.editor-model.art-path-brush.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtPathSpriteDataCreate() {
        return table.requireConstructor("cubism.editor-model.art-path-sprite-data.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newCArrayListCreate() {
        return table.requireConstructor("cubism.editor-model.c-array-list.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newColorCreate() {
        return table.requireConstructor("cubism.editor-model.color.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newDeformerIdCreate() {
        return table.requireConstructor("cubism.editor-model.deformer-id.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newDrawableIdCreate() {
        return table.requireConstructor("cubism.editor-model.drawable-id.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newEditableMeshCreate() {
        return table.requireConstructor("cubism.editor-model.editable-mesh.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newFloatColorCreate() {
        return table.requireConstructor("cubism.editor-model.float-color.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newGlueIdCreate() {
        return table.requireConstructor("cubism.editor-model.glue-id.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newGroupUndoCreate() {
        return table.requireConstructor("cubism.editor-model.group-undo.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newLambdaUndoCreate() {
        return table.requireConstructor("cubism.editor-model.lambda-undo.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newListUndoCreate() {
        return table.requireConstructor("cubism.editor-model.list-undo.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newSimpleUndoCreate() {
        return table.requireConstructor("cubism.editor-model.simple-undo.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newTextureInputModelImageCreate() {
        return table.requireConstructor("cubism.editor-model.texture-input-model-image.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newTextureInputTextureAtlasRegionCreate() {
        return table.requireConstructor("cubism.editor-model.texture-input-texture-atlas-region.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtMeshFormCreate() {
        return table.requireConstructor("cubism.editor-model.art-mesh-form.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtMeshSourceCreate() {
        return table.requireConstructor("cubism.editor-model.art-mesh-source.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtPathFormCreate() {
        return table.requireConstructor("cubism.editor-model.art-path-form.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtPathPointCreate() {
        return table.requireConstructor("cubism.editor-model.art-path-point.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newArtPathSourceCreate() {
        return table.requireConstructor("cubism.editor-model.art-path-source.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newCaffineCreate() {
        return table.requireConstructor("cubism.editor-model.caffine.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newConstValueConnectorCreate() {
        return table.requireConstructor("cubism.editor-model.const-value-connector.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newEditableMeshExtensionCreate() {
        return table.requireConstructor("cubism.editor-model.editable-mesh-extension.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newEmptyFilterCreate() {
        return table.requireConstructor("cubism.editor-model.empty-filter.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newFilterValueCreate() {
        return table.requireConstructor("cubism.editor-model.filter-value.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newFormGuidCreate() {
        return table.requireConstructor("cubism.editor-model.form-guid.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newGlueFormCreate() {
        return table.requireConstructor("cubism.editor-model.glue-form.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newGlueSourceCreate() {
        return table.requireConstructor("cubism.editor-model.glue-source.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newImageResourceCreate() {
        return table.requireConstructor("cubism.editor-model.image-resource.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newKeyformGridSourceCreate() {
        return table.requireConstructor("cubism.editor-model.keyform-grid-source.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newLineInfoPickParamCreate() {
        return table.requireConstructor("cubism.editor-model.line-info-pick-param.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newModelImageGroupCreate() {
        return table.requireConstructor("cubism.editor-model.model-image-group.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newModelImageCreate() {
        return table.requireConstructor("cubism.editor-model.model-image.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newPartFormCreate() {
        return table.requireConstructor("cubism.editor-model.part-form.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newPartIdCreate() {
        return table.requireConstructor("cubism.editor-model.part-id.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newPartSourceCreate() {
        return table.requireConstructor("cubism.editor-model.part-source.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newRotationFormCreate() {
        return table.requireConstructor("cubism.editor-model.rotation-form.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newRotationSourceCreate() {
        return table.requireConstructor("cubism.editor-model.rotation-source.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newTextureInputExtensionCreate() {
        return table.requireConstructor("cubism.editor-model.texture-input-extension.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newUndoAddRemoveModelImageGroupCreate() {
        return table.requireConstructor("cubism.editor-model.undo-add-remove-model-image-group.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newUndoAddRemoveModelImageCreate() {
        return table.requireConstructor("cubism.editor-model.undo-add-remove-model-image.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newVectorCreate() {
        return table.requireConstructor("cubism.editor-model.vector.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newVerifyCollectorCreate() {
        return table.requireConstructor("cubism.editor-model.verify-collector.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newWarpFormCreate() {
        return table.requireConstructor("cubism.editor-model.warp-form.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedConstructorCallSite newWarpSourceCreate() {
        return table.requireConstructor("cubism.editor-model.warp-source.create");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasWrite() {
        return table.requireMethod("cubism.alias.write");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite deformerChangeTarget() {
        return table.requireMethod("cubism.deformer.change-target");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite formGuid() {
        return table.requireMethod("cubism.editor-history.semantic.form.guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite keyOnParameterBinding() {
        return table.requireMethod("cubism.editor-history.semantic.key-on-parameter.binding");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite keyOnParameterValue() {
        return table.requireMethod("cubism.editor-history.semantic.key-on-parameter.value");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite keyformAccessKeyCoordinates() {
        return table.requireMethod("cubism.editor-history.semantic.keyform-access-key.coordinates");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite keyformBindingParameter() {
        return table.requireMethod("cubism.editor-history.semantic.keyform-binding.parameter");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite keyformGridFormsForGuid() {
        return table.requireMethod("cubism.editor-history.semantic.keyform-grid.forms-for-guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite keyformOnGridAccessKey() {
        return table.requireMethod("cubism.editor-history.semantic.keyform-on-grid.access-key");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasFormDrawOrder() {
        return table.requireMethod("cubism.editor-model.alias-form.draw-order");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasFormMultiplyColor() {
        return table.requireMethod("cubism.editor-model.alias-form.multiply-color");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasFormOpacity() {
        return table.requireMethod("cubism.editor-model.alias-form.opacity");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasFormScreenColor() {
        return table.requireMethod("cubism.editor-model.alias-form.screen-color");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasFormSetDrawOrder() {
        return table.requireMethod("cubism.editor-model.alias-form.set-draw-order");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasFormSetOpacity() {
        return table.requireMethod("cubism.editor-model.alias-form.set-opacity");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasHandlerCreateUndoForAllEdit() {
        return table.requireMethod("cubism.editor-model.alias-handler.create-undo-for-all-edit");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetAdd() {
        return table.requireMethod("cubism.editor-model.alias-source-set.add");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetRemove() {
        return table.requireMethod("cubism.editor-model.alias-source-set.remove");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetUpdateMap() {
        return table.requireMethod("cubism.editor-model.alias-source-set.update-map");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceAlphaComposition() {
        return table.requireMethod("cubism.editor-model.alias-source.alpha-composition");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceCirculated() {
        return table.requireMethod("cubism.editor-model.alias-source.circulated");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceClipGuidList() {
        return table.requireMethod("cubism.editor-model.alias-source.clip-guid-list");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceColorComposition() {
        return table.requireMethod("cubism.editor-model.alias-source.color-composition");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceDefaultKeyForm() {
        return table.requireMethod("cubism.editor-model.alias-source.default-key-form");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceHandler() {
        return table.requireMethod("cubism.editor-model.alias-source.handler");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceInvertClippingMask() {
        return table.requireMethod("cubism.editor-model.alias-source.invert-clipping-mask");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceKeyforms() {
        return table.requireMethod("cubism.editor-model.alias-source.keyforms");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceReferenceObjectGuid() {
        return table.requireMethod("cubism.editor-model.alias-source.reference-object-guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetAlphaComposition() {
        return table.requireMethod("cubism.editor-model.alias-source.set-alpha-composition");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetColorComposition() {
        return table.requireMethod("cubism.editor-model.alias-source.set-color-composition");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetId() {
        return table.requireMethod("cubism.editor-model.alias-source.set-id");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetInvertClippingMask() {
        return table.requireMethod("cubism.editor-model.alias-source.set-invert-clipping-mask");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetReferenceObjectGuid() {
        return table.requireMethod("cubism.editor-model.alias-source.set-reference-object-guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceSetUseOffscreen() {
        return table.requireMethod("cubism.editor-model.alias-source.set-use-offscreen");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasSourceUseOffscreen() {
        return table.requireMethod("cubism.editor-model.alias-source.use-offscreen");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite aliasCurrentKeyform() {
        return table.requireMethod("cubism.editor-model.alias.current-keyform");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite alphaCompositionValues() {
        return table.requireStaticMethod("cubism.editor-model.alpha-composition.values");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite appControllerCompletePack() {
        return table.requireMethod("cubism.editor-model.app-controller.complete-pack");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite appControllerCurrentDocument() {
        return table.requireMethod("cubism.editor-model.app-controller.current-document");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite appControllerMainFrame() {
        return table.requireMethod("cubism.editor-model.app-controller.main-frame");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite appControllerUpdateManager() {
        return table.requireMethod("cubism.editor-model.app-controller.update-manager");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshFormPositions() {
        return table.requireMethod("cubism.editor-model.art-mesh-form.positions");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshFormSetPositions() {
        return table.requireMethod("cubism.editor-model.art-mesh-form.set-positions");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshSourceClipGuidList() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.clip-guid-list");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshSourceGuid() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshSourceKeyforms() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.keyforms");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshSourcePositions() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.positions");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshSourceSetClipGuidList() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.set-clip-guid-list");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshSourceSetInvertedMask() {
        return table.requireMethod("cubism.editor-model.art-mesh-source.set-inverted-mask");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshCalculatedForm() {
        return table.requireMethod("cubism.editor-model.art-mesh.calculated-form");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshInterpolatedForm() {
        return table.requireMethod("cubism.editor-model.art-mesh.interpolated-form");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artMeshSource() {
        return table.requireMethod("cubism.editor-model.art-mesh.source");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSettingAddBrush() {
        return table.requireMethod("cubism.editor-model.art-path-brush-setting.add-brush");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSettingBrushes() {
        return table.requireMethod("cubism.editor-model.art-path-brush-setting.brushes");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSettingRemoveBrush() {
        return table.requireMethod("cubism.editor-model.art-path-brush-setting.remove-brush");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushAddTextureInput() {
        return table.requireMethod("cubism.editor-model.art-path-brush.add-texture-input");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushCurrentTextureInput() {
        return table.requireMethod("cubism.editor-model.art-path-brush.current-texture-input");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushFixWidthData() {
        return table.requireMethod("cubism.editor-model.art-path-brush.fix-width-data");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushGuid() {
        return table.requireMethod("cubism.editor-model.art-path-brush.guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushRemoveTextureInput() {
        return table.requireMethod("cubism.editor-model.art-path-brush.remove-texture-input");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSetCurrentTextureInput() {
        return table.requireMethod("cubism.editor-model.art-path-brush.set-current-texture-input");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSetDrawingCurveType() {
        return table.requireMethod("cubism.editor-model.art-path-brush.set-drawing-curve-type");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSetId() {
        return table.requireMethod("cubism.editor-model.art-path-brush.set-id");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSetName() {
        return table.requireMethod("cubism.editor-model.art-path-brush.set-name");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSetSpriteData() {
        return table.requireMethod("cubism.editor-model.art-path-brush.set-sprite-data");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSetWidthCoefficient() {
        return table.requireMethod("cubism.editor-model.art-path-brush.set-width-coefficient");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushSpriteData() {
        return table.requireMethod("cubism.editor-model.art-path-brush.sprite-data");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathBrushTextureUvData() {
        return table.requireMethod("cubism.editor-model.art-path-brush.texture-uv-data");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathDefaultBrushSettingSetBrushGuid() {
        return table.requireMethod("cubism.editor-model.art-path-default-brush-setting.set-brush-guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathDefaultBrushSettingSetColor() {
        return table.requireMethod("cubism.editor-model.art-path-default-brush-setting.set-color");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathDefaultBrushSettingSetOpacity() {
        return table.requireMethod("cubism.editor-model.art-path-default-brush-setting.set-opacity");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathDefaultBrushSettingSetWidth() {
        return table.requireMethod("cubism.editor-model.art-path-default-brush-setting.set-width");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathDrawingCurveTypeValues() {
        return table.requireStaticMethod("cubism.editor-model.art-path-drawing-curve-type.values");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathFixWidthDataSetDownFixedWidth() {
        return table.requireMethod("cubism.editor-model.art-path-fix-width-data.set-down-fixed-width");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathFixWidthDataSetUpFixedWidth() {
        return table.requireMethod("cubism.editor-model.art-path-fix-width-data.set-up-fixed-width");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathFormPositions() {
        return table.requireMethod("cubism.editor-model.art-path-form.positions");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathFormSetPositions() {
        return table.requireMethod("cubism.editor-model.art-path-form.set-positions");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathPointId() {
        return table.requireMethod("cubism.editor-model.art-path-point.id");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathSourceBrushGuid() {
        return table.requireMethod("cubism.editor-model.art-path-source.brush-guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathSourceColorComposition() {
        return table.requireMethod("cubism.editor-model.art-path-source.color-composition");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathSourceCreateUndoForBasicSettings() {
        return table.requireMethod("cubism.editor-model.art-path-source.create-undo-for-basic-settings");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathSourceLineAlgorithm() {
        return table.requireMethod("cubism.editor-model.art-path-source.line-algorithm");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathSourceSetBrushGuid() {
        return table.requireMethod("cubism.editor-model.art-path-source.set-brush-guid");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite artPathSourceKeyforms() {
        return table.requireMethod("cubism.editor-model.art-path-source.keyforms");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite glueSourceKeyforms() {
        return table.requireMethod("cubism.editor-model.glue-source.keyforms");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite partSourceKeyforms() {
        return table.requireMethod("cubism.editor-model.part-source.keyforms");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite rotationSourceKeyforms() {
        return table.requireMethod("cubism.editor-model.rotation-source.keyforms");
    }

    /**
     * Returns the prebound handle.
     *
     * @return prebound handle
     */
    public VerifiedMethodCallSite warpSourceKeyforms() {
        return table.requireMethod("cubism.editor-model.warp-source.keyforms");
    }

    /**
     * Validates that a prebound handle is present.
     *
     * @param handle bound handle
     * @param alias selector alias
     * @param <T> handle type
     * @return non-null bound handle
     */
}
