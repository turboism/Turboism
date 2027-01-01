package dev.turboism.adapter.cubism.command.export;

import dev.turboism.core.reflect.HostHandleBinder;
import dev.turboism.core.runtime.work.FatalErrors;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Orchestrator for decomposed, modal-free model part-package import under a single native
 * {@code GroupUndo} transaction with fail-fast rollback and preflight validation.
 */
public final class VerifiedPartPackageImportOrchestrator {

    /** Execution outcome of {@link #executeModalFreeImport}. */
    public enum ImportOutcome {
        /** Import completed and committed its single {@code GroupUndo} transaction. */
        EXECUTED,
        /** Import was rejected before mutating model state. */
        REJECTED,
        /** Active editor or model state was invalid for import. */
        INVALID_STATE,
        /** Import failed during execution and rolled back its {@code GroupUndo} transaction. */
        FAILED
    }

    private static final Method COLLECTION_ADD_METHOD =
            HostHandleBinder.findMethod(Collection.class, "add", Object.class);

    private final Map<VerifiedMemberResolver, GeneratedPartPackageImportCallSites> callSitesByResolver =
            new WeakHashMap<>();

    /** Creates a new modal-free part-package import orchestrator. */
    public VerifiedPartPackageImportOrchestrator() {}

    private synchronized GeneratedPartPackageImportCallSites callSites(final VerifiedMemberResolver resolver) {
        return callSitesByResolver.computeIfAbsent(
                Objects.requireNonNull(resolver, "resolver"), GeneratedPartPackageImportCallSites::bind);
    }

