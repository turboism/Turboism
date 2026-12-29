package dev.turboism.adapter.cubism.command;

import static dev.turboism.adapter.cubism.command.VerifiedEditorFileCommandOperations.*;

import dev.turboism.adapter.cubism.editor.EditorMocExportAccess;
import dev.turboism.adapter.cubism.editor.EditorMocExportBundleLayout;
import dev.turboism.adapter.cubism.editor.model.NativeModelTemplateBridge;
import dev.turboism.adapter.cubism.editor.timeline.AnimationResourceVetoedException;
import dev.turboism.adapter.cubism.editor.timeline.EditorAnimationModelReplacementService;
import dev.turboism.adapter.cubism.editor.transaction.EditorAmbientTransactionRejection;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.VerifiedAccessException;
import dev.turboism.mapping.verification.selector.EditorMocExportSelectorContract;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorEmbeddedModelExportOptions;
import dev.turboism.sdk.cubism.command.EditorModelTrackSelectionOptions;
import dev.turboism.sdk.cubism.command.EditorModelTrackTarget;
import dev.turboism.sdk.cubism.command.EditorSceneImportOptions;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Package-private executor for CSV ID/parameter snapshots, scene imports, templates, physics, and
 * model replacement commands.
 */
final class VerifiedSnapshotCommandExecutor {

    private static final String CSV_MODEL_IDS_OP = "cubism.file.csv-import-model-ids";
    private static final String CSV_PARAM_IDS_OP = "cubism.file.csv-import-model-ids-parameter";

    private final VerifiedEditorFileCommandOperations ops;
    private volatile VerifiedSceneImportCallSites sceneImportHandles;

    VerifiedSnapshotCommandExecutor(final VerifiedEditorFileCommandOperations ops) {
        this.ops = ops;
    }

