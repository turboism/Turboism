package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.editor.EditorMocExportAccess;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWrite;
import dev.turboism.adapter.cubism.editor.transaction.EditorAuthoringWriter;
import dev.turboism.adapter.cubism.editor.transaction.EditorRefreshRequirement;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorMocExportSelectorContract;
import dev.turboism.sdk.cubism.command.EditorAnimatedGifExportOptions;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorEmbeddedModelExportOptions;
import dev.turboism.sdk.cubism.command.EditorModelTrackSelectionOptions;
import dev.turboism.sdk.cubism.command.EditorModelTrackTarget;
import dev.turboism.sdk.cubism.command.EditorMotionExportOptions;
import dev.turboism.sdk.cubism.command.EditorParameterizedCommand;
import dev.turboism.sdk.cubism.command.EditorPngSequenceExportOptions;
import dev.turboism.sdk.cubism.command.EditorVideoExportOptions;
import dev.turboism.sdk.cubism.model.CubismExportTexture;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import javax.imageio.ImageIO;

/**
 * Headless runtime operations for the typed {@link dev.turboism.sdk.cubism.command.EditorFileCommand}
 * entries. Every entry enforces {@link EditorFileUsePointGuard}, matches {@code UserFileMode},
 * validates active document state, and resolves verified native selectors before mutating or writing.
 */
final class VerifiedEditorFileCommandOperations {

    static final String MODEL_ALL_OBJECTS = "cubism.editor-command.file.model.all-objects";
    static final String MODEL_ALL_PARTS = "cubism.editor-command.file.model.all-parts";
    static final String MODEL_ALL_PARAMETERS = "cubism.editor-command.file.model.all-parameters";
    static final String MODEL_UPDATE_PARAM_INSTANCE = "cubism.editor-command.file.model.update-param-instance";
    static final String OBJECT_GET_ID = "cubism.editor-command.file.object.get-id";
    static final String OBJECT_GET_NAME = "cubism.editor-command.file.object.get-name";
    static final String OBJECT_SET_NAME = "cubism.editor-command.file.object.set-name";
    static final String PARAM_GET_ID = "cubism.editor-command.file.param.get-id";
    static final String PARAM_GET_NAME = "cubism.editor-command.file.param.get-name";
    static final String PARAM_SET_NAME = "cubism.editor-command.file.param.set-name";
    static final String PARAM_GET_MIN = "cubism.editor-command.file.param.get-min";
    static final String PARAM_SET_MIN = "cubism.editor-command.file.param.set-min";
    static final String PARAM_GET_DEFAULT = "cubism.editor-command.file.param.get-default";
    static final String PARAM_SET_DEFAULT = "cubism.editor-command.file.param.set-default";
    static final String PARAM_GET_MAX = "cubism.editor-command.file.param.get-max";
    static final String PARAM_SET_MAX = "cubism.editor-command.file.param.set-max";
    static final String PARAM_IS_REPEAT = "cubism.editor-command.file.param.is-repeat";
    static final String PARAM_SET_REPEAT = "cubism.editor-command.file.param.set-repeat";
    static final String PARAM_GET_DESCRIPTION = "cubism.editor-command.file.param.get-description";
    static final String PARAM_SET_DESCRIPTION = "cubism.editor-command.file.param.set-description";

    static final String PHYSICS_SETTINGS_SET = "cubism.editor-command.file.physics.settings-set";
    static final String PHYSICS_VERIFIED_SET = "cubism.editor-command.file.physics.verified-set";
    static final String PHYSICS_EXPORTER_CREATE = "cubism.editor-command.file.physics.exporter-create";
    static final String PHYSICS_EXPORT_JSON = "cubism.editor-command.file.physics.export-json";

    static final String SCENE_ANIMATION = "cubism.editor-command.file.scene.animation";
    static final String ANIMATION_CURRENT_SCENE = "cubism.editor-command.file.animation.current-scene";
    static final String SCENE_ALL_TRACKS = "cubism.editor-command.file.scene.all-tracks";
    static final String TRACK_LIVE2D_MODEL = "cubism.editor-command.file.track.live2d-model";
    static final String TRACK_RESET_MODEL = "cubism.editor-command.file.track.reset-model";
    static final String TRACK_RESOURCE_REF = "cubism.editor-command.file.track.resource-ref";
    static final String RESOURCE_LINKED_MODEL_CREATE = "cubism.editor-command.file.resource.linked-model-create";
    static final String RESOURCE_FILE_BASE = "cubism.editor-command.file.resource.file-base";
    static final String RESOURCE_SET_SRC_FILE = "cubism.editor-command.file.resource.set-src-file";
    static final String RESOURCE_FIRE_RELOAD = "cubism.editor-command.file.resource.fire-reload";

    static final String IMPORT_SCENE_INSTANCE = "cubism.editor-command.file.import-scene.instance";
    static final String IMPORT_SCENE_EXECUTE = "cubism.editor-command.file.import-scene.execute";

    static final String EXPORT_TEMPLATE_INSTANCE = "cubism.editor-command.file.export-template.instance";
    static final String EXPORT_TEMPLATE_META_CREATE = "cubism.editor-command.file.export-template.meta-create";
    static final String EXPORT_TEMPLATE_EXECUTE = "cubism.editor-command.file.export-template.execute";

    static final String MOTION_EXPORTER_CREATE = "cubism.editor-command.file.motion.exporter-create";
    static final String MOTION_EXPORT_JSON = "cubism.editor-command.file.motion.export-json";
    static final String MOTION_RESULT_SUCCESS = "cubism.editor-command.file.motion.result-success";
    static final String MOTION_RESULT_JSON = "cubism.editor-command.file.motion.result-json";

    static final String MEDIA_APP_CTRL_INSTANCE = "cubism.editor-command.file.media.app-ctrl-instance";
    static final String MEDIA_SCENE_WIDTH = "cubism.editor-command.file.media.scene-width";
    static final String MEDIA_SCENE_HEIGHT = "cubism.editor-command.file.media.scene-height";
    static final String MEDIA_CANVAS_CREATE = "cubism.editor-command.file.media.canvas-create";
    static final String MEDIA_ARRAY_LIST_CREATE = "cubism.editor-command.file.media.array-list-create";
    static final String MEDIA_FRAME_TIME_CREATE = "cubism.editor-command.file.media.frame-time-create";
    static final String MEDIA_FRAME_TIME_SET = "cubism.editor-command.file.media.frame-time-set";
    static final String MEDIA_RENDER_CTX_CREATE = "cubism.editor-command.file.media.render-ctx-create";
    static final String MEDIA_RENDER_CTX_DISPOSE = "cubism.editor-command.file.media.render-ctx-dispose";
    static final String MEDIA_EXPORT_FRAME_PNG = "cubism.editor-command.file.media.export-frame-png";
    static final String MEDIA_EXPORT_GIF = "cubism.editor-command.file.media.export-gif";
    static final String SCENE_MOVIE_INFO = "cubism.editor-command.file.scene.movie-info";
    static final String MOVIE_INFO_FPS = "cubism.editor-command.file.movie-info.fps";
    static final String MOVIE_INFO_DURATION = "cubism.editor-command.file.movie-info.duration";