    /**
     * Executes a decomposed, modal-free part-package import inside a single native
     * {@code GroupUndo} transaction on the Swing EDT.
     *
     * @param resolver verified host member resolver for binding part-package call sites
     * @param app active Cubism application instance
     * @param editMode active {@code CModelingEditMode_Main} instance
     * @param modelSource active {@code CModelSource} instance
     * @param exportData deserialized {@code PartExportData} payload
     * @param clipboardContext native clipboard context instance
     * @param companion {@code PartExportData} companion instance
     * @param explicitTargetParent optional explicit parent {@code CPartSource}, or {@code null}
     * @param undoLabel label passed to {@code beginEdit}
     * @param hasSelectionSelectors whether native selection selectors are available
     * @param hasAliasSelectors whether {@code 5.3.00+} {@code CAliasSource} selectors are available
     * @return outcome describing whether the import executed, was rejected, had invalid state, or rolled back
     */
    public ImportOutcome executeModalFreeImport(
            final VerifiedMemberResolver resolver,
            final Object app,
            final Object editMode,
            final Object modelSource,
            final Object exportData,
            final Object clipboardContext,
            final Object companion,
            final Object explicitTargetParent,
            final String undoLabel,
            final boolean hasSelectionSelectors,
            final boolean hasAliasSelectors) {
        final GeneratedPartPackageImportCallSites sites = callSites(resolver);
        if (Boolean.TRUE.equals(sites.filePartPackageDataIsConsumed().invoke(exportData))) {
            return ImportOutcome.REJECTED;
        }
        final Object model = sites.filePartPackageEditModeCurrentModel().invoke(editMode);
        if (model == null) {
            return ImportOutcome.INVALID_STATE;
        }
        sites.filePartPackageDataSetConsumed().invoke(exportData, Boolean.TRUE);
        final Object idRemapper = sites.newFilePartPackageRemapperCreate().construct(model, exportData);
        if (idRemapper == null) {
            return ImportOutcome.FAILED;
        }
        final Object groupUndo = sites.filePartPackageEditModeBeginEdit().invoke(editMode, undoLabel);
        if (groupUndo == null) {
            return ImportOutcome.FAILED;
        }
        try {
            final InsertionTarget target =
                    resolveInsertionTarget(sites, editMode, modelSource, explicitTargetParent, hasSelectionSelectors);
            sites.filePartPackageCompanionImportBrushes()
                    .invoke(companion, exportData, modelSource, editMode, groupUndo);

            final Map<?, ?> parentDeformerMap = asMap(sites.filePartPackageCompanionCollectParentDeformers()
                    .invoke(companion, model, exportData, clipboardContext));
            final Map<?, ?> parentPartMap = asMap(sites.filePartPackageCompanionCollectParentParts()
                    .invoke(companion, model, exportData, clipboardContext));

            remapPartPackageReferences(
                    sites, model, modelSource, exportData, idRemapper, clipboardContext, hasAliasSelectors);

            final Object deformerGuidCompanion =
                    sites.filePartPackageDeformerGuidCompanionStaticField().readStatic();
            final Object noDeformerGuid = deformerGuidCompanion == null
                    ? null
                    : sites.filePartPackageDeformerGuidNone().invoke(deformerGuidCompanion);
            for (Map.Entry<?, ?> entry : parentDeformerMap.entrySet()) {
                final Object obj = entry.getKey();
                if (obj == null) continue;
                final Object deformer = entry.getValue();
                final Object targetDeformerGuid =
                        deformer != null ? sites.fileObjectGetGuid().invoke(deformer) : noDeformerGuid;
                sites.filePartPackageObjectSetTargetDeformerGuid()
                        .invoke(obj, targetDeformerGuid != null ? targetDeformerGuid : noDeformerGuid);
            }
            for (Map.Entry<?, ?> entry : parentPartMap.entrySet()) {
                final Object obj = entry.getKey();
                if (obj == null) continue;
                sites.filePartPackageObjectSetParent().invoke(obj, entry.getValue());
            }

            final Object modelHandler = sites.fileModelHandler().invoke(modelSource);
            final Object idTable = sites.fileModelHandlerIdTable().invoke(modelHandler);
            sites.filePartPackageCompanionImportParamGroups()
                    .invoke(companion, exportData, modelSource, clipboardContext, idTable, groupUndo);
            final List<?> newParams = asList(sites.filePartPackageCompanionImportParams()
                    .invoke(companion, exportData, modelSource, idTable, clipboardContext, groupUndo));

            final Object insertedObjects = insertObjectsAndRebuildAtlases(
                    sites,
                    companion,
                    modelSource,
                    editMode,
                    exportData,
                    target.parentPart(),
                    target.insertIndex(),
                    groupUndo);

            final Object morphRefresh =
                    sites.newFilePartPackageMorphTargetRefreshCreate().construct(modelSource);
            sites.filePartPackageMorphTargetRefreshRun().invoke(morphRefresh);

            sites.filePartPackageCompanionInsertTargetDeformers()
                    .invoke(companion, exportData, modelSource, target.parentPart(), target.insertIndex(), groupUndo);
            sites.filePartPackageModelReinit().invoke(model);

            sites.filePartPackageCompanionWrapRootDeformer()
                    .invoke(
                            companion,
                            insertedObjects,
                            model,
                            modelSource,
                            idTable,
                            groupUndo,
                            target.parentPart(),
                            target.insertIndex(),
                            exportData,
                            clipboardContext);
            sites.filePartPackageModelReinit().invoke(model);

            final Object deformerUndo = sites.filePartPackageModelHandlerApplyDeformersStatic()
                    .invokeStatic(
                            modelHandler,
                            sites.filePartPackageDataTargetDeformers().invoke(exportData),
                            model,
                            Boolean.FALSE,
                            4,
                            null);
            if (deformerUndo != null) {
                sites.filePartPackageGroupUndoPlusAssign().invoke(groupUndo, deformerUndo);
            }

            final Object paramSet = sites.filePartPackageModelParameterSet().invoke(model);
            for (Object param : newParams) {
                final Object paramGuid = sites.filePartPackageParamGetGuid().invoke(param);
                final Object paramUndo = sites.filePartPackageModelHandlerApplyParam()
                        .invoke(modelHandler, paramGuid, paramSet, Boolean.TRUE);
                if (paramUndo != null) {
                    sites.filePartPackageGroupUndoPlusAssign().invoke(groupUndo, paramUndo);
                }
            }

            final Object textureManager =
                    sites.filePartPackageModelSourceTextureManager().invoke(modelSource);
            sites.filePartPackageTextureManagerSwitchToModelImage().invoke(textureManager);

            final Object morphValidate =
                    sites.newFilePartPackageMorphTargetValidateCreate().construct(modelSource);
            sites.filePartPackageMorphTargetValidateRun().invoke(morphValidate);

            sites.filePartPackageModelSourceSetup().invoke(modelSource);
            sites.filePartPackageModelSourceUpdateInstances().invoke(modelSource);

            sites.filePartPackageEditModeEndEdit().invoke(editMode, Boolean.FALSE, null);
            sites.filePartPackageAppResetTextureInput().invoke(app);
            return ImportOutcome.EXECUTED;
        } catch (Throwable failure) {
            FatalErrors.rethrowIfFatal(failure);
            rollbackImportEdit(sites, editMode, groupUndo);
            return ImportOutcome.FAILED;
        }
    }

    /**
     * Checks whether any {@code CArtMeshSource} in {@code exportData} references a missing
     * {@code CModelImageGuid} absent from both the package and target model texture manager.
     *
     * @param resolver verified host member resolver for binding part-package call sites
     * @param modelSource active {@code CModelSource} instance
     * @param exportData deserialized {@code PartExportData} payload
     * @return {@code true} if at least one ArtMesh is missing a resolvable model image binding
     */
    public boolean hasMissingArtMeshImageBinding(
            final VerifiedMemberResolver resolver, final Object modelSource, final Object exportData) {
        final GeneratedPartPackageImportCallSites sites = callSites(resolver);
        final List<?> copyObjects =
                asList(sites.filePartPackageDataCopyObjects().invoke(exportData));
        final Object textureManager =
                sites.filePartPackageModelSourceTextureManager().invoke(modelSource);
        final Map<?, ?> pkgModelImages =
                asMap(sites.filePartPackageDataModelImages().invoke(exportData));
        for (Object obj : copyObjects) {
            if (!sites.filePartPackageArtMeshSourceClass().isInstance(obj)) continue;
            final Object imgGuid = resolveArtMeshModelImageGuid(sites, obj);
            if (imgGuid == null) {
                return true;
            }
            final Object pkgImg = pkgModelImages.get(imgGuid);
            final Object targetImg = textureManager != null
                    ? sites.filePartPackageTextureManagerGetModelImage().invoke(textureManager, imgGuid)
                    : null;
            if (pkgImg == null && targetImg == null) {
                return true;
            }
        }
        return false;
    }

