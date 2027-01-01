package dev.turboism.adapter.cubism.command;

import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;

import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorModelPartPackageExportOptions;
import dev.turboism.sdk.cubism.command.EditorModelPartPackageImportOptions;
import dev.turboism.sdk.cubism.model.PartId;
import dev.turboism.sdk.cubism.model.PartPackageSummary;
import dev.turboism.ui.host.EdtDispatch;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import javax.xml.stream.XMLInputFactory;
import javax.xml.stream.XMLStreamConstants;
import javax.xml.stream.XMLStreamException;
import javax.xml.stream.XMLStreamReader;

/**
 * Headless runtime operations for the typed {@link dev.turboism.sdk.cubism.command.EditorFileCommand}
 * entries. Every entry enforces {@link EditorFileUsePointGuard}, matches {@code UserFileMode},
 * validates active document state, and resolves verified native selectors before mutating or writing.
 * import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;
 *
 * /** Package-private executor for model part-package export, import, and inspection commands. */
final class VerifiedPartPackageCommandExecutor {

    private final VerifiedEditorFileCommandOperations ops;

    VerifiedPartPackageCommandExecutor(final VerifiedEditorFileCommandOperations ops) {
        this.ops = ops;
    }

    EditorCommandResult exportModelPartPackage(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        if (command.options().isEmpty()
                || !(command.options().get() instanceof EditorModelPartPackageExportOptions options)) {
            return rejected(command);
        }
        if (!hasPartPackageExportSelectors()) {
            return unavailable(command);
        }
        final String expectedExtension = resolvePartPackageExtension();
        if (expectedExtension == null || expectedExtension.isBlank()) {
            return unavailable(command);
        }
        if (!hasExtension(command.file(), expectedExtension)) {
            return rejected(command);
        }
        final Integer hostBuildVersion = resolveHostFormatBuildVersion();
        if (hostBuildVersion == null) {
            return unavailable(command);
        }
        final Object serializer = ops.callSites(ops.resolver)
                .filePartPackageSerializerInstanceStaticField()
                .readStatic();
        final Object compressFast = ops.callSites(ops.resolver)
                .filePartPackageSerializerCompressFastStaticField()
                .readStatic();
        final Object companion = ops.callSites(ops.resolver)
                .filePartPackageDataCompanionStaticField()
                .readStatic();
        if (serializer == null || compressFast == null || companion == null) {
            return unavailable(command);
        }
        final record PartPackageExportStage(EditorCommandResult earlyResult, Object exportData) {}
        final PartPackageExportStage staged = EdtDispatch.call(PART_PACKAGE_EXPORT_LABEL, () -> {
            final Object app = CommandAppInstanceRouting.invokeAppInstance(
                    ops.callSites(ops.resolver), ops.resolver, ops.appInstanceAlias);
            if (app == null) return new PartPackageExportStage(unavailable(command), null);
            final Object editMode = ops.callSites(ops.resolver)
                    .filePartPackageAppCurrentEditMode()
                    .invoke(app);
            if (!ops.callSites(ops.resolver).filePartPackageEditModeMainClass().isInstance(editMode)) {
                return new PartPackageExportStage(invalidState(command), null);
            }
            final Object modelSource = ops.activeModelSource();
            if (modelSource == null) return new PartPackageExportStage(invalidState(command), null);
            final Object rawParts =
                    ops.callSites(ops.resolver).fileModelAllParts().invoke(modelSource);
            if (!(rawParts instanceof List<?> allParts)) return new PartPackageExportStage(failed(command), null);
            final Map<String, Object> partsById = new LinkedHashMap<>();
            for (Object part : allParts) {
                final Object id = ops.callSites(ops.resolver).fileObjectGetId().invoke(part);
                if (id != null) {
                    partsById.put(id.toString(), part);
                }
            }
            final java.util.LinkedHashSet<Object> targets = new java.util.LinkedHashSet<>();
            for (PartId requestedId : options.partIds()) {
                final Object part = partsById.get(requestedId.value());
                if (part == null) {
                    return new PartPackageExportStage(rejected(command), null);
                }
                if (options.includeDescendants()
                        && ops.callSites(ops.resolver)
                                .filePartPackagePartSourceClass()
                                .isInstance(part)) {
                    final Object rawDesc = ops.callSites(ops.resolver)
                            .filePartPackagePartAllDescendants()
                            .invoke(part, Boolean.TRUE);
                    if (rawDesc instanceof List<?> descendants && !descendants.isEmpty()) {
                        targets.addAll(descendants);
                    } else {
                        targets.add(part);
                    }
                } else {
                    targets.add(part);
                }
            }
            if (targets.isEmpty()) {
                return new PartPackageExportStage(rejected(command), null);
            }
            final Object exportData = ops.callSites(ops.resolver)
                    .filePartPackageCompanionExport()
                    .invoke(companion, editMode, modelSource, new ArrayList<>(targets));
            if (exportData == null) {
                return new PartPackageExportStage(failed(command), null);
            }
            return new PartPackageExportStage(null, exportData);
        });
        if (staged.earlyResult() != null) {
            return staged.earlyResult();
        }
        // Serialize, compress, and write the isolated PartExportData snapshot off the Swing EDT.
        try {
            final Object written = ops.callSites(ops.resolver)
                    .filePartPackageSerializerWriteFile()
                    .invoke(
                            serializer,
                            command.file().toFile(),
                            staged.exportData(),
                            Boolean.FALSE,
                            compressFast,
                            null,
                            new HashMap<String, Object>(),
                            Boolean.FALSE,
                            hostBuildVersion);
            return Boolean.TRUE.equals(written) ? executed(command) : failed(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    EditorCommandResult importModelPartPackage(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        final EditorModelPartPackageImportOptions options;
        if (command.options().isPresent()) {
            if (!(command.options().get() instanceof EditorModelPartPackageImportOptions typed)) {
                return rejected(command);
            }
            options = typed;
        } else {
            options = EditorModelPartPackageImportOptions.defaults();
        }
        if (!hasPartPackageImportSelectors()) {
            return unavailable(command);
        }
        if (options.targetParentPartId().isPresent() && !hasPartPackageSelectionSelectors()) {
            return unavailable(command);
        }
        final String expectedExtension = resolvePartPackageExtension();
        if (expectedExtension == null || expectedExtension.isBlank()) {
            return unavailable(command);
        }
        if (!hasExtension(command.file(), expectedExtension)) {
            return rejected(command);
        }
        if (!isReadablePartPackageFile(command.file())) {
            return rejected(command);
        }
        final Integer hostBuildVersion = resolveHostFormatBuildVersion();
        if (hostBuildVersion == null) {
            return unavailable(command);
        }
        final Object serializer = ops.callSites(ops.resolver)
                .filePartPackageSerializerInstanceStaticField()
                .readStatic();
        final Object companion = ops.callSites(ops.resolver)
                .filePartPackageDataCompanionStaticField()
                .readStatic();
        if (serializer == null || companion == null) {
            return unavailable(command);
        }
        // Preflight XML format build version off the EDT before deserialization.
        // Fail closed when the header version is missing/unparseable or strictly newer than the host.
        final long fileBuildVersion = readPartPackageFormatBuildVersion(command.file());
        if (fileBuildVersion < 0L || fileBuildVersion > hostBuildVersion.longValue()) {
            return rejected(command);
        }
        final Object deserialized;
        try {
            // Pass showDialog = false so host deserialization never triggers a modal Swing dialog.
            deserialized = ops.callSites(ops.resolver)
                    .filePartPackageSerializerReadFile()
                    .invoke(
                            serializer,
                            command.file().toFile(),
                            new HashMap<String, Object>(),
                            hostBuildVersion,
                            Boolean.FALSE);
        } catch (RuntimeException failure) {
            return failed(command);
        }
        if (!ops.callSites(ops.resolver).filePartPackageDataClass().isInstance(deserialized)) {
            return rejected(command);
        }
        return EdtDispatch.call(PART_PACKAGE_IMPORT_LABEL, () -> {
            final Object app = CommandAppInstanceRouting.invokeAppInstance(
                    ops.callSites(ops.resolver), ops.resolver, ops.appInstanceAlias);
            if (app == null) return unavailable(command);
            final Object editMode = ops.callSites(ops.resolver)
                    .filePartPackageAppCurrentEditMode()
                    .invoke(app);
            if (!ops.callSites(ops.resolver).filePartPackageEditModeMainClass().isInstance(editMode)) {
                return invalidState(command);
            }
            final Object modelSource = ops.activeModelSource();
            if (modelSource == null) return invalidState(command);
            if (options.conflictPolicy() == EditorModelPartPackageImportOptions.ConflictPolicy.FAIL_ON_ID_CONFLICT
                    && hasPartPackageIdConflict(modelSource, deserialized)) {
                return rejected(command);
            }
            if (hasMissingArtMeshImageBinding(editMode, modelSource, deserialized)) {
                return rejected(command);
            }
            Object targetParentPart = null;
            if (options.targetParentPartId().isPresent()) {
                targetParentPart = findPartById(
                        modelSource, options.targetParentPartId().get().value());
                if (targetParentPart == null) {
                    return rejected(command);
                }
            }
            final Object clipboardContext = ops.callSites(ops.resolver)
                    .newFilePartPackageClipboardContextCreate()
                    .construct();
            if (clipboardContext == null) {
                return failed(command);
            }
            Object selector = null;
            List<Object> priorSelection = null;
            if (targetParentPart != null) {
                if (!hasPartPackageSelectionSelectors()) {
                    return unavailable(command);
                }
                selector = ops.callSites(ops.resolver)
                        .filePartPackageEditModeSelector()
                        .invoke(editMode);
                if (selector == null) {
                    return failed(command);
                }
                final Object selected = ops.callSites(ops.resolver)
                        .filePartPackageSelectorSelectedObjects()
                        .invoke(selector);
                priorSelection = snapshotSelection(selected);
                if (priorSelection == null) {
                    return failed(command);
                }
                ops.callSites(ops.resolver).filePartPackageSelectorClear().invoke(selector);
                ops.callSites(ops.resolver).filePartPackageSelectorAdd().invoke(selector, targetParentPart, 0);
            }
            try {
                return executeModalFreePartPackageImport(
                        command,
                        app,
                        editMode,
                        modelSource,
                        deserialized,
                        clipboardContext,
                        companion,
                        targetParentPart);
            } finally {
                if (selector != null && priorSelection != null) {
                    try {
                        ops.callSites(ops.resolver)
                                .filePartPackageSelectorClear()
                                .invoke(selector);
                        for (Object item : priorSelection) {
                            ops.callSites(ops.resolver)
                                    .filePartPackageSelectorAdd()
                                    .invoke(selector, item, 0);
                        }
                    } catch (RuntimeException ignored) {
                        // Best-effort selection restoration after native import.
                    }
                }
            }
        });
    }

    private EditorCommandResult executeModalFreePartPackageImport(
            final ResolvedEditorFileCommand command,
            final Object app,
            final Object editMode,
            final Object modelSource,
            final Object exportData,
            final Object clipboardContext,
            final Object companion,
            final Object explicitTargetParent) {
        final GeneratedCommandCallSites sites = ops.callSites(ops.resolver);
        if (Boolean.TRUE.equals(sites.filePartPackageDataIsConsumed().invoke(exportData))) {
            return rejected(command);
        }
        final Object model = sites.filePartPackageEditModeCurrentModel().invoke(editMode);
        if (model == null) {
            return invalidState(command);
        }
        sites.filePartPackageDataSetConsumed().invoke(exportData, Boolean.TRUE);
        final Object idRemapper = sites.newFilePartPackageRemapperCreate().construct(model, exportData);
        if (idRemapper == null) {
            return failed(command);
        }
        final Object groupUndo = sites.filePartPackageEditModeBeginEdit().invoke(editMode, PART_PACKAGE_IMPORT_LABEL);
        if (groupUndo == null) {
            return failed(command);
        }
        try {
            final InsertionTarget target = resolveInsertionTarget(sites, editMode, modelSource, explicitTargetParent);
            sites.filePartPackageCompanionImportBrushes()
                    .invoke(companion, exportData, modelSource, editMode, groupUndo);

            final Map<?, ?> parentDeformerMap = asMap(sites.filePartPackageCompanionCollectParentDeformers()
                    .invoke(companion, model, exportData, clipboardContext));
            final Map<?, ?> parentPartMap = asMap(sites.filePartPackageCompanionCollectParentParts()
                    .invoke(companion, model, exportData, clipboardContext));

            remapPartPackageReferences(sites, model, modelSource, exportData, idRemapper, clipboardContext);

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
            return executed(command);
        } catch (Throwable failure) {
            rollbackImportEdit(sites, editMode, groupUndo);
            if (failure instanceof VirtualMachineError vmError) {
                throw vmError;
            }
            return failed(command);
        }
    }

    private record InsertionTarget(Object parentPart, int insertIndex) {}

    private InsertionTarget resolveInsertionTarget(
            final GeneratedCommandCallSites sites,
            final Object editMode,
            final Object modelSource,
            final Object explicitTargetParent) {
        if (explicitTargetParent != null) {
            return new InsertionTarget(explicitTargetParent, 0);
        }
        Object firstSelected = null;
        if (hasPartPackageSelectionSelectors()) {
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
            final GeneratedCommandCallSites sites, final Object editMode, final Object groupUndo) {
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
            final GeneratedCommandCallSites sites,
            final Object model,
            final Object modelSource,
            final Object exportData,
            final Object idRemapper,
            final Object clipboardContext) {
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
            @SuppressWarnings("unchecked")
            final List<Object> mutableClipList = (List<Object>) clipList;
            mutableClipList.clear();
            mutableClipList.addAll(remapped);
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
                    @SuppressWarnings("unchecked")
                    final List<Object> mutableSubGuids = (List<Object>) subGuids;
                    mutableSubGuids.clear();
                    mutableSubGuids.addAll(remapped);
                }
                sites.filePartPackageControllerSetNeedBind().invoke(ext, Boolean.TRUE);
                break;
            }
        }

        // CAliasSource reference object GUID remapping (5.3.00+, fail-fast: never swallow exceptions).
        if (hasPartPackageAliasSelectors()) {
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
            final GeneratedCommandCallSites sites,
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
        @SuppressWarnings("unchecked")
        final Collection<Object> insertedCollection = (Collection<Object>) insertedObjects;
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
                insertedCollection.add(obj);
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
                insertedCollection.add(obj);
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

    private Object resolveArtMeshModelImageGuid(final GeneratedCommandCallSites sites, final Object artMesh) {
        final Object ext = sites.filePartPackageArtMeshTextureInputExt().invoke(artMesh);
        if (ext == null) return null;
        final Object modelImageInput =
                sites.filePartPackageTextureInputExtModelImage().invoke(ext);
        if (modelImageInput == null) return null;
        return sites.filePartPackageTextureInputModelImageGuid().invoke(modelImageInput);
    }

    private boolean hasMatchingFirstLayerGuid(
            final GeneratedCommandCallSites sites, final Object targetImg, final Object pkgImg) {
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
            final GeneratedCommandCallSites sites, final List<?> items, final Object expectedGuid) {
        for (Object item : items) {
            final Object guid = sites.filePartPackageControllableGetGuid().invoke(item);
            if (Objects.equals(guid, expectedGuid)) {
                return guid;
            }
        }
        return null;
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

    private boolean hasMissingArtMeshImageBinding(
            final Object editMode, final Object modelSource, final Object exportData) {
        final GeneratedCommandCallSites sites = ops.callSites(ops.resolver);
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
     * Performs a read-only, modal-free preflight inspection of a {@code .cmp3} part package file.
     *
     * @param file path to the authorized {@code .cmp3} file
     * @return preflight summary containing format build compatibility and packaged asset counts
     */
    PartPackageSummary inspectModelPartPackage(final Path file) {
        Objects.requireNonNull(file, "file");
        if (!hasPartPackageInspectSelectors()) {
            throw new UnsupportedOperationException("Part package inspection selectors are unavailable.");
        }
        final String expectedExtension = resolvePartPackageExtension();
        if (expectedExtension == null || expectedExtension.isBlank()) {
            throw new UnsupportedOperationException("Part package extension selector is unavailable.");
        }
        if (!hasExtension(file, expectedExtension)) {
            throw new IllegalArgumentException("Expected ." + expectedExtension + " part package file.");
        }
        if (!isReadablePartPackageFile(file)) {
            throw new IllegalArgumentException(
                    "Part package file is missing, unreadable, empty, or exceeds size limit.");
        }
        final Integer hostBuildVersion = resolveHostFormatBuildVersion();
        if (hostBuildVersion == null) {
            throw new UnsupportedOperationException("Host format build version is unavailable.");
        }
        final Object serializer = ops.callSites(ops.resolver)
                .filePartPackageSerializerInstanceStaticField()
                .readStatic();
        if (serializer == null) {
            throw new UnsupportedOperationException("Part package serializer instance is unavailable.");
        }
        final long fileBuildVersion = readPartPackageFormatBuildVersion(file);
        final boolean compatible = fileBuildVersion >= 0L && fileBuildVersion <= hostBuildVersion.longValue();
        if (!compatible) {
            return new PartPackageSummary(
                    fileBuildVersion, hostBuildVersion, false, 0, 0, 0, 0, 0, 0, 0, 0, List.of(), List.of());
        }
        final Object deserialized = ops.callSites(ops.resolver)
                .filePartPackageSerializerReadFile()
                .invoke(serializer, file.toFile(), new HashMap<String, Object>(), hostBuildVersion, Boolean.FALSE);
        if (!ops.callSites(ops.resolver).filePartPackageDataClass().isInstance(deserialized)) {
            throw new IllegalArgumentException("File does not contain a valid Cubism PartExportData payload.");
        }
        return summarizePartExportData(deserialized, fileBuildVersion, hostBuildVersion);
    }

    private PartPackageSummary summarizePartExportData(
            final Object exportData, final long fileBuildVersion, final int hostBuildVersion) {
        final List<?> copyObjects = asList(
                ops.callSites(ops.resolver).filePartPackageDataCopyObjects().invoke(exportData));
        final List<?> paramsCopied = asList(
                ops.callSites(ops.resolver).filePartPackageDataParamsCopied().invoke(exportData));
        final List<?> targetDeformers = asList(
                ops.callSites(ops.resolver).filePartPackageDataTargetDeformers().invoke(exportData));
        final List<?> paramsDeformers = asList(
                ops.callSites(ops.resolver).filePartPackageDataParamsDeformers().invoke(exportData));
        final int modelImageCount = mapSize(
                ops.callSites(ops.resolver).filePartPackageDataModelImages().invoke(exportData));
        final int rawImageCount = mapSize(
                ops.callSites(ops.resolver).filePartPackageDataRawImages().invoke(exportData));
        final int textureAtlasCount = mapSize(
                ops.callSites(ops.resolver).filePartPackageDataTextureAtlases().invoke(exportData));
        final int brushCount = asList(
                        ops.callSites(ops.resolver).filePartPackageDataBrushes().invoke(exportData))
                .size();

        final java.util.LinkedHashSet<PartId> partIds = new java.util.LinkedHashSet<>();
        int partCount = 0;
        for (Object obj : copyObjects) {
            if (ops.callSites(ops.resolver).filePartPackagePartSourceClass().isInstance(obj)) {
                partCount++;
                final Object id = ops.callSites(ops.resolver).fileObjectGetId().invoke(obj);
                if (id != null && !id.toString().isBlank()) {
                    partIds.add(new PartId(id.toString()));
                }
            }
        }
        final java.util.LinkedHashSet<String> parameterIds = new java.util.LinkedHashSet<>();
        collectParameterIds(paramsCopied, parameterIds);
        collectParameterIds(paramsDeformers, parameterIds);
        return new PartPackageSummary(
                fileBuildVersion,
                hostBuildVersion,
                true,
                copyObjects.size(),
                partCount,
                targetDeformers.size(),
                parameterIds.size(),
                modelImageCount,
                rawImageCount,
                textureAtlasCount,
                brushCount,
                List.copyOf(partIds),
                List.copyOf(parameterIds));
    }

    private void collectParameterIds(final List<?> params, final Set<String> out) {
        for (Object param : params) {
            final Object id = ops.callSites(ops.resolver).fileParamGetId().invoke(param);
            if (id != null && !id.toString().isBlank()) {
                out.add(id.toString());
            }
        }
    }

    private boolean hasPartPackageIdConflict(final Object modelSource, final Object exportData) {
        final GeneratedCommandCallSites sites = ops.callSites(ops.resolver);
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
        collectParameterIds(asList(sites.filePartPackageDataParamsCopied().invoke(exportData)), incomingParams);
        collectParameterIds(asList(sites.filePartPackageDataParamsDeformers().invoke(exportData)), incomingParams);
        for (String paramId : incomingParams) {
            if (existingParamIds.contains(paramId)) {
                return true;
            }
        }
        return false;
    }

    private Object findPartById(final Object modelSource, final String partId) {
        final Object rawParts = ops.callSites(ops.resolver).fileModelAllParts().invoke(modelSource);
        if (!(rawParts instanceof List<?> parts)) {
            return null;
        }
        for (Object part : parts) {
            final Object id = ops.callSites(ops.resolver).fileObjectGetId().invoke(part);
            if (id != null && partId.equals(id.toString())) {
                return part;
            }
        }
        return null;
    }

    private String resolvePartPackageExtension() {
        final Object constants = ops.callSites(ops.resolver)
                .filePartPackageConstantsInstanceStaticField()
                .readStatic();
        if (constants == null) return null;
        final Object ext =
                ops.callSites(ops.resolver).filePartPackageFileExtension().invoke(constants);
        return ext == null ? null : ext.toString().toLowerCase(Locale.ROOT);
    }

    private Integer resolveHostFormatBuildVersion() {
        final Object constants = ops.callSites(ops.resolver)
                .filePartPackageConstantsInstanceStaticField()
                .readStatic();
        if (constants == null) return null;
        final Object ver =
                ops.callSites(ops.resolver).filePartPackageFormatVersion().invoke(constants);
        return ver instanceof Number number ? number.intValue() : null;
    }

    private long readPartPackageFormatBuildVersion(final Path file) {
        if (!ops.hasAll(
                PART_PACKAGE_ARCHIVE_READER_CREATE,
                PART_PACKAGE_ARCHIVE_READER_FIRST_BY_TAG,
                PART_PACKAGE_ARCHIVE_READER_CLOSE,
                PART_PACKAGE_ARCHIVE_FORMAT_INSTANCE,
                PART_PACKAGE_ARCHIVE_FORMAT_TAG_MAIN_XML,
                PART_PACKAGE_SERIALIZE_DEF_INSTANCE,
                PART_PACKAGE_SERIALIZE_DEF_VERSION_KEY)) {
            return -1L;
        }
        Object archiveReader = null;
        try {
            final Object archiveFormat = ops.callSites(ops.resolver)
                    .filePartPackageArchiveFormatInstanceStaticField()
                    .readStatic();
            if (archiveFormat == null) return -1L;
            final Object rawTag = ops.callSites(ops.resolver)
                    .filePartPackageArchiveFormatTagMainXml()
                    .invoke(archiveFormat);
            if (!(rawTag instanceof String mainXmlTag) || mainXmlTag.isBlank()) return -1L;

            final Object serializeDef = ops.callSites(ops.resolver)
                    .filePartPackageSerializeDefInstanceStaticField()
                    .readStatic();
            if (serializeDef == null) return -1L;
            final Object rawKey = ops.callSites(ops.resolver)
                    .filePartPackageSerializeDefVersionKey()
                    .invoke(serializeDef);
            if (!(rawKey instanceof String attrKey) || attrKey.isBlank()) return -1L;

            archiveReader = ops.callSites(ops.resolver)
                    .newFilePartPackageArchiveReaderCreate()
                    .construct(file.toFile());
            if (archiveReader == null) return -1L;
            final Object rawXml = ops.callSites(ops.resolver)
                    .filePartPackageArchiveReaderFirstByTag()
                    .invoke(archiveReader, mainXmlTag);
            if (!(rawXml instanceof byte[] xmlBytes) || xmlBytes.length == 0) return -1L;
            return parseXmlRootBuildVersion(xmlBytes, attrKey);
        } catch (RuntimeException ignored) {
            return -1L;
        } finally {
            if (archiveReader != null) {
                try {
                    ops.callSites(ops.resolver)
                            .filePartPackageArchiveReaderClose()
                            .invoke(archiveReader);
                } catch (RuntimeException ignored) {
                    // Best-effort archive reader close.
                }
            }
        }
    }

    private static long parseXmlRootBuildVersion(final byte[] xmlBytes, final String versionAttrKey) {
        final XMLInputFactory factory = XMLInputFactory.newDefaultFactory();
        factory.setProperty(XMLInputFactory.SUPPORT_DTD, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_SUPPORTING_EXTERNAL_ENTITIES, Boolean.FALSE);
        factory.setProperty(XMLInputFactory.IS_REPLACING_ENTITY_REFERENCES, Boolean.FALSE);
        XMLStreamReader xmlReader = null;
        try {
            xmlReader = factory.createXMLStreamReader(new ByteArrayInputStream(xmlBytes));
            while (xmlReader.hasNext()) {
                if (xmlReader.next() == XMLStreamConstants.START_ELEMENT) {
                    final String rawValue = xmlReader.getAttributeValue(null, versionAttrKey);
                    if (rawValue == null || rawValue.isBlank()) {
                        return -1L;
                    }
                    final long parsed = Long.parseLong(rawValue.trim());
                    return parsed >= 0L ? parsed : -1L;
                }
            }
            return -1L;
        } catch (XMLStreamException | NumberFormatException ignored) {
            return -1L;
        } finally {
            if (xmlReader != null) {
                try {
                    xmlReader.close();
                } catch (XMLStreamException ignored) {
                    // Best-effort StAX reader close.
                }
            }
        }
    }

    private static List<Object> snapshotSelection(final Object selected) {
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

    private boolean hasPartPackageSelectionSelectors() {
        return ops.hasAll(
                PART_PACKAGE_EDIT_MODE_SELECTOR,
                PART_PACKAGE_SELECTOR_SELECTED_OBJECTS,
                PART_PACKAGE_SELECTOR_CLEAR,
                PART_PACKAGE_SELECTOR_ADD);
    }

    private boolean hasPartPackageExportSelectors() {
        return ops.hasAll(
                ops.appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                MODEL_ALL_PARTS,
                OBJECT_GET_ID,
                PART_PACKAGE_CONSTANTS_INSTANCE,
                PART_PACKAGE_FILE_EXTENSION,
                PART_PACKAGE_FORMAT_VERSION,
                PART_PACKAGE_APP_CURRENT_EDIT_MODE,
                PART_PACKAGE_EDIT_MODE_MAIN,
                PART_PACKAGE_PART_SOURCE,
                PART_PACKAGE_PART_ALL_DESCENDANTS,
                PART_PACKAGE_DATA_COMPANION,
                PART_PACKAGE_COMPANION_EXPORT,
                PART_PACKAGE_SERIALIZER_INSTANCE,
                PART_PACKAGE_SERIALIZER_COMPRESS_FAST,
                PART_PACKAGE_SERIALIZER_WRITE_FILE);
    }

    private boolean hasPartPackageAliasSelectors() {
        return ops.hasAll(PART_PACKAGE_ALIAS_SOURCE, PART_PACKAGE_ALIAS_GET_REF_GUID, PART_PACKAGE_ALIAS_SET_REF_GUID);
    }

    private boolean hasPartPackageImportSelectors() {
        return ops.hasAll(
                ops.appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                MODEL_ALL_OBJECTS,
                MODEL_ALL_PARTS,
                MODEL_ALL_PARAMETERS,
                MODEL_ROOT_PART,
                MODEL_HANDLER,
                MODEL_HANDLER_ID_TABLE,
                OBJECT_GET_ID,
                OBJECT_GET_GUID,
                PARAM_GET_ID,
                PART_PACKAGE_CONSTANTS_INSTANCE,
                PART_PACKAGE_FILE_EXTENSION,
                PART_PACKAGE_FORMAT_VERSION,
                PART_PACKAGE_APP_CURRENT_EDIT_MODE,
                PART_PACKAGE_APP_RESET_TEXTURE_INPUT,
                PART_PACKAGE_EDIT_MODE_MAIN,
                PART_PACKAGE_PART_SOURCE,
                PART_PACKAGE_DATA_CLASS,
                PART_PACKAGE_DATA_COMPANION,
                PART_PACKAGE_DATA_COPY_OBJECTS,
                PART_PACKAGE_DATA_PARAMS_COPIED,
                PART_PACKAGE_DATA_TARGET_DEFORMERS,
                PART_PACKAGE_DATA_PARAMS_DEFORMERS,
                PART_PACKAGE_DATA_MODEL_IMAGES,
                PART_PACKAGE_DATA_TEXTURE_ATLASES,
                PART_PACKAGE_DATA_BRUSHES,
                PART_PACKAGE_CLIPBOARD_CONTEXT_CREATE,
                PART_PACKAGE_SERIALIZER_INSTANCE,
                PART_PACKAGE_SERIALIZER_READ_FILE,
                PART_PACKAGE_ARCHIVE_READER_CREATE,
                PART_PACKAGE_ARCHIVE_READER_FIRST_BY_TAG,
                PART_PACKAGE_ARCHIVE_READER_CLOSE,
                PART_PACKAGE_ARCHIVE_FORMAT_INSTANCE,
                PART_PACKAGE_ARCHIVE_FORMAT_TAG_MAIN_XML,
                PART_PACKAGE_SERIALIZE_DEF_INSTANCE,
                PART_PACKAGE_SERIALIZE_DEF_VERSION_KEY,
                PART_PACKAGE_ART_MESH_SOURCE,
                PART_PACKAGE_DEFORMER_SOURCE,
                PART_PACKAGE_ART_PATH_SOURCE,
                PART_PACKAGE_DRAWABLE_SOURCE,
                PART_PACKAGE_DRAWABLE_GUID,
                PART_PACKAGE_GLUE_SOURCE,
                PART_PACKAGE_CONTROLLER_EXTENSION,
                PART_PACKAGE_ART_PATH_BINDING_EXTENSION,
                PART_PACKAGE_EDIT_MODE_CURRENT_MODEL,
                PART_PACKAGE_EDIT_MODE_DOC,
                PART_PACKAGE_EDIT_MODE_BEGIN_EDIT,
                PART_PACKAGE_EDIT_MODE_END_EDIT,
                PART_PACKAGE_DOC_FILE_INSTANCE_GUID,
                PART_PACKAGE_GROUP_UNDO_PLUS_ASSIGN,
                PART_PACKAGE_GROUP_UNDO_UNDO,
                PART_PACKAGE_MODEL_REINIT,
                PART_PACKAGE_MODEL_PARAMETER_SET,
                PART_PACKAGE_MODEL_ALL_ART_MESHES,
                PART_PACKAGE_MODEL_ALL_ART_PATHS,
                PART_PACKAGE_MODEL_ALL_OBJECTS,
                PART_PACKAGE_CONTROLLABLE_GET_GUID,
                PART_PACKAGE_MODEL_SOURCE_SETUP,
                PART_PACKAGE_MODEL_SOURCE_UPDATE_INSTANCES,
                PART_PACKAGE_MODEL_SOURCE_ALL_ART_PATHS,
                PART_PACKAGE_MODEL_SOURCE_BRUSH_SETTING,
                PART_PACKAGE_MODEL_SOURCE_TEXTURE_MANAGER,
                PART_PACKAGE_MODEL_HANDLER_APPLY_DEFORMERS,
                PART_PACKAGE_MODEL_HANDLER_APPLY_PARAM,
                PART_PACKAGE_DATA_FILE_INSTANCE_GUID,
                PART_PACKAGE_DATA_IS_CONSUMED,
                PART_PACKAGE_DATA_SET_CONSUMED,
                PART_PACKAGE_DATA_CHANGED_IMAGE_GUID_MAP,
                PART_PACKAGE_DATA_REMAP_IMAGE_GUID,
                PART_PACKAGE_COMPANION_IMPORT_BRUSHES,
                PART_PACKAGE_COMPANION_COLLECT_PARENT_DEFORMERS,
                PART_PACKAGE_COMPANION_COLLECT_PARENT_PARTS,
                PART_PACKAGE_COMPANION_IMPORT_PARAM_GROUPS,
                PART_PACKAGE_COMPANION_IMPORT_PARAMS,
                PART_PACKAGE_COMPANION_INSERT_OBJECT,
                PART_PACKAGE_COMPANION_INSERT_TARGET_DEFORMERS,
                PART_PACKAGE_COMPANION_WRAP_ROOT_DEFORMER,
                PART_PACKAGE_COMPANION_RESOLVE_DRAWABLE_GUID,
                PART_PACKAGE_REMAPPER_CREATE,
                PART_PACKAGE_REMAPPER_GUID_MAP,
                PART_PACKAGE_REMAPPER_RECORD_ID,
                PART_PACKAGE_REMAPPER_RECORD_GUID,
                PART_PACKAGE_REMAPPER_APPLY_ID,
                PART_PACKAGE_REMAPPER_REGENERATE_GUID,
                PART_PACKAGE_CLIPBOARD_CTX_BEGIN,
                PART_PACKAGE_CLIPBOARD_CTX_END,
                PART_PACKAGE_ID_TABLE_ADD,
                PART_PACKAGE_ID_TABLE_CONTAINS,
                PART_PACKAGE_ID_TABLE_CREATE_UNIQUE,
                PART_PACKAGE_PARAM_GET_GUID,
                PART_PACKAGE_DEFORMER_ID_CREATE,
                PART_PACKAGE_DEFORMER_GUID_CREATE,
                PART_PACKAGE_DEFORMER_GUID_COMPANION,
                PART_PACKAGE_DEFORMER_GUID_NONE,
                PART_PACKAGE_DEFORMER_SET_ID,
                PART_PACKAGE_DEFORMER_SET_GUID,
                PART_PACKAGE_OBJECT_GET_PARENT,
                PART_PACKAGE_OBJECT_SET_PARENT,
                PART_PACKAGE_OBJECT_SET_TARGET_DEFORMER_GUID,
                PART_PACKAGE_OBJECT_SETUP,
                PART_PACKAGE_OBJECT_GET_LOCAL_NAME,
                PART_PACKAGE_OBJECT_SET_LOCAL_NAME,
                PART_PACKAGE_OBJECT_GET_EXTENSIONS,
                PART_PACKAGE_PART_INDEX_OF,
                PART_PACKAGE_PART_REMOVE_ALL_CHILDREN,
                PART_PACKAGE_DRAWABLE_CLIP_GUIDS,
                PART_PACKAGE_GLUE_GET_TARGET_A,
                PART_PACKAGE_GLUE_GET_TARGET_B,
                PART_PACKAGE_GLUE_SET_TARGET_A,
                PART_PACKAGE_GLUE_SET_TARGET_B,
                PART_PACKAGE_CONTROLLER_SUB_GUIDS,
                PART_PACKAGE_CONTROLLER_SET_NEED_BIND,
                PART_PACKAGE_ART_MESH_TEXTURE_INPUT_EXT,
                PART_PACKAGE_TEXTURE_INPUT_EXT_MODEL_IMAGE,
                PART_PACKAGE_TEXTURE_INPUT_MODEL_IMAGE_GUID,
                PART_PACKAGE_TEXTURE_MANAGER_GET_MODEL_IMAGE,
                PART_PACKAGE_TEXTURE_MANAGER_GET_HANDLER,
                PART_PACKAGE_TEXTURE_MANAGER_SWITCH_TO_MODEL_IMAGE,
                PART_PACKAGE_MODEL_IMAGE_LAYER_INPUT_DATA,
                PART_PACKAGE_MODEL_IMAGE_GET_GROUP,
                PART_PACKAGE_MODEL_IMAGE_GET_GUID,
                PART_PACKAGE_LAYER_INPUT_DATA_GET_LAYER,
                PART_PACKAGE_LAYER_ENTRY_GET_GUID,
                PART_PACKAGE_TEXTURE_BINDER_INSTANCE,
                PART_PACKAGE_TEXTURE_BINDER_APPLY,
                PART_PACKAGE_IMAGE_GROUP_REGISTRAR_CREATE,
                PART_PACKAGE_IMAGE_GROUP_REGISTRAR_APPLY,
                PART_PACKAGE_ATLAS_ENTRY_FILTER_CREATE,
                PART_PACKAGE_ATLAS_ENTRY_FILTER_TEST,
                PART_PACKAGE_ATLAS_GUID_CREATE,
                PART_PACKAGE_ATLAS_SET_GUID,
                PART_PACKAGE_ATLAS_GET_MODEL_IMAGES,
                PART_PACKAGE_ATLAS_SETUP,
                PART_PACKAGE_ATLAS_ENTRY_GET_GUID,
                PART_PACKAGE_ATLAS_ENTRY_SET_GUID,
                PART_PACKAGE_TEXTURE_HANDLER_ADD_ATLAS,
                PART_PACKAGE_TEXTURE_HANDLER_REBUILD_ATLASES,
                PART_PACKAGE_TEXTURE_HANDLER_UPDATE_TEXTURES,
                PART_PACKAGE_ART_PATH_KEYFORMS,
                PART_PACKAGE_ART_PATH_DEFAULT_KEYFORM,
                PART_PACKAGE_ART_PATH_FORM_POSITIONS,
                PART_PACKAGE_ART_PATH_POINT_GET_ID,
                PART_PACKAGE_ART_PATH_POINT_SET_ID,
                PART_PACKAGE_ART_PATH_POINT_GET_OWNER,
                PART_PACKAGE_ART_PATH_POINT_SET_OWNER,
                PART_PACKAGE_ART_PATH_POINT_GUID_CREATE,
                PART_PACKAGE_BRUSH_SETTING_REPLACE_GUID,
                PART_PACKAGE_ART_PATH_BINDING_MAP,
                PART_PACKAGE_ART_PATH_BINDING_REMAPPER_CREATE,
                PART_PACKAGE_ART_PATH_BINDING_REMAPPER_APPLY,
                PART_PACKAGE_MORPH_TARGET_REFRESH_CREATE,
                PART_PACKAGE_MORPH_TARGET_REFRESH_RUN,
                PART_PACKAGE_MORPH_TARGET_VALIDATE_CREATE,
                PART_PACKAGE_MORPH_TARGET_VALIDATE_RUN,
                PART_PACKAGE_CARRAYLIST_CREATE);
    }

    private boolean hasPartPackageInspectSelectors() {
        return ops.hasAll(
                OBJECT_GET_ID,
                PARAM_GET_ID,
                PART_PACKAGE_CONSTANTS_INSTANCE,
                PART_PACKAGE_FILE_EXTENSION,
                PART_PACKAGE_FORMAT_VERSION,
                PART_PACKAGE_PART_SOURCE,
                PART_PACKAGE_DATA_CLASS,
                PART_PACKAGE_DATA_COPY_OBJECTS,
                PART_PACKAGE_DATA_PARAMS_COPIED,
                PART_PACKAGE_DATA_TARGET_DEFORMERS,
                PART_PACKAGE_DATA_PARAMS_DEFORMERS,
                PART_PACKAGE_DATA_MODEL_IMAGES,
                PART_PACKAGE_DATA_RAW_IMAGES,
                PART_PACKAGE_DATA_TEXTURE_ATLASES,
                PART_PACKAGE_DATA_BRUSHES,
                PART_PACKAGE_SERIALIZER_INSTANCE,
                PART_PACKAGE_SERIALIZER_READ_FILE,
                PART_PACKAGE_ARCHIVE_READER_CREATE,
                PART_PACKAGE_ARCHIVE_READER_FIRST_BY_TAG,
                PART_PACKAGE_ARCHIVE_READER_CLOSE,
                PART_PACKAGE_ARCHIVE_FORMAT_INSTANCE,
                PART_PACKAGE_ARCHIVE_FORMAT_TAG_MAIN_XML,
                PART_PACKAGE_SERIALIZE_DEF_INSTANCE,
                PART_PACKAGE_SERIALIZE_DEF_VERSION_KEY);
    }

    private static boolean hasExtension(final Path file, final String expectedExt) {
        final Path fileName = file.getFileName();
        if (fileName == null) return false;
        final String lower = fileName.toString().toLowerCase(Locale.ROOT);
        return lower.endsWith("." + expectedExt.toLowerCase(Locale.ROOT));
    }

    private static boolean isReadablePartPackageFile(final Path file) {
        try {
            if (!Files.isRegularFile(file) || !Files.isReadable(file)) {
                return false;
            }
            final long size = Files.size(file);
            return size > 0 && size <= MAX_PART_PACKAGE_BYTES;
        } catch (IOException failure) {
            return false;
        }
    }

    private static List<?> asList(final Object value) {
        return value instanceof List<?> list ? list : List.of();
    }

    private static Map<?, ?> asMap(final Object value) {
        return value instanceof Map<?, ?> map ? map : Map.of();
    }

    private static int mapSize(final Object value) {
        return value instanceof Map<?, ?> map ? map.size() : 0;
    }
}