    private VerifiedSceneImportCallSites sceneImportHandles() {
        VerifiedSceneImportCallSites existing = sceneImportHandles;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            existing = sceneImportHandles;
            if (existing == null) {
                existing = VerifiedSceneImportCallSites.bind(ops.resolver);
                sceneImportHandles = existing;
            }
            return existing;
        }
    }

    EditorCommandResult csvExportModelIds(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        if (!ops.hasAll(
                ops.appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                MODEL_ALL_OBJECTS,
                OBJECT_GET_ID,
                OBJECT_GET_NAME)) {
            return unavailable(command);
        }
        final Object source = ops.activeModelSource();
        if (source == null) return invalidState(command);
        final Object rawObjects = ops.resolver.invoke(MODEL_ALL_OBJECTS, source);
        if (!(rawObjects instanceof List<?> objects)) return failed(command);
        final StringBuilder csv = new StringBuilder("Id,Name\n");
        for (Object obj : objects) {
            final Object id = ops.resolver.invoke(OBJECT_GET_ID, obj);
            final Object name = ops.resolver.invoke(OBJECT_GET_NAME, obj);
            csv.append(escapeCsv(id == null ? "" : id.toString()))
                    .append(',')
                    .append(escapeCsv(name == null ? "" : name.toString()))
                    .append('\n');
        }
        return writeUtf8(command, csv.toString());
    }

    EditorCommandResult csvImportModelIds(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        if (ops.authoringWriter == null
                || !ops.hasAll(
                        ops.appInstanceAlias,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                        MODEL_ALL_OBJECTS,
                        OBJECT_GET_ID,
                        OBJECT_GET_NAME,
                        OBJECT_SET_NAME)) {
            return unavailable(command);
        }
        final Object source = ops.activeModelSource();
        if (source == null) return invalidState(command);
        final List<String[]> rows = readCsv(command);
        if (rows == null) return failed(command);
        final Object rawObjects = ops.resolver.invoke(MODEL_ALL_OBJECTS, source);
        if (!(rawObjects instanceof List<?> objects)) return failed(command);
        final Map<String, Object> byId = new HashMap<>();
        for (Object obj : objects) {
            final Object id = ops.resolver.invoke(OBJECT_GET_ID, obj);
            if (id != null) byId.put(id.toString(), obj);
        }
        final Map<String, ObjectRenameChange> plannedById = new LinkedHashMap<>();
        for (int i = 0; i < rows.size(); i++) {
            final String[] row = rows.get(i);
            if (row.length < 2) continue;
            if (i == 0 && "Id".equalsIgnoreCase(row[0].trim())) continue;
            final String id = row[0].trim();
            final Object target = byId.get(id);
            if (target == null) continue;
            final String beforeName = stringOrEmpty(ops.resolver.invoke(OBJECT_GET_NAME, target));
            final String afterName = row[1];
            if (Objects.equals(beforeName, afterName)) {
                plannedById.remove(id);
            } else {
                final ObjectRenameChange existing = plannedById.get(id);
                final String originalBefore = existing == null ? beforeName : existing.beforeName();
                if (Objects.equals(originalBefore, afterName)) {
                    plannedById.remove(id);
                } else {
                    plannedById.put(id, new ObjectRenameChange(target, originalBefore, afterName));
                }
            }
        }
        if (plannedById.isEmpty()) {
            return executed(command);
        }
        final List<ObjectRenameChange> changes = List.copyOf(plannedById.values());
        final Runnable applyAll = () -> {
            for (ObjectRenameChange change : changes) {
                ops.resolver.invoke(OBJECT_SET_NAME, change.target(), change.afterName());
            }
        };
        final Runnable restoreAll = () -> {
            for (int i = changes.size() - 1; i >= 0; i--) {
                final ObjectRenameChange change = changes.get(i);
                ops.resolver.invoke(OBJECT_SET_NAME, change.target(), change.beforeName());
            }
        };
        try {
            ops.authoringWriter.apply(EditorAuthoringWrite.of(CSV_MODEL_IDS_OP, CSV_MODEL_IDS_LABEL)
                    .subject("csv:model-ids")
                    .refusalLabel(CSV_MODEL_IDS_LABEL)
                    .admit((edit, label) -> registerSimpleUndoIfSupported(edit, label, applyAll, restoreAll, false))
                    .mutate(applyAll)
                    .verifyApplied(() -> allObjectNamesMatch(changes, true))
                    .compensate(restoreAll)
                    .restored(() -> allObjectNamesMatch(changes, false))
                    .refresh(EnumSet.of(
                            EditorRefreshRequirement.MODEL_INSTANCES,
                            EditorRefreshRequirement.PART_PALETTE,
                            EditorRefreshRequirement.DEFORMER_PALETTE,
                            EditorRefreshRequirement.CANVAS,
                            EditorRefreshRequirement.MARK_DIRTY))
                    .build());
            return executed(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    EditorCommandResult csvExportModelIdsParameter(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        if (!ops.hasAll(
                ops.appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                MODEL_ALL_PARAMETERS,
                PARAM_GET_ID,
                PARAM_GET_NAME,
                PARAM_GET_MIN,
                PARAM_GET_DEFAULT,
                PARAM_GET_MAX,
                PARAM_IS_REPEAT,
                PARAM_GET_DESCRIPTION)) {
            return unavailable(command);
        }
        final Object source = ops.activeModelSource();
        if (source == null) return invalidState(command);
        final Object rawParams = ops.resolver.invoke(MODEL_ALL_PARAMETERS, source);
        if (!(rawParams instanceof List<?> params)) return failed(command);
        final StringBuilder csv = new StringBuilder("Id,Name,Min,Default,Max,Repeat,Description\n");
        for (Object param : params) {
            final Object id = ops.resolver.invoke(PARAM_GET_ID, param);
            final Object name = ops.resolver.invoke(PARAM_GET_NAME, param);
            final Object min = ops.resolver.invoke(PARAM_GET_MIN, param);
            final Object def = ops.resolver.invoke(PARAM_GET_DEFAULT, param);
            final Object max = ops.resolver.invoke(PARAM_GET_MAX, param);
            final Object repeat = ops.resolver.invoke(PARAM_IS_REPEAT, param);
            final Object desc = ops.resolver.invoke(PARAM_GET_DESCRIPTION, param);
            csv.append(escapeCsv(id == null ? "" : id.toString()))
                    .append(',')
                    .append(escapeCsv(name == null ? "" : name.toString()))
                    .append(',')
                    .append(min)
                    .append(',')
                    .append(def)
                    .append(',')
                    .append(max)
                    .append(',')
                    .append(repeat)
                    .append(',')
                    .append(escapeCsv(desc == null ? "" : desc.toString()))
                    .append('\n');
        }
        return writeUtf8(command, csv.toString());
    }

    EditorCommandResult csvImportModelIdsParameter(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        if (ops.authoringWriter == null
                || !ops.hasAll(
                        ops.appInstanceAlias,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                        MODEL_ALL_PARAMETERS,
                        MODEL_UPDATE_PARAM_INSTANCE,
                        PARAM_GET_ID,
                        PARAM_GET_NAME,
                        PARAM_SET_NAME,
                        PARAM_GET_MIN,
                        PARAM_SET_MIN,
                        PARAM_GET_DEFAULT,
                        PARAM_SET_DEFAULT,
                        PARAM_GET_MAX,
                        PARAM_SET_MAX,
                        PARAM_IS_REPEAT,
                        PARAM_SET_REPEAT,
                        PARAM_GET_DESCRIPTION,
                        PARAM_SET_DESCRIPTION)) {
            return unavailable(command);
        }
        final Object source = ops.activeModelSource();
        if (source == null) return invalidState(command);
        final List<String[]> rows = readCsv(command);
        if (rows == null) return failed(command);
        final Object rawParams = ops.resolver.invoke(MODEL_ALL_PARAMETERS, source);
        if (!(rawParams instanceof List<?> params)) return failed(command);
        final Map<String, Object> byId = new HashMap<>();
        for (Object param : params) {
            final Object id = ops.resolver.invoke(PARAM_GET_ID, param);
            if (id != null) byId.put(id.toString(), param);
        }
        final Map<String, ParameterChange> plannedById = new LinkedHashMap<>();
        try {
            for (int i = 0; i < rows.size(); i++) {
                final String[] row = rows.get(i);
                if (row.length < 2) continue;
                if (i == 0 && "Id".equalsIgnoreCase(row[0].trim())) continue;
                final String id = row[0].trim();
                final Object param = byId.get(id);
                if (param == null) continue;
                final ParameterChange existing = plannedById.get(id);
                final ParameterSnapshot before = existing == null ? snapshotParameter(param) : existing.before();
                final ParameterSnapshot current = existing == null ? before : existing.after();
                final String newName = row[1];
                final float newMin =
                        row.length > 2 && !row[2].isBlank() ? parseFiniteFloat(row[2].trim()) : current.min();
                final float newDefault =
                        row.length > 3 && !row[3].isBlank() ? parseFiniteFloat(row[3].trim()) : current.defaultValue();
                final float newMax =
                        row.length > 4 && !row[4].isBlank() ? parseFiniteFloat(row[4].trim()) : current.max();
                final boolean newRepeat =
                        row.length > 5 && !row[5].isBlank() ? Boolean.parseBoolean(row[5].trim()) : current.repeat();
                final String newDesc = row.length > 6 ? row[6] : current.description();
                final ParameterSnapshot after =
                        new ParameterSnapshot(newName, newMin, newDefault, newMax, newRepeat, newDesc);
                if (before.equals(after)) {
                    plannedById.remove(id);
                } else {
                    plannedById.put(id, new ParameterChange(param, before, after));
                }
            }
        } catch (IllegalArgumentException invalidCsv) {
            return failed(command);
        }
        if (plannedById.isEmpty()) {
            return executed(command);
        }
        final List<ParameterChange> changes = List.copyOf(plannedById.values());
        final Runnable applyAll = () -> {
            for (ParameterChange change : changes) {
                applyParameterSnapshot(change.param(), change.after());
            }
            ops.resolver.invoke(MODEL_UPDATE_PARAM_INSTANCE, source, true);
        };
        final Runnable restoreAll = () -> {
            for (int i = changes.size() - 1; i >= 0; i--) {
                final ParameterChange change = changes.get(i);
                applyParameterSnapshot(change.param(), change.before());
            }
            ops.resolver.invoke(MODEL_UPDATE_PARAM_INSTANCE, source, true);
        };
        try {
            ops.authoringWriter.apply(EditorAuthoringWrite.of(CSV_PARAM_IDS_OP, CSV_PARAM_IDS_LABEL)
                    .subject("csv:parameter-ids")
                    .refusalLabel(CSV_PARAM_IDS_LABEL)
                    .admit((edit, label) -> registerSimpleUndoIfSupported(edit, label, applyAll, restoreAll, true))
                    .mutate(applyAll)
                    .verifyApplied(() -> allParametersMatch(changes, true))
                    .compensate(restoreAll)
                    .restored(() -> allParametersMatch(changes, false))
                    .refresh(EnumSet.of(
                            EditorRefreshRequirement.MODEL_INSTANCES,
                            EditorRefreshRequirement.PARAMETER_PALETTE,
                            EditorRefreshRequirement.CANVAS,
                            EditorRefreshRequirement.MARK_DIRTY))
                    .build());
            return executed(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    EditorCommandResult importSceneFromAnimation(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        if (!ops.sceneContext.hasSceneContentAliases()
                || !ops.hasAll(
                        SERIALIZE_INSTANCE,
                        SERIALIZE_GET_XML_FROM_FILE,
                        SERIALIZE_READ_XML,
                        ANIMATION_CLASS,
                        ANIMATION_SCENES,
                        IMPORT_SCENE_INSTANCE,
                        IMPORT_SCENE_REBIND_RESOURCES,
                        COPY_PARAM_MODE_NEW_GUID,
                        COPY_PARAM_CREATE,
                        COPY_PARAM_DRIVE,
                        SCENE_SOURCE_DEEP_COPY,
                        SCENE_SOURCE_SCENE_NAME,
                        SCENE_SOURCE_GUID,
                        SCENE_SOURCE_TAG,
                        SCENE_SOURCE_SET_TAG,
                        FILE_GUID_VALUE,
                        ANIMATION_CONTENT_ADD_SCENE,
                        ANIMATION_CONTENT_SCENE_DOCS,
                        ANIMATION_CONTENT_DELETE_SCENE,
                        ANIMATION_CONTENT_COMPLETE_PACK,
                        COMPLETE_PACK_UPDATE_MANAGER,
                        UPDATE_MANAGER_UPDATE_SCENE,
                        ANIMATION_CONTENT_UPDATE_LAST_MODIFIED,
                        FILE_SCENE_DOC_EDIT_MODE,
                        FILE_SCENE_EDIT_MODE_IS_EDITING,
                        FILE_SCENE_EDIT_MODE_BEGIN_EDIT,
                        FILE_SCENE_EDIT_MODE_END_EDIT,
                        FILE_GROUP_UNDO_ADD_EDIT,
                        FILE_UNDO_FACTORY_INSTANCE,
                        FILE_UNDO_FACTORY_CREATE)) {
            return unavailable(command);
        }
        final VerifiedSceneImportCallSites importSites;
        try {
            importSites = sceneImportHandles();
        } catch (VerifiedAccessException failure) {
            return unavailable(command);
        }
        final EditorSceneImportOptions options =
                command.options().orElse(null) instanceof EditorSceneImportOptions sceneOptions
                        ? sceneOptions
                        : EditorSceneImportOptions.defaults();
        final Object sceneDoc = ops.activeSceneDocument();
        if (sceneDoc == null) return invalidState(command);
        final Object content = ops.sceneContext.animationContent(sceneDoc);
        if (content == null) return invalidState(command);
        final Object editMode = importSites.sceneDocEditMode.invoke(sceneDoc);
        if (editMode == null) return failed(command);
        if (Boolean.TRUE.equals(importSites.sceneEditModeIsEditing.invoke(editMode))) {
            return invalidState(command);
        }
        final Object importer = importSites.importSceneInstance.readStatic();
        final Object serializer = importSites.serializeInstance.readStatic();
        final Object newGuidMode = importSites.copyParamModeNewGuid.readStatic();
        final Object undoFactory = importSites.undoFactoryInstance.readStatic();
        if (importer == null || serializer == null || newGuidMode == null || undoFactory == null) {
            return unavailable(command);
        }
        final List<Object> sourceScenes;
        try {
            final Object xmlDoc = importSites.serializeGetXmlFromFile.invoke(
                    serializer, command.file().toFile());
            if (xmlDoc == null) {
                return failed(command);
            }
            final Object deserialized = importSites.serializeReadXml.invoke(serializer, xmlDoc, new HashMap<>());
            if (deserialized == null || !importSites.animationClass.isInstance(deserialized)) {
                return failed(command);
            }
            final Object rawScenes = importSites.animationScenes.invoke(deserialized);
            if (!(rawScenes instanceof List<?> sceneList) || sceneList.isEmpty()) {
                return invalidState(command);
            }
            final List<Object> validated = new ArrayList<>(sceneList.size());
            for (final Object scene : sceneList) {
                if (scene == null) {
                    return failed(command);
                }
                validated.add(scene);
            }
            sourceScenes = List.copyOf(validated);
        } catch (RuntimeException failure) {
            return failed(command);
        }
        final List<Object> selectedScenes;
        try {
            selectedScenes = filterScenesForImport(importSites, sourceScenes, options);
            if (selectedScenes == null) {
                return failed(command);
            }
        } catch (RuntimeException failure) {
            return failed(command);
        }
        final List<Object> copiedScenes = new ArrayList<>(selectedScenes.size());
        try {
            for (final Object sourceScene : selectedScenes) {
                importSites.importSceneRebindResources.invoke(importer, sourceScene, content);
                final Object copyParam = importSites.copyParamCreate.construct(newGuidMode, Boolean.FALSE);
                if (copyParam == null) {
                    return failed(command);
                }
                final Object copyCallback = ops.resolver.createFunctionalArgumentProxy(
                        COPY_PARAM_DRIVE, 0, ignored -> importSites.sceneSourceDeepCopy.invoke(sourceScene, copyParam));
                final Object copiedScene = importSites.copyParamDrive.invoke(copyParam, copyCallback);
                if (copiedScene == null) {
                    return failed(command);
                }
                applySceneTagSuffixIfPresent(importSites, copiedScene, options.tagSuffix());
                copiedScenes.add(copiedScene);
            }
        } catch (RuntimeException failure) {
            return failed(command);
        }
        final List<Object> immutableCopiedScenes = List.copyOf(copiedScenes);
        final boolean openImportedScenes = options.openImportedScenes();
        final Set<Object> existingSceneDocs = snapshotSceneDocs(importSites, content);
        boolean editBegun = false;
        try {
            final Object groupUndo = importSites.sceneEditModeBeginEdit.invoke(editMode, IMPORT_SCENE_UNDO_LABEL);
            if (groupUndo == null) {
                return failed(command);
            }
            editBegun = true;
            for (final Object copiedScene : immutableCopiedScenes) {
                importSites.animationContentAddScene.invoke(content, copiedScene, Boolean.valueOf(openImportedScenes));
            }
            final List<Object> trackedAddedDocs =
                    new ArrayList<>(collectAddedSceneDocs(importSites, content, existingSceneDocs));
            final Runnable undoAction = () -> {
                for (int i = trackedAddedDocs.size() - 1; i >= 0; i--) {
                    importSites.animationContentDeleteScene.invoke(content, trackedAddedDocs.get(i));
                }
                trackedAddedDocs.clear();
            };
            final Runnable redoAction = () -> {
                final Set<Object> beforeRedo = snapshotSceneDocs(importSites, content);
                for (final Object copiedScene : immutableCopiedScenes) {
                    importSites.animationContentAddScene.invoke(
                            content, copiedScene, Boolean.valueOf(openImportedScenes));
                }
                trackedAddedDocs.clear();
                trackedAddedDocs.addAll(collectAddedSceneDocs(importSites, content, beforeRedo));
            };
            final Object redoProxy =
                    ops.resolver.createFunctionalArgumentProxy(FILE_UNDO_FACTORY_CREATE, 2, ignored -> {
                        redoAction.run();
                        return null;
                    });
            final Object undoProxy =
                    ops.resolver.createFunctionalArgumentProxy(FILE_UNDO_FACTORY_CREATE, 3, ignored -> {
                        undoAction.run();
                        return null;
                    });
            final Object updatedProxy =
                    ops.resolver.createFunctionalArgumentProxy(FILE_UNDO_FACTORY_CREATE, 4, ignored -> {
                        refreshAnimationScenesAndDirty(importSites, content);
                        return null;
                    });
            final Object undoable = importSites.undoFactoryCreate.invoke(
                    undoFactory, IMPORT_SCENE_UNDO_LABEL, Boolean.FALSE, redoProxy, undoProxy, updatedProxy);
            if (undoable == null) {
                throw new IllegalStateException("Animation undo factory returned null undoable");
            }
            final Object accepted = importSites.groupUndoAddEdit.invoke(groupUndo, undoable, Boolean.TRUE);
            EditorAuthoringWrite.requireUndoAccepted(accepted, IMPORT_SCENE_UNDO_LABEL);
            final Object ended = importSites.sceneEditModeEndEdit.invoke(editMode, Boolean.FALSE, null);
            if (!Boolean.TRUE.equals(ended)) {
                throw new IllegalStateException("Animation endEdit did not commit undo group");
            }
            editBegun = false;
            refreshAnimationScenesAndDirty(importSites, content);
            return executed(command);
        } catch (RuntimeException failure) {
            rollbackAddedSceneDocs(importSites, content, existingSceneDocs);
            if (editBegun) {
                cancelOpenAnimationEdit(importSites, editMode);
            }
            return failed(command);
        }
    }

    private List<Object> filterScenesForImport(
            final VerifiedSceneImportCallSites importSites,
            final List<Object> sourceScenes,
            final EditorSceneImportOptions options) {
        final Set<String> requestedNames = new LinkedHashSet<>(options.sceneNames());
        final Set<String> requestedGuids = new LinkedHashSet<>(options.sceneGuids());
        if (requestedNames.isEmpty() && requestedGuids.isEmpty()) {
            return sourceScenes;
        }
        final Set<String> matchedNames = new LinkedHashSet<>();
        final Set<String> matchedGuids = new LinkedHashSet<>();
        final List<Object> selected = new ArrayList<>();
        for (final Object scene : sourceScenes) {
            boolean matched = false;
            if (!requestedNames.isEmpty()) {
                final Object rawName = importSites.sceneSourceSceneName.invoke(scene);
                if (rawName instanceof String name && requestedNames.contains(name)) {
                    matchedNames.add(name);
                    matched = true;
                }
            }
            if (!requestedGuids.isEmpty()) {
                final String guid = readSceneGuidString(importSites, scene);
                if (guid != null && requestedGuids.contains(guid)) {
                    matchedGuids.add(guid);
                    matched = true;
                }
            }
            if (matched) {
                selected.add(scene);
            }
        }
        if (selected.isEmpty()
                || !matchedNames.containsAll(requestedNames)
                || !matchedGuids.containsAll(requestedGuids)) {
            return null;
        }
        return List.copyOf(selected);
    }

    private String readSceneGuidString(final VerifiedSceneImportCallSites importSites, final Object scene) {
        final Object rawGuid = importSites.sceneSourceGuid.invoke(scene);
        if (rawGuid == null) {
            return null;
        }
        final Object unwrapped = importSites.guidValue.invoke(rawGuid);
        return unwrapped instanceof String guid ? guid : null;
    }

    private void applySceneTagSuffixIfPresent(
            final VerifiedSceneImportCallSites importSites,
            final Object copiedScene,
            final Optional<String> tagSuffix) {
        if (tagSuffix.isEmpty()) {
            return;
        }
        final String suffix = tagSuffix.get();
        final Object rawTag = importSites.sceneSourceTag.invoke(copiedScene);
        final String existingTag = rawTag instanceof String tag ? tag : "";
        final String updatedTag = existingTag.isBlank() ? suffix : existingTag + " " + suffix;
        importSites.sceneSourceSetTag.invoke(copiedScene, updatedTag);
    }

    private void refreshAnimationScenesAndDirty(final VerifiedSceneImportCallSites importSites, final Object content) {
        final Object completePack = importSites.animationContentCompletePack.invoke(content);
        if (completePack != null) {
            final Object updateManager = importSites.completePackUpdateManager.invoke(completePack);
            if (updateManager != null) {
                importSites.updateManagerUpdateScene.invoke(updateManager, content);
            }
        }
        importSites.animationContentUpdateLastModified.invoke(content);
    }

    private void cancelOpenAnimationEdit(final VerifiedSceneImportCallSites importSites, final Object editMode) {
        try {
            if (Boolean.TRUE.equals(importSites.sceneEditModeIsEditing.invoke(editMode))) {
                importSites.sceneEditModeEndEdit.invoke(editMode, Boolean.TRUE, null);
            }
        } catch (RuntimeException ignored) {
            // Best-effort cleanup before reporting FAILED.
        }
    }

    private List<Object> collectAddedSceneDocs(
            final VerifiedSceneImportCallSites importSites, final Object content, final Set<Object> existingSceneDocs) {
        final Object rawDocs = importSites.animationContentSceneDocs.invoke(content);
        if (!(rawDocs instanceof List<?> currentDocs)) {
            return List.of();
        }
        final List<Object> addedDocs = new ArrayList<>();
        for (final Object doc : currentDocs) {
            if (doc != null && !existingSceneDocs.contains(doc)) {
                addedDocs.add(doc);
            }
        }
        return addedDocs;
    }

    private Set<Object> snapshotSceneDocs(final VerifiedSceneImportCallSites importSites, final Object content) {
        final Set<Object> snapshot = Collections.newSetFromMap(new IdentityHashMap<>());
        final Object rawDocs = importSites.animationContentSceneDocs.invoke(content);
        if (rawDocs instanceof List<?> docs) {
            snapshot.addAll(docs);
        }
        return snapshot;
    }

    private void rollbackAddedSceneDocs(
            final VerifiedSceneImportCallSites importSites, final Object content, final Set<Object> existingSceneDocs) {
        try {
            final List<Object> addedDocs = collectAddedSceneDocs(importSites, content, existingSceneDocs);
            for (int i = addedDocs.size() - 1; i >= 0; i--) {
                importSites.animationContentDeleteScene.invoke(content, addedDocs.get(i));
            }
        } catch (RuntimeException ignored) {
            // Best-effort rollback before reporting FAILED.
        }
    }

    EditorCommandResult exportAsTemplate(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        final NativeModelTemplateBridge.ExportTarget target;
        if (command.bundleScoped()) {
            final Path bundleRoot = command.file().getParent();
            if (bundleRoot == null) return rejected(command);
            final String baseName = deriveTemplateBaseName(command.file());
            final Path modelFile = command.file();
            final Path thumbnailFile = bundleRoot.resolve(TEMPLATE_THUMBNAIL_FILE);
            final Path metadataFile = bundleRoot.resolve(baseName + ".json");
            if (!EditorFileUsePointGuard.admitBundleWrite(bundleRoot, modelFile, command.overwritePolicy())
                            .allowed()
                    || !EditorFileUsePointGuard.admitBundleWrite(bundleRoot, thumbnailFile, command.overwritePolicy())
                            .allowed()
                    || !EditorFileUsePointGuard.admitBundleWrite(bundleRoot, metadataFile, command.overwritePolicy())
                            .allowed()) {
                return rejected(command);
            }
            target = NativeModelTemplateBridge.ExportTarget.bundle(modelFile, baseName, thumbnailFile, metadataFile);
        } else {
            target = NativeModelTemplateBridge.ExportTarget.singleFile(command.file());
        }
        try {
            ops.templateExporter.accept(target);
            if (!Files.isRegularFile(target.modelFile()) || Files.size(target.modelFile()) <= 0L) {
                return failed(command);
            }
            if (target.bundleScoped()
                    && (!Files.isRegularFile(target.metadataFile()) || Files.size(target.metadataFile()) <= 0L)) {
                return failed(command);
            }
            return executed(command);
        } catch (UnsupportedOperationException unavailable) {
            return unavailable(command);
        } catch (IllegalStateException invalidState) {
            return invalidState(command);
        } catch (UncheckedIOException | IllegalArgumentException | IOException failure) {
            return failed(command);
        }
    }

    EditorCommandResult exportEmbeddedModel(final ResolvedEditorFileCommand command) {
        if (!command.bundleScoped() || !ops.admit(command)) return rejected(command);
        final Path bundleRoot = command.file().getParent();
        if (bundleRoot == null) return rejected(command);
        if (ops.editorModelResolver == null
                || !ops.editorModelResolver.authorizesFeature(
                        EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                        EditorMocExportSelectorContract.CAPABILITY_ID,
                        EditorMocExportSelectorContract.REQUIRED_ALIASES)
                || !ops.hasAll(
                        ops.appInstanceAlias,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE)) {
            return unavailable(command);
        }
        final Object source = ops.activeModelSource();
        if (source == null) return invalidState(command);
        final Object currentModel = ops.editorModelResolver.invoke(MODEL_CURRENT_INSTANCE, source);
        if (currentModel == null) return invalidState(command);
        final boolean extendEdge =
                ops.editorModelResolver.hasAlias(EditorMocExportSelectorContract.SET_EXTEND_EDGE_ALIAS);
        final boolean includeDisplayInfo = ops.editorModelResolver.authorizesFeature(
                EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID,
                EditorMocExportSelectorContract.DISPLAY_INFO_ALIASES);
        final boolean includeModelJson =
                hasAllIn(ops.editorModelResolver, EditorMocExportSelectorContract.MODEL_JSON_ALIASES);
        final boolean includePhysicsJson =
                hasAllIn(ops.editorModelResolver, EditorMocExportSelectorContract.PHYSICS_JSON_ALIASES);
        final Path fileName = command.file().getFileName();
        if (fileName == null) return rejected(command);
        final String mocFileName = fileName.toString();
        final String baseName = deriveBundleBaseName(command.file());
        final CubismMocExportSettings settings =
                command.options().orElse(null) instanceof EditorEmbeddedModelExportOptions embeddedOptions
                        ? embeddedOptions.settings()
                        : new CubismMocExportSettings(
                                0f,
                                0f,
                                100f,
                                false,
                                false,
                                false,
                                false,
                                extendEdge,
                                includeDisplayInfo,
                                Optional.empty(),
                                includeModelJson,
                                includePhysicsJson);
        final RuntimeModelExportHooks.Hook exportHook = RuntimeModelExportHooks.active();
        final Path effectiveMocPath =
                exportHook == null ? command.file() : exportHook.resolveTargetSavePath(command.file());
        final String effectiveMocFileName = effectiveMocPath.getFileName() == null
                ? mocFileName
                : effectiveMocPath.getFileName().toString();
        final EditorMocExportAccess access = new EditorMocExportAccess(ops.editorModelResolver);
        final CubismMocExport export =
                access.exportMoc(baseName, effectiveMocFileName, source, currentModel, settings);
        final EditorMocExportBundleLayout layout =
                EditorMocExportBundleLayout.fromExport(baseName, effectiveMocFileName, export);
        final Map<Path, byte[]> companionOutputs = new LinkedHashMap<>();
        final List<CubismExportTexture> textures = export.textures();
        final List<String> texturePaths = layout.texturePaths();
        try {
            final byte[][] encodedTextures = encodeTexturesPng(textures);
            for (int i = 0; i < textures.size(); i++) {
                final Path textureFile = EditorMocExportBundleLayout.resolve(bundleRoot, texturePaths.get(i));
                companionOutputs.put(textureFile, encodedTextures[i]);
            }
        } catch (IOException failure) {
            return failed(command);
        }
        layout.companionJsonFiles(export)
                .forEach((relativePath, json) -> companionOutputs.put(
                        EditorMocExportBundleLayout.resolve(bundleRoot, relativePath),
                        json.getBytes(StandardCharsets.UTF_8)));
        if (!EditorFileUsePointGuard.admitBundleWrite(bundleRoot, effectiveMocPath, command.overwritePolicy())
                .allowed()) {
            return rejected(command);
        }
        for (Path outputPath : companionOutputs.keySet()) {
            if (!EditorFileUsePointGuard.admitBundleWrite(bundleRoot, outputPath, command.overwritePolicy())
                    .allowed()) {
                return rejected(command);
            }
        }
        try {
            if (exportHook != null) {
                final String documentId = resolveActiveModelDocumentId(baseName);
                exportHook.exportRuntimeModel(documentId, command.file(), export.moc3());
            } else {
                final Path parent = effectiveMocPath.getParent();
                if (parent != null && !Files.exists(parent)) {
                    Files.createDirectories(parent);
                }
                Files.write(effectiveMocPath, export.moc3());
            }
            for (Map.Entry<Path, byte[]> entry : companionOutputs.entrySet()) {
                final Path outputPath = entry.getKey();
                final Path parent = outputPath.getParent();
                if (parent != null && !Files.exists(parent)) {
                    Files.createDirectories(parent);
                }
                if (!EditorFileUsePointGuard.admitBundleWrite(bundleRoot, outputPath, command.overwritePolicy())
                        .allowed()) {
                    return rejected(command);
                }
                Files.write(outputPath, entry.getValue());
            }
        } catch (IOException failure) {
            return failed(command);
        }
        return executed(command);
    }

    EditorCommandResult exportPhysicsSettings(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        if (!ops.hasAll(
                ops.appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                PHYSICS_SETTINGS_SET,
                PHYSICS_VERIFIED_SET,
                PHYSICS_EXPORTER_CREATE,
                PHYSICS_EXPORT_JSON)) {
            return unavailable(command);
        }
        final Object source = ops.activeModelSource();
        if (source == null) return invalidState(command);
        final Object physicsSet = ops.resolver.invoke(PHYSICS_SETTINGS_SET, source);
        if (physicsSet == null) return invalidState(command);
        final Object verified = ops.resolver.invoke(PHYSICS_VERIFIED_SET, physicsSet, source, false);
        if (verified == null) return failed(command);
        final Object exporter = ops.resolver.construct(PHYSICS_EXPORTER_CREATE);
        final Object rawJson = ops.resolver.invoke(PHYSICS_EXPORT_JSON, exporter, source, verified);
        if (!(rawJson instanceof String json) || json.isBlank()) return failed(command);
        return writeUtf8(command, json);
    }

    EditorCommandResult modelingTemplate(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        try {
            ops.templateApplier.accept(command.file().toFile());
            return executed(command);
        } catch (UnsupportedOperationException unavailable) {
            return unavailable(command);
        } catch (IllegalStateException invalidState) {
            return invalidState(command);
        } catch (IllegalArgumentException invalidFile) {
            return failed(command);
        }
    }

    EditorCommandResult replaceModel(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        if (!ops.sceneContext.hasSceneAnimationAliases()
                || !ops.hasAll(
                        ANIMATION_CURRENT_SCENE,
                        ANIMATION_RESOURCE_MANAGER,
                        RESOURCE_MANAGER_GET_RESOURCE_FOR,
                        RESOURCE_MANAGER_ROOT_GROUP,
                        RESOURCE_MANAGER_UPDATE_MAP,
                        RESOURCE_GROUP_ADD,
                        SCENE_ALL_TRACKS,
                        TRACK_LIVE2D_MODEL,
                        TRACK_RESET_MODEL,
                        TRACK_RESOURCE_REF,
                        RESOURCE_LINKED_MODEL,
                        RESOURCE_LINKED_MODEL_CREATE,
                        RESOURCE_LINKED_MODEL_RELOAD,
                        RESOURCE_REF_RELOAD,
                        RESOURCE_RELOAD_CONTEXT_COMPANION,
                        RESOURCE_RELOAD_CONTEXT_CREATE)
                || !EditorAnimationModelReplacementService.hasRequiredReplacementAliases(ops.editorModelResolver)) {
            return unavailable(command);
        }
        final Object sceneDoc = ops.sceneContext.activeSceneDocument();
        final Object animation = sceneDoc == null ? null : ops.sceneContext.animation(sceneDoc);
        if (sceneDoc == null || animation == null) return invalidState(command);
        final EditorModelTrackTarget target =
                command.options().orElse(null) instanceof EditorModelTrackSelectionOptions selectionOptions
                        ? selectionOptions.targetTrack()
                        : EditorModelTrackTarget.first();
        final Object modelTrack = ops.resolveLive2DModelTrack(target);
        if (modelTrack == null) return invalidState(command);
        try (EditorAnimationModelReplacementService service = new EditorAnimationModelReplacementService(
                ops.editorModelResolver,
                ops.authoringCoordinator(),
                ops.animationResourceLifecycleEventsSupplier.get())) {
            service.replaceModelOnTrack(
                    sceneDoc, animation, modelTrack, command.file().toFile());
            return executed(command);
        } catch (AnimationResourceVetoedException vetoed) {
            return rejected(command);
        } catch (VerifiedAccessException accessFailure) {
            return accessFailure.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION
                    ? unavailable(command)
                    : failed(command);
        } catch (EditorAmbientTransactionRejection rejected) {
            return invalidState(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    EditorCommandResult replaceModelResource(final ResolvedEditorFileCommand command) {
        if (!ops.admit(command)) return rejected(command);
        if (!ops.sceneContext.hasSceneAnimationAliases()
                || !ops.hasAll(
                        ANIMATION_CURRENT_SCENE,
                        ANIMATION_RESOURCE_MANAGER,
                        RESOURCE_MANAGER_UPDATE_MAP,
                        SCENE_ALL_TRACKS,
                        TRACK_LIVE2D_MODEL,
                        TRACK_RESOURCE_REF,
                        RESOURCE_FILE_BASE,
                        RESOURCE_SET_SRC_FILE,
                        RESOURCE_REF_RELOAD,
                        RESOURCE_LINKED_MODEL_RELOAD,
                        RESOURCE_RELOAD_CONTEXT_COMPANION,
                        RESOURCE_RELOAD_CONTEXT_CREATE)
                || !EditorAnimationModelReplacementService.hasRequiredRelinkAliases(ops.editorModelResolver)) {
            return unavailable(command);
        }
        final Object sceneDoc = ops.sceneContext.activeSceneDocument();
        final Object animation = sceneDoc == null ? null : ops.sceneContext.animation(sceneDoc);
        if (sceneDoc == null || animation == null) return invalidState(command);
        final EditorModelTrackTarget target =
                command.options().orElse(null) instanceof EditorModelTrackSelectionOptions selectionOptions
                        ? selectionOptions.targetTrack()
                        : EditorModelTrackTarget.first();
        final Object modelTrack = ops.resolveLive2DModelTrack(target);
        if (modelTrack == null) return invalidState(command);
        final Object ref = ops.resolver.invoke(TRACK_RESOURCE_REF, modelTrack);
        if (ref == null || !ops.resolver.isInstance(RESOURCE_FILE_BASE, ref)) return invalidState(command);
        try (EditorAnimationModelReplacementService service = new EditorAnimationModelReplacementService(
                ops.editorModelResolver,
                ops.authoringCoordinator(),
                ops.animationResourceLifecycleEventsSupplier.get())) {
            service.relinkResource(sceneDoc, animation, ref, command.file().toFile(), true);
            return executed(command);
        } catch (AnimationResourceVetoedException vetoed) {
            return rejected(command);
        } catch (VerifiedAccessException accessFailure) {
            return accessFailure.failureKind() == VerifiedAccessException.FailureKind.RESOLUTION
                    ? unavailable(command)
                    : failed(command);
        } catch (EditorAmbientTransactionRejection rejected) {
            return invalidState(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    private void registerSimpleUndoIfSupported(
            final Object edit,
            final String label,
            final Runnable redoAction,
            final Runnable undoAction,
            final boolean isParameterImport) {
        if (edit == null
                || ops.editorModelResolver == null
                || !hasAllIn(ops.editorModelResolver, Set.of(UNDO_FACTORY_INSTANCE, UNDO_FACTORY_CREATE, UNDO_ADD))) {
            return;
        }
        final Object redo = ops.editorModelResolver.createFunctionalArgumentProxy(UNDO_FACTORY_CREATE, 2, ignored -> {
            redoAction.run();
            return null;
        });
        final Object undo = ops.editorModelResolver.createFunctionalArgumentProxy(UNDO_FACTORY_CREATE, 3, ignored -> {
            undoAction.run();
            return null;
        });
        final Object updated =
                ops.editorModelResolver.createFunctionalArgumentProxy(UNDO_FACTORY_CREATE, 4, ignored -> {
                    refreshAfterUndo(isParameterImport);
                    return null;
                });
        final Object factory = ops.editorModelResolver.readStaticField(UNDO_FACTORY_INSTANCE);
        final Object simpleUndo =
                ops.editorModelResolver.invoke(UNDO_FACTORY_CREATE, factory, label, Boolean.FALSE, redo, undo, updated);
        final Object accepted = ops.editorModelResolver.invoke(UNDO_ADD, edit, simpleUndo, Boolean.TRUE);
        EditorAuthoringWrite.requireUndoAccepted(accepted, label);
    }

    private void refreshAfterUndo(final boolean isParameterImport) {
        if (ops.editorModelResolver == null || !ops.editorModelResolver.hasAlias(APP_COMPLETE_PACK)) {
            return;
        }
        final Object app = ops.appInstance();
        if (app == null) return;
        final Object completePack = ops.editorModelResolver.invoke(APP_COMPLETE_PACK, app);
        if (completePack == null) return;
        if (isParameterImport) {
            if (ops.editorModelResolver.hasAlias(UPDATE_PARAMETER_PALETTE)) {
                ops.editorModelResolver.invoke(UPDATE_PARAMETER_PALETTE, completePack, Boolean.TRUE);
            }
        } else {
            if (ops.editorModelResolver.hasAlias(UPDATE_PART_PALETTE)) {
                ops.editorModelResolver.invoke(UPDATE_PART_PALETTE, completePack, Boolean.TRUE);
            }
            if (ops.editorModelResolver.hasAlias(UPDATE_DEFORMER_PALETTE)) {
                ops.editorModelResolver.invoke(UPDATE_DEFORMER_PALETTE, completePack, Boolean.TRUE);
            }
        }
        if (ops.editorModelResolver.hasAlias(REPAINT_CANVAS)) {
            ops.editorModelResolver.invoke(REPAINT_CANVAS, completePack, Boolean.TRUE);
        }
    }

    private boolean allObjectNamesMatch(final List<ObjectRenameChange> changes, final boolean expectAfter) {
        for (ObjectRenameChange change : changes) {
            final String actual = stringOrEmpty(ops.resolver.invoke(OBJECT_GET_NAME, change.target()));
            final String expected = expectAfter ? change.afterName() : change.beforeName();
            if (!Objects.equals(actual, expected)) {
                return false;
            }
        }
        return true;
    }

    private ParameterSnapshot snapshotParameter(final Object param) {
        final String name = stringOrEmpty(ops.resolver.invoke(PARAM_GET_NAME, param));
        final float min = numberOrZero(ops.resolver.invoke(PARAM_GET_MIN, param));
        final float def = numberOrZero(ops.resolver.invoke(PARAM_GET_DEFAULT, param));
        final float max = numberOrZero(ops.resolver.invoke(PARAM_GET_MAX, param));
        final boolean repeat = Boolean.TRUE.equals(ops.resolver.invoke(PARAM_IS_REPEAT, param));
        final String desc = stringOrEmpty(ops.resolver.invoke(PARAM_GET_DESCRIPTION, param));
        return new ParameterSnapshot(name, min, def, max, repeat, desc);
    }

    private void applyParameterSnapshot(final Object param, final ParameterSnapshot snapshot) {
        ops.resolver.invoke(PARAM_SET_NAME, param, snapshot.name());
        ops.resolver.invoke(PARAM_SET_MIN, param, snapshot.min());
        ops.resolver.invoke(PARAM_SET_DEFAULT, param, snapshot.defaultValue());
        ops.resolver.invoke(PARAM_SET_MAX, param, snapshot.max());
        ops.resolver.invoke(PARAM_SET_REPEAT, param, snapshot.repeat());
        ops.resolver.invoke(PARAM_SET_DESCRIPTION, param, snapshot.description());
    }

    private boolean allParametersMatch(final List<ParameterChange> changes, final boolean expectAfter) {
        for (ParameterChange change : changes) {
            final ParameterSnapshot actual = snapshotParameter(change.param());
            final ParameterSnapshot expected = expectAfter ? change.after() : change.before();
            if (!actual.equals(expected)) {
                return false;
            }
        }
        return true;
    }

    private static float parseFiniteFloat(final String value) {
        final float parsed = Float.parseFloat(value);
        if (!Float.isFinite(parsed)) {
            throw new IllegalArgumentException("Non-finite float value in CSV: " + value);
        }
        return parsed;
    }

    private static float numberOrZero(final Object value) {
        return value instanceof Number number ? number.floatValue() : 0f;
    }

    private static String stringOrEmpty(final Object value) {
        return value == null ? "" : value.toString();
    }

    private static String deriveTemplateBaseName(final Path targetFile) {
        final Path fileName = targetFile.getFileName();
        if (fileName == null) {
            return DEFAULT_TEMPLATE_BASE_NAME;
        }
        String name = fileName.toString();
        if (name.toLowerCase(Locale.ROOT).endsWith(".cmo3")) {
            name = name.substring(0, name.length() - ".cmo3".length());
        }
        final String cleaned = name.replaceAll("[^A-Za-z0-9._-]", "_");
        if (cleaned.isBlank() || ".".equals(cleaned) || "..".equals(cleaned)) {
            return DEFAULT_TEMPLATE_BASE_NAME;
        }
        return cleaned;
    }

    private static String deriveBundleBaseName(final Path targetFile) {
        return EditorMocExportBundleLayout.deriveBaseNameFromMocPath(targetFile);
    }

    private record ObjectRenameChange(Object target, String beforeName, String afterName) {}

    private record ParameterSnapshot(
            String name, float min, float defaultValue, float max, boolean repeat, String description) {}

    private record ParameterChange(Object param, ParameterSnapshot before, ParameterSnapshot after) {}

    static EditorCommandResult writeUtf8(final ResolvedEditorFileCommand command, final String text) {
        try {
            Files.writeString(command.file(), text, StandardCharsets.UTF_8);
            return executed(command);
        } catch (IOException failure) {
            return failed(command);
        }
    }

    private static List<String[]> readCsv(final ResolvedEditorFileCommand command) {
        try {
            final List<String> lines = Files.readAllLines(command.file(), StandardCharsets.UTF_8);
            final List<String[]> rows = new ArrayList<>(lines.size());
            for (String line : lines) {
                if (line.isBlank()) continue;
                rows.add(parseCsvLine(line));
            }
            return rows;
        } catch (IOException failure) {
            return null;
        }
    }

    private static String[] parseCsvLine(final String line) {
        final List<String> fields = new ArrayList<>();
        final StringBuilder current = new StringBuilder();
        boolean inQuotes = false;
        for (int i = 0; i < line.length(); i++) {
            final char c = line.charAt(i);
            if (inQuotes) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        inQuotes = false;
                    }
                } else {
                    current.append(c);
                }
            } else if (c == '"') {
                inQuotes = true;
            } else if (c == ',') {
                fields.add(current.toString());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        fields.add(current.toString());
        return fields.toArray(String[]::new);
    }

    private String resolveActiveModelDocumentId(final String fallbackName) {
        final Object doc = ops.activeModelingDocument();
        if (doc != null) {
            try {
                final java.lang.reflect.Method uidMethod =
                        dev.turboism.core.reflect.MethodHandleCache.method(doc.getClass(), "getDocumentUID");
                final Object uid = dev.turboism.core.reflect.HostHandleBinder.invokeMethod(uidMethod, doc);
                if (uid instanceof String text && !text.isBlank()) {
                    return text;
                }
            } catch (ReflectiveOperationException | RuntimeException ignored) {
                // Fall back to lifecycle content identity or bundle base name.
            }
            return dev.turboism.adapter.cubism.lifecycle.ProjectContentIdentity.forLifecycleContent(
                    dev.turboism.sdk.cubism.ProjectContentKind.MODEL, doc);
        }
        return fallbackName != null && !fallbackName.isBlank() ? fallbackName : "model";
    }

    private static String escapeCsv(final String value) {
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }
}