    /**
     * Checks whether importing {@code exportData} would collide with existing Part, Parameter,
     * ArtMesh, or Deformer IDs in {@code modelSource}.
     *
     * @param resolver verified host member resolver for binding part-package call sites
     * @param modelSource active {@code CModelSource} instance
     * @param exportData deserialized {@code PartExportData} payload
     * @return {@code true} if any incoming ID conflicts with the target model
     */
    public boolean hasPartPackageIdConflict(
            final VerifiedMemberResolver resolver, final Object modelSource, final Object exportData) {
        final GeneratedPartPackageImportCallSites sites = callSites(resolver);
        final HashSet<String> existingPartIds = new HashSet<>();
        final HashSet<String> existingArtMeshIds = new HashSet<>();
        final HashSet<String> existingDeformerIds = new HashSet<>();

        for (Object obj : asList(sites.fileModelAllObjects().invoke(modelSource))) {
            final Object id = sites.fileObjectGetId().invoke(obj);
            if (id == null) continue;
            final String idStr = id.toString();
            if (sites.filePartPackagePartSourceClass().isInstance(obj)) {
                existingPartIds.add(idStr);
            } else if (sites.filePartPackageArtMeshSourceClass().isInstance(obj)) {
                existingArtMeshIds.add(idStr);
            } else if (sites.filePartPackageDeformerSourceClass().isInstance(obj)) {
                existingDeformerIds.add(idStr);
            }
        }
        for (Object part : asList(sites.fileModelAllParts().invoke(modelSource))) {
            final Object id = sites.fileObjectGetId().invoke(part);
            if (id != null) existingPartIds.add(id.toString());
        }

        for (Object obj : asList(sites.filePartPackageDataCopyObjects().invoke(exportData))) {
            final Object id = sites.fileObjectGetId().invoke(obj);
            if (id == null) continue;
            final String idStr = id.toString();
            if (sites.filePartPackagePartSourceClass().isInstance(obj) && existingPartIds.contains(idStr)) {
                return true;
            }
            if (sites.filePartPackageArtMeshSourceClass().isInstance(obj) && existingArtMeshIds.contains(idStr)) {
                return true;
            }
            if (sites.filePartPackageDeformerSourceClass().isInstance(obj) && existingDeformerIds.contains(idStr)) {
                return true;
            }
        }
        for (Object deformer : asList(sites.filePartPackageDataTargetDeformers().invoke(exportData))) {
            final Object id = sites.fileObjectGetId().invoke(deformer);
            if (id != null && existingDeformerIds.contains(id.toString())) {
                return true;
            }
        }

        final HashSet<String> existingParamIds = new HashSet<>();
        for (Object param : asList(sites.fileModelAllParameters().invoke(modelSource))) {
            final Object id = sites.fileParamGetId().invoke(param);
            if (id != null) existingParamIds.add(id.toString());
        }
        final LinkedHashSet<String> incomingParams = new LinkedHashSet<>();
        collectParameterIds(
                sites, asList(sites.filePartPackageDataParamsCopied().invoke(exportData)), incomingParams);
        collectParameterIds(
                sites, asList(sites.filePartPackageDataParamsDeformers().invoke(exportData)), incomingParams);
        for (String paramId : incomingParams) {
            if (existingParamIds.contains(paramId)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Copies a host selection collection, iterable, or array into a stable Java list.
     *
     * @param selected raw host selection object
     * @return snapshot list, or {@code null} if {@code selected} has an unsupported container type
     */
    public static List<Object> snapshotSelection(final Object selected) {
        if (selected == null) {
            return List.of();
        }
        if (selected instanceof Collection<?> collection) {
            return new ArrayList<>(collection);
        }
        if (selected instanceof Iterable<?> iterable) {
            final List<Object> copy = new ArrayList<>();
            for (Object item : iterable) {
                copy.add(item);
            }
            return copy;
        }
        if (selected instanceof Object[] array) {
            final List<Object> copy = new ArrayList<>(array.length);
            for (Object item : array) {
                copy.add(item);
            }
            return copy;
        }
        return null;
    }

    private record InsertionTarget(Object parentPart, int insertIndex) {}

    private InsertionTarget resolveInsertionTarget(
            final GeneratedPartPackageImportCallSites sites,
            final Object editMode,
            final Object modelSource,
            final Object explicitTargetParent,
            final boolean hasSelectionSelectors) {
        if (explicitTargetParent != null) {
            return new InsertionTarget(explicitTargetParent, 0);
        }
        Object firstSelected = null;
        if (hasSelectionSelectors) {
            final Object selector = sites.filePartPackageEditModeSelector().invoke(editMode);
            if (selector != null) {
                final List<Object> selected = snapshotSelection(
                        sites.filePartPackageSelectorSelectedObjects().invoke(selector));
                if (selected != null && !selected.isEmpty()) {
                    firstSelected = selected.get(0);
                }
            }
        }
        Object parentPart = null;
        if (firstSelected != null) {
            if (sites.filePartPackagePartSourceClass().isInstance(firstSelected)) {
                parentPart = firstSelected;
            } else {
                parentPart = sites.filePartPackageObjectGetParent().invoke(firstSelected);
            }
        }
        if (parentPart == null) {
            parentPart = sites.fileModelRootPart().invoke(modelSource);
        }
        final Object selectedGuid =
                firstSelected != null ? sites.fileObjectGetGuid().invoke(firstSelected) : null;
        final Object rawIndex = sites.filePartPackagePartIndexOf().invoke(parentPart, selectedGuid);
        final int insertIndex = rawIndex instanceof Number n ? Math.max(0, n.intValue()) : 0;
        return new InsertionTarget(parentPart, insertIndex);
    }

    private void rollbackImportEdit(
            final GeneratedPartPackageImportCallSites sites, final Object editMode, final Object groupUndo) {
        try {
            sites.filePartPackageGroupUndoUndo().invoke(groupUndo);
        } catch (RuntimeException ignored) {
            // Continue to cancel editMode transaction even if partial undo throws.
        }
        try {
            sites.filePartPackageEditModeEndEdit().invoke(editMode, Boolean.TRUE, null);
        } catch (RuntimeException ignored) {
            // Best-effort edit cancellation.
        }
    }

    private void remapPartPackageReferences(
            final GeneratedPartPackageImportCallSites sites,
            final Object model,
            final Object modelSource,
            final Object exportData,
            final Object idRemapper,
            final Object clipboardContext,
            final boolean hasAliasSelectors) {
        final Object modelHandler = sites.fileModelHandler().invoke(modelSource);
        final Object existingIdTable = sites.fileModelHandlerIdTable().invoke(modelHandler);
        final Object combinedIdTable = sites.fileModelHandlerIdTable().invoke(modelHandler);

        final List<?> copyObjects =
                asList(sites.filePartPackageDataCopyObjects().invoke(exportData));
        final List<?> targetDeformers =
                asList(sites.filePartPackageDataTargetDeformers().invoke(exportData));

        for (Object obj : copyObjects) {
            final Object id = sites.fileObjectGetId().invoke(obj);
            if (id != null) {
                sites.filePartPackageIdTableAdd().invoke(combinedIdTable, id);
            }
        }
        for (Object deformer : targetDeformers) {
            final Object id = sites.fileObjectGetId().invoke(deformer);
            if (id != null) {
                sites.filePartPackageIdTableAdd().invoke(combinedIdTable, id);
            }
        }

        final Set<Object> existingGuids = new HashSet<>();
        final Set<String> existingLocalNames = new HashSet<>();
        for (Object obj : asList(sites.fileModelAllObjects().invoke(modelSource))) {
            final Object guid = sites.fileObjectGetGuid().invoke(obj);
            if (guid != null) existingGuids.add(guid);
            final Object localName = sites.filePartPackageObjectGetLocalName().invoke(obj);
            if (localName instanceof String name) existingLocalNames.add(name);
        }
        for (Object param : asList(sites.fileModelAllParameters().invoke(modelSource))) {
            final Object guid = sites.filePartPackageParamGetGuid().invoke(param);
            if (guid != null) existingGuids.add(guid);
        }
        for (Object artPath :
                asList(sites.filePartPackageModelSourceAllArtPaths().invoke(modelSource))) {
            final Object defaultForm =
                    sites.filePartPackageArtPathDefaultKeyform().invoke(artPath);
            if (defaultForm == null) continue;
            for (Object pt : asList(sites.filePartPackageArtPathFormPositions().invoke(defaultForm))) {
                final Object ptGuid = sites.filePartPackageArtPathPointGetId().invoke(pt);
                if (ptGuid != null) existingGuids.add(ptGuid);
            }
        }

        int targetSeq = 0;
        for (Object deformer : targetDeformers) {
            sites.filePartPackageClipboardCtxBegin().invoke(clipboardContext, deformer);
            final Object oldId = sites.fileObjectGetId().invoke(deformer);
            final Object tempId = sites.newFilePartPackageDeformerIdCreate()
                    .construct("TargetDeformer_" + (targetSeq++) + "_" + System.nanoTime());
            sites.filePartPackageDeformerSetId().invoke(deformer, tempId);
            sites.filePartPackageRemapperRecordId()
                    .invoke(idRemapper, oldId, sites.fileObjectGetId().invoke(deformer));
            sites.filePartPackageClipboardCtxEnd().invoke(clipboardContext, deformer, "target deformer id conversion");
        }
        for (Object deformer : targetDeformers) {
            final Object oldGuid = sites.fileObjectGetGuid().invoke(deformer);
            if (existingGuids.contains(oldGuid)) {
                sites.filePartPackageClipboardCtxBegin().invoke(clipboardContext, deformer);
                final Object newGuid =
                        sites.newFilePartPackageDeformerGuidCreate().construct();
                sites.filePartPackageDeformerSetGuid().invoke(deformer, newGuid);
                sites.filePartPackageRemapperRecordGuid()
                        .invoke(idRemapper, oldGuid, sites.fileObjectGetGuid().invoke(deformer));
                sites.filePartPackageClipboardCtxEnd()
                        .invoke(clipboardContext, deformer, "target deformer guid conversion");
            }
        }

        for (Object obj : copyObjects) {
            final Object oldId = sites.fileObjectGetId().invoke(obj);
            if (Boolean.TRUE.equals(sites.filePartPackageIdTableContains().invoke(existingIdTable, oldId))) {
                sites.filePartPackageClipboardCtxBegin().invoke(clipboardContext, obj);
                final Object uniqueId = sites.filePartPackageIdTableCreateUniqueStatic()
                        .invokeStatic(combinedIdTable, oldId, Boolean.FALSE, null, 6, null);
                sites.filePartPackageRemapperApplyId().invoke(idRemapper, obj, uniqueId);
                sites.filePartPackageClipboardCtxEnd().invoke(clipboardContext, obj, "copy object id conversion");
            }
        }
        for (Object obj : copyObjects) {
            final Object oldGuid = sites.fileObjectGetGuid().invoke(obj);
            if (existingGuids.contains(oldGuid)) {
                sites.filePartPackageClipboardCtxBegin().invoke(clipboardContext, obj);
                sites.filePartPackageRemapperRegenerateGuid().invoke(idRemapper, obj);
                sites.filePartPackageClipboardCtxEnd().invoke(clipboardContext, obj, "copy object guid conversion");
            }
        }

        for (Object obj : copyObjects) {
            final Object rawName = sites.filePartPackageObjectGetLocalName().invoke(obj);
            if (rawName instanceof String localName && existingLocalNames.contains(localName)) {
                final String uniqueName = deduplicateLocalName(localName, existingLocalNames);
                sites.filePartPackageObjectSetLocalName().invoke(obj, uniqueName);
                existingLocalNames.add(uniqueName);
            }
        }

        final Map<?, ?> guidMap = asMap(sites.filePartPackageRemapperGuidMap().invoke(idRemapper));

        // ArtPath control point GUID remapping and ArtPath-to-ArtMesh binding remapping.
        for (Object obj : copyObjects) {
            if (!sites.filePartPackageArtPathSourceClass().isInstance(obj)) continue;
            final HashMap<Object, Object> pointGuidMap = new HashMap<>();
            for (Object form : asList(sites.filePartPackageArtPathKeyforms().invoke(obj))) {
                for (Object pt :
                        asList(sites.filePartPackageArtPathFormPositions().invoke(form))) {
                    final Object ptGuid =
                            sites.filePartPackageArtPathPointGetId().invoke(pt);
                    if (existingGuids.contains(ptGuid)) {
                        Object mappedPtGuid = pointGuidMap.get(ptGuid);
                        if (mappedPtGuid == null) {
                            final Object ownerGuid =
                                    sites.filePartPackageArtPathPointGetOwner().invoke(pt);
                            final Object mappedOwner = guidMap.get(ownerGuid);
                            if (!sites.filePartPackageDrawableGuidClass().isInstance(mappedOwner)) {
                                throw new IllegalStateException("Unmapped ArtPath point owner GUID");
                            }
                            sites.filePartPackageArtPathPointSetOwner().invoke(pt, mappedOwner);
                            mappedPtGuid = sites.newFilePartPackageArtPathPointGuidCreate()
                                    .construct();
                            pointGuidMap.put(ptGuid, mappedPtGuid);
                        }
                        sites.filePartPackageArtPathPointSetId().invoke(pt, mappedPtGuid);
                    }
                }
            }
            for (Object ext : asList(sites.filePartPackageObjectGetExtensions().invoke(obj))) {
                if (sites.filePartPackageArtPathBindingExtensionClass().isInstance(ext)) {
                    final Map<?, ?> bindingMap =
                            asMap(sites.filePartPackageArtPathBindingMap().invoke(ext));
                    final Map<Object, Object> snapshot = new LinkedHashMap<>(bindingMap);
                    bindingMap.clear();
                    final Object remapperFn = sites.newFilePartPackageArtPathBindingRemapperCreate()
                            .construct(pointGuidMap, idRemapper, model, ext);
                    for (Map.Entry<Object, Object> entry : snapshot.entrySet()) {
                        sites.filePartPackageArtPathBindingRemapperApply()
                                .invoke(remapperFn, entry.getKey(), entry.getValue());
                    }
                    break;
                }
            }
        }

        final Set<Object> packageGuids = new HashSet<>();
        for (Object obj : copyObjects) {
            final Object guid = sites.fileObjectGetGuid().invoke(obj);
            if (guid != null) packageGuids.add(guid);
        }

        // Clipping mask GUID remapping (fail-fast: never swallow exceptions).
        for (Object obj : copyObjects) {
            if (!sites.filePartPackageDrawableSourceClass().isInstance(obj)) continue;
            final Object rawClipList = sites.filePartPackageDrawableClipGuids().invoke(obj);
            if (!(rawClipList instanceof List<?> clipList)) continue;
            final List<Object> remapped = new ArrayList<>(clipList.size());
            for (Object clipGuid : clipList) {
                final Object mapped = guidMap.get(clipGuid);
                if (mapped != null) {
                    if (sites.filePartPackageDrawableGuidClass().isInstance(mapped)) {
                        remapped.add(mapped);
                    }
                } else if (packageGuids.contains(clipGuid)) {
                    remapped.add(clipGuid);
                } else if (sites.filePartPackageArtMeshSourceClass().isInstance(obj)) {
                    final Object matched = findMatchingControllableGuid(
                            sites,
                            asList(sites.filePartPackageModelAllArtMeshes().invoke(model)),
                            clipGuid);
                    if (matched != null) remapped.add(matched);
                } else if (sites.filePartPackageArtPathSourceClass().isInstance(obj)) {
                    final Object matched = findMatchingControllableGuid(
                            sites,
                            asList(sites.filePartPackageModelAllArtPaths().invoke(model)),
                            clipGuid);
                    if (matched != null) remapped.add(matched);
                } else {
                    throw new IllegalStateException("Unsupported drawable type for clipping GUID remapping");
                }
            }
            replaceListElements(clipList, remapped);
        }

        // Glue target ArtMesh GUID remapping (fail-fast: never swallow exceptions).
        for (Object obj : copyObjects) {
            if (!sites.filePartPackageGlueSourceClass().isInstance(obj)) continue;
            final Object targetA = sites.filePartPackageGlueGetTargetA().invoke(obj);
            final Object targetB = sites.filePartPackageGlueGetTargetB().invoke(obj);
            final Object resolvedA = sites.filePartPackageCompanionResolveDrawableGuidStatic()
                    .invokeStatic(idRemapper, exportData, model, targetA);
            final Object resolvedB = sites.filePartPackageCompanionResolveDrawableGuidStatic()
                    .invokeStatic(idRemapper, exportData, model, targetB);
            sites.filePartPackageGlueSetTargetA().invoke(obj, resolvedA);
            sites.filePartPackageGlueSetTargetB().invoke(obj, resolvedB);
        }

        // Controller extension sub-ArtMesh GUID remapping (fail-fast: never swallow exceptions).
        for (Object obj : copyObjects) {
            if (!sites.filePartPackageArtMeshSourceClass().isInstance(obj)) continue;
            for (Object ext : asList(sites.filePartPackageObjectGetExtensions().invoke(obj))) {
                if (!sites.filePartPackageControllerExtensionClass().isInstance(ext)) continue;
                final Object rawSubGuids =
                        sites.filePartPackageControllerSubGuids().invoke(ext);
                if (rawSubGuids instanceof List<?> subGuids) {
                    final List<Object> remapped = new ArrayList<>(subGuids.size());
                    for (Object subGuid : subGuids) {
                        final Object mapped = guidMap.get(subGuid);
                        if (mapped != null) {
                            if (sites.filePartPackageDrawableGuidClass().isInstance(mapped)) {
                                remapped.add(mapped);
                            }
                        } else if (packageGuids.contains(subGuid)) {
                            remapped.add(subGuid);
                        }
                    }
                    replaceListElements(subGuids, remapped);
                }
                sites.filePartPackageControllerSetNeedBind().invoke(ext, Boolean.TRUE);
                break;
            }
        }

        // CAliasSource reference object GUID remapping (5.3.00+, fail-fast: never swallow exceptions).
        if (hasAliasSelectors) {
            List<?> modelAllObjects = null;
            for (Object obj : copyObjects) {
                if (!sites.filePartPackageAliasSourceClass().isInstance(obj)) continue;
                final Object refGuid = sites.filePartPackageAliasGetRefGuid().invoke(obj);
                Object resolvedRef = null;
                if (refGuid != null) {
                    final Object mapped = guidMap.get(refGuid);
                    if (mapped != null) {
                        resolvedRef = mapped;
                    } else if (packageGuids.contains(refGuid)) {
                        resolvedRef = refGuid;
                    } else {
                        if (modelAllObjects == null) {
                            modelAllObjects = asList(
                                    sites.filePartPackageModelAllObjects().invoke(model));
                        }
                        resolvedRef = findMatchingControllableGuid(sites, modelAllObjects, refGuid);
                    }
                }
                sites.filePartPackageAliasSetRefGuid().invoke(obj, resolvedRef);
            }
        }
    }

    private Object insertObjectsAndRebuildAtlases(
            final GeneratedPartPackageImportCallSites sites,
            final Object companion,
            final Object modelSource,
            final Object editMode,
            final Object exportData,
            final Object targetParentPart,
            final int insertIndex,
            final Object groupUndo) {
        final Object rawCopyObjects = sites.filePartPackageDataCopyObjects().invoke(exportData);
        final List<?> copyObjects = asList(rawCopyObjects);

        for (Object obj : copyObjects) {
            if (sites.filePartPackagePartSourceClass().isInstance(obj)) {
                sites.filePartPackagePartRemoveAllChildren().invoke(obj);
            }
        }
        for (Object obj : copyObjects) {
            sites.filePartPackageObjectSetup().invoke(obj, modelSource);
        }

        final Object insertedObjects =
                sites.newFilePartPackageCarraylistCreate().construct();
        final Set<Object> imagesToRegister = new LinkedHashSet<>();

        final Object doc = sites.filePartPackageEditModeDoc().invoke(editMode);
        final Object docGuid =
                doc != null ? sites.filePartPackageDocFileInstanceGuid().invoke(doc) : null;
        final Object pkgDocGuid = sites.filePartPackageDataFileInstanceGuid().invoke(exportData);
        final boolean sameDocument = docGuid != null && Objects.equals(docGuid, pkgDocGuid);

        final Object textureBinder =
                sites.filePartPackageTextureBinderInstanceStaticField().readStatic();
        final Object textureManager =
                sites.filePartPackageModelSourceTextureManager().invoke(modelSource);
        final Map<?, ?> pkgModelImages =
                asMap(sites.filePartPackageDataModelImages().invoke(exportData));

        for (int i = copyObjects.size() - 1; i >= 0; i--) {
            final Object obj = copyObjects.get(i);
            sites.filePartPackageObjectSetup().invoke(obj, modelSource);
            if (sites.filePartPackageArtMeshSourceClass().isInstance(obj)) {
                if (sameDocument) {
                    sites.filePartPackageTextureBinderApply().invoke(textureBinder, obj, modelSource);
                } else {
                    final Object imgGuid = resolveArtMeshModelImageGuid(sites, obj);
                    if (imgGuid == null) {
                        throw new IllegalStateException("ArtMesh is missing a model image binding");
                    }
                    final Object pkgImg = pkgModelImages.get(imgGuid);
                    final Object targetImg =
                            sites.filePartPackageTextureManagerGetModelImage().invoke(textureManager, imgGuid);
                    if (hasMatchingFirstLayerGuid(sites, targetImg, pkgImg)) {
                        sites.filePartPackageTextureBinderApply().invoke(textureBinder, obj, modelSource);
                    } else if (pkgImg != null) {
                        if (targetImg != null) {
                            sites.filePartPackageDataRemapImageGuidStatic()
                                    .invokeStatic(exportData, imgGuid, null, 2, null);
                        }
                        imagesToRegister.add(pkgImg);
                    } else if (targetImg != null) {
                        sites.filePartPackageTextureBinderApply().invoke(textureBinder, obj, modelSource);
                    } else {
                        throw new IllegalStateException("ArtMesh references a missing model image binding");
                    }
                }
                sites.filePartPackageCompanionInsertObject()
                        .invoke(companion, modelSource, targetParentPart, insertIndex, obj, rawCopyObjects, groupUndo);
                addElement(insertedObjects, obj);
            } else {
                if (sites.filePartPackageArtPathSourceClass().isInstance(obj)) {
                    final Object brushSetting =
                            sites.filePartPackageModelSourceBrushSetting().invoke(modelSource);
                    final Object brushes = sites.filePartPackageDataBrushes().invoke(exportData);
                    sites.filePartPackageBrushSettingReplaceGuid().invoke(brushSetting, brushes, obj);
                    final Object ownerGuid = sites.fileObjectGetGuid().invoke(obj);
                    for (Object form :
                            asList(sites.filePartPackageArtPathKeyforms().invoke(obj))) {
                        for (Object pt : asList(
                                sites.filePartPackageArtPathFormPositions().invoke(form))) {
                            sites.filePartPackageArtPathPointSetOwner().invoke(pt, ownerGuid);
                        }
                    }
                }
                sites.filePartPackageCompanionInsertObject()
                        .invoke(companion, modelSource, targetParentPart, insertIndex, obj, rawCopyObjects, groupUndo);
                addElement(insertedObjects, obj);
            }
        }

        // Group newly registered model images by CModelImageGroup and register them into GroupUndo.
        if (!imagesToRegister.isEmpty()) {
            final Map<Object, List<Object>> byGroup = new LinkedHashMap<>();
            for (Object img : imagesToRegister) {
                final Object group = sites.filePartPackageModelImageGetGroup().invoke(img);
                byGroup.computeIfAbsent(group, k -> new ArrayList<>()).add(img);
            }
            final Object registrar =
                    sites.newFilePartPackageImageGroupRegistrarCreate().construct(groupUndo, modelSource, exportData);
            for (Map.Entry<Object, List<Object>> entry : byGroup.entrySet()) {
                sites.filePartPackageImageGroupRegistrarApply().invoke(registrar, entry.getKey(), entry.getValue());
            }
        }

        // Rebuild texture atlases strictly fail-fast (no swallowed Throwable, no CUB3-2091 modal).
        final Map<?, ?> changedImageGuidMap =
                asMap(sites.filePartPackageDataChangedImageGuidMap().invoke(exportData));
        final List<Object> remappedGuids = new ArrayList<>(imagesToRegister.size());
        for (Object img : imagesToRegister) {
            final Object originalGuid = sites.filePartPackageModelImageGetGuid().invoke(img);
            final Object remapped = changedImageGuidMap.get(originalGuid);
            remappedGuids.add(remapped != null ? remapped : originalGuid);
        }

        final Map<?, ?> textureAtlases =
                asMap(sites.filePartPackageDataTextureAtlases().invoke(exportData));
        final List<Object> nonEmptyAtlases = new ArrayList<>();
        for (Object atlas : textureAtlases.values()) {
            if (atlas == null) continue;
            final Object newAtlasGuid =
                    sites.newFilePartPackageAtlasGuidCreate().construct();
            sites.filePartPackageAtlasSetGuid().invoke(atlas, newAtlasGuid);

            final Object rawEntries = sites.filePartPackageAtlasGetModelImages().invoke(atlas);
            if (rawEntries instanceof Collection<?> entries) {
                final Object entryFilter = sites.newFilePartPackageAtlasEntryFilterCreate()
                        .construct(remappedGuids, exportData, modelSource);
                entries.removeIf(entry -> Boolean.TRUE.equals(
                        sites.filePartPackageAtlasEntryFilterTest().invoke(entryFilter, entry)));
                for (Object entry : entries) {
                    final Object entryGuid =
                            sites.filePartPackageAtlasEntryGetGuid().invoke(entry);
                    final Object mapped = changedImageGuidMap.get(entryGuid);
                    sites.filePartPackageAtlasEntrySetGuid().invoke(entry, mapped != null ? mapped : entryGuid);
                }
                if (!entries.isEmpty()) {
                    nonEmptyAtlases.add(atlas);
                }
            }
        }

        if (!nonEmptyAtlases.isEmpty()) {
            final Object texHandler =
                    sites.filePartPackageTextureManagerGetHandler().invoke(textureManager);
            for (Object atlas : nonEmptyAtlases) {
                sites.filePartPackageAtlasSetup().invoke(atlas, modelSource);
                final Object atlasUndo =
                        sites.filePartPackageTextureHandlerAddAtlasStatic().invokeStatic(texHandler, atlas, 0, 2, null);
                if (atlasUndo != null) {
                    sites.filePartPackageGroupUndoPlusAssign().invoke(groupUndo, atlasUndo);
                }
            }
            sites.filePartPackageTextureHandlerRebuildAtlases().invoke(texHandler);
            sites.filePartPackageTextureHandlerUpdateTextures().invoke(texHandler, Boolean.FALSE);
        }

        return insertedObjects;
    }

    private Object resolveArtMeshModelImageGuid(final GeneratedPartPackageImportCallSites sites, final Object artMesh) {
        final Object ext = sites.filePartPackageArtMeshTextureInputExt().invoke(artMesh);
        if (ext == null) return null;
        final Object modelImageInput =
                sites.filePartPackageTextureInputExtModelImage().invoke(ext);
        if (modelImageInput == null) return null;
        return sites.filePartPackageTextureInputModelImageGuid().invoke(modelImageInput);
    }

    private boolean hasMatchingFirstLayerGuid(
            final GeneratedPartPackageImportCallSites sites, final Object targetImg, final Object pkgImg) {
        if (targetImg == null || pkgImg == null) return false;
        final List<?> targetLayers =
                asList(sites.filePartPackageModelImageLayerInputData().invoke(targetImg));
        final List<?> pkgLayers =
                asList(sites.filePartPackageModelImageLayerInputData().invoke(pkgImg));
        if (targetLayers.isEmpty() || pkgLayers.isEmpty()) return false;
        final Object targetLayer = sites.filePartPackageLayerInputDataGetLayer().invoke(targetLayers.get(0));
        final Object pkgLayer = sites.filePartPackageLayerInputDataGetLayer().invoke(pkgLayers.get(0));
        if (targetLayer == null || pkgLayer == null) return false;
        final Object targetLayerGuid = sites.filePartPackageLayerEntryGetGuid().invoke(targetLayer);
        final Object pkgLayerGuid = sites.filePartPackageLayerEntryGetGuid().invoke(pkgLayer);
        return targetLayerGuid != null && Objects.equals(targetLayerGuid, pkgLayerGuid);
    }

    private Object findMatchingControllableGuid(
            final GeneratedPartPackageImportCallSites sites, final List<?> items, final Object expectedGuid) {
        for (Object item : items) {
            final Object guid = sites.filePartPackageControllableGetGuid().invoke(item);
            if (Objects.equals(guid, expectedGuid)) {
                return guid;
            }
        }
        return null;
    }

    private static void collectParameterIds(
            final GeneratedPartPackageImportCallSites sites, final List<?> params, final Set<String> out) {
        for (Object param : params) {
            final Object id = sites.fileParamGetId().invoke(param);
            if (id != null && !id.toString().isBlank()) {
                out.add(id.toString());
            }
        }
    }

    private static String deduplicateLocalName(final String baseName, final Set<String> existingNames) {
        int suffix = 1;
        String candidate = baseName + "_" + suffix;
        while (existingNames.contains(candidate)) {
            suffix++;
            candidate = baseName + "_" + suffix;
        }
        return candidate;
    }

    private static void addElement(final Object target, final Object item) {
        try {
            HostHandleBinder.invokeMethod(COLLECTION_ADD_METHOD, target, item);
        } catch (InvocationTargetException failure) {
            final Throwable cause = failure.getCause();
            FatalErrors.rethrowIfFatal(cause);
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            throw new IllegalStateException("Failed to append element to host collection", cause);
        } catch (IllegalAccessException failure) {
            throw new IllegalStateException("Failed to access Collection.add", failure);
        }
    }

    private static void replaceListElements(final List<?> target, final List<Object> replacement) {
        target.clear();
        for (Object item : replacement) {
            addElement(target, item);
        }
    }

    private static List<?> asList(final Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    private static Map<?, ?> asMap(final Object value) {
        return value instanceof Map<?, ?> map ? map : Map.of();
    }
}
