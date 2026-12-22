package dev.turboism.adapter.cubism.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import dev.turboism.adapter.cubism.editor.EditorTestFixtures;
import dev.turboism.mapping.verification.StaticSelector;
import dev.turboism.mapping.verification.TestVerifiedResolvers;
import dev.turboism.mapping.verification.VerifiedMemberResolver;
import dev.turboism.mapping.verification.selector.EditorMocExportSelectorContract;
import dev.turboism.sdk.cubism.command.EditorCommandResult;
import dev.turboism.sdk.cubism.command.EditorFileCommand;
import dev.turboism.sdk.cubism.command.EditorOverwritePolicy;
import dev.turboism.sdk.ui.UserFileHandle;
import dev.turboism.sdk.ui.UserFileHandleState;
import dev.turboism.sdk.ui.UserFileLifetime;
import dev.turboism.sdk.ui.UserFileMode;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class VerifiedEditorFileCommandOperationsTest {

    @TempDir
    Path tempDir;

    @Test
    void executesCsvExportAndImportForModelIdsAndParameters() throws Exception {
        FakeHost host = new FakeHost();
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path idCsv = tempDir.resolve("ids.csv");
        EditorCommandResult exportIds = ops.execute(resolved(EditorFileCommand.CSV_EXPORT_MODEL_IDS, idCsv));
        assertEquals(EditorCommandResult.Status.EXECUTED, exportIds.status());
        String exportedIds = Files.readString(idCsv);
        assertTrue(exportedIds.contains("ArtMesh1,Face"));

        Files.writeString(idCsv, "Id,Name\nArtMesh1,RenamedFace\n");
        EditorCommandResult importIds = ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS, idCsv));
        assertEquals(EditorCommandResult.Status.EXECUTED, importIds.status());
        assertEquals("RenamedFace", host.object.localName);

        Path paramCsv = tempDir.resolve("params.csv");
        EditorCommandResult exportParams =
                ops.execute(resolved(EditorFileCommand.CSV_EXPORT_MODEL_IDS_PARAMETER, paramCsv));
        assertEquals(EditorCommandResult.Status.EXECUTED, exportParams.status());
        String exportedParams = Files.readString(paramCsv);
        assertTrue(exportedParams.contains("ParamAngleX,Angle X,-30.0,0.0,30.0,false,Head X"));

        Files.writeString(
                paramCsv, "Id,Name,Min,Default,Max,Repeat,Description\nParamAngleX,Head X,-45,5,45,true,Updated\n");
        EditorCommandResult importParams =
                ops.execute(resolved(EditorFileCommand.CSV_IMPORT_MODEL_IDS_PARAMETER, paramCsv));
        assertEquals(EditorCommandResult.Status.EXECUTED, importParams.status());
        assertEquals("Head X", host.param.name);
        assertEquals(-45f, host.param.min);
        assertEquals(5f, host.param.def);
        assertEquals(45f, host.param.max);
        assertTrue(host.param.repeat);
        assertEquals("Updated", host.param.description);
        assertEquals(1, host.modelSource.paramUpdateCount);
    }

    @Test
    void executesExportPhysicsMotionEmbeddedModelAndTemplate() throws Exception {
        FakeHost host = new FakeHost();
        VerifiedTypedEditorCommandOperations ops = host.ops("5.3.05");

        Path physicsFile = tempDir.resolve("model.physics3.json");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.EXPORT_PHYSICS_SETTINGS, physicsFile))
                        .status());
        assertTrue(Files.readString(physicsFile).contains("PhysicsSettingCount"));

        Path mocFile = tempDir.resolve("model.moc3");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.EXPORT_EMBEDDED_MODEL, mocFile))
                        .status());
        byte[] mocBytes = Files.readAllBytes(mocFile);
        assertEquals('M', mocBytes[0]);
        assertEquals('O', mocBytes[1]);
        assertEquals('C', mocBytes[2]);
        assertEquals('3', mocBytes[3]);

        Path tplFile = tempDir.resolve("template.cmo3");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.EXPORT_AS_TEMPLATE, tplFile))
                        .status());
        assertEquals(tplFile.toFile(), FakeHost.TemplateExporter.INSTANCE.lastTarget);

        Files.writeString(tplFile, "tpl");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.MODELING_TEMPLATE, tplFile))
                        .status());
        assertEquals(tplFile.toFile(), host.app.lastOpenedFile);

        // Switch to scene document for animation commands
        host.app.viewContext = host.sceneDoc;

        Path motionFile = tempDir.resolve("scene.motion3.json");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.EXPORT_MOTION, motionFile))
                        .status());
        assertTrue(Files.readString(motionFile).contains("\"Version\": 3"));

        Path can3File = tempDir.resolve("other.can3");
        Files.writeString(can3File, "can3");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, can3File))
                        .status());
        assertEquals(List.of(can3File.toFile()), FakeHost.SceneImporter.INSTANCE.lastFiles);

        Path newModel = tempDir.resolve("replacement.cmo3");
        Files.writeString(newModel, "cmo3");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL, newModel)).status());
        assertEquals(newModel.toFile(), ((FakeHost.FakeLinkedModel) host.track.lastResetRef).file);

        Path newRes = tempDir.resolve("resource.cmo3");
        Files.writeString(newRes, "cmo3");
        assertEquals(
                EditorCommandResult.Status.EXECUTED,
                ops.execute(resolved(EditorFileCommand.REPLACE_MODEL_RESOURCE, newRes))
                        .status());
        assertEquals(newRes.toFile(), host.fileResource.srcFile);
        assertEquals(1, host.fileResource.reloadCount);
    }

    @Test
    void enforcesVersionBoundariesAndUserFileModeGuards() throws Exception {
        FakeHost host = new FakeHost();
        Path file = tempDir.resolve("sample.dat");
        Files.writeString(file, "data");

        // IMPORT_SCENE_FROM_ANIMATION requires 5.0.03+
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                host.ops("5.0.02")
                        .execute(resolved(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION, file))
                        .status());
        assertTrue(EditorFileCommand.IMPORT_SCENE_FROM_ANIMATION.supports("5.0.03"));

        // EXPORT_AS_TEMPLATE requires 5.1.00+
        assertEquals(
                EditorCommandResult.Status.UNSUPPORTED_VERSION,
                host.ops("5.0.06")
                        .execute(resolved(EditorFileCommand.EXPORT_AS_TEMPLATE, file))
                        .status());
        assertTrue(EditorFileCommand.EXPORT_AS_TEMPLATE.supports("5.1.00"));

        // Mismatched UserFileMode must be REJECTED by EditorFileUsePointGuard for every command
        for (EditorFileCommand cmd : EditorFileCommand.values()) {
            UserFileMode wrongMode = cmd.mode() == UserFileMode.READ ? UserFileMode.WRITE : UserFileMode.READ;
            UserFileHandle wrongHandle = fileHandle(
                    "grant-" + cmd.name(), wrongMode, file.getFileName().toString());
            org.junit.jupiter.api.Assertions.assertThrows(
                    IllegalArgumentException.class,
                    () -> new dev.turboism.sdk.cubism.command.EditorFileCommandRequest(
                            cmd, wrongHandle, EditorOverwritePolicy.REPLACE_EXISTING),
                    "Mismatched UserFileMode must be rejected for " + cmd);
        }
    }

    private static ResolvedEditorFileCommand resolved(final EditorFileCommand cmd, final Path file) {
        return new ResolvedEditorFileCommand(cmd, file, EditorOverwritePolicy.REPLACE_EXISTING);
    }

    private static UserFileHandle fileHandle(final String id, final UserFileMode mode, final String displayName) {
        return new UserFileHandle() {
            @Override
            public String id() {
                return id;
            }

            @Override
            public String displayName() {
                return displayName;
            }

            @Override
            public UserFileMode mode() {
                return mode;
            }

            @Override
            public UserFileLifetime lifetime() {
                return UserFileLifetime.UNTIL_DISABLE;
            }

            @Override
            public UserFileHandleState state() {
                return UserFileHandleState.ACTIVE;
            }

            @Override
            public void revoke() {}

            @Override
            public void close() {}
        };
    }

    static final class FakeHost {
        final FakeObject object = new FakeObject("ArtMesh1", "Face");
        final FakeParam param = new FakeParam("ParamAngleX", "Angle X", -30f, 0f, 30f, false, "Head X");
        final FakeModelSource modelSource = new FakeModelSource(object, param);
        final FakeModelingDoc modelingDoc = new FakeModelingDoc(modelSource);
        final FakeModelingView modelingView = new FakeModelingView(modelingDoc);
        final FakeFileResource fileResource = new FakeFileResource();
        final FakeModelTrack track = new FakeModelTrack(fileResource);
        final FakeSceneDoc sceneDoc = new FakeSceneDoc(track);
        final FakeApp app = new FakeApp(modelingView);

        VerifiedTypedEditorCommandOperations ops(final String version) {
            FakeApp.INSTANCE = app;
            VerifiedMemberResolver fileResolver = TestVerifiedResolvers.create(
                    version,
                    "adapter.editor-ui.file-commands",
                    Set.of("cubism.editor-ui.file-commands"),
                    fileSelectors(version),
                    FakeHost.class.getClassLoader());
            VerifiedMemberResolver modelResolver = TestVerifiedResolvers.create(
                    version,
                    EditorMocExportSelectorContract.ADAPTER_SLICE_ID,
                    Set.of(EditorMocExportSelectorContract.CAPABILITY_ID),
                    mocSelectors(version),
                    FakeHost.class.getClassLoader());
            return new VerifiedTypedEditorCommandOperations(
                    fileResolver, modelResolver, VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE);
        }

        private static List<StaticSelector> fileSelectors(final String version) {
            List<StaticSelector> s = new ArrayList<>();
            s.add(StaticSelector.staticMethod(
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_APP_INSTANCE,
                    EditorTestFixtures.internal(FakeApp.class),
                    "instance",
                    "()" + EditorTestFixtures.type(FakeApp.class),
                    9));
            s.add(EditorTestFixtures.method(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_CURRENT_VIEW_CONTEXT,
                    FakeApp.class,
                    "currentViewContext",
                    "()Ljava/lang/Object;"));
            s.add(StaticSelector.classSelector(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_VIEW,
                    EditorTestFixtures.internal(FakeModelingView.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODELING_DOC,
                    FakeModelingView.class,
                    "doc",
                    "()" + EditorTestFixtures.type(FakeModelingDoc.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedTypedEditorCommandOperations.Aliases.CANVAS_MODEL_SOURCE,
                    FakeModelingDoc.class,
                    "modelSource",
                    "()" + EditorTestFixtures.type(FakeModelSource.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_OPEN_MODEL,
                    FakeApp.class,
                    "openModel",
                    "(Ljava/io/File;Z)V"));
            s.add(StaticSelector.classSelector(
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_DOCUMENT,
                    EditorTestFixtures.internal(FakeSceneDoc.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedTypedEditorCommandOperations.Aliases.FILE_SCENE_CONTENT,
                    FakeSceneDoc.class,
                    "content",
                    "()Ljava/lang/Object;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MODEL_ALL_OBJECTS,
                    FakeModelSource.class,
                    "allObjects",
                    "()Ljava/util/List;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MODEL_ALL_PARAMETERS,
                    FakeModelSource.class,
                    "allParameters",
                    "()Ljava/util/List;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MODEL_UPDATE_PARAM_INSTANCE,
                    FakeModelSource.class,
                    "updateParamInstance",
                    "(Z)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.OBJECT_GET_ID,
                    FakeObject.class,
                    "getId",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.OBJECT_GET_NAME,
                    FakeObject.class,
                    "getLocalName",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.OBJECT_SET_NAME,
                    FakeObject.class,
                    "setLocalName",
                    "(Ljava/lang/String;)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_ID,
                    FakeParam.class,
                    "getId",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_NAME,
                    FakeParam.class,
                    "getName",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_SET_NAME,
                    FakeParam.class,
                    "setName",
                    "(Ljava/lang/String;)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_MIN, FakeParam.class, "getMinValue", "()F"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_SET_MIN, FakeParam.class, "setMinValue", "(F)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_DEFAULT, FakeParam.class, "getDefaultValue", "()F"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_SET_DEFAULT, FakeParam.class, "setDefaultValue", "(F)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_MAX, FakeParam.class, "getMaxValue", "()F"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_SET_MAX, FakeParam.class, "setMaxValue", "(F)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_IS_REPEAT, FakeParam.class, "isRepeat", "()Z"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_SET_REPEAT, FakeParam.class, "setRepeat", "(Z)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_GET_DESCRIPTION,
                    FakeParam.class,
                    "getDescription",
                    "()Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PARAM_SET_DESCRIPTION,
                    FakeParam.class,
                    "setDescription",
                    "(Ljava/lang/String;)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PHYSICS_SETTINGS_SET,
                    FakeModelSource.class,
                    "physicsSet",
                    "()" + EditorTestFixtures.type(FakePhysicsSet.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PHYSICS_VERIFIED_SET,
                    FakePhysicsSet.class,
                    "verified",
                    "(" + EditorTestFixtures.type(FakeModelSource.class) + "Z)Ljava/lang/Object;"));
            s.add(StaticSelector.constructor(
                    VerifiedEditorFileCommandOperations.PHYSICS_EXPORTER_CREATE,
                    EditorTestFixtures.internal(FakePhysicsExporter.class),
                    "()V",
                    1));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.PHYSICS_EXPORT_JSON,
                    FakePhysicsExporter.class,
                    "export",
                    "(" + EditorTestFixtures.type(FakeModelSource.class) + "Ljava/lang/Object;)Ljava/lang/String;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.SCENE_ANIMATION,
                    FakeSceneDoc.class,
                    "animation",
                    "()" + EditorTestFixtures.type(FakeAnimation.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.ANIMATION_CURRENT_SCENE,
                    FakeAnimation.class,
                    "currentScene",
                    "()" + EditorTestFixtures.type(FakeSceneSource.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.SCENE_ALL_TRACKS,
                    FakeSceneSource.class,
                    "allTracks",
                    "()Ljava/util/List;"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.SCENE_MOVIE_INFO,
                    FakeSceneSource.class,
                    "movieInfo",
                    "()" + EditorTestFixtures.type(FakeMovieInfo.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MOVIE_INFO_FPS, FakeMovieInfo.class, "fps", "()D"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.MOVIE_INFO_DURATION, FakeMovieInfo.class, "duration", "()I"));
            s.add(StaticSelector.classSelector(
                    VerifiedEditorFileCommandOperations.TRACK_LIVE2D_MODEL,
                    EditorTestFixtures.internal(FakeModelTrack.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.TRACK_RESET_MODEL,
                    FakeModelTrack.class,
                    "resetModel",
                    "(Ljava/lang/Object;)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.TRACK_RESOURCE_REF,
                    FakeModelTrack.class,
                    "resourceRef",
                    "()Ljava/lang/Object;"));
            s.add(StaticSelector.constructor(
                    VerifiedEditorFileCommandOperations.RESOURCE_LINKED_MODEL_CREATE,
                    EditorTestFixtures.internal(FakeLinkedModel.class),
                    "(Ljava/io/File;)V",
                    1));
            s.add(StaticSelector.classSelector(
                    VerifiedEditorFileCommandOperations.RESOURCE_FILE_BASE,
                    EditorTestFixtures.internal(FakeFileResource.class)));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.RESOURCE_SET_SRC_FILE,
                    FakeFileResource.class,
                    "setSrcFile",
                    "(Ljava/io/File;)V"));
            s.add(EditorTestFixtures.method(
                    VerifiedEditorFileCommandOperations.RESOURCE_FIRE_RELOAD,
                    FakeFileResource.class,
                    "fireReloadEvent",
                    "()V"));
            if (version.compareTo("5.0.03") >= 0) {
                s.add(StaticSelector.field(
                        VerifiedEditorFileCommandOperations.IMPORT_SCENE_INSTANCE,
                        EditorTestFixtures.internal(SceneImporter.class),
                        "INSTANCE",
                        EditorTestFixtures.type(SceneImporter.class),
                        9));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.IMPORT_SCENE_EXECUTE,
                        SceneImporter.class,
                        "importScenes",
                        "(Ljava/util/List;Ljava/util/List;Ljava/lang/Object;)V"));
            }
            if (version.compareTo("5.1.00") >= 0) {
                s.add(StaticSelector.field(
                        VerifiedEditorFileCommandOperations.EXPORT_TEMPLATE_INSTANCE,
                        EditorTestFixtures.internal(TemplateExporter.class),
                        "INSTANCE",
                        EditorTestFixtures.type(TemplateExporter.class),
                        9));
                s.add(StaticSelector.constructor(
                        VerifiedEditorFileCommandOperations.EXPORT_TEMPLATE_META_CREATE,
                        EditorTestFixtures.internal(TemplateMeta.class),
                        "(Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/util/List;)V",
                        1));
                s.add(EditorTestFixtures.method(
                        VerifiedEditorFileCommandOperations.EXPORT_TEMPLATE_EXECUTE,
                        TemplateExporter.class,
                        "export",
                        "(Ljava/io/File;"
                                + EditorTestFixtures.type(TemplateMeta.class)
                                + EditorTestFixtures.type(FakeModelSource.class)
                                + ")Ljava/lang/Object;"));
            }
            return s;
        }

        private static List<StaticSelector> mocSelectors(final String version) {
            String p = "cubism.editor-model.official-export.";
            List<StaticSelector> out = new ArrayList<>();
            out.add(StaticSelector.constructor(
                    p + "exporter-create", EditorTestFixtures.internal(FakeMocExporter.class), "()V", 1));
            out.add(StaticSelector.constructor(
                    p + "settings-create", EditorTestFixtures.internal(FakeMocSettings.class), "()V", 1));
            for (String f : List.of("300", "330", "400", "420", "500", "530")) {
                out.add(StaticSelector.field(
                        p + "format-" + f,
                        EditorTestFixtures.internal(FakeFormat.class),
                        "V" + f,
                        EditorTestFixtures.type(FakeFormat.class),
                        9));
            }
            out.add(EditorTestFixtures.method(
                    p + "exporter-settings",
                    FakeMocExporter.class,
                    "settings",
                    "(" + EditorTestFixtures.type(FakeMocSettings.class) + ")V"));
            out.add(EditorTestFixtures.method(
                    p + "export",
                    FakeMocExporter.class,
                    "export",
                    "(" + EditorTestFixtures.type(FakeModelSource.class) + "Ljava/lang/Object;)"
                            + EditorTestFixtures.type(FakeMocResult.class)));
            out.add(EditorTestFixtures.method(
                    p + "set-format",
                    FakeMocSettings.class,
                    "format",
                    "(" + EditorTestFixtures.type(FakeFormat.class) + ")V"));
            for (String field : List.of("origin-x", "origin-y", "pixels-per-unit")) {
                out.add(EditorTestFixtures.method(p + "set-" + field, FakeMocSettings.class, "number", "(F)V"));
            }
            for (String field :
                    List.of("invisible-part", "sketch-part", "invisible-mesh", "invisible-alias", "extend-edge")) {
                out.add(EditorTestFixtures.method(p + "set-" + field, FakeMocSettings.class, "flag", "(Z)V"));
            }
            out.add(EditorTestFixtures.method(p + "moc-bytes", FakeMocResult.class, "bytes", "()Ljava/util/List;"));
            out.add(EditorTestFixtures.method(
                    p + "texture-images", FakeMocResult.class, "images", "()Ljava/util/List;"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.model-source.current-instance",
                    FakeModelSource.class,
                    "current",
                    "()Ljava/lang/Object;"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.model-source.model-instances",
                    FakeModelSource.class,
                    "instances",
                    "()Ljava/util/List;"));
            out.add(EditorTestFixtures.method(
                    "cubism.texture-atlas.model-source.texture-manager",
                    FakeModelSource.class,
                    "manager",
                    "()" + EditorTestFixtures.type(FakeManager.class)));
            out.add(EditorTestFixtures.method(
                    "cubism.texture-atlas.texture-manager.atlases",
                    FakeManager.class,
                    "atlases",
                    "()Ljava/util/List;"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.image-resource.width", FakeImage.class, "width", "()I"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.image-resource.height", FakeImage.class, "height", "()I"));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.image-resource.image",
                    FakeImage.class,
                    "image",
                    "()" + EditorTestFixtures.type(FakeImage.class)));
            out.add(EditorTestFixtures.method(
                    "cubism.editor-model.writable-image.j-buffered-image",
                    FakeImage.class,
                    "raster",
                    "()Ljava/awt/image/BufferedImage;"));
            return out;
        }

        public static final class FakeApp {
            static FakeApp INSTANCE;
            Object viewContext;
            File lastOpenedFile;

            FakeApp(Object viewContext) {
                this.viewContext = viewContext;
            }

            public static FakeApp instance() {
                return INSTANCE;
            }

            public Object currentViewContext() {
                return viewContext;
            }

            public void openModel(File f, boolean flag) {
                this.lastOpenedFile = f;
            }
        }

        public static final class FakeModelingView {
            final FakeModelingDoc doc;

            FakeModelingView(FakeModelingDoc doc) {
                this.doc = doc;
            }

            public FakeModelingDoc doc() {
                return doc;
            }
        }

        public static final class FakeModelingDoc {
            final FakeModelSource source;

            FakeModelingDoc(FakeModelSource source) {
                this.source = source;
            }

            public FakeModelSource modelSource() {
                return source;
            }
        }

        public static final class FakeModelSource {
            final FakeObject object;
            final FakeParam param;
            final Object current = new Object();
            final List<Object> instances = new ArrayList<>(List.of(current));
            final FakeManager manager = new FakeManager();
            final FakePhysicsSet physicsSet = new FakePhysicsSet();
            int paramUpdateCount;

            FakeModelSource(FakeObject object, FakeParam param) {
                this.object = object;
                this.param = param;
            }

            public List<Object> allObjects() {
                return List.of(object);
            }

            public List<Object> allParameters() {
                return List.of(param);
            }

            public void updateParamInstance(boolean flag) {
                paramUpdateCount++;
            }

            public FakePhysicsSet physicsSet() {
                return physicsSet;
            }

            public Object current() {
                return current;
            }

            public List<Object> instances() {
                return instances;
            }

            public FakeManager manager() {
                return manager;
            }
        }

        public static final class FakeObject {
            final String id;
            String localName;

            FakeObject(String id, String localName) {
                this.id = id;
                this.localName = localName;
            }

            public String getId() {
                return id;
            }

            public String getLocalName() {
                return localName;
            }

            public void setLocalName(String name) {
                this.localName = name;
            }
        }

        public static final class FakeParam {
            final String id;
            String name;
            float min;
            float def;
            float max;
            boolean repeat;
            String description;

            FakeParam(String id, String name, float min, float def, float max, boolean repeat, String description) {
                this.id = id;
                this.name = name;
                this.min = min;
                this.def = def;
                this.max = max;
                this.repeat = repeat;
                this.description = description;
            }

            public String getId() {
                return id;
            }

            public String getName() {
                return name;
            }

            public void setName(String name) {
                this.name = name;
            }

            public float getMinValue() {
                return min;
            }

            public void setMinValue(float v) {
                this.min = v;
            }

            public float getDefaultValue() {
                return def;
            }

            public void setDefaultValue(float v) {
                this.def = v;
            }

            public float getMaxValue() {
                return max;
            }

            public void setMaxValue(float v) {
                this.max = v;
            }

            public boolean isRepeat() {
                return repeat;
            }

            public void setRepeat(boolean v) {
                this.repeat = v;
            }

            public String getDescription() {
                return description;
            }

            public void setDescription(String v) {
                this.description = v;
            }
        }

        public static final class FakePhysicsSet {
            public Object verified(FakeModelSource s, boolean b) {
                return new Object();
            }
        }

        public static final class FakePhysicsExporter {
            public String export(FakeModelSource s, Object verified) {
                return "{\"Version\":3,\"Meta\":{\"PhysicsSettingCount\":1}}";
            }
        }

        public static final class FakeSceneDoc {
            final Object content = new Object();
            final FakeAnimation animation;

            FakeSceneDoc(FakeModelTrack track) {
                this.animation = new FakeAnimation(new FakeSceneSource(track));
            }

            public Object content() {
                return content;
            }

            public FakeAnimation animation() {
                return animation;
            }
        }

        public static final class FakeAnimation {
            final FakeSceneSource scene;

            FakeAnimation(FakeSceneSource scene) {
                this.scene = scene;
            }

            public FakeSceneSource currentScene() {
                return scene;
            }
        }

        public static final class FakeSceneSource {
            final FakeModelTrack track;
            final FakeMovieInfo movieInfo = new FakeMovieInfo();

            FakeSceneSource(FakeModelTrack track) {
                this.track = track;
            }

            public List<Object> allTracks() {
                return List.of(track);
            }

            public FakeMovieInfo movieInfo() {
                return movieInfo;
            }
        }

        public static final class FakeMovieInfo {
            public double fps() {
                return 30.0;
            }

            public int duration() {
                return 90;
            }
        }

        public static final class FakeModelTrack {
            final FakeFileResource ref;
            Object lastResetRef;

            FakeModelTrack(FakeFileResource ref) {
                this.ref = ref;
            }

            public Object resourceRef() {
                return ref;
            }

            public void resetModel(Object ref) {
                this.lastResetRef = ref;
            }
        }

        public static final class FakeLinkedModel {
            final File file;

            public FakeLinkedModel(File file) {
                this.file = file;
            }
        }

        public static final class FakeFileResource {
            File srcFile;
            int reloadCount;

            public void setSrcFile(File file) {
                this.srcFile = file;
            }

            public void fireReloadEvent() {
                reloadCount++;
            }
        }

        public static final class SceneImporter {
            public static final SceneImporter INSTANCE = new SceneImporter();
            List<?> lastFiles;

            public void importScenes(List<?> files, List<?> contents, Object progress) {
                this.lastFiles = files;
            }
        }

        public static final class TemplateMeta {
            public TemplateMeta(String a, String b, String c, String d, List<?> e) {}
        }

        public static final class TemplateExporter {
            public static final TemplateExporter INSTANCE = new TemplateExporter();
            File lastTarget;

            public Object export(File target, TemplateMeta meta, FakeModelSource source) {
                this.lastTarget = target;
                return new Object();
            }
        }

        public enum FakeFormat {
            V300,
            V330,
            V400,
            V420,
            V500,
            V530
        }

        public static final class FakeMocSettings {
            public void format(FakeFormat f) {}

            public void number(float v) {}

            public void flag(boolean b) {}
        }

        public static final class FakeMocExporter {
            public void settings(FakeMocSettings s) {}

            public FakeMocResult export(FakeModelSource src, Object progress) {
                return new FakeMocResult();
            }
        }

        public static final class FakeMocResult {
            final List<Object> bytes = new ArrayList<>();
            final List<FakeImage> images = List.of(new FakeImage());

            FakeMocResult() {
                for (int i = 0; i < 64; i++) bytes.add((byte) 0);
                for (int i = 0; i < 4; i++) bytes.set(i, (byte) "MOC3".charAt(i));
            }

            public List<Object> bytes() {
                return bytes;
            }

            public List<FakeImage> images() {
                return images;
            }
        }

        public static final class FakeManager {
            final List<Object> atlases = List.of(new Object());

            public List<Object> atlases() {
                return atlases;
            }
        }

        public static final class FakeImage {
            final BufferedImage raster = new BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB);

            public int width() {
                return 1;
            }

            public int height() {
                return 1;
            }

            public FakeImage image() {
                return this;
            }

            public BufferedImage raster() {
                return raster;
            }
        }
    }
}
