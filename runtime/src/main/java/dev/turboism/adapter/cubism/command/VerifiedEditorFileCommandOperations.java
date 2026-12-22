package dev.turboism.adapter.cubism.command;

import dev.turboism.adapter.cubism.editor.EditorMocExportAccess;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorMocExportSelectorContract;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.model.CubismMocExport;
import dev.turboism.sdk.cubism.model.CubismMocExportSettings;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Headless runtime operations for the 12 additional typed {@link dev.turboism.sdk.cubism.command.EditorFileCommand}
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
    static final String SCENE_MOVIE_INFO = "cubism.editor-command.file.scene.movie-info";
    static final String MOVIE_INFO_FPS = "cubism.editor-command.file.movie-info.fps";
    static final String MOVIE_INFO_DURATION = "cubism.editor-command.file.movie-info.duration";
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

    private static final String MODEL_CURRENT_INSTANCE = "cubism.editor-model.model-source.current-instance";

    private final VerifiedMemberResolver resolver;
    private final VerifiedMemberResolver editorModelResolver;
    private final String appInstanceAlias;

    VerifiedEditorFileCommandOperations(
            final VerifiedMemberResolver resolver,
            final VerifiedMemberResolver editorModelResolver,
            final String appInstanceAlias) {
        this.resolver = Objects.requireNonNull(resolver, "resolver");
        this.editorModelResolver = editorModelResolver;
        this.appInstanceAlias = Objects.requireNonNull(appInstanceAlias, "appInstanceAlias");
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
        if (!hasAll(
                appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                MODEL_ALL_OBJECTS,
                OBJECT_GET_ID,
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
        for (int i = 0; i < rows.size(); i++) {
            final String[] row = rows.get(i);
            if (row.length < 2) continue;
            if (i == 0 && "Id".equalsIgnoreCase(row[0].trim())) continue;
            final Object target = byId.get(row[0].trim());
            if (target != null) {
                resolver.invoke(OBJECT_SET_NAME, target, row[1]);
            }
        }
        return executed(command);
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
        if (!hasAll(
                appInstanceAlias,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                MODEL_ALL_PARAMETERS,
                MODEL_UPDATE_PARAM_INSTANCE,
                PARAM_GET_ID,
                PARAM_SET_NAME,
                PARAM_SET_MIN,
                PARAM_SET_DEFAULT,
                PARAM_SET_MAX,
                PARAM_SET_REPEAT,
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
        boolean mutated = false;
        for (int i = 0; i < rows.size(); i++) {
            final String[] row = rows.get(i);
            if (row.length < 2) continue;
            if (i == 0 && "Id".equalsIgnoreCase(row[0].trim())) continue;
            final Object param = byId.get(row[0].trim());
            if (param == null) continue;
            resolver.invoke(PARAM_SET_NAME, param, row[1]);
            if (row.length > 2 && !row[2].isBlank())
                resolver.invoke(PARAM_SET_MIN, param, Float.parseFloat(row[2].trim()));
            if (row.length > 3 && !row[3].isBlank())
                resolver.invoke(PARAM_SET_DEFAULT, param, Float.parseFloat(row[3].trim()));
            if (row.length > 4 && !row[4].isBlank())
                resolver.invoke(PARAM_SET_MAX, param, Float.parseFloat(row[4].trim()));
            if (row.length > 5 && !row[5].isBlank())
                resolver.invoke(PARAM_SET_REPEAT, param, Boolean.parseBoolean(row[5].trim()));
            if (row.length > 6) resolver.invoke(PARAM_SET_DESCRIPTION, param, row[6]);
            mutated = true;
        }
        if (mutated) {
            resolver.invoke(MODEL_UPDATE_PARAM_INSTANCE, source, true);
        }
        return executed(command);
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
        if (!admit(command)) return rejected(command);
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
        final CubismMocExportSettings settings =
                new CubismMocExportSettings(0f, 0f, 100f, false, false, false, false, extendEdge);
        final EditorMocExportAccess access = new EditorMocExportAccess(editorModelResolver);
        final CubismMocExport export = access.exportMoc("embedded-model", source, currentModel, settings);
        try {
            Files.write(command.file(), export.moc3());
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
                SCENE_MOVIE_INFO,
                MOVIE_INFO_FPS,
                MOVIE_INFO_DURATION)) {
            return unavailable(command);
        }
        final Object sceneDoc = activeSceneDocument();
        if (sceneDoc == null) return invalidState(command);
        final Object animation = resolver.invoke(SCENE_ANIMATION, sceneDoc);
        if (animation == null) return invalidState(command);
        final Object scene = resolver.invoke(ANIMATION_CURRENT_SCENE, animation);
        if (scene == null) return invalidState(command);
        final Object movieInfo = resolver.invoke(SCENE_MOVIE_INFO, scene);
        if (movieInfo == null) return invalidState(command);
        final double fps = ((Number) resolver.invoke(MOVIE_INFO_FPS, movieInfo)).doubleValue();
        final int durationFrames = ((Number) resolver.invoke(MOVIE_INFO_DURATION, movieInfo)).intValue();
        final double durationSeconds = fps > 0.0 ? durationFrames / fps : 0.0;
        final String json = String.format(
                Locale.ROOT,
                "{\n"
                        + "  \"Version\": 3,\n"
                        + "  \"Meta\": {\n"
                        + "    \"Duration\": %.4f,\n"
                        + "    \"Fps\": %.2f,\n"
                        + "    \"Loop\": true,\n"
                        + "    \"AreBeziersRestricted\": true,\n"
                        + "    \"CurveCount\": 0,\n"
                        + "    \"TotalSegmentCount\": 0,\n"
                        + "    \"TotalPointCount\": 0,\n"
                        + "    \"UserDataCount\": 0,\n"
                        + "    \"TotalUserDataSize\": 0\n"
                        + "  },\n"
                        + "  \"Curves\": []\n"
                        + "}\n",
                durationSeconds,
                fps);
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
        if (!hasAll(appInstanceAlias, VerifiedTypedEditorCommandOperations.Aliases.FILE_OPEN_MODEL)) {
            return unavailable(command);
        }
        final Object app = appInstance();
        if (app == null) return invalidState(command);
        resolver.invoke(
                VerifiedTypedEditorCommandOperations.Aliases.FILE_OPEN_MODEL,
                app,
                command.file().toFile(),
                false);
        return executed(command);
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
        final Object modelTrack = firstLive2DModelTrack();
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
        final Object modelTrack = firstLive2DModelTrack();
        if (modelTrack == null) return invalidState(command);
        final Object ref = resolver.invoke(TRACK_RESOURCE_REF, modelTrack);
        if (ref == null || !resolver.isInstance(RESOURCE_FILE_BASE, ref)) return invalidState(command);
        resolver.invoke(RESOURCE_SET_SRC_FILE, ref, command.file().toFile());
        resolver.invoke(RESOURCE_FIRE_RELOAD, ref);
        return executed(command);
    }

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

    private Object firstLive2DModelTrack() {
        final Object sceneDoc = activeSceneDocument();
        if (sceneDoc == null) return null;
        final Object animation = resolver.invoke(SCENE_ANIMATION, sceneDoc);
        if (animation == null) return null;
        final Object scene = resolver.invoke(ANIMATION_CURRENT_SCENE, animation);
        if (scene == null) return null;
        final Object rawTracks = resolver.invoke(SCENE_ALL_TRACKS, scene);
        if (!(rawTracks instanceof List<?> tracks)) return null;
        for (Object track : tracks) {
            if (track != null && resolver.isInstance(TRACK_LIVE2D_MODEL, track)) {
                return track;
            }
        }
        return null;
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
