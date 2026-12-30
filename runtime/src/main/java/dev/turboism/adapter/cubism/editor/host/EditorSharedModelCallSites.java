package dev.turboism.adapter.cubism.editor.host;

import dev.turboism.mapping.verification.VerifiedClassCheck;
import dev.turboism.mapping.verification.VerifiedConstructorCallSite;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.VerifiedMethodCallSite;

/**
 * Shared lazily bound Cubism Editor model call-site table composed by domain call-site facades
 * across {@code editor}, {@code editor.object}, and {@code editor.parameter}.
 *
 * <p>Delegates all handle resolution, caching, and lifecycle cleanup to a backing
 * {@link EditorDynamicCallSiteTable} so domain adapters share one selector-to-handle definition
 * without eagerly binding unused handles at construction time.</p>
 */
public final class EditorSharedModelCallSites extends EditorSharedObjectModelCallSites implements AutoCloseable {

    /**
     * Creates a shared model call-site view backed by an existing dynamic call-site table.
     *
     * @param table backing dynamic call-site table
     */
    public EditorSharedModelCallSites(final EditorDynamicCallSiteTable table) {
        super(table);
    }

    /**
     * Opens a standalone shared model call-site table for the supplied resolver.
     *
     * @param resolver verified member resolver
     * @return new shared model call-site table
     */
    public static EditorSharedModelCallSites open(final VerifiedMemberResolver resolver) {
        return open(resolver, EditorSharedModelCallSites.class.getName());
    }

    /**
     * Opens a shared model call-site table for the supplied resolver using a custom owning table name
     * in closed-state exception messages.
     *
     * @param resolver verified member resolver
     * @param ownerName owning call-site table class name
     * @return new shared model call-site table
     */
    public static EditorSharedModelCallSites open(final VerifiedMemberResolver resolver, final String ownerName) {
        return new EditorSharedModelCallSites(new EditorDynamicCallSiteTable(resolver, ownerName));
    }

    /**
     * Returns the backing dynamic call-site table for domain-specific selectors that share the same
     * handle cache and lifecycle.
     *
     * @return backing dynamic call-site table
     */
    public EditorDynamicCallSiteTable table() {
        return table;
    }

    /**
     * Returns whether the backing dynamic call-site table has been closed.
     *
     * @return {@code true} when closed
     */
    public boolean isClosed() {
        return table.isClosed();
    }