    static final String CREATE_SCENE_FROM_SOUNDS_INSTANCE =
            "cubism.editor-command.file.create-scene-from-sounds.instance";
    static final String CREATE_SCENE_FROM_SOUNDS_EXECUTE =
            "cubism.editor-command.file.create-scene-from-sounds.execute";

    private static final String MODEL_CURRENT_INSTANCE = "cubism.editor-model.model-source.current-instance";
    static final String TRACK_SOURCE_GUID = "cubism.editor-model.track-source.guid";
    static final String TRACK_SOURCE_NAME = "cubism.editor-model.track-source.name";
    static final String GUID_VALUE = "cubism.editor-model.guid.value";
    private static final String UNDO_FACTORY_INSTANCE = "cubism.editor-model.undo.local-simple-factory-instance";
    private static final String UNDO_FACTORY_CREATE = "cubism.editor-model.undo.local-simple-factory-create";
    private static final String UNDO_ADD = "cubism.editor-model.undo.add";
    private static final String APP_COMPLETE_PACK = "cubism.editor-model.app-controller.complete-pack";
    private static final String UPDATE_PART_PALETTE = "cubism.editor-model.complete-pack.update-part-palette";
    private static final String UPDATE_DEFORMER_PALETTE = "cubism.editor-model.complete-pack.update-deformer-palette";
    private static final String UPDATE_PARAMETER_PALETTE = "cubism.editor-model.complete-pack.update-parameter";
    private static final String REPAINT_CANVAS = "cubism.editor-model.complete-pack.repaint-canvas";
    private static final String CSV_MODEL_IDS_OP = "cubism.file.csv-import-model-ids";
    private static final String CSV_MODEL_IDS_LABEL = "Turboism CSV Import Model IDs";
    private static final String CSV_PARAM_IDS_OP = "cubism.file.csv-import-model-ids-parameter";
    private static final String CSV_PARAM_IDS_LABEL = "Turboism CSV Import Parameter IDs";
    private static final String DEFAULT_BUNDLE_BASE_NAME = "model";

    private final VerifiedMemberResolver resolver;
    private final VerifiedMemberResolver editorModelResolver;
    private final String appInstanceAlias;
    private final EditorAuthoringWriter authoringWriter;
    private final Consumer<File> templateApplier;

    VerifiedEditorFileCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias) {
        this(resolver, editorModelResolver, appInstanceAlias, null, null);
    }

    VerifiedEditorFileCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final EditorAuthoringWriter authoringWriter) {
        this(resolver, editorModelResolver, appInstanceAlias, authoringWriter, null);
    }

    VerifiedEditorFileCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias,
            final EditorAuthoringWriter authoringWriter,
            final Consumer<File> templateApplier) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.editorModelResolver = editorModelResolver;
        this.appInstanceAlias = Objects.requireNonNull(appInstanceAlias, "appInstanceAlias");
        this.authoringWriter = authoringWriter;
        this.templateApplier = templateApplier == null
                ? file -> {
                    throw new UnsupportedOperationException("Native Model Template service is unavailable");
                }
                : templateApplier;
    }

    EditorCommandResult csvExportModelIds(final ResolvedEditorFileCommand command) {
        if (!admit(command)) return rejected(command);
        if (!hasAll(
                appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                MODEL_ALL_OBJECTS,
                OBJECT_GET_ID,
                OBJECT_GET_NAME)) {
            return unavailable(command);
        }
        final Object source = activeModelSource();
        if (source == null) return invalidState(command);
        final Object rawObjects = resolver.invoke(MODEL_ALL_OBJECTS, source);
        if (!(rawObjects instanceof List<?> objects)) return failed(command);
        final StringBuilder csv = new StringBuilder("Id,Name\n");
        for (Object obj : objects) {
            final Object id = resolver.invoke(OBJECT_GET_ID, obj);
            final Object name = resolver.invoke(OBJECT_GET_NAME, obj);
            csv.append(escapeCsv(id == null ? "" : id.toString()))
                    .append(',')
                    .append(escapeCsv(name == null ? "" : name.toString()))
                    .append('\n');
        }
        return writeUtf8(command, csv.toString());
    }

    EditorCommandResult csvImportModelIds(final ResolvedEditorFileCommand command) {
        if (!admit(command)) return rejected(command);
        if (authoringWriter == null
                || !hasAll(
                        appInstanceAlias,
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
        final Object source = activeModelSource();
        if (source == null) return invalidState(command);
        final List<String[]> rows = readCsv(command);
        if (rows == null) return failed(command);
        final Object rawObjects = resolver.invoke(MODEL_ALL_OBJECTS, source);
        if (!(rawObjects instanceof List<?> objects)) return failed(command);
        final Map<String, Object> byId = new HashMap<>();
        for (Object obj : objects) {
            final Object id = resolver.invoke(OBJECT_GET_ID, obj);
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
            final String beforeName = stringOrEmpty(resolver.invoke(OBJECT_GET_NAME, target));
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
                resolver.invoke(OBJECT_SET_NAME, change.target(), change.afterName());
            }
        };
        final Runnable restoreAll = () -> {
            for (int i = changes.size() - 1; i >= 0; i--) {
                final ObjectRenameChange change = changes.get(i);
                resolver.invoke(OBJECT_SET_NAME, change.target(), change.beforeName());
            }
        };
        try {
            authoringWriter.apply(EditorAuthoringWrite.of(CSV_MODEL_IDS_OP, CSV_MODEL_IDS_LABEL)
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
        if (!admit(command)) return rejected(command);
        if (!hasAll(
                appInstanceAlias,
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
        final Object source = activeModelSource();
        if (source == null) return invalidState(command);
        final Object rawParams = resolver.invoke(MODEL_ALL_PARAMETERS, source);
        if (!(rawParams instanceof List<?> params)) return failed(command);
        final StringBuilder csv = new StringBuilder("Id,Name,Min,Default,Max,Repeat,Description\n");
        for (Object param : params) {
            final Object id = resolver.invoke(PARAM_GET_ID, param);
            final Object name = resolver.invoke(PARAM_GET_NAME, param);
            final Object min = resolver.invoke(PARAM_GET_MIN, param);
            final Object def = resolver.invoke(PARAM_GET_DEFAULT, param);
            final Object max = resolver.invoke(PARAM_GET_MAX, param);
            final Object repeat = resolver.invoke(PARAM_IS_REPEAT, param);
            final Object desc = resolver.invoke(PARAM_GET_DESCRIPTION, param);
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
        if (!admit(command)) return rejected(command);
        if (authoringWriter == null
                || !hasAll(
                        appInstanceAlias,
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
        final Object source = activeModelSource();
        if (source == null) return invalidState(command);
        final List<String[]> rows = readCsv(command);
        if (rows == null) return failed(command);
        final Object rawParams = resolver.invoke(MODEL_ALL_PARAMETERS, source);
        if (!(rawParams instanceof List<?> params)) return failed(command);
        final Map<String, Object> byId = new HashMap<>();
        for (Object param : params) {
            final Object id = resolver.invoke(PARAM_GET_ID, param);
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
            resolver.invoke(MODEL_UPDATE_PARAM_INSTANCE, source, true);
        };
        final Runnable restoreAll = () -> {
            for (int i = changes.size() - 1; i >= 0; i--) {
                final ParameterChange change = changes.get(i);
                applyParameterSnapshot(change.param(), change.before());
            }
            resolver.invoke(MODEL_UPDATE_PARAM_INSTANCE, source, true);
        };
        try {
            authoringWriter.apply(EditorAuthoringWrite.of(CSV_PARAM_IDS_OP, CSV_PARAM_IDS_LABEL)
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
        if (!admit(command)) return rejected(command);
        if (!hasAll(
                appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT,
                VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_CONTENT,
                IMPORT_SCENE_INSTANCE,
                IMPORT_SCENE_EXECUTE)) {
            return unavailable(command);
        }
        final Object sceneDoc = activeSceneDocument();
        if (sceneDoc == null) return invalidState(command);
        final Object content =
                resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_CONTENT, sceneDoc);
        if (content == null) return invalidState(command);
        final Object importer = resolver.readStaticField(IMPORT_SCENE_INSTANCE);
        resolver.invoke(IMPORT_SCENE_EXECUTE, importer, List.of(command.file().toFile()), List.of(content), null);
        return executed(command);
    }

    EditorCommandResult exportAsTemplate(final ResolvedEditorFileCommand command) {
        if (!admit(command)) return rejected(command);
        if (!hasAll(
                appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                EXPORT_TEMPLATE_INSTANCE,
                EXPORT_TEMPLATE_META_CREATE,
                EXPORT_TEMPLATE_EXECUTE)) {
            return unavailable(command);
        }
        final Object source = activeModelSource();
        if (source == null) return invalidState(command);
        final File target = command.file().toFile();
        final String name = target.getName();
        final Object exporter = resolver.readStaticField(EXPORT_TEMPLATE_INSTANCE);
        final Object meta = resolver.construct(EXPORT_TEMPLATE_META_CREATE, name, "", "", "", List.of());
        resolver.invoke(EXPORT_TEMPLATE_EXECUTE, exporter, target, meta, source);
        return executed(command);
    }

    EditorCommandResult exportEmbeddedModel(final ResolvedEditorFileCommand command) {
        if (!command.bundleScoped() || !admit(command)) return rejected(command);
        final Path bundleRoot = command.file().getParent();
        if (bundleRoot == null) return rejected(command);
        if (editorModelResolver == null
                || !editorModelResolver.authorizesFeature(
                        EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                        EditorMocExportSelectorContract.CAPABILITY_ID,
                        EditorMocExportSelectorContract.REQUIRED_ALIASES)
                || !hasAll(
                        appInstanceAlias,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE)) {
            return unavailable(command);
        }
        final Object source = activeModelSource();
        if (source == null) return invalidState(command);
        final Object currentModel = editorModelResolver.invoke(MODEL_CURRENT_INSTANCE, source);
        if (currentModel == null) return invalidState(command);
        final boolean extendEdge = editorModelResolver.hasAlias(EditorMocExportSelectorContract.SET_EXTEND_EDGE_ALIAS);
        final boolean includeDisplayInfo = editorModelResolver.authorizesFeature(
                EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                EditorMocExportSelectorContract.DISPLAY_INFO_CAPABILITY_ID,
                EditorMocExportSelectorContract.DISPLAY_INFO_ALIASES);
        final boolean includeModelJson =
                hasAllIn(editorModelResolver, EditorMocExportSelectorContract.MODEL_JSON_ALIASES);
        final boolean includePhysicsJson =
                hasAllIn(editorModelResolver, EditorMocExportSelectorContract.PHYSICS_JSON_ALIASES);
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
        final EditorMocExportAccess access = new EditorMocExportAccess(editorModelResolver);
        final CubismMocExport export = access.exportMoc(baseName, source, currentModel, settings);
        final Map<Path, byte[]> outputs = new LinkedHashMap<>();
        outputs.put(command.file(), export.moc3());
        final List<CubismExportTexture> textures = export.textures();
        final Path textureDir = bundleRoot.resolve(baseName + ".2048");
        try {
            for (int i = 0; i < textures.size(); i++) {
                final Path textureFile = textureDir.resolve(String.format(Locale.ROOT, "texture_%02d.png", i));
                outputs.put(textureFile, encodeTexturePng(textures.get(i)));
            }
        } catch (IOException failure) {
            return failed(command);
        }
        export.modelJson()
                .ifPresent(json -> outputs.put(
                        bundleRoot.resolve(baseName + ".model3.json"), json.getBytes(StandardCharsets.UTF_8)));
        export.physicsJson()
                .ifPresent(json -> outputs.put(
                        bundleRoot.resolve(baseName + ".physics3.json"), json.getBytes(StandardCharsets.UTF_8)));
        export.displayInfoJson()
                .ifPresent(json -> outputs.put(
                        bundleRoot.resolve(baseName + ".cdi3.json"), json.getBytes(StandardCharsets.UTF_8)));
        for (Path outputPath : outputs.keySet()) {
            if (!EditorFileUsePointGuard.admitBundleWrite(bundleRoot, outputPath, command.overwritePolicy())
                    .allowed()) {
                return rejected(command);
            }
        }
        try {
            for (Map.Entry<Path, byte[]> entry : outputs.entrySet()) {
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

    EditorCommandResult exportMotion(final ResolvedEditorFileCommand command) {
        if (!admit(command)) return rejected(command);
        if (!hasAll(
                appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT,
                SCENE_ANIMATION,
                ANIMATION_CURRENT_SCENE,
                SCENE_ALL_TRACKS,
                TRACK_LIVE2D_MODEL,
                MOTION_EXPORTER_CREATE,
                MOTION_EXPORT_JSON)) {
            return unavailable(command);
        }
        final Object sceneDoc = activeSceneDocument();
        if (sceneDoc == null) return invalidState(command);
        final EditorMotionExportOptions motionOptions =
                command.options().orElse(null) instanceof EditorMotionExportOptions explicit
                        ? explicit
                        : EditorMotionExportOptions.defaults();
        final Object modelTrack = resolveLive2DModelTrack(motionOptions.targetTrack());
        if (modelTrack == null) return invalidState(command);
        final Object exporter = resolver.construct(MOTION_EXPORTER_CREATE);
        final Object rawResult = resolver.invoke(
                MOTION_EXPORT_JSON,
                exporter,
                sceneDoc,
                modelTrack,
                motionOptions.bakeAnimation(),
                motionOptions.startFrame(),
                motionOptions.endFrame(),
                motionOptions.fps(),
                motionOptions.valueDecimalPlaces(),
                motionOptions.timeDecimalPlaces(),
                motionOptions.useBezier(),
                motionOptions.loop(),
                motionOptions.exportUserData());
        final String json;
        if (rawResult instanceof String text) {
            json = text;
        } else if (rawResult != null
                && hasAll(MOTION_RESULT_SUCCESS, MOTION_RESULT_JSON)
                && resolver.isInstance(MOTION_RESULT_SUCCESS, rawResult)) {
            final Object unwrapped = resolver.invoke(MOTION_RESULT_JSON, rawResult);
            json = unwrapped instanceof String text ? text : null;
        } else {
            json = null;
        }
        if (json == null || json.isBlank()) return failed(command);
        return writeUtf8(command, json);
    }

    EditorCommandResult exportPhysicsSettings(final ResolvedEditorFileCommand command) {
        if (!admit(command)) return rejected(command);
        if (!hasAll(
                appInstanceAlias,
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
        final Object source = activeModelSource();
        if (source == null) return invalidState(command);
        final Object physicsSet = resolver.invoke(PHYSICS_SETTINGS_SET, source);
        if (physicsSet == null) return invalidState(command);
        final Object verified = resolver.invoke(PHYSICS_VERIFIED_SET, physicsSet, source, false);
        if (verified == null) return failed(command);
        final Object exporter = resolver.construct(PHYSICS_EXPORTER_CREATE);
        final Object rawJson = resolver.invoke(PHYSICS_EXPORT_JSON, exporter, source, verified);
        if (!(rawJson instanceof String json) || json.isBlank()) return failed(command);
        return writeUtf8(command, json);
    }

    EditorCommandResult modelingTemplate(final ResolvedEditorFileCommand command) {
        if (!admit(command)) return rejected(command);
        try {
            templateApplier.accept(command.file().toFile());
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
        if (!admit(command)) return rejected(command);
        if (!hasAll(
                appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT,
                SCENE_ANIMATION,
                ANIMATION_CURRENT_SCENE,
                SCENE_ALL_TRACKS,
                TRACK_LIVE2D_MODEL,
                TRACK_RESET_MODEL,
                RESOURCE_LINKED_MODEL_CREATE)) {
            return unavailable(command);
        }
        final EditorModelTrackTarget target =
                command.options().orElse(null) instanceof EditorModelTrackSelectionOptions selectionOptions
                        ? selectionOptions.targetTrack()
                        : EditorModelTrackTarget.first();
        final Object modelTrack = resolveLive2DModelTrack(target);
        if (modelTrack == null) return invalidState(command);
        final Object linkedModel =
                resolver.construct(RESOURCE_LINKED_MODEL_CREATE, command.file().toFile());
        resolver.invoke(TRACK_RESET_MODEL, modelTrack, linkedModel);
        return executed(command);
    }

    EditorCommandResult replaceModelResource(final ResolvedEditorFileCommand command) {
        if (!admit(command)) return rejected(command);
        if (!hasAll(
                appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT,
                SCENE_ANIMATION,
                ANIMATION_CURRENT_SCENE,
                SCENE_ALL_TRACKS,
                TRACK_LIVE2D_MODEL,
                TRACK_RESOURCE_REF,
                RESOURCE_FILE_BASE,
                RESOURCE_SET_SRC_FILE,
                RESOURCE_FIRE_RELOAD)) {
            return unavailable(command);
        }
        final EditorModelTrackTarget target =
                command.options().orElse(null) instanceof EditorModelTrackSelectionOptions selectionOptions
                        ? selectionOptions.targetTrack()
                        : EditorModelTrackTarget.first();
        final Object modelTrack = resolveLive2DModelTrack(target);
        if (modelTrack == null) return invalidState(command);
        final Object ref = resolver.invoke(TRACK_RESOURCE_REF, modelTrack);
        if (ref == null || !resolver.isInstance(RESOURCE_FILE_BASE, ref)) return invalidState(command);
        resolver.invoke(RESOURCE_SET_SRC_FILE, ref, command.file().toFile());
        resolver.invoke(RESOURCE_FIRE_RELOAD, ref);
        return executed(command);
    }

    EditorCommandResult exportSceneAsPngSequence(final ResolvedEditorFileCommand command) {
        if (!command.bundleScoped()) return rejected(command);
        if (!admit(command)) return rejected(command);
        final EditorPngSequenceExportOptions options;
        if (command.options().isPresent()) {
            if (!(command.options().get() instanceof EditorPngSequenceExportOptions typed)) {
                return rejected(command);
            }
            options = typed;
        } else {
            options = EditorPngSequenceExportOptions.defaults();
        }
        if (!hasAll(
                appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT,
                SCENE_MOVIE_INFO,
                MOVIE_INFO_DURATION,
                MEDIA_APP_CTRL_INSTANCE,
                MEDIA_SCENE_WIDTH,
                MEDIA_SCENE_HEIGHT,
                MEDIA_FRAME_TIME_CREATE,
                MEDIA_FRAME_TIME_SET,
                MEDIA_RENDER_CTX_CREATE,
                MEDIA_RENDER_CTX_DISPOSE,
                MEDIA_EXPORT_FRAME_PNG)) {
            return unavailable(command);
        }
        final Object sceneDoc = activeSceneDocument();
        if (sceneDoc == null) return invalidState(command);
        final SceneExportBounds bounds = resolveSceneExportBounds(
                sceneDoc, options.width(), options.height(), options.fps(), options.startFrame(), options.endFrame());
        if (bounds == null) return invalidState(command);
        final Path target = command.file();
        final Path outputDir;
        final String baseName;
        if (Files.isDirectory(target)) {
            outputDir = target;
            baseName = "frame";
        } else {
            outputDir = target.getParent() != null ? target.getParent() : Path.of(".");
            baseName = stripExtension(
                    target.getFileName() == null
                            ? "frame"
                            : target.getFileName().toString());
        }
        final Object appCtrlImpl = resolver.readStaticField(MEDIA_APP_CTRL_INSTANCE);
        if (appCtrlImpl == null) return unavailable(command);
        final Object renderCtx =
                createRenderContext(sceneDoc, bounds.width(), bounds.height(), options.transparentBackground());
        if (renderCtx == null) return failed(command);
        try {
            final Object frameTime = resolver.construct(MEDIA_FRAME_TIME_CREATE, bounds.startFrame());
            final String format = "%s_%0" + options.zeroPadDigits() + "d.png";
            Path firstFrame = null;
            for (int frame = bounds.startFrame(); frame <= bounds.endFrame(); frame++) {
                resolver.invoke(MEDIA_FRAME_TIME_SET, frameTime, frame);
                final Path frameFile = outputDir.resolve(String.format(Locale.ROOT, format, baseName, frame));
                resolver.invoke(
                        MEDIA_EXPORT_FRAME_PNG,
                        appCtrlImpl,
                        renderCtx,
                        frameTime,
                        frameFile.toFile(),
                        null,
                        options.transparentBackground(),
                        Boolean.FALSE);
                if (firstFrame == null) {
                    firstFrame = frameFile;
                }
            }
            if (!Files.isDirectory(target)
                    && firstFrame != null
                    && Files.exists(firstFrame)
                    && !firstFrame.equals(target)) {
                try {
                    Files.copy(firstFrame, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored) {
                    // Sequence files were written to the target directory; best-effort anchor copy.
                }
            }
            return executed(command);
        } catch (RuntimeException failure) {
            return failed(command);
        } finally {
            resolver.invoke(MEDIA_RENDER_CTX_DISPOSE, renderCtx);
        }
    }

    EditorCommandResult exportSceneAsAnimatedGif(final ResolvedEditorFileCommand command) {
        if (!admit(command)) return rejected(command);
        final EditorAnimatedGifExportOptions options;
        if (command.options().isPresent()) {
            if (!(command.options().get() instanceof EditorAnimatedGifExportOptions typed)) {
                return rejected(command);
            }
            options = typed;
        } else {
            options = EditorAnimatedGifExportOptions.defaults();
        }
        if (!hasAll(
                appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT,
                SCENE_MOVIE_INFO,
                MOVIE_INFO_FPS,
                MOVIE_INFO_DURATION,
                MEDIA_APP_CTRL_INSTANCE,
                MEDIA_SCENE_WIDTH,
                MEDIA_SCENE_HEIGHT,
                MEDIA_CANVAS_CREATE,
                MEDIA_ARRAY_LIST_CREATE,
                MEDIA_EXPORT_GIF)) {
            return unavailable(command);
        }
        final Object sceneDoc = activeSceneDocument();
        if (sceneDoc == null) return invalidState(command);
        final SceneExportBounds bounds = resolveSceneExportBounds(
                sceneDoc, options.width(), options.height(), options.fps(), options.startFrame(), options.endFrame());
        if (bounds == null) return invalidState(command);
        final Object appCtrlImpl = resolver.readStaticField(MEDIA_APP_CTRL_INSTANCE);
        if (appCtrlImpl == null) return unavailable(command);
        try {
            final Object canvas = resolver.construct(MEDIA_CANVAS_CREATE, bounds.width(), bounds.height());
            final Object list1 = resolver.construct(MEDIA_ARRAY_LIST_CREATE);
            final Object list2 = resolver.construct(MEDIA_ARRAY_LIST_CREATE);
            final boolean hasExtraGifBool =
                    resolver.verifiedSelector(MEDIA_EXPORT_GIF).descriptor().contains("IZIZZZZD");
            final Object rawResult;
            if (hasExtraGifBool) {
                rawResult = resolver.invokeStatic(
                        MEDIA_EXPORT_GIF,
                        appCtrlImpl,
                        sceneDoc,
                        bounds.width(),
                        bounds.height(),
                        canvas,
                        bounds.startFrame(),
                        bounds.endFrame(),
                        (int) Math.max(1L, Math.round(bounds.fps())),
                        command.file().toFile(),
                        options.loop() ? 0 : 1,
                        options.transparentBackground(),
                        options.quality(),
                        Boolean.FALSE,
                        Boolean.FALSE,
                        Boolean.FALSE,
                        Boolean.FALSE,
                        bounds.fps(),
                        null,
                        list1,
                        list2);
            } else {
                rawResult = resolver.invokeStatic(
                        MEDIA_EXPORT_GIF,
                        appCtrlImpl,
                        sceneDoc,
                        bounds.width(),
                        bounds.height(),
                        canvas,
                        bounds.startFrame(),
                        bounds.endFrame(),
                        (int) Math.max(1L, Math.round(bounds.fps())),
                        command.file().toFile(),
                        options.loop() ? 0 : 1,
                        options.transparentBackground(),
                        options.quality(),
                        Boolean.FALSE,
                        Boolean.FALSE,
                        Boolean.FALSE,
                        bounds.fps(),
                        null,
                        list1,
                        list2);
            }
            return Boolean.TRUE.equals(rawResult) ? executed(command) : failed(command);
        } catch (RuntimeException failure) {
            return failed(command);
        }
    }

    private static final long VIDEO_ENCODE_TIMEOUT_SECONDS = 300L;

    record VideoRenderStaging(
            EditorCommandResult immediateResult, Path tempDir, double fps, EditorVideoExportOptions options) {}

    EditorCommandResult exportSceneAsVideo(final ResolvedEditorFileCommand command) {
        final VideoRenderStaging staging = renderVideoFramesOnEdt(command);
        if (staging.immediateResult() != null) {
            return staging.immediateResult();
        }
        return encodeRenderedVideoOffEdt(command, staging);
    }

    /** Renders scene PNG frames on the Cubism UI thread and disposes the native render context before encoding. */
    VideoRenderStaging renderVideoFramesOnEdt(final ResolvedEditorFileCommand command) {
        if (!admit(command)) return new VideoRenderStaging(rejected(command), null, 0.0, null);
        final EditorVideoExportOptions options;
        if (command.options().isPresent()) {
            if (!(command.options().get() instanceof EditorVideoExportOptions typed)) {
                return new VideoRenderStaging(rejected(command), null, 0.0, null);
            }
            options = typed;
        } else {
            options = EditorVideoExportOptions.defaults();
        }
        if (options.includeAudio()) {
            return new VideoRenderStaging(unavailable(command), null, 0.0, null);
        }
        if (!hasAll(
                appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT,
                SCENE_MOVIE_INFO,
                MOVIE_INFO_FPS,
                MOVIE_INFO_DURATION,
                MEDIA_APP_CTRL_INSTANCE,
                MEDIA_SCENE_WIDTH,
                MEDIA_SCENE_HEIGHT,
                MEDIA_FRAME_TIME_CREATE,
                MEDIA_FRAME_TIME_SET,
                MEDIA_RENDER_CTX_CREATE,
                MEDIA_RENDER_CTX_DISPOSE,
                MEDIA_EXPORT_FRAME_PNG)) {
            return new VideoRenderStaging(unavailable(command), null, 0.0, null);
        }
        final Object sceneDoc = activeSceneDocument();
        if (sceneDoc == null) return new VideoRenderStaging(invalidState(command), null, 0.0, null);
        final SceneExportBounds bounds = resolveSceneExportBounds(
                sceneDoc, options.width(), options.height(), options.fps(), options.startFrame(), options.endFrame());
        if (bounds == null) return new VideoRenderStaging(invalidState(command), null, 0.0, null);
        final Object appCtrlImpl = resolver.readStaticField(MEDIA_APP_CTRL_INSTANCE);
        if (appCtrlImpl == null) return new VideoRenderStaging(unavailable(command), null, 0.0, null);
        Path tempDir = null;
        Object renderCtx = null;
        boolean staged = false;
        try {
            tempDir = Files.createTempDirectory("turboism-video-export-");
            renderCtx = createRenderContext(sceneDoc, bounds.width(), bounds.height(), options.transparentBackground());
            if (renderCtx == null) return new VideoRenderStaging(failed(command), null, 0.0, null);
            final Object frameTime = resolver.construct(MEDIA_FRAME_TIME_CREATE, bounds.startFrame());
            int frameIndex = 0;
            for (int frame = bounds.startFrame(); frame <= bounds.endFrame(); frame++) {
                resolver.invoke(MEDIA_FRAME_TIME_SET, frameTime, frame);
                final Path frameFile = tempDir.resolve(String.format(Locale.ROOT, "frame_%06d.png", frameIndex++));
                resolver.invoke(
                        MEDIA_EXPORT_FRAME_PNG,
                        appCtrlImpl,
                        renderCtx,
                        frameTime,
                        frameFile.toFile(),
                        null,
                        options.transparentBackground(),
                        Boolean.FALSE);
            }
            staged = true;
            return new VideoRenderStaging(null, tempDir, bounds.fps(), options);
        } catch (IOException | RuntimeException failure) {
            return new VideoRenderStaging(failed(command), null, 0.0, null);
        } finally {
            if (renderCtx != null) {
                resolver.invoke(MEDIA_RENDER_CTX_DISPOSE, renderCtx);
            }
            if (!staged && tempDir != null) {
                deleteDirectoryQuietly(tempDir);
            }
        }
    }

    /** Encodes staged PNG frames through ffmpeg off the UI thread with discarded output and a bounded timeout. */
    EditorCommandResult encodeRenderedVideoOffEdt(
            final ResolvedEditorFileCommand command, final VideoRenderStaging staging) {
        final Path tempDir = staging.tempDir();
        try {
            final List<String> ffmpegCmd =
                    buildVideoEncodeCommand(tempDir, command.file(), staging.fps(), staging.options());
            final Process process;
            try {
                process = new ProcessBuilder(ffmpegCmd)
                        .redirectErrorStream(true)
                        .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                        .start();
            } catch (IOException launchFailure) {
                return unavailable(command);
            }
            final boolean finished =
                    process.waitFor(VIDEO_ENCODE_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return failed(command);
            }
            return process.exitValue() == 0 ? executed(command) : failed(command);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return failed(command);
        } catch (RuntimeException failure) {
            return failed(command);
        } finally {
            if (tempDir != null) {
                deleteDirectoryQuietly(tempDir);
            }
        }
    }

    EditorCommandResult createSceneFromSounds(final List<File> soundFiles, final Optional<String> targetModelName) {
        final String commandId = EditorParameterizedCommand.CREATE_SCENE_FROM_SOUNDS.id();
        if (soundFiles == null || soundFiles.isEmpty()) {
            return new EditorCommandResult(EditorCommandResult.Status.REJECTED, commandId);
        }
        if (!hasAll(
                appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT,
                SCENE_ANIMATION,
                ANIMATION_CURRENT_SCENE,
                SCENE_ALL_TRACKS,
                TRACK_LIVE2D_MODEL,
                TRACK_RESOURCE_REF,
                CREATE_SCENE_FROM_SOUNDS_INSTANCE,
                CREATE_SCENE_FROM_SOUNDS_EXECUTE)) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
        }
        final Object app = appInstance();
        if (app == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final EditorModelTrackTarget target = targetModelName.isPresent()
                ? EditorModelTrackTarget.byId(targetModelName.get())
                : EditorModelTrackTarget.first();
        final Object modelTrack = resolveLive2DModelTrack(target);
        if (modelTrack == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object linkedModel = resolver.invoke(TRACK_RESOURCE_REF, modelTrack);
        if (linkedModel == null) {
            return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, commandId);
        }
        final Object timelineHelper = resolver.readStaticField(CREATE_SCENE_FROM_SOUNDS_INSTANCE);
        if (timelineHelper == null) {
            return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, commandId);
        }
        try {
            resolver.invokeStatic(
                    CREATE_SCENE_FROM_SOUNDS_EXECUTE, timelineHelper, app, linkedModel, List.copyOf(soundFiles));
            return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, commandId);
        } catch (RuntimeException failure) {
            return new EditorCommandResult(EditorCommandResult.Status.FAILED, commandId);
        }
    }

    private Object createRenderContext(
            final Object sceneDoc, final int width, final int height, final boolean transparent) {
        final boolean hasExtraRenderFlag =
                resolver.verifiedSelector(MEDIA_RENDER_CTX_CREATE).descriptor().endsWith("ZZZ)V");
        if (hasExtraRenderFlag) {
            return resolver.construct(
                    MEDIA_RENDER_CTX_CREATE, sceneDoc, width, height, transparent, Boolean.FALSE, Boolean.FALSE);
        }
        return resolver.construct(MEDIA_RENDER_CTX_CREATE, sceneDoc, width, height, transparent, Boolean.FALSE);
    }

    private SceneExportBounds resolveSceneExportBounds(
            final Object sceneDoc,
            final int requestedWidth,
            final int requestedHeight,
            final double requestedFps,
            final int requestedStartFrame,
            final int requestedEndFrame) {
        final Object rawW = resolver.invoke(MEDIA_SCENE_WIDTH, sceneDoc);
        final Object rawH = resolver.invoke(MEDIA_SCENE_HEIGHT, sceneDoc);
        final Object movieInfo = resolver.invoke(SCENE_MOVIE_INFO, sceneDoc);
        if (!(rawW instanceof Number wNum) || !(rawH instanceof Number hNum) || movieInfo == null) {
            return null;
        }
        final int width = requestedWidth > 0 ? requestedWidth : wNum.intValue();
        final int height = requestedHeight > 0 ? requestedHeight : hNum.intValue();
        if (width <= 0 || height <= 0) {
            return null;
        }
        final Object rawDuration = resolver.invoke(MOVIE_INFO_DURATION, movieInfo);
        final int duration = rawDuration instanceof Number dNum ? Math.max(1, dNum.intValue()) : 1;
        final double sceneFps = resolver.hasAlias(MOVIE_INFO_FPS)
                        && resolver.invoke(MOVIE_INFO_FPS, movieInfo) instanceof Number fNum
                        && fNum.doubleValue() > 0.0
                ? fNum.doubleValue()
                : 30.0;
        final double fps = requestedFps > 0.0 ? requestedFps : sceneFps;
        final int startFrame = Math.max(0, requestedStartFrame);
        final int endFrame = requestedEndFrame > 0 ? requestedEndFrame : Math.max(startFrame, duration - 1);
        if (startFrame > endFrame) {
            return null;
        }
        return new SceneExportBounds(width, height, fps, startFrame, endFrame);
    }

    private static List<String> buildVideoEncodeCommand(
            final Path tempDir, final Path outputFile, final double fps, final EditorVideoExportOptions options) {
        final List<String> cmd = new ArrayList<>();
        cmd.add("ffmpeg");
        cmd.add("-y");
        cmd.add("-framerate");
        cmd.add(String.format(Locale.ROOT, "%.3f", fps));
        cmd.add("-i");
        cmd.add(tempDir.resolve("frame_%06d.png").toString());
        final int crf = Math.max(0, Math.min(51, 51 - (options.quality() * 51) / 100));
        switch (options.format()) {
            case MP4 -> {
                cmd.add("-c:v");
                cmd.add("libx264");
                cmd.add("-pix_fmt");
                cmd.add("yuv420p");
                cmd.add("-crf");
                cmd.add(Integer.toString(crf));
            }
            case MOV -> {
                cmd.add("-c:v");
                cmd.add(options.transparentBackground() ? "qtrle" : "prores_ks");
                cmd.add("-pix_fmt");
                cmd.add(options.transparentBackground() ? "argb" : "yuva444p10le");
            }
            case WEBM -> {
                cmd.add("-c:v");
                cmd.add("libvpx-vp9");
                cmd.add("-pix_fmt");
                cmd.add(options.transparentBackground() ? "yuva420p" : "yuv420p");
                cmd.add("-crf");
                cmd.add(Integer.toString(crf));
                cmd.add("-b:v");
                cmd.add("0");
            }
        }
        cmd.add(outputFile.toString());
        return cmd;
    }

    private static String stripExtension(final String fileName) {
        final int dot = fileName.lastIndexOf('.');
        return dot > 0 ? fileName.substring(0, dot) : fileName;
    }

    private static void deleteDirectoryQuietly(final Path directory) {
        try (var stream = Files.walk(directory)) {
            stream.sorted(java.util.Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                    // best-effort temp cleanup
                }
            });
        } catch (IOException ignored) {
            // best-effort temp cleanup
        }
    }

    private record SceneExportBounds(int width, int height, double fps, int startFrame, int endFrame) {}

    private Object appInstance() {
        return resolver.invokeStatic(appInstanceAlias);
    }

    private Object activeModelSource() {
        final Object app = appInstance();
        if (app == null) return null;
        final Object viewContext =
                resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT, app);
        if (viewContext == null
                || !resolver.isInstance(
                        VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW, viewContext)) {
            return null;
        }
        final Object doc =
                resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC, viewContext);
        if (doc == null) return null;
        return resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE, doc);
    }

    private Object activeSceneDocument() {
        final Object app = appInstance();
        if (app == null) return null;
        final Object viewContext =
                resolver.invoke(VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT, app);
        if (viewContext == null
                || !resolver.isInstance(
                        VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT, viewContext)) {
            return null;
        }
        return viewContext;
    }

    private Object resolveLive2DModelTrack(final EditorModelTrackTarget target) {
        final Object sceneDoc = activeSceneDocument();
        if (sceneDoc == null) return null;
        final Object animation = resolver.invoke(SCENE_ANIMATION, sceneDoc);
        if (animation == null) return null;
        final Object scene = resolver.invoke(ANIMATION_CURRENT_SCENE, animation);
        if (scene == null) return null;
        final Object rawTracks = resolver.invoke(SCENE_ALL_TRACKS, scene);
        if (!(rawTracks instanceof List<?> tracks)) return null;
        final List<Object> modelTracks = new ArrayList<>();
        for (Object track : tracks) {
            if (track != null && resolver.isInstance(TRACK_LIVE2D_MODEL, track)) {
                modelTracks.add(track);
            }
        }
        if (modelTracks.isEmpty()) return null;
        if (target == null || (target.trackIndex().isEmpty() && target.trackId().isEmpty())) {
            return modelTracks.get(0);
        }
        if (target.trackIndex().isPresent()) {
            final int idx = target.trackIndex().getAsInt();
            return idx >= 0 && idx < modelTracks.size() ? modelTracks.get(idx) : null;
        }
        final String wanted = target.trackId().orElseThrow();
        for (Object track : modelTracks) {
            if (matchesTrackId(track, wanted)) {
                return track;
            }
        }
        return null;
    }

    private boolean matchesTrackId(final Object track, final String wanted) {
        if (editorModelResolver == null) return false;
        if (editorModelResolver.hasAlias(TRACK_SOURCE_GUID)) {
            final Object rawGuid = editorModelResolver.invoke(TRACK_SOURCE_GUID, track);
            if (rawGuid instanceof String guidText && wanted.equals(guidText)) {
                return true;
            }
            if (rawGuid != null && editorModelResolver.hasAlias(GUID_VALUE)) {
                final Object unwrapped = editorModelResolver.invoke(GUID_VALUE, rawGuid);
                if (unwrapped instanceof String guidText && wanted.equals(guidText)) {
                    return true;
                }
            }
        }
        if (editorModelResolver.hasAlias(TRACK_SOURCE_NAME)) {
            final Object rawName = editorModelResolver.invoke(TRACK_SOURCE_NAME, track);
            if (rawName instanceof String nameText && wanted.equals(nameText)) {
                return true;
            }
        }
        return false;
    }

    private boolean admit(final ResolvedEditorFileCommand command) {
        return EditorFileUsePointGuard.admit(command).allowed();
    }

    private boolean hasAll(final String... aliases) {
        for (String alias : aliases) {
            if (!resolver.hasAlias(alias)) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasAllIn(final VerifiedMemberResolver targetResolver, final Set<String> aliases) {
        for (String alias : aliases) {
            if (!targetResolver.hasAlias(alias)) {
                return false;
            }
        }
        return true;
    }

    private void registerSimpleUndoIfSupported(
            final Object edit,
            final String label,
            final Runnable redoAction,
            final Runnable undoAction,
            final boolean isParameterImport) {
        if (edit == null
                || editorModelResolver == null
                || !hasAllIn(editorModelResolver, Set.of(UNDO_FACTORY_INSTANCE, UNDO_FACTORY_CREATE, UNDO_ADD))) {
            return;
        }
        final Object redo = editorModelResolver.createFunctionalArgumentProxy(UNDO_FACTORY_CREATE, 2, ignored -> {
            redoAction.run();
            return null;
        });
        final Object undo = editorModelResolver.createFunctionalArgumentProxy(UNDO_FACTORY_CREATE, 3, ignored -> {
            undoAction.run();
            return null;
        });
        final Object updated = editorModelResolver.createFunctionalArgumentProxy(UNDO_FACTORY_CREATE, 4, ignored -> {
            refreshAfterUndo(isParameterImport);
            return null;
        });
        final Object factory = editorModelResolver.readStaticField(UNDO_FACTORY_INSTANCE);
        final Object simpleUndo =
                editorModelResolver.invoke(UNDO_FACTORY_CREATE, factory, label, Boolean.FALSE, redo, undo, updated);
        final Object accepted = editorModelResolver.invoke(UNDO_ADD, edit, simpleUndo, Boolean.TRUE);
        EditorAuthoringWrite.requireUndoAccepted(accepted, label);
    }

    private void refreshAfterUndo(final boolean isParameterImport) {
        if (editorModelResolver == null || !editorModelResolver.hasAlias(APP_COMPLETE_PACK)) {
            return;
        }
        final Object app = appInstance();
        if (app == null) return;
        final Object completePack = editorModelResolver.invoke(APP_COMPLETE_PACK, app);
        if (completePack == null) return;
        if (isParameterImport) {
            if (editorModelResolver.hasAlias(UPDATE_PARAMETER_PALETTE)) {
                editorModelResolver.invoke(UPDATE_PARAMETER_PALETTE, completePack, Boolean.TRUE);
            }
        } else {
            if (editorModelResolver.hasAlias(UPDATE_PART_PALETTE)) {
                editorModelResolver.invoke(UPDATE_PART_PALETTE, completePack, Boolean.TRUE);
            }
            if (editorModelResolver.hasAlias(UPDATE_DEFORMER_PALETTE)) {
                editorModelResolver.invoke(UPDATE_DEFORMER_PALETTE, completePack, Boolean.TRUE);
            }
        }
        if (editorModelResolver.hasAlias(REPAINT_CANVAS)) {
            editorModelResolver.invoke(REPAINT_CANVAS, completePack, Boolean.TRUE);
        }
    }

    private boolean allObjectNamesMatch(final List<ObjectRenameChange> changes, final boolean expectAfter) {
        for (ObjectRenameChange change : changes) {
            final String actual = stringOrEmpty(resolver.invoke(OBJECT_GET_NAME, change.target()));
            final String expected = expectAfter ? change.afterName() : change.beforeName();
            if (!Objects.equals(actual, expected)) {
                return false;
            }
        }
        return true;
    }

    private ParameterSnapshot snapshotParameter(final Object param) {
        final String name = stringOrEmpty(resolver.invoke(PARAM_GET_NAME, param));
        final float min = numberOrZero(resolver.invoke(PARAM_GET_MIN, param));
        final float def = numberOrZero(resolver.invoke(PARAM_GET_DEFAULT, param));
        final float max = numberOrZero(resolver.invoke(PARAM_GET_MAX, param));
        final boolean repeat = Boolean.TRUE.equals(resolver.invoke(PARAM_IS_REPEAT, param));
        final String desc = stringOrEmpty(resolver.invoke(PARAM_GET_DESCRIPTION, param));
        return new ParameterSnapshot(name, min, def, max, repeat, desc);
    }

    private void applyParameterSnapshot(final Object param, final ParameterSnapshot snapshot) {
        resolver.invoke(PARAM_SET_NAME, param, snapshot.name());
        resolver.invoke(PARAM_SET_MIN, param, snapshot.min());
        resolver.invoke(PARAM_SET_DEFAULT, param, snapshot.defaultValue());
        resolver.invoke(PARAM_SET_MAX, param, snapshot.max());
        resolver.invoke(PARAM_SET_REPEAT, param, snapshot.repeat());
        resolver.invoke(PARAM_SET_DESCRIPTION, param, snapshot.description());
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

    private static String deriveBundleBaseName(final Path targetFile) {
        final Path fileName = targetFile.getFileName();
        if (fileName == null) {
            return DEFAULT_BUNDLE_BASE_NAME;
        }
        String name = fileName.toString();
        if (name.toLowerCase(Locale.ROOT).endsWith(".moc3")) {
            name = name.substring(0, name.length() - ".moc3".length());
        }
        final String cleaned = name.replaceAll("[^A-Za-z0-9._-]", "_");
        if (cleaned.isBlank() || ".".equals(cleaned) || "..".equals(cleaned)) {
            return DEFAULT_BUNDLE_BASE_NAME;
        }
        return cleaned;
    }

    private static byte[] encodeTexturePng(final CubismExportTexture texture) throws IOException {
        final BufferedImage image = new BufferedImage(texture.width(), texture.height(), BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0, 0, texture.width(), texture.height(), texture.argb(), 0, texture.width());
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", out)) {
            throw new IOException("PNG encoder is unavailable");
        }
        return out.toByteArray();
    }

    private record ObjectRenameChange(Object target, String beforeName, String afterName) {}

    private record ParameterSnapshot(
            String name, float min, float defaultValue, float max, boolean repeat, String description) {}

    private record ParameterChange(Object param, ParameterSnapshot before, ParameterSnapshot after) {}

    private static EditorCommandResult writeUtf8(final ResolvedEditorFileCommand command, final String text) {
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

    private static String escapeCsv(final String value) {
        if (value.contains(",") || value.contains("\"") || value.contains("\n") || value.contains("\r")) {
            return "\"" + value.replace("\"", "\"\"") + "\"";
        }
        return value;
    }

    private static EditorCommandResult executed(final ResolvedEditorFileCommand command) {
        return new EditorCommandResult(EditorCommandResult.Status.EXECUTED, command.commandId());
    }

    private static EditorCommandResult rejected(final ResolvedEditorFileCommand command) {
        return new EditorCommandResult(EditorCommandResult.Status.REJECTED, command.commandId());
    }

    private static EditorCommandResult invalidState(final ResolvedEditorFileCommand command) {
        return new EditorCommandResult(EditorCommandResult.Status.INVALID_STATE, command.commandId());
    }

    private static EditorCommandResult unavailable(final ResolvedEditorFileCommand command) {
        return new EditorCommandResult(EditorCommandResult.Status.UNAVAILABLE, command.commandId());
    }

    private static EditorCommandResult failed(final ResolvedEditorFileCommand command) {
        return new EditorCommandResult(EditorCommandResult.Status.FAILED, command.commandId());
    }
}