    /**
     * Returns the number of lazily bound handles currently cached by the backing table.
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
     * Returns the lazily bound handle for {@code cubism.editor-model.model-source.parts}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite modelSourceParts() {
        return table.requireMethod("cubism.editor-model.model-source.parts");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.model-source.root-parameter-group}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite modelSourceRootParameterGroup() {
        return table.requireMethod("cubism.editor-model.model-source.root-parameter-group");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.model-source.target-version}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite modelSourceTargetVersion() {
        return table.requireMethod("cubism.editor-model.model-source.target-version");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.model-source.update-instances}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite modelSourceUpdateInstances() {
        return table.requireMethod("cubism.editor-model.model-source.update-instances");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.modeling-document.model-source}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite modelingDocumentModelSource() {
        return table.requireMethod("cubism.editor-model.modeling-document.model-source");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.morph-target.key-value}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite morphTargetKeyValue() {
        return table.requireMethod("cubism.editor-model.morph-target.key-value");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.morph-target.keyform-guid}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite morphTargetKeyformGuid() {
        return table.requireMethod("cubism.editor-model.morph-target.keyform-guid");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.morph-target.parameter-guid}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite morphTargetParameterGuid() {
        return table.requireMethod("cubism.editor-model.morph-target.parameter-guid");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.morph-target-set.contains-parameter}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite morphTargetSetContainsParameter() {
        return table.requireMethod("cubism.editor-model.morph-target-set.contains-parameter");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.morph-target-set.morph-targets}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite morphTargetSetMorphTargets() {
        return table.requireMethod("cubism.editor-model.morph-target-set.morph-targets");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-refresh-callback.create}.
     *
     * @return bound handle
     */
    public VerifiedConstructorCallSite newParameterRefreshCallbackCreate() {
        return table.requireConstructor("cubism.editor-model.parameter-refresh-callback.create");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.simple-undo.create}.
     *
     * @return bound handle
     */
    public VerifiedConstructorCallSite newSimpleUndoCreate() {
        return table.requireConstructor("cubism.editor-model.simple-undo.create");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter.class}.
     *
     * @return bound handle
     */
    public VerifiedClassCheck parameterClass() {
        return table.requireClassCheck("cubism.editor-model.parameter.class");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-controllable.class}.
     *
     * @return bound handle
     */
    public VerifiedClassCheck parameterControllableClass() {
        return table.requireClassCheck("cubism.editor-model.parameter-controllable.class");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterControllableHandlerCreateUndoForAllEdit() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-handler.create-undo-for-all-edit");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-controllable.keyform-grid}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterControllableKeyformGrid() {
        return table.requireMethod("cubism.editor-model.parameter-controllable.keyform-grid");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-controllable.morph-target-set}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterControllableMorphTargetSet() {
        return table.requireMethod("cubism.editor-model.parameter-controllable.morph-target-set");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-controllable-source.extensions}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterControllableSourceExtensions() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.extensions");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-controllable-source.guid}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterControllableSourceGuid() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.guid");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-controllable-source.handler}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterControllableSourceHandler() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.handler");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-controllable-source.id}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterControllableSourceId() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.id");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-controllable-source.local-name}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterControllableSourceLocalName() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.local-name");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-controllable-source.locked}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterControllableSourceLocked() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.locked");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-controllable-source.locked-in-hierarchy}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterControllableSourceLockedInHierarchy() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.locked-in-hierarchy");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-controllable-source.target-deformer-source}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterControllableSourceTargetDeformerSource() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.target-deformer-source");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-controllable-source.visible}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterControllableSourceVisible() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.visible");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-controllable-source.visible-in-hierarchy}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterControllableSourceVisibleInHierarchy() {
        return table.requireMethod("cubism.editor-model.parameter-controllable-source.visible-in-hierarchy");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-group.children}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterGroupChildren() {
        return table.requireMethod("cubism.editor-model.parameter-group.children");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-group.class}.
     *
     * @return bound handle
     */
    public VerifiedClassCheck parameterGroupClass() {
        return table.requireClassCheck("cubism.editor-model.parameter-group.class");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-group.id}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterGroupId() {
        return table.requireMethod("cubism.editor-model.parameter-group.id");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter.id}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterId() {
        return table.requireMethod("cubism.editor-model.parameter.id");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-operation.refresh}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterOperationRefresh() {
        return table.requireMethod("cubism.editor-model.parameter-operation.refresh");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-palette.view}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterPaletteView() {
        return table.requireMethod("cubism.editor-model.parameter-palette.view");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-palette-view.operation}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterPaletteViewOperation() {
        return table.requireMethod("cubism.editor-model.parameter-palette-view.operation");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-property-editor.rebuild-keep-value}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterPropertyEditorRebuildKeepValue() {
        return table.requireMethod("cubism.editor-model.parameter-property-editor.rebuild-keep-value");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-property-editor.update-definition}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterPropertyEditorUpdateDefinition() {
        return table.requireMethod("cubism.editor-model.parameter-property-editor.update-definition");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-set.class}.
     *
     * @return bound handle
     */
    public VerifiedClassCheck parameterSetClass() {
        return table.requireClassCheck("cubism.editor-model.parameter-set.class");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-set.parameters}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterSetParameters() {
        return table.requireMethod("cubism.editor-model.parameter-set.parameters");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter.source}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterSource() {
        return table.requireMethod("cubism.editor-model.parameter.source");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-source.combined}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterSourceCombined() {
        return table.requireMethod("cubism.editor-model.parameter-source.combined");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-source.decimal-places}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterSourceDecimalPlaces() {
        return table.requireMethod("cubism.editor-model.parameter-source.decimal-places");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-source.default}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterSourceDefault() {
        return table.requireMethod("cubism.editor-model.parameter-source.default");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-source.description}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterSourceDescription() {
        return table.requireMethod("cubism.editor-model.parameter-source.description");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-source.guid}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterSourceGuid() {
        return table.requireMethod("cubism.editor-model.parameter-source.guid");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-source.id}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterSourceId() {
        return table.requireMethod("cubism.editor-model.parameter-source.id");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-source.maximum}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterSourceMaximum() {
        return table.requireMethod("cubism.editor-model.parameter-source.maximum");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-source.minimum}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterSourceMinimum() {
        return table.requireMethod("cubism.editor-model.parameter-source.minimum");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-source.model-source}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterSourceModelSource() {
        return table.requireMethod("cubism.editor-model.parameter-source.model-source");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-source.morph-target}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterSourceMorphTarget() {
        return table.requireMethod("cubism.editor-model.parameter-source.morph-target");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-source.name}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterSourceName() {
        return table.requireMethod("cubism.editor-model.parameter-source.name");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-source.repeat}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterSourceRepeat() {
        return table.requireMethod("cubism.editor-model.parameter-source.repeat");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-source-set.get}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterSourceSetGet() {
        return table.requireMethod("cubism.editor-model.parameter-source-set.get");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter-source.snap-epsilon}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterSourceSnapEpsilon() {
        return table.requireMethod("cubism.editor-model.parameter-source.snap-epsilon");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.parameter.value}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite parameterValue() {
        return table.requireMethod("cubism.editor-model.parameter.value");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.part-form.draw-order}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite partFormDrawOrder() {
        return table.requireMethod("cubism.editor-model.part-form.draw-order");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.part-form.multiply-color}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite partFormMultiplyColor() {
        return table.requireMethod("cubism.editor-model.part-form.multiply-color");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.part-form.opacity}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite partFormOpacity() {
        return table.requireMethod("cubism.editor-model.part-form.opacity");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.part-form.screen-color}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite partFormScreenColor() {
        return table.requireMethod("cubism.editor-model.part-form.screen-color");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.part-form.set-draw-order}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite partFormSetDrawOrder() {
        return table.requireMethod("cubism.editor-model.part-form.set-draw-order");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.part-form.set-opacity}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite partFormSetOpacity() {
        return table.requireMethod("cubism.editor-model.part-form.set-opacity");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.part-id.value}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite partIdValue() {
        return table.requireMethod("cubism.editor-model.part-id.value");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.part-source.class}.
     *
     * @return bound handle
     */
    public VerifiedClassCheck partSourceClass() {
        return table.requireClassCheck("cubism.editor-model.part-source.class");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.part-source.id}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite partSourceId() {
        return table.requireMethod("cubism.editor-model.part-source.id");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.part-source.parent}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite partSourceParent() {
        return table.requireMethod("cubism.editor-model.part-source.parent");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.part-source.use-offscreen}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite partSourceUseOffscreen() {
        return table.requireMethod("cubism.editor-model.part-source.use-offscreen");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.rotation-form.angle}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite rotationFormAngle() {
        return table.requireMethod("cubism.editor-model.rotation-form.angle");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.rotation-form.origin-x}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite rotationFormOriginX() {
        return table.requireMethod("cubism.editor-model.rotation-form.origin-x");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.rotation-form.origin-y}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite rotationFormOriginY() {
        return table.requireMethod("cubism.editor-model.rotation-form.origin-y");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.rotation-form.reflect-x}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite rotationFormReflectX() {
        return table.requireMethod("cubism.editor-model.rotation-form.reflect-x");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.rotation-form.reflect-y}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite rotationFormReflectY() {
        return table.requireMethod("cubism.editor-model.rotation-form.reflect-y");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.rotation-form.scale}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite rotationFormScale() {
        return table.requireMethod("cubism.editor-model.rotation-form.scale");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.spline-curve-point.point}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite splineCurvePointPoint() {
        return table.requireMethod("cubism.editor-model.spline-curve-point.point");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.spline-curve-point.set-point}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite splineCurvePointSetPoint() {
        return table.requireMethod("cubism.editor-model.spline-curve-point.set-point");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.target-version.number}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite targetVersionNumber() {
        return table.requireMethod("cubism.editor-model.target-version.number");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.texture-input-model-image.class}.
     *
     * @return bound handle
     */
    public VerifiedClassCheck textureInputModelImageClass() {
        return table.requireClassCheck("cubism.editor-model.texture-input-model-image.class");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.texture-input-model-image.model-image-guid}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite textureInputModelImageModelImageGuid() {
        return table.requireMethod("cubism.editor-model.texture-input-model-image.model-image-guid");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.undo.add}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite undoAdd() {
        return table.requireMethod("cubism.editor-model.undo.add");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.undo.add-listener}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite undoAddListener() {
        return table.requireMethod("cubism.editor-model.undo.add-listener");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.undo.execute-undo}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite undoExecuteUndo() {
        return table.requireMethod("cubism.editor-model.undo.execute-undo");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.update-manager.selection-guid-list}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite updateManagerSelectionGuidList() {
        return table.requireMethod("cubism.editor-model.update-manager.selection-guid-list");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.vector.x}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite vectorX() {
        return table.requireMethod("cubism.editor-model.vector.x");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.vector.y}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite vectorY() {
        return table.requireMethod("cubism.editor-model.vector.y");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.warp-form.positions}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite warpFormPositions() {
        return table.requireMethod("cubism.editor-model.warp-form.positions");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.warp-source.class}.
     *
     * @return bound handle
     */
    public VerifiedClassCheck warpSourceClass() {
        return table.requireClassCheck("cubism.editor-model.warp-source.class");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.warp-source.col}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite warpSourceCol() {
        return table.requireMethod("cubism.editor-model.warp-source.col");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.warp-source.quad-transform}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite warpSourceQuadTransform() {
        return table.requireMethod("cubism.editor-model.warp-source.quad-transform");
    }

    /**
     * Returns the lazily bound handle for {@code cubism.editor-model.warp-source.row}.
     *
     * @return bound handle
     */
    public VerifiedMethodCallSite warpSourceRow() {
        return table.requireMethod("cubism.editor-model.warp-source.row");
    }
}
